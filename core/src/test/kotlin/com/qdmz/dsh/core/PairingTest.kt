package com.qdmz.dsh.core

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.Dispatcher
import org.junit.Assert.*
import org.junit.Test
import java.net.URLEncoder

/** 配对与请求信封的端到端测试：用 MockWebServer 模拟宿主（按宿主 e2ee.js 口径解封、验签、封回包）。 */
class PairingTest {
    private val ticket = Bytes.b64urlEncode(ByteArray(32) { 7 })
    private val instanceId = "deadbeef"

    private fun inviteText(base: String) = "dshpair://v1?data=" + URLEncoder.encode(
        jsonOf("type" to "dsh-pair", "version" to 1, "name" to "测试主机", "instanceId" to instanceId, "proto" to 2,
            "ticket" to ticket, "lanUrls" to listOf("http://127.0.0.1:1", base)).toString(), "UTF-8").replace("+", "%20")

    @Test fun parseRejectsGarbage() {
        assertThrows(IllegalArgumentException::class.java) { Pairing.parseInvite("hello") }
        assertThrows(IllegalArgumentException::class.java) { Pairing.parseInvite("dshpair://v1?data=%7B%7D") }
    }

    @Test fun candidatesOrder() {
        val inv = PairInvite(type = "dsh-pair", instanceId = "x", ticket = ticket, relayUrl = "https://r/", lanUrls = listOf("http://a/", "http://a"),
            routes = listOf(PairRoute("http://p", "http", "p"), PairRoute("tcp://t", "tcp", "t")), directUrl = "http://d")
        assertEquals(listOf("http://a", "http://d", "http://p", "https://r"), Pairing.candidatesOf(inv).map { it.url })
    }

    @Test fun pairAndSignedRequest() {
        val server = MockWebServer()
        val identity = DeviceIdentity.generate("pixel")
        var deviceKey: ByteArray? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                if (path == Pairing.PAIR_PATH) {
                    assertEquals(instanceId, request.getHeader("X-Dsh-Instance"))
                    val body = parseJsonOrNull(request.body.readUtf8()).obj()!!
                    val pairKey = E2ee.derivePairKey(Bytes.b64urlDecode(ticket), instanceId)
                    val plain = parseJsonOrNull(Bytes.utf8(E2ee.open(pairKey, Bytes.b64Decode(body.str("sealed")), E2ee.pairAad(instanceId)))).obj()!!
                    assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(plain.str("deviceKey")))
                    assertTrue(Regex("^[0-9a-f]{16}$").matches(plain.str("keyId")))
                    deviceKey = Bytes.b64urlDecode(plain.str("deviceKey"))
                    val resp = jsonOf("ok" to true, "proto" to 2, "instanceId" to instanceId, "token" to "$instanceId.1.abc",
                        "deviceId" to "dev1", "serverTime" to System.currentTimeMillis(), "lanUrls" to listOf("http://10.0.0.2:9"))
                    val sealed = E2ee.seal(pairKey, Bytes.utf8(resp.toString()), E2ee.pairAad(instanceId))
                    return MockResponse().setBody(jsonOf("ok" to true, "proto" to 2, "sealed" to Bytes.b64Encode(sealed)).toString())
                }
                // 业务请求：按宿主口径验签 + 解封 + 封回包
                val keys = E2ee.deriveSessionKeys(deviceKey!!)
                val raw = request.body.readByteArray()
                val url = request.path!!
                val q = url.indexOf('?').let { if (it >= 0) url.substring(it) else "" }
                val ts = request.getHeader("X-Dsh-Ts")!!.toLong()
                val nonce = request.getHeader("X-Dsh-Nonce")!!
                val canonical = E2ee.canonicalString(request.method!!, path, q, ts, nonce, raw)
                assertEquals(E2ee.signRequest(keys.sig, canonical), request.getHeader("X-Dsh-Sig"))
                assertEquals("$instanceId.1.abc", request.getHeader("X-Dsh-Device-Credential"))
                val params = request.getHeader("X-Dsh-Params")?.let {
                    parseJsonOrNull(Bytes.utf8(E2ee.open(keys.up, Bytes.b64Decode(it), E2ee.paramsAad(ts, nonce)))).obj()
                }
                val reqBody = if (raw.isNotEmpty()) {
                    val env = parseJsonOrNull(Bytes.utf8(raw)).obj()!!
                    parseJsonOrNull(Bytes.utf8(E2ee.open(keys.up, Bytes.b64Decode(env.str("c")), E2ee.upAad(request.method!!, path)))).obj()
                } else null
                val answer = jsonOf("ok" to true, "echo" to reqBody, "params" to params, "q" to q)
                val sealed = E2ee.seal(keys.down, Bytes.utf8(answer.toString()), E2ee.downAad(request.method!!, path, ts, nonce))
                val n = Bytes.b64urlEncode(sealed.copyOf(12))
                val c = Bytes.b64Encode(sealed.copyOfRange(12, sealed.size))
                return if (path.endsWith("/sessions")) MockResponse().setBody(jsonOf("ok" to true, "revision" to "r1", "env" to mapOf("v" to 2, "n" to n, "c" to c)).toString())
                else MockResponse().setBody(jsonOf("v" to 2, "n" to n, "c" to c).toString())
            }
        }
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        val invite = Pairing.parseInvite(inviteText(base))
        assertEquals("测试主机", invite.name)
        val session = Pairing.pair(invite, identity)
        assertEquals(1, session.activeCandidate)
        assertTrue(session.candidates.any { it.url == "http://10.0.0.2:9" })
        val api = DshApi(ApiClient(session.copy(activeCandidate = 0), identity))
        kotlinx.coroutines.runBlocking {
            val r = api.client.post("/session/rename", jsonOf("sessionId" to "s1", "title" to "新标题 ✓"))
            assertEquals("新标题 ✓", r.o("echo").str("title"))
            val l = api.listing("/Users/x/项目")
            assertEquals("/Users/x/项目", l.o("params").str("path"))
            val s = api.sessions(rev = "a b&c")
            assertEquals("r1", s.str("revision"))
            assertEquals("?rev=a%20b%26c", s.str("q"))
        }
        assertEquals(1, api.client.session.activeCandidate) // 第一个候选不通，自动换到可用的那条
        server.shutdown()
    }
}
