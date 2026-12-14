package com.techflyers.compose.file.explorer.screen.textEditor.formatter

/**
 * Token-based XML / HTML / SVG pretty-printer. Preserves declarations, DOCTYPE, CDATA,
 * comments, PHP tags, inline script/style blocks, and HTML void tags.
 */
class MarkupPrettyPrinter(
    private val isHtmlMode: Boolean = false
) : BaseAsyncFormatter() {

    override fun formatSource(source: String, indentUnit: String, baseIndentLevel: Int): String {
        return prettyPrint(source, indentUnit, baseIndentLevel, isHtmlMode)
    }

    companion object {
        private val HTML_VOID_TAGS = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr"
        )

        private val INLINE_KEEP_TAGS = setOf("script", "style", "pre", "textarea")

        fun prettyPrint(
            source: String,
            indentUnit: String = "  ",
            baseIndentLevel: Int = 0,
            isHtmlMode: Boolean = false
        ): String {
            if (source.isBlank()) return source
            val tokens = tokenize(source.trim())
            val out = ArrayList<String>(tokens.size)
            var depth = baseIndentLevel

            var i = 0
            while (i < tokens.size) {
                val token = tokens[i]
                when (token.kind) {
                    TokenKind.DECLARATION, TokenKind.COMMENT, TokenKind.CDATA -> {
                        out.add(indent(depth, indentUnit) + token.raw.trim())
                    }

                    TokenKind.CLOSING_TAG -> {
                        depth = (depth - 1).coerceAtLeast(baseIndentLevel)
                        out.add(indent(depth, indentUnit) + token.raw.trim())
                    }

                    TokenKind.SELF_CLOSING_TAG -> {
                        out.add(indent(depth, indentUnit) + normalizeTag(token.raw))
                    }

                    TokenKind.OPENING_TAG -> {
                        val tagName = token.tagName.lowercase()
                        val normalizedOpen = normalizeTag(token.raw)

                        if (isHtmlMode && tagName in HTML_VOID_TAGS) {
                            out.add(indent(depth, indentUnit) + normalizedOpen)
                            i++
                            continue
                        }

                        // Compact <tag>text</tag> on one line if short and single-line text.
                        val next = tokens.getOrNull(i + 1)
                        val after = tokens.getOrNull(i + 2)
                        if (next?.kind == TokenKind.TEXT &&
                            after?.kind == TokenKind.CLOSING_TAG &&
                            after.tagName.equals(token.tagName, ignoreCase = true)
                        ) {
                            val collapsedText = collapseText(next.raw)
                            if ('\n' !in collapsedText && collapsedText.length <= 80 && tagName !in INLINE_KEEP_TAGS) {
                                out.add(
                                    indent(depth, indentUnit) +
                                        normalizedOpen +
                                        collapsedText +
                                        after.raw.trim()
                                )
                                i += 3
                                continue
                            }
                        }

                        // Compact empty <tag></tag> only if already empty between them.
                        if (next?.kind == TokenKind.CLOSING_TAG &&
                            next.tagName.equals(token.tagName, ignoreCase = true)
                        ) {
                            out.add(indent(depth, indentUnit) + normalizedOpen + next.raw.trim())
                            i += 2
                            continue
                        }

                        out.add(indent(depth, indentUnit) + normalizedOpen)
                        depth++
                    }

                    TokenKind.TEXT -> {
                        val text = token.raw.trim()
                        if (text.isNotEmpty()) {
                            text.lines().forEach { line ->
                                val t = line.trim()
                                if (t.isNotEmpty()) {
                                    out.add(indent(depth, indentUnit) + t)
                                }
                            }
                        }
                    }
                }
                i++
            }
            return out.joinToString("\n")
        }

        private enum class TokenKind {
            DECLARATION, COMMENT, CDATA, OPENING_TAG, CLOSING_TAG, SELF_CLOSING_TAG, TEXT
        }

        private data class Token(val kind: TokenKind, val raw: String, val tagName: String = "")

        private fun tokenize(src: String): List<Token> {
            val tokens = ArrayList<Token>()
            var pos = 0
            val len = src.length
            while (pos < len) {
                if (src[pos] == '<') {
                    when {
                        src.startsWith("<!--", pos) -> {
                            val end = src.indexOf("-->", pos + 4).let { if (it == -1) len else it + 3 }
                            tokens.add(Token(TokenKind.COMMENT, src.substring(pos, end)))
                            pos = end
                        }
                        src.startsWith("<![CDATA[", pos) -> {
                            val end = src.indexOf("]]>", pos + 9).let { if (it == -1) len else it + 3 }
                            tokens.add(Token(TokenKind.CDATA, src.substring(pos, end)))
                            pos = end
                        }
                        src.startsWith("<?", pos) -> {
                            val end = src.indexOf("?>", pos + 2).let { if (it == -1) len else it + 2 }
                            tokens.add(Token(TokenKind.DECLARATION, src.substring(pos, end)))
                            pos = end
                        }
                        src.startsWith("<!", pos) -> {
                            val end = findTagEnd(src, pos + 2)
                            tokens.add(Token(TokenKind.DECLARATION, src.substring(pos, end)))
                            pos = end
                        }
                        src.startsWith("</", pos) -> {
                            val end = findTagEnd(src, pos + 2)
                            val raw = src.substring(pos, end)
                            val tagName = raw.drop(2).dropLast(1).trim()
                            tokens.add(Token(TokenKind.CLOSING_TAG, raw, tagName))
                            pos = end
                        }
                        else -> {
                            val end = findTagEnd(src, pos + 1)
                            val raw = src.substring(pos, end)
                            val inner = raw.drop(1).let { if (it.endsWith(">")) it.dropLast(1) else it }.trim()
                            val selfClosing = inner.endsWith("/")
                            val tagName = inner.removeSuffix("/").trim().takeWhile { !it.isWhitespace() && it != '/' }
                            tokens.add(
                                Token(
                                    if (selfClosing) TokenKind.SELF_CLOSING_TAG else TokenKind.OPENING_TAG,
                                    raw,
                                    tagName
                                )
                            )
                            pos = end
                        }
                    }
                } else {
                    val nextLt = src.indexOf('<', pos).let { if (it == -1) len else it }
                    val raw = src.substring(pos, nextLt)
                    if (raw.isNotBlank()) {
                        tokens.add(Token(TokenKind.TEXT, raw))
                    }
                    pos = nextLt
                }
            }
            return tokens
        }

        private fun findTagEnd(src: String, start: Int): Int {
            var pos = start
            var quote: Char? = null
            while (pos < src.length) {
                val ch = src[pos]
                if (quote != null) {
                    if (ch == quote) quote = null
                } else {
                    when (ch) {
                        '"', '\'' -> quote = ch
                        '>' -> return pos + 1
                    }
                }
                pos++
            }
            return src.length
        }

        private fun normalizeTag(raw: String): String = raw.trim().replace(Regex("\\s+"), " ")
        private fun collapseText(raw: String): String = raw.trim().replace(Regex("[ \\t]+"), " ")
        private fun indent(depth: Int, unit: String): String = unit.repeat(depth.coerceAtLeast(0))
    }
}
