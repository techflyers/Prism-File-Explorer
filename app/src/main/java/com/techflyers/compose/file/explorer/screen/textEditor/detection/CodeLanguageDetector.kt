package com.techflyers.compose.file.explorer.screen.textEditor.detection

import com.techflyers.compose.file.explorer.common.magika.MagikaFileTypeDetector
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.BuiltinFileType
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.FileType
import com.techflyers.compose.file.explorer.screen.textEditor.filetype.FileTypeManager

enum class DetectionSource {
    FILENAME,
    SHEBANG,
    HEURISTIC,
    MAGIKA,
    MIME,
    MANUAL
}

data class DetectedLanguage(
    val fileType: FileType,
    val source: DetectionSource
) {
    val isAutoDetected: Boolean
        get() = source == DetectionSource.SHEBANG ||
            source == DetectionSource.HEURISTIC ||
            source == DetectionSource.MAGIKA ||
            source == DetectionSource.MIME
}

/**
 * Hybrid filename + MIME + content heuristic + ONNX Magika code language detector.
 * Heuristic/shebang detection is pure Kotlin and runs without Android Context in JVM unit tests.
 */
object CodeLanguageDetector {

    private const val MAX_SAMPLE_CHARS = 16_384

    fun detect(
        fileName: String?,
        content: String,
        mimeType: String? = null,
        forceContentAnalysis: Boolean = false,
        useMagika: Boolean = true
    ): DetectedLanguage {
        if (!forceContentAnalysis && !fileName.isNullOrBlank()) {
            val fromName = FileTypeManager.fromFileName(fileName)
            if (fromName != BuiltinFileType.UNKNOWN &&
                fromName != BuiltinFileType.TEXT &&
                fromName != BuiltinFileType.LOG
            ) {
                return DetectedLanguage(fromName, DetectionSource.FILENAME)
            }
        }

        val sample = if (content.length > MAX_SAMPLE_CHARS) {
            content.substring(0, MAX_SAMPLE_CHARS / 2) + "\n" +
                content.substring(content.length - MAX_SAMPLE_CHARS / 2)
        } else {
            content
        }

        detectShebang(sample)?.let {
            return DetectedLanguage(it, DetectionSource.SHEBANG)
        }

        val heuristic = detectByHeuristics(sample)
        if (heuristic != null) {
            return DetectedLanguage(heuristic, DetectionSource.HEURISTIC)
        }

        if (useMagika && content.isNotBlank()) {
            val magikaResult = runCatching {
                MagikaFileTypeDetector.detect(content.take(32_768).toByteArray(Charsets.UTF_8))
            }.getOrNull()
            val mapped = magikaResult?.let { fromMagikaLabel(it.label) }
            if (mapped != null && mapped != BuiltinFileType.UNKNOWN) {
                return DetectedLanguage(mapped, DetectionSource.MAGIKA)
            }
        }

        if (!mimeType.isNullOrBlank()) {
            val byMime = FileTypeManager.fromMimeType(mimeType)
            if (byMime != BuiltinFileType.UNKNOWN) {
                return DetectedLanguage(byMime, DetectionSource.MIME)
            }
        }

        val fallbackByName = fileName?.takeIf { it.isNotBlank() }?.let {
            FileTypeManager.fromFileName(it)
        }
        return when {
            fallbackByName != null && fallbackByName != BuiltinFileType.UNKNOWN ->
                DetectedLanguage(fallbackByName, DetectionSource.FILENAME)
            else -> DetectedLanguage(BuiltinFileType.TEXT, DetectionSource.FILENAME)
        }
    }

    internal fun detectShebang(sample: String): BuiltinFileType? {
        val trimmed = sample.trimStart('\uFEFF', ' ', '\t')
        if (!trimmed.startsWith("#!")) return null
        val firstLine = trimmed.lineSequence().firstOrNull()?.lowercase().orEmpty()
        return when {
            "python" in firstLine -> BuiltinFileType.PYTHON
            "bash" in firstLine || "/sh" in firstLine || "zsh" in firstLine ||
                "dash" in firstLine || "fish" in firstLine || "ksh" in firstLine -> BuiltinFileType.SHELL
            "ts-node" in firstLine || "tsx" in firstLine -> BuiltinFileType.TYPESCRIPT
            "node" in firstLine || "deno" in firstLine || "bun" in firstLine -> BuiltinFileType.JAVASCRIPT
            "ruby" in firstLine -> BuiltinFileType.RUBY
            "php" in firstLine -> BuiltinFileType.PHP
            "lua" in firstLine -> BuiltinFileType.LUA
            "pwsh" in firstLine || "powershell" in firstLine -> BuiltinFileType.POWERSHELL
            "rscript" in firstLine -> BuiltinFileType.R
            "groovy" in firstLine -> BuiltinFileType.GROOVY
            else -> BuiltinFileType.SHELL
        }
    }

