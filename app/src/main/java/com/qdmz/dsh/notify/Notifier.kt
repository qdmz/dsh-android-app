package com.qdmz.dsh.notify


import com.qdmz.dsh.ui.L
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.qdmz.dsh.MainActivity
import com.qdmz.dsh.R

/**
 * 本地通知。契约的远程推送只走 APNs（宿主 push-notify.js），没有 FCM token 上报端点，
 * 所以只在 App 进程活着时（前台，或开了「后台保持连接」前台服务）由事件流驱动本地通知。
 */
object Notifier {
    const val CH_ATTENTION = "attention"
    const val CH_DONE = "done"
    const val CH_SERVICE = "service"
    const val CH_SUBAGENT = "subagent"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_ATTENTION, L.t("需要处理（审批 / 提问）", "Needs attention (approvals / questions)"), NotificationManager.IMPORTANCE_HIGH).apply {
            description = L.t("宿主上的会话在等你审批或回答问题", "A session on the host is waiting for your approval or answer")
        })
        nm.createNotificationChannel(NotificationChannel(CH_DONE, L.t("会话完成 / 出错", "Session done / failed"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SUBAGENT, L.t("子代理完成", "Subagent finished"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, L.t("后台连接", "Background connection"), NotificationManager.IMPORTANCE_MIN).apply {
            description = L.t("保持与电脑的加密长连接", "Keep an encrypted connection to your computer")
            setShowBadge(false)
        })
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openIntent(ctx: Context, sessionId: String?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (sessionId != null) putExtra(MainActivity.EXTRA_OPEN_SESSION, sessionId)
        }
        return PendingIntent.getActivity(ctx, sessionId?.hashCode() ?: 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun notifySession(ctx: Context, sessionId: String, title: String, text: String, attention: Boolean, channel: String? = null) {
        if (!canPost(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel ?: if (attention) CH_ATTENTION else CH_DONE)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(if (attention) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (attention) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openIntent(ctx, sessionId))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(sessionId.hashCode(), n)
        } catch (_: SecurityException) {}
    }

    fun cancel(ctx: Context, sessionId: String) = NotificationManagerCompat.from(ctx).cancel(sessionId.hashCode())
}
