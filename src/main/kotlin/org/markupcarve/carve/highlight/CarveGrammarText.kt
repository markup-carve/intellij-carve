package org.markupcarve.carve.highlight

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.util.TextRange

/**
 * A copy of a document for the TextMate grammar, which reads one line at a time. Text that only looks like
 * markup across lines is neutralized in it. Offsets stay the same.
 *
 * [code] holds the code spans that run over lines, whose colors the copy cannot give.
 */
internal class CarveGrammarText(val text: String, val code: List<CarveMarkerScanner.Span>) {

    /** One line of inline content: `[start, end)`, and whether it goes on with the content of the line above. */
    data class InlineLine(val start: Int, val end: Int, val continues: Boolean)

    companion object {
        private const val TEXT = '·'
        private const val CODE = 'x'

        /** The copy of [source], or null when the grammar can read it as it stands. */
        fun of(source: String): CarveGrammarText? {
            val builder = Builder(source)
            CarveMarkerScanner.inlineLines(source, builder::add, builder::blank)
            return builder.build()
        }
    }

    private class Builder(private val source: String) {
        private val out = StringBuilder(source)
        private val code = ArrayList<CarveMarkerScanner.Span>()
        private val content = ArrayList<InlineLine>()
        private var changed = false

        fun add(line: InlineLine) {
            if (!line.continues || content.lastOrNull()?.let { nextLine(it.end) == lineStart(line.start) } != true) pairRuns()
            content += line
            if (line.continues) CarveMarkerScanner.markerInText(source.substring(line.start, line.end))
                .forEach { mask(line.start + it, TEXT) }
        }

        /** Hides a marker that is text, or that the scanner colors itself, so the grammar reads what follows it. */
        fun blank(range: TextRange) = (range.startOffset until range.endOffset).forEach { if (source[it] != '\t') mask(it, ' ') }

        fun build(): CarveGrammarText? {
            pairRuns()
            return if (changed) CarveGrammarText(out.toString(), code) else null
        }

        private fun nextLine(end: Int) = source.indexOf('\n', end) + 1
        private fun lineStart(at: Int) = source.lastIndexOf('\n', at - 1) + 1

        private fun mask(at: Int, char: Char) {
            out.setCharAt(at, char)
            changed = true
        }

        /** Pairs the backtick runs of the collected content (C2-I-014 to C2-I-017). */
        private fun pairRuns() {
            if (content.any { line -> (line.start until line.end).any { source[it] == '`' } }) {
                val lines = content.toList()
                val runs = lines.flatMapIndexed { index, line -> runsOf(index, line) }
                val byLength = runs.indices.groupByTo(HashMap(), { runs[it].length }).mapValues { ArrayDeque(it.value) }
                var next = 0
                while (next < runs.size) {
                    val run = runs[next]
                    val length = run.length - if (run.escaped) 1 else 0
                    val partner = byLength[length]?.let { same ->
                        while (same.isNotEmpty() && same.first() <= next) same.removeFirst()
                        same.firstOrNull()
                    }
                    if (length == 0) next++
                    else if (partner == null) {
                        (run.start until run.end).forEach { mask(it, TEXT) }
                        next++
                    } else {
                        if (runs[partner].line != run.line) hideCode(lines, run, runs[partner])
                        next = partner + 1
                    }
                }
            }
            content.clear()
        }

        private fun hideCode(lines: List<InlineLine>, open: Run, close: Run) {
            val openAt = open.start + if (open.escaped) 1 else 0
            var from = openAt
            while (from > lines[open.line].start && openAt - from < 2 && source[from - 1] == '$') from--
            val literal = from == openAt && from > lines[open.line].start && source[from - 1] == '!'
            if (literal) from--
            val key: TextAttributesKey? = if (literal) null else if (from < openAt) CarveColors.MATH else CarveColors.INLINE_CODE
            color(from, open.end, DefaultLanguageHighlighterColors.KEYWORD)
            for (index in open.line..close.line) {
                val start = if (index == open.line) open.end else lines[index].start
                val end = if (index == close.line) close.start else lines[index].end
                key?.let { color(start, end, it) }
                for (at in start until end) mask(at, CODE)
            }
            color(close.start, close.end, DefaultLanguageHighlighterColors.KEYWORD)
            for (at in from until open.end) mask(at, TEXT)
            for (at in close.start until close.end) mask(at, TEXT)
        }

        private fun color(start: Int, end: Int, key: TextAttributesKey) {
            if (start < end) code += CarveMarkerScanner.Span(TextRange(start, end), key)
        }

        private fun runsOf(index: Int, line: InlineLine): List<Run> {
            val runs = ArrayList<Run>()
            var at = line.start
            while (at < line.end) {
                if (source[at] != '`') { at++; continue }
                val start = at
                while (at < line.end && source[at] == '`') at++
                var slashes = start
                while (slashes > line.start && source[slashes - 1] == '\\') slashes--
                runs += Run(index, start, at, (start - slashes) % 2 == 1)
            }
            return runs
        }
    }

    /** A backtick run. Behind a backslash its first backtick is text, unless the run closes a span. */
    private class Run(val line: Int, val start: Int, val end: Int, val escaped: Boolean) {
        val length get() = end - start
    }
}
