package com.techflyers.compose.file.explorer.screen.viewer.video

import java.util.Locale

/**
 * Shifts the cue times of a subtitle file. Media3 has no subtitle offset, so the player loads a
 * shifted copy instead. Works on text decoded as ISO-8859-1 so any byte-based encoding round-trips.
 */
object SubtitleShift {
    val SUPPORTED_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa")

    // SRT "00:01:02,345", VTT "00:01:02.345" or "01:02.345"
    private val CUE_TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})([.,])(\d{3})""")
    // ASS/SSA "0:01:02.34" (centiseconds)
    private val ASS_TIME = Regex("""^\s*(\d+):(\d{2}):(\d{2})\.(\d{2})\s*$""")

    fun shift(text: String, extension: String, deltaMs: Long): String {
        if (deltaMs == 0L) return text
        return when (extension.lowercase()) {
            "srt", "vtt" -> text.split('\n').joinToString("\n") { line ->
                if ("-->" !in line) line else CUE_TIME.replace(line) { m -> shiftCue(m, deltaMs) }
            }
            "ass", "ssa" -> text.split('\n').joinToString("\n") { line -> shiftAssDialogue(line, deltaMs) }
            else -> text
        }
    }

    private fun shiftCue(m: MatchResult, deltaMs: Long): String {
        val (h, mm, ss, sep, ms) = m.destructured
        val total = ((h.toLongOrNull() ?: 0) * 3_600_000 + mm.toLong() * 60_000 + ss.toLong() * 1000 + ms.toLong() + deltaMs)
            .coerceAtLeast(0)
        val hours = total / 3_600_000
        val body = String.format(Locale.US, "%02d:%02d%s%03d", (total / 60_000) % 60, (total / 1000) % 60, sep, total % 1000)
        // Keep VTT's short "MM:SS.mmm" form when the original used it and it still fits.
        return if (h.isEmpty() && hours == 0L) body else String.format(Locale.US, "%02d:%s", hours, body)
    }

    private fun shiftAssDialogue(line: String, deltaMs: Long): String {
        if (!line.trimStart().startsWith("Dialogue:")) return line
        // Dialogue: Layer,Start,End,Style,... — only Start and End are times.
        val parts = line.split(',', limit = 4)
        if (parts.size < 4) return line
        val start = shiftAssTime(parts[1], deltaMs) ?: return line
        val end = shiftAssTime(parts[2], deltaMs) ?: return line
        return listOf(parts[0], start, end, parts[3]).joinToString(",")
    }

    private fun shiftAssTime(value: String, deltaMs: Long): String? {
        val m = ASS_TIME.matchEntire(value) ?: return null
        val (h, mm, ss, cs) = m.destructured
        val total = (h.toLong() * 3_600_000 + mm.toLong() * 60_000 + ss.toLong() * 1000 + cs.toLong() * 10 + deltaMs)
            .coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d:%02d.%02d", total / 3_600_000, (total / 60_000) % 60, (total / 1000) % 60, (total % 1000) / 10)
    }
}
