package com.qdmz.dsh.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qdmz.dsh.ui.L
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.util.zip.ZipInputStream

// 本机语音识别（0.5.1）：宿主（DSH）没有语音识别服务或识别失败时的本地回退。
// 用 Vosk（Apache-2.0，离线、免费）：
// - 原生库取自 Maven 上的 com.alphacephei:vosk:0.3.45（jar 里带 linux-x86-64 / win32-x86-64 的 libvosk），
//   只在用户第一次要用时下载（约 25 MB），解出本平台的文件后删掉 jar；不随安装包分发。
// - 模型：vosk-model-small-cn-0.22（中文，约 42 MB）、vosk-model-small-en-us-0.15（英文，约 39 MB），按需下载其一。
// - 国内镜像优先（阿里云 / 华为云 / 腾讯云 Maven；hf-mirror），再官方源；大小 + SHA-256 固定在 PINS，断点续传。
// - 经 JNA 直接调 libvosk 的 C 接口（不用 vosk 的 Java 类），录音仍是 16 kHz / 16-bit / 单声道 PCM，边录边出半句。
// 其它平台（Windows ARM、Linux arm64、32 位等）没有可下载的原生库：界面明确提示；开发 / 离线可用 DSH_VOSK_LIB 指定 libvosk 路径。
object DeskVosk {
    const val VOSK_VERSION = "0.3.45"

    data class Pin(val size: Long, val sha256: String)
    data class ModelInfo(val lang: String, val dir: String, val pin: Pin, val sources: List<Pair<String, String>>, val label: String)

    // 原生库 jar（与 Maven Central 原件逐字节一致，阿里云 / 华为云镜像已核对）。
    val RUNTIME_PIN = Pin(25_861_916L, "9e38e96e4448a41d889bb254b2f8424945554945c6e77e1cd97a3d8633fac2ba")

    val MODELS: List<ModelInfo> = listOf(
        ModelInfo("zh", "vosk-model-small-cn-0.22", Pin(43_898_754L, "3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba"),
            modelSources("vosk-model-small-cn-0.22.zip", "asr/cn"), "中文（vosk-model-small-cn-0.22）"),
        ModelInfo("en", "vosk-model-small-en-us-0.15", Pin(41_205_931L, "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"),
            modelSources("vosk-model-small-en-us-0.15.zip", "asr/en"), "English (vosk-model-small-en-us-0.15)"),
    )

    private fun modelSources(zip: String, csuDir: String): List<Pair<String, String>> = listOf(
        "hf-mirror" to "https://hf-mirror.com/localstack/vosk-models/resolve/main/$zip",
        "hf-mirror (2)" to "https://hf-mirror.com/csukuangfj/vosk-models/resolve/main/$csuDir/$zip",
        "alphacephei.com" to "https://alphacephei.com/vosk/models/$zip",
        "Hugging Face" to "https://huggingface.co/localstack/vosk-models/resolve/main/$zip",
    )

    fun runtimeSources(): List<Pair<String, String>> {
        val path = "com/alphacephei/vosk/$VOSK_VERSION/vosk-$VOSK_VERSION.jar"
        return listOf(
            L.t("阿里云镜像", "Aliyun mirror") to "https://maven.aliyun.com/repository/public/$path",
            L.t("华为云镜像", "Huawei Cloud mirror") to "https://repo.huaweicloud.com/repository/maven/$path",
            L.t("腾讯云镜像", "Tencent Cloud mirror") to "https://mirrors.cloud.tencent.com/nexus/repository/maven-public/$path",
            "Maven Central" to "https://repo.maven.apache.org/maven2/$path",
        )
    }

    // jar 里各平台目录下要解出的文件（Windows 的 libvosk.dll 依赖同目录的 MinGW 运行库，按顺序先加载）。
    val NATIVE_FILES: Map<String, List<String>> = mapOf(
        "linux-x86-64" to listOf("libvosk.so"),
        "win32-x86-64" to listOf("libwinpthread-1.dll", "libgcc_s_seh-1.dll", "libstdc++-6.dll", "libvosk.dll"),
    )

