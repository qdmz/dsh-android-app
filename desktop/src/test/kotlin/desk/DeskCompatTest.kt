package desk

import android.net.Uri
import com.qdmz.dsh.desktop.DeskCrypto
import com.qdmz.dsh.desktop.DeskPrefs
import com.qdmz.dsh.desktop.DeskQr
import com.qdmz.dsh.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DeskCompatTest {
    companion object {
        @BeforeClass @JvmStatic fun home() {
            System.setProperty("dsh.desktop.home", Files.createTempDirectory("dshdesk-test").toFile().absolutePath)
        }
    }

    @Test fun encryptedPrefsRoundTrip() {
        val f = File(Files.createTempDirectory("p").toFile(), "s.enc")
        val p = DeskPrefs(f, true)
        p.edit().putString("hosts", "secret-instance-123").putBoolean("b", true).putLong("l", 42L).putFloat("f", 1.5f).apply()
        assertFalse(f.readBytes().decodeToString(throwOnInvalidSequence = false).contains("secret-instance-123"))
        val q = DeskPrefs(f, true)
        assertEquals("secret-instance-123", q.getString("hosts", null))
        assertTrue(q.getBoolean("b", false))
        assertEquals(42L, q.getLong("l", 0))
        assertEquals(1.5f, q.getFloat("f", 0f), 0.0001f)
        q.edit().remove("hosts").apply()
        assertEquals(null, DeskPrefs(f, true).getString("hosts", null))
    }

    @Test fun plainPrefsAndSets() {
        val f = File(Files.createTempDirectory("p").toFile(), "s.json")
        DeskPrefs(f, false).edit().putStringSet("tags", setOf("a", "b")).putInt("n", 7).apply()
        val q = DeskPrefs(f, false)
        assertEquals(setOf("a", "b"), q.getStringSet("tags", null))
        assertEquals(7, q.getInt("n", 0))
    }

    @Test fun sealOpen() {
        val data = "你好 DSH".encodeToByteArray()
        assertEquals("你好 DSH", DeskCrypto.open(DeskCrypto.seal(data)).decodeToString())
    }

    @Test fun fileUri() {
        val f = File(Files.createTempDirectory("u").toFile(), "a b.txt").apply { writeText("x") }
        val u = Uri.fromFile(f)
        assertEquals("file", u.scheme)
        assertEquals("a b.txt", u.lastPathSegment)
        assertEquals(f.absoluteFile, u.toFile())
        assertEquals("https", Uri.parse("https://example.com/x?y=1").scheme)
    }

    @Test fun qrDecode() {
        val text = "dshpair://v1?data=%7B%22code%22%3A%22123456%22%7D"
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 400, 400)
        val img = com.google.zxing.client.j2se.MatrixToImageWriter.toBufferedImage(m)
        assertEquals(text, DeskQr.decode(img))
    }

    @Test fun versions() {
        assertTrue(AppUpdater.compareVersions("0.2.0", "0.1.9") > 0)
        assertEquals(0, AppUpdater.compareVersions("0.1.0", "0.1.0"))
    }
}
