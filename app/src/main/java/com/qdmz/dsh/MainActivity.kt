package com.qdmz.dsh

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.DshRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent { DshRoot() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.startsWith("dshpair://") }?.let { AppState.pendingPairText.value = it }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (text != null && text.trim().startsWith("dshpair://")) AppState.pendingPairText.value = text.trim()
                else AppState.pendingShare.value = intent
            }
        }
        intent.getStringExtra(EXTRA_OPEN_SESSION)?.let { com.qdmz.dsh.ui.Nav.openSessionFromNotification(it) }
    }

    companion object {
        const val EXTRA_OPEN_SESSION = "open_session"
    }
}
