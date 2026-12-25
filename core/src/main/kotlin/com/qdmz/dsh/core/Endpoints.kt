package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 业务端点（路径见契约 §4，字段以宿主 lib/mobile 下各 js 为准）。
 * 绝大多数返回解封后的 JsonObject，由界面层按字段宽松读取（宿主形状随版本变）。
 */
class DshApi(val client: ApiClient) {
    private suspend fun get(ep: String, vararg q: Pair<String, String?>, private: JsonObject? = null) = client.get(ep, *q, private = private)
    private suspend fun post(ep: String, body: JsonObject = JsonObject(emptyMap())) = client.post(ep, body)

    /* ── 状态与连接 ── */
    suspend fun status() = get("/status")
    suspend fun connectionInfo() = get("/connection-info")
    suspend fun revokeSelf() = post("/device-credential/revoke")
    suspend fun pairedDevices() = get("/paired-devices")
    suspend fun revokeDevice(deviceId: String) = post("/paired-devices/revoke", jsonOf("deviceId" to deviceId))
    suspend fun deviceProfile() = get("/device-profile")

    /* ── 会话 ── */
    suspend fun sessions(rev: String? = null, archived: Boolean = false) =
        get("/sessions", "rev" to rev, "archived" to if (archived) "1" else null)
    suspend fun messages(sessionId: String, afterSeq: Long? = null, beforeSeq: Long? = null, limit: Int? = null,
                         parentSessionId: String? = null, mode: String? = null) =
        get("/session/messages", "sessionId" to sessionId, "parentSessionId" to parentSessionId, "mode" to mode,
            "afterSeq" to afterSeq?.toString(), "beforeSeq" to beforeSeq?.toString(), "limit" to limit?.toString())
    suspend fun step(sessionId: String, step: JsonObject): JsonObject {
        val q = mutableListOf<Pair<String, String?>>("sessionId" to sessionId, "kind" to (if (step.str("kind") == "think") "think" else "tool"))
        step.strOrNull("callId")?.let { q += "callId" to it }
        step.longOrNull("index")?.let { q += "index" to it.toString() }
        step.longOrNull("seq")?.let { q += "seq" to it.toString() }
        step.longOrNull("resultSeq")?.let { q += "resultSeq" to it.toString() }
        return get("/session/step", *q.toTypedArray())
    }

    /**
     * 发送。content 为块数组（text / image{mediaType,data|uploadId,name}）。
     * mode：'queue' 运行中排队 | 'steer' 运行中插话。modelSelection 随消息带上。
     */
    suspend fun send(sessionId: String, content: List<JsonObject>, clientMessageId: String, mode: String = "queue", modelSelection: JsonObject? = null) =
        post("/session/send", jsonOf("sessionId" to sessionId, "content" to content, "clientMessageId" to clientMessageId,
            "mode" to mode, "modelSelection" to modelSelection))
    suspend fun markRead(sessionId: String) = post("/session/read", jsonOf("sessionId" to sessionId))
    suspend fun stop(sessionId: String) = post("/session/stop", jsonOf("sessionId" to sessionId))
    suspend fun newSession(cwd: String?, agentPreset: String? = null) = post("/session/new", jsonOf("cwd" to cwd?.ifBlank { null }, "agentPreset" to agentPreset))
    suspend fun rename(sessionId: String, title: String) = post("/session/rename", jsonOf("sessionId" to sessionId, "title" to title))
    suspend fun fork(sessionId: String) = post("/session/fork", jsonOf("sessionId" to sessionId))
    suspend fun search(query: String) = get("/session/search", private = jsonOf("query" to query))
    suspend fun searchPublic(query: String) = get("/session/search", "query" to query)
    suspend fun models(sessionId: String) = get("/session/models", "sessionId" to sessionId)
    suspend fun selectModel(sessionId: String, provider: String, model: String, effort: String?) =
        post("/session/select-model", jsonOf("sessionId" to sessionId, "provider" to provider, "model" to model, "reasoningEffort" to effort))
    suspend fun attachment(sessionId: String, attachmentId: String) =
        post("/session/attachment", jsonOf("sessionId" to sessionId, "attachmentId" to attachmentId))
    suspend fun sessionStats(sessionId: String) = get("/session/stats", "sessionId" to sessionId)
    suspend fun statsOverview(range: String? = null) = get("/stats/overview", "range" to range)
    suspend fun commands(sessionId: String) = get("/commands", "sessionId" to sessionId)
    suspend fun skills(sessionId: String) = get("/skills", "sessionId" to sessionId)
    /** 会话日志 ZIP（分块信封下载）。 */
    suspend fun sessionLog(sessionId: String, includeDescendants: Boolean = true) =
        client.getFileChunks("$API_PREFIX/session-log", listOf("sessionId" to sessionId, "includeDescendants" to includeDescendants.toString()))
    suspend fun sessionGoal(sessionId: String) = get("/session/goal", "sessionId" to sessionId)
    suspend fun respondApproval(rpcId: String, sessionId: String, approvalId: String, outcome: String, reason: String?) =
        post("/approval/respond", jsonOf("rpcId" to rpcId, "sessionId" to sessionId, "approvalId" to approvalId, "outcome" to outcome, "reason" to reason?.ifBlank { null }))
    suspend fun respondQuestion(rpcId: String, sessionId: String, answers: List<JsonObject>) =
        post("/question/respond", jsonOf("rpcId" to rpcId, "sessionId" to sessionId, "answer" to mapOf("answers" to answers)))

