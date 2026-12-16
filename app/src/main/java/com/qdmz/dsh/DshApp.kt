package com.qdmz.dsh

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.notify.HostWatcher
import com.qdmz.dsh.notify.Notifier
import com.qdmz.dsh.notify.WatchService

class DshApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppState.init(this)
        com.qdmz.dsh.data.LocalVault.init(this)
        com.qdmz.dsh.ui.L.init(this)
        Notifier.createChannels(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                AppState.appInForeground = true
                HostWatcher.start(this@DshApp)
            }

            override fun onStop(owner: LifecycleOwner) {
                AppState.appInForeground = false
                // 没开后台常驻时，App 退到后台就停掉事件流（系统也会很快冻结进程）
                if (!AppState.store.backgroundService) HostWatcher.stop()
            }
        })
        if (AppState.store.backgroundService && AppState.host.value != null) WatchService.start(this)
    }
}
