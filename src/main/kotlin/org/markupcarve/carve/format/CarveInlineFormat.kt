package org.markupcarve.carve.format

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

/** Source before and after one candidate edit. It is valid when both parse alike, apart from [node] wrappers. */
data class FormatTrial(val before: String, val after: String, val node: String)

/**
 * Computes the edits that toggle an inline style, without touching an editor. It proposes candidates in order of
 * preference and leaves the syntax rules to the engine, which picks the first candidate that changes nothing else.
 *
 * @param pick for each list of trials, the index of the first valid one, or null
 */
class CarveInlineFormat(private val pick: (List<List<FormatTrial>>) -> List<Int?>) {

    /** Replace [length] characters at [offset] with [text]. */
    data class Edit(val offset: Int, val length: Int, val text: String)

    /**
     * @param content a range the trial replaces with a word, because it is empty or the edit makes it literal
     * @param tried the edits as the trial makes them
     */
    private class Candidate(val edits: List<Edit>, val content: TextRange? = null, val tried: List<Edit> = edits)

    /** Edits in document order; empty when the style cannot apply to any range. An empty range means a caret. */
    fun toggle(text: String, ranges: List<TextRange>, style: InlineStyle): List<Edit> {
        val targets = targets(text, ranges)
        if (targets.isEmpty()) return emptyList()
        val removals = choose(text, targets.map { removals(text, it, style) }, style.node)
        if (removals.all { it != null }) return merge(removals)
        val open = targets.filterIndexed { index, _ -> removals[index] == null }
        return merge(choose(text, open.map { additions(text, it, style) }, style.node))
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
            )
        } ?: return null
        return choose(text, listOf(candidates), "link").single()?.edits?.single()
    }

    private fun merge(candidates: List<Candidate?>): List<Edit> =
        candidates.filterNotNull().map { it.edits }.distinct().flatten().sortedBy { it.offset }

    private fun choose(text: String, groups: List<List<Candidate>>, node: String): List<Candidate?> {
        val picks = pick(groups.map { group -> group.map { trial(text, it, node) } })
        return groups.mapIndexed { index, group -> picks[index]?.let(group::get) }
    }

    private fun balanced(url: String): Boolean {
        var depth = 0
        for (char in url) {
            if (char == '(') depth++
            if (char == ')' && --depth < 0) return false
        }
        return depth == 0
    }

    private fun trial(text: String, candidate: Candidate, node: String): FormatTrial {
        val edits = candidate.tried
        val block = block(text, edits.first().offset, edits.last().let { it.offset + it.length })
        val word = candidate.content?.let { Edit(it.startOffset, it.length, "x") }
        return FormatTrial(apply(text, block, listOfNotNull(word)), apply(text, block, edits.dropLast(1) + listOfNotNull(word) + edits.last()), node)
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

    /** The blank-line-delimited lines around the edit. */
    private fun block(text: String, start: Int, end: Int): TextRange {
        val from = BLANK_LINES.findAll(text.substring(0, start)).lastOrNull()?.let { it.range.last + 1 } ?: 0
        val to = BLANK_LINES.find(text, end)?.range?.first ?: text.length
        return TextRange(from, maxOf(to, end))
    }

    /** One group per line of a selection: the trimmed text, then the text without its block markers. */
    private fun targets(text: String, ranges: List<TextRange>): List<List<TextRange>> {
        val verbatim = CarveMarkerScanner.verbatimRanges(text)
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
            val content = lineStart + (BLOCK_PREFIX.find(text.substring(lineStart, lineEnd))?.value?.length ?: 0)
            val group = listOf(range.startOffset, maxOf(range.startOffset, content))
                .mapNotNull { trim(text, maxOf(it, lineStart), minOf(range.endOffset, lineEnd)) }
                .distinct()
            if (group.isNotEmpty()) result += group
            lineStart = lineEnd + 1
        }
        return result
    }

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
        val inner = spans(text, range, style).filter { range.contains(it.outer) }.flatMap { it.removal(style).edits }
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
        val BLANK_LINES = Regex("""\n[ \t]*\n""")
        val BACKTICKS = Regex("`+")
        val URL = Regex("""(?:https?://|mailto:)[^\s<>]+""")
        val BLOCK_PREFIX = Regex(
            """^[ \t]*(?:(?:>|\+|\||\|=|\^|::?|={1,6}|#{1,6}|\[[^\]\s]?.?]|(?:[-*]|(?:\d+|[A-Za-z]|[ivxlcdmIVXLCDM]+)[.)])(?:\{[^}\n]*})?)[ \t]+)*""",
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
