package com.qdmz.dsh.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle

/** 通用代码高亮：关键字 / 字符串 / 注释 / 数字，按语言族挑关键字表与注释语法。 */
object Highlighter {
    private val common = setOf("if", "else", "for", "while", "do", "return", "break", "continue", "switch", "case", "default",
        "try", "catch", "finally", "throw", "new", "class", "interface", "enum", "extends", "implements", "import", "export",
        "from", "package", "public", "private", "protected", "static", "final", "const", "let", "var", "val", "fun", "function",
        "def", "async", "await", "yield", "in", "is", "as", "not", "and", "or", "true", "false", "null", "nil", "None", "True",
        "False", "this", "self", "super", "struct", "impl", "fn", "pub", "use", "mod", "match", "type", "typeof", "void",
        "int", "long", "float", "double", "bool", "boolean", "string", "char", "lambda", "with", "pass", "elif", "del",
        "global", "object", "override", "suspend", "data", "sealed", "when", "where", "go", "defer", "chan", "select", "func",
        "echo", "then", "fi", "esac", "done", "local", "readonly", "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE")

    fun highlight(code: String, lang: String, dark: Boolean): AnnotatedString {
        if (code.length > 60_000) return AnnotatedString(code)
        val kw = if (dark) Color(0xFFC792EA) else Color(0xFF7B1FA2)
        val str = if (dark) Color(0xFFC3E88D) else Color(0xFF2E7D32)
        val com = if (dark) Color(0xFF7F8C98) else Color(0xFF8A8A8A)
        val num = if (dark) Color(0xFFF78C6C) else Color(0xFFD84315)
        val l = lang.lowercase()
        val hashComment = l in setOf("py", "python", "sh", "bash", "shell", "zsh", "yaml", "yml", "toml", "rb", "ruby", "r", "conf", "ini", "dockerfile", "makefile")
        val slashComment = !hashComment || l.isEmpty()
        return buildAnnotatedString {
            var i = 0
            val n = code.length
            while (i < n) {
                val c = code[i]
                when {
                    slashComment && code.startsWith("//", i) -> { val e = code.indexOf('\n', i).let { if (it < 0) n else it }; withStyle(SpanStyle(color = com, fontStyle = FontStyle.Italic)) { append(code.substring(i, e)) }; i = e }
                    slashComment && code.startsWith("/*", i) -> { val e = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }; withStyle(SpanStyle(color = com, fontStyle = FontStyle.Italic)) { append(code.substring(i, e)) }; i = e }
                    hashComment && c == '#' -> { val e = code.indexOf('\n', i).let { if (it < 0) n else it }; withStyle(SpanStyle(color = com, fontStyle = FontStyle.Italic)) { append(code.substring(i, e)) }; i = e }
                    c == '"' || c == '\'' || c == '`' -> {
                        var e = i + 1
                        while (e < n && code[e] != c && !(code[e] == '\n' && c != '`')) { if (code[e] == '\\') e++; e++ }
                        e = minOf(n, e + 1)
                        withStyle(SpanStyle(color = str)) { append(code.substring(i, e)) }
                        i = e
                    }
                    c.isDigit() && (i == 0 || !code[i - 1].isLetterOrDigit()) -> {
                        var e = i
                        while (e < n && (code[e].isLetterOrDigit() || code[e] == '.' || code[e] == '_')) e++
                        withStyle(SpanStyle(color = num)) { append(code.substring(i, e)) }
                        i = e
                    }
                    c.isLetter() || c == '_' -> {
                        var e = i
                        while (e < n && (code[e].isLetterOrDigit() || code[e] == '_')) e++
                        val w = code.substring(i, e)
                        if (w in common) withStyle(SpanStyle(color = kw)) { append(w) } else append(w)
                        i = e
                    }
                    else -> { append(c); i++ }
                }
            }
        }
    }

    fun langOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> "kotlin"; "java" -> "java"; "js", "mjs", "cjs", "jsx" -> "js"; "ts", "tsx", "ets" -> "ts"
        "py" -> "python"; "sh", "bash", "zsh" -> "sh"; "yml", "yaml" -> "yaml"; "toml" -> "toml"; "json", "json5" -> "json"
        "go" -> "go"; "rs" -> "rust"; "c", "h", "cpp", "hpp", "cc" -> "c"; "md" -> "md"; "rb" -> "ruby"; "sql" -> "sql"
        else -> ""
    }
}
