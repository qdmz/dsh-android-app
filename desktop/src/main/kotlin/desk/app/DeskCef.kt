package com.qdmz.dsh.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qdmz.dsh.ui.L
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.EnumPlatform
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter
import me.friwi.jcefmaven.impl.step.check.CefInstallationChecker
import me.friwi.jcefmaven.impl.step.extract.TarGzExtractor
import org.cef.CefApp
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.ZipInputStream

// 内嵌浏览器运行时（JCEF，经 jcefmaven 146.0.10 = Chromium 146）。
// 安装包只带 JCEF 的 Java 部分；Chromium 本体每平台约 150 MB，用户第一次打开内嵌页、点「下载」后才取：
// - 依次试国内 Maven 镜像（阿里云、华为云、腾讯云）→ Maven Central → GitHub Release，支持断点续传；
// - 大小与 SHA-256 固定在下面的 [PINS] 里（由 Maven Central 原件算出，并与其 .sha1 对过），任何镜像给的文件不一致都丢弃；
// - 校验通过后解出 jar 里的 tar.gz 到 数据目录/jcef/<版本>，写 install.lock（与 jcefmaven 自己的安装布局一致，之后它直接认）。
// 不支持的平台（如 Windows ARM、32 位）或下载失败时，界面退回「用系统浏览器打开」。
object DeskCef {
    const val JCEF_MAVEN = "146.0.10"
    const val TAG = "jcef-d3de827+cef-146.0.10+g8219561+chromium-146.0.7680.179"

    // 平台 → (字节数, SHA-256)。换 jcefmaven 版本时三项一起更新。
    val PINS: Map<String, Pair<Long, String>> = mapOf(
        "linux-amd64" to (147_903_463L to "b089370c3bf8f853183ec822817e1b58348d90d1236bb6a26e921f513449dac2"),
        "linux-arm64" to (165_191_345L to "ad9fa0818b43d9e11fb5622b76fd5af8eadbcd33f11ff1ba106d64c52ad63c09"),
        "windows-amd64" to (162_120_546L to "e9a2d4ef3c33b372c24655ee4cdaf9ef23fe2de5f7e57410576569977299c4b4"),
    )

    sealed interface St {
        data object Unknown : St
        data class Unsupported(val why: String) : St
        data object NotInstalled : St
        // 已下载解包，还没初始化（第一次进内嵌页时才初始化，省启动时间与内存）。
        data object Installed : St
        data class Downloading(val done: Long, val total: Long, val source: String) : St
        data object Extracting : St
        data object Initializing : St
        data object Ready : St
        data class Failed(val msg: String) : St
    }

    var state by mutableStateOf<St>(St.Unknown); private set

    // 当前平台的 jcefmaven 标识（linux-amd64 / windows-amd64 / …），不支持时为 null。
    val platform: String? by lazy { try { EnumPlatform.getCurrentPlatform().identifier } catch (_: Throwable) { null } }
    val pin: Pair<Long, String>? get() = platform?.let { PINS[it] }
    val installDir: File get() = File(DeskPaths.sub("jcef"), JCEF_MAVEN)
    private val cacheDir: File get() = DeskPaths.sub("jcef-profile")

    // 测试 / 离线分发用：直接指定一个已下载好的 natives jar（仍做 SHA-256 校验）。
    private val localJar: File? get() = (System.getProperty("dsh.jcef.jar") ?: System.getenv("DSH_JCEF_JAR"))?.let { File(it) }?.takeIf { it.isFile }

    fun mirrors(platform: String): List<Pair<String, String>> {
        val tag = URLEncoder.encode(TAG, "UTF-8")
        val path = "me/friwi/jcef-natives-$platform/$tag/jcef-natives-$platform-$tag.jar"
        return listOf(
            L.t("阿里云镜像", "Aliyun mirror") to "https://maven.aliyun.com/repository/public/$path",
            L.t("华为云镜像", "Huawei Cloud mirror") to "https://repo.huaweicloud.com/repository/maven/$path",
            L.t("腾讯云镜像", "Tencent Cloud mirror") to "https://mirrors.cloud.tencent.com/nexus/repository/maven-public/$path",
            "Maven Central" to "https://repo.maven.apache.org/maven2/$path",
            "GitHub" to "https://github.com/jcefmaven/jcefmaven/releases/download/$JCEF_MAVEN/jcef-natives-$platform-$tag.jar",
        )
    }

    // 读一次磁盘确定状态（不联网）。
    @Synchronized
    fun refresh(): St {
        if (state is St.Downloading || state == St.Extracting || state == St.Initializing) return state
        val p = platform
        state = when {
            p == null || PINS[p] == null -> St.Unsupported(L.t("这个系统 / 处理器架构（${System.getProperty("os.name")} ${System.getProperty("os.arch")}）没有可用的内嵌浏览器组件。",
                "No embedded browser build for this OS / CPU (${System.getProperty("os.name")} ${System.getProperty("os.arch")})."))
            app != null -> St.Ready
            isInstalled() -> St.Installed
            else -> St.NotInstalled
        }
        return state
    }

    fun isInstalled(): Boolean = try { CefInstallationChecker.checkInstallation(installDir) } catch (_: Throwable) { false }

    @Volatile private var app: CefApp? = null

