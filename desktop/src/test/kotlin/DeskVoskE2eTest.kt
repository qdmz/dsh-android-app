package desk

import com.qdmz.dsh.desktop.DeskVosk
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files

// 本机语音识别端到端（CI 两个 runner 上设 DSH_VOSK_E2E=1 时跑）：从镜像下载引擎与英文小模型（SHA-256 校验）、
// 在 Windows x64 / Linux x64 上真正加载 libvosk 并识别一段英文录音（vosk-api 示例 test.wav，Apache-2.0）。
// 网络下载失败时跳过（不让外部网络抖动把 CI 弄红）；下载成功后加载或识别失败则判失败。
class DeskVoskE2eTest {
    companion object {
        init {
            if (System.getProperty("dsh.desktop.home") == null)
                System.setProperty("dsh.desktop.home", Files.createTempDirectory("dshdesk-vosk").toFile().absolutePath)
        }
    }

    @Test fun recognizeEnglish() {
        assumeTrue(System.getenv("DSH_VOSK_E2E") == "1")
        assumeTrue(DeskVosk.platform != null)
        val en = DeskVosk.modelFor("en")
        val installed = try { DeskVosk.install(en); null } catch (e: Throwable) { e.message ?: e.javaClass.simpleName }
        assumeTrue("download failed: $installed", installed == null)
        try {
            val wav = javaClass.getResourceAsStream("/vosk-test-en.wav")!!.readBytes()
            val text = DeskVosk.transcribe(en, wav.copyOfRange(44, wav.size))
            println("vosk e2e (${DeskVosk.platform}): $text")
            assertTrue(text, text.contains("zero") && text.contains("one"))
            val s = DeskVosk.open(en)
            var off = 44
            while (off < wav.size) { val n = minOf(3200, wav.size - off); s.accept(wav.copyOfRange(off, off + n)); off += n }
            val streamed = s.finish()
            assertTrue(streamed, streamed.contains("zero"))
        } finally { DeskVosk.uninstall() }
    }
}
