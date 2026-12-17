package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 管理页端点探针（默认跳过）：DSH_LIVE=1、有 build/probe.flag 且有 build/live-session.json 时运行，原文写进 build/probe/。 */
class ProbeTest {
    @Test fun probe() {
        val store = File(System.getProperty("user.dir"), "build/live-session.json")
        LiveGate.liveRelay()
        assumeTrue(File(System.getProperty("user.dir"), "build/probe.flag").exists() && store.exists())
        val identity = DshJson.decodeFromString(DeviceIdentity.serializer(), File(System.getProperty("user.dir"), "build/live-identity.json").readText())
        val session = DshJson.decodeFromString(HostSession.serializer(), store.readText())
        val api = DshApi(ApiClient(session, identity, onSessionChanged = { store.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }))
        val out = File(System.getProperty("user.dir"), "build/probe").apply { mkdirs() }
        val only = (File(System.getProperty("user.dir"), "build/probe.flag").readText()).split(',').filter { it.isNotBlank() }
        val calls: List<Pair<String, suspend () -> Any?>> = listOf(
            "plugin-market" to { api.pluginBundles() },
            "plugins" to { api.plugins() },
            "plugin-registries" to { api.pluginRegistries() },
            "plugin-catalog" to { api.pluginCatalog("", 0, 20) },
            "plugin-self" to { api.pluginSelf() },
            "llm-providers" to { api.llmProviders() },
            "llm-models" to { api.llmModels() },
            "channels" to { api.channels() },
            "host-settings" to { api.hostSettings() },
            "stats-overview" to { api.statsOverview() },
            "status" to { api.status() },
            "deepseek-account" to { api.deepseekAccount("1.0.2") },
            "plugin-update-status" to { api.pluginUpdateStatus() },
            "credentials" to { api.raw("GET", "/credentials", emptyList(), null) },
            "disc-inline" to { api.raw("POST", "/channels/discover", emptyList(), jsonOf("protocol" to "openai-completions", "baseUrl" to "http://127.0.0.1:18999/v1", "apiKey" to "dummy-key-123")) },
            "save-probe" to { api.channelSave(null, "probe", "openai-completions", "http://127.0.0.1:18999/v1", listOf(jsonOf("id" to "m1", "name" to "m1"))) },
            "disc-probe" to { api.channelDiscover("probe", "openai-completions", "http://127.0.0.1:18999/v1") },
            "host-web" to { api.hostWeb() },
            "preview-webapp" to {
                val hw = api.hostWeb()
                val proxy = api.previewProxy(hw.int("port"), webapp = true)
                try {
                    val c = java.net.URL(proxy.url("/?token=" + hw.str("token"))).openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 20000; c.readTimeout = 30000
                    val code = c.responseCode
                    val body = (if (code < 400) c.inputStream else c.errorStream)?.readBytes()?.decodeToString() ?: ""
                    "local=${proxy.localPort} code=$code len=${body.length} head=${body.take(160).replace("\n", " ")} err=${proxy.lastError}"
                } finally { proxy.close() }
            },
            "preview-port" to {
                val proxy = api.previewProxy(18080)
                try {
                    val c = java.net.URL(proxy.url("/")).openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 20000; c.readTimeout = 30000
                    "local=${proxy.localPort} code=${c.responseCode} body=${c.inputStream.readBytes().decodeToString().take(120)}"
                } finally { proxy.close() }
            },
            "del-probe" to { api.channelDelete("probe") },
            "discover-nokey" to { api.channelDiscover(null, "openai-completions", "https://api.deepseek.com") },
        )
        runBlocking {
            for ((name, block) in calls) {
                if (only.isNotEmpty() && name !in only) continue
                val t0 = System.currentTimeMillis()
                try {
                    val r = block()
                    File(out, "$name.json").writeText(r.toString())
                    println("OK  $name ${System.currentTimeMillis() - t0}ms ${r.toString().length}B: ${r.toString().take(200)}")
                } catch (e: ApiError) {
                    File(out, "$name.err").writeText("${e.httpStatus} ${e.code} ${e.message} ${e.details}")
                    println("ERR $name HTTP ${e.httpStatus} code=${e.code} msg=${e.message} details=${e.details.toString().take(300)}")
                } catch (e: Exception) { println("EXC $name ${e}") }
            }
        }
    }
}
