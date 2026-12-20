package com.qdmz.dsh

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.qdmz.dsh.data.Favorite
import com.qdmz.dsh.data.FavoritesStore
import com.qdmz.dsh.ui.L

/**
 * 系统划词入口：在其它 App 选中文字 →「发送到 DSH」。
 * 可发到新对话（走 MainActivity 分享通道），或直接存进收藏离线库。
 */
class ProcessTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle(L.t("发送到 DSH", "Send to DSH"))
            .setMessage(text.take(300))
            .setPositiveButton(L.t("发到新对话", "New chat")) { _, _ ->
                startActivity(Intent(this, MainActivity::class.java).apply {
                    action = Intent.ACTION_SEND
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                })
                finish()
            }
            .setNeutralButton(L.t("存收藏", "Favorite")) { _, _ ->
                FavoritesStore.get(this).add(Favorite(
                    title = text.lineSequence().firstOrNull()?.take(60) ?: text.take(60),
                    body = text, kind = "text", tags = L.t("划词", "clipped")))
                Toast.makeText(this, L.t("已存入收藏", "Saved to favorites"), Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton(L.t("取消", "Cancel")) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
