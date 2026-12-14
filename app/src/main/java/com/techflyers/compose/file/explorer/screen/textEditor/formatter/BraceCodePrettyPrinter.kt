package com.techflyers.compose.file.explorer.screen.textEditor.formatter

/**
 * Pure-Kotlin brace/statement formatter for C-family & curly-brace languages
 * (Java, Kotlin, JavaScript, JSX, TypeScript, TSX, C, C++, C#, Rust, Go, Dart, Swift, PHP, Groovy).
 */
class BraceCodePrettyPrinter : BaseAsyncFormatter() {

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
            val lineBuf = StringBuilder()
            var depth = baseIndentLevel
            var parenDepth = 0

            var i = 0
            var stringQuote: Char? = null
            var inLineComment = false
            var inBlockComment = false
            var escaped = false

            fun flushLine() {
                val trimmed = lineBuf.toString().trim()
                lineBuf.setLength(0)
                if (trimmed.isNotEmpty()) {
                    repeat(depth.coerceAtLeast(0)) { out.append(indentUnit) }
                    out.append(trimmed).append('\n')
                }
            }

            while (i < source.length) {
                val ch = source[i]
                val next = source.getOrNull(i + 1)

                if (inLineComment) {
                    if (ch == '\n') {
                        flushLine()
                        inLineComment = false
                    } else {
                        lineBuf.append(ch)
                    }
                    i++
                    continue
                }

                if (inBlockComment) {
                    if (ch == '\n') {
                        flushLine()
                    } else if (ch == '*' && next == '/') {
                        lineBuf.append("*/")
                        flushLine()
                        inBlockComment = false
                        i += 2
                        continue
                    } else {
                        lineBuf.append(ch)
                    }
                    i++
                    continue
                }

                if (stringQuote != null) {
                    lineBuf.append(ch)
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == stringQuote) {
                        stringQuote = null
                    }
                    i++
                    continue
                }

                when {
                    ch == '/' && next == '/' -> {
                        if (lineBuf.isNotBlank()) lineBuf.append(' ')
                        lineBuf.append("//")
                        inLineComment = true
                        i += 2
                    }

                    ch == '/' && next == '*' -> {
                        flushLine()
                        lineBuf.append("/*")
                        inBlockComment = true
                        i += 2
                    }

                    ch == '"' || ch == '\'' || ch == '`' -> {
                        stringQuote = ch
                        lineBuf.append(ch)
                        i++
                    }

                    ch == '(' -> {
                        parenDepth++
                        lineBuf.append(ch)
                        i++
                    }

                    ch == ')' -> {
                        parenDepth = (parenDepth - 1).coerceAtLeast(0)
                        lineBuf.append(ch)
                        i++
                    }

                    ch == '{' -> {
                        val header = lineBuf.toString().trim()
                        lineBuf.setLength(0)
                        if (out.isEmpty() || out.endsWith("\n")) {
                            repeat(depth.coerceAtLeast(0)) { out.append(indentUnit) }
                        }
                        if (header.isNotEmpty()) {
                            out.append(header).append(" {\n")
                        } else {
                            out.append("{\n")
                        }
                        depth++
                        i++
                    }

                    ch == '}' -> {
                        flushLine()
                        depth = (depth - 1).coerceAtLeast(baseIndentLevel)
                        repeat(depth) { out.append(indentUnit) }
                        out.append('}')
                        // Look ahead for else / catch / finally / while / comma / semicolon.
                        var j = i + 1
                        while (j < source.length && source[j].isWhitespace()) j++
                        val rem = source.substring(j)
                        val chained = rem.startsWith("else") ||
                            rem.startsWith("catch") ||
                            rem.startsWith("finally") ||
                            rem.startsWith("while") ||
                            rem.startsWith(")") ||
                            rem.startsWith(",") ||
                            rem.startsWith(";")
                        if (chained && (rem.startsWith(")") || rem.startsWith(",") || rem.startsWith(";"))) {
                            lineBuf.append("")
                        } else if (rem.startsWith("else") || rem.startsWith("catch") || rem.startsWith("finally") || rem.startsWith("while")) {
                            out.append(' ')
                            lineBuf.setLength(0)
                        } else {
                            out.append('\n')
                        }
                        i = if (chained && (rem.startsWith("else") || rem.startsWith("catch") || rem.startsWith("finally") || rem.startsWith("while"))) {
                            j
                        } else {
                            i + 1
                        }
                    }

                    ch == ';' && parenDepth == 0 -> {
                        lineBuf.append(';')
                        flushLine()
                        i++
                    }

                    ch == '\n' || ch == '\r' -> {
                        if (ch == '\r' && next == '\n') i++
                        val trimmed = lineBuf.toString().trim()
                        if (trimmed.isNotEmpty() && !trimmed.endsWith(";") && !trimmed.endsWith(",") &&
                            !trimmed.endsWith("{") && !trimmed.endsWith("(") && !trimmed.endsWith("[")
                        ) {
                            flushLine()
                        } else if (trimmed.isNotEmpty() && parenDepth == 0 && (trimmed.endsWith(",") || trimmed.startsWith("@"))) {
                            flushLine()
                        } else if (trimmed.isEmpty() && out.isNotEmpty() && !out.endsWith("\n\n")) {
                            out.append('\n')
                        }
                        i++
                    }

                    ch == ' ' || ch == '\t' -> {
                        if (lineBuf.isNotEmpty() && !lineBuf.last().isWhitespace()) {
                            lineBuf.append(' ')
                        }
                        i++
                    }

                    else -> {
                        lineBuf.append(ch)
                        i++
                    }
                }
            }

            flushLine()
            return out.toString().trimEnd()
        }
    }
}