    /** 读宿主文件前 maxBytes（每段 ≤2MiB 顺序取）。 */
    suspend fun readFile(path: String, sessionId: String?, maxBytes: Int): FileBytes {
        val segment = 2 * 1024 * 1024
        val out = java.io.ByteArrayOutputStream()
        var fileSize = -1L
        var mediaType = ""
        var offset = 0L
        while (out.size() < maxBytes) {
            val seg = client.requestFileChunks("$API_PREFIX/file/read",
                jsonOf("path" to path, "length" to segment, "offset" to (if (offset > 0) offset else null), "sessionId" to sessionId?.ifBlank { null }))
            if (seg.fileSize >= 0) fileSize = seg.fileSize
            if (seg.mediaType.isNotEmpty()) mediaType = seg.mediaType
            out.write(seg.bytes)
            offset += seg.bytes.size
            if (seg.bytes.size < segment || (fileSize >= 0 && offset >= fileSize)) break
        }
        val all = out.toByteArray()
        val cut = if (all.size > maxBytes) all.copyOf(maxBytes) else all
        return FileBytes(cut, mediaType, fileSize, if (fileSize >= 0) fileSize > cut.size else all.size > maxBytes)
    }
    /** 交付文件下载（present 声明过的文件即使在工作区外也可取；相对路径按会话 cwd 解析）。 */
    suspend fun readSessionFile(sessionId: String, path: String, maxBytes: Int): FileBytes {
        val segment = 2 * 1024 * 1024
        val out = java.io.ByteArrayOutputStream()
        var fileSize = -1L; var mediaType = ""; var offset = 0L
        while (out.size() < maxBytes) {
            val seg = client.requestFileChunks("$API_PREFIX/session/file",
                jsonOf("sessionId" to sessionId, "path" to path, "length" to segment, "offset" to (if (offset > 0) offset else null)))
            if (seg.fileSize >= 0) fileSize = seg.fileSize
            if (seg.mediaType.isNotEmpty()) mediaType = seg.mediaType
            out.write(seg.bytes); offset += seg.bytes.size
            if (seg.bytes.size < segment || (fileSize >= 0 && offset >= fileSize)) break
        }
        val all = out.toByteArray()
        val cut = if (all.size > maxBytes) all.copyOf(maxBytes) else all
        return FileBytes(cut, mediaType, fileSize, if (fileSize >= 0) fileSize > cut.size else all.size > maxBytes)
    }
    suspend fun fileStat(path: String, sessionId: String?) = post("/file/stat", jsonOf("path" to path, "sessionId" to sessionId))
    suspend fun fileCreate(path: String, content: String, sessionId: String?) = post("/file/create", jsonOf("path" to path, "content" to content, "sessionId" to sessionId))
    suspend fun fileDelete(path: String, sessionId: String?) = post("/file/delete", jsonOf("path" to path, "sessionId" to sessionId))
    suspend fun fileRename(path: String, newName: String, sessionId: String?) = post("/file/rename", jsonOf("path" to path, "name" to newName, "sessionId" to sessionId))

