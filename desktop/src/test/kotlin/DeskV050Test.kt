package desk

import com.qdmz.dsh.AppFlavor
import org.junit.Assert.assertEquals
import org.junit.Test

// 0.5.0：共享界面文案的桌面改写（「手机」读作本机 / 设备，确实指手机的说法保留）与弹窗图层默认值。
class DeskV050Test {
    @Test fun zhRewrite() {
        assertEquals("本机的凭据", AppFlavor.text("这台手机的凭据"))
        assertEquals("保存到本机「下载/DSH」", AppFlavor.text("保存到手机「下载/DSH」"))
        assertEquals("打开本机目录", AppFlavor.text("打开手机本地目录"))
        assertEquals("多台设备同时使用", AppFlavor.text("多部手机同时使用"))
        assertEquals("从旧手机导入；手机号", AppFlavor.text("从旧手机导入；手机号"))
        assertEquals("没有提到", AppFlavor.text("没有提到"))
    }

    @Test fun enRewrite() {
        assertEquals("Saved on this device", AppFlavor.text("Saved on the phone"))
        assertEquals("Two devices", AppFlavor.text("Two phones"))
        assertEquals("Import from your phone; phone number; microphone", AppFlavor.text("Import from your phone; phone number; microphone"))
    }

    @Test fun layersDefault() {
        val old = System.getProperty("compose.layers.type")
        try {
            System.clearProperty("compose.layers.type")
            com.qdmz.dsh.desktop.configureLayers()
            val want = if (System.getenv("DSH_LAYERS")?.uppercase() == "COMPONENT") "COMPONENT" else "WINDOW"
            assertEquals(want, System.getProperty("compose.layers.type"))
        } finally {
            if (old == null) System.clearProperty("compose.layers.type") else System.setProperty("compose.layers.type", old)
        }
    }
}