    fun platformOf(osName: String, arch: String): String? {
        val os = osName.lowercase(); val a = arch.lowercase()
        val x64 = a == "amd64" || a == "x86_64"
        return when {
            os.contains("win") && x64 -> "win32-x86-64"
            os.contains("linux") && x64 -> "linux-x86-64"
            else -> null
        }
    }

    val platform: String? by lazy { platformOf(System.getProperty("os.name").orEmpty(), System.getProperty("os.arch").orEmpty()) }
    private val overrideLib: File? get() = (System.getProperty("dsh.vosk.lib") ?: System.getenv("DSH_VOSK_LIB"))?.let { File(it) }?.takeIf { it.isFile }

    val root: File get() = DeskPaths.sub("vosk")
    val runtimeDir: File get() = File(root, "runtime-$VOSK_VERSION")
    fun modelDir(m: ModelInfo): File = File(File(root, "models"), m.dir)

    sealed interface St {
        data class Unsupported(val why: String) : St
        data object Idle : St
        data class Downloading(val what: String, val done: Long, val total: Long, val source: String) : St
        data class Extracting(val what: String) : St
        data class Failed(val msg: String) : St
    }

    var state by mutableStateOf<St>(St.Idle); private set

    // 界面请求：宿主不能识别、本机也没装组件时，聊天页设它，RootDesk 弹出下载对话框。
    var prompt by mutableStateOf<String?>(null)

    fun supported(): Boolean = overrideLib != null || platform != null

    fun unsupportedText(): String = L.t(
        "这台电脑（${System.getProperty("os.name")} ${System.getProperty("os.arch")}）没有可用的本机语音识别组件（只支持 Windows x64 与 Linux x64）。请在 DSH 宿主上开启语音识别服务。",
        "No on-device speech recognition for this computer (${System.getProperty("os.name")} ${System.getProperty("os.arch")}); only Windows x64 and Linux x64 are supported. Turn on speech recognition in DSH on the host.")

    fun runtimeInstalled(): Boolean {
        if (overrideLib != null) return true
        val p = platform ?: return false
        return File(runtimeDir, "install.ok").isFile && NATIVE_FILES[p]!!.all { File(runtimeDir, it).isFile }
    }

    fun modelInstalled(m: ModelInfo): Boolean = File(modelDir(m), ".dsh-ok").isFile

    fun modelFor(lang: String): ModelInfo = MODELS.firstOrNull { it.lang == lang } ?: MODELS.first()

    // 界面语言对应的模型优先，其次任何已装的模型；都没有时 null。
    fun readyModel(preferLang: String): ModelInfo? {
        if (!supported() || !runtimeInstalled()) return null
        val want = modelFor(preferLang)
        if (modelInstalled(want)) return want
        return MODELS.firstOrNull { modelInstalled(it) }
    }

    fun installedBytes(): Long = if (root.exists()) root.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L