    /* ── 工作区 / 目录 ── */
    suspend fun workspaces(fresh: Boolean = false) = get("/workspaces", "fresh" to if (fresh) "1" else null)
    suspend fun listDirs(path: String?) = get("/directory/list", private = path?.takeIf { it.isNotBlank() }?.let { jsonOf("path" to it) })
    suspend fun listing(path: String?) = get("/directory/listing", private = path?.takeIf { it.isNotBlank() }?.let { jsonOf("path" to it) })
    suspend fun roots() = get("/directory/roots")
    suspend fun createDirectory(path: String, name: String) = post("/directory/create", jsonOf("path" to path, "name" to name))
    suspend fun createWorkspace(path: String) = post("/workspace/create", jsonOf("path" to path))
    suspend fun renameWorkspace(id: String, title: String) = post("/workspace/rename", jsonOf("workspaceId" to id, "title" to title))
    suspend fun deleteWorkspace(id: String) = post("/workspace/delete", jsonOf("workspaceId" to id))
    suspend fun moveSession(workspaceId: String, sessionId: String) = post("/workspace/move-session", jsonOf("workspaceId" to workspaceId, "sessionId" to sessionId))
    suspend fun setPinned(sessionId: String, pinned: Boolean) = post(if (pinned) "/workspace/pin-session" else "/workspace/unpin-session", jsonOf("sessionId" to sessionId))
    suspend fun setArchived(sessionId: String, archived: Boolean, stopActivity: Boolean = false) =
        post(if (archived) "/workspace/archive-session" else "/workspace/unarchive-session", jsonOf("sessionId" to sessionId, "stopActivity" to if (archived && stopActivity) true else null))
    suspend fun clearArchived() = post("/workspace/clear-archived", jsonOf("confirm" to true))

    /* ── Git ── */
    private fun gq(ws: String, repo: String?) = arrayOf("workspaceId" to ws, "repo" to repo?.ifBlank { null })
    private fun gb(ws: String, repo: String?, vararg more: Pair<String, Any?>) = jsonOf("workspaceId" to ws, "repo" to repo?.ifBlank { null }, *more)
    suspend fun gitRepo(ws: String, repo: String?) = get("/git/repo", *gq(ws, repo))
    suspend fun gitOverview(ws: String, repo: String?) = get("/git/overview", *gq(ws, repo))
    suspend fun gitStatus(ws: String, repo: String?) = get("/git/status", *gq(ws, repo))
    suspend fun gitDiff(ws: String, repo: String?, path: String, staged: Boolean, commit: String?) =
        get("/git/diff", *gq(ws, repo), "staged" to if (staged) "1" else null, "commit" to commit, private = jsonOf("path" to path))
    suspend fun gitLog(ws: String, repo: String?, skip: Int, limit: Int) = get("/git/log", *gq(ws, repo), "limit" to "$limit", "skip" to "$skip")
    suspend fun gitShow(ws: String, repo: String?, hash: String) = get("/git/show", *gq(ws, repo), "hash" to hash)
    suspend fun gitBranches(ws: String, repo: String?) = get("/git/branches", *gq(ws, repo))
    suspend fun gitStage(ws: String, repo: String?, paths: List<String>, unstage: Boolean) =
        post(if (unstage) "/git/unstage" else "/git/stage", gb(ws, repo, if (paths.isEmpty()) "all" to true else "paths" to paths))
    suspend fun gitCommit(ws: String, repo: String?, message: String) = post("/git/commit", gb(ws, repo, "message" to message))
    suspend fun gitCommitMessage(ws: String, repo: String?, provider: String, model: String) =
        post("/git/commit-message", gb(ws, repo, "provider" to provider, "model" to model))
    suspend fun gitCheckout(ws: String, repo: String?, branch: String, create: Boolean) =
        post("/git/checkout", gb(ws, repo, "branch" to branch, "create" to if (create) true else null))
    /** 推送当前分支到已有上游，永不强推：{ok, branch, upstream, pushedCommits, ahead, behind}；非快进回 REJECTED、远端钩子拒绝回 PUSH_REJECTED。预览走 gitRepo（branch/upstream/ahead/behind/dirtyCount）。 */
    suspend fun gitPush(ws: String, repo: String?) = post("/git/push", gb(ws, repo))
    /** 拉取上游，只做 fast-forward：{ok, branch, before, after, changedFiles}；脏/无上游/分叉/认证失败回 409 对应 code。 */
    suspend fun gitPull(ws: String, repo: String?) = post("/git/pull", gb(ws, repo))

