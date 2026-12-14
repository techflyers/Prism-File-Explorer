package com.techflyers.compose.file.explorer.screen.textEditor.language

import android.os.Bundle
import com.techflyers.compose.file.explorer.App.Companion.globalClass
import com.techflyers.compose.file.explorer.screen.textEditor.keyword.KeywordManager
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.BraceCodePrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.JsonPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.MarkupPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.SqlPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.formatter.StylesheetPrettyPrinter
import com.techflyers.compose.file.explorer.screen.textEditor.snippet.SnippetManager
import io.github.rosemoe.sora.lang.completion.CompletionHelper
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.format.Formatter
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference
import org.eclipse.tm4e.core.grammar.IGrammar
import org.eclipse.tm4e.languageconfiguration.internal.model.LanguageConfiguration

class PrismTextMateLanguage(
    grammar: IGrammar,
    languageConfiguration: LanguageConfiguration?,
    grammarRegistry: GrammarRegistry = GrammarRegistry.getInstance(),
    themeRegistry: ThemeRegistry = ThemeRegistry.getInstance(),
    collectIdentifiers: Boolean = true,
    val scopeName: String = grammar.scopeName,
) : TextMateLanguage(grammar, languageConfiguration, grammarRegistry, themeRegistry, collectIdentifiers) {

    private val jsonFormatter by lazy { JsonPrettyPrinter() }
    private val xmlFormatter by lazy { MarkupPrettyPrinter(isHtmlMode = false) }
    private val htmlFormatter by lazy { MarkupPrettyPrinter(isHtmlMode = true) }
    private val stylesheetFormatter by lazy { StylesheetPrettyPrinter() }
    private val braceCodeFormatter by lazy { BraceCodePrettyPrinter() }
    private val sqlFormatter by lazy { SqlPrettyPrinter() }

    init {
        val keywords = KeywordManager.getKeywordsSync(scopeName)
        if (!keywords.isNullOrEmpty()) {
            setCompleterKeywords(keywords.toTypedArray())
        }
    }

    override fun requireAutoComplete(
        content: ContentReference,
        position: CharPosition,
        publisher: CompletionPublisher,
        extraArguments: Bundle
    ) {
        if (!globalClass.preferencesManager.codeCompletion) return

        super.requireAutoComplete(content, position, publisher, extraArguments)

        if (globalClass.preferencesManager.snippetSuggestions) {
            val prefix = CompletionHelper.computePrefix(content, position) { c ->
                Character.isJavaIdentifierPart(c) || c == '-' || c == '$' || c == '@'
            }
            if (!prefix.isNullOrEmpty()) {
                val snippets = SnippetManager.getSnippetsForScope(scopeName, prefix)
                for (item in snippets) {
                    publisher.addItem(item)
                }
            }
        }
    }

    override fun getFormatter(): Formatter {
        return when (scopeName) {
            "source.json" -> jsonFormatter
            "text.xml" -> xmlFormatter
            "text.html.basic", "text.html.htmx", "text.html.php" -> htmlFormatter
            "source.css", "source.css.scss", "source.css.less" -> stylesheetFormatter
            "source.sql" -> sqlFormatter
            "source.java", "source.kotlin",
            "source.js", "source.js.jsx", "source.ts", "source.tsx",
            "source.c", "source.cpp", "source.cs", "source.rust",
            "source.go", "source.dart", "source.swift", "source.php",
            "source.groovy" -> braceCodeFormatter
            else -> super.getFormatter()
        }
    }

    companion object {
        fun create(
            scopeName: String,
            grammarRegistry: GrammarRegistry = GrammarRegistry.getInstance(),
            themeRegistry: ThemeRegistry = ThemeRegistry.getInstance(),
            collectIdentifiers: Boolean = true,
        ): PrismTextMateLanguage? {
            val grammar = grammarRegistry.findGrammar(scopeName) ?: return null
            val languageConfiguration = grammarRegistry.findLanguageConfiguration(grammar.scopeName)
            return PrismTextMateLanguage(
                grammar = grammar,
                languageConfiguration = languageConfiguration,
                grammarRegistry = grammarRegistry,
                themeRegistry = themeRegistry,
                collectIdentifiers = collectIdentifiers,
                scopeName = scopeName
            )
        }
    }
}
