package org.markupcarve.carve.highlight

import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import org.jetbrains.plugins.textmate.language.syntax.highlighting.TextMateSyntaxHighlighterFactory
import org.jetbrains.plugins.textmate.language.syntax.highlighting.TextMateHighlighter
import org.jetbrains.plugins.textmate.language.syntax.lexer.TextMateElementType
import org.jetbrains.plugins.textmate.language.syntax.lexer.TextMateScope

/** Finds highlight bodies and the tokens with a color of their own using the same TextMate lexer as the editor. */
object CarveHighlightScanner {
    private val highlighters = ThreadLocal.withInitial { mutableMapOf<String, SyntaxHighlighter>() }

    data class ScanResult(val highlights: List<TextRange>, val markers: List<CarveMarkerScanner.Span>)

    fun scanWithMarkers(text: String, project: Project?, file: VirtualFile): ScanResult {
        val key = file.extension.orEmpty().lowercase()
        val cache = highlighters.get()
        val highlighter = cache[key] ?: TextMateSyntaxHighlighterFactory().getSyntaxHighlighter(project, file).also {
            // Bundle loading and reloads may temporarily return the plain fallback. Keeping it
            // would disable Carve highlights on this thread until the IDE restarts.
            if (it is TextMateHighlighter) cache[key] = it
        }
        return scanWithMarkers(text, highlighter)
    }

    internal fun scan(text: String, highlighter: SyntaxHighlighter): List<TextRange> =
        scanWithMarkers(text, highlighter).highlights

    internal fun scanWithMarkers(text: String, highlighter: SyntaxHighlighter): ScanResult {
        val ranges = ArrayList<TextRange>()
        val markers = ArrayList<CarveMarkerScanner.Span>()
        val lexer = highlighter.highlightingLexer
        lexer.start(text)
        while (lexer.tokenType != null) {
            ProgressManager.checkCanceled()
            val token = lexer.tokenType
            if (token is TextMateElementType && !token.scope.containsPrefix("comment.")) {
                if (token.scope.contains(HIGHLIGHT_SCOPE) && !token.scope.contains(HIGHLIGHT_DELIMITER_SCOPE)) {
                    ranges += TextRange(lexer.tokenStart, lexer.tokenEnd)
                }
                colorKey(token.scope)?.let { key ->
                    // The grammar's bare-header capture is `|=` as one token. The pipe has
                    // its own marker colour from CarveMarkerScanner; colour only the `=`.
                    val start = lexer.tokenStart + if (key == CarveColors.TABLE_HEADER && text[lexer.tokenStart] == '|') 1 else 0
                    if (start < lexer.tokenEnd) {
                        markers += CarveMarkerScanner.Span(TextRange(start, lexer.tokenEnd), key)
                    }
                }
            }
            lexer.advance()
        }
        return ScanResult(ranges, markers)
    }

    /** The key of the innermost scope. The TextMate theme has no visible color for these. */
    internal fun colorKey(scope: TextMateScope): TextAttributesKey? {
        // An embedded language keeps its own colors.
        val name = scope.scopeName?.toString()?.takeIf { it.endsWith(".carve") } ?: return null
        return KEYS.firstOrNull { (prefix, _) -> "$name.".startsWith("$prefix.") }?.second
    }

    private fun TextMateScope.contains(name: String): Boolean {
        var current: TextMateScope? = this
        while (current != null) {
            if (current.scopeName.toString() == name) return true
            current = current.parent
        }
        return false
    }

    private fun TextMateScope.containsPrefix(prefix: String): Boolean {
        var current: TextMateScope? = this
        while (current != null) {
            if (current.scopeName.toString().startsWith(prefix)) return true
            current = current.parent
        }
        return false
    }

    private val KEYS = listOf(
        "keyword.control.table.header" to CarveColors.TABLE_HEADER,
        "keyword.control.table.alignment" to CarveColors.TABLE_ALIGNMENT,
        "keyword.control.table.rowspan" to CarveColors.TABLE_SPAN,
        "keyword.control.table.colspan" to CarveColors.TABLE_SPAN,
        "keyword.control.table.separator" to CarveColors.TABLE_PIPE,
        "entity.name.section.include" to CarveColors.SNIPPET,
        "entity.name.section" to CarveColors.HEADING_TEXT,
        "markup.underline.link" to CarveColors.LINK_URL,
        "markup.underline.text" to CarveColors.UNDERLINE,
        "markup.raw.inline.content" to CarveColors.INLINE_CODE,
        "markup.other.math.content" to CarveColors.MATH,
        "markup.superscript" to CarveColors.SCRIPT,
        "markup.subscript" to CarveColors.SCRIPT,
        "entity.name.tag.definition.term" to CarveColors.DEFINITION_TERM,
        "entity.other.attribute-name" to CarveColors.ATTRIBUTE,
        "punctuation.definition.attributes" to CarveColors.ATTRIBUTE,
        "punctuation.separator.key-value" to CarveColors.ATTRIBUTE,
        "entity.name.type" to CarveColors.BLOCK_NAME,
        "entity.name.label" to CarveColors.BLOCK_NAME,
        "entity.name.function.extension" to CarveColors.BLOCK_NAME,
        "entity.name.citation" to CarveColors.REFERENCE,
        "entity.name.reference" to CarveColors.REFERENCE,
        "entity.name.abbreviation" to CarveColors.REFERENCE,
        "variable.parameter.footnote" to CarveColors.REFERENCE,
        "variable.parameter.citation" to CarveColors.REFERENCE,
        "variable.parameter.mention" to CarveColors.MENTION,
        "variable.parameter.tag" to CarveColors.MENTION,
        "punctuation.definition.tag" to CarveColors.MENTION,
        "punctuation.separator.carve" to CarveColors.SNIPPET,
        "variable.parameter.include" to CarveColors.SNIPPET,
        "punctuation.definition.snippet" to CarveColors.SNIPPET,
        "variable.other.snippet" to CarveColors.SNIPPET,
    )
    private const val HIGHLIGHT_SCOPE = "markup.changed.carve"
    private const val HIGHLIGHT_DELIMITER_SCOPE = "keyword.control.highlight.carve"
}