    /* ── 工作区快照（影子 git 仓库，不碰工作区自己的 .git；非 git 工作区也能用） ── */
    suspend fun snapshotsList(ws: String) = get("/snapshots/list", "workspaceId" to ws)
    suspend fun snapshotCreate(ws: String, label: String?) =
        post("/snapshots/create", jsonOf("workspaceId" to ws, "label" to label?.trim()?.ifBlank { null }))
    /** path 为私密参数走 X-Dsh-Params；不带 path 只回文件清单，带 path 另含行级 diff 文本。 */
    suspend fun snapshotDiff(ws: String, id: String, path: String? = null) =
        get("/snapshots/diff", "workspaceId" to ws, "id" to id, private = path?.ifBlank { null }?.let { jsonOf("path" to it) })
    suspend fun snapshotRestore(ws: String, id: String) = post("/snapshots/restore", jsonOf("workspaceId" to ws, "id" to id))
    suspend fun snapshotConfig(ws: String, autoSnapshot: Boolean? = null, retention: Int? = null) =
        post("/snapshots/config", jsonOf("workspaceId" to ws, "autoSnapshot" to autoSnapshot, "retention" to retention))
    suspend fun gitPrs(ws: String, repo: String?, state: String) = get("/git/prs", *gq(ws, repo), "state" to state)
    suspend fun gitPrChecks(ws: String, repo: String?, number: Int) = get("/git/pr/checks", *gq(ws, repo), "number" to "$number")
    suspend fun gitPrComments(ws: String, repo: String?, number: Int) = get("/git/pr/comments", *gq(ws, repo), "number" to "$number")
    suspend fun gitPrReady(ws: String, repo: String?, number: Int) = post("/git/pr/ready", gb(ws, repo, "number" to number))
    suspend fun gitPrMerge(ws: String, repo: String?, number: Int, method: String) = post("/git/pr/merge", gb(ws, repo, "number" to number, "method" to method))

    /* ── 后台任务 / 过程时间线 / 监控 ── */
    suspend fun jobsCancel(sessionId: String?, jobId: String) = post("/jobs/cancel", jsonOf("sessionId" to sessionId?.ifBlank { null }, "jobId" to jobId))
    suspend fun runTimeline(sessionId: String, turn: Int? = null) = get("/session/run-timeline", "sessionId" to sessionId, "turn" to turn?.toString())
    suspend fun monitor(rev: String? = null) = get("/monitor", "rev" to rev)
    suspend fun sideQuestion(body: JsonObject) = post("/session/side-question", body)
    suspend fun teamMode(body: JsonObject) = post("/session/team-mode", body)
    suspend fun setTeamMode(sessionId: String, enabled: Boolean) = post("/session/team-mode", jsonOf("sessionId" to sessionId, "enabled" to enabled))
    suspend fun askSide(sessionId: String, question: String) =
        post("/session/side-question", jsonOf("sessionId" to sessionId, "question" to question, "content" to listOf(textBlock(question))))

    /* ── 排队消息（session/queue 帧里的 items：{ id, placement:'queued'|'steering', message:{ id, content } }） ── */
    /** 编辑排队消息的正文。 */
    suspend fun queueEdit(sessionId: String, itemId: String, text: String) =
        post("/session/queue/update", jsonOf("sessionId" to sessionId, "itemId" to itemId,
            "action" to mapOf("kind" to "edit", "content" to listOf(textBlock(text)))))
    /** 撤回排队消息。 */
    suspend fun queueRemove(sessionId: String, itemId: String) =
        post("/session/queue/update", jsonOf("sessionId" to sessionId, "itemId" to itemId, "action" to mapOf("kind" to "remove")))
    /** 把排队消息改为立即插话（仅运行中）。 */
    suspend fun queueSteer(sessionId: String, itemId: String) =
        post("/session/queue/update", jsonOf("sessionId" to sessionId, "itemId" to itemId, "action" to mapOf("kind" to "steer")))

