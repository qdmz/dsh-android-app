@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.qdmz.dsh.ui.components

import com.qdmz.dsh.ui.L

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
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qdmz.dsh.core.userText
import com.qdmz.dsh.core.diagnostic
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

class LoadState<T>(val data: T?, val error: String?, val loading: Boolean, val cause: Throwable? = null)

class Loader<T>(private val scope: CoroutineScope, private val fetch: suspend () -> T) {
    var state by mutableStateOf(LoadState<T>(null, null, true))
        private set

    fun reload(silent: Boolean = false) {
        if (!silent) state = LoadState(state.data, null, true)
        scope.launch {
            state = try {
                LoadState(fetch(), null, false)
            } catch (e: Exception) {
                LoadState(state.data, e.userText(), false, e)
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
            st.loading -> SkeletonList()
            st.error != null -> ErrorBox(st.error, st.cause) { loader.reload() }
        }
        if (st.loading && st.data != null) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
    }
}

@Composable
fun ErrorBox(msg: String, cause: Throwable? = null, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp), verticalArrangement = Arrangement.Center) {
        ErrorCard(msg, cause, onRetry = onRetry)
    }
}

/**
 * 统一的错误卡片：中文标题 + 原因 + 可照做的修复步骤（认得出的宿主问题）+ 诊断标签 / 复制诊断 + 重试。
 * 宿主的英文原话收在「技术细节」里，不再直接糊在用户脸上。
 */
@Composable
fun ErrorCard(msg: String, cause: Throwable? = null, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val hint = hostHintOf(cause)
    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    Card(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = androidx.compose.foundation.BorderStroke(1.dp, sem.danger.copy(alpha = 0.35f)),
        shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = sem.dangerContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(32.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.ErrorOutline, null, tint = sem.danger, modifier = Modifier.size(20.dp)) }
                }
                Spacer(Modifier.width(12.dp))
                Text(friendlyMessage(msg, cause), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            if (hint != null) FixStepsView(hint)
            else if (friendlyMessage(msg, cause) != msg) SelectionContainer { Text(msg, style = MaterialTheme.typography.bodySmall) }
            ErrorDetails(msg, cause, center = false)
            if (onRetry != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(onClick = onRetry) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(com.qdmz.dsh.ui.L.t("重试", "Retry")) }
            }
        }
    }
}

