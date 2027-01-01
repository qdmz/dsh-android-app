package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.PreviewProxy
import com.qdmz.dsh.desktop.DeskShell
import com.qdmz.dsh.desktop.VncClient
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** 服务器浏览器查看页服务（6080）的 /api 接口：导航、历史、CDP 输入文字（支持中文）、读选中文字。 */
internal object SbApi {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    fun post(p: PreviewProxy, path: String, body: String): String {
        val r = http.newCall(Request.Builder().url(p.url(path)).post(body.toRequestBody("application/json".toMediaType())).build()).execute()
        r.use { val t = r.body?.string() ?: ""; if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code} $t".take(300)); return t }
    }
    fun get(p: PreviewProxy, path: String): String {
        val r = http.newCall(Request.Builder().url(p.url(path)).build()).execute()
        r.use { val t = r.body?.string() ?: ""; if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}"); return t }
    }
    fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()
}

/**
 * 服务器浏览器的内置画面（v0.3.0）：RFB 画面 + 地址栏 / 前进后退 / 输入文字 / 复制选中。
 * 鼠标直接点、拖、滚轮；键盘直接打（英文与快捷键经 VNC；中文等用「输入文字」经 CDP 插入）。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ServerBrowserView(proxy: PreviewProxy, needsPassword: Boolean, activeUrl: String, onStatus: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf<String?>(null) }
    var askPw by remember { mutableStateOf(needsPassword) }
    var pwField by remember { mutableStateOf("") }
    var state by remember { mutableStateOf(VncClient.State.Connecting) }
    var msg by remember { mutableStateOf("") }
    var frame by remember { mutableIntStateOf(0) }
    var gen by remember { mutableIntStateOf(0) }
    var url by remember(activeUrl) { mutableStateOf(activeUrl) }
    var typeText by remember { mutableStateOf("") }
    val client = remember(gen, password, askPw) {
        if (askPw) null else VncClient(proxy.url("/websockify").replaceFirst("http://", "ws://"), password, { s, m -> state = s; msg = m; if (s == VncClient.State.NeedPassword) askPw = true }, { frame++ })
    }
    DisposableEffect(client) { client?.start(); onDispose { client?.close() } }

    fun api(path: String, body: String, ok: String? = null) = scope.launch {
        try { withContext(Dispatchers.IO) { SbApi.post(proxy, path, body) }; ok?.let { toast(ctx, it) }; delay(800); onStatus() }
        catch (e: Exception) { toast(ctx, e.message ?: e.javaClass.simpleName) }
    }

    Column(Modifier.fillMaxSize()) {
        // 工具条：后退 / 前进 / 刷新 + 地址栏
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { api("/api/history", "{\"action\":\"back\"}") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("后退", "Back")) }
            IconButton(onClick = { api("/api/history", "{\"action\":\"forward\"}") }) { Icon(Icons.AutoMirrored.Filled.ArrowForward, L.t("前进", "Forward")) }
            IconButton(onClick = { api("/api/history", "{\"action\":\"reload\"}") }) { Icon(Icons.Default.Refresh, L.t("刷新页面", "Reload page")) }
            OutlinedTextField(url, { url = it }, singleLine = true, placeholder = { Text(L.t("网址", "URL")) }, textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) { api("/api/navigate", "{\"url\":${SbApi.q(url)}}"); true } else false })
            IconButton(onClick = { api("/api/navigate", "{\"url\":${SbApi.q(url)}}") }) { Icon(Icons.AutoMirrored.Filled.Send, L.t("打开", "Go")) }
            IconButton(onClick = {
                scope.launch {
                    try {
                        val t = withContext(Dispatchers.IO) { SbApi.get(proxy, "/api/selection") }
                        val s = (kotlinx.serialization.json.Json.parseToJsonElement(t) as? kotlinx.serialization.json.JsonObject)?.get("text")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
                        if (s.isBlank()) toast(ctx, L.t("页面上没有选中文字", "Nothing selected on the page")) else { DeskShell.copy(s); toast(ctx, L.t("已复制选中文字", "Selection copied")) }
                    } catch (e: Exception) { toast(ctx, e.message ?: "") }
                }
            }) { Icon(Icons.Default.ContentCopy, L.t("复制页面上选中的文字", "Copy the page selection")) }
            IconButton(onClick = { DeskShell.browse(proxy.url("/")) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, L.t("在系统浏览器打开查看页（备用）", "Open the viewer in the system browser (fallback)")) }
        }
        // 画面
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).background(Color(0xFF202124)), contentAlignment = Alignment.Center) {
            when {
                askPw -> Card(Modifier.padding(24.dp).widthIn(max = 420.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(L.t("服务器浏览器设了 VNC 密码", "The server browser has a VNC password"), style = MaterialTheme.typography.titleSmall)
                        if (msg.isNotBlank()) Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(pwField, { pwField = it }, singleLine = true, label = { Text(L.t("VNC 密码", "VNC password")) }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        Button(onClick = { password = pwField; askPw = false; msg = ""; gen++ }, enabled = pwField.isNotEmpty()) { Text(L.t("连接", "Connect")) }
                        Text(L.t("密码只在本次连接中使用，不保存。服务器上可用 sudo dsh-browser password set / clear 修改。", "Used for this connection only, not saved. Change it on the server with sudo dsh-browser password set / clear."), style = MaterialTheme.typography.labelSmall)
                    }
                }
                client != null && state == VncClient.State.Connected -> VncCanvas(client, frame)
                client != null && (state == VncClient.State.Failed || state == VncClient.State.Closed) -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(L.t("画面连接断开：", "Display disconnected: ") + msg.ifBlank { "-" }, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { gen++ }) { Text(L.t("重新连接画面", "Reconnect display")) }
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Spacer(Modifier.height(8.dp)); Text(L.t("正在连接画面（VNC）…", "Connecting the display (VNC)…"), color = Color.White) }
            }
        }
        // 输入文字（经 CDP Input.insertText，支持中文）
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(typeText, { typeText = it }, singleLine = true, placeholder = { Text(L.t("输入文字发到当前页（支持中文；英文与快捷键也可以直接在画面上打）", "Type text into the page (Chinese OK; you can also type directly on the display)")) },
                textStyle = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.Enter && typeText.isNotEmpty()) { api("/api/type", "{\"text\":${SbApi.q(typeText)}}"); typeText = ""; true } else false
                })
            Spacer(Modifier.width(6.dp))
            FilledTonalButton(onClick = { if (typeText.isNotEmpty()) { api("/api/type", "{\"text\":${SbApi.q(typeText)}}"); typeText = "" } }) { Text(L.t("输入", "Type")) }
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = { api("/api/key", "{\"key\":\"Enter\"}") }) { Text("Enter") }
        }
    }
}

/** 画面本体：等比缩放铺满，鼠标 / 滚轮 / 键盘转成 RFB 事件。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VncCanvas(client: VncClient, frame: Int) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val downKeys = remember { mutableMapOf<Long, Int>() }
    // 画面：每帧复制一份位图（帧率由服务器更新驱动）
    val bmp = remember(frame) { synchronized(client.lock) { client.image.toComposeImageBitmap() } }
    var mask by remember { mutableIntStateOf(0) }

    fun toFb(x: Float, y: Float): Pair<Int, Int> {
        val iw = bmp.width.toFloat(); val ih = bmp.height.toFloat()
        if (box.width == 0 || box.height == 0) return 0 to 0
        val s = minOf(box.width / iw, box.height / ih)
        val ox = (box.width - iw * s) / 2f; val oy = (box.height - ih * s) / 2f
        return ((x - ox) / s).toInt() to ((y - oy) / s).toInt()
    }

    Box(Modifier.fillMaxSize().onSizeChanged { box = it }
        .focusRequester(focus).onFocusChanged { focused = it.isFocused }.focusable()
        .onPreviewKeyEvent { e ->
            val code = e.key.keyCode
            when (e.type) {
                KeyEventType.KeyDown -> {
                    val sym = keysymOf(e) ?: return@onPreviewKeyEvent false
                    downKeys[code] = sym; client.key(sym, true); true
                }
                KeyEventType.KeyUp -> { val sym = downKeys.remove(code) ?: keysymOf(e) ?: return@onPreviewKeyEvent false; client.key(sym, false); true }
                else -> false
            }
        }
        .pointerInput(client) {
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull() ?: continue
                    val (fx, fy) = toFb(ch.position.x, ch.position.y)
                    when (ev.type) {
                        PointerEventType.Scroll -> {
                            val dy = ch.scrollDelta.y
                            val bit = if (dy < 0) 8 else 16
                            repeat(minOf(5, maxOf(1, kotlin.math.abs(dy).toInt()))) { client.pointer(fx, fy, mask or bit); client.pointer(fx, fy, mask) }
                            ch.consume()
                        }
                        else -> {
                            if (ev.type == PointerEventType.Press) try { focus.requestFocus() } catch (_: Exception) {}
                            val b = ev.buttons
                            val m = (if (b.isPrimaryPressed) 1 else 0) or (if (b.isTertiaryPressed) 2 else 0) or (if (b.isSecondaryPressed) 4 else 0)
                            mask = m
                            client.pointer(fx, fy, m)
                            ch.consume()
                        }
                    }
                }
            }
        }, contentAlignment = Alignment.Center) {
        Image(bmp, null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium, modifier = Modifier.fillMaxSize())
        if (!focused) Text(L.t("点一下画面即可用键盘操作", "Click the display to use the keyboard"), color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 2.dp))
    }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
}

/** Compose 按键 → X11 keysym。 */
internal fun keysymOf(e: KeyEvent): Int? {
    val special = when (e.key) {
        Key.Enter, Key.NumPadEnter -> 0xff0d; Key.Backspace -> 0xff08; Key.Tab -> 0xff09; Key.Escape -> 0xff1b
        Key.Delete -> 0xffff; Key.Insert -> 0xff63; Key.MoveHome -> 0xff50; Key.MoveEnd -> 0xff57
        Key.PageUp -> 0xff55; Key.PageDown -> 0xff56
        Key.DirectionLeft -> 0xff51; Key.DirectionUp -> 0xff52; Key.DirectionRight -> 0xff53; Key.DirectionDown -> 0xff54
        Key.ShiftLeft -> 0xffe1; Key.ShiftRight -> 0xffe2; Key.CtrlLeft -> 0xffe3; Key.CtrlRight -> 0xffe4
        Key.AltLeft -> 0xffe9; Key.AltRight -> 0xffea; Key.MetaLeft -> 0xffeb; Key.MetaRight -> 0xffec
        Key.F1 -> 0xffbe; Key.F2 -> 0xffbf; Key.F3 -> 0xffc0; Key.F4 -> 0xffc1; Key.F5 -> 0xffc2; Key.F6 -> 0xffc3
        Key.F7 -> 0xffc4; Key.F8 -> 0xffc5; Key.F9 -> 0xffc6; Key.F10 -> 0xffc7; Key.F11 -> 0xffc8; Key.F12 -> 0xffc9
        Key.Spacebar -> 0x20
        else -> null
    }
    if (special != null) return special
    var cp = e.utf16CodePoint
    if (e.isCtrlPressed && cp in 1..26) cp = 'a'.code + cp - 1
    if (cp < 0x20 || cp == 0xffff) return null
    return VncClient.keysymForChar(cp)
}