    /* ── 本轮结束摘要 ── */
    /** 某一轮改过的文件（含前后文本，可能 truncated）：{ files:[{ path, oldText?, newText? }], truncated? }。 */
    suspend fun sessionChanges(sessionId: String, turn: Int) = get("/session/changes", "sessionId" to sessionId, "turn" to turn.toString())
    /** 停止 / 结束交代：{ summary:{ did[], saw[], unfinished?[], outboundCount?, closing? }, source }。 */
    suspend fun stopSummary(sessionId: String, turn: Int?) = get("/session/stop-summary", "sessionId" to sessionId, "turn" to turn?.toString())
    /** 产出文件现状：{ items:[{ path, status:'ok'|'missing'|'denied', size?, mtime? }] }。 */
    suspend fun artifacts(sessionId: String, paths: List<String>) = post("/session/artifacts", jsonOf("sessionId" to sessionId, "paths" to paths))

    /* ── 宿主语音识别（voice 系列端点） ── */
    /** { ok, enabled, providers[], default, features, lang, limits:{ maxSeconds, maxBytes, … } }；default 为 null 表示没有可用识别服务。 */
    suspend fun voiceCapabilities() = get("/voice/capabilities")
    /** 整段识别：16 kHz / 16-bit / 单声道 PCM WAV 的 base64。回 { text, lang?, provider, durationMs }。 */
    suspend fun voiceTranscribe(wavBase64: String, lang: String = "auto") =
        client.post("/voice/transcribe", jsonOf("audio" to wavBase64, "format" to mapOf("rate" to 16000, "bits" to 16, "channels" to 1), "lang" to lang), "lang" to lang)

    /** 全局模型目录与默认模型（不带 sessionId）：defaultModel 是新会话的落点。 */
    suspend fun modelsGlobal() = get("/session/models")

    /* ── 子代理 ── */
    suspend fun subagents(sessionId: String) = get("/subagents", "sessionId" to sessionId)
    suspend fun subagentPrompt(parent: String, child: String, content: List<JsonObject>, clientMessageId: String) =
        post("/subagents/prompt", jsonOf("parentSessionId" to parent, "childSessionId" to child, "content" to content,
            "clientMessageId" to clientMessageId, "delivery" to "queue"))
    suspend fun subagentInterrupt(parent: String, child: String) = post("/subagents/interrupt", jsonOf("parentSessionId" to parent, "childSessionId" to child))

    /* ── 定时任务 ── */
    suspend fun scheduleCatalog() = get("/schedule/catalog")
    suspend fun scheduleList(sessionId: String) = get("/schedule/list", "sessionId" to sessionId)
    suspend fun scheduleView(id: String, sessionId: String?) = get("/schedule/view", "id" to id, "sessionId" to sessionId)
    suspend fun scheduleHistory(id: String, sessionId: String?, limit: Int = 20) = get("/schedule/history", "sessionId" to sessionId, "id" to id, "limit" to "$limit")
    suspend fun scheduleAction(action: String, id: String) = post("/schedule/$action", jsonOf("id" to id))
    suspend fun scheduleDelete(id: String, sessionId: String?) = post("/schedule/delete", jsonOf("id" to id, "sessionId" to sessionId?.ifBlank { null }))
    suspend fun scheduleCreate(title: String, prompt: String, timing: JsonObject, target: JsonObject?) =
        post("/schedule/create", jsonOf("title" to title, "prompt" to prompt, "timing" to timing, "target" to target))
    suspend fun scheduleUpdate(id: String, patch: JsonObject, expectedUpdatedAt: String?) =
        post("/schedule/update", jsonOf("id" to id, "patch" to patch, "expectedUpdatedAt" to expectedUpdatedAt?.ifBlank { null }))

    /* ── Agent 预设 / 技能 ── */
    suspend fun agentPresets() = get("/agent-presets")
    suspend fun agentPresetRead(id: String) = post("/agent-presets/read", jsonOf("agentPreset" to id))
    suspend fun agentPresetCopy(from: String, id: String, name: String?) = post("/agent-presets/copy", jsonOf("from" to from, "agentPreset" to id, "name" to name?.ifBlank { null }))
    suspend fun agentPresetRemove(id: String) = post("/agent-presets/remove", jsonOf("agentPreset" to id))
    suspend fun agentPresetDefault(id: String) = post("/agent-presets/default", jsonOf("agentPreset" to id))
    suspend fun skillList(sessionId: String?) = get("/skill/list", "sessionId" to sessionId)
    suspend fun skillContent(sessionId: String?, name: String, scope: String?) = get("/skill/content", "sessionId" to sessionId, "name" to name, "scope" to scope)
    suspend fun skillCreate(sessionId: String?, name: String, content: String, scope: String?) = post("/skill/create", jsonOf("sessionId" to sessionId, "name" to name, "content" to content, "scope" to scope))
    suspend fun skillSave(sessionId: String?, name: String, scope: String?, content: String, baseRevision: String, baseContent: String?) =
        post("/skill/save", jsonOf("sessionId" to sessionId, "name" to name, "scope" to scope, "content" to content, "baseRevision" to baseRevision, "baseContent" to baseContent))
    suspend fun skillDelete(sessionId: String?, name: String, scope: String?, baseRevision: String?) =
        post("/skill/delete", jsonOf("sessionId" to sessionId, "name" to name, "scope" to scope, "baseRevision" to baseRevision))
    suspend fun skillTrash() = get("/skill/trash")
    suspend fun skillRestore(sessionId: String?, entry: String) = post("/skill/trash/restore", jsonOf("sessionId" to sessionId, "entry" to entry))

