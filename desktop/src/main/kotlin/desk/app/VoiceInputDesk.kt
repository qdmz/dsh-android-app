package com.qdmz.dsh.ui.components

import com.qdmz.dsh.ui.L
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine

/** 语音输入的状态：listening 时显示波纹 / 停止按钮，partial 是识别中的半句。 */
class VoiceInputState(val start: () -> Unit, val stop: () -> Unit) {
    var listening by mutableStateOf(false)
    var partial by mutableStateOf("")
}

/**
 * 宿主语音识别（v1.0.3）：GET /voice/capabilities 报告有可用识别服务（enabled 且 default 非空）时，
 * 手机录 16 kHz / 16-bit / 单声道 PCM，打成 WAV 后 base64 交给 POST /voice/transcribe，由电脑上的 DSH 识别。
 * 国产 ROM 常常没有系统识别服务，这条路能绕开。宿主不可用时回落到手机识别。
 */
object HostVoice {
    private var capsHost: String? = null
    private var capsAt = 0L
    private var caps: kotlinx.serialization.json.JsonObject? = null

    /** 宿主能识别时回单次最长秒数（≤60），否则 null。能力表缓存 10 分钟。 */
    suspend fun maxSeconds(): Int? {
        val api = com.qdmz.dsh.data.AppState.api ?: return null
        val host = api.client.session.instanceId
        if (caps == null || capsHost != host || System.currentTimeMillis() - capsAt > 600_000) {
            caps = try { api.voiceCapabilities() } catch (_: Exception) { null }
            capsHost = host; capsAt = System.currentTimeMillis()
        }
        val c = caps ?: return null
        if (c["enabled"]?.toString() != "true") return null
        val def = c["default"]
        if (def == null || def is kotlinx.serialization.json.JsonNull) return null
        val max = (c["limits"] as? kotlinx.serialization.json.JsonObject)?.get("maxSeconds")?.toString()?.toDoubleOrNull()?.toInt() ?: 60
        return max.coerceIn(5, 60)
    }

    fun langHint(): String {
        val avail = ((caps?.get("lang") as? kotlinx.serialization.json.JsonObject)?.get("available") as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: emptyList()
        val want = if (com.qdmz.dsh.ui.L.isEn) "en" else "zh"
        return if (want in avail) want else "auto"
    }

    fun invalidate() { caps = null }

    /** 16 kHz / 16-bit / 单声道 PCM → WAV 字节。 */
    fun wav(pcm: ByteArray): ByteArray {
        val rate = 16000; val bits = 16; val ch = 1
        val out = java.io.ByteArrayOutputStream(44 + pcm.size)
        fun le32(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff); out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff) }
        fun le16(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff) }
        out.write("RIFF".toByteArray()); le32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(ch); le32(rate); le32(rate * ch * bits / 8); le16(ch * bits / 8); le16(bits)
        out.write("data".toByteArray()); le32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}

// 桌面版语音输入（0.5.1）：
// 1. 宿主（DSH）有语音识别服务：本机录 16 kHz / 16-bit / 单声道 PCM → WAV → POST /voice/transcribe（与 0.5.0 相同）；
//    宿主识别失败且本机已装离线识别组件时，用同一段录音在本机再识别一次。
// 2. 宿主没有识别服务：本机离线识别（Vosk，DeskVosk），边录边显示半句；组件没装时弹出下载对话框（RootDesk 里的 DeskVoiceDialog）；
//    这台电脑的系统 / 架构没有可用组件时明确提示。
object DeskVoicePrefs {
    private val prefs by lazy { android.content.DesktopContext.getSharedPreferences("desk_voice", 0) }
    var lang: String
        get() = prefs.getString("lang", null) ?: if (L.isEn) "en" else "zh"
        set(v) { prefs.edit().putString("lang", v).apply() }
}

private fun openMic(): TargetDataLine? {
    val fmt = AudioFormat(16000f, 16, 1, true, false)
    return try { (AudioSystem.getLine(DataLine.Info(TargetDataLine::class.java, fmt)) as TargetDataLine).also { it.open(fmt) } } catch (_: Exception) { null }
}