    internal fun detectByHeuristics(sample: String): BuiltinFileType? {
        val trimmed = sample.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) return null

        // PHP / XML / HTML / SVG prefixes
        if (trimmed.startsWith("<?php", ignoreCase = true)) return BuiltinFileType.PHP
        if (trimmed.startsWith("<?xml", ignoreCase = true)) return BuiltinFileType.XML
        if (trimmed.startsWith("<!doctype html", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true)
        ) {
            return BuiltinFileType.HTML
        }
        if (trimmed.startsWith("<svg", ignoreCase = true)) return BuiltinFileType.XML

        // Strict JSON or JSONL
        if (looksLikeJson(trimmed)) return BuiltinFileType.JSON

        // Unified Diff / Patch
        val lines = trimmed.lines()
        if (lines.any { it.startsWith("diff --git ") } ||
            (lines.any { it.startsWith("--- ") } &&
                lines.any { it.startsWith("+++ ") } &&
                lines.any { it.startsWith("@@ ") })
        ) {
            return BuiltinFileType.DIFF
        }

        // Markup tags (HTML vs XML)
        if (trimmed.startsWith("<") && trimmed.endsWith(">") && Regex("^<[a-zA-Z!/]").containsMatchIn(trimmed)) {
            val lower = trimmed.lowercase()
            return if ("<div" in lower || "<span" in lower || "<body" in lower ||
                "<head" in lower || "<script" in lower || "<section" in lower
            ) {
                BuiltinFileType.HTML
            } else {
                BuiltinFileType.XML
            }
        }

        // Scored language classification
        val scores = HashMap<BuiltinFileType, Int>()
        fun add(type: BuiltinFileType, points: Int) {
            scores[type] = (scores[type] ?: 0) + points
        }

        // Kotlin
        if (Regex("\\bfun\\s+[A-Za-z_][A-Za-z0-9_]*\\s*\\(").containsMatchIn(trimmed)) add(BuiltinFileType.KOTLIN, 4)
        if (Regex("\\b(data|sealed|enum)\\s+class\\b").containsMatchIn(trimmed)) add(BuiltinFileType.KOTLIN, 3)
        if (Regex("\\b(val|var)\\s+[A-Za-z_][A-Za-z0-9_]*\\s*[:=]").containsMatchIn(trimmed)) add(BuiltinFileType.KOTLIN, 2)
        if ("companion object" in trimmed || "when (" in trimmed) add(BuiltinFileType.KOTLIN, 3)

        // Java
        if (Regex("\\b(public|private|protected)\\s+(class|interface|enum)\\s+[A-Za-z_]").containsMatchIn(trimmed)) add(BuiltinFileType.JAVA, 3)
        if (Regex("^import\\s+java\\.", RegexOption.MULTILINE).containsMatchIn(trimmed)) add(BuiltinFileType.JAVA, 4)
        if ("System.out.println" in trimmed || "public static void main(" in trimmed) add(BuiltinFileType.JAVA, 5)

        // Rust
        if (Regex("\\bfn\\s+[a-zA-Z_][a-zA-Z0-9_]*\\s*\\(").containsMatchIn(trimmed)) add(BuiltinFileType.RUST, 3)
        if ("let mut " in trimmed || "println!(" in trimmed || "pub struct " in trimmed || "impl " in trimmed) add(BuiltinFileType.RUST, 4)

        // Go
        if (Regex("^package\\s+[a-z_][a-z0-9_]*\\s*$", RegexOption.MULTILINE).containsMatchIn(trimmed)) add(BuiltinFileType.GO, 3)
        if (Regex("\\bfunc\\s+(\\([^)]*\\)\\s*)?[A-Za-z_][A-Za-z0-9_]*\\s*\\(").containsMatchIn(trimmed)) add(BuiltinFileType.GO, 4)
        if (":=" in trimmed || "fmt.Print" in trimmed) add(BuiltinFileType.GO, 3)

