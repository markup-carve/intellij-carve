package org.markupcarve.carve.highlight

import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.tree.IElementType
import org.jetbrains.plugins.textmate.language.syntax.highlighting.TextMateSyntaxHighlighterFactory
import org.jetbrains.plugins.textmate.language.syntax.highlighting.TextMateHighlighter
import org.jetbrains.plugins.textmate.language.syntax.lexer.TextMateElementType
import org.jetbrains.plugins.textmate.language.syntax.lexer.TextMateScope

/** Finds highlight bodies and the tokens with a color of their own using the same TextMate lexer as the editor. */
object CarveHighlightScanner {
    private val highlighters = ThreadLocal.withInitial { mutableMapOf<String, SyntaxHighlighter>() }

    /** [plain] is text that the editor's own highlighter colors although it is no markup. */
    data class ScanResult(
        val highlights: List<TextRange>,
        val markers: List<CarveMarkerScanner.Span>,
        val plain: List<TextRange> = emptyList(),
    )

    /** [painted] is what the caller colors itself, so none of it is plain text. */
    fun scanWithMarkers(
        text: String, project: Project?, file: VirtualFile, painted: List<CarveMarkerScanner.Span> = emptyList(),
    ): ScanResult {
        val key = file.extension.orEmpty().lowercase()
        val cache = highlighters.get()
        val highlighter = cache[key] ?: TextMateSyntaxHighlighterFactory().getSyntaxHighlighter(project, file).also {
            // Bundle loading and reloads may temporarily return the plain fallback. Keeping it
            // would disable Carve highlights on this thread until the IDE restarts.
            if (it is TextMateHighlighter) cache[key] = it
        }
        return scanWithMarkers(text, highlighter, painted)
    }

    internal fun scan(text: String, highlighter: SyntaxHighlighter): List<TextRange> =
        scanWithMarkers(text, highlighter).highlights

    internal fun scanWithMarkers(
        text: String, highlighter: SyntaxHighlighter, painted: List<CarveMarkerScanner.Span> = emptyList(),
    ): ScanResult {
        val readable = CarveGrammarText.read(text)
        if (!readable.changed) {
            var deep = false
            val plain = lex(text, highlighter, readable.fresh, { deep = true; false }) { _, _, _ -> }
            if (!deep) return plain
        }
        val colors = arrayOfNulls<List<TextAttributesKey>>(text.length)
        // The IDE weighs every rule against every scope each time, and the same few scopes come back all the time.
        val known = HashMap<IElementType, List<TextAttributesKey>>()
        fun keys(token: IElementType?) =
            if (token == null || isDeep(token, COLORLESS_SCOPES)) emptyList() else known.getOrPut(token) { highlighter.getTokenHighlights(token).toList() }
        val result = lex(readable.text, highlighter, readable.fresh, { true }) { start, end, token -> colors.fill(keys(token), start, end) }
        // Markup in a heading keeps its own color.
        val headingText = listOf(CarveColors.HEADING_TEXT)
        for (range in readable.headings) for (at in range.startOffset until range.endOffset) if (colors[at].isNullOrEmpty()) colors[at] = headingText
        val markers = ArrayList(result.markers)
        val plain = ArrayList<TextRange>()
        val colored = BooleanArray(text.length)
        for (span in painted + result.markers + readable.code) colored.fill(true, span.range.startOffset, span.range.endOffset)
        // Attributes between hidden markers keep the color of the editor's own lex.
        fun hidden(at: Int) = readable.text[at] == ' ' && text[at] != ' '
        val own = lex(text, highlighter) { start, end, token ->
            val shown = keys(token)
            var from = start
            while (from < end) {
                val wanted = colors[from].orEmpty()
                var to = from + 1
                while (to < end && colors[to].orEmpty() == wanted && colored[to] == colored[from]) to++
                if (wanted != shown && !colored[from] && !hidden(from)) {
                    if (wanted.isEmpty()) plain += TextRange(from, to)
                    wanted.forEach { markers += CarveMarkerScanner.Span(TextRange(from, to), it) }
                }
                from = to
            }
        }
        markers += own.markers.filter { hidden(it.range.startOffset) && !colored[it.range.startOffset] }
        return ScanResult(result.highlights, markers + readable.code, plain)
    }

    private fun isDeep(token: IElementType?, scopes: Int): Boolean {
        var current: TextMateScope? = (token as? TextMateElementType)?.scope
        repeat(scopes) { current = current?.parent ?: return false }
        return current != null
    }

    /**
     * The IDE's lexer may keep some scopes of a fence behind its closer. They have no color themselves, but they add up,
     * and in more than 100 of them no scope has one. At a line in [fresh] that is in too many, it starts again
     * if [restart] says so, and stops otherwise.
     */
    private fun lex(
        text: String, highlighter: SyntaxHighlighter, fresh: List<Int> = emptyList(), restart: () -> Boolean = { false }, visit: (Int, Int, IElementType?) -> Unit,
    ): ScanResult {
        val ranges = ArrayList<TextRange>()
        val markers = ArrayList<CarveMarkerScanner.Span>()
        val lexer = highlighter.highlightingLexer
        lexer.start(text)
        var next = 0
        while (lexer.tokenType != null) {
            ProgressManager.checkCanceled()
            while (next < fresh.size && fresh[next] < lexer.tokenStart) next++
            if (next < fresh.size && fresh[next] == lexer.tokenStart) {
                next++
                if (isDeep(lexer.tokenType, MAX_SCOPES)) {
                    if (!restart()) break
                    lexer.start(text, lexer.tokenStart, text.length, 0)
                }
            }
            val token = lexer.tokenType
            visit(lexer.tokenStart, lexer.tokenEnd, token)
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

    private fun TextMateScope.contains(name: String): Boolean = anyInner { it == name }

    private fun TextMateScope.containsPrefix(prefix: String): Boolean = anyInner { it.startsWith(prefix) }

    /** Leaves out what is further away, the scopes that earlier fences left. */
    private inline fun TextMateScope.anyInner(matches: (String) -> Boolean): Boolean {
        var current: TextMateScope? = this
        repeat(MAX_SCOPES) {
            if (matches(current?.scopeName.toString())) return true
            current = current?.parent ?: return false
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
    // Leaves room for the scopes of the text itself.
    private const val MAX_SCOPES = 50
    // Comparing thousands of scopes takes long and may overflow the stack, and they have no color.
    private const val COLORLESS_SCOPES = 120
    private const val HIGHLIGHT_SCOPE = "markup.changed.carve"
    private const val HIGHLIGHT_DELIMITER_SCOPE = "keyword.control.highlight.carve"
}
