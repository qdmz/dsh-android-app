package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** 管理页端点探针（默认跳过）：DSH_PROBE=1 且有 build/live-session.json 时运行，原文写进 build/probe/。 */
class ProbeTest {
    @Test fun probe() {
        val store = File(System.getProperty("user.dir"), "build/live-session.json")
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