        // TypeScript & JavaScript
        if (Regex(":\\s*(string|number|boolean|unknown|never|any|void)\\b").containsMatchIn(trimmed) &&
            ("interface " in trimmed || "export " in trimmed || "type " in trimmed || "const " in trimmed)
        ) {
            add(BuiltinFileType.TYPESCRIPT, 5)
        }
        if (Regex("\\b(const|let|var)\\s+[A-Za-z_$][A-Za-z0-9_$]*\\s*=").containsMatchIn(trimmed)) add(BuiltinFileType.JAVASCRIPT, 2)
        if (Regex("\\bfunction\\s+[A-Za-z_$]|=>\\s*\\{").containsMatchIn(trimmed)) add(BuiltinFileType.JAVASCRIPT, 3)
        if ("console.log(" in trimmed || "module.exports" in trimmed || "document.getElement" in trimmed) add(BuiltinFileType.JAVASCRIPT, 4)

        // Python
        if (Regex("^def\\s+[a-zA-Z_][a-zA-Z0-9_]*\\s*\\(.*\\)\\s*:", RegexOption.MULTILINE).containsMatchIn(trimmed)) add(BuiltinFileType.PYTHON, 5)
        if (Regex("^(from\\s+[\\w.]+\\s+import|import\\s+[\\w.]+)", RegexOption.MULTILINE).containsMatchIn(trimmed)) add(BuiltinFileType.PYTHON, 3)
        if ("if __name__ == \"__main__\":" in trimmed || "elif " in trimmed) add(BuiltinFileType.PYTHON, 4)

        // C / C++
        if (Regex("^#include\\s*[<\"][^>\"]+[>\"]", RegexOption.MULTILINE).containsMatchIn(trimmed)) {
            if ("iostream" in trimmed || "std::" in trimmed || "namespace " in trimmed || "template<" in trimmed || "template <" in trimmed) {
                add(BuiltinFileType.CPP, 6)
            } else {
                add(BuiltinFileType.C, 5)
            }
        }
        if ("int main(" in trimmed && "printf(" in trimmed) add(BuiltinFileType.C, 4)

        // C#
        if (Regex("^using\\s+System(\\.\\w+)*;", RegexOption.MULTILINE).containsMatchIn(trimmed)) add(BuiltinFileType.CSHARP, 5)
        if ("Console.WriteLine" in trimmed) add(BuiltinFileType.CSHARP, 4)

        // SQL
        val upper = trimmed.uppercase()
        if (Regex("\\bSELECT\\b[\\s\\S]+\\bFROM\\b").containsMatchIn(upper) ||
            Regex("\\bCREATE\\s+(OR\\s+REPLACE\\s+)?(TABLE|VIEW|INDEX)\\b").containsMatchIn(upper) ||
            Regex("\\bINSERT\\s+INTO\\b|\\bUPDATE\\s+\\w+\\s+SET\\b|\\bDELETE\\s+FROM\\b").containsMatchIn(upper)
        ) {
            add(BuiltinFileType.SQL, 6)
        }

        // CSS / SCSS / LESS
        if (Regex("[#.a-zA-Z][\\w\\s.,#>:()-]*\\{[^}]*[a-z-]+\\s*:\\s*[^;}]+;").containsMatchIn(trimmed)) {
            when {
                Regex("\\$[a-zA-Z_-]+\\s*:").containsMatchIn(trimmed) || "@mixin " in trimmed -> add(BuiltinFileType.SCSS, 5)
                Regex("@[a-zA-Z_-]+\\s*:").containsMatchIn(trimmed) -> add(BuiltinFileType.LESS, 5)
                else -> add(BuiltinFileType.CSS, 5)
            }
        }

        // Shell scripts
        if (Regex("\\bif\\s+\\[.*\\]\\s*;\\s*then\\b|\\bfi\\b|\\bexport\\s+[A-Za-z_][A-Za-z0-9_]*=").containsMatchIn(trimmed)) {
            add(BuiltinFileType.SHELL, 4)
        }

        // Markdown
        if (Regex("^#{1,6}\\s+\\S+", RegexOption.MULTILINE).containsMatchIn(trimmed) &&
            (Regex("\\[[^\\]]+\\]\\([^)]+\\)").containsMatchIn(trimmed) || "```" in trimmed)
        ) {
            add(BuiltinFileType.MARKDOWN, 4)
        }

