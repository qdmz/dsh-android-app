package android.os

object Build {
    val MANUFACTURER: String = System.getProperty("os.name") ?: "Desktop"
    val MODEL: String = try { java.net.InetAddress.getLocalHost().hostName } catch (_: Exception) { "PC" }
    val BRAND: String = "desktop"
    object VERSION {
        /** 桌面版固定 0：共享源码里所有「Android N+ 才有」的分支都不走。 */
        const val SDK_INT: Int = 0
        val RELEASE: String = (System.getProperty("os.name") ?: "") + " " + (System.getProperty("os.version") ?: "")
    }
    object VERSION_CODES {
        const val O = 26; const val P = 28; const val Q = 29; const val R = 30; const val S = 31; const val TIRAMISU = 33
    }
}

class LocaleList private constructor() {
    companion object {
        fun getEmptyLocaleList(): LocaleList = LocaleList()
        fun forLanguageTags(tags: String?): LocaleList = LocaleList()
    }
}

class Bundle
