package com.techflyers.compose.file.explorer

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A translation whose format placeholders differ from English crashes String.format at runtime (see #119). */
class TranslationPlaceholderTest {

    private val stringRegex = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
    private val placeholderRegex = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[sdfxc]""")

    private fun load(file: File): Map<String, String> =
        stringRegex.findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private fun placeholders(text: String) = placeholderRegex.findAll(text).map { it.value }.sorted().toList()

    @Test
    fun translationsKeepEnglishPlaceholders() {
        val res = File("src/main/res")
        val base = load(File(res, "values/strings.xml"))
        val problems = res.listFiles { f -> f.name.startsWith("values-") }.orEmpty()
            .mapNotNull { dir -> File(dir, "strings.xml").takeIf { it.exists() } }
            .flatMap { file ->
                load(file).mapNotNull { (key, value) ->
                    val english = base[key] ?: return@mapNotNull null
                    if (placeholders(english) != placeholders(value)) "${file.parentFile.name}/$key" else null
                }
            }
        assertTrue("Placeholder mismatch: $problems", problems.isEmpty())
    }
}
