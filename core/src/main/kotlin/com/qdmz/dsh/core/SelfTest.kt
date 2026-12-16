package com.qdmz.dsh.core

/** 设备上的协议自检：与宿主测试向量逐字节比对（单元测试同一组向量，这里给真机/用户看）。 */
object SelfTest {
    data class Step(val name: String, val ok: Boolean, val detail: String)

    private inline fun step(name: String, expected: String, actual: () -> String): Step = try {
        val a = actual()
        Step(name, a == expected, if (a == expected) a.take(64) else Tr.t("期望 $expected\n实际 $a", "Expected $expected\nActual $a"))
    } catch (e: Throwable) {
        Step(name, false, Tr.t("异常：${e.message ?: e.javaClass.simpleName}", "Exception: ${e.message ?: e.javaClass.simpleName}"))
    }

    fun run(): List<Step> {
        val instanceId = "a1b2c3d4"
        val deviceKey = ByteArray(32) { 0x22 }
        val pairKey = E2ee.derivePairKey(ByteArray(32) { 0x11 }, instanceId)
        val keys = E2ee.deriveSessionKeys(deviceKey)
        val bodyNonce = Bytes.b64urlEncode(ByteArray(12) { 0x44 })
        val path = "/api/mobile/v1/session/send"
        val ts = 1761292800123L
        val canonical = "v2\nPOST\n/api/mobile/v1/session/send\n?fresh=1\n1761292800123\nRERERERERERERERE\n39abbda0fa1406570963b69ea850f349b6c3e340ad106a8865478b9b011ab1b3"
        val pairPlain = "{\"deviceKey\":\"${Bytes.b64urlEncode(deviceKey)}\",\"keyId\":\"0011223344556677\",\"device\":{\"name\":\"iPhone\",\"platform\":\"ios\"}}"
        val pairSealed = "3333333333333333333333332e5df2fd321e26a782502236d93f117f235ceb9c51546018e7290c8d96fa5e9edafb1eaf5d562b2c43b96ba02b04cd8a0f65ee423391a9f90c41af83684fc646aed4b35a70bbdcc038b275d8e94d88c1dbe55d4c7ad60e5d37f6cff7b3933de2efb166d6d75a74c4d5ad6e8d3ab68c6f1dce3375d5bf0b28da49d33436e964424de9facef1a2576b46677bf1e55e7fc0d84f"
        val upSealed = "4444444444444444444444442c60dda80d79ab35be54e3fce408c2d2f188551547c7da64f3b6b065a6767706dc085a1f84b256933efad1bc56c19364301dd52991b3294acddc46b5"
        return listOf(
            step("hkdf.derivePairKey", "e1d2ef23fffd21bb8662bfa22b9952e251588a96eb2ff6e85254a4a1edf62e59") { Bytes.hexEncode(pairKey) },
            step("hkdf.up", "066a168ca46a1d7698d4448b78f9b56900d472e7fd22fd851ce6cdc1410a86dc") { Bytes.hexEncode(keys.up) },
            step("hkdf.down", "20ac0b940cb5f7ce9b36e58f85a2a1c8418ccbb1c40256e1447187e0ae015ea0") { Bytes.hexEncode(keys.down) },
            step("hkdf.sig", "3329b0136c54d7f6bf1844998a96f010c52bf775e2ff670cf084bddee7a93903") { Bytes.hexEncode(keys.sig) },
            step("sha256(abc)", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad") { E2ee.sha256Hex(Bytes.utf8("abc")) },
            step("hmac.signRequest", "62h639TTDANOTHuxyQ90rys19u8U_Vcu2NPNzEuXJaY") { E2ee.signRequest(keys.sig, canonical) },
            step("gcm.seal pair", pairSealed) { Bytes.hexEncode(E2ee.sealWithNonce(pairKey, ByteArray(12) { 0x33 }, Bytes.utf8(pairPlain), E2ee.pairAad(instanceId))) },
            step("gcm.open pair", pairPlain) { Bytes.utf8(E2ee.open(pairKey, Bytes.hexDecode(pairSealed), E2ee.pairAad(instanceId))) },
            step("gcm.seal up", upSealed) { Bytes.hexEncode(E2ee.sealWithNonce(keys.up, ByteArray(12) { 0x44 }, Bytes.utf8("{\"sessionId\":\"abc\",\"text\":\"你好，世界\"}"), E2ee.upAad("POST", path))) },
            step("gcm.seal down", "5555555555555555555555557e046fddeef74bc5bd046454412b5e4a406d3e12c816c01f7b5154d2cba62e8396a590364a4e1837782605a624252d5243") {
                Bytes.hexEncode(E2ee.sealWithNonce(keys.down, ByteArray(12) { 0x55 }, Bytes.utf8("{\"ok\":true,\"data\":{\"received\":1}}"), E2ee.downAad("POST", path, ts, bodyNonce)))
            },
            step("gcm.seal params", "666666666666666666666666ee1c241b9c9ce7ed8279fdf2087dbce391c5fe4b71e04a02147c44a8b39523c2ec1afacf194036bf275400d71a9c0b27775854611268fa524b000be5") {
                Bytes.hexEncode(E2ee.sealWithNonce(keys.up, ByteArray(12) { 0x66 }, Bytes.utf8("{\"path\":\"/Users/x/project\",\"query\":\"日志\"}"), E2ee.paramsAad(ts, bodyNonce)))
            },
            step("canonicalString", canonical) {
                E2ee.canonicalString("POST", path, "?fresh=1", ts, bodyNonce, Bytes.utf8("{\"v\":2,\"c\":\"${Bytes.b64Encode(Bytes.hexDecode(upSealed))}\"}"))
            },
            step("gcm.tamper rejected", "rejected") {
                val bad = Bytes.hexDecode(pairSealed).also { it[20] = (it[20].toInt() xor 1).toByte() }
                try { E2ee.open(pairKey, bad, E2ee.pairAad(instanceId)); "accepted!" } catch (e: Exception) { "rejected" }
            },
        )
    }
}
