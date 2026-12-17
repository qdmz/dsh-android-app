package com.qdmz.dsh.core

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 真宿主联调（默认跳过）：DSH_LIVE=1 DSH_PAIR_TEXT=<dshpair://...> ./gradlew :core:test --tests '*LiveHostTest*'
 * 配对成功后把会话写进 build/live-session.json，后续请求复用（二维码一次性）。
 */
class LiveHostTest {
    @Test fun liveHost() {
        val pairText = System.getenv("DSH_PAIR_TEXT") ?: ""
        val store = File(System.getProperty("user.dir"), "build/live-session.json")
        LiveGate.liveRelay()
        assumeTrue("未提供 DSH_PAIR_TEXT，跳过真宿主联调", pairText.isNotBlank() || store.exists())
        val identityFile = File(System.getProperty("user.dir"), "build/live-identity.json")
        val identity = if (identityFile.exists()) DshJson.decodeFromString(DeviceIdentity.serializer(), identityFile.readText())
        else DeviceIdentity.generate("android-jvm-test").also { identityFile.writeText(DshJson.encodeToString(DeviceIdentity.serializer(), it)) }
        val session = if (pairText.isNotBlank() && pairText != "reuse") {
            Pairing.pair(Pairing.parseInvite(pairText), identity).also { store.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }
        } else DshJson.decodeFromString(HostSession.serializer(), store.readText())
        println("paired: instance=${session.instanceId} candidates=${session.candidates}")
        val api = DshApi(ApiClient(session, identity, onSessionChanged = { store.writeText(DshJson.encodeToString(HostSession.serializer(), it)) }))
        runBlocking {
            fun show(name: String, block: suspend () -> Any?) = try {
                val r = runBlocking { block() }
                println("OK  $name: ${r.toString().take(300)}")
            } catch (e: Exception) { println("ERR $name: ${e.userText()}") }
            show("status") { api.status() }
            show("sessions") { api.sessions() }
            show("workspaces") { api.workspaces() }
            show("listing") { api.listing(null).o("listing").str("path") }
            show("host-settings") { api.hostSettings().objs("namespaces").map { it.str("ns") } }
            show("channels") { api.channels() }
            show("llm/models") { api.llmModels() }
            show("plugin/market") { api.pluginBundles().objs("bundles").map { it.str("name") } }
            show("plugin/self") { api.pluginSelf() }
            show("schedule/catalog") { api.scheduleCatalog() }
            show("agent-presets") { api.agentPresets() }
            show("paired-devices") { api.pairedDevices() }
            show("relay/config") { api.relayConfig() }
            show("inbox/status") { api.inboxStatus() }
            show("search") { api.search("hello") }
            val home = try { api.listing(null).o("listing").str("home") } catch (e: Exception) { "" }
            show("upload v3") {
                val data = ByteArray(300_000) { (it % 251).toByte() }
                api.upload("android-test.bin", data.size.toLong(), { off, len -> data.copyOfRange(off.toInt(), off.toInt() + len) })
            }
            val sid = try { api.sessions().objs("items").firstOrNull()?.str("sessionId") } catch (e: Exception) { null }
            if (sid != null) {
                show("messages") { api.messages(sid, limit = 5).objs("items").size }
                show("models") { api.models(sid) }
            }
        }
        val latch = CountDownLatch(2)
        val h = api.client.openStream("$API_PREFIX/events/stream", emptyList(), object : ApiClient.StreamHandler {
            override fun onPayload(payload: kotlinx.serialization.json.JsonObject) { println("SSE ${payload.toString().take(160)}"); latch.countDown() }
            override fun onError(message: String) { println("SSE error $message"); latch.countDown(); latch.countDown() }
            override fun onClose() { println("SSE closed") }
        })
        latch.await(40, TimeUnit.SECONDS)
        h.close()
        if (System.getenv("DSH_LIVE_SEND") == "1") runBlocking {
            val sid = api.newSession(null).str("sessionId")
            println("new session $sid")
            val done = CountDownLatch(1)
            val types = mutableListOf<String>()
            val sh = api.client.openStream("$API_PREFIX/session/stream", listOf("sessionId" to sid), object : ApiClient.StreamHandler {
                override fun onPayload(payload: kotlinx.serialization.json.JsonObject) {
                    types += Frames.type(payload)
                    val t = Frames.chunkText(payload)
                    if (t.isNotEmpty()) print(t)
                    if (Frames.type(payload) == "turn/end") done.countDown()
                }
                override fun onError(message: String) { println("SSE error $message"); done.countDown() }
                override fun onClose() { println("SSE closed"); done.countDown() }
            })
            Thread.sleep(1500)
            api.send(sid, listOf(DshApi.textBlock("用一句话介绍你自己")), DshApi.newClientMessageId())
            done.await(60, TimeUnit.SECONDS)
            sh.close()
            println("\nframe types: ${types.distinct()}")
            println("messages: ${api.messages(sid, limit = 10).objs("items").map { it.str("role") + it.str("kind") + ":" + it.str("text").take(60) }}")
        }
    }
}
