package com.qdmz.dsh.screenshots

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.DrawerContent
import com.qdmz.dsh.ui.components.*
import com.qdmz.dsh.ui.screens.*
import com.qdmz.dsh.ui.theme.DshTheme
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 关键页面截图（浅色 + 深色）。只在 -PdshScreenshots=true 时运行：
 *   ./gradlew :app:testDebugUnitTest -PdshScreenshots=true --tests '*ScreenshotTest*'
 * 输出 app/build/screenshots/<名字>-<light|dark>.png。页面数据是写死的示例，不连宿主。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi", application = android.app.Application::class)
class ScreenshotTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val dir get() = System.getProperty("dsh.shotsDir") ?: "build/screenshots"

    @Before fun setup() {
        Assume.assumeTrue(System.getProperty("dsh.screenshots") == "true")
        AppState.initPrefsOnly(ctx)
        L.set(ctx, "zh")
    }

    private fun shot(name: String, modes: List<String> = listOf("light", "dark"), content: @Composable () -> Unit) {
        modes.forEach { m -> captureRoboImage("$dir/$name-$m.png") { DshTheme(m) { Surface(color = MaterialTheme.colorScheme.background) { content() } } } }
    }

    private fun j(s: String): JsonObject = DshJson.parseToJsonElement(s).jsonObject

    private val demoApi by lazy { DshApi(ApiClient(HostSession("demo-instance", "MacBook-Pro", credential = "x"), DeviceIdentity.generate("screenshot"))) }

    private val now get() = System.currentTimeMillis()

    @Test fun pair() = shot("01-pair") { PairScreen(null) }

    @Test fun drawer() = shot("02-drawer") { ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) { DrawerContent {} } }

    @Test fun home() = home2("03-home")

    private fun home2(name: String) = shot(name) {
        val d = HomeData(
            status = j("""{"name":"MacBook-Pro","os":"darwin","arch":"arm64","appVersion":"0.5.188"}"""), statusErr = null,
            missing = emptyList(), headless = false,
            today = j("""{"kpi":{"uncachedInputTokens":182000,"cacheReadTokens":940000,"cacheWriteTokens":12000,"outputTokens":64000,"turns":37}}"""),
            running = 2, pending = 1, sessions = 14,
        )
        ScreenScaffold(L.t("概览", "Overview"), navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } },
            actions = { IconButton(onClick = {}) { Icon(Icons.Default.Refresh, null) } }) { pad ->
            HomeContent(Modifier.padding(pad), d, false, "MacBook-Pro", null, false) {}
        }
    }

    private fun sessions(): List<JsonObject> = listOf(
        j("""{"sessionId":"s1","title":"${L.t("重构登录模块并补单元测试", "Refactor the login module and add unit tests")}","updatedAt":${now - 60_000},"cwd":"/Users/me/work/dsh-web","pinned":true,"lastMessage":{"role":"assistant","text":"${L.t("已经把 AuthService 拆成三个类，正在跑测试…", "Split AuthService into three classes, running tests…")}"}}"""),
        j("""{"sessionId":"s2","title":"${L.t("部署脚本：nginx 反代 WebSocket", "Deploy script: nginx WebSocket proxy")}","updatedAt":${now - 3_600_000},"cwd":"/srv/relay","pendingInteraction":"approval","lastMessage":{"role":"assistant","text":"${L.t("需要执行 sudo systemctl reload nginx，请审批。", "Needs to run sudo systemctl reload nginx — please approve.")}"}}"""),
        j("""{"sessionId":"s3","title":"${L.t("周报汇总", "Weekly report")}","updatedAt":${now - 86_400_000},"cwd":"/Users/me/notes","completed":true,"scheduled":true,"lastMessage":{"role":"user","text":"${L.t("把本周的提交按项目汇总成表格", "Summarize this week's commits per project as a table")}"}}"""),
        j("""{"sessionId":"s4","title":"${L.t("修复 Android 构建失败", "Fix the Android build failure")}","updatedAt":${now - 2 * 86_400_000},"cwd":"/Users/me/work/dsh-android-app","lastTurnError":{"message":"x"},"lastMessage":{"role":"assistant","text":"${L.t("Gradle 报 R8 缺少规则，见下方日志。", "Gradle reports missing R8 rules, see the log below.")}"}}"""),
        j("""{"sessionId":"s5","title":"","updatedAt":${now - 5 * 86_400_000},"lastMessage":{"role":"user","text":"hello"}}"""),
    )

    @Composable private fun SessionsPane() {
        ScreenScaffold("MacBook-Pro", subtitle = L.t("● 已连接", "● Connected"), navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } },
            actions = { IconButton(onClick = {}) { Icon(Icons.Default.Search, null) }; IconButton(onClick = {}) { Icon(Icons.Default.MoreVert, null) } },
            fab = { ExtendedFloatingActionButton(onClick = {}, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("新会话", "New session")) }) }) { pad ->
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                items(sessions()) { s -> SessionRow(s, null, {}, {}); HorizontalDivider(Modifier.padding(start = 16.dp)) }
            }
        }
    }

    @Test fun sessionsList() = shot("04-sessions") { SessionsPane() }

    private fun messages(): List<JsonObject> = listOf(
        j("""{"id":"m1","role":"user","text":"${L.t("帮我看看为什么 Release 构建在 R8 阶段失败，给出修复。", "Why does the release build fail at the R8 step? Please fix it.")}","time":${now - 600_000}}"""),
        j("""{"id":"m2","role":"assistant","time":${now - 560_000},"turnProcess":{"count":4,"steps":[{"kind":"tool","name":"bash","summary":"./gradlew assembleRelease","state":"done"},{"kind":"think","summary":"${L.t("分析缺失类", "Analyse missing classes")}"},{"kind":"tool","name":"read_file","summary":"proguard-rules.pro","state":"done"},{"kind":"tool","name":"edit_file","summary":"proguard-rules.pro","state":"done"}]},"blocks":[{"type":"tool-call","name":"edit_file","state":"done"}],"text":"${L.t("原因是 **kotlinx.serialization** 的序列化器被 R8 移除了。在 `proguard-rules.pro` 里加上：", "The **kotlinx.serialization** serializers were stripped by R8. Add this to `proguard-rules.pro`:")}\n\n```proguard\n-keep class com.qdmz.dsh.core.** { *; }\n-keepclassmembers class **${'$'}${'$'}serializer { *; }\n```\n\n${L.t("然后重新构建即可：", "Then rebuild:")}\n\n${L.t("1. 清理缓存", "1. Clean the cache")}\n${L.t("2. 运行 ", "2. Run ")}`./gradlew :app:assembleRelease`"}"""),
        j("""{"id":"m3","kind":"compaction","text":"${L.t("保留最近 20 条", "kept the last 20")}"}"""),
        j("""{"id":"m4","role":"user","text":"${L.t("好的，顺便把版本号改成 1.0.9", "OK, and bump the version to 1.0.9")}","time":${now - 120_000}}"""),
        j("""{"id":"m5","kind":"turn-error","message":"${L.t("模型请求超时（504），已自动重试 1 次", "Model request timed out (504), retried once")}"}"""),
    )

    @Composable private fun ChatPane(running: Boolean = true) {
        ScreenScaffold("${L.t("修复 Android 构建失败", "Fix the Android build failure")}", subtitle = listOf(L.t("运行中", "Running"), "deepseek-v3.2 · high").joinToString(" · "),
            actions = { IconButton(onClick = {}) { Icon(Icons.Default.SmartToy, null) }; IconButton(onClick = {}) { Icon(Icons.Default.MoreVert, null) } }) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(messages()) { m -> MessageItem(m, demoApi, "s4", {}, {}) }
                }
                ChatInputBar(input = "", onInput = {}, running = running, isSub = false, steer = false, onSteer = {}, listening = false, partial = "",
                    onVoice = {}, showStop = running, stopping = false, canSend = false, onPickImage = {}, onPickFile = {}, onStop = {}, onSend = {})
            }
        }
    }

    @Test fun chat() = shot("05-chat") { ChatPane() }

    @Test fun chatEnglish() {
        L.set(ctx, "en")
        shot("05-chat-en") { ChatPane(running = false) }
        L.set(ctx, "zh")
    }

    /** README.en 用的英文版（浅色 + 深色）。 */
    @Test fun englishSet() {
        L.set(ctx, "en")
        shot("02-drawer-en") { ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) { DrawerContent {} } }
        shot("04-sessions-en") { SessionsPane() }
        shot("06-settings-en") { SettingsScreen() }
        shot("07-credentials-install-en", listOf("dark")) {
            val h = CompanionHandle().apply { phase = CompPhase.NotInstalled }
            ScreenScaffold("Credentials", subtitle = "Passwords never reach the AI · biometric-protected", navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } }) { pad ->
                Box(Modifier.padding(pad)) { CompanionGate(h, "Credentials (server side)", listOf("credentials", "browser")) {} }
            }
        }
        L.set(ctx, "zh")
    }

    @Test fun homeEnglish() {
        L.set(ctx, "en")
        home2("03-home-en")
        L.set(ctx, "zh")
    }

    @Test fun settings() = shot("06-settings") { SettingsScreen() }

    @Test fun credentialsNotInstalled() = shot("07-credentials-install") {
        val h = CompanionHandle().apply { phase = CompPhase.NotInstalled }
        ScreenScaffold(L.t("凭据", "Credentials"), subtitle = L.t("密码不经过 AI · 生物识别保护", "Passwords never reach the AI · biometric-protected"),
            navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } }) { pad ->
            Box(Modifier.padding(pad)) { CompanionGate(h, L.t("凭据（服务器端）", "Credentials (server side)"), listOf("credentials", "browser")) {} }
        }
    }

    @Test fun credentialsList() = shot("08-credentials") {
        ScreenScaffold(L.t("凭据", "Credentials"), subtitle = L.t("密码不经过 AI · 生物识别保护", "Passwords never reach the AI · biometric-protected"),
            navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } },
            fab = { ExtendedFloatingActionButton(onClick = {}, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("添加凭据", "Add credential")) }) }) { pad ->
            Column(Modifier.padding(pad)) {
                InfoBanner(L.t("凭据 MCP 已加到 DSH（服务器名 credentials）：agent 用 list_sites 查看站点、fill_login 在服务器浏览器里登录，看不到密码。", "The credentials MCP is in DSH."), "ok")
                InfoBanner(L.t("服务器浏览器没有运行：fill_login 需要它（扩展包 --browser 模块）。凭据仍可保存。", "The server browser isn't running."), "warn")
                CredRow("github.com", "qdmz", "both", true, "") {}
                CredRow("console.aliyun.com", "ops@example.com", "server", false, L.t("未同步到服务器", "Not synced to server")) {}
                CredRow("mail.example.com", "me", "phone", false, "") {}
                SectionHeader(L.t("只在服务器上（别的手机添加或本机重装前）", "Only on the server"))
                CredRow("render.com", "admin", "server", false, "") {}
            }
        }
    }

    @Test fun components() = shot("09-components") {
        ScreenScaffold(L.t("组件", "Components")) { pad ->
            Column(Modifier.padding(pad)) {
                SectionHeader(L.t("提示条", "Banners"))
                InfoBanner(L.t("这是一条提示信息：扩展包已连接。", "Info banner"), "info")
                InfoBanner(L.t("操作成功，已保存到服务器。", "Success"), "ok") { TextButton(onClick = {}) { Text(L.t("查看", "View")) } }
                InfoBanner(L.t("宿主缺少设置服务，部分功能只读。", "Warning"), "warn")
                InfoBanner(L.t("连不上宿主的扩展包：preview-timeout", "Error"), "error")
                SectionHeader(L.t("状态", "Status")) { TextButton(onClick = {}) { Text(L.t("全部", "All")) } }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusChip(L.t("在线", "Online"), ok = true); StatusChip(L.t("离线", "Offline"), ok = false); StatusChip(L.t("未知", "Unknown")); Tag("2FA"); AiLabel()
                }
                NavRow(Icons.Default.Extension, L.t("插件管理", "Plugins"), L.t("已安装 12 个 · 2 个可更新", "12 installed")) {}
                NavRow(Icons.Default.Hub, L.t("模型与渠道", "Models"), "deepseek-v3.2") {}
                Row(Modifier.padding(horizontal = 8.dp)) {
                    StatCard(L.t("运行中", "Running"), "2", Modifier.weight(1f).padding(4.dp), icon = Icons.Default.PlayCircle)
                    StatCard(L.t("今日 Token", "Tokens"), "1.2M", Modifier.weight(1f).padding(4.dp), icon = Icons.Default.DataUsage)
                }
                EmptyBox(L.t("还没有会话，点右下角新建", "No sessions yet"))
            }
        }
    }

    @Test fun errorCard() = shot("10-error") {
        ScreenScaffold(L.t("插件管理", "Plugins")) { pad ->
            Box(Modifier.padding(pad)) { ErrorBox(L.t("HTTP 503 · plugin-market-unavailable · /plugin/market", "HTTP 503"), ApiError(503, "plugin-market-unavailable", "plugin market unavailable")) {} }
        }
    }

    @Test @Config(sdk = [35], qualifiers = "w1280dp-h800dp-xhdpi", application = android.app.Application::class)
    fun tablet() = shot("11-tablet") {
        Row(Modifier.fillMaxSize()) {
            PermanentDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(264.dp).fillMaxHeight()) { DrawerContent {} }
            Box(Modifier.weight(0.4f)) { SessionsPane() }
            VerticalDivider()
            Box(Modifier.weight(0.6f)) { ChatPane() }
        }
    }
}
