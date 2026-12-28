package org.markupcarve.carve.format

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.TextRange
import org.markupcarve.carve.CarveConverter
import org.markupcarve.carve.highlight.CarveMarkerScanner

/** @param node the engine's node type */
enum class InlineStyle(val marker: String, val bare: Boolean, val node: String) {
    BOLD("*", true, "strong"),
    ITALIC("/", true, "emphasis"),
    UNDERLINE("_", false, "underline"),
    STRIKE("~", false, "strike"),
    HIGHLIGHT("=", false, "highlight"),
    CODE("`", true, "code"),
}

/** What the engine's parser says about a source. */
interface FormatCheck {
    /** Whether the sources differ, and only in which content [node] nodes wrap. */
    fun onlyChanges(before: String, after: String, node: String): Boolean

    /** Whether the range is inline content that cuts through no markup and no bare URL. */
    fun isInline(source: String, start: Int, end: Int): Boolean

    /** Whether the range is exactly one code span. */
    fun isCode(source: String, start: Int, end: Int): Boolean
}

/**
 * Computes the edits that toggle an inline style, without touching an editor. It proposes candidates in order of
 * preference and leaves the syntax rules to the engine: the first candidate that changes nothing else wins.
 */
class CarveInlineFormat(private val check: FormatCheck) {

    /** Replace [length] characters at [offset] with [text]. */
    data class Edit(val offset: Int, val length: Int, val text: String)

    /**
     * @param content a range the trial replaces with a word, because it is empty or the edit makes it literal
     * @param tried the edits as the trial makes them
     * @param inline a range that must be inline content, asked separately because [content] hides it
     * @param code a range that must be one code span, for the same reason
     */
    private class Candidate(
        val edits: List<Edit>,
        val content: TextRange? = null,
        val tried: List<Edit> = edits,
        val inline: TextRange? = null,
        val code: TextRange? = null,
    )

    /** Edits in document order; empty when the style cannot apply to any range. An empty range means a caret. */
    fun toggle(text: String, ranges: List<TextRange>, style: InlineStyle): List<Edit> {
        context = contextFor(ranges.sumOf { range -> 1 + range.substring(text).count { it == '\n' } })
        val targets = targets(text, ranges)
        if (targets.isEmpty()) return emptyList()
        context = contextFor(targets.size)
        val removals = targets.map { choose(text, removals(text, it, style), style.node) }
        val additions = targets.filterIndexed { index, _ -> removals[index] == null }
            .mapNotNull { choose(text, additions(text, it, style), style.node) }
        // Lines that take no style, such as comments, have no say in the direction.
        val chosen = additions.ifEmpty { removals.filterNotNull() }
        val edits = merge(chosen)
        // The narrow windows can miss a span that starts further up, so the whole change gets one more look.
        if (context == CONTEXT_LINES || edits.isEmpty()) return edits
        val whole = TextRange(0, text.length)
        val contents = chosen.mapNotNull { it.content }
        if (contents.isNotEmpty()) return edits
        return edits.takeIf { check.onlyChanges(text, apply(text, whole, it), style.node) }.orEmpty()
    }

    /** The edit that turns the one line in [range] into a link, or null where a link cannot stand. */
    fun link(text: String, range: TextRange): Edit? {
        val targets = targets(text, listOf(range))
        val candidates = targets.singleOrNull()?.map { target ->
            val label = target.substring(text)
            val url = URL.matches(label) && balanced(label)
            Candidate(
                listOf(Edit(target.startOffset, target.length, if (url) "[]($label)" else "[$label]()")),
                target.takeIf { url || it.isEmpty },
                listOf(Edit(target.startOffset, 0, "["), Edit(target.endOffset, 0, "](${CarveConverter.NEW_LINK})")),
                target.takeIf { url },
            )
        } ?: return null
        return choose(text, candidates, "link")?.edits?.single()
    }

    private fun merge(candidates: List<Candidate>): List<Edit> =
        candidates.map { it.edits }.distinct().flatten().sortedBy { it.offset }

    private fun choose(text: String, candidates: List<Candidate>, node: String): Candidate? = candidates.firstOrNull {
        ProgressManager.checkCanceled()
        ask(text, it.inline, check::isInline) && ask(text, it.code, check::isCode) && passes(text, it, node)
    }

    private fun ask(text: String, range: TextRange?, question: (String, Int, Int) -> Boolean): Boolean {
        if (range == null) return true
        val block = block(text, range.startOffset, range.endOffset)
        return question(block.substring(text), range.startOffset - block.startOffset, range.endOffset - block.startOffset)
    }

    private fun balanced(url: String): Boolean {
        var depth = 0
        for (char in url) {
            if (char == '(') depth++
            if (char == ')' && --depth < 0) return false
        }
        return depth == 0
    }