    // 下载（若需要）+ 解包 + 初始化。阻塞，放在 IO 线程调用；结果也写进 [state]。
    fun ensure(): CefApp {
        app?.let { return it }
        synchronized(this) {
            app?.let { return it }
            try {
                val p = platform ?: throw IllegalStateException((refresh() as? St.Unsupported)?.why ?: "unsupported")
                if (!isInstalled()) install(p)
                state = St.Initializing
                val b = CefAppBuilder()
                b.setInstallDir(installDir)
                b.setSkipInstallation(true)
                b.cefSettings.windowless_rendering_enabled = false
                b.cefSettings.root_cache_path = cacheDir.absolutePath
                b.cefSettings.cache_path = File(cacheDir, "default").absolutePath
                b.cefSettings.persist_session_cookies = true
                b.cefSettings.locale = if (L.isEn) "en-US" else "zh-CN"
                b.cefSettings.log_severity = org.cef.CefSettings.LogSeverity.LOGSEVERITY_DISABLE
                b.cefSettings.user_agent_product = "Chrome/146.0.7680.179 DSH-Desktop"
                // 沙箱里没有 GPU 也能跑；真实桌面上 Chromium 会自己选择合适的后端
                if (System.getProperty("dsh.jcef.noGpu") == "1" || System.getenv("DSH_JCEF_NO_GPU") == "1") b.addJcefArgs("--disable-gpu", "--disable-gpu-compositing")
                // 公网请求经本机路由代理（线路切换即时生效，见 DeskWebRouter）；回环地址 Chromium 默认不走代理
                b.addJcefArgs("--proxy-server=http://127.0.0.1:${DeskWebRouter.port}")
                // 不要 Chromium 自己的后台联网（组件更新、时间校准、安全浏览上报、Google 账号探测等）
                b.addJcefArgs("--disable-background-networking", "--disable-component-update", "--disable-sync", "--no-pings",
                    "--disable-domain-reliability", "--disable-client-side-phishing-detection", "--disable-features=OptimizationHints,MediaRouter,Translate",
                    "--no-default-browser-check", "--no-first-run")
                b.setAppHandler(object : MavenCefAppHandlerAdapter() {})
                val a = b.build()
                app = a
                state = St.Ready
                return a
            } catch (e: Throwable) {
                state = St.Failed(e.message ?: e.javaClass.simpleName)
                throw e
            }
        }
    }

    private fun install(platform: String) {
        val (size, sha) = PINS[platform] ?: throw IllegalStateException("no pin for $platform")
        val jar = localJar ?: download(platform, size, sha)
        if (localJar != null) verify(jar, size, sha)
        state = St.Extracting
        val dir = installDir
        dir.deleteRecursively(); dir.mkdirs()
        ZipInputStream(jar.inputStream().buffered(1 shl 16)).use { zin ->
            var e = zin.nextEntry
            while (e != null && !e.name.endsWith(".tar.gz")) e = zin.nextEntry
            if (e == null) throw IllegalStateException(L.t("组件包里没有 tar.gz", "No tar.gz in the component package"))
            TarGzExtractor.extractTarGZ(dir, zin)
        }
        if (!File(dir, "install.lock").createNewFile() && !File(dir, "install.lock").exists()) throw IllegalStateException("install.lock")
        if (localJar == null) jar.delete()
    }

    private fun verify(f: File, size: Long, sha: String) {
        if (f.length() != size) throw IllegalStateException(L.t("组件大小不对（${f.length()} ≠ $size）", "Component size mismatch (${f.length()} ≠ $size)"))
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val buf = ByteArray(1 shl 16); while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        if (got != sha) throw IllegalStateException(L.t("组件校验失败（SHA-256 不一致）", "Component checksum mismatch (SHA-256)"))
    }

    private fun download(platform: String, size: Long, sha: String): File {
        val part = File(DeskPaths.sub("jcef"), "jcef-natives-$platform-$JCEF_MAVEN.jar.part")
        val errors = mutableListOf<String>()
        for ((name, url) in mirrors(platform)) {
            try {
                state = St.Downloading(part.length().coerceAtMost(size), size, name)
                fetch(url, part, size, name)
                verify(part, size, sha)
                return part
            } catch (e: Exception) {
                errors += "$name: ${e.message ?: e.javaClass.simpleName}"
                // 校验失败或大小超出：这份不可信，删掉从下一个源重下；网络中断：保留，下一个源接着续传
                if (part.length() >= size || e.message?.contains("SHA-256") == true) part.delete()
            }
        }
        throw IllegalStateException(L.t("下载内嵌浏览器组件失败：", "Could not download the embedded browser component: ") + errors.joinToString("；"))
    }

    private fun fetch(url: String, part: File, size: Long, name: String) {
        var redirects = 0
        var u = url
        while (true) {
            val have = part.length()
            if (have >= size) return
            val c = URI(u).toURL().openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "DSH-Desktop")
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code in 300..399 && redirects++ < 5) { u = URI(u).resolve(c.getHeaderField("Location")).toString(); c.disconnect(); continue }
            val append = code == 206
            if (code != 200 && code != 206) { c.disconnect(); throw IllegalStateException("HTTP $code") }
            RandomAccessFile(part, "rw").use { raf ->
                if (append) raf.seek(have) else raf.setLength(0)
                var done = if (append) have else 0L
                c.inputStream.use { i ->
                    val buf = ByteArray(1 shl 16)
                    var last = 0L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        raf.write(buf, 0, n); done += n
                        if (done > size) throw IllegalStateException("too large")
                        val now = System.currentTimeMillis()
                        if (now - last > 200) { last = now; state = St.Downloading(done, size, name) }
                    }
                }
                state = St.Downloading(done, size, name)
                if (done < size) throw IllegalStateException(L.t("连接中断", "Connection dropped"))
            }
            return
        }
    }

    // 删掉已下载的组件与浏览数据（设置里「清理内嵌浏览器」）。正在使用时需重启本程序后才真正删除。
    fun uninstall(): Boolean {
        if (app != null) return false
        installDir.deleteRecursively(); cacheDir.deleteRecursively()
        File(DeskPaths.sub("jcef"), "jcef-natives-${platform}-$JCEF_MAVEN.jar.part").delete()
        state = St.Unknown; refresh()
        return true
    }
}