    /* ── 插件 ── */
    suspend fun plugins() = get("/plugins")
    suspend fun pluginBundles() = get("/plugin/market")
    suspend fun pluginRegistries() = get("/plugin/market/registries")
    suspend fun pluginCatalog(q: String, offset: Int, limit: Int) = get("/plugin/catalog", "q" to q.trim().ifEmpty { null }, "offset" to "$offset", "limit" to "$limit")
    suspend fun pluginInspect(spec: String) = post("/plugin/market/inspect", jsonOf("spec" to spec))
    suspend fun pluginDetail(name: String, language: String = "zh-CN") = get("/plugin/market/detail", "name" to name, "language" to language)
    suspend fun pluginVersions(name: String, registry: String?) = get("/plugin/market/versions", "name" to name, "registry" to registry?.ifBlank { null })
    suspend fun pluginInstall(spec: String, requestId: String, registry: String?) = post("/plugin/market/install", jsonOf("spec" to spec, "requestId" to requestId, "registry" to registry?.ifBlank { null }))
    suspend fun pluginUpdate(name: String, version: String, requestId: String, registry: String?) =
        post("/plugin/market/update", jsonOf("name" to name, "version" to version, "requestId" to requestId, "registry" to registry?.ifBlank { null }))
    suspend fun pluginRemove(name: String, requestId: String) = post("/plugin/market/remove", jsonOf("name" to name, "requestId" to requestId))
    suspend fun pluginProgress(requestId: String) = get("/plugin/market/progress", "requestId" to requestId)
    suspend fun pluginCancel(requestId: String) = post("/plugin/market/cancel", jsonOf("requestId" to requestId))
    suspend fun pluginEnabled(name: String, enabled: Boolean) = post("/plugin/market/enabled", jsonOf("name" to name, "enabled" to enabled))
    suspend fun pluginSelf() = get("/plugin/self")
    suspend fun pluginSelfAuto(enabled: Boolean) = post("/plugin/self/auto", jsonOf("enabled" to enabled))
    suspend fun pluginUpdateStatus() = get("/plugin/update/status")
    suspend fun pluginUpdateCheck() = post("/plugin/update/check")
    suspend fun pluginUpdateApply(force: Boolean = false) = post("/plugin/update/apply", jsonOf("force" to if (force) true else null))
    suspend fun pluginUpdateDefer(minutes: Int) = post("/plugin/update/defer", jsonOf("minutes" to minutes))

    /* ── 宿主设置 / 模型 / 渠道 ── */
    suspend fun hostSettings() = get("/host-settings")
    suspend fun hostSettingsMutate(ns: String, ops: List<JsonObject>, expectedRevision: Long?) =
        post("/host-settings/mutate", jsonOf("ns" to ns, "ops" to ops, "expectedRevision" to expectedRevision?.takeIf { it > 0 }))
    suspend fun llmProviders() = get("/llm/providers")
    suspend fun llmModels() = get("/llm/models")
    suspend fun modelMeta(q: String?) = get("/model-meta", "q" to q?.ifBlank { null })
    suspend fun modelMetaApply(body: JsonObject) = post("/model-meta/apply", body)
    suspend fun channels() = get("/channels")
    suspend fun channelDiscover(id: String?, protocol: String, baseUrl: String) = post("/channels/discover", jsonOf("id" to id?.ifBlank { null }, "protocol" to protocol, "baseUrl" to baseUrl))
    suspend fun channelSave(id: String?, name: String, protocol: String, baseUrl: String, models: List<JsonObject>, apiKey: String? = null) =
        post("/channels/save", channelSaveBody(id, name, protocol, baseUrl, models, apiKey))
    suspend fun channelDelete(id: String) = post("/channels/delete", jsonOf("id" to id))
    /**
     * DeepSeek 账号（只读）。宿主强制要求 version / locale / timezoneOffsetSeconds 三个查询参数
     * （缺一个就回 400 bad-request），timezone（IANA 名）可选。
     */
    suspend fun deepseekAccount(
        version: String,
        locale: String = java.util.Locale.getDefault().toLanguageTag(),
        timezoneOffsetSeconds: Int = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000,
        timezone: String? = java.util.TimeZone.getDefault().id,
    ) = get("/deepseek-account", "version" to version.ifBlank { "0" }, "locale" to locale.ifBlank { "zh-CN" },
        "timezoneOffsetSeconds" to timezoneOffsetSeconds.toString(), "timezone" to timezone?.ifBlank { null })

