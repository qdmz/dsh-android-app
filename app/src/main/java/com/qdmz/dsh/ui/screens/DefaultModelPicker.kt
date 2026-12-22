package com.qdmz.dsh.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qdmz.dsh.core.*
import com.qdmz.dsh.data.AppState
import com.qdmz.dsh.ui.L
import com.qdmz.dsh.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 默认模型在宿主设置里的落点：命名空间 + value 内路径（provider / model 就在这一层）。 */
data class DefaultTarget(val ns: String, val path: List<String>, val revision: Long, val hasEffort: Boolean)

/**
 * 在宿主设置命名空间里找默认模型的落点（移植鸿蒙 ChannelsPage.findDefaultTarget）：
 * value 根层或 defaultModel / default / modelSelection 子对象里有 provider + model，且与当前全局默认逐字一致，才算候选。
 * 候选唯一才用；多个时只认命名空间名带 model 的那一个；分不出就回 null（只读，不猜配置）。
 */
fun findDefaultTarget(namespaces: List<JsonObject>, current: JsonObject): DefaultTarget? {
    val provider = current.str("provider"); val model = current.str("model")
    if (provider.isEmpty() || model.isEmpty()) return null
    val found = mutableListOf<DefaultTarget>()
    for (n in namespaces) {
        val value = n.o("value") ?: continue
        val spots = mutableListOf<Pair<List<String>, JsonObject>>(emptyList<String>() to value)
        for (k in listOf("defaultModel", "default", "modelSelection")) value.o(k)?.let { spots += listOf(k) to it }
        for ((path, rec) in spots) {
            if (rec.str("provider") == provider && rec.str("model") == model)
                found += DefaultTarget(n.str("ns"), path, n.long("revision"), rec.containsKey("reasoningEffort"))
        }
    }
    if (found.size == 1) return found[0]
    val named = found.filter { it.ns.lowercase().contains("model") }
    return if (named.size == 1) named[0] else null
}

/**
 * 专门的默认模型选择器（v1.0.3）：
 *  - 当前值读 GET /session/models（不带 sessionId）的 defaultModel —— 新会话会用的那个；候选用同一回包的 groups。
 *  - 写入没有专用端点，只能走 /host-settings/mutate。运行时扫命名空间找到唯一能确认的落点才可写；
 *    写完再读回 defaultModel 复验，对不上就尝试恢复原值并如实报错。找不到可确认落点 → 只读并说明原因。
 */
