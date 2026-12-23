package org.markupcarve.carve.format

import com.intellij.openapi.util.TextRange
import org.markupcarve.carve.highlight.CarveMarkerScanner

enum class InlineStyle(val marker: String, val bare: Boolean) {
    BOLD("*", true),
    ITALIC("/", true),
    UNDERLINE("_", false),
    STRIKE("~", false),
    HIGHLIGHT("=", false),
    CODE("`", true),
}

/** Computes the edits that toggle an inline style, without touching an editor. */
object CarveInlineFormat {

    /** Replace [length] characters at [offset] with [text]. */
    data class Edit(val offset: Int, val length: Int, val text: String)

    private data class Span(val outer: TextRange, val inner: TextRange)

    private val BLOCK_PREFIX =
        Regex("""^[ \t]*(?:(?:>|[-*]|\d+[.)]|[A-Za-z][.)]|={1,6}|#{1,6}|\[[ xX]]|\^|:)[ \t]+)*""")

    /** Lines whose text is syntax, not prose. */
    private val STRUCTURAL_LINE =
        Regex("""^[ \t]*(?:>[ \t]*)*(?::::.*|\{[#.%A-Za-z][^}]*}[ \t]*|\*{3,}[ \t]*|\[[^]]+]:.*|%%.*|\{\{.*|`{3,}.*|~{3,}.*)$""")
    private val CODE_SPAN = Regex("""(?<!`)(`+)(?!`)(.+?)(?<!`)\1(?!`)""")
    private val LINK_TARGET = Regex("""(?<=])\([^()\n]*(?:\([^()\n]*\)[^()\n]*)*\)|<[^<>\s]+>|\b[a-z][a-z0-9+.-]*://\S+""")
    private val ATTRIBUTES = Regex("""\{[#.%][^{}\n]*}""")

    /** Edits in document order; empty when the style cannot apply to any range. An empty range means a caret. */
    fun toggle(text: String, ranges: List<TextRange>, style: InlineStyle): List<Edit> {
        val verbatim = CarveMarkerScanner.verbatimRanges(text)
        val targets = ranges.flatMap { segments(text, it) }
            .filter { target -> verbatim.none { it.first < maxOf(target.endOffset, target.startOffset + 1) && target.startOffset <= it.last } }
            .distinct()
        val spans = targets.map { enclosing(text, it, style) }
        if (targets.isNotEmpty() && spans.all { it != null }) {
            return spans.filterNotNull().distinct().flatMap { span ->
                listOf(
                    Edit(span.outer.startOffset, span.inner.startOffset - span.outer.startOffset, ""),
                    Edit(span.inner.endOffset, span.outer.endOffset - span.inner.endOffset, ""),
                )
            }.sortedBy { it.offset }
        }
        return targets.filterIndexed { index, _ -> spans[index] == null }
            .flatMap { wrap(text, it, style) }
            .sortedBy { it.offset }
    }

    /** The one trimmed, single-line range a link can wrap, or null. */
    fun linkTarget(text: String, range: TextRange): TextRange? {
        val target = segments(text, range).singleOrNull() ?: return null
        val inside = CarveMarkerScanner.verbatimRanges(text).any { target.startOffset in it }
        return target.takeUnless { inside || cutsOpaque(text, it) || !balanced(it.substring(text)) }
    }

    private fun balanced(label: String): Boolean {
        var depth = 0
        for (char in label) {
            if (char == '[') depth++
            if (char == ']' && --depth < 0) return false
        }
        return depth == 0 && !endsEscaped(label)
    }

