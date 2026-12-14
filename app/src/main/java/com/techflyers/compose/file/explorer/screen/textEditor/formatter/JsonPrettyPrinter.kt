package com.techflyers.compose.file.explorer.screen.textEditor.formatter

/**
 * Pure-Kotlin lossless pretty-printer for JSON and JSON Lines (JSONL).
 * Preserves exact object key ordering, string escapes, and raw number literals.
 */
class JsonPrettyPrinter : BaseAsyncFormatter() {

    override fun formatSource(source: String, indentUnit: String, baseIndentLevel: Int): String {
        return prettyPrint(source, indentUnit, baseIndentLevel)
    }

    companion object {
        fun prettyPrint(
            source: String,
            indentUnit: String = "  ",
            baseIndentLevel: Int = 0
        ): String {
            val trimmed = source.trim()
            if (trimmed.isEmpty()) return source

            val parser = Parser(source, indentUnit, baseIndentLevel)
            val formattedValues = ArrayList<String>()
            while (true) {
                parser.skipWhitespace()
                if (parser.isEof) break
                val sb = StringBuilder()
                if (baseIndentLevel > 0) sb.append(indentUnit.repeat(baseIndentLevel))
                parser.parseValue(sb, baseIndentLevel)
                formattedValues.add(sb.toString())
            }
            return formattedValues.joinToString("\n")
        }
    }

    private class Parser(
        private val src: String,
        private val indentUnit: String,
        private val baseIndent: Int
    ) {
        private var pos = 0
        val isEof: Boolean get() = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) {
                pos++
            }
        }

        fun parseValue(out: StringBuilder, depth: Int) {
            skipWhitespace()
            if (isEof) syntaxError("Unexpected end of JSON")
            when (val ch = src[pos]) {
                '{' -> parseObject(out, depth)
                '[' -> parseArray(out, depth)
                '"' -> parseString(out)
                't', 'f', 'n' -> parseLiteral(out)
                '-', in '0'..'9' -> parseNumber(out)
                else -> syntaxError("Unexpected character '$ch'")
            }
        }

        private fun parseObject(out: StringBuilder, depth: Int) {
            expect('{')
            out.append('{')
            skipWhitespace()
            if (!isEof && src[pos] == '}') {
                pos++
                out.append('}')
                return
            }

            var first = true
            while (true) {
                skipWhitespace()
                if (isEof) syntaxError("Unterminated JSON object")
                if (src[pos] == '}') {
                    pos++
                    break
                }
                if (!first) {
                    out.append(',')
                }
                first = false
                out.append('\n')
                appendIndent(out, depth + 1)

                if (src[pos] != '"') syntaxError("Expected string key in object")
                parseString(out)
                skipWhitespace()
                if (isEof || src[pos] != ':') syntaxError("Expected ':' after object key")
                pos++
                out.append(": ")
                parseValue(out, depth + 1)

                skipWhitespace()
                if (!isEof && src[pos] == ',') {
                    pos++
                    continue
                } else if (!isEof && src[pos] == '}') {
                    pos++
                    break
                } else {
                    syntaxError("Expected ',' or '}' in object")
                }
            }
            out.append('\n')
            appendIndent(out, depth)
            out.append('}')
        }

        private fun parseArray(out: StringBuilder, depth: Int) {
            expect('[')
            out.append('[')
            skipWhitespace()
            if (!isEof && src[pos] == ']') {
                pos++
                out.append(']')
                return
            }

            var first = true
            while (true) {
                skipWhitespace()
                if (isEof) syntaxError("Unterminated JSON array")
                if (src[pos] == ']') {
                    pos++
                    break
                }
                if (!first) {
                    out.append(',')
                }
                first = false
                out.append('\n')
                appendIndent(out, depth + 1)
                parseValue(out, depth + 1)

                skipWhitespace()
                if (!isEof && src[pos] == ',') {
                    pos++
                    continue
                } else if (!isEof && src[pos] == ']') {
                    pos++
                    break
                } else {
                    syntaxError("Expected ',' or ']' in array")
                }
            }
            out.append('\n')
            appendIndent(out, depth)
            out.append(']')
        }

        private fun parseString(out: StringBuilder) {
            expect('"')
            out.append('"')
            while (!isEof) {
                val ch = src[pos++]
                out.append(ch)
                if (ch == '\\') {
                    if (isEof) syntaxError("Unterminated escape sequence in string")
                    val esc = src[pos++]
                    out.append(esc)
                } else if (ch == '"') {
                    return
                }
            }
            syntaxError("Unterminated JSON string")
        }

        private fun parseLiteral(out: StringBuilder) {
            val literal = when {
                src.startsWith("true", pos) -> "true"
                src.startsWith("false", pos) -> "false"
                src.startsWith("null", pos) -> "null"
                else -> syntaxError("Invalid JSON literal")
            }
            out.append(literal)
            pos += literal.length
        }

        private fun parseNumber(out: StringBuilder) {
            val start = pos
            if (src[pos] == '-') pos++
            if (isEof || src[pos] !in '0'..'9') syntaxError("Invalid number")
            if (src[pos] == '0') {
                pos++
            } else {
                while (!isEof && src[pos] in '0'..'9') pos++
            }
            if (!isEof && src[pos] == '.') {
                pos++
                if (isEof || src[pos] !in '0'..'9') syntaxError("Expected fraction digits in number")
                while (!isEof && src[pos] in '0'..'9') pos++
            }
            if (!isEof && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (!isEof && (src[pos] == '+' || src[pos] == '-')) pos++
                if (isEof || src[pos] !in '0'..'9') syntaxError("Expected exponent digits in number")
                while (!isEof && src[pos] in '0'..'9') pos++
            }
            out.append(src, start, pos)
        }

        private fun expect(ch: Char) {
            if (isEof || src[pos] != ch) syntaxError("Expected '$ch'")
            pos++
        }

        private fun appendIndent(out: StringBuilder, depth: Int) {
            repeat(depth) { out.append(indentUnit) }
        }

        private fun syntaxError(reason: String): Nothing {
            val prefix = src.substring(0, pos.coerceIn(0, src.length))
            val line = prefix.count { it == '\n' } + 1
            val col = pos - prefix.lastIndexOf('\n')
            throw FormatSyntaxException("$reason at line $line, column $col")
        }
    }
}
