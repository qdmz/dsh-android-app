package com.qdmz.dsh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 宿主 test/e2ee-vectors.json 的固定向量（与鸿蒙端 E2eeSelfTest 同一组，已在真宿主上验证）。
 * 任一项不过 = 某个字节口径错了（base64 变体、AAD 顺序、HKDF info、摘要 hex/base64）。
 */
class E2eeVectorsTest {
    private val instanceId = "a1b2c3d4"
    private val ticket = ByteArray(32) { 0x11 }
    private val deviceKey = ByteArray(32) { 0x22 }
    private val pairNonce = ByteArray(12) { 0x33 }
    private val bodyNonce = ByteArray(12) { 0x44 }
    private val downNonce = ByteArray(12) { 0x55 }
    private val paramsNonce = ByteArray(12) { 0x66 }
    private val bodyNonceB64url = Bytes.b64urlEncode(bodyNonce)
    private val path = "/api/mobile/v1/session/send"
    private val ts = 1761292800123L
    private val keys = E2ee.deriveSessionKeys(deviceKey)
    private val pairKey = E2ee.derivePairKey(ticket, instanceId)

    private val expectedCanonical =
        "v2\nPOST\n/api/mobile/v1/session/send\n?fresh=1\n1761292800123\nRERERERERERERERE\n" +
            "39abbda0fa1406570963b69ea850f349b6c3e340ad106a8865478b9b011ab1b3"
    private val pairPlain = "{\"deviceKey\":\"${Bytes.b64urlEncode(deviceKey)}\",\"keyId\":\"0011223344556677\"," +
        "\"device\":{\"name\":\"iPhone\",\"platform\":\"ios\"}}"
    private val pairSealedHex =
        "3333333333333333333333332e5df2fd321e26a782502236d93f117f235ceb9c51546018e7290c8d96fa5e9edafb1eaf5d562b2c43b96ba02b04cd8a0f65ee423391a9f90c41af83684fc646aed4b35a70bbdcc038b275d8e94d88c1dbe55d4c7ad60e5d37f6cff7b3933de2efb166d6d75a74c4d5ad6e8d3ab68c6f1dce3375d5bf0b28da49d33436e964424de9facef1a2576b46677bf1e55e7fc0d84f"
    private val upSealedHex =
        "4444444444444444444444442c60dda80d79ab35be54e3fce408c2d2f188551547c7da64f3b6b065a6767706dc085a1f84b256933efad1bc56c19364301dd52991b3294acddc46b5"

    @Test fun pairKey() = assertEquals("e1d2ef23fffd21bb8662bfa22b9952e251588a96eb2ff6e85254a4a1edf62e59", Bytes.hexEncode(pairKey))

    @Test fun sessionKeys() {
        assertEquals("066a168ca46a1d7698d4448b78f9b56900d472e7fd22fd851ce6cdc1410a86dc", Bytes.hexEncode(keys.up))
        assertEquals("20ac0b940cb5f7ce9b36e58f85a2a1c8418ccbb1c40256e1447187e0ae015ea0", Bytes.hexEncode(keys.down))
        assertEquals("3329b0136c54d7f6bf1844998a96f010c52bf775e2ff670cf084bddee7a93903", Bytes.hexEncode(keys.sig))
    }

    @Test fun sha256() = assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", E2ee.sha256Hex(Bytes.utf8("abc")))

    @Test fun signature() = assertEquals("62h639TTDANOTHuxyQ90rys19u8U_Vcu2NPNzEuXJaY", E2ee.signRequest(keys.sig, expectedCanonical))

    @Test fun sealPair() = assertEquals(pairSealedHex,
        Bytes.hexEncode(E2ee.sealWithNonce(pairKey, pairNonce, Bytes.utf8(pairPlain), E2ee.pairAad(instanceId))))

    @Test fun openPair() = assertEquals(pairPlain,
        Bytes.utf8(E2ee.open(pairKey, Bytes.hexDecode(pairSealedHex), E2ee.pairAad(instanceId))))

    @Test fun sealUp() = assertEquals(upSealedHex, Bytes.hexEncode(E2ee.sealWithNonce(keys.up, bodyNonce,
        Bytes.utf8("{\"sessionId\":\"abc\",\"text\":\"你好，世界\"}"), E2ee.upAad("POST", path))))

    @Test fun openUp() = assertEquals("{\"sessionId\":\"abc\",\"text\":\"你好，世界\"}",
        Bytes.utf8(E2ee.open(keys.up, Bytes.hexDecode(upSealedHex), E2ee.upAad("POST", path))))

    @Test fun sealDown() = assertEquals(
        "5555555555555555555555557e046fddeef74bc5bd046454412b5e4a406d3e12c816c01f7b5154d2cba62e8396a590364a4e1837782605a624252d5243",
        Bytes.hexEncode(E2ee.sealWithNonce(keys.down, downNonce, Bytes.utf8("{\"ok\":true,\"data\":{\"received\":1}}"),
            E2ee.downAad("POST", path, ts, bodyNonceB64url))))

    @Test fun sealParams() = assertEquals(
        "666666666666666666666666ee1c241b9c9ce7ed8279fdf2087dbce391c5fe4b71e04a02147c44a8b39523c2ec1afacf194036bf275400d71a9c0b27775854611268fa524b000be5",
        Bytes.hexEncode(E2ee.sealWithNonce(keys.up, paramsNonce, Bytes.utf8("{\"path\":\"/Users/x/project\",\"query\":\"日志\"}"),
            E2ee.paramsAad(ts, bodyNonceB64url))))

    @Test fun canonical() {
        val body = "{\"v\":2,\"c\":\"${Bytes.b64Encode(Bytes.hexDecode(upSealedHex))}\"}"
        assertEquals(expectedCanonical, E2ee.canonicalString("POST", path, "?fresh=1", ts, bodyNonceB64url, Bytes.utf8(body)))
    }

    @Test fun tamperedCiphertextFailsWhole() {
        val bad = Bytes.hexDecode(pairSealedHex).also { it[20] = (it[20].toInt() xor 1).toByte() }
        assertThrows(Exception::class.java) { E2ee.open(pairKey, bad, E2ee.pairAad(instanceId)) }
        assertThrows(Exception::class.java) { E2ee.open(pairKey, Bytes.hexDecode(pairSealedHex), E2ee.pairAad("other")) }
        assertThrows(Exception::class.java) { E2ee.open(pairKey, ByteArray(27), "x") }
    }

    @Test fun base64Variants() {
        assertEquals("RERERERERERERERE", bodyNonceB64url)
        assertTrue(Bytes.b64Encode(ByteArray(1)).endsWith("=="))
        assertThrows(Exception::class.java) { Bytes.b64urlDecode("ab+/") }
        assertThrows(Exception::class.java) { Bytes.b64Decode("ab-_") }
        assertEquals(32, Bytes.b64urlDecode(Bytes.b64urlEncode(ByteArray(32))).size)
    }
}

class SelfTestTest {
    @Test fun allGreen() {
        val steps = SelfTest.run()
        steps.filter { !it.ok }.forEach { println("FAIL ${it.name}: ${it.detail}") }
        assertTrue(steps.all { it.ok })
    }
}