    /* ── 收件箱 / 上传 / 其它开关 ── */
    suspend fun inboxStatus() = get("/inbox/status")
    suspend fun inboxClear() = post("/inbox/clear", jsonOf("confirm" to true))
    suspend fun inboxAuto(enabled: Boolean) = post("/inbox/auto", jsonOf("enabled" to enabled))
    suspend fun narration() = get("/narration")
    suspend fun setNarration(enabled: Boolean) = post("/narration", jsonOf("enabled" to enabled))
    suspend fun projectWrites(path: String) = get("/project/writes", private = jsonOf("path" to path))
    suspend fun setProjectWrites(path: String, paused: Boolean) = post("/project/writes", jsonOf("path" to path, "paused" to paused))

    /* ── 内置浏览器 / 网页版 ── */
    /** 宿主网页版：{ available, port, token } 或 { available:false, reason }。需要 manage 权限。 */
    suspend fun hostWeb() = get("/host-web")
    fun previewProxy(port: Int, host: String = "localhost", scheme: String = "http", webapp: Boolean = false,
                     bindHost: String = "127.0.0.1", preferredLocalPort: Int = port, onError: (String) -> Unit = {}) =
        PreviewProxy(client, port, host, scheme, webapp, preferredLocalPort = preferredLocalPort, bindHost = bindHost, onError = onError)

    /* ── 中转控制 ── */
    suspend fun relayConfig() = get("/relay/config")
    suspend fun relayConfigSave(patch: JsonObject) = post("/relay/config/save", patch)
    suspend fun relayEnabled(enabled: Boolean) = post("/relay/enabled", jsonOf("enabled" to enabled))
    suspend fun relayReconnect() = post("/relay/reconnect")
    suspend fun relayDiagnostics() = get("/relay/diagnostics")
    suspend fun relayProbe() = post("/relay/probe")
    suspend fun relayCheckPort() = post("/relay/check-port")
    suspend fun relayRestartSidecar() = post("/relay/restart-sidecar")

    /**
     * 文件分片上传（落到宿主收件箱或 destPath）。优先 v3 二进制分片（caps.wire='bin'），
     * 宿主不认 v3 时回落到 v2 的 base64 分片。返回 finish 回包 { path, name, bytes, uploadId }。
     */
    suspend fun upload(
        name: String, size: Long, read: (offset: Long, len: Int) -> ByteArray,
        destPath: String? = null, sessionId: String? = null, onProgress: (Long) -> Unit = {},
    ): JsonObject {
        val begin = post("/upload/begin", jsonOf("name" to name, "size" to size, "destPath" to destPath?.ifBlank { null },
            "sessionId" to sessionId?.ifBlank { null }, "caps" to mapOf("wire" to "bin", "pipeline" to 1)))
        val uploadId = begin.str("uploadId")
        if (uploadId.isEmpty()) throw ApiError(0, "bad-response", Tr.t("上传没有返回 uploadId", "Upload returned no uploadId"))
        try {
            if (begin.str("wire") == "bin") {
                val chunk = begin.long("chunkSize", 4L * 1024 * 1024).coerceIn(64L * 1024, 4L * 1024 * 1024).toInt()
                var offset = 0L
                while (offset < size) {
                    val len = minOf(chunk.toLong(), size - offset).toInt()
                    val piece = read(offset, len)
                    val received = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { client.uploadBinChunkBlocking(uploadId, offset, piece) }
                    offset = if (received > offset) received else offset + len
                    onProgress(offset)
                }
            } else {
                val chunk = begin.long("chunkSize", 256L * 1024).coerceIn(16L * 1024, 1024L * 1024).toInt()
                var offset = 0L
                var index = 0
                while (offset < size) {
                    val len = minOf(chunk.toLong(), size - offset).toInt()
                    val piece = read(offset, len)
                    post("/upload/chunk", jsonOf("uploadId" to uploadId, "index" to index, "data" to Bytes.b64Encode(piece)))
                    offset += len; index += 1
                    onProgress(offset)
                }
            }
            return post("/upload/finish", jsonOf("uploadId" to uploadId))
        } catch (e: Exception) {
            try { post("/upload/abort", jsonOf("uploadId" to uploadId)) } catch (_: Exception) {}
            throw e
        }
    }

