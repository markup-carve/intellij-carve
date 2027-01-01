package org.markupcarve.carve.highlight

/**
 * What may stand behind a list marker, as the engine reads it. The scanner builds its patterns from these parts, and
 * the marker rules of the TextMate grammar hold the same text (`CarveItemSyntaxTest`).
 */
internal object CarveItemSyntax {
    // Possessive loops, because `java.util.regex` recurses once per pass of a plain one and overflows on long values.
    // A value may hold `}` in quotes (#54). Only spaces separate, so a tab makes the braces text (C2-I-029 to C2-I-031).
    const val ATTR_ITEM =
        """(?:[.#][-0-9A-Za-z_]+|:(?:[0-9A-Za-z]+(?:-[0-9A-Za-z]+)*+)?|[A-Za-z_][-0-9A-Za-z_]*""" +
            """=(?:"(?:[^"\\\n]++|\\.)*+"|'(?:[^'\\\n]++|\\.)*+'|[^\t "'\\|}\n]+)|[A-Za-z][-0-9A-Za-z_]*)"""
    const val ATTR_BLOCK = """\{ *$ATTR_ITEM(?: +$ATTR_ITEM)*+ *\}"""
    /** Blocks glued to a marker, each with an attribute in it. */
    const val ATTRS = """(?:$ATTR_BLOCK)++"""
    /**
     * The space a marker needs, and content on its line (C2-B-033). A marker with a single empty block keeps its color,
     * though the engine reads that line as text.
     */
    const val AFTER_MARKER = """(?:(?= )|(?=(?:\{ *\}|$ATTRS) [ \t]*+[^ \t\n]))(?![ \t]*$)"""
    /** The same blocks with a tab in or behind them, which makes the marker text. */
    const val TABBED_ATTRS = """(?:\{[ \t]*\}|(?:\{[ \t]*$ATTR_ITEM(?:[ \t]+$ATTR_ITEM)*+[ \t]*\})++)[ \t]"""

    private const val GLUED_BRACES = """\{(?:[^}"'\\\n]++|"(?:[^"\\\n]++|\\.)*+"|'(?:[^'\\\n]++|\\.)*+')*+\}"""
    // An uppercase marker with `.` needs two spaces after it, so initials such as `J. R. R. Tolkien` stay prose (C2-B-040).
    const val INITIAL_MARK = """(?:[A-Za-z]|[ivxlcdm]+|[IVXLCDM]+)(?:\)|(?<![A-Z])\.(?=(?:$GLUED_BRACES)*+ )|\.(?=(?:$GLUED_BRACES)*+  ))"""
    const val ORDERED_MARK = """(?:[0-9]+[.)]|$INITIAL_MARK)"""

    /** A bare dot, which is text in front of another dot and a space (C2-B-043). */
    const val BARE_DOT = """\.(?!(?:$ATTRS)?[ \t]+\. )"""

    private val STEP = StepPattern(
        """(?:([-*]|$ORDERED_MARK|$BARE_DOT)((?:$ATTRS)?)( [ \t]*)|(>)(?: |$)|(:|\[\^[^\]\n]+\]:) [ \t]*)""",
        { line, at -> line[at] in "-*>:[" || ORDERED_LEAD.accepts(line, at) },
    )
    private val BOX = StepPattern("""\[[ xX_/>!?-]\] [ \t]*(?=[^ \t])""") { line, at -> line[at] == '[' }

    enum class Kind { ITEM, QUOTE, DEFINITION }

    /** An opener: its [marker], the [attrs] glued to it, the offset of its task [state] (-1 without a box) and the offset behind it all. */
    class Step(val kind: Kind, val marker: IntRange, val next: Int, val state: Int = -1, val attrs: IntRange = IntRange.EMPTY)

    /** The opener at [at] of [line]. A box has only the space of its marker in front of it (C2-B-046, C2-B-040). */
    fun stepAt(line: String, at: Int): Step? {
        val match = STEP.matchAt(line, at) ?: return null
        val next = match.range.last + 1
        match.groups[4]?.let { return Step(Kind.QUOTE, it.range, next) }
        match.groups[5]?.let { return Step(Kind.DEFINITION, it.range, next) }
        val marker = match.groups[1]!!
        val initial = marker.value[0].isUpperCase() && marker.value.endsWith('.')
        val box = if (match.groupValues[3] == if (initial) "  " else " ") BOX.matchAt(line, next) else null
        val end = box?.let { it.range.last + 1 } ?: next
        return Step(Kind.ITEM, marker.range, end, if (box == null) -1 else next + 1, match.groups[2]!!.range)
    }

    /** The list markers that [line] starts with, up to its text. */
    fun items(line: String): List<Step> {
        val steps = ArrayList<Step>()
        var at = line.indexOfFirst { it != ' ' && it != '\t' }
        while (at in line.indices) {
            val step = stepAt(line, at)?.takeIf { it.kind == Kind.ITEM } ?: break
            steps += step
            at = step.next
        }
        return steps
    }
}
