package com.qdmz.dsh.ui.components


import com.qdmz.dsh.ui.L
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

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

/**
 * 语音转文字：设置里选「自动」时优先宿主识别（见 [HostVoice]），宿主不可用再用系统 SpeechRecognizer
 * （就地识别、有半句回显）；设备没有识别服务时退回 RecognizerIntent（系统 / 输入法的语音界面）。
 */
@Composable
fun rememberVoiceInput(language: String = "zh-CN", onText: (String) -> Unit): VoiceInputState {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnText by rememberUpdatedState(onText)
    var hostRecording by remember { mutableStateOf(false) }
    val stopFlag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    lateinit var state: VoiceInputState
    val intentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { latestOnText(it) }
    }
    fun recognizeIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PROMPT, L.t("请说话", "Speak now"))
    }
    fun fallbackIntent() {
        try { intentLauncher.launch(recognizeIntent()) } catch (_: Exception) { toast(ctx, L.t("这台设备没有可用的语音识别服务", "No speech recognition service is available on this device")) }
    }
    fun startRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { fallbackIntent(); return }
        val sr = recognizer ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { recognizer = it }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { state.listening = true; state.partial = "" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                state.listening = false; state.partial = ""
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> toast(ctx, L.t("没有听清，请再说一次", "Didn't catch that, please try again"))
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> toast(ctx, L.t("需要麦克风权限", "Microphone permission required"))
                    else -> fallbackIntent()
                }
            }
            override fun onResults(results: Bundle?) {
                state.listening = false; state.partial = ""
                results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { latestOnText(it) }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { state.partial = it }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { sr.startListening(recognizeIntent()) } catch (_: Exception) { fallbackIntent() }
    }
    @android.annotation.SuppressLint("MissingPermission")
    fun startHost(maxSec: Int) {
        stopFlag.set(false)
        hostRecording = true
        state.listening = true; state.partial = L.t("录音中（电脑识别）…", "Recording (computer recognition)…")
        scope.launch {
            val pcm = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val rate = 16000
                val minBuf = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
                val rec = try {
                    android.media.AudioRecord(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, android.media.AudioFormat.CHANNEL_IN_MONO,
                        android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 6400) * 2)
                } catch (_: Exception) { null }
                if (rec == null || rec.state != android.media.AudioRecord.STATE_INITIALIZED) { try { rec?.release() } catch (_: Exception) {}; return@withContext null }
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(3200)
                val t0 = System.currentTimeMillis()
                try {
                    rec.startRecording()
                    var lastTick = -1L
                    while (!stopFlag.get() && System.currentTimeMillis() - t0 < maxSec * 1000L) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n > 0) out.write(buf, 0, n)
                        val sec = (System.currentTimeMillis() - t0) / 1000
                        if (sec != lastTick) { lastTick = sec; kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { state.partial = L.t("录音中 ${sec}s / ${maxSec}s · 再点一次结束", "Recording ${sec}s / ${maxSec}s · tap again to stop") } }
                    }
                } catch (_: Exception) {
                } finally { try { rec.stop() } catch (_: Exception) {}; rec.release() }
                out.toByteArray()
            }
            hostRecording = false
            if (pcm == null) { state.listening = false; state.partial = ""; toast(ctx, L.t("无法打开麦克风", "Can't open the microphone")); return@launch }
            if (pcm.size < 16000) { state.listening = false; state.partial = ""; toast(ctx, L.t("录音太短", "Recording too short")); return@launch }
            state.partial = L.t("电脑正在识别…", "Computer is transcribing…")
            try {
                val api = com.qdmz.dsh.data.AppState.api ?: throw IllegalStateException(L.t("没有连接电脑", "Not connected to a computer"))
                val r = api.voiceTranscribe(android.util.Base64.encodeToString(HostVoice.wav(pcm), android.util.Base64.NO_WRAP), HostVoice.langHint())
                val text = (r["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim().orEmpty()
                if (text.isEmpty()) toast(ctx, L.t("没有识别出文字", "No text recognized")) else latestOnText(text)
            } catch (e: Exception) {
                HostVoice.invalidate()
                toast(ctx, L.t("电脑识别失败：", "Computer recognition failed: ") + (if (e is com.qdmz.dsh.core.ApiError) e.userText() else (e.message ?: "")) + L.t("（可在 App 设置里改用手机识别）", " (you can switch to phone recognition in App settings)"))
            }
            state.listening = false; state.partial = ""
        }
    }
    fun begin() {
        val mode = com.qdmz.dsh.data.AppState.store.voiceMode
        if (mode == "phone") { startRecognizer(); return }
        scope.launch {
            val max = HostVoice.maxSeconds()
            when {
                max != null -> startHost(max)
                mode == "host" -> { toast(ctx, L.t("电脑上的 DSH 没有可用的语音识别服务，改用手机识别", "DSH on the computer has no speech recognition service; using phone recognition")); startRecognizer() }
                else -> startRecognizer()
            }
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else fallbackIntent()
    }
    state = remember {
        VoiceInputState(
            start = {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
                else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            stop = {
                if (hostRecording) stopFlag.set(true)
                else { try { recognizer?.stopListening() } catch (_: Exception) {}; state.listening = false }
            },
        )
    }
    DisposableEffect(Unit) { onDispose { stopFlag.set(true); try { recognizer?.destroy() } catch (_: Exception) {} } }
    return state
}
