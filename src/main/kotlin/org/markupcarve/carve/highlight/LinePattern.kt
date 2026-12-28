package org.markupcarve.carve.highlight

/** Whether a match can begin with the character at an offset of a line. Must accept every real match. */
internal fun interface Lead {
    fun accepts(line: String, at: Int): Boolean
}

/**
 * A pattern anchored at the line start that runs its regex only when [lead] accepts the first
 * character past the indent. The scanner tries some twenty patterns on each line, and that
 * character rules most of them out.
 */
internal class LinePattern(pattern: String, private val lead: Lead) {
    constructor(pattern: String, leads: String) : this(pattern, Lead { line, at -> line[at] in leads })

    private val regex = Regex(pattern)

    fun find(line: String): MatchResult? = if (canMatch(line)) regex.find(line) else null

    fun containsMatchIn(line: String): Boolean = canMatch(line) && regex.containsMatchIn(line)

    fun matches(line: String): Boolean = canMatch(line) && regex.matches(line)

    fun matchEntire(line: String): MatchResult? = if (canMatch(line)) regex.matchEntire(line) else null

    private fun canMatch(line: String): Boolean {
        var at = 0
        while (at < line.length && isSpace(line[at])) at++
        return at < line.length && lead.accepts(line, at)
    }

    /** The characters of `\s`, which covers the patterns that take only spaces and tabs. */
    private fun isSpace(char: Char) = char == ' ' || char in '\t'..'\r'
}

/** A pattern for one step at a given offset, with the same check as [LinePattern]. */
internal class StepPattern(pattern: String, private val lead: Lead) {
    private val regex = Regex(pattern)

    fun matchAt(line: String, at: Int): MatchResult? =
        if (at < line.length && lead.accepts(line, at)) regex.matchAt(line, at) else null
}

/** `12.`, `a)`, `iv.` or a bare `.`: letters and digits up to a `.` or `)`. */
internal val ORDERED_LEAD = Lead { line, at ->
    var end = at
    while (end < line.length && (line[end] in 'a'..'z' || line[end] in 'A'..'Z' || line[end] in '0'..'9')) end++
    end < line.length && (line[end] == '.' || line[end] == ')')
}
