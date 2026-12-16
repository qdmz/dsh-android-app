package com.qdmz.dsh.ui.screens

import com.qdmz.dsh.ui.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.Nav
import com.qdmz.dsh.ui.Route
import com.qdmz.dsh.ui.components.*

@Composable
fun SubagentsScreen(sessionId: String) {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader(sessionId) { api.subagents(sessionId) }
    ScreenScaffold(L.t("子代理", "Subagents"), actions = { IconButton(onClick = { loader.reload() }) { Icon(Icons.Default.Refresh, L.t("刷新", "Refresh")) } }) { pad ->
        LoadView(loader, Modifier.padding(pad)) { data ->
            val entries = data.objs("entries")
            val caps = data.o("capabilities")
            LazyColumn {
                item {
                    Text(L.t("可继续（continuable）的子代理可以续话、打断；一次性（one-shot）只能查看。续话发图片：", "Continuable subagents can be continued and interrupted; one-shot ones are view-only. Images in follow-ups: ") +
                        when (caps.boolOrNull("images")) { true -> L.t("宿主支持", "supported by host"); false -> L.t("宿主不支持", "not supported by host"); null -> L.t("宿主未声明", "not declared by host") },
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (entries.isEmpty()) item { EmptyBox(L.t("这个会话还没有派出子代理", "This session hasn't spawned any subagents yet")) }
                items(entries) { e ->
                    val mode = e.str("mode")
                    val readable = mode == "continuable" || mode == "one-shot"
                    val name = e.str("label").ifBlank { e.str("name") }.ifBlank { e.str("id").take(12) }
                    ListItem(
                        modifier = Modifier.padding(start = (12 * e.int("depth")).dp).clickable(enabled = readable) {
                            Nav.push(Route.SubagentChat(e.str("parentSessionId").ifBlank { sessionId }, e.str("id"), mode, name))
                        },
                        leadingContent = { Icon(if (e.str("kind") == "diagnostic") Icons.Default.BugReport else Icons.Default.SmartToy, null) },
                        headlineContent = { Text(name) },
                        supportingContent = {
                            Column {
                                if (e.str("description").isNotBlank()) Text(e.str("description"), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Tag(when (mode) { "continuable" -> L.t("可继续", "Continuable"); "one-shot" -> L.t("一次性", "One-shot"); "external" -> L.t("外部", "External"); else -> L.t("未知", "Unknown") })
                                    if (e.str("activity").isNotBlank()) Tag(e.str("activity"))
                                    if (e.boolOrNull("targetAvailable") == false) Tag(L.t("离线", "Offline"), MaterialTheme.colorScheme.errorContainer)
                                }
                            }
                        },
                        trailingContent = {
                            if (mode == "continuable") IconButton(onClick = {
                                scope.act(ctx, L.t("已发送打断", "Interrupt sent"), { loader.reload() }) { api.subagentInterrupt(e.str("parentSessionId").ifBlank { sessionId }, e.str("id")) }
                            }) { Icon(Icons.Default.PauseCircle, L.t("打断", "Interrupt")) }
                        },
                    )
                }
            }
        }
    }
}