@Composable
fun rememberVoiceInput(language: String = "zh-CN", onText: (String) -> Unit): VoiceInputState {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnText by rememberUpdatedState(onText)
    val stopFlag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    lateinit var state: VoiceInputState
    fun done() { state.listening = false; state.partial = "" }
    fun micFail() { done(); toast(ctx, L.t("无法打开麦克风（检查系统声音设置与麦克风权限）", "Can't open the microphone (check system sound settings and permissions)")) }

    fun startHost(maxSec: Int) {
        stopFlag.set(false)
        state.listening = true; state.partial = L.t("录音中（电脑识别）…", "Recording (computer recognition)…")
        scope.launch {
            val pcm = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val line = openMic() ?: return@withContext null
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(3200)
                val t0 = System.currentTimeMillis()
                try {
                    line.start()
                    var lastTick = -1L
                    while (!stopFlag.get() && System.currentTimeMillis() - t0 < maxSec * 1000L) {
                        val n = line.read(buf, 0, buf.size)
                        if (n > 0) out.write(buf, 0, n)
                        val sec = (System.currentTimeMillis() - t0) / 1000
                        if (sec != lastTick) { lastTick = sec; state.partial = L.t("录音中 ${sec}s / ${maxSec}s · 再点一次结束", "Recording ${sec}s / ${maxSec}s · click again to stop") }
                    }
                } catch (_: Exception) {
                } finally { try { line.stop(); line.close() } catch (_: Exception) {} }
                out.toByteArray()
            }
            if (pcm == null) { micFail(); return@launch }
            if (pcm.size < 16000) { done(); toast(ctx, L.t("录音太短", "Recording too short")); return@launch }
            state.partial = L.t("电脑正在识别…", "Computer is transcribing…")
            try {
                val api = com.qdmz.dsh.data.AppState.api ?: throw IllegalStateException(L.t("没有连接电脑", "Not connected to a computer"))
                val r = api.voiceTranscribe(java.util.Base64.getEncoder().encodeToString(HostVoice.wav(pcm)), HostVoice.langHint())
                val text = (r["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                if (text.isEmpty()) toast(ctx, L.t("没有识别出文字", "No text recognized")) else latestOnText(text)
            } catch (e: Exception) {
                HostVoice.invalidate()
                val why = if (e is com.qdmz.dsh.core.ApiError) e.userText() else (e.message ?: "")
                val m = com.qdmz.dsh.desktop.DeskVosk.readyModel(DeskVoicePrefs.lang)
                if (m != null) {
                    state.partial = L.t("电脑识别失败，改用本机识别…", "Host recognition failed; recognizing on this device…")
                    val text = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.qdmz.dsh.desktop.DeskVosk.transcribe(m, pcm) } } catch (e2: Throwable) { toast(ctx, L.t("本机识别失败：", "On-device recognition failed: ") + (e2.message ?: e2.javaClass.simpleName)); null }
                    if (text != null) { if (text.isBlank()) toast(ctx, L.t("没有识别出文字", "No text recognized")) else latestOnText(text) }
                } else toast(ctx, L.t("电脑识别失败：", "Computer recognition failed: ") + why)
            }
            done()
        }
    }

    fun startLocal(m: com.qdmz.dsh.desktop.DeskVosk.ModelInfo) {
        stopFlag.set(false)
        state.listening = true; state.partial = L.t("正在加载本机识别模型…", "Loading on-device model…")
        scope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val session = try { com.qdmz.dsh.desktop.DeskVosk.open(m) } catch (e: Throwable) { return@withContext Result.failure<String>(e) }
                val line = openMic() ?: run { session.close(); return@withContext Result.failure<String>(java.io.IOException("mic")) }
                val buf = ByteArray(3200)
                val t0 = System.currentTimeMillis()
                var text = ""
                var bytes = 0L
                try {
                    line.start()
                    state.partial = L.t("请说话（本机识别）· 再点一次结束", "Speak now (on-device) · click again to stop")
                    while (!stopFlag.get() && System.currentTimeMillis() - t0 < 60_000L) {
                        val n = line.read(buf, 0, buf.size)
                        if (n > 0) { bytes += n; text = session.accept(buf, n); if (text.isNotBlank()) state.partial = text }
                    }
                    Result.success(if (bytes < 16000) "" else session.finish())
                } catch (e: Throwable) { Result.failure(e) }
                finally { try { line.stop(); line.close() } catch (_: Exception) {}; session.close() }
            }
            done()
            result.fold(
                onSuccess = { t -> if (t.isBlank()) toast(ctx, L.t("没有识别出文字", "No text recognized")) else latestOnText(t) },
                onFailure = { e -> if (e is java.io.IOException && e.message == "mic") micFail() else toast(ctx, L.t("本机识别失败：", "On-device recognition failed: ") + (e.message ?: e.javaClass.simpleName)) },
            )
        }
    }

    state = remember {
        VoiceInputState(
            start = {
                scope.launch {
                    val max = HostVoice.maxSeconds()
                    if (max != null) { startHost(max); return@launch }
                    val vosk = com.qdmz.dsh.desktop.DeskVosk
                    val m = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vosk.readyModel(DeskVoicePrefs.lang) }
                    when {
                        m != null -> startLocal(m)
                        !vosk.supported() -> toast(ctx, vosk.unsupportedText())
                        else -> vosk.prompt = L.t("宿主（DSH）没有开启语音识别服务。可以下载免费的离线识别组件，在这台电脑上识别。",
                            "DSH on the host has no speech recognition service. You can download a free offline recognizer to transcribe on this computer.")
                    }
                }
            },
            stop = { stopFlag.set(true) },
        )
    }
    DisposableEffect(Unit) { onDispose { stopFlag.set(true) } }
    return state
}
