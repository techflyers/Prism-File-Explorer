package com.techflyers.compose.file.explorer.screen.textEditor.formatter

/**
 * Pure-Kotlin pretty-printer for CSS, SCSS, and LESS stylesheets.
 * Expands minified rulesets and normalizes property declarations without mutating string/URL values.
 */
class StylesheetPrettyPrinter : BaseAsyncFormatter() {

    override fun formatSource(source: String, indentUnit: String, baseIndentLevel: Int): String {
        return prettyPrint(source, indentUnit, baseIndentLevel)
    }

    companion object {
        fun prettyPrint(
            source: String,
            indentUnit: String = "  ",
            baseIndentLevel: Int = 0
        ): String {
            if (source.isBlank()) return source
            val out = StringBuilder()
            var depth = baseIndentLevel
            val token = StringBuilder()
            var quote: Char? = null
            var inComment = false
            var escaped = false
            var lineStart = true

            fun appendIndentIfAtLineStart() {
                if (lineStart) {
                    repeat(depth.coerceAtLeast(0)) { out.append(indentUnit) }
                    lineStart = false
                }
            }

            fun flushTokenTrimmed() {
                val text = token.toString().replace(Regex("\\s+"), " ").trim()
                token.setLength(0)
                if (text.isNotEmpty()) {
                    appendIndentIfAtLineStart()
                    out.append(text)
                }
            }

            var i = 0
            while (i < source.length) {
                val ch = source[i]
                val next = source.getOrNull(i + 1)

                if (inComment) {
                    if (ch == '*' && next == '/') {
                        appendIndentIfAtLineStart()
                        out.append("*/\n")
                        lineStart = true
                        inComment = false
                        i += 2
                    } else {
                        appendIndentIfAtLineStart()
                        out.append(ch)
                        if (ch == '\n') lineStart = true
                        i++
                    }
                    continue
                }

                if (quote != null) {
                    token.append(ch)
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == quote) {
                        quote = null
                    }
                    i++
                    continue
                }

                when {
                    ch == '/' && next == '*' -> {
                        flushTokenTrimmed()
                        if (!lineStart) {
                            out.append('\n')
                            lineStart = true
                        }
                        appendIndentIfAtLineStart()
                        out.append("/*")
                        inComment = true
                        i += 2
                    }

                    ch == '/' && next == '/' -> {
                        flushTokenTrimmed()
                        val end = source.indexOf('\n', i + 2).let { if (it == -1) source.length else it }
                        appendIndentIfAtLineStart()
                        out.append(source.substring(i, end).trim())
                        out.append('\n')
                        lineStart = true
                        i = end + 1
                    }

                    ch == '"' || ch == '\'' -> {
                        quote = ch
                        token.append(ch)
                        i++
                    }

                    ch == '{' -> {
                        flushTokenTrimmed()
                        out.append(" {\n")
                        depth++
                        lineStart = true
                        i++
                    }

                    ch == '}' -> {
                        val remainingDecl = normalizeDeclaration(token.toString())
                        token.setLength(0)
                        if (remainingDecl.isNotEmpty()) {
                            appendIndentIfAtLineStart()
                            out.append(remainingDecl).append('\n')
                            lineStart = true
                        }
                        if (!lineStart) out.append('\n')
                        depth = (depth - 1).coerceAtLeast(baseIndentLevel)
                        lineStart = true
                        appendIndentIfAtLineStart()
                        out.append("}\n")
                        if (depth == baseIndentLevel) out.append('\n')
                        lineStart = true
                        i++
                    }

                    ch == ';' -> {
                        val decl = normalizeDeclaration(token.toString())
                        token.setLength(0)
                        if (decl.isNotEmpty()) {
                            appendIndentIfAtLineStart()
                            out.append(decl).append(";\n")
                            lineStart = true
                        }
                        i++
                    }

                    else -> {
                        token.append(ch)
                        i++
                    }
                }
            }

            flushTokenTrimmed()
            return out.toString().trimEnd()
        }

        private fun normalizeDeclaration(raw: String): String {
            val cleaned = raw.replace(Regex("\\s+"), " ").trim()
            if (cleaned.isEmpty()) return ""
            val colonIdx = cleaned.indexOf(':')
            if (colonIdx <= 0) return cleaned
            val prop = cleaned.substring(0, colonIdx).trim()
            val value = cleaned.substring(colonIdx + 1).trim()
            return "$prop: $value"
        }
    }
}
