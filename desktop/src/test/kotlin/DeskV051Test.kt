package desk

import com.qdmz.dsh.desktop.DeskImage
import com.qdmz.dsh.desktop.DeskKeyStore
import com.qdmz.dsh.desktop.DeskPaths
import com.qdmz.dsh.desktop.DeskVosk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.imageio.ImageIO

// 0.5.1：Windows DPAPI 保护本机密钥（迁移 / 回退）、聊天图片发送前压缩、本机语音识别组件的固定值与文字整理。
class DeskV051Test {
    private fun tmpDir(): File = File(System.getProperty("java.io.tmpdir"), "dsh-v051-" + System.nanoTime()).apply { mkdirs() }

    // 用于非 Windows 上测试迁移逻辑的假保护器（异或 + 前缀；坏数据抛异常）
    private object FakeProtector : DeskKeyStore.Protector {
        override val name = "dpapi"
        override fun protect(plain: ByteArray) = byteArrayOf(0x44, 0x50) + plain.map { (it.toInt() xor 0x5a).toByte() }
        override fun unprotect(blob: ByteArray): ByteArray {
            require(blob.size > 2 && blob[0] == 0x44.toByte() && blob[1] == 0x50.toByte()) { "bad blob" }
            return blob.copyOfRange(2, blob.size).map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
        }
    }