        // YAML / TOML / INI (only when code syntax didn't dominate)
        if (scores.isEmpty()) {
            val sectionHeader = Regex("^\\[[A-Za-z0-9_.-]+\\]\\s*$", RegexOption.MULTILINE).containsMatchIn(trimmed)
            val tomlAssign = Regex("^[A-Za-z0-9_-]+\\s*=\\s*(\".*\"|\\[.*\\]|true|false|[0-9]+)\\s*$", RegexOption.MULTILINE).countMatches(trimmed)
            val iniAssign = Regex("^[A-Za-z0-9_.-]+\\s*=\\s*[^\\n]+$", RegexOption.MULTILINE).countMatches(trimmed)
            val yamlPairs = Regex("^[A-Za-z0-9_.-]+:\\s+[^\\n]+$", RegexOption.MULTILINE).countMatches(trimmed)

            when {
                sectionHeader && tomlAssign >= 2 -> return BuiltinFileType.TOML
                sectionHeader && iniAssign >= 2 -> return BuiltinFileType.INI
                yamlPairs >= 2 && '{' !in trimmed && ';' !in trimmed -> return BuiltinFileType.YAML
            }
        }

        val best = scores.maxByOrNull { it.value }
        return if (best != null && best.value >= 4) best.key else null
    }

    private fun looksLikeJson(trimmed: String): Boolean {
        if ((trimmed.startsWith("{") && trimmed.endsWith("}")) ||
            (trimmed.startsWith("[") && trimmed.endsWith("]"))
        ) {
            return Regex("\"(?:\\\\.|[^\"\\\\])*\"\\s*:").containsMatchIn(trimmed) ||
                Regex("^\\[\\s*(\\{|\\\"|-?[0-9]|true|false|null|\\])").containsMatchIn(trimmed)
        }
        // JSONL: first two non-empty lines look like JSON objects.
        val firstTwo = trimmed.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(2).toList()
        return firstTwo.size == 2 && firstTwo.all { it.startsWith("{") && it.endsWith("}") && "\":" in it }
    }

    private fun Regex.countMatches(text: String): Int = findAll(text).count()

    fun fromMagikaLabel(label: String?): BuiltinFileType {
        return when (label?.lowercase()) {
            "json", "jsonl", "jsonc" -> BuiltinFileType.JSON
            "javascript", "js" -> BuiltinFileType.JAVASCRIPT
            "jsx" -> BuiltinFileType.JSX
            "typescript", "ts" -> BuiltinFileType.TYPESCRIPT
            "tsx" -> BuiltinFileType.TSX
            "html" -> BuiltinFileType.HTML
            "css" -> BuiltinFileType.CSS
            "scss" -> BuiltinFileType.SCSS
            "xml", "svg", "plist" -> BuiltinFileType.XML
            "yaml" -> BuiltinFileType.YAML
            "toml" -> BuiltinFileType.TOML
            "ini" -> BuiltinFileType.INI
            "kotlin" -> BuiltinFileType.KOTLIN
            "java" -> BuiltinFileType.JAVA
            "python" -> BuiltinFileType.PYTHON
            "c" -> BuiltinFileType.C
            "cpp" -> BuiltinFileType.CPP
            "cs", "csharp" -> BuiltinFileType.CSHARP
            "rust" -> BuiltinFileType.RUST
            "go" -> BuiltinFileType.GO
            "php" -> BuiltinFileType.PHP
            "ruby" -> BuiltinFileType.RUBY
            "swift" -> BuiltinFileType.SWIFT
            "dart" -> BuiltinFileType.DART
            "lua" -> BuiltinFileType.LUA
            "shell", "sh", "bash", "makefile", "dockerfile" -> BuiltinFileType.SHELL
            "batch" -> BuiltinFileType.WINDOWS_SHELL
            "powershell" -> BuiltinFileType.POWERSHELL
            "sql" -> BuiltinFileType.SQL
            "groovy" -> BuiltinFileType.GROOVY
            "zig" -> BuiltinFileType.ZIG
            "nim" -> BuiltinFileType.NIM
            "pascal" -> BuiltinFileType.PASCAL
            "lisp" -> BuiltinFileType.LISP
            "asm", "assembly" -> BuiltinFileType.ASSEMBLY
            "cmake" -> BuiltinFileType.CMAKE
            "r" -> BuiltinFileType.R
            "nix" -> BuiltinFileType.NIX
            "latex", "tex" -> BuiltinFileType.LATEX
            "markdown" -> BuiltinFileType.MARKDOWN
            "diff", "patch" -> BuiltinFileType.DIFF
            else -> FileTypeManager.fromExtension(label.orEmpty()) as? BuiltinFileType
                ?: BuiltinFileType.UNKNOWN
        }
    }
}
