package com.qdmz.dsh.widget


import com.qdmz.dsh.ui.L
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.qdmz.dsh.MainActivity
import com.qdmz.dsh.R
import com.qdmz.dsh.core.bool
import com.qdmz.dsh.core.long
import com.qdmz.dsh.core.objs
import com.qdmz.dsh.core.o
import com.qdmz.dsh.core.str
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.data.OfflineCache
import com.qdmz.dsh.notify.HostWatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面小组件（v1.0.3，对齐鸿蒙 WidgetCard）：当前电脑的连接状态 + 最近 4 个会话。
 * 点标题打开 App，点某个会话直接进入那条会话。
 *
 * 数据：App 在前台时由 HostWatcher 拉到会话列表后推送刷新；系统定时（30 分钟）或添加时，
 * 在后台用当前宿主拉一次 /sessions（9 秒超时），拉不到就显示离线缓存并标明。
 */
class DshWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                refreshFromHost(context)
                render(context, manager, ids)
            } catch (_: Exception) {
            } finally { pending.finish() }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var lastPush = 0L
        /** 最近一次后台拉取成功的时间（区分「在线」与「缓存」）。 */
        @Volatile private var lastFetchOk = 0L

        private suspend fun refreshFromHost(ctx: Context) {
            if (HostWatcher.connected.value) return
            val api = AppState.api ?: return
            val r = withTimeoutOrNull(9_000) { try { api.sessions() } catch (_: Exception) { null } } ?: return
            val items = r.objs("items")
            if (r["items"] != null) {
                OfflineCache.saveSessions(api.client.session.instanceId, items)
                HostWatcher.sessions.value = items
                lastFetchOk = System.currentTimeMillis()
            }
        }

        /** App 内会话列表变化时调用（节流 3 秒）。 */
        fun requestUpdate(ctx: Context) {
            val now = System.currentTimeMillis()
            if (now - lastPush < 3_000) return
            lastPush = now
            val app = ctx.applicationContext
            scope.launch {
                try {
                    val m = AppWidgetManager.getInstance(app)
                    val ids = m.getAppWidgetIds(ComponentName(app, DshWidget::class.java))
                    if (ids.isNotEmpty()) render(app, m, ids)
                } catch (_: Exception) {}
            }
        }

        private fun openIntent(ctx: Context, sessionId: String?, req: Int): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                action = "com.qdmz.dsh.WIDGET_" + (sessionId ?: "OPEN")
                if (sessionId != null) putExtra(MainActivity.EXTRA_OPEN_SESSION, sessionId)
            }
            return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun zh(ctx: Context): Boolean = ctx.resources.configuration.locales[0].language.startsWith("zh")

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val zh = zh(ctx)
            fun t(a: String, b: String) = if (zh) a else b
            val host = AppState.host.value
            val v = RemoteViews(ctx.packageName, R.layout.widget_dsh)
            v.setOnClickPendingIntent(R.id.w_header, openIntent(ctx, null, 1))
            v.setOnClickPendingIntent(R.id.w_empty, openIntent(ctx, null, 2))
            val rows = intArrayOf(R.id.w_row0, R.id.w_row1, R.id.w_row2, R.id.w_row3)
            if (host == null) {
                v.setTextViewText(R.id.w_title, "DSH")
                v.setTextViewText(R.id.w_status, t(L.t("还没有配对电脑", "No computer paired yet"), "No host paired"))
                v.setTextViewText(R.id.w_empty, t(L.t("点按打开 App 扫码配对", "Tap to open the app and scan to pair"), "Tap to open the app and pair"))
                v.setViewVisibility(R.id.w_empty, View.VISIBLE)
                rows.forEach { v.setViewVisibility(it, View.GONE) }
                manager.updateAppWidget(ids, v)
                return
            }
            val live = HostWatcher.sessions.value
            val cache = if (live.isEmpty()) OfflineCache.loadSessions(host.instanceId) else null
            val items = live.ifEmpty { cache?.items ?: emptyList() }
            val online = HostWatcher.connected.value || System.currentTimeMillis() - lastFetchOk < 60_000
            val running = items.count { it.bool("running") }
            val pending = items.count { it.str("pendingInteraction").isNotEmpty() }
            v.setTextViewText(R.id.w_title, "DSH · " + host.hostName.ifBlank { t(L.t("我的电脑", "My computer"), "My computer") })
            val status = buildString {
                append(if (online) t(L.t("● 已连接", "● Connected"), "● Connected") else t(L.t("○ 未连接", "○ Disconnected"), "○ Offline"))
                if (running > 0) append(t(L.t(" · $running 个运行中", " · $running running"), " · $running running"))
                if (pending > 0) append(t(L.t(" · $pending 个待处理", " · $pending pending"), " · $pending waiting"))
                if (!online && cache != null) append(t(L.t(" · 缓存 ", " · cached "), " · cached ") + hm(cache.savedAt))
                if (online) append(t(L.t(" · 更新于 ", " · updated "), " · updated ") + hm(System.currentTimeMillis()))
            }
            v.setTextViewText(R.id.w_status, status)
            val recent = items.filter { it.str("parentSessionId").isEmpty() }
                .sortedWith(compareByDescending<JsonObject> { it.str("pendingInteraction").isNotEmpty() }.thenByDescending { it.bool("running") }.thenByDescending { it.long("updatedAt") })
                .take(rows.size)
            rows.forEachIndexed { i, id ->
                val s = recent.getOrNull(i)
                if (s == null) { v.setViewVisibility(id, View.GONE); return@forEachIndexed }
                val mark = when {
                    s.str("pendingInteraction") == "approval" -> t(L.t("【待审批】", "[Approval] "), "[Approve] ")
                    s.str("pendingInteraction").isNotEmpty() -> t(L.t("【待回答】", "[Question] "), "[Answer] ")
                    s.bool("running") -> t(L.t("【运行中】", "[Running] "), "[Running] ")
                    s.o("lastTurnError") != null -> t(L.t("【出错】", "[Error] "), "[Error] ")
                    else -> ""
                }
                val title = s.str("title").ifBlank { t(L.t("未命名会话", "Untitled session"), "Untitled") }
                val preview = s.o("lastMessage").str("text").replace('\n', ' ').take(60)
                v.setTextViewText(id, mark + title + (if (preview.isNotBlank()) "\n" + preview else ""))
                v.setViewVisibility(id, View.VISIBLE)
                v.setOnClickPendingIntent(id, openIntent(ctx, s.str("sessionId"), 10 + i))
            }
            v.setViewVisibility(R.id.w_empty, if (recent.isEmpty()) View.VISIBLE else View.GONE)
            if (recent.isEmpty()) v.setTextViewText(R.id.w_empty, if (online) t(L.t("还没有会话，点按新建", "No sessions yet, tap to create one"), "No sessions yet") else t(L.t("连不上电脑，点按打开 App 查看", "Can't reach the computer, tap to open the app"), "Can't reach host; tap to open"))
            manager.updateAppWidget(ids, v)
        }

        private fun hm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
    }
}
