package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

/**
 * Matches Recent Files exclusion rules supporting both literal path prefixes and
 * filename/extension regex rules prefixed with `regex:`.
 */
object RecentFilesExclusionMatcher {
    const val REGEX_PREFIX = "regex:"

    data class CompiledRules(
        val pathPrefixes: List<String>,
        val regexes: List<Regex>
    )

    fun isRegexRule(rule: String): Boolean =
        rule.startsWith(REGEX_PREFIX, ignoreCase = true)

    fun rawRegexPattern(rule: String): String =
        if (isRegexRule(rule)) rule.substring(REGEX_PREFIX.length) else rule

    fun formatRegexRule(pattern: String): String =
        "$REGEX_PREFIX${pattern.trim()}"

    fun validateRegexPattern(pattern: String): String? {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty()) return "Pattern cannot be empty"
        return try {
            Regex(trimmed, RegexOption.IGNORE_CASE).let { null }
        } catch (e: Exception) {
            e.message?.lineSequence()?.firstOrNull() ?: "Invalid regular expression"
        }
    }

    fun compile(rules: Collection<String>): CompiledRules {
        val prefixes = ArrayList<String>()
        val regexes = ArrayList<Regex>()
        for (raw in rules) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (isRegexRule(trimmed)) {
                val pattern = rawRegexPattern(trimmed).trim()
                if (pattern.isEmpty()) continue
                runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                    .getOrNull()
                    ?.let { regexes.add(it) }
            } else {
                prefixes.add(trimmed)
            }
        }
        return CompiledRules(prefixes, regexes)
    }

    fun isExcluded(path: String, fileName: String, compiled: CompiledRules): Boolean {
        for (prefix in compiled.pathPrefixes) {
            if (path.startsWith(prefix)) return true
        }
        for (regex in compiled.regexes) {
            val target = if (regex.pattern.contains('/')) path else fileName
            if (regex.containsMatchIn(target)) return true
        }
        return false
    }

    fun isExcluded(path: String, fileName: String, rules: Collection<String>): Boolean =
        if (rules.isEmpty()) false else isExcluded(path, fileName, compile(rules))

    /**
     * When regex exclusions are present, SQLite cannot apply them via `NOT LIKE`, so we
     * oversample the MediaStore query limit before filtering in Kotlin to avoid returning
     * prematurely truncated/empty results.
     */
    fun computeMediaStoreQueryLimit(effectiveLimit: Int, compiled: CompiledRules): Int {
        val safeLimit = effectiveLimit.coerceAtLeast(1)
        return if (compiled.regexes.isNotEmpty()) {
            (safeLimit * 5).coerceAtLeast(500).coerceAtMost(2000)
        } else {
            safeLimit
        }
    }
}