    private fun passes(text: String, candidate: Candidate, node: String): Boolean {
        val edits = candidate.tried
        val block = block(text, edits.first().offset, edits.last().let { it.offset + it.length })
        val word = candidate.content?.let { Edit(it.startOffset, it.length, "x") }
        val after = apply(text, block, edits.dropLast(1) + listOfNotNull(word) + edits.last())
        return check.onlyChanges(apply(text, block, listOfNotNull(word)), after, node)
    }

    /** [edits] are in document order; those at one offset apply in list order. */
    private fun apply(text: String, block: TextRange, edits: List<Edit>): String {
        val result = StringBuilder()
        var from = block.startOffset
        for (edit in edits) {
            result.append(text, from, edit.offset).append(edit.text)
            from = edit.offset + edit.length
        }
        return result.append(text, from, block.endOffset).toString()
    }

    private var verbatim = emptyList<IntRange>()

    private fun isVerbatim(offset: Int) = verbatim.any { offset in it }

    /** Lines of the paragraph that a trial sees on each side; fewer when many lines each need trials. */
    private var context = CONTEXT_LINES

    private fun contextFor(lines: Int) = (CONTEXT_LINES / lines).coerceAtLeast(MIN_CONTEXT_LINES)

    /** The paragraph around the edit, cut to [context] lines on each side and at code blocks. */
    private fun block(text: String, start: Int, end: Int): TextRange {
        var from = text.lastIndexOf('\n', start - 1) + 1
        repeat(context) {
            if (from == 0) return@repeat
            val previous = text.lastIndexOf('\n', from - 2) + 1
            if (text.substring(previous, from).isNotBlank() && !isVerbatim(previous)) from = previous else return@repeat
        }
        var to = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        repeat(context) {
            if (to == text.length) return@repeat
            val next = text.indexOf('\n', to + 1).let { if (it < 0) text.length else it }
            if (text.substring(to, next).isNotBlank() && !isVerbatim(to + 1)) to = next else return@repeat
        }
        return TextRange(from, to)
    }

    /** One group per line of a selection: the trimmed text, then the text without its block markers. */
    private fun targets(text: String, ranges: List<TextRange>): List<List<TextRange>> {
        verbatim = CarveMarkerScanner.verbatimRanges(text)
        return ranges.flatMap { if (it.isEmpty) listOf(listOf(word(text, it.startOffset))) else lines(text, it) }
            .filter { group ->
                val start = group.first().startOffset
                val end = maxOf(group.first().endOffset, start + 1)
                verbatim.none { it.first < end && start <= it.last }
            }
            .distinct()
    }

    private fun word(text: String, offset: Int): TextRange {
        var start = offset
        var end = offset
        while (start > 0 && text[start - 1].isLetterOrDigit()) start--
        while (end < text.length && text[end].isLetterOrDigit()) end++
        return TextRange(start, end)
    }

