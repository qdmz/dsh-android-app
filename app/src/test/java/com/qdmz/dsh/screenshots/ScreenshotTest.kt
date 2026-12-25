@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.qdmz.dsh.screenshots

import android.content.Context
import androidx.compose.foundation.background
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
        modes.forEach { m -> captureRoboImage("$dir/$name-$m.png") { DshTheme(m) { Surface(color = MaterialTheme.colorScheme.background) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().then(androidx.compose.ui.Modifier.background(com.qdmz.dsh.ui.theme.DshBg.brush()))) { content() } } } } }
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

    /* ── 消息通道（v1.0.10） ── */

    private fun mcInfo() = MobileChannelsApi.parseInfo(j("""{"ok":true,"version":"0.2.0","apiVersion":1,"mode":"embedded","kinds":[
        {"kind":"wecom","label":"企业微信","maturity":"stable","login":"both","capabilities":{"proactive":true}},
        {"kind":"feishu","label":"飞书","maturity":"stable","login":"both","capabilities":{"proactive":true}},
        {"kind":"wechat","label":"微信 ClawBot","maturity":"beta","login":"qr","capabilities":{"proactive":true,"window":"24h"}},
        {"kind":"dingtalk","label":"钉钉","maturity":"beta","login":"credentials","capabilities":{"proactive":true}},
        {"kind":"telegram","label":"Telegram","maturity":"beta","login":"credentials","capabilities":{"proactive":true,"proxy":true,"approvalButtons":true}},
        {"kind":"qq","label":"QQ 机器人","maturity":"external","login":"external","external":{"package":"@tencent-connect/dsh-qqbot","integration":"qqbot"}}],
        "features":["qr-login","qr-pin","approvals","logs"],"approvals":{"mode":"im","pending":1}}"""))

    private fun mcChannels() = listOf(
        """{"id":"wx1","kind":"wechat","label":"${L.t("我的微信", "My WeChat")}","enabled":true,"status":{"state":"online","window":{"open":true}},"access":{"mode":"pairing","owners":1},"counters":{"in":128,"out":131,"err":0},"sessions":3,"pendingApprovals":1}""",
        """{"id":"wecom-1","kind":"wecom","label":"${L.t("研发群机器人", "Dev team bot")}","enabled":true,"status":{"state":"online"},"access":{"mode":"allowlist","owners":1,"allowed":6},"counters":{"in":56,"out":58,"err":1},"sessions":5,"pendingApprovals":0}""",
        """{"id":"feishu-1","kind":"feishu","label":"${L.t("飞书助手", "Feishu assistant")}","enabled":true,"status":{"state":"reconnecting","hint":"${L.t("网络波动，正在重连", "Network hiccup, reconnecting")}"},"access":{"mode":"pairing"},"counters":{"in":12,"out":12,"err":0},"sessions":1,"pendingApprovals":0}""",
        """{"id":"tg-1","kind":"telegram","label":"Telegram","enabled":false,"status":{"state":"stopped"},"access":{"mode":"pairing"},"counters":{"in":0,"out":0,"err":0},"sessions":0,"pendingApprovals":0}""",
        """{"id":"dt-1","kind":"dingtalk","label":"${L.t("钉钉值班", "DingTalk on-call")}","enabled":true,"status":{"state":"needs_login","hint":"${L.t("填写 AppKey / AppSecret", "Enter AppKey / AppSecret")}"},"access":{"mode":"pairing"},"counters":{"in":0,"out":0,"err":0},"sessions":0,"pendingApprovals":0}""",
    ).map { MobileChannelsApi.parseChannel(j(it)) }

    private fun mcApprovals() = listOf(MobileChannelsApi.parseApproval(j("""{"id":"a1","channelId":"wx1","sessionId":"ch-1","toolName":"bash","reason":"sudo systemctl restart nginx","createdAt":${now - 40_000},"expiresAt":${now + 560_000}}""")))
    private fun mcRecent() = listOf(
        MobileChannelsApi.parseApproval(j("""{"id":"a0","channelId":"wecom-1","toolName":"write_file","outcome":"allowed-once","decidedBy":"im:zhang","createdAt":${now - 3_600_000}}""")),
        MobileChannelsApi.parseApproval(j("""{"id":"a9","channelId":"wx1","toolName":"bash","outcome":"rejected","decidedBy":"app","createdAt":${now - 7_200_000}}""")),
    )

    @Composable private fun McFrame(tab: Int, d: McData) {
        ScreenScaffold(L.t("消息通道", "Message channels"), subtitle = if (d.probe is ChannelsProbe.Ready) "dsh-mobile-channels v0.2.0 · embedded" else null, navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } },
            actions = { IconButton(onClick = {}) { Icon(Icons.Default.Refresh, null) } },
            fab = { if (tab == 0 && d.probe is ChannelsProbe.Ready) ExtendedFloatingActionButton(onClick = {}, icon = { Icon(Icons.Default.Add, null) }, text = { Text(L.t("添加通道", "Add channel")) }) }) { pad ->
            Box(Modifier.padding(pad)) { MsgChannelsContent(d, tab, {}, emptyList(), emptySet(), false, {}, {}, { _, _ -> }, { _, _ -> }) }
        }
    }

    @Test fun msgChannelsInstall() = shot("12-msgchannels-install") {
        McFrame(0, McData(ChannelsProbe.NotInstalled("HTTP 404 · service-unknown 没有登记这个服务：dsh-mobile-channels", PluginPresence.Absent, null)))
    }

    @Test fun msgChannelsNotRegistered() = shot("12b-msgchannels-not-registered") {
        McFrame(0, McData(ChannelsProbe.NotInstalled("HTTP 404 · service-unknown 没有登记这个服务：dsh-mobile-channels", PluginPresence.Loaded, "mobile")))
    }

    @Test fun qqBotBind() = shot("18-qqbot-bind") {
        val s = QqStatus.parse(j("""{"ok":true,"configurable":true,"integration":{"state":"needs-config","installed":true,"loaded":true,"version":"0.5.6","profile":"mobile","runningProfile":"mobile"},"bind":{"phase":"waiting","url":"https://q.qq.com/qqbot/openclaw/connect.html?task_id=demo","issuedAt":1}}"""))
        ScreenScaffold(L.t("QQ 机器人", "QQ bot"), subtitle = L.t("腾讯官方插件", "Tencent official plugin") + " · 0.5.6") { pad -> Box(Modifier.padding(pad)) { QqBotContent(QqView.Ready(s, "0.2.3"), null, false, null, {}, { _, _ -> }, {}, {}, {}, {}, {}) } }
    }

    @Test fun qqBotUpgrade() = shot("20-qqbot-upgrade") {
        // 用户真机的情况：服务器上消息通道插件 0.2.0（没有 /integrations/qqbot/* 接口），官方 QQ 插件 0.5.6 已在 mobile profile 加载
        val s = QqStatus.parse(j("""{"ok":true,"integration":{"state":"needs-config","installed":true,"loaded":true,"version":"0.5.6","profile":"mobile","hint":"已加载，但还没配置 AppID / AppSecret"}}"""))
        ScreenScaffold(L.t("QQ 机器人", "QQ bot"), subtitle = L.t("腾讯官方插件", "Tencent official plugin") + " · 0.5.6") { pad -> Box(Modifier.padding(pad)) { QqBotContent(QqView.PluginTooOld("0.2.0", s), null, false, null, {}, { _, _ -> }, {}, {}, {}, {}, {}) } }
    }

    @Test fun qqBotIdle() = shot("21-qqbot-generate") {
        val s = QqStatus.parse(j("""{"ok":true,"configurable":true,"integration":{"state":"needs-config","installed":true,"loaded":true,"version":"0.5.6","profile":"mobile"},"bind":{"phase":"idle"}}"""))
        ScreenScaffold(L.t("QQ 机器人", "QQ bot"), subtitle = L.t("腾讯官方插件", "Tencent official plugin") + " · 0.5.6") { pad -> Box(Modifier.padding(pad)) { QqBotContent(QqView.Ready(s, "0.2.3"), null, false, null, {}, { _, _ -> }, {}, {}, {}, {}, {}) } }
    }

    @Test fun qqBotError() = shot("22-qqbot-error") {
        val s = QqStatus.parse(j("""{"ok":true,"configurable":false,"integration":{"state":"needs-config","installed":true,"loaded":true,"version":"0.5.6","profile":"mobile"},"bind":null,"bindError":{"code":"qqbot/unauthorized","message":"DSH 拒绝了配置请求（HTTP 401）"}}"""))
        ScreenScaffold(L.t("QQ 机器人", "QQ bot"), subtitle = L.t("腾讯官方插件", "Tencent official plugin") + " · 0.5.6") { pad -> Box(Modifier.padding(pad)) { QqBotContent(QqView.Ready(s, "0.2.3"), null, false, "HTTP 502 · qqbot/unreachable · connect ECONNREFUSED 127.0.0.1:3080", {}, { _, _ -> }, {}, {}, {}, {}, {}) } }
    }

    @Test fun qqBotBound() = shot("19-qqbot-bound") {
        val s = QqStatus.parse(j("""{"ok":true,"configurable":true,"integration":{"state":"active","installed":true,"loaded":true,"version":"0.5.6","profile":"mobile"},"bind":{"phase":"bound","appId":"102000000","connection":{"state":"online","since":1,"ping":42}},"config":{"appId":"102000000","requireMention":true,"streaming":true,"messageHandlingMode":"queue","access":{"c2cMode":"allowlist","groupMode":"open","commandMode":"open"}}}"""))
        ScreenScaffold(L.t("QQ 机器人", "QQ bot"), subtitle = L.t("腾讯官方插件", "Tencent official plugin") + " · 0.5.6") { pad -> Box(Modifier.padding(pad)) { QqBotContent(QqView.Ready(s, "0.2.3"), null, false, null, {}, { _, _ -> }, {}, {}, {}, {}, {}) } }
    }

    @Test fun msgChannelsList() = shot("13-msgchannels") {
        McFrame(0, McData(ChannelsProbe.Ready(mcInfo()), mcChannels(), mcApprovals(), mcRecent()))
    }

    @Test fun msgChannelsApprovals() = shot("14-msgchannels-approvals") {
        McFrame(1, McData(ChannelsProbe.Ready(mcInfo()), mcChannels(), mcApprovals(), mcRecent()))
    }

    @Test fun msgChannelWechat() = shot("15-msgchannel-wechat") {
        val c = mcChannels()[0]
        val d = McDetail(c, j("""{}"""), listOf("botToken"), listOf(j("""{"routeKey":"wx1:p2p:o9x","sessionId":"ch-1","title":"${L.t("微信 · 主人", "WeChat · owner")}","lastAt":${now - 300_000}}""")), emptyList(), j("""{"mode":"pairing"}"""))
        val login = ChannelLogin("needs_pin", "https://liteapp.weixin.qq.com/q/7GiQu1?qrcode=demo&bot_type=3", now + 300_000, 0, L.t("请在微信里确认，并输入手机上显示的数字", "Confirm in WeChat and enter the number shown"), "")
        ScreenScaffold(c.label, subtitle = L.t("微信 ClawBot", "WeChat ClawBot") + " · wx1") { pad ->
            Box(Modifier.padding(pad)) { McDetailContent(d, mcInfo().kind("wechat"), login, null, false, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, { _, _, _ -> }, {}) }
        }
    }

    @Test fun msgChannelWecomConfig() = shot("16-msgchannel-wecom") {
        val c = mcChannels()[1]
        val d = McDetail(c, j("""{"welcome":"${L.t("你好，我是 DSH", "Hi, I'm DSH")}"}"""), listOf("botId", "secret"), emptyList(), emptyList(), j("""{"mode":"allowlist"}"""))
        ScreenScaffold(c.label, subtitle = L.t("企业微信", "WeCom") + " · wecom-1") { pad ->
            Box(Modifier.padding(pad)) { McDetailContent(d, mcInfo().kind("wecom"), null, j("""{"code":"82204009","expiresAt":${now + 600_000}}"""), false, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, { _, _, _ -> }, {}) }
        }
    }

    @Test fun msgChannelTelegram() = shot("17-msgchannel-telegram") {
        val c = MobileChannelsApi.parseChannel(j("""{"id":"tg-1","kind":"telegram","label":"Telegram","enabled":true,"status":{"state":"online","username":"dsh_helper_bot","botId":"7311","privacyMode":true,"proxy":"socks5://***@10.0.0.2:1080"},"access":{"mode":"pairing","owners":1},"counters":{"in":9,"out":9,"err":0},"sessions":1,"pendingApprovals":0}"""))
        val d = McDetail(c, j("""{"proxy":"socks5://***@10.0.0.2:1080","proxyHasAuth":true,"parseMode":"html"}"""), listOf("botToken", "proxy"), emptyList(), emptyList(), j("""{"mode":"pairing"}"""))
        ScreenScaffold(c.label, subtitle = "Telegram · tg-1") { pad ->
            Box(Modifier.padding(pad)) { McDetailContent(d, mcInfo().kind("telegram"), null, null, false, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, { _, _, _ -> }, {}) }
        }
    }

    @Test fun msgChannelsEnglish() {
        L.set(ctx, "en")
        shot("13-msgchannels-en") { McFrame(0, McData(ChannelsProbe.Ready(mcInfo()), mcChannels(), mcApprovals(), mcRecent())) }
        shot("12-msgchannels-install-en", listOf("dark")) { McFrame(0, McData(ChannelsProbe.NotInstalled(""))) }
        shot("17-msgchannel-telegram-en", listOf("light")) {
            val c = MobileChannelsApi.parseChannel(j("""{"id":"tg-1","kind":"telegram","label":"Telegram","enabled":true,"status":{"state":"online","username":"dsh_helper_bot","proxy":"socks5://***@10.0.0.2:1080"},"access":{"mode":"pairing","owners":1},"counters":{"in":9,"out":9,"err":0},"sessions":1}"""))
            val d = McDetail(c, j("""{"proxy":"socks5://***@10.0.0.2:1080","parseMode":"html"}"""), listOf("botToken", "proxy"), emptyList(), emptyList(), j("""{"mode":"pairing"}"""))
            ScreenScaffold(c.label, subtitle = "Telegram · tg-1") { pad -> Box(Modifier.padding(pad)) { McDetailContent(d, mcInfo().kind("telegram"), null, null, false, {}, {}, {}, {}, { _, _, _ -> }, {}, {}, { _, _, _ -> }, {}) } }
        }
        L.set(ctx, "zh")
    }

    // ---------- v1.0.13：Agent 管理 / 拉一个群 / 群进度 ----------
    private fun demoAgents(): List<JsonObject> = listOf(
        j("""{"id":"claude","name":"Claude Code","kind":"builtin","type":"cli","version":"2.1.139","available":true,"enabled":true,"location":"local","defaultPermission":"ask","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"codex","name":"Codex CLI","kind":"builtin","type":"cli","version":"0.178.0","available":true,"enabled":true,"location":"local","defaultPermission":"auto","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"gemini","name":"Gemini CLI","kind":"builtin","type":"cli","version":"0.21.0","available":true,"enabled":true,"location":"local","defaultPermission":"ask","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"qwen","name":"Qwen Code","kind":"builtin","type":"cli","version":"0.4.1","available":true,"enabled":true,"location":"local","defaultPermission":"ask","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"opencode","name":"OpenCode","kind":"builtin","type":"cli","version":"1.19.6","available":true,"enabled":false,"location":"local","defaultPermission":"ask","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"pi","name":"Pi","kind":"builtin","type":"cli","version":"","available":false,"enabled":false,"location":"local","command":"pi","error":"not-found","defaultPermission":"ask","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"dsh","name":"DSH","kind":"builtin","type":"cli","version":"0.2.3","available":true,"enabled":true,"location":"local","defaultPermission":"ask","permissions":["auto","ask","readonly"]}"""),
        j("""{"id":"c_1","name":"DeepSeek API","kind":"custom","type":"openai","version":"deepseek-chat","model":"deepseek-chat","available":true,"enabled":true,"location":"remote","defaultPermission":"readonly","permissions":["readonly"]}"""),
    )

    @Test fun agentsList() = shot("23-agents") {
        ScreenScaffold(L.t("Agent 管理", "Agents"), subtitle = L.t("扩展包 1.0.8 · 以 ubuntu 运行", "Companion 1.0.8 · runs as ubuntu"), navigationIcon = { IconButton(onClick = {}) { Icon(Icons.Default.Menu, null) } }) { pad ->
            Box(Modifier.padding(pad)) { AgentsContent(demoAgents(), false, null, {}, {}, { _, _ -> }, {}, {}) }
        }
    }

    @Test @Config(sdk = [35], qualifiers = "w400dp-h1500dp-xhdpi", application = android.app.Application::class)
    fun newGroup() = shot("24-new-group") {
        val st = NewGroupState("/home/ubuntu/watchtools").apply {
            mode = "parallel"; selected.addAll(listOf("codex", "claude", "gemini", "dsh")); perms["codex"] = "auto"; perms["claude"] = "ask"; perms["gemini"] = "ask"; perms["dsh"] = "readonly"
        }
        Surface(Modifier.fillMaxSize().padding(top = 24.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column {
                BottomSheetDefaults.DragHandle(Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally))
                NewGroupContent(st, demoAgents().filter { it.bool("enabled") }, false, null, false, {}, {})
            }
        }
    }

    @Test @Config(sdk = [35], qualifiers = "w400dp-h1500dp-xhdpi", application = android.app.Application::class)
    fun newGroupEmpty() = shot("24b-new-group-empty", listOf("light")) {
        val st = NewGroupState("")
        Surface(Modifier.fillMaxSize().padding(top = 24.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column {
                BottomSheetDefaults.DragHandle(Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally))
                NewGroupContent(st, demoAgents().filter { it.bool("enabled") }, false, null, false, {}, {})
            }
        }
    }


    @Test @Config(sdk = [35], qualifiers = "w400dp-h1500dp-xhdpi", application = android.app.Application::class)
    fun groupProgress() = shot("25-group-progress") {
        val g = j("""{"id":"g_1","goal":"${L.t("给 watchtools 的时间解析模块补单元测试，并找出潜在的时区 bug", "Add unit tests for watchtools' time parsing and find latent timezone bugs")}","mode":"split","cwd":"/home/ubuntu/watchtools","leadAgentId":"codex","leadName":"Codex CLI","status":"waiting-approval","phase":"working","error":"",
          "plan":{"status":"done","tasks":["${L.t("为 parse_duration 写参数化测试", "Parametrized tests for parse_duration")}","${L.t("审查 tz 转换代码，列出可疑点", "Review tz conversion code and list suspicious spots")}"]},
          "members":[{"id":"m1","agentId":"codex","name":"Codex CLI","type":"cli","permission":"auto","status":"done","phase":"run","ms":48000,"task":"${L.t("为 parse_duration 写参数化测试", "Parametrized tests for parse_duration")}","output":"Created tests/test_duration.py (14 cases)\nRan pytest: 14 passed in 0.31s"},
                     {"id":"m2","agentId":"claude","name":"Claude Code","type":"cli","permission":"ask","status":"waiting-approval","phase":"plan","ms":31000,"task":"${L.t("审查 tz 转换代码，列出可疑点", "Review tz conversion code and list suspicious spots")}","output":"Plan:\n1. tz.py:42 uses naive datetime.now()\n2. Replace with datetime.now(timezone.utc) and add a regression test"}],
          "approvals":[{"id":"a1","memberId":"m2","agentId":"claude","name":"Claude Code","status":"pending","summary":"Plan:\n1. tz.py:42 uses naive datetime.now()\n2. Replace with datetime.now(timezone.utc) and add a regression test"}],
          "conclusion":{"status":"queued","output":"","error":""}}""")
        ScreenScaffold(L.t("给 watchtools 补测试", "watchtools tests"), subtitle = L.t("分工做 · 等你审批", "Split the work · Needs approval")) { pad -> Box(Modifier.padding(pad)) { GroupContent(g, emptyMap(), null) { _, _ -> } } }
    }

    @Test fun groupDone() = shot("26-group-done", listOf("dark")) {
        val g = j("""{"id":"g_2","goal":"${L.t("用 SQLite 还是 Postgres 存设备日志？", "SQLite or Postgres for device logs?")}","mode":"parallel","cwd":"/home/ubuntu/watchtools","leadAgentId":"claude","leadName":"Claude Code","status":"done","phase":"synthesizing","error":"","plan":null,
          "members":[{"id":"m1","agentId":"claude","name":"Claude Code","type":"cli","permission":"readonly","status":"done","ms":22000,"output":"SQLite: single writer is fine at < 50 writes/s…"},
                     {"id":"m2","agentId":"gemini","name":"Gemini CLI","type":"cli","permission":"readonly","status":"done","ms":19000,"output":"Postgres if you need concurrent ingestion…"},
                     {"id":"m3","agentId":"c_1","name":"DeepSeek API","type":"openai","permission":"readonly","status":"done","ms":8000,"output":"Start with SQLite (WAL mode), migrate when…"}],
          "approvals":[],"conclusion":{"status":"done","output":"${L.t("**结论：先用 SQLite（WAL 模式）**。\n\n- 三位都认为当前写入量（< 50 次/秒）SQLite 足够\n- 分歧：Gemini 建议直接上 Postgres 以便多进程写入\n- 触发迁移的条件：多台采集机并发写入，或需要跨机查询", "**Conclusion: start with SQLite (WAL)**.\n\n- All three agree current write volume (< 50/s) is fine for SQLite\n- Disagreement: Gemini prefers Postgres for concurrent writers\n- Migrate when several collectors write concurrently")}","error":""}}""")
        ScreenScaffold(L.t("存储选型", "Storage choice"), subtitle = L.t("各想各的 · 完成", "Each answers · Done")) { pad -> Box(Modifier.padding(pad)) { GroupContent(g, emptyMap(), null) { _, _ -> } } }
    }

    @Test @Config(sdk = [35], qualifiers = "w400dp-h1500dp-xhdpi", application = android.app.Application::class)
    fun agentsEnglish() {
        L.set(ctx, "en")
        shot("23-agents-en", listOf("light")) { ScreenScaffold("Agents") { pad -> Box(Modifier.padding(pad)) { AgentsContent(demoAgents(), false, null, {}, {}, { _, _ -> }, {}, {}) } } }
        shot("24-new-group-en", listOf("light")) {
            val st = NewGroupState("/home/ubuntu/watchtools").apply { mode = "split"; selected.addAll(listOf("codex", "claude")); perms["codex"] = "auto"; perms["claude"] = "ask" }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) { NewGroupContent(st, demoAgents().filter { it.bool("enabled") }, false, null, false, {}, {}) }
        }
        L.set(ctx, "zh")
    }

    // ---------- v1.1.4 新手引导 ----------
    private fun guide(name: String, page: Int, modes: List<String> = listOf("light", "dark")) =
        shot(name, modes) { WelcomeGuideContent(page, {}, {}, {}) { m -> Box(m) { GuidePage(page) } } }

    @Test fun guideIntro() = guide("27-guide-intro", 0)

    @Test @Config(sdk = [35], qualifiers = "w400dp-h2050dp-xhdpi", application = android.app.Application::class)
    fun guideInstall() = guide("28-guide-install", 1)

    @Test @Config(sdk = [35], qualifiers = "w400dp-h1650dp-xhdpi", application = android.app.Application::class)
    fun guidePair() = guide("29-guide-pair", 2)

    @Test @Config(sdk = [35], qualifiers = "w400dp-h1300dp-xhdpi", application = android.app.Application::class)
    fun guideExtras() = guide("30-guide-extras", 3)

    // ---------- v1.1.14 首启语言选择 ----------
    @Test fun languagePicker() = shot("33-language-picker") { LanguagePickerScreen {} }

    @Test fun languagePickerEnglish() {
        L.set(ctx, "en")
        shot("33-language-picker-en") { LanguagePickerScreen {} }
        L.set(ctx, "zh")
    }

    @Test @Config(sdk = [35], qualifiers = "w400dp-h2150dp-xhdpi", application = android.app.Application::class)
    fun guideEnglish() {
        L.set(ctx, "en")
        guide("31-guide-install-en", 1, listOf("light"))
        guide("32-guide-intro-en", 0, listOf("dark"))
        L.set(ctx, "zh")
    }
}