    /* ── 扩展页（extension catalog / cards / data） ── */
    /** 这台电脑能给手机装的全部扩展：{ packages:[{slug,name,description,versionName,capabilities,size,fileCount,files,hostData}] } */
    suspend fun extensionCatalog() = get("/extension/catalog")
    /** 整包 zip（base64）：{ slug, size, sha256, content }；老宿主无 zip 时 404，走逐文件。 */
    suspend fun extensionArchive(slug: String) = get("/extension/catalog/archive", "slug" to slug)
    suspend fun extensionFile(slug: String, path: String) = get("/extension/catalog/file", "slug" to slug, "path" to path)
    /** 会话里的扩展卡片：{ cards:[...] } */
    suspend fun extensionCards(sessionId: String) = get("/extension/cards", "sessionId" to sessionId)
    /** 扩展页请宿主代取数据：{ service, path, method?, body?, contentType? } */
    suspend fun extensionData(service: String, path: String, method: String = "GET", body: String? = null, contentType: String? = null) =
        post("/extension/data", jsonOf("service" to service, "path" to path, "method" to method, "body" to body, "contentType" to contentType))

    /* ── 换机同步 ── */
    /** 申领一次性同步券：{ host, tickets:[...] }（新机入场用，count 封顶 8）。 */
    suspend fun syncTickets(count: Int = 1) = post("/sync/tickets", jsonOf("count" to count))
    suspend fun syncInbox(since: Long = 0) = get("/sync/inbox", "since" to since.toString())

    /** 通用调用（「接口控制台」页用）：任意契约端点。 */
    suspend fun raw(method: String, endpoint: String, query: List<Pair<String, String>>, body: JsonObject?) =
        client.request(method, API_PREFIX + endpoint, query, null, if (method == "GET") null else (body ?: JsonObject(emptyMap())))

    companion object {
        /**
         * /channels/save 请求体。宿主契约：新建（无 id）必须带 apiKey，宿主写入凭据库；
         * 编辑留空 = 沿用原 Key（不带字段，绝不发空串覆盖）。v1.1.11 前 App 从不发 apiKey，
         * 新建自建渠道/导入为自建恒被宿主 400「API Key 不能为空」拒绝——自定义模型保存不了的根因。
         */
        fun channelSaveBody(id: String?, name: String, protocol: String, baseUrl: String, models: List<JsonObject>, apiKey: String?) =
            jsonOf("id" to id?.ifBlank { null }, "name" to name, "protocol" to protocol, "baseUrl" to baseUrl,
                "apiKey" to apiKey?.trim()?.ifBlank { null }, "models" to models)
        fun textBlock(text: String) = buildJsonObject { put("type", "text"); put("text", text) }
        fun imageBlock(mediaType: String, base64: String?, uploadId: String?, name: String?) = jsonOf(
            "type" to "image", "mediaType" to mediaType, "data" to base64, "uploadId" to uploadId, "name" to name)
        fun newClientMessageId() = Bytes.b64urlEncode(E2ee.randomBytes(12))
        fun newRequestId() = "a-" + Bytes.hexEncode(E2ee.randomBytes(8))
        fun opSet(path: List<String>, value: Any?) = buildJsonObject {
            put("op", "set"); put("path", JsonArray(path.map { JsonPrimitive(it) })); put("value", toJsonElement(value) ?: kotlinx.serialization.json.JsonNull)
        }
        fun opUnset(path: List<String>) = buildJsonObject { put("op", "unset"); put("path", JsonArray(path.map { JsonPrimitive(it) })) }
    }
}