@Composable
private fun ErrorDetails(msg: String, cause: Throwable?, center: Boolean = true) {
    val ctx = LocalContext.current
    val api = cause as? com.qdmz.dsh.core.ApiError
    if (cause == null) return
    var open by remember { mutableStateOf(false) }
    Column(horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        FlowRow(verticalArrangement = Arrangement.Center) {
            TextButton(onClick = { open = !open }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(16.dp))
                Text(com.qdmz.dsh.ui.L.t("技术细节", "Details"), style = MaterialTheme.typography.labelMedium)
            }
            TextButton(onClick = {
                copyText(ctx, L.t("DSH 错误诊断", "DSH error diagnostics"), cause.diagnosticText())
                toast(ctx, L.t("已复制诊断信息", "Diagnostics copied"))
            }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(com.qdmz.dsh.ui.L.t("复制诊断信息", "Copy diagnostics"), style = MaterialTheme.typography.labelMedium) }
        }
        if (open) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                api?.chip?.takeIf { it.isNotBlank() }?.let { StatusChip(it, ok = false) }
                api?.endpoint?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            SelectionContainer { Text(api?.hostMessage?.ifBlank { null } ?: msg, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

private fun Throwable.diagnosticText(): String = buildString {
    append(this@diagnosticText.diagnostic())
    append("\nApp ").append(com.qdmz.dsh.BuildConfig.VERSION_NAME).append(" (").append(com.qdmz.dsh.BuildConfig.VERSION_CODE).append(")")
    append(" · Android ").append(android.os.Build.VERSION.RELEASE)
}

fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
}

/** v1.1.7 合规：复制 AI 生成内容（回复、摘要、结论）时末尾附「（内容由 AI 生成）」/「(AI-generated)」。 */
fun copyAiText(ctx: Context, label: String, text: String) = copyText(ctx, label, aiMarked(text))

/** 按当前界面语言给 AI 文本附复制 / 分享标识。 */
fun aiMarked(text: String): String = com.qdmz.dsh.core.AiMark.withMark(text, L.isEn)

/**
 * 包住 AI 正文：其中 SelectionContainer 长按「复制」写剪贴板时自动附标识（替换 LocalClipboardManager）。
 * 代码块自己的「复制」按钮走系统剪贴板直写，不加标识（免得粘进终端多一行）。
 */
@Composable
fun AiSelection(content: @Composable () -> Unit) {
    val base = androidx.compose.ui.platform.LocalClipboardManager.current
    val wrapped = remember(base) {
        object : androidx.compose.ui.platform.ClipboardManager {
            override fun setText(annotatedString: androidx.compose.ui.text.AnnotatedString) {
                base.setText(androidx.compose.ui.text.AnnotatedString(aiMarked(annotatedString.text)))
            }
            override fun getText(): androidx.compose.ui.text.AnnotatedString? = base.getText()
            override fun hasText(): Boolean = base.hasText()
        }
    }
    CompositionLocalProvider(androidx.compose.ui.platform.LocalClipboardManager provides wrapped) { content() }
}

/** 状态小药丸：成功绿、失败红、中性灰；带一个小圆点。 */
@Composable
fun StatusChip(text: String, ok: Boolean? = null) {
    val sem = com.qdmz.dsh.ui.theme.DshColors.semantic
    val (bg, fg) = when (ok) {
        true -> sem.okContainer to sem.onOkContainer
        false -> sem.dangerContainer to sem.onDangerContainer
        null -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dot = when (ok) { true -> sem.ok; false -> sem.danger; null -> MaterialTheme.colorScheme.outline }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(dot, androidx.compose.foundation.shape.CircleShape))
            Spacer(Modifier.width(5.dp))
            Text(text, fontSize = 11.sp, lineHeight = 14.sp, color = fg, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** 空状态：圆形图标底 + 标题 + 说明 + 可选操作。 */
@Composable
fun EmptyBox(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.Inbox, title: String? = null, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), shape = androidx.compose.foundation.shape.CircleShape, modifier = Modifier.size(72.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.height(16.dp))
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(4.dp))
        }
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

/** 统一卡片（v1.0.13）：白底（深色 #1E2430）、圆角 24dp、1dp 极淡描边、极轻阴影。 */
@Composable
fun DshCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(0.dp),
            container: androidx.compose.ui.graphics.Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val color = container ?: MaterialTheme.colorScheme.surfaceContainerLowest
    val border = if (container == null) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)) else null
    val colors = CardDefaults.cardColors(containerColor = color)
    val elev = CardDefaults.cardElevation(defaultElevation = if (container == null) 0.5.dp else 0.dp)
    if (onClick != null) Card(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.medium, colors = colors, border = border, elevation = elev) { Column(Modifier.padding(padding), content = content) }
    else Card(modifier = modifier, shape = MaterialTheme.shapes.medium, colors = colors, border = border, elevation = elev) { Column(Modifier.padding(padding), content = content) }
}

/** 设置 / 列表分组：小标题 + 一张卡片包住若干行（行之间细分隔线由调用方决定）。 */
@Composable
fun SettingsGroup(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) SectionHeader(title)
        DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = PaddingValues(vertical = 4.dp), content = content)
    }
}

/** ListItem 放进卡片时用的透明底色。 */
@Composable
fun cardListItemColors() = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)

/** 卡片里行与行之间的分隔线（左侧对齐到文字）。 */
@Composable
fun RowDivider(start: androidx.compose.ui.unit.Dp = 56.dp) = HorizontalDivider(Modifier.padding(start = start, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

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
    // 内容滚动时顶栏换成一级色调（Material 3 tonal elevation），静止时与页面同色
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp))
                        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = navigationIcon ?: {
                    if (Nav.canPop) IconButton(onClick = { Nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L.t("返回", "Back")) }
                },
                actions = actions,
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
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
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(11.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(2.dp))
            Text(com.qdmz.dsh.ui.L.t("AI 生成", "AI-generated"), fontSize = 10.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

@Composable
fun Tag(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(color = color, shape = RoundedCornerShape(50)) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium,
            color = contentColorFor(color), maxLines = 1)
    }
}

/** 分组小标题（v1.0.13）：小号灰色中粗（#5B6272），节间距 24dp；可带右侧操作。 */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 22.dp, end = 8.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String = L.t("确定", "OK"), danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) {
                Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

@Composable
fun InputDialog(
    title: String, initial: String = "", label: String = "", multiline: Boolean = false, number: Boolean = false,
    confirm: String = L.t("确定", "OK"), onDismiss: () -> Unit, onConfirm: (String) -> Unit,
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
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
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
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.t("取消", "Cancel")) } },
    )
}

@Composable
fun KeyValue(key: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(key, Modifier.weight(0.36f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        SelectionContainer(Modifier.weight(0.64f)) {
            Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = if (mono) FontFamily.Monospace else null)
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
