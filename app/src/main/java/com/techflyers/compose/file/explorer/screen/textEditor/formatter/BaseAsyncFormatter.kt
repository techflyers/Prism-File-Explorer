package com.techflyers.compose.file.explorer.screen.textEditor.formatter

import android.os.Handler
import android.os.Looper
import com.techflyers.compose.file.explorer.App
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.TextRange

class FormatSyntaxException(message: String) : IllegalArgumentException(message)

/**
 * Shared Sora [Formatter] base handling full-document and region formatting plus unified error
 * reporting without duplicating boilerplate across formatters.
 */
abstract class BaseAsyncFormatter : Formatter {
    private var receiver: Formatter.FormatResultReceiver? = null
    @Volatile
    private var running: Boolean = false

    protected abstract fun formatSource(source: String, indentUnit: String, baseIndentLevel: Int = 0): String

    override fun format(text: Content, cursorRange: TextRange) {
        running = true
        try {
            val formatted = formatSource(text.toString(), resolveIndentUnit(), 0)
            receiver?.onFormatSucceed(formatted, cursorRange)
        } catch (t: Throwable) {
            notifyFormatError(t)
            receiver?.onFormatFail(t)
        } finally {
            running = false
        }
    }

    override fun formatRegion(text: Content, rangeToFormat: TextRange, cursorRange: TextRange) {
        running = true
        try {
            val indentUnit = resolveIndentUnit()
            val firstLine = text.getLine(rangeToFormat.start.line).toString()
            val leadingWs = firstLine.takeWhile { it == ' ' || it == '\t' }
            val indentWidth = indentUnit.length.coerceAtLeast(1)
            val baseLevel = if (indentUnit == "\t") {
                leadingWs.count { it == '\t' }
            } else {
                leadingWs.length / indentWidth
            }

            val slice = text.subContent(
                rangeToFormat.start.line,
                rangeToFormat.start.column,
                rangeToFormat.end.line,
                rangeToFormat.end.column
            ).toString()

            val formattedSlice = formatSource(slice, indentUnit, baseLevel).trimStart(' ', '\t')
            text.replace(
                rangeToFormat.start.line,
                rangeToFormat.start.column,
                rangeToFormat.end.line,
                rangeToFormat.end.column,
                formattedSlice
            )
            receiver?.onFormatSucceed(text.toString(), cursorRange)
        } catch (t: Throwable) {
            notifyFormatError(t)
            receiver?.onFormatFail(t)
        } finally {
            running = false
        }
    }

    override fun setReceiver(receiver: Formatter.FormatResultReceiver?) {
        this.receiver = receiver
    }

    override fun isRunning(): Boolean = running

    override fun destroy() {
        receiver = null
    }

    companion object {
        private fun notifyFormatError(t: Throwable) {
            val msg = t.message?.takeIf { it.isNotBlank() } ?: return
            runCatching {
                val app = App.globalClass
                Handler(Looper.getMainLooper()).post {
                    app.showMsg(msg)
                }
            }
        }

        fun resolveIndentUnit(): String {
            return runCatching {
                when (App.globalClass.preferencesManager.indentSize) {
                    "4" -> "    "
                    "tab" -> "\t"
                    else -> "  "
                }
            }.getOrDefault("  ")
        }
    }
}
