package com.journeyapps.barcodescanner

import androidx.activity.result.contract.ActivityResultContract
import com.qdmz.dsh.desktop.DeskQr

/**
 * 桌面版「扫码」：电脑没有后置摄像头，改为扫描屏幕——把所有显示器截一张图找二维码
 * （配对码 / 同步码通常就显示在这台电脑的 DSH 面板或旁边的另一块屏上）。
 * Wayland 等不允许截屏的环境下找不到时提示改用「从图片识别」或粘贴文本。
 */
class ScanOptions {
    fun setDesiredBarcodeFormats(vararg f: String): ScanOptions = this
    fun setDesiredBarcodeFormats(f: Collection<String>): ScanOptions = this
    fun setPrompt(p: String): ScanOptions = this
    fun setBeepEnabled(b: Boolean): ScanOptions = this
    fun setOrientationLocked(b: Boolean): ScanOptions = this
    fun setCameraId(i: Int): ScanOptions = this
    companion object { const val QR_CODE = "QR_CODE" }
}

class ScanIntentResult(val contents: String?)

class ScanContract : ActivityResultContract<ScanOptions, ScanIntentResult>() {
    override fun launchDesktop(input: ScanOptions, callback: (ScanIntentResult) -> Unit) {
        DeskQr.scanScreen { callback(ScanIntentResult(it)) }
    }
}