    // 下载（若需要）原生库与指定语言模型。阻塞，放 IO 线程。
    @Synchronized
    fun install(m: ModelInfo) {
        try {
            if (!supported()) throw IllegalStateException(unsupportedText())
            if (!runtimeInstalled()) installRuntime(platform!!)
            if (!modelInstalled(m)) installModel(m)
            state = St.Idle
        } catch (e: Throwable) {
            state = St.Failed(e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    private fun installRuntime(p: String) {
        val what = L.t("语音识别引擎", "Speech engine")
        val part = File(root, "vosk-$VOSK_VERSION.jar.part")
        val jar = DeskFetch.download(runtimeSources(), part, RUNTIME_PIN.size, RUNTIME_PIN.sha256) { d, t, s -> state = St.Downloading(what, d, t, s) }
        state = St.Extracting(what)
        val dir = runtimeDir
        dir.deleteRecursively(); dir.mkdirs()
        val want = NATIVE_FILES[p]!!.map { "$p/$it" }.toSet()
        var got = 0
        ZipInputStream(jar.inputStream().buffered(1 shl 16)).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                if (e.name in want) { File(dir, e.name.substringAfter('/')).outputStream().use { zin.copyTo(it) }; got++ }
                e = zin.nextEntry
            }
        }
        if (got != want.size) throw IllegalStateException(L.t("引擎包里缺少本平台文件", "Engine package lacks files for this platform"))
        File(dir, "install.ok").writeText(VOSK_VERSION)
        jar.delete()
    }

    private fun installModel(m: ModelInfo) {
        val what = m.label
        val part = File(root, "${m.dir}.zip.part")
        val zip = DeskFetch.download(m.sources, part, m.pin.size, m.pin.sha256) { d, t, s -> state = St.Downloading(what, d, t, s) }
        state = St.Extracting(what)
        val base = File(root, "models").apply { mkdirs() }
        val target = modelDir(m)
        target.deleteRecursively()
        val canon = base.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered(1 shl 16)).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                val out = File(base, e.name)
                if (!out.canonicalPath.startsWith(canon)) throw IllegalStateException("bad zip entry ${e.name}")
                if (e.isDirectory) out.mkdirs() else { out.parentFile.mkdirs(); out.outputStream().use { zin.copyTo(it) } }
                e = zin.nextEntry
            }
        }
        if (!File(target, "am/final.mdl").isFile) throw IllegalStateException(L.t("模型包内容不对", "Unexpected model package layout"))
        File(target, ".dsh-ok").writeText(m.pin.sha256)
        zip.delete()
    }

    // 删掉全部本机语音组件（引擎 + 模型 + 未下完的文件）。
    @Synchronized
    fun uninstall() {
        closeModel()
        root.deleteRecursively()
        state = St.Idle
    }

    // ---- 原生接口（vosk_api.h 的子集）----
    @Suppress("FunctionName")
    interface VoskLib : Library {
        fun vosk_set_log_level(level: Int)
        fun vosk_model_new(path: ByteArray): Pointer?
        fun vosk_model_free(model: Pointer)
        fun vosk_recognizer_new(model: Pointer, sampleRate: Float): Pointer?
        fun vosk_recognizer_accept_waveform(rec: Pointer, data: ByteArray, length: Int): Int
        fun vosk_recognizer_result(rec: Pointer): Pointer?
        fun vosk_recognizer_partial_result(rec: Pointer): Pointer?
        fun vosk_recognizer_final_result(rec: Pointer): Pointer?
        fun vosk_recognizer_free(rec: Pointer)
    }

    @Volatile private var lib: VoskLib? = null
    private var loadedModel: Pair<String, Pointer>? = null

    @Synchronized
    fun library(): VoskLib {
        lib?.let { return it }
        val l: VoskLib = overrideLib?.let { Native.load(it.absolutePath, VoskLib::class.java) } ?: run {
            val p = platform ?: throw IllegalStateException(unsupportedText())
            val files = NATIVE_FILES[p]!!
            // Windows：先按绝对路径加载 MinGW 依赖，libvosk.dll 才能在自己目录之外被找到
            files.dropLast(1).forEach { System.load(File(runtimeDir, it).absolutePath) }
            Native.load(File(runtimeDir, files.last()).absolutePath, VoskLib::class.java)
        }
        l.vosk_set_log_level(-1)
        lib = l
        return l
    }

    // 模型路径交给 C 接口：Windows 上 Kaldi 用 ANSI 代码页打开文件，路径里有中文（用户名）时改用 8.3 短路径。
    private fun nativePath(dir: File): ByteArray {
        var path = dir.absolutePath
        if (DeskPaths.isWindows && path.any { it.code > 127 }) {
            try {
                val buf = CharArray(1024)
                val n = com.sun.jna.platform.win32.Kernel32.INSTANCE.GetShortPathName(path, buf, buf.size)
                if (n in 1 until buf.size) path = String(buf, 0, n)
            } catch (_: Throwable) {}
            if (path.any { it.code > 127 }) throw IllegalStateException(L.t("模型目录路径含非 ASCII 字符且系统没有短路径，无法加载：$path",
                "The model folder path has non-ASCII characters and no short path: $path"))
        }
        return path.toByteArray(Charsets.UTF_8) + 0
    }

    @Synchronized
    private fun model(m: ModelInfo): Pointer {
        loadedModel?.let { (d, ptr) -> if (d == m.dir) return ptr }
        closeModel()
        val l = library()
        val ptr = l.vosk_model_new(nativePath(modelDir(m))) ?: throw IllegalStateException(L.t("模型加载失败：", "Could not load model: ") + m.dir)
        loadedModel = m.dir to ptr
        return ptr
    }

    @Synchronized
    private fun closeModel() {
        loadedModel?.let { (_, ptr) -> try { lib?.vosk_model_free(ptr) } catch (_: Throwable) {} }
        loadedModel = null
    }

    // 一次识别（边喂 PCM 边取半句，最后 finish 出整句）。不是线程安全的，一次只在一个协程里用。
    class Session internal constructor(private val l: VoskLib, private var rec: Pointer?, private val zh: Boolean) {
        private val done = StringBuilder()

        // 喂入 16 kHz / 16-bit / 单声道小端 PCM，返回目前为止的文字（含未定稿的半句）。
        fun accept(pcm: ByteArray, len: Int = pcm.size): String {
            val r = rec ?: return done.toString()
            val data = if (len == pcm.size) pcm else pcm.copyOf(len)
            if (l.vosk_recognizer_accept_waveform(r, data, len) == 1) {
                // 一句结束（检测到停顿）：取这一句，识别器自动开始下一句
                append(field(read(l.vosk_recognizer_result(r)), "text"))
                return done.toString()
            }
            return join(done.toString(), field(read(l.vosk_recognizer_partial_result(r)), "partial"))
        }

        fun finish(): String {
            val r = rec ?: return done.toString()
            append(field(read(l.vosk_recognizer_final_result(r)), "text"))
            close()
            return done.toString()
        }

        fun close() { rec?.let { try { l.vosk_recognizer_free(it) } catch (_: Throwable) {} }; rec = null }

        private fun append(t: String) { val s = tidy(t, zh); if (s.isNotEmpty()) { if (done.isNotEmpty() && !zh) done.append(' '); done.append(s) } }
        private fun join(a: String, b: String): String { val s = tidy(b, zh); return if (a.isEmpty()) s else if (s.isEmpty()) a else if (zh) a + s else "$a $s" }
        private fun read(p: Pointer?): String = p?.getString(0, "UTF-8") ?: ""
    }

    fun open(m: ModelInfo): Session {
        val l = library()
        val ptr = model(m)
        val rec = l.vosk_recognizer_new(ptr, 16000f) ?: throw IllegalStateException("vosk_recognizer_new")
        return Session(l, rec, m.lang == "zh")
    }

    // 整段 PCM 识别（宿主识别失败后用同一段录音回退）。
    fun transcribe(m: ModelInfo, pcm: ByteArray): String {
        val s = open(m)
        try {
            var off = 0
            val chunk = 8000
            while (off < pcm.size) { val n = minOf(chunk, pcm.size - off); s.accept(pcm.copyOfRange(off, off + n)); off += n }
            return s.finish()
        } finally { s.close() }
    }

    internal fun field(json: String, key: String): String = try {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        (o[key] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    } catch (_: Exception) { "" }

    private val cjkGap = Regex("(?<=[\\u3400-\\u9fff\\uf900-\\ufaff])\\s+(?=[\\u3400-\\u9fff\\uf900-\\ufaff])")

    // 中文模型按词输出、词间有空格：去掉汉字之间的空格。
    fun tidy(t: String, zh: Boolean): String = t.trim().let { if (zh) it.replace(cjkGap, "") else it }
}
