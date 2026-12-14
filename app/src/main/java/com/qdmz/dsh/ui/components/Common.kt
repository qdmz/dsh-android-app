package com.qdmz.dsh.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.core.userText
import com.qdmz.dsh.ui.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

/** 发起一个动作：成功可选提示，失败统一 toast 错误文案。 */
fun CoroutineScope.act(ctx: Context, okText: String? = null, onDone: () -> Unit = {}, block: suspend () -> Unit) {
    launch {
        try {
            block()
            okText?.let { toast(ctx, it) }
            onDone()
        } catch (e: Exception) {
            toast(ctx, e.userText())
        }
    }
}

class LoadState<T>(val data: T?, val error: String?, val loading: Boolean)

class Loader<T>(private val scope: CoroutineScope, private val fetch: suspend () -> T) {
    var state by mutableStateOf(LoadState<T>(null, null, true))
        private set

    fun reload(silent: Boolean = false) {
        if (!silent) state = LoadState(state.data, null, true)
        scope.launch {
            state = try {
                LoadState(fetch(), null, false)
            } catch (e: Exception) {
                LoadState(state.data, e.userText(), false)
            }
        }
    }

    fun set(v: T) { state = LoadState(v, null, false) }
}

@Composable
fun <T> rememberLoader(vararg keys: Any?, fetch: suspend () -> T): Loader<T> {
    val scope = rememberCoroutineScope()
    val loader = remember(*keys) { Loader(scope, fetch) }
    LaunchedEffect(loader) { loader.reload() }
    return loader
}

/** 加载/错误/内容三态。 */
@Composable
fun <T> LoadView(loader: Loader<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val st = loader.state
    Box(modifier.fillMaxSize()) {
        when {
            st.data != null -> {
                content(st.data)
                if (st.error != null) Text(st.error, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp))
            }
            st.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            st.error != null -> ErrorBox(st.error) { loader.reload() }
        }
        if (st.loading && st.data != null) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
    }
}

@Composable
fun ErrorBox(msg: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        SelectionContainer { Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRetry) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(4.dp)); Text("重试") }
        }
    }
}

@Composable
fun EmptyBox(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    navigationIcon: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = navigationIcon ?: {
                    if (Nav.canPop) IconButton(onClick = { Nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = actions,
            )
        },
        floatingActionButton = fab,
        bottomBar = bottomBar,
        content = content,
    )
}

/** 明确标注 AI 生成内容（合规要求）。 */
@Composable
fun AiLabel(modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(4.dp), modifier = modifier) {
        Row(Modifier.padding(horizontal = 5.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(11.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(2.dp))
            Text("AI 生成", fontSize = 10.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

@Composable
fun Tag(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(color = color, shape = RoundedCornerShape(4.dp)) {
        Text(text, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 11.sp)
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String = "确定", danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) {
                Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun InputDialog(
    title: String, initial: String = "", label: String = "", multiline: Boolean = false, number: Boolean = false,
    confirm: String = "确定", onDismiss: () -> Unit, onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = if (label.isNotEmpty()) ({ Text(label) }) else null,
                singleLine = !multiline, minLines = if (multiline) 4 else 1, maxLines = if (multiline) 12 else 1,
                keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun ChoiceDialog(title: String, options: List<Pair<String, String>>, selected: String? = null, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(Modifier.fillMaxWidth().clickable { onDismiss(); onPick(value) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = value == selected, onClick = { onDismiss(); onPick(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun KeyValue(key: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(key, Modifier.width(110.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        SelectionContainer(Modifier.weight(1f)) {
            Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = if (mono) FontFamily.Monospace else null)
        }
    }
}

/** 通用 JSON 浏览：对象/数组可折叠，叶子可选中复制。用于宿主形状多变的管理端点。 */
@Composable
fun JsonTree(el: JsonElement?, name: String? = null, depth: Int = 0, startExpanded: Boolean = depth < 1) {
    var open by remember { mutableStateOf(startExpanded) }
    val pad = Modifier.padding(start = (12 * depth).dp + 8.dp, end = 8.dp)
    when (el) {
        is JsonObject, is JsonArray -> {
            val size = if (el is JsonObject) el.size else (el as JsonArray).size
            Row(pad.fillMaxWidth().clickable { open = !open }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(16.dp))
                Text((name?.let { "$it  " } ?: "") + if (el is JsonObject) "{$size}" else "[$size]",
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            if (open) {
                if (el is JsonObject) el.forEach { (k, v) -> JsonTree(v, k, depth + 1) }
                else (el as JsonArray).forEachIndexed { i, v -> JsonTree(v, "#$i", depth + 1) }
            }
        }
        else -> Row(pad.fillMaxWidth().padding(vertical = 2.dp)) {
            if (name != null) Text("$name: ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer {
                Text(
                    when (el) { null, JsonNull -> "null"; is JsonPrimitive -> if (el.isString) el.content else el.toString(); else -> el.toString() },
                    style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

fun formatTime(ms: Long): String {
    if (ms <= 0) return ""
    val now = System.currentTimeMillis()
    val d = Date(ms)
    val sameDay = SimpleDateFormat("yyyyMMdd", Locale.CHINA).let { it.format(d) == it.format(Date(now)) }
    return if (sameDay) SimpleDateFormat("HH:mm", Locale.CHINA).format(d) else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(d)
}

fun formatFullTime(ms: Long): String = if (ms <= 0) "" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(ms))

fun formatBytes(n: Long): String = when {
    n < 0 -> ""
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", n / 1024.0)
    n < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / 1024.0 / 1024)
    else -> String.format(Locale.US, "%.2f GB", n / 1024.0 / 1024 / 1024)
}

/** 解析 ISO 时间串为毫秒（失败返回 0）。 */
fun isoToMs(s: String): Long = try { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (_: Exception) {
    try { java.time.Instant.parse(s).toEpochMilli() } catch (_: Exception) { 0 }
}