@Composable
fun DefaultModelCard() {
    val api = AppState.api ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<JsonObject?>(null) }
    var settings by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var settingsError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var epoch by remember { mutableIntStateOf(0) }

    LaunchedEffect(epoch) {
        loading = true
        try { models = api.modelsGlobal(); error = null } catch (e: Exception) { error = e.userText() }
        try { settings = api.hostSettings(); settingsError = null } catch (e: Exception) { settings = null; settingsError = e.userText() }
        loading = false
    }

    val def = models?.o("defaultModel")?.takeIf { it.str("provider").isNotEmpty() && it.str("model").isNotEmpty() }
    val writable = settings?.bool("writable") == true
    val target = if (def != null && settings != null) findDefaultTarget(settings!!.objs("namespaces"), def) else null
    val readOnlyReason = when {
        loading -> null
        def == null -> L.t("宿主当前没有全局默认模型，手机上无法确认它存放在哪里。请先在电脑上的 DSH 里设一次默认模型。",
            "The host has no global default yet, so the phone can't confirm where it lives. Set one once on the computer first.")
        settings == null -> L.t("读不到宿主设置（", "Can't read host settings (") + (settingsError ?: "") + L.t("），只能查看。", "), view only.")
        !writable -> L.t("这台宿主的设置当前不可写（多半是 DSH 没带 profile 上下文运行），只能查看。", "Host settings are read-only right now (DSH likely runs without a profile context).")
        target == null -> L.t("没能在宿主设置里唯一确认默认模型的存放位置。为避免写错配置，这里只读；请在电脑上改默认模型。",
            "Couldn't uniquely locate where the default model is stored. To avoid writing the wrong config this is read-only; change it on the computer.")
        else -> null
    }

    DshCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Default.Star, MaterialTheme.colorScheme.primary, 36)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(L.t("全局默认模型", "Global default model"), fontWeight = FontWeight.SemiBold)
                    Text(L.t("之后新建的会话会用它，已有会话不受影响", "Used by new sessions; existing ones are unaffected"), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // v1.1.7 合规：建议使用已备案大模型
                    Text(L.t("建议在宿主上使用已通过国家生成式人工智能服务备案的大模型（如 DeepSeek 官方 API）。", "We recommend using a model that has completed China's generative AI service filing (e.g. the official DeepSeek API) on your host."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
                if (loading || busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(10.dp))
            when {
                error != null -> ErrorCard(error!!, null) { epoch++ }
                def != null -> {
                    val providerName = models?.objs("groups")?.firstOrNull { it.str("id") == def.str("provider") }?.str("name")?.ifBlank { null } ?: def.str("provider")
                    Text("$providerName · ${def.str("model")}" + (def.strOrNull("reasoningEffort")?.let { " · $it" } ?: ""), style = MaterialTheme.typography.titleMedium)
                }
                !loading -> Text(L.t("（未设置）", "(not set)"), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            if (target != null && readOnlyReason == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(L.t("可修改", "Editable"), ok = true); Spacer(Modifier.width(6.dp))
                    Text(L.t("存放位置：", "Stored at: ") + target.ns + (if (target.path.isEmpty()) "" else " → " + target.path.joinToString(".")),
                        style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                }
                Button(onClick = { picking = true }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Default.SwapHoriz, null); Spacer(Modifier.width(6.dp)); Text(L.t("更换默认模型", "Change default model"))
                }
            } else if (readOnlyReason != null) {
                Row(verticalAlignment = Alignment.Top) {
                    StatusChip(L.t("只读", "Read-only")); Spacer(Modifier.width(6.dp))
                    Text(readOnlyReason, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (picking) models?.let { info ->
        val forPicker = JsonObject(info.toMutableMap().apply { def?.let { put("current", it) } })
        ModelPickerDialog(forPicker, { picking = false }) { p, m, e -> confirm = Triple(p, m, e) }
    }
    confirm?.let { (p, m, e) ->
        ConfirmDialog(L.t("设为默认模型", "Set as default"),
            L.t("把全局默认模型改为 $p · $m？\n之后新建的会话会用它，已有会话不受影响。写入后会读回校验。", "Change the global default to $p · $m?\nNew sessions will use it. The value is read back to verify."),
            L.t("设为默认", "Set default"), onDismiss = { confirm = null }) {
            val previous = def ?: return@ConfirmDialog
            val t = target ?: return@ConfirmDialog
            busy = true
            scope.launch {
                try {
                    val ops = mutableListOf(DshApi.opSet(t.path + "provider", p), DshApi.opSet(t.path + "model", m))
                    if (t.hasEffort && e != null) ops += DshApi.opSet(t.path + "reasoningEffort", e)
                    val written = api.hostSettingsMutate(t.ns, ops, t.revision)
                    val after = try { api.modelsGlobal().o("defaultModel") } catch (_: Exception) { null }
                    if (after != null && after.str("provider") == p && after.str("model") == m) {
                        toast(ctx, L.t("默认模型已更新，新会话生效", "Default model updated for new sessions"))
                    } else {
                        // 写进去了但宿主读回的默认没变：那一处不是真落点，恢复原值并如实报错
                        try {
                            val rev = written.o("namespace")?.longOrNull("revision") ?: written.longOrNull("revision")
                            val back = mutableListOf(DshApi.opSet(t.path + "provider", previous.str("provider")), DshApi.opSet(t.path + "model", previous.str("model")))
                            if (t.hasEffort) previous.strOrNull("reasoningEffort")?.let { back += DshApi.opSet(t.path + "reasoningEffort", it) }
                            api.hostSettingsMutate(t.ns, back, rev)
                        } catch (_: Exception) {}
                        toast(ctx, L.t("写入后宿主读回的默认模型没有变化，已尝试恢复原值，请在电脑上核对默认模型", "Read-back didn't match; tried to restore the old value. Please check on the computer."))
                    }
                } catch (ex: ApiError) {
                    if (ex.code == "settings-conflict") toast(ctx, L.t("默认模型刚在别处被改过，已刷新，请再选一次", "Changed elsewhere; refreshed, please pick again"))
                    else toast(ctx, ex.userText())
                } catch (ex: Exception) { toast(ctx, ex.userText()) }
                busy = false
                epoch++
            }
        }
    }
}

@Suppress("unused")
private fun JsonObject.withKey(k: String, v: String) = JsonObject(toMutableMap().apply { put(k, JsonPrimitive(v)) })
