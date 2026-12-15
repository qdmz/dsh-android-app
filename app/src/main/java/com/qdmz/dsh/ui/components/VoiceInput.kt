package com.qdmz.dsh.ui.components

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

/** 语音输入的状态：listening 时显示波纹 / 停止按钮，partial 是识别中的半句。 */
class VoiceInputState(val start: () -> Unit, val stop: () -> Unit) {
    var listening by mutableStateOf(false)
    var partial by mutableStateOf("")
}

/**
 * 语音转文字（默认 zh-CN）：系统 SpeechRecognizer 优先（就地识别、有半句回显）；
 * 设备没有识别服务时退回 RecognizerIntent（系统 / 输入法的语音界面）。
 */
@Composable
fun rememberVoiceInput(language: String = "zh-CN", onText: (String) -> Unit): VoiceInputState {
    val ctx = LocalContext.current
    val latestOnText by rememberUpdatedState(onText)
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    lateinit var state: VoiceInputState
    val intentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { latestOnText(it) }
    }
    fun recognizeIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话")
    }
    fun fallbackIntent() {
        try { intentLauncher.launch(recognizeIntent()) } catch (_: Exception) { toast(ctx, "这台设备没有可用的语音识别服务") }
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
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> toast(ctx, "没有听清，请再说一次")
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> toast(ctx, "需要麦克风权限")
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
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecognizer() else fallbackIntent()
    }
    state = remember {
        VoiceInputState(
            start = {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecognizer()
                else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            stop = { try { recognizer?.stopListening() } catch (_: Exception) {}; state.listening = false },
        )
    }
    DisposableEffect(Unit) { onDispose { try { recognizer?.destroy() } catch (_: Exception) {} } }
    return state
}
