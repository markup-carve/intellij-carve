package org.markupcarve.carve.highlight

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.util.TextRange

/**
 * A copy of a document for the TextMate grammar, which reads one line at a time. Text that only looks like
 * markup across lines is neutralized in it. Offsets stay the same.
 *
 * [code] holds the code spans that run over lines, whose colors the copy cannot give, and [headings] the text of
 * the headings, which the grammar does not always reach. [fresh] holds the starts of lines behind a fence that no
 * block above holds, and [changed] whether the grammar needs the copy.
 */
internal class CarveGrammarText(
    val text: String, val code: List<CarveMarkerScanner.Span>, val headings: List<TextRange>, val fresh: List<Int>, val changed: Boolean,
) {

    /** One line of inline content: `[start, end)`, and whether it goes on with the content of the line above. */
    data class InlineLine(val start: Int, val end: Int, val continues: Boolean)

    companion object {
        const val TEXT = '·'
        private const val CODE = 'x'

        /** The copy of [source], or null when the grammar can read it as it stands. */
        fun of(source: String): CarveGrammarText? = read(source).takeIf { it.changed }

        fun read(source: String): CarveGrammarText {
            val builder = Builder(source)
            CarveMarkerScanner.inlineLines(source, builder::add, builder::hide, builder::heading, builder.fresh::add)
            return builder.build()
        }
    }

    private class Builder(private val source: String) {
        private val out = StringBuilder(source)
        private val code = ArrayList<CarveMarkerScanner.Span>()
        private val headings = ArrayList<TextRange>()
        val fresh = ArrayList<Int>()
        private val content = ArrayList<InlineLine>()
        private var changed = false

        fun add(line: InlineLine) {
            if (!line.continues || content.lastOrNull()?.let { nextLine(it.end) == lineStart(line.start) } != true) pairRuns()
            content += line
            if (line.continues) CarveMarkerScanner.markerInText(source.substring(line.start, line.end))
                .forEach { mask(line.start + it, TEXT) }
        }

        /** Hides a marker that is text, or that the scanner colors itself, so the grammar reads what follows it. */
        fun hide(range: TextRange, char: Char) = (range.startOffset until range.endOffset).forEach { if (source[it] != '\t') mask(it, char) }

        /** Keeps the text of a heading line. One that the grammar would [miss] needs the copy, also without a change. */
        fun heading(range: TextRange, miss: Boolean) {
            headings += range
            changed = changed || miss
        }

        fun build(): CarveGrammarText {
            pairRuns()
            return CarveGrammarText(if (changed) out.toString() else source, code, headings, fresh, changed)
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
                val comments = Comments(lines)
                var next = 0
                while (next < runs.size) {
                    val run = runs[next]
                    if (comments.holds(run)) { next++; continue }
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
                        comments.skipTo(runs[partner].end)
                    }
                }
            }
            content.clear()
        }

        private fun hideCode(lines: List<InlineLine>, open: Run, close: Run) {
            val openAt = open.start + if (open.escaped) 1 else 0
            var from = openAt
            fun prefix(char: Char) = from > lines[open.line].start && source[from - 1] == char && !escaped(from - 1, lines[open.line].start)
            while (openAt - from < 2 && prefix('$')) from--
            val literal = from == openAt && prefix('!')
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
                runs += Run(index, start, at, escaped(start, line.start))
            }
            return runs
        }

        private fun escaped(at: Int, lineStart: Int): Boolean {
            var slashes = at
            while (slashes > lineStart && source[slashes - 1] == '\\') slashes--
            return (at - slashes) % 2 == 1
        }

        /** The comments of a paragraph. Runs come in document order, and one inside a comment opens no code span. */
        private inner class Comments(private val lines: List<InlineLine>) {
            private var at = lines.first().start
            private var closers = true

            fun skipTo(offset: Int) { at = offset }

            fun holds(run: Run): Boolean {
                val line = lines[run.line]
                at = maxOf(at, line.start)
                while (at < run.start) {
                    if (source[at] == '%' && source.startsWith("%%", at) && (at == line.start || source[at - 1] in " \t")) {
                        at = line.end
                    } else if (closers && source.startsWith("{%", at) && !escaped(at, line.start)) {
                        val close = source.indexOf("%}", at + 2).takeIf { it in 0 until lines.last().end }
                        if (close == null) closers = false
                        at = close?.plus(2) ?: (at + 2)
                    } else at++
                }
                if (at > run.start) return true
                at = run.end
                return false
            }
        }
    }

    /** A backtick run. Behind a backslash its first backtick is text, unless the run closes a span. */
    private class Run(val line: Int, val start: Int, val end: Int, val escaped: Boolean) {
        val length get() = end - start
    }
}
