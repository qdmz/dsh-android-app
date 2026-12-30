package android.net

import java.io.File

/** 桌面版 Uri：本机文件一律 file:///…；其它保持原文本。 */
class Uri private constructor(private val s: String) {
    private val u: java.net.URI? by lazy { try { java.net.URI(s) } catch (_: Exception) { null } }
    val scheme: String? get() = u?.scheme ?: s.substringBefore(':', "").ifEmpty { null }
    val host: String? get() = u?.host
    val port: Int get() = u?.port ?: -1
    val path: String? get() = if (scheme == "file") toFile()?.path else u?.path
    val query: String? get() = u?.query
    val fragment: String? get() = u?.fragment
    val lastPathSegment: String? get() = (if (scheme == "file") toFile()?.name else u?.path?.trimEnd('/')?.substringAfterLast('/'))?.ifEmpty { null }
    val pathSegments: List<String> get() = (u?.path ?: "").split('/').filter { it.isNotEmpty() }
    fun getQueryParameter(k: String): String? = query?.split('&')?.map { it.split('=', limit = 2) }?.firstOrNull { it[0] == k }?.getOrNull(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    fun toFile(): File? = if (scheme == "file") try { File(java.net.URI(s)) } catch (_: Exception) { File(s.removePrefix("file://")) } else null
    fun buildUpon(): Builder = Builder(s)
    override fun toString(): String = s
    override fun equals(other: Any?): Boolean = other is Uri && other.s == s
    override fun hashCode(): Int = s.hashCode()

    class Builder(private var s: String = "") {
        fun appendQueryParameter(k: String, v: String?): Builder {
            s += (if (s.contains('?')) "&" else "?") + java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v ?: "", "UTF-8").replace("+", "%20")
            return this
        }
        fun build(): Uri = parse(s)
    }

    companion object {
        val EMPTY = Uri("")
        fun parse(s: String): Uri = Uri(s)
        fun fromFile(f: File): Uri = Uri(f.absoluteFile.toURI().toString())
        fun encode(s: String?): String = java.net.URLEncoder.encode(s ?: "", "UTF-8").replace("+", "%20")
        fun decode(s: String?): String = java.net.URLDecoder.decode(s ?: "", "UTF-8")
    }
}
