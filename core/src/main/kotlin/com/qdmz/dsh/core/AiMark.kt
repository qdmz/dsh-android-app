package com.qdmz.dsh.core

/**
 * AI 生成合成内容标识（v1.1.7 上架合规，与鸿蒙 1.1.1 common/AiLabel.ets 同口径；
 * 依据《人工智能生成合成内容标识办法》与 GB 45438—2025）。
 *
 *  - 复制 / 分享 AI 内容（回复、整段对话、摘要、结论）：末尾空一行附「（内容由 AI 生成）」/「(AI-generated)」，
 *    已带标识不重复（[withMark]）。
 *  - 保存 / 分享产物文件：能写注释或声明行的文本格式，在开头加一行 AI 生成声明（[stampTextFile]；
 *    BOM、#!、<?xml、<!DOCTYPE 保持在最前）；JSON/CSV 等加行会破坏格式的、图片等二进制的返回 null，
 *    由界面在保存 / 分享前弹提示（[needsNotice]）。
 */
object AiMark {
    const val MARK_ZH = "（内容由 AI 生成）"
    const val MARK_EN = "(AI-generated)"
    const val FILE_NOTICE_ZH = "本文件内容由 AI 生成（经 DSH 移动端导出），请自行甄别，勿删除本标识。"
    const val FILE_NOTICE_EN = "This file was AI-generated (exported from DSH Mobile). Please verify it and keep this label."

    fun mark(en: Boolean): String = if (en) MARK_EN else MARK_ZH

    fun hasMark(text: String): Boolean {
        val t = text.trimEnd()
        return t.endsWith(MARK_ZH) || t.endsWith(MARK_EN)
    }

    /** 复制 / 分享 AI 内容：空白原样返回；已带标识不重复；否则末尾空一行附标识。 */
    fun withMark(text: String, en: Boolean): String {
        if (text.isBlank()) return text
        val t = text.trimEnd()
        if (hasMark(t)) return t
        return t + "\n\n" + mark(en)
    }

    private val HASH_EXT = setOf("py", "sh", "bash", "zsh", "fish", "rb", "pl", "r", "yaml", "yml", "toml", "conf", "cfg",
        "ini", "env", "properties", "ps1", "mk", "cmake", "tf", "nix", "gitignore", "dockerignore")
    private val HASH_NAMES = setOf("dockerfile", "makefile", "gemfile", "rakefile", "procfile", "vagrantfile")
    private val SLASH_EXT = setOf("js", "mjs", "cjs", "ts", "mts", "cts", "jsx", "tsx", "ets", "java", "kt", "kts", "c", "h",
        "cc", "cpp", "cxx", "hpp", "hh", "cs", "go", "rs", "swift", "scala", "dart", "groovy", "gradle", "proto", "zig",
        "v", "sol", "json5", "jsonc")
    private val BLOCK_EXT = setOf("css", "scss", "less")
    private val XML_EXT = setOf("html", "htm", "xhtml", "xml", "svg", "vue", "svelte", "plist", "xsl", "xaml")
    private val DASH_EXT = setOf("sql", "lua", "hs", "elm", "ada")
    private val PERCENT_EXT = setOf("tex", "sty", "cls", "m", "erl")
    private val SEMI_EXT = setOf("asm", "s", "clj", "cljs", "el", "lisp", "scm")
    private val PLAIN_EXT = setOf("txt", "text", "log", "rst", "adoc", "org", "")
    private val MD_EXT = setOf("md", "markdown", "mdx")

    /** 小写扩展名；无扩展名或点开头的隐藏文件名返回 ""。 */
    fun extOf(name: String): String {
        val base = name.substringAfterLast('/')
        val i = base.lastIndexOf('.')
        if (i <= 0 || i == base.length - 1) return ""
        return base.substring(i + 1).lowercase()
    }

    /** 这种文件的 AI 声明行（不含换行），不能写返回 null。 */
    fun headerLine(name: String, en: Boolean): String? {
        val notice = if (en) FILE_NOTICE_EN else FILE_NOTICE_ZH
        val tag = if (en) "[AI-generated] " else "【AI 生成】"
        val base = name.substringAfterLast('/').lowercase()
        val ext = extOf(base)
        return when {
            base in HASH_NAMES || ext in HASH_EXT || (base.startsWith('.') && base.substring(1) in HASH_EXT) -> "# $tag$notice"
            ext in SLASH_EXT -> "// $tag$notice"
            ext in BLOCK_EXT -> "/* $tag$notice */"
            ext in XML_EXT -> "<!-- $tag$notice -->"
            ext in DASH_EXT -> "-- $tag$notice"
            ext in PERCENT_EXT -> "% $tag$notice"
            ext in SEMI_EXT -> "; $tag$notice"
            ext in MD_EXT -> "> $tag$notice"
            ext in PLAIN_EXT -> "$tag$notice"
            else -> null
        }
    }

    fun hasHeader(text: String): Boolean {
        val head = text.take(600)
        return head.contains(FILE_NOTICE_ZH) || head.contains(FILE_NOTICE_EN)
    }

    fun looksLikeText(decoded: String): Boolean {
        if (decoded.indexOf('\u0000') >= 0) return false
        val bad = decoded.count { it == '\uFFFD' }
        return bad == 0 || bad * 200 < decoded.length
    }

    /** 给文本文件加 AI 声明行；不能加返回 null。换行风格跟随原文。 */
    fun stampTextFile(name: String, text: String, en: Boolean): String? {
        val line = headerLine(name, en) ?: return null
        if (!looksLikeText(text)) return null
        if (hasHeader(text)) return text
        val nl = if (text.contains("\r\n")) "\r\n" else "\n"
        var bom = ""
        var body = text
        if (body.startsWith('\uFEFF')) { bom = "\uFEFF"; body = body.substring(1) }
        var keep = ""
        val lower = body.take(16).lowercase()
        if (body.startsWith("#!") || lower.startsWith("<?xml") || lower.startsWith("<!doctype")) {
            val end = body.indexOf('\n')
            if (end < 0) return bom + body + nl + line + nl
            keep = body.substring(0, end + 1)
            body = body.substring(end + 1)
        }
        return bom + keep + line + nl + body
    }

    /** 字节版：能加声明返回加好的 UTF-8 字节，否则 null（二进制 / 严格格式 / 非 UTF-8）。 */
    fun stampBytes(name: String, bytes: ByteArray, en: Boolean): ByteArray? {
        if (headerLine(name, en) == null) return null
        val text = try {
            java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        return stampTextFile(name, text, en)?.toByteArray(Charsets.UTF_8)
    }

    fun needsNotice(name: String, bytes: ByteArray): Boolean = stampBytes(name, bytes, false) == null
}