    /** One range per line, without block markers and surrounding blanks; a caret grows to its word. */
    private fun segments(text: String, range: TextRange): List<TextRange> {
        if (range.isEmpty) {
            var start = range.startOffset
            var end = start
            while (start > 0 && text[start - 1].isLetterOrDigit()) start--
            while (end < text.length && text[end].isLetterOrDigit()) end++
            val lineStart = text.lastIndexOf('\n', start - 1) + 1
            val lineEnd = text.indexOf('\n', end).let { if (it < 0) text.length else it }
            if (STRUCTURAL_LINE.matches(text.substring(lineStart, lineEnd))) return emptyList()
            return listOf(TextRange(start, end))
        }
        val result = ArrayList<TextRange>()
        var lineStart = text.lastIndexOf('\n', range.startOffset - 1) + 1
        while (lineStart < range.endOffset) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            val line = text.substring(lineStart, lineEnd)
            if (!STRUCTURAL_LINE.matches(line)) {
                val content = lineStart + (BLOCK_PREFIX.find(line)?.value?.length ?: 0)
                var start = maxOf(range.startOffset, content)
                var end = minOf(range.endOffset, lineEnd)
                while (start < end && text[start].isWhitespace()) start++
                while (start < end && text[end - 1].isWhitespace()) end--
                val crossesCells = line.trimStart().startsWith("|") && start < end && '|' in text.substring(start, end)
                if (start < end && !crossesCells) result += TextRange(start, end)
            }
            lineStart = lineEnd + 1
        }
        return result
    }

    private fun wrap(text: String, target: TextRange, style: InlineStyle): List<Edit> {
        if (cutsOpaque(text, target)) return emptyList()
        val content = target.substring(text)
        val (open, close) = delimiters(text, target, content, style) ?: return emptyList()
        return listOf(Edit(target.startOffset, 0, open), Edit(target.endOffset, 0, close))
    }

    private fun delimiters(text: String, target: TextRange, content: String, style: InlineStyle): Pair<String, String>? {
        val marker = style.marker
        if (style == InlineStyle.CODE) {
            val longest = Regex("`+").findAll(content).maxOfOrNull { it.value.length } ?: 0
            val fence = "`".repeat(longest + 1)
            // The engine drops a space only where it separates the fence from a backtick.
            val before = if (content.startsWith("`")) " " else ""
            val after = if (content.endsWith("`")) " " else ""
            return fence + before to after + fence
        }
        if (endsEscaped(content) || "$marker}" in content || "{$marker" in content) return null
        // Bare markers need a non-word neighbor on both sides and no marker inside.
        val bare = style.bare && marker !in content &&
            boundary(text.getOrNull(target.startOffset - 1)) && boundary(text.getOrNull(target.endOffset))
        return if (bare) marker to marker else "{$marker" to "$marker}"
    }

    private fun boundary(char: Char?) = char == null || char.isWhitespace() || char in "()[].,;:!?\"'"

    private fun endsEscaped(content: String) = content.takeLastWhile { it == '\\' }.length % 2 == 1

    /** Whether an edge of [target] falls inside code, a link target or an attribute block. */
    private fun cutsOpaque(text: String, target: TextRange): Boolean {
        val (line, base) = lineAt(text, target.startOffset)
        return listOf(CODE_SPAN, LINK_TARGET, ATTRIBUTES).any { pattern ->
            pattern.findAll(line).any { match ->
                val start = base + match.range.first
                val end = base + match.range.last + 1
                target.startOffset in (start + 1) until end || target.endOffset in (start + 1) until end
            }
        }
    }

    /** The styled span that [target] equals, contains exactly, or lies in. */
    private fun enclosing(text: String, target: TextRange, style: InlineStyle): Span? {
        val (line, base) = lineAt(text, target.startOffset)
        val opaque = if (style == InlineStyle.CODE) emptyList()
        else listOf(CODE_SPAN, LINK_TARGET).flatMap { it.findAll(line).map { match -> match.range }.toList() }
        return patterns(style).asSequence()
            .flatMap { it.findAll(line) }
            .filter { match -> opaque.none { match.range.first in it || match.range.last in it } }
            .map { match ->
                val inner = requireNotNull(match.groups["inner"]).range
                Span(
                    TextRange(base + match.range.first, base + match.range.last + 1),
                    TextRange(base + inner.first, base + inner.last + 1),
                )
            }
            .firstOrNull { it.outer.contains(target) }
    }

    private fun patterns(style: InlineStyle): List<Regex> {
        if (style == InlineStyle.CODE) {
            return listOf(Regex("""(?<!`)(?<fence>`+)(?!`)(?: (?=`))?(?<inner>.+?)(?:(?<=`) )?(?<!`)\k<fence>(?!`)"""))
        }
        val marker = Regex.escape(style.marker)
        val braced = Regex("""(?<!\\)\{$marker(?<inner>.+?)$marker}""")
        if (!style.bare) return listOf(braced)
        return listOf(
            braced,
            Regex("""(?<![\p{L}\p{N}\\{$marker])$marker(?!\s)(?<inner>[^$marker]+)(?<![\s\\])$marker(?![\p{L}\p{N}}$marker])"""),
        )
    }

    private fun lineAt(text: String, offset: Int): Pair<String, Int> {
        val start = text.lastIndexOf('\n', offset - 1) + 1
        val end = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
        return text.substring(start, end) to start
    }
}
