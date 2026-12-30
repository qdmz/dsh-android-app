// 桌面版全局状态：由 app/.../data/AppState.kt 生成，只把上报的平台名从 Android 改为 Windows / Linux。
package com.qdmz.dsh.data

import android.content.Context
import com.qdmz.dsh.BuildConfig
import com.qdmz.dsh.core.ApiClient
import com.qdmz.dsh.core.ConnectCandidate
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.HostSession
import com.qdmz.dsh.core.Pairing
import com.qdmz.dsh.core.str
import com.qdmz.dsh.core.strs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** 全局状态：当前宿主、API 客户端、偏好。 */
object AppState {
    lateinit var store: Store
        private set
    lateinit var offlineDrafts: OfflineDraftQueue
        private set

    private val _host = MutableStateFlow<HostSession?>(null)
    val host: StateFlow<HostSession?> = _host

    private val _hosts = MutableStateFlow<List<HostSession>>(emptyList())
    val hosts: StateFlow<List<HostSession>> = _hosts

    val theme = MutableStateFlow("system")
    /** Android 12+ 壁纸取色开关（默认关）。 */
    val dynamicColor = MutableStateFlow(false)
    /** 屏幕方向：auto / portrait / landscape。 */
    val orientation = MutableStateFlow("auto")
    /** 布局：auto / single（手机单栏）/ dual（平板双栏，手机横屏也双栏）。 */
    val layoutMode = MutableStateFlow("auto")

    @Volatile var api: DshApi? = null
        private set

    /** 聊天页当前打开的会话（这条会话来事时不再弹通知）。 */
    @Volatile var openSessionId: String? = null
    @Volatile var appInForeground: Boolean = false

    /** 外部分享进来的待处理内容（文本或文件 Uri）。 */
    val pendingShare = MutableStateFlow<android.content.Intent?>(null)
    val pendingPairText = MutableStateFlow<String?>(null)
    /** 配对页扫到的换机同步码，转给换机同步页预填（v1.1.6）。 */
    val pendingSyncText = MutableStateFlow<String?>(null)
    /** 未配对时显示新手引导（首次启动自动；配对页「新手引导」也可打开）。v1.1.4 */
    val showGuide = MutableStateFlow(false)

    /** 引导看完或跳过：记住，之后不再自动弹。 */
    fun finishGuide() { store.guideSeen = true; showGuide.value = false }

    fun init(context: Context) {
        store = Store(context)
        offlineDrafts = OfflineDraftQueue.open(context)
        OfflineCache.init(context)
        theme.value = store.theme
        dynamicColor.value = store.dynamicColor
        orientation.value = store.prefs.getString("orientation", "auto") ?: "auto"
        layoutMode.value = store.prefs.getString("layoutMode", "auto") ?: "auto"
        val list = store.hosts()
        _hosts.value = list
        val active = list.firstOrNull { it.instanceId == store.activeInstance } ?: list.firstOrNull()
        activate(active)
        showGuide.value = com.qdmz.dsh.core.Onboarding.shouldAutoShow(list.size, store.guideSeen)
    }

    /** 只装偏好、不读宿主凭据（截图测试 / 预览用；Robolectric 里没有 Android Keystore）。 */
    internal fun initPrefsOnly(context: Context) {
        store = Store(context)
        offlineDrafts = OfflineDraftQueue.open(context)
        theme.value = store.theme
        dynamicColor.value = store.dynamicColor
    }

    private fun activate(s: HostSession?) {
        _host.value = s
        api = s?.let {
            DshApi(ApiClient(it, store.identity(), BuildConfig.VERSION_NAME, com.qdmz.dsh.desktop.DeskPaths.platformLabel, onSessionChanged = { ns -> persist(ns) }))
        }
        store.activeInstance = s?.instanceId
    }

    @Synchronized
    private fun persist(s: HostSession) {
        val list = _hosts.value.map { if (it.instanceId == s.instanceId) s else it }
        _hosts.value = list
        store.saveHosts(list)
        if (_host.value?.instanceId == s.instanceId) _host.value = s
    }

    suspend fun pair(text: String): HostSession = withContext(Dispatchers.IO) {
        val invite = Pairing.parseInvite(text)
        val session = Pairing.pair(invite, store.identity(), com.qdmz.dsh.desktop.DeskPaths.platformLabel)
        val list = _hosts.value.filter { it.instanceId != session.instanceId } + session
        _hosts.value = list
        store.saveHosts(list)
        activate(session)
        session
    }

    fun switchTo(instanceId: String) {
        activate(_hosts.value.firstOrNull { it.instanceId == instanceId })
    }

    /** 解绑：尽力通知宿主吊销，再清本地。 */
    suspend fun unpair(instanceId: String, revokeRemote: Boolean) {
        if (revokeRemote && _host.value?.instanceId == instanceId) {
            try { api?.revokeSelf() } catch (_: Exception) {}
        }
        val list = _hosts.value.filter { it.instanceId != instanceId }
        _hosts.value = list
        store.saveHosts(list)
        OfflineCache.clearHost(instanceId)
        offlineDrafts.clearHost(instanceId)
        if (_host.value?.instanceId == instanceId) activate(list.firstOrNull())
    }

    /** 当前宿主的 instanceId（离线缓存的分区键）。 */
    val instanceId: String? get() = _host.value?.instanceId

    fun renameHost(instanceId: String, name: String) {
        _hosts.value.firstOrNull { it.instanceId == instanceId }?.let { persist(it.copy(hostName = name)) }
        if (_host.value?.instanceId == instanceId) activate(_hosts.value.first { it.instanceId == instanceId })
    }

    /** 用 /connection-info 刷新连接候选（局域网 / 直连 / 中转）。 */
    suspend fun refreshCandidates(): List<ConnectCandidate> {
        val a = api ?: return emptyList()
        val info = a.connectionInfo()
        val out = mutableListOf<ConnectCandidate>()
        val seen = mutableSetOf<String>()
        fun push(u: String?, kind: String) {
            val url = u?.trim()?.trimEnd('/') ?: return
            if (url.isNotEmpty() && seen.add(url)) out += ConnectCandidate(url, kind)
        }
        info.strs("lanUrls").forEach { push(it, "lan") }
        push(info.str("directUrl"), "lan")
        info.strs("relayUrls").forEach { push(it, "relay") }
        push(info.str("relayUrl"), "relay")
        // 保留老候选里新清单没有的（例如用户手动加的线路）放最后
        a.client.session.candidates.forEach { push(it.url, it.kind) }
        if (out.isNotEmpty()) a.client.replaceCandidates(out)
        return out
    }

    fun setCandidates(list: List<ConnectCandidate>, active: Int) {
        val a = api ?: return
        a.client.replaceCandidates(list)
        val s = a.client.session.copy(activeCandidate = active.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
        persist(s)
        activate(s)
    }

    fun setTheme(v: String) { store.theme = v; theme.value = v }
    fun setDynamicColor(v: Boolean) { store.dynamicColor = v; dynamicColor.value = v }
    fun setOrientation(v: String) { store.prefs.edit().putString("orientation", v).apply(); orientation.value = v }
    fun setLayoutMode(v: String) { store.prefs.edit().putString("layoutMode", v).apply(); layoutMode.value = v }
}
