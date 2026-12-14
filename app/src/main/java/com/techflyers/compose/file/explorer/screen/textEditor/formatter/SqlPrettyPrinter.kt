package com.techflyers.compose.file.explorer.screen.textEditor.formatter

/**
 * Pure-Kotlin SQL pretty-printer formatting major SQL clauses and subquery indentation
 * while leaving string literals, quoted identifiers, and comments verbatim.
 */
class SqlPrettyPrinter : BaseAsyncFormatter() {

    override fun formatSource(source: String, indentUnit: String, baseIndentLevel: Int): String {
        return prettyPrint(source, indentUnit, baseIndentLevel)
    }

    companion object {
        private val MAJOR_CLAUSES = setOf(
            "SELECT", "FROM", "WHERE", "GROUP", "HAVING", "ORDER", "LIMIT", "OFFSET",
            "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "CREATE", "ALTER",
            "DROP", "JOIN", "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "ON",
            "UNION", "INTERSECT", "EXCEPT", "RETURNING", "WITH"
        )

        private val SUB_CLAUSES = setOf("AND", "OR")

        fun prettyPrint(
            source: String,
            indentUnit: String = "  ",
            baseIndentLevel: Int = 0
        ): String {
            if (source.isBlank()) return source
            val tokens = tokenize(source)
            val out = StringBuilder()
            var depth = baseIndentLevel
            var parenSubqueryStack = ArrayDeque<Int>()
            var lineHasContent = false
            var lastWord = ""

            fun newLine(extraIndent: Int = 0) {
                if (lineHasContent) {
                    out.append('\n')
                }
                repeat((depth + extraIndent).coerceAtLeast(0)) { out.append(indentUnit) }
                lineHasContent = false
            }

            fun appendToken(text: String) {
                if (lineHasContent) {
                    if (text != "," && text != ";" && text != ")" && !out.endsWith("(") && !out.endsWith(" ")) {
                        out.append(' ')
                    }
                } else if (out.isEmpty() && depth > 0) {
                    repeat(depth) { out.append(indentUnit) }
                }
                out.append(text)
                lineHasContent = true
            }

            var i = 0
            while (i < tokens.size) {
                val tok = tokens[i]
                when (tok.kind) {
                    SqlKind.COMMENT -> {
                        if (lineHasContent) out.append(' ')
                        out.append(tok.raw.trim()).append('\n')
                        repeat(depth.coerceAtLeast(0)) { out.append(indentUnit) }
                        lineHasContent = false
                    }

                    SqlKind.SYMBOL -> {
                        when (tok.raw) {
                            ";" -> {
                                out.append(";\n")
                                lineHasContent = false
                                if (i + 1 < tokens.size) {
                                    out.append('\n')
                                    repeat(depth.coerceAtLeast(0)) { out.append(indentUnit) }
                                }
                            }
                            "," -> {
                                out.append(',')
                                if (lastWord == "SELECT" || lastWord == "SET") {
                                    newLine(extraIndent = 1)
                                }
                            }
                            "(" -> {
                                val nextWord = tokens.getOrNull(i + 1)?.takeIf { it.kind == SqlKind.WORD }?.raw?.uppercase()
                                if (nextWord == "SELECT" || nextWord == "WITH") {
                                    appendToken("(")
                                    parenSubqueryStack.addLast(depth)
                                    depth++
                                    newLine()
                                } else {
                                    parenSubqueryStack.addLast(-1)
                                    appendToken("(")
                                }
                            }
                            ")" -> {
                                val prevDepth = if (parenSubqueryStack.isNotEmpty()) parenSubqueryStack.removeLast() else -1
                                if (prevDepth >= 0) {
                                    depth = prevDepth
                                    newLine()
                                }
                                appendToken(")")
                            }
                            else -> appendToken(tok.raw)
                        }
                    }

                    SqlKind.STRING -> appendToken(tok.raw)

                    SqlKind.WORD -> {
                        val upper = tok.raw.uppercase()
                        val nextUpper = tokens.getOrNull(i + 1)?.raw?.uppercase()
                        if (upper in MAJOR_CLAUSES) {
                            // Keep multi-word clauses like LEFT JOIN, GROUP BY, ORDER BY, INSERT INTO together.
                            val pairedJoin = upper in setOf("INNER", "LEFT", "RIGHT", "FULL", "CROSS") && nextUpper == "JOIN"
                            val pairedBy = upper in setOf("GROUP", "ORDER") && nextUpper == "BY"
                            val isContinuation = (lastWord in setOf("INNER", "LEFT", "RIGHT", "FULL", "CROSS") && upper == "JOIN") ||
                                (lastWord == "INSERT" && upper == "INTO")
                            if (lineHasContent && !isContinuation) {
                                newLine()
                            }
                            appendToken(upper)
                            if (pairedJoin || pairedBy) {
                                i++
                                appendToken(nextUpper!!)
                            }
                            if (upper == "SELECT" || upper == "SET" || upper == "WHERE") {
                                lastWord = upper
                            }
                        } else if (upper in SUB_CLAUSES && lineHasContent) {
                            newLine(extraIndent = 1)
                            appendToken(upper)
                        } else {
                            appendToken(tok.raw)
                            if (upper in setOf("FROM", "WHERE", "VALUES", "ON")) {
                                lastWord = upper
                            }
                        }
                    }
                }
                i++
            }
            return out.toString().trimEnd()
        }

        private enum class SqlKind { WORD, STRING, SYMBOL, COMMENT }
        private data class SqlToken(val kind: SqlKind, val raw: String)

        private fun tokenize(src: String): List<SqlToken> {
            val res = ArrayList<SqlToken>()
            var i = 0
            while (i < src.length) {
                val ch = src[i]
                val next = src.getOrNull(i + 1)
                when {
                    ch.isWhitespace() -> i++
                    ch == '-' && next == '-' -> {
                        val end = src.indexOf('\n', i + 2).let { if (it == -1) src.length else it }
                        res.add(SqlToken(SqlKind.COMMENT, src.substring(i, end)))
                        i = end
                    }
                    ch == '/' && next == '*' -> {
                        val end = src.indexOf("*/", i + 2).let { if (it == -1) src.length else it + 2 }
                        res.add(SqlToken(SqlKind.COMMENT, src.substring(i, end)))
                        i = end
                    }
                    ch == '\'' || ch == '"' || ch == '`' -> {
                        val quote = ch
                        var j = i + 1
                        while (j < src.length) {
                            if (src[j] == '\\') {
                                j += 2
                            } else if (src[j] == quote) {
                                if (src.getOrNull(j + 1) == quote) j += 2 else { j++; break }
                            } else {
                                j++
                            }
                        }
                        res.add(SqlToken(SqlKind.STRING, src.substring(i, j.coerceAtMost(src.length))))
                        i = j
                    }
                    ch in ",;()" -> {
                        res.add(SqlToken(SqlKind.SYMBOL, ch.toString()))
                        i++
                    }
                    ch in "=<>!+-*/%" -> {
                        val op = if (next != null && next in "=<>") {
                            src.substring(i, i + 2).also { i += 2 }
                        } else {
                            ch.toString().also { i++ }
                        }
                        res.add(SqlToken(SqlKind.SYMBOL, op))
                    }
                    else -> {
                        val start = i
                        while (i < src.length && !src[i].isWhitespace() && src[i] !in ",;()'\"`=<>!+-*/%") {
                            i++
                        }
                        res.add(SqlToken(SqlKind.WORD, src.substring(start, i)))
                    }
                }
            }
            return res
        }
    }
}
