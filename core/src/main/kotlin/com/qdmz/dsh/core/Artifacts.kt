package com.qdmz.dsh.core

import kotlinx.serialization.json.JsonObject

/** 对话产物文件：宿主 presentedFiles，或正文里识别出的文件路径 / 链接。 */
data class ArtifactRef(
    val path: String,           // 宿主路径或 http(s) 链接
    val name: String,
    val size: Long? = null,
    val mediaType: String = "",
    val messageId: String = "",
    val time: Long = 0,
    val fromPresented: Boolean = false,
) {
    val isUrl: Boolean get() = path.startsWith("http://") || path.startsWith("https://")
    val ext: String get() = name.substringAfterLast('.', "").lowercase().substringBefore('?')
        .ifEmpty { path.substringBefore('?').substringAfterLast('.', "").lowercase() }
    val kind: Kind get() = kindOf(ext, mediaType)
    enum class Kind { VIDEO, AUDIO, IMAGE, HTML, PDF, TEXT, ARCHIVE, OTHER }
}

fun artifactKindOf(ext: String, mediaType: String = ""): ArtifactRef.Kind = when {
    mediaType.startsWith("video/") || ext in setOf("mp4", "webm", "mov", "mkv", "m4v") -> ArtifactRef.Kind.VIDEO
    mediaType.startsWith("audio/") || ext in setOf("mp3", "wav", "m4a", "ogg", "flac", "aac") -> ArtifactRef.Kind.AUDIO
    mediaType.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif") -> ArtifactRef.Kind.IMAGE
    ext in setOf("html", "htm") || mediaType.contains("text/html") -> ArtifactRef.Kind.HTML
    ext == "pdf" || mediaType == "application/pdf" -> ArtifactRef.Kind.PDF
    ext in setOf("zip", "tar", "gz", "tgz", "7z", "rar", "xz", "bz2") -> ArtifactRef.Kind.ARCHIVE
    ext in setOf("md", "txt", "log", "json", "csv", "xml", "yaml", "yml", "toml", "kt", "java", "py", "js", "ts", "tsx", "jsx", "css", "sh", "go", "rs", "c", "cpp", "h") ||
        mediaType.startsWith("text/") -> ArtifactRef.Kind.TEXT
    else -> ArtifactRef.Kind.OTHER
}

private fun kindOf(ext: String, mediaType: String) = artifactKindOf(ext, mediaType)

private val ART_EXT = "mp4|webm|mov|mkv|m4v|mp3|wav|m4a|ogg|flac|html?|pdf|png|jpe?g|gif|webp|bmp|svg|avif|zip|tar\\.gz|tgz|tar|7z|rar|md|txt|log|json|csv|docx?|xlsx?|pptx?|apk|hap|epub"
// 正文里的宿主文件路径：绝对路径 / ~/ / 相对路径（带目录），扩展名在产物清单内
private val PATH_RE = Regex("""(?<![\w/.-])((?:~/[\w.@+-]+(?:/[\w.@+ -]+)*|/[\w.@+-]+(?:/[\w.@+ -]+)*|[\w.@+-]+(?:/[\w.@+ -]+)+)\.(?:$ART_EXT))(?![\w])""", RegexOption.IGNORE_CASE)
// Markdown 链接与裸 URL（只收产物扩展名，普通网页链接不做文件卡）
private val MD_LINK_RE = Regex("""\[([^\]]{1,80})]\((https?://[^)\s]+)\)""")
private val URL_RE = Regex("""https?://[^\s<>()\[\]"'，。；、\u4e00-\u9fff]+""")

/** 从一条消息提取产物：presentedFiles 优先，正文路径/链接补充，去重保序。 */
fun artifactsOfMessage(m: JsonObject): List<ArtifactRef> {
    val out = LinkedHashMap<String, ArtifactRef>()
    val mid = m.str("id"); val time = m.long("time")
    m.objs("presentedFiles").forEach { f ->
        val p = f.str("path").ifBlank { f.str("url") }
        if (p.isBlank()) return@forEach
        val name = f.str("name").ifBlank { p.substringBefore('?').substringAfterLast('/') }
        out[p] = ArtifactRef(p, name, f.longOrNull("size"), f.str("mediaType").ifBlank { f.str("mime") }, mid, time, true)
    }
    val text = m.str("text")
    if (text.isNotBlank()) {
        MD_LINK_RE.findAll(text).forEach { g ->
            val url = g.groupValues[2].trimEnd('.', ',', '。', '，')
            val name = url.substringBefore('?').substringAfterLast('/')
            if (name.contains('.') && artifactKindOf(name.substringAfterLast('.').lowercase()) != ArtifactRef.Kind.OTHER || name.endsWith(".html", true))
                out.putIfAbsent(url, ArtifactRef(url, g.groupValues[1].ifBlank { name }, messageId = mid, time = time))
        }
        URL_RE.findAll(text).forEach { g ->
            val url = g.value.trimEnd('.', ',', '。', '，', ';', '；')
            val name = url.substringBefore('?').substringAfterLast('/')
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext.isNotEmpty() && artifactKindOf(ext) != ArtifactRef.Kind.OTHER)
                out.putIfAbsent(url, ArtifactRef(url, name, messageId = mid, time = time))
        }
        PATH_RE.findAll(text).forEach { g ->
            val p = g.groupValues[1].trim()
            // 排除版本号/域名误报：至少含一个目录分隔
            if (!p.contains('/')) return@forEach
            out.putIfAbsent(p, ArtifactRef(p, p.substringAfterLast('/'), messageId = mid, time = time))
        }
    }
    return out.values.toList()
}

/** 整个会话的产物（按首次出现去重，保留来源消息）。 */
fun artifactsOfSession(messages: List<JsonObject>): List<ArtifactRef> {
    val out = LinkedHashMap<String, ArtifactRef>()
    messages.forEach { m -> artifactsOfMessage(m).forEach { a -> out.putIfAbsent(a.path, a) } }
    return out.values.toList()
}
