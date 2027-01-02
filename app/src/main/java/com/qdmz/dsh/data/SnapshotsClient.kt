package com.qdmz.dsh.data

import com.qdmz.dsh.core.ApiError
import com.qdmz.dsh.core.DshApi
import com.qdmz.dsh.core.jsonOf
import kotlinx.serialization.json.JsonObject
import java.util.Collections
import java.util.WeakHashMap

/**
 * 快照与 Git 拉取的双通路客户端（v1.1.19）。
 *
 * 官方 dsh-mobile-plugin（0.5.229 实查）没有 /snapshots/… 与 /git/pull，只有打了快照补丁的
 * 宿主才有；这两组接口的正式落点是独立扩展 dsh-mobile-devtools（/api/dsh-mobile-devtools/…，
 * 经 extension/data 转发，请求/回包字段相同）。之前 App 只走移动插件路由，没打补丁的宿主
 * 即使装了 devtools 也只会看到「宿主版本过旧」。
 *
 * 顺序：先走移动插件原生路由；回 404（ApiError.isOldHostFeature）就改走 devtools 并记住
 * （按 DshApi 实例，切宿主自动失效）。devtools 也没装（service-unknown）时抛回原来的 404，
 * 界面按「两边都没有」降级说明，不崩。
 */
class SnapshotsClient(private val api: DshApi) {
    private val dev = DevtoolsApi(api)

    private suspend fun route(native: suspend () -> JsonObject, ext: suspend (DevtoolsApi) -> JsonObject): JsonObject {
        if (viaDevtools.contains(api)) return ext(dev)
        try {
            return native()
        } catch (e: ApiError) {
            // 桌面版另外把「无 code 的纯 401」当作路由不存在：部分宿主（移动插件 0.5.238 + DSH 0.2.3）没有 /snapshots 系列路由时由网页层回 401。
            // 安卓版 isDesktop 恒为 false，行为不变。
            val missingRoute = e.isOldHostFeature || (com.qdmz.dsh.AppFlavor.isDesktop && e.httpStatus == 401 && e.code.isBlank())
            if (!missingRoute) throw e
            val r = try {
                ext(dev)
            } catch (d: ApiError) {
                if (DevtoolsApi.isNotInstalled(d)) throw e
                throw d
            }
            viaDevtools.add(api)
            return r
        }
    }

    suspend fun list(ws: String) = route({ api.snapshotsList(ws) }) {
        it.call("GET", q("snapshots/list", "workspaceId" to ws))
    }

    suspend fun create(ws: String, label: String?) = route({ api.snapshotCreate(ws, label) }) {
        it.call("POST", "snapshots/create", jsonOf("workspaceId" to ws, "label" to label?.trim()?.ifBlank { null }))
    }

    suspend fun diff(ws: String, id: String, path: String? = null) = route({ api.snapshotDiff(ws, id, path) }) {
        it.call("GET", q("snapshots/diff", "workspaceId" to ws, "id" to id, "path" to path?.ifBlank { null }))
    }

    suspend fun restore(ws: String, id: String) = route({ api.snapshotRestore(ws, id) }) {
        it.call("POST", "snapshots/restore", jsonOf("workspaceId" to ws, "id" to id))
    }

    suspend fun config(ws: String, autoSnapshot: Boolean? = null, retention: Int? = null) =
        route({ api.snapshotConfig(ws, autoSnapshot, retention) }) {
            it.call("POST", "snapshots/config", jsonOf("workspaceId" to ws, "autoSnapshot" to autoSnapshot, "retention" to retention))
        }

    suspend fun gitPull(ws: String, repo: String?) = route({ api.gitPull(ws, repo) }) {
        it.call("POST", "git/pull", jsonOf("workspaceId" to ws, "repo" to repo?.ifBlank { null }))
    }

    companion object {
        /** 已确认要走 devtools 的宿主连接（弱引用，DshApi 换了就自然失效）。 */
        private val viaDevtools: MutableSet<DshApi> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

        private fun q(path: String, vararg pairs: Pair<String, String?>): String {
            val s = pairs.mapNotNull { (k, v) -> v?.let { "$k=" + java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") } }
            return if (s.isEmpty()) path else "$path?" + s.joinToString("&")
        }
    }
}
