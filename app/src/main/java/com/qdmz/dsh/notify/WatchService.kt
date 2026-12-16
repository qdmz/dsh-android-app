package com.qdmz.dsh.notify


import com.qdmz.dsh.ui.L
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.qdmz.dsh.R

/** 「后台保持连接」前台服务：让进程在后台存活，事件流继续驱动本地通知。用户在设置里开关。 */
class WatchService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(L.t("DSH 移动端", "DSH Mobile"))
            .setContentText(L.t("正在与电脑保持加密连接，审批与完成会及时提醒", "Keeping an encrypted connection to your computer for timely approval and completion alerts"))
            .setOngoing(true)
            .setContentIntent(Notifier.openIntent(this, null))
            .build()
        try {
            ServiceCompat.startForeground(this, 1, n,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        HostWatcher.start(this)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!com.qdmz.dsh.data.AppState.appInForeground) HostWatcher.stop()
    }

    companion object {
        const val ACTION_STOP = "stop"
        fun start(ctx: Context) {
            val i = Intent(ctx, WatchService::class.java)
            try { androidx.core.content.ContextCompat.startForegroundService(ctx, i) } catch (_: Exception) {}
        }
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, WatchService::class.java))
        }
    }
}