    private fun lines(text: String, range: TextRange): List<List<TextRange>> {
        val result = ArrayList<List<TextRange>>()
        var lineStart = text.lastIndexOf('\n', range.startOffset - 1) + 1
        while (lineStart < range.endOffset) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            val line = text.substring(lineStart, lineEnd)
            val starts = (listOf(0) + contentStarts(line))
                .mapNotNull { trim(text, maxOf(range.startOffset, lineStart + it), minOf(range.endOffset, lineEnd)) }
                .distinct()
            // With more than one guess, the first start without a marker behind it is the text; a later one cuts into it.
            val content = if (starts.size > 2) starts.firstOrNull { isText(text, it) } else null
            val group = content?.let { listOf(it) } ?: starts
            if (group.isNotEmpty()) result += group
            lineStart = lineEnd + 1
        }
        return result
    }

    private fun isText(text: String, range: TextRange): Boolean {
        ProgressManager.checkCanceled()
        return ask(text, range, check::isInline)
    }

    /** A bare dot after another marker can be a marker or text, and so can what follows it, so each one adds a start. */
    private fun contentStarts(line: String): List<Int> {
        val starts = arrayListOf(blockPrefix(line, 0))
        while (line.getOrNull(starts.last()) == '.' && starts.size < MAX_CONTENT_STARTS) {
            val dot = BARE_DOT.find(line.substring(starts.last())) ?: break
            starts += starts.last() + dot.value.length
            val next = blockPrefix(line, starts.last())
            if (next != starts.last() && line.getOrNull(starts.last()) != '.') starts += next
        }
        return starts
    }

    private fun blockPrefix(line: String, from: Int): Int =
        from + (BLOCK_PREFIX.find(line.substring(from))?.value?.length ?: 0)

    private fun trim(text: String, from: Int, to: Int): TextRange? {
        var start = from
        var end = to
        while (start < end && text[start].isWhitespace()) start++
        while (start < end && text[end - 1].isWhitespace()) end--
        return if (start < end) TextRange(start, end) else null
    }

    private fun removals(text: String, target: List<TextRange>, style: InlineStyle): List<Candidate> =
        target.flatMap { range ->
            spans(text, range, style).filter { it.outer.contains(range) }.map { it.removal(style) }
        }

    private fun additions(text: String, target: List<TextRange>, style: InlineStyle): List<Candidate> = target.flatMap { range ->
        if (style == InlineStyle.CODE) return@flatMap listOf(code(text, range))
        // Spans of the same style inside the target would nest or close it early.
        val inner = spans(text, range, style).filter { range.contains(it.outer) }.sortedBy { it.outer.startOffset }
            .fold(ArrayList<Span>()) { kept, span ->
                if (kept.isEmpty() || kept.last().outer.endOffset <= span.outer.startOffset) kept += span
                kept
            }
            .flatMap { it.removal(style).edits }
        val content = range.takeIf { it.isEmpty }
        val marker = style.marker
        val forms = listOfNotNull((marker to marker).takeIf { style.bare }, "{$marker" to "$marker}")
        listOf(inner, emptyList()).distinct().flatMap { nested ->
            forms.map { (open, close) ->
                Candidate(listOf(Edit(range.startOffset, 0, open)) + nested + Edit(range.endOffset, 0, close), content)
            }
        }
    }

    private fun code(text: String, range: TextRange): Candidate {
        val content = range.substring(text)
        val fence = "`".repeat((BACKTICKS.findAll(content).maxOfOrNull { it.value.length } ?: 0) + 1)
        // The engine drops a space only where it separates the fence from a backtick.
        val before = if (content.startsWith("`")) " " else ""
        val after = if (content.endsWith("`")) " " else ""
        return Candidate(
            listOf(Edit(range.startOffset, 0, fence + before), Edit(range.endOffset, 0, after + fence)),
            range,
            listOf(Edit(range.startOffset, 0, fence), Edit(range.endOffset, 0, fence)),
            range.takeUnless { it.isEmpty },
        )
    }

    /** @param marker the length of one delimiter; a code span may also have a space next to it */
    private class Span(val outer: TextRange, val inner: TextRange, val marker: Int) {
        fun removal(style: InlineStyle): Candidate {
            val edits = listOf(
                Edit(outer.startOffset, inner.startOffset - outer.startOffset, ""),
                Edit(inner.endOffset, outer.endOffset - inner.endOffset, ""),
            )
            if (style != InlineStyle.CODE) return Candidate(edits)
            return Candidate(
                edits,
                TextRange(outer.startOffset + marker, outer.endOffset - marker),
                listOf(Edit(outer.startOffset, marker, ""), Edit(outer.endOffset - marker, marker, "")),
                code = outer,
            )
        }
    }

    /** What looks like a span of [style] in the block around [range]. */
    private fun spans(text: String, range: TextRange, style: InlineStyle): List<Span> {
        val block = block(text, range.startOffset, range.endOffset)
        val source = block.substring(text)
        return PATTERNS.getValue(style).flatMap { it.findAll(source) }.map { match ->
            val inner = requireNotNull(match.groups["inner"]).range
            Span(
                TextRange(match.range.first, match.range.last + 1).shiftRight(block.startOffset),
                TextRange(inner.first, inner.last + 1).shiftRight(block.startOffset),
                if (style == InlineStyle.CODE) match.value.takeWhile { it == '`' }.length else inner.first - match.range.first,
            )
        }
    }

    private companion object {
        const val CONTEXT_LINES = 120
        const val MIN_CONTEXT_LINES = 3
        const val MAX_CONTENT_STARTS = 6
        val BARE_DOT = Regex("""^\.(?:\{[^}\n]*})?[ \t]+""")
        val BACKTICKS = Regex("`+")
        val URL = Regex("""(?:https?://|mailto:)[^\s<>]+""")
        val BLOCK_PREFIX = Regex(
            // The bare dot only at the start: after another marker [contentStarts] tries it both ways.
            """^[ \t]*(?:\.(?:\{[^}\n]*})?[ \t]+)?(?:(?:>|\+|\||\|=|\^|::?|={1,6}|#{1,6}|\[[^\]\s]?.?]|(?:[-*]|(?:\d+|[A-Za-z]|[ivxlcdmIVXLCDM]+)[.)])(?:\{[^}\n]*})?)[ \t]+)*""",
        )
        val PATTERNS = InlineStyle.entries.associateWith { style ->
            val marker = Regex.escape(style.marker)
            val braced = Regex("""\{$marker(?<inner>(?s:.+?))$marker}""")
            when {
                style == InlineStyle.CODE ->
                    listOf(Regex("""(?<!`)(?<fence>`+)(?!`)(?: (?=`))?(?<inner>(?s:.+?))(?:(?<=`) )?(?<!`)\k<fence>(?!`)"""))
                style.bare -> listOf(braced, Regex("""(?<!\{)$marker(?!\s)(?<inner>[^$marker]+)(?<!\s)$marker(?!})"""))
                else -> listOf(braced)
            }
        }
    }
}