    private fun seal(key: ByteArray, plain: ByteArray): ByteArray {
        val iv = ByteArray(12) { 7 }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    private fun open(key: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return c.doFinal(data, 12, data.size - 12)
    }

    private fun migrationCycle(p: DeskKeyStore.Protector) {
        val d = tmpDir()
        try {
            val old = ByteArray(32) { (it * 3).toByte() }
            File(d, DeskKeyStore.PLAIN).writeBytes(old)
            val sealed = seal(old, "凭据 secret".toByteArray())
            val m = DeskKeyStore.load(d, p)
            assertEquals("migrated", m.note)
            assertArrayEquals(old, m.key)
            assertFalse(File(d, DeskKeyStore.PLAIN).exists())
            val blob = File(d, DeskKeyStore.WRAPPED).readBytes()
            assertFalse("wrapped file must not contain the raw key", blob.toList().windowed(32).any { it.toByteArray().contentEquals(old) })
            assertEquals("凭据 secret", open(m.key, sealed).decodeToString())
            // 再次启动直接读 .dpapi
            val again = DeskKeyStore.load(d, p)
            assertEquals("wrapped", again.note)
            assertArrayEquals(old, again.key)
            // 回退：还原 secure.key，删 .dpapi，旧版本（明文方案）能读
            val back = DeskKeyStore.load(d, p, rollback = true)
            assertEquals("rolled-back", back.note)
            assertArrayEquals(old, File(d, DeskKeyStore.PLAIN).readBytes())
            assertFalse(File(d, DeskKeyStore.WRAPPED).exists())
            assertArrayEquals(old, DeskKeyStore.load(d, null).key)
        } finally { d.deleteRecursively() }
    }

    @Test fun keyStoreMigrationLogic() = migrationCycle(FakeProtector)

    @Test fun keyStoreFailureKeepsPlain() {
        val d = tmpDir()
        try {
            val old = ByteArray(32) { 9 }
            File(d, DeskKeyStore.PLAIN).writeBytes(old)
            val broken = object : DeskKeyStore.Protector {
                override val name = "dpapi"
                override fun protect(plain: ByteArray): ByteArray = throw IllegalStateException("no dpapi")
                override fun unprotect(blob: ByteArray): ByteArray = throw IllegalStateException("no dpapi")
            }
            val m = DeskKeyStore.load(d, broken)
            assertEquals("file", m.scheme)
            assertArrayEquals(old, m.key)
            assertTrue(File(d, DeskKeyStore.PLAIN).isFile)
            assertFalse(File(d, DeskKeyStore.WRAPPED).exists())
            // .dpapi 解不开且没有明文：临时密钥、不落盘（不能覆盖旧数据）
            File(d, DeskKeyStore.PLAIN).delete()
            File(d, DeskKeyStore.WRAPPED).writeBytes(byteArrayOf(1, 2, 3))
            val e = DeskKeyStore.load(d, FakeProtector)
            assertFalse(e.persistent)
            assertFalse(File(d, DeskKeyStore.PLAIN).exists())
            // 中断的迁移（.dpapi 与明文都在且一致）：读 .dpapi，删明文
            File(d, DeskKeyStore.WRAPPED).writeBytes(FakeProtector.protect(old))
            File(d, DeskKeyStore.PLAIN).writeBytes(old)
            val r = DeskKeyStore.load(d, FakeProtector)
            assertArrayEquals(old, r.key)
            assertFalse(File(d, DeskKeyStore.PLAIN).exists())
        } finally { d.deleteRecursively() }
    }

    @Test fun keyStoreLinuxUnchanged() {
        val d = tmpDir()
        try {
            val n = DeskKeyStore.load(d, null)
            assertEquals("new", n.note)
            assertEquals(32L, File(d, DeskKeyStore.PLAIN).length())
            assertArrayEquals(n.key, DeskKeyStore.load(d, null).key)
        } finally { d.deleteRecursively() }
    }

    // 以下只在 Windows runner 上跑：真实 DPAPI（CurrentUser）加解密与迁移
    @Test fun dpapiRoundTrip() {
        assumeTrue(DeskPaths.isWindows)
        assertTrue(DeskKeyStore.Dpapi.available())
        val k = ByteArray(32) { (255 - it).toByte() }
        val blob = DeskKeyStore.Dpapi.protect(k)
        assertNotEquals(k.size, blob.size)
        assertArrayEquals(k, DeskKeyStore.Dpapi.unprotect(blob))
        // 不带本程序的附加熵解不开
        val foreign = runCatching { com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(blob) }
        assertTrue(foreign.isFailure)
    }

    @Test fun dpapiMigration() {
        assumeTrue(DeskPaths.isWindows)
        migrationCycle(DeskKeyStore.Dpapi)
    }

    // ---- 图片压缩 ----
    private fun jpeg(img: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(img, "jpeg", it) }.toByteArray()

    private fun withOrientation(jpg: ByteArray, o: Int): ByteArray {
        val tiff = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, o.toByte(), 0, 0, 0, 0, 0, 0)
        val payload = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        val len = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), (len and 0xff).toByte()) + payload
        return jpg.copyOfRange(0, 2) + app1 + jpg.copyOfRange(2, jpg.size)
    }

    @Test fun exifRotation() {
        val img = BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.color = Color.RED; g.fillRect(0, 0, 20, 20); g.color = Color.BLUE; g.fillRect(20, 0, 20, 20); g.dispose()
        val plain = jpeg(img)
        assertEquals(1, DeskImage.exifOrientation(plain))
        val rotated = withOrientation(plain, 6)
        assertEquals(6, DeskImage.exifOrientation(rotated))
        // 小图无旋转：原样
        val same = DeskImage.prepare(plain, "image/jpeg")
        assertFalse(same.reencoded); assertArrayEquals(plain, same.bytes)
        // 方向 6：转正（宽高互换，原左半红色到上方）
        val r = DeskImage.prepare(rotated, "image/jpeg")
        assertTrue(r.reencoded)
        val out = ImageIO.read(r.bytes.inputStream())
        assertEquals(20, out.width); assertEquals(40, out.height)
        val top = Color(out.getRGB(10, 5)); val bottom = Color(out.getRGB(10, 35))
        assertTrue("top should be red: $top", top.red > 180 && top.blue < 80)
        assertTrue("bottom should be blue: $bottom", bottom.blue > 180 && bottom.red < 80)
        assertEquals(1, DeskImage.exifOrientation(r.bytes))
    }

    @Test fun largeImageLimits() {
        val img = BufferedImage(5000, 2500, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.paint = java.awt.GradientPaint(0f, 0f, Color.GREEN, 5000f, 2500f, Color.MAGENTA); g.fillRect(0, 0, 5000, 2500); g.dispose()
        val png = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        // 渐变图 PNG 很小（≤ 1.5 MB）：与安卓一致原样发送
        assertTrue(png.size <= DeskImage.INLINE_MAX)
        assertFalse(DeskImage.prepare(png, "image/png").reencoded)
        // 超限 / 非内联格式：长边 2048、JPEG
        val r = DeskImage.prepare(png, "image/bmp")
        assertEquals("image/jpeg", r.mime)
        assertEquals(2048, r.width); assertEquals(1024, r.height)
        assertTrue(r.bytes.size <= DeskImage.INLINE_MAX)
        // 真正超过 1.5 MB 的 PNG（噪点）
        val noise = BufferedImage(1600, 1200, BufferedImage.TYPE_INT_RGB)
        val rnd = java.util.Random(1)
        for (y in 0 until 1200) for (x in 0 until 1600) noise.setRGB(x, y, rnd.nextInt(0xffffff))
        val np = ByteArrayOutputStream().also { ImageIO.write(noise, "png", it) }.toByteArray()
        assertTrue(np.size > DeskImage.INLINE_MAX)
        val nr = DeskImage.prepare(np, "image/png")
        assertEquals("image/jpeg", nr.mime); assertEquals(1600, nr.width); assertTrue(nr.reencoded)
        assertEquals(1, DeskImage.sample(2400, 3072)); assertEquals(4, DeskImage.sample(12_000, 9_000)); assertEquals(8, DeskImage.sample(1, 16_000))
    }

    @Test fun transparentPng() {
        val img = BufferedImage(3000, 3000, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics(); g.color = Color(255, 0, 0, 128); g.fillOval(500, 500, 2000, 2000); g.dispose()
        val png = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        val big = png + ByteArray(0)
        // 超过 1.5 MB 才会重编码；这里直接走解码路径（mime 用 bmp 强制）
        val r = DeskImage.prepare(big, "image/bmp")
        assertEquals("image/png", r.mime)
        val out = ImageIO.read(r.bytes.inputStream())
        assertEquals(2048, out.width)
        assertTrue(out.colorModel.hasAlpha())
        assertEquals(0, out.getRGB(5, 5) ushr 24)
        // 不透明但带 alpha 通道：转 JPEG
        val opaque = BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB)
        val g2 = opaque.createGraphics(); g2.color = Color.ORANGE; g2.fillRect(0, 0, 100, 100); g2.dispose()
        val o = DeskImage.prepare(ByteArrayOutputStream().also { ImageIO.write(opaque, "png", it) }.toByteArray(), "image/bmp")
        assertEquals("image/jpeg", o.mime)
        // 透明 → 白底
        assertEquals(Color.WHITE.rgb, DeskImage.flatten(BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)).getRGB(1, 1))
    }

    @Test fun mimeGuess() {
        assertEquals("image/webp", DeskImage.mimeOf("a.WEBP", null))
        assertEquals("image/jpeg", DeskImage.mimeOf("x.bin", "image/jpg"))
        assertEquals("image/png", DeskImage.mimeOf("shot.png", "application/octet-stream"))
        assertTrue(ImageIO.getImageReadersByFormatName("webp").hasNext())
    }

    // ---- 本机语音识别 ----
    @Test fun voskPins() {
        assertEquals("win32-x86-64", DeskVosk.platformOf("Windows 11", "amd64"))
        assertEquals("linux-x86-64", DeskVosk.platformOf("Linux", "amd64"))
        assertEquals(null, DeskVosk.platformOf("Linux", "aarch64"))
        assertEquals(null, DeskVosk.platformOf("Windows 11", "aarch64"))
        assertEquals(64, DeskVosk.RUNTIME_PIN.sha256.length)
        DeskVosk.MODELS.forEach { m ->
            assertEquals(64, m.pin.sha256.length)
            assertTrue(m.sources.first().second.startsWith("https://hf-mirror.com/"))
            assertTrue(m.sources.all { it.second.startsWith("https://") && it.second.endsWith("${m.dir}.zip") })
        }
        assertTrue(DeskVosk.runtimeSources().first().second.contains("aliyun"))
        assertEquals(setOf("zh", "en"), DeskVosk.MODELS.map { it.lang }.toSet())
    }

    @Test fun voskText() {
        assertEquals("你好世界 OK", DeskVosk.tidy(" 你好 世界 OK ", true))
        assertEquals("hello world", DeskVosk.tidy("hello world", false))
        assertEquals("你好", DeskVosk.field("{\"text\" : \"你好\"}", "text"))
        assertEquals("", DeskVosk.field("not json", "text"))
    }
}
