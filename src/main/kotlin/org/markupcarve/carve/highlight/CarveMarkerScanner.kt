package org.markupcarve.carve.highlight

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.util.TextRange
import org.markupcarve.carve.highlight.CarveItemSyntax.AFTER_MARKER
import org.markupcarve.carve.highlight.CarveItemSyntax.ATTRS
import org.markupcarve.carve.highlight.CarveItemSyntax.ATTR_BLOCK
import org.markupcarve.carve.highlight.CarveItemSyntax.ATTR_ITEM
import org.markupcarve.carve.highlight.CarveItemSyntax.BARE_DOT
import org.markupcarve.carve.highlight.CarveItemSyntax.INITIAL_MARK
import org.markupcarve.carve.highlight.CarveItemSyntax.Kind
import org.markupcarve.carve.highlight.CarveItemSyntax.ORDERED_MARK
import org.markupcarve.carve.highlight.CarveItemSyntax.TABBED_ATTRS
import java.util.BitSet

/**
 * Finds Carve's structural markers and the colour each should get. Pure and line-oriented so
 * it can be unit-tested without an IDE; [CarveAnnotator] just turns the results into editor
 * annotations.
 *
 * Only *markers* are returned - never content. Inside a fenced code block nothing is scanned
 * except the fence delimiters themselves, so code keeps its TextMate colouring untouched.
 */
object CarveMarkerScanner {

    data class Span(val range: TextRange, val key: TextAttributesKey)

    private val FENCE = LinePattern("""^(\s*)(`{3,})""", "`")
    // An opener takes any info without a backtick (C2-B-118, C2-B-122, C2-B-254). A tilde run is text.
    private val FENCE_OPEN_INFO = Regex("""^\s*`{3,}[^`\n]*$""")
    // A closer is a bare fence run on its own line.
    private val FENCE_CLOSE = LinePattern("""^\s*(`{3,})\s*$""", "`")
    // MARKER REQUIRES CONTENT: `#` and `#<space>` are prose, not headings
    // (markup-carve/carve#513). carve-rs renders both as `<p>#</p>`. The
    // separator is a space, never a tab, a newline or any other Unicode space.
    // `#<space><NBSP>H` IS a heading, so the guard is a line-end lookahead rather than `\S`.
    private val HEADING = LinePattern("""^[ \t]*(#{1,6}|={1,6})(?= )(?![ \t]*$)""", "#=")
    // A `>` marker takes a SPACE, or stands alone on its line. Not `>+`, and not
    // `\s`: verified against carve-rs, `>no space`, `>>x`, `>> x` and `>\tx` are
    // all paragraphs - nesting is written `> > x`, a space per marker, and a tab
    // does not separate (markup-carve/carve#525). Matching a run colored the
    // marker in `>>= operator` and `>=3 items`, which the language calls prose.
    private val QUOTE = LinePattern("""^[ \t]*(>)(?= |$)""", ">")
    // Other text glued to the run makes the line text, a brace block and a tab among it (C2-B-126).
    private val DIV = LinePattern("""^\s*(:{3,})(?=[ \t]*$|[\w -])""", ":")
    // Bullet chain, including marker-line nested bullets (`- - item`): each `-`/`*` is a marker.
    // Each step checks what follows it, so the possessive loop has nothing to give back.
    private val BULLET = LinePattern("""^([ \t]*)([-*](?: [ \t]*+[-*]$AFTER_MARKER)*+)$AFTER_MARKER""", "-*")
    // A `*` that a tab makes text must not open bold either. Items are tested before it.
    private val STAR_BEFORE_TAB = LinePattern("""^[ \t]*\*$TABBED_ATTRS""", "*")
    // Ordered markers: a digit run, a single letter or a roman run, then `.` or `)` -
    // `1.`, `10.`, `1)`, `a.`, `b)`, `iv.`, `XI)` - plus the BARE DOT, which continues an
    // ordered sequence and is the only marker allowed to drop its value
    // (markup-carve/carve#472). A multi-letter non-roman word (`Note.`) is prose, and a
    // parenthesized `(1)` is not a marker; both stay literal.
    //
    // Roman and the bare dot were missing here while the bundled grammar carried both,
    // so the annotator disagreed with the highlighter on `iv. fourth` and `. first`.
    // Verified against carve-js: both open an `<ol>`, and `Note. text` stays a paragraph.
    //
    // A roman run is CASE-CONSISTENT: two classes, not one `[ivxlcdmIVXLCDM]`. Mixed case
    // is prose - `Vim. text` and `Mix. text` are paragraphs where `ivx.` and `IVX.` are
    // lists, checked against carve-js. The bundled grammar uses the mixed class and
    // colours `Vim. text` as a list; this deliberately does not copy that.
    private val ORDERED = LinePattern(
        """^([ \t]*)([0-9]+[.)]|$INITIAL_MARK|$BARE_DOT)$AFTER_MARKER""",
        ORDERED_LEAD,
    )
    // `. . . and then silence` is prose, which the grammar reads as an item.
    private val DOTS = LinePattern("""^[ \t]*(\.)(?=(?:$ATTRS)?[ \t]+\. )""", ".")
    // Continuation is a LONE `+` line, or a `+ ... |` table-continuation row - NOT `+ prose`.
    private val CONTINUATION = LinePattern("""^(\s*)(\+)(?=\s*$|.*\|)""", "+")
    // A line that starts a block of its own and so cannot be a lazy paragraph line.
    private val LAZY_BREAKER = Regex("""^(?:[-*+>#:|]|[0-9]+[.)]|`{3,}|\{)""")
    private val LONE_PLUS = LinePattern("""^[ \t]*(\+)[ \t]*$""", "+")
    // A lone `+` after one or more openers on its own line (`- +`, `1. - +`, `- > +`, `> > +`,
    // `: +`, `[^a]: +`, `- [ ] +`) is a first-block continuation marker (markup-carve/carve#3445).
    // Each `>` needs its space: `>+`, `>>+`, `> >+` and `>> +` are text (markup-carve/carve#3421).
    // `1. [ ] +` is text.
    private val FIRST_BLOCK_PLUS = LinePattern(
        """^[ \t]*(?:(?:[-*](?: \[[ xX_/>!?-]\][ \t]+|[ \t]+)|$ORDERED_MARK[ \t]+|> |: [ \t]*|\[\^[^\]\n]+\]: [ \t]*))++(\+)[ \t]*$""",
        { line, at -> line.indexOf('+', at) >= 0 },
    )
    private val OPENER_STEP = Regex("""(?:([-*])(?: \[[ xX_/>!?-]\][ \t]+|[ \t]+)|($ORDERED_MARK)[ \t]+|(>)(?: |$)|(:|\[\^[^\]\n]+\]:) [ \t]*)""")
    private val CONTINUATION_ROW = LinePattern("""^\s*\+.*(?<!\\)(?:\\\\)*+\|""", "+")
    // A table row opens AND closes with a pipe; trailing attributes may follow the closer.
    // `| a | b` and `a | b |` are paragraphs in carve-js, and so is prose like `choose a | b`.
    // An odd number of backslashes escapes the closer.
    private val TABLE_ROW = LinePattern("""^\s*\|.*(?<!\\)(?:\\\\)*+\|(?: ?(?:$ATTR_BLOCK)++)?(?:[ \t]+%%[^|\n]*)?[ \t]*$""", "|")

    private val BACKTICKS = Regex("`+")
    private const val BLOCK_STARTS = "#=`>:*|%"
    // The color TextMate gives a task box.
    private val KEYWORD = DefaultLanguageHighlighterColors.KEYWORD

    // A `>` marker per level, each followed by a space or the line end (`> > x`).
    private val QUOTE_PREFIX = LinePattern("""^[ \t]*>(?: |$)(?:[ \t]*+>(?: |$))*+""", ">")
    private val COMMENT_FENCE = LinePattern("""^[ \t]*(%{3,})""", "%")
    // A bare run of at least the opener's length, at any indent (C2-B-109, C2-B-110).
    private val COMMENT_CLOSE = LinePattern("""^[ \t]*(%{3,})[ \t]*$""", "%")
    private val COMMENT_LINE = LinePattern("""^[ \t]*%%""", "%")
    // Front matter: a bare or typed `---` opener on the first line, closed by a bare `---`.
    private val FRONT_MATTER_OPEN = Regex("""^---(?: ?[A-Za-z0-9]+)?[ \t]*$""")
    private val FRONT_MATTER_CLOSE = Regex("""^---[ \t]*$""")
    // `---` and `___` are text (C2-B-159).
    private val THEMATIC_BREAK = LinePattern("""^[ \t]*\*{3,}[ \t]*$""", "*")
    // List items without text in 0.2; their marks take no color (markup-carve/carve#4814).
    private val SPACED_BREAK = LinePattern("""^[ \t]*(?:-(?: -){2,}|\*(?: \*){2,})[ \t]*$""", "-*")
    private val CAPTION = LinePattern("""^[ \t]*(\^) +(?![ \t]*$)""", "^")
    // An image, display math or a code include alone on its line takes a caption (C2-B-147).
    private val CAPTIONED_LINE = LinePattern(
        """^[ \t]*(?:!\[(?:[^\]\\\n]|\\.)*+\](?:\([^()\n]*\)|\[[^\]\n]*\])(?:$ATTR_BLOCK)?|""" +
            """\$\$(`++)(?>[^\n]*?(?<!`)\1(?!`))(?:$ATTR_BLOCK)?|\{\{ [^{}@\s][^{}\n]*? @code(?::[^\s{}]+)?(?: [^{}\n]*)?\}\})[ \t]*$""",
        "!${'$'}{",
    )
    private val FIGURE_DIV = LinePattern("""^[ \t]*(:{3,})[ \t]*figure\b""", ":")
    private val DIV_CLOSE = LinePattern("""^[ \t]*(:{3,})[ \t]*$""", ":")
    // A tab directly behind the colons makes them text.
    private val DESCRIPTION_TERM = LinePattern("""^[ \t]*:: [ \t]*\S""", ":")
    private val DESCRIPTION = LinePattern("""^[ \t]*: """, ":")
    // Descriptions and footnotes, whose text is a paragraph.
    private val DEFINITION = LinePattern("""^[ \t]*(?:: |\[\^[^\]\n]+\]:(?!\t))""", ":[")
    private const val INCLUDE_OPTIONS =
        """(?: *@[A-Za-z_][-0-9A-Za-z_]*+(?::(?:"(?:[^"\\\n]|\\.)*+"|'(?:[^'\\\n]|\\.)*+'|(?!["'])[^ \t\n}@]++))?+)*+"""
    // A snippet use (C2-B-237) or an include (C2-B-201) alone on its line is a block of its own.
    private val DIRECTIVE = LinePattern(
        """^[ \t]*\{\{ +(?:\$[0-9A-Za-z_][-0-9A-Za-z_]*+|(?!\$[0-9A-Za-z_][-0-9A-Za-z_]*+ +\}\})(?:"(?:[^"\\\n]|\\.)++"|“[^”\n]++”|[^ #@}"“\n]++)""" +
            """$INCLUDE_OPTIONS(?: *#[0-9A-Za-z_][-0-9A-Za-z_]*+)?$INCLUDE_OPTIONS) +\}\}[ \t]*$""",
        "{",
    )
    private val LEAF_OPEN = LinePattern("""^[ \t]*::(?:[A-Za-z_][-0-9A-Za-z_]*[0-9A-Za-z]|[A-Za-z])\[""", ":")
    private val LEAF_END = Regex("""(?:\{ *\}|$ATTR_BLOCK)*+[ \t]*$""")
    // An id makes no snippet definition (C2-B-236).
    private const val SNIPPET_ITEM = "(?!#)$ATTR_ITEM"
    // A link reference, an abbreviation or a snippet definition is no paragraph, except in a div.
    private val REFERENCE = LinePattern(
        """^(?:\[(?!\^)(?! *\])[^\]\n]+\]: +\S+(?:[ \t]+(?:"[^"\n]*"|'[^'\n]*'))?(?:[ \t]+$ATTR_BLOCK)?[ \t]*$|\*\[[^\]\n]+\]: [ \t]*\S|""" +
            """\{\$[0-9A-Za-z_][-0-9A-Za-z_]*+(?:(?: +$SNIPPET_ITEM)++ *)?+\}(?:\{ *$SNIPPET_ITEM(?: +$SNIPPET_ITEM)*+ *\})*+: [ \t]*[^ \t])""",
        "[*{",
    )
    private val ATTRIBUTE_LINE = LinePattern("""^[ \t]*$ATTRS[ \t]*$""", "{")

    fun scan(text: String): List<Span> = scan(text, null)

    fun inFence(text: String, offset: Int): Boolean {
        if (!text.contains("```")) return false
        var inside = false
        scan(text, offset, fenced = { inside = true })
        return inside
    }

    /** Front matter, fenced code lines and `%%%` comment blocks, in document order. */
    fun verbatimRanges(text: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        scan(text, null, verbatim = { ranges += it })
        return ranges
    }

    /** The start offsets of the lines in front matter, in a code fence below its opener, and in a `%%%` comment outside quotes. */
    fun opaqueLines(text: String): Set<Int> {
        val blocks = text.contains("```") || text.contains("%%%")
        if (!blocks && !text.startsWith("---")) return emptySet()
        val starts = HashSet<Int>()
        // Front matter alone needs no look at the lines below it.
        scan(text, if (blocks) null else 0, opaque = { starts += it })
        return starts
    }

    /**
     * Reports to [inline] each line of paragraph, heading, item or table text, in document order, and to [hide]
     * the markers that the grammar must not see, with what it reads instead: a space for those in front of the last one on
     * an item's line, and text for a `^` that captions nothing. [heading] gets the text of each heading line, and whether
     * the grammar cannot tell it from other text: further lines in a quote, those that a tab indents, and definitions.
     * [fresh] gets the start of the first line behind a fence that nothing above holds.
     */
    internal fun inlineLines(
        text: String, inline: (CarveGrammarText.InlineLine) -> Unit, hide: (TextRange, Char) -> Unit, heading: (TextRange, Boolean) -> Unit,
        fresh: (Int) -> Unit,
    ) {
        scan(text, null, inline = inline, hide = hide, headingText = heading, fresh = fresh)
    }

    /** Offsets of the block marker that a line of paragraph text starts with, which is text there. */
    internal fun markerInText(line: String): Iterable<Int> {
        val start = line.indexOfFirst { it != ' ' && it != '\t' }
        if (start < 0) return emptyList()
        if (line[start] == '|') return listOf(start)
        val marker = (HEADING.find(line)?.groups?.get(1) ?: ORDERED.find(line)?.groups?.get(2))?.range
        if (marker != null) return marker
        if (BULLET.containsMatchIn(line) || STAR_BEFORE_TAB.containsMatchIn(line)) return listOf(start)
        if (DESCRIPTION.containsMatchIn(line)) return listOf(start)
        return if (DESCRIPTION_TERM.containsMatchIn(line)) listOf(start, start + 1) else emptyList()
    }

    private fun scan(
        text: String,
        caret: Int?,
        fenced: () -> Unit = {},
        verbatim: (IntRange) -> Unit = {},
        inline: (CarveGrammarText.InlineLine) -> Unit = {},
        hide: (TextRange, Char) -> Unit = { _, _ -> },
        headingText: (TextRange, Boolean) -> Unit = { _, _ -> },
        fresh: (Int) -> Unit = {},
        opaque: ((Int) -> Unit)? = null,
    ): List<Span> {
        val spans = ArrayList<Span>()
        val lines = splitKeepingOffsets(text)
        var fence: Fence? = null
        // Index of the line that closes the open `%%%` block; -1 when none.
        var skipUntil = -1
        // A `%%%` in a quote or in metadata below the first line is not followed here, and may pair with a later one.
        var commentsUnclear = false
        var fenceAbove = false
        // Block context, so a marker that cannot interrupt a paragraph stays prose:
        // `para` then `- not a list` is one paragraph in carve-js.
        var paragraphOpen = false
        // The open paragraph is unquoted prose outside a list, so a `>` line is its text.
        var proseOpen = false
        // Quote depth the open paragraph began at. Lines with fewer `>` are lazy; a deeper `>` is text.
        var proseDepth = 0
        // Index of a line that a `+` attaches to its item.
        var attachedLine = -1
        // Index of a line where `^ text` is the caption of the table, code, image or figure above.
        var captionLine = -1
        // Column of the item or definition that holds that block. Its caption is indented deeper (C2-B-146).
        var captionOver = -1
        // Quote depth of that block when the quote opened on the line of an item, 0 otherwise.
        var captionQuote = 0
        // Colons of the open `::: figure`, 0 when none.
        var figureRun = 0
        // Index of a line that ends a fence without a closer; a `+` there attaches nothing.
        var cutLine = -1
        // The open paragraph is one a `+` attached, and it takes no further `+` (C2-B-242).
        var attachedProse = false
        // Marker column of the item that holds the quote above, -1 when none.
        var quotedItem = -1
        // Column of the heading or term above, -1 when none. Lines indented deeper go on with it
        // (C2-B-154), and their markers are text.
        var headingColumn = -1
        // That is a heading, and the grammar has left it or never held it.
        var isHeading = false
        var lostHeading = false
        // The outermost item of a line whose markers the grammar does not see, so that it may misread the items inside.
        var hidIn: Box? = null
        // Column of the item or definition whose rest a comment without a closer hides, -1 for the document and MAX_VALUE for none.
        var hiddenBelow = Int.MAX_VALUE
        // Line that closes a `%%%` fence of a length, kept so that many openers do not each search the rest of the text.
        val commentCloses = HashMap<Int, Int>()
        fun commentClose(index: Int, length: Int): Int? {
            val known = commentCloses[length]?.takeIf { it > index } ?: (index + 1 until lines.size).firstOrNull {
                (COMMENT_CLOSE.find(lines[it].first)?.groupValues?.get(1)?.length ?: 0) >= length
            } ?: lines.size
            commentCloses[length] = known
            return known.takeIf { it < lines.size }
        }
        // Whether the lines up to the closer leave the item at [marker]. A `+` in front of the closer does not.
        fun leaves(from: Int, close: Int, marker: Int) = (from until close).any {
            val line = lines[it].first
            line.isNotBlank() && indent(line) <= marker && !(it == close - 1 && LONE_PLUS.matches(line))
        }
        // Index of a line that a `+` attaches to a quote.
        var quotedLine = -1
        // Index of a list item that a `+` attaches to an item.
        var attachedList = -1
        // Marker column of an item in a quote that starts on the line of another item, -1 when it has ended.
        var heldItem = -1
        val region = PlusRegion()
        // The open list is one that a `+` attached to a quote outside every item.
        var quotedList = false
        // The open paragraph goes on from that list with a marker of another style.
        var besideList = false
        // The line above is an item in a quote whose text is a heading, and it goes on below a `+`.
        var quotedHeading = false
        var inList = false
        var lastWasTable = false
        val divs = OpenDivs()
        // Column of the `::` term whose descriptions may follow, -1 when none.
        var termColumn = -1
        // Open containers by strictly increasing marker column: one stack for unquoted lines, one for the body of
        // the current quote depth. A separate-line `+` is a marker only at one of these columns
        // (markup-carve/carve#3445, CARVE-P9-031).
        val outer = ArrayList<Box>()
        val quoted = ArrayList<Box>()
        // A tab in front of the text of an item in the quote, where columns differ from those of the line.
        var quotedTabs = false
        fun hideRest(column: Int) { hiddenBelow = minOf(hiddenBelow, outer.lastOrNull { it.marker < column }?.marker ?: -1) }
        var prevDepth = 0
        var prevQuoteCols: Set<Int> = emptySet()

        var startIndex = 0
        if (lines.isNotEmpty() && FRONT_MATTER_OPEN.matches(lines[0].first)) {
            val close = (1 until lines.size).firstOrNull { FRONT_MATTER_CLOSE.matches(lines[it].first) }
            // Without a closer the frontmatter runs to the end of the document (markup-carve/carve#5016).
            startIndex = if (close != null) close + 1 else lines.size
            verbatim(0 until (lines.getOrNull(startIndex)?.second ?: text.length))
            if (opaque != null) for (index in 0 until startIndex) opaque(lines[index].second)
        }

        for (index in startIndex until lines.size) {
            val (line, lineStart) = lines[index]
            if (caret != null && lineStart > caret) break
            if (index <= skipUntil) {
                opaque?.invoke(lineStart)
                continue
            }
            if (outer.isEmpty()) { quotedList = false; region.aroundStyle = null }

            val prefix = QUOTE_PREFIX.find(line)
            val depth = prefix?.value?.count { it == '>' } ?: 0

            val active = fence
            if (active != null) {
                fenceAbove = true
                val offset = active.bodyOffset(line, depth)
                if (offset != null) {
                    if (caret != null && caret <= lineStart + line.length) fenced()
                    verbatim(lineStart..lineStart + line.length)
                    opaque?.invoke(lineStart)
                    if (active.depth > 0) QUOTE.find(line)?.let {
                        spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.QUOTE_MARKER)
                    }
                    val close = FENCE_CLOSE.matchEntire(line.substring(offset))?.groups?.get(1)
                    if (close != null && close.value.startsWith(active.run)) {
                        spans += Span(range(lineStart + offset, close.range), CarveColors.FENCE_MARKER)
                        fence = null
                        captionLine = index + 1
                    }
                    continue
                }
                // A `+` in front of the closer does not end the fence.
                val next = lines.getOrNull(index + 1)
                val late = if (active.depth == 0 && LONE_PLUS.matches(line)) next?.let { FENCE_CLOSE.matchEntire(it.first)?.groups?.get(1) } else null
                if (next != null && late != null && late.value.startsWith(active.run)) {
                    verbatim(lineStart..next.second + next.first.length)
                    opaque?.invoke(lineStart)
                    spans += Span(range(next.second, late.range), CarveColors.FENCE_MARKER)
                    skipUntil = index + 1
                    fence = null
                    captionLine = index + 2
                    continue
                }
                // The first unowned line is read again in the surviving parent.
                fence = null
                cutLine = index
                // A continuation checks the previous owner before ordinary line pruning.
                if (!LONE_PLUS.matches(line)) prune(outer, line)
                if (depth != prevDepth) quoted.clear()
                inList = outer.lastOrNull()?.list == true
            }
            if ((depth > 0 && line.contains("%%%")) || FRONT_MATTER_OPEN.matches(line)) commentsUnclear = true
            // A caption, a description or a `+` needs the block above, and `---` would open front matter.
            if (fenceAbove && line.isNotBlank() && line[0] !in " \t^:+" && !line.startsWith("---") &&
                (lines[index - 1].first.isBlank() || (outer.isEmpty() && prevDepth == 0))
            ) {
                fresh(lineStart)
                fenceAbove = false
            }

            val body = if (prefix != null) line.substring(prefix.range.last + 1) else line
            val bodyStart = line.length - body.length
            // Tabs count from the start of the line, also behind a quote mark.
            fun bodyColumn(at: Int) = column(line, bodyStart + at) - column(line, bodyStart)
            val bodyIndent = bodyColumn(body.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0))
            quotedTabs = (quotedTabs && (depth == 0 || depth == prevDepth)) ||
                (depth > 0 && body.lastIndexOf('\t', itemTextStart(body) - 1) >= 0)
            fun inlineFrom(start: Int, continues: Boolean) =
                inline(CarveGrammarText.InlineLine(lineStart + start, lineStart + line.length, continues))
            fun holderColumn() = if (index == attachedLine || index == quotedLine || region.host != null || (depth > 0 && depth != prevDepth)) -1
                else (if (depth == 0) outer else quoted).lastOrNull()?.marker ?: -1
            fun captionBelow(quote: Int = 0) { captionLine = index + 1; captionOver = holderColumn(); captionQuote = quote }
            fun hideMarks(start: Int) {
                if (caret != null || hiddenBelow != Int.MAX_VALUE) return
                val text = line.substring(start)
                val marks = CarveItemSyntax.items(text)
                val hidden = unreadMarks(text, marks, depth > 0)
                val blanked = BitSet().apply { hidden.forEach { set(it.first, it.last + 1) } }
                spans += unreadSpans(text, marks, blanked).map { Span(it.range.shiftRight(lineStart + start), it.key) }
                // A last marker without content is text of the item in front of it (C2-B-033), so the grammar reads that marker.
                val last = marks.lastOrNull() ?: return
                if (last.state < 0 && (last.next until text.length).all { text[it] == ' ' || text[it] == '\t' }) return
                // Below a term the grammar misses a marker behind blanks.
                if (depth == 0 && blanked[marks.first().marker.first]) spans += Span(range(lineStart + start, last.marker), CarveColors.LIST_MARKER)
                hidden.forEach { hide(range(lineStart + start, it), ' ') }
                // Without the items above, the grammar would open a bold there.
                if (hidIn != null && hidIn === outer.firstOrNull() && text[last.marker.first] == '*' && !last.attrs.isEmpty()) hide(range(lineStart + start, last.marker), CarveGrammarText.TEXT)
                if (hidden.isNotEmpty() && depth == 0) hidIn = outer.firstOrNull()
            }

            fun headingLine(start: Int) {
                val at = (start until line.length).firstOrNull { !line[it].isWhitespace() } ?: return
                // Past a line with a tab the grammar has left the heading.
                lostHeading = lostHeading || line.lastIndexOf('\t', at) >= 0
                if (isHeading && hiddenBelow == Int.MAX_VALUE) {
                    headingText(range(lineStart, at until line.length), depth > 0 || prevDepth > 0 || lostHeading)
                }
            }
            fun openHeadingAt(textAt: Int, defines: Boolean = false) {
                isHeading = true
                lostHeading = defines || line.lastIndexOf('\t', textAt) >= 0
                if (hiddenBelow == Int.MAX_VALUE && textAt < line.length) headingText(range(lineStart, textAt until line.length), lostHeading)
            }

            // A comment on the line of a marker ends with its item, also without a closer.
            fun skipComment(text: String) {
                val run = COMMENT_FENCE.find(text)?.groupValues?.get(1) ?: return
                val marker = outer.lastOrNull()?.marker ?: return
                val close = if (hiddenBelow == Int.MAX_VALUE && !(opaque != null && commentsUnclear)) commentClose(index, run.length) else null
                if (close == null || leaves(index + 1, close, marker)) {
                    hideRest(Int.MAX_VALUE)
                } else {
                    skipUntil = close
                    verbatim(lines[index + 1].second..lines[close].second + lines[close].first.length)
                }
            }

            if (line.isNotBlank() && indent(line) <= hiddenBelow) hiddenBelow = Int.MAX_VALUE
            if (hiddenBelow != Int.MAX_VALUE && !commentsUnclear) opaque?.invoke(lineStart)
            // A comment fence ends a heading, also one without a closer.
            if (COMMENT_FENCE.containsMatchIn(body)) isHeading = false
            val openHeading = headingColumn
            headingColumn = -1
            // In a list item a bullet or a first marker opens a nested item instead (C2-B-015).
            val inDefinition = outer.lastOrNull()?.let { !it.list && indent(line) > it.marker } == true
            val inItemDiv = depth == 0 && outer.isNotEmpty() && divs.innermostOwner === outer.last()
            val opensNested = startsNestedList(body) && !inItemDiv &&
                (if (depth == 0) inList || region.item >= 0 || inDefinition else quoted.isNotEmpty())
            val inHeading = openHeading >= 0 && depth == prevDepth && body.isNotBlank() && bodyIndent > openHeading && !opensNested
            if (inHeading) paragraphOpen = true
            // A quote mark on such a line is text as well, with all that follows it.
            val textStart = quotePrefixEnd(line, prevDepth)
            if (openHeading >= 0 && depth > prevDepth && indent(line.substring(textStart)) > openHeading) {
                headingColumn = openHeading
                if (prevDepth > 0) QUOTE.find(line)?.let { spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.QUOTE_MARKER) }
                inlineFrom(textStart, true)
                headingLine(textStart)
                continue
            }

            val commentOpen = if (depth == 0) COMMENT_FENCE.find(line) else null
            if (commentOpen != null) {
                val len = commentOpen.groupValues[1].length
                val holder = outer.lastOrNull { it.marker < indent(line) }?.marker
                // A comment ends with the item that holds it.
                val close = if (opaque != null && commentsUnclear) null else commentClose(index, len)?.takeUnless { end ->
                    holder != null && leaves(index + 1, end, holder)
                }
                // Without a closer ahead the line is an ordinary `%%` comment.
                if (close == null) hideRest(indent(line))
                else {
                    skipUntil = close
                    verbatim(lineStart..lines[close].second + lines[close].first.length)
                }
            }

            // A list marker in the paragraph of an item's div is text, unless it is a sibling's.
            val inDivText = inItemDiv && paragraphOpen && indent(line) > outer.last().marker
            // Past a quote inside an item, a marker at the item's column or left of it starts a sibling.
            if (!paragraphOpen) quotedItem = -1
            var regionSibling = false
            // A sibling of the item that a list is attached to ends that list.
            if (depth == 0 && index != attachedList && indent(line) <= region.listColumn && isItem(line) &&
                (region.listStyle == null || markerStyle(line)?.continues(region.listStyle) != true)
            ) region.close()
            val atRegionItem = depth == 0 && indent(line) <= region.item && isItem(line) && region.allows(indent(line), markerStyle(line), paragraphOpen, startsNestedList(line))
            if (depth == 0 && region.item >= 0 && !inDivText && (atRegionItem || (region.term && indent(line) > region.item && startsNestedList(line)))) {
                inList = true
                regionSibling = true
                if (indent(line) <= region.item) region.close()
            }
            if (depth == 0 && region.nests && !inDivText && startsNestedList(line)) {
                inList = true
                regionSibling = true
            }
            if (depth == 0 && quotedItem >= 0 && !inDivText && (startsNestedList(line) ||
                    (indent(line) <= quotedItem && ORDERED.containsMatchIn(line)))
            ) {
                inList = true
            }

            val otherStyle = depth == 0 && paragraphOpen && isItem(line) && (
                (region.quotedStyle != null && !line[0].isWhitespace() && markerStyle(line)?.continues(region.quotedStyle) != true) ||
                    (indent(line) <= region.item && !region.allows(indent(line), markerStyle(line), true, startsNestedList(line)))
                )
            // In an item's paragraph only a marker that may open a nested list interrupts (C2-B-015).
            val quotedItemAbove = quoted.lastOrNull()?.takeIf { depth > 0 && depth == prevDepth && paragraphOpen && it.list && !quotedTabs }
            val proseMark = if (quotedItemAbove == null || bodyIndent <= quotedItemAbove.marker || startsNestedList(body)) null
                else ORDERED.find(body)?.groups?.get(2)?.range
            // Left of the item's text a quote mark is that text, also below a quote in the item.
            val leftOfItemText = paragraphOpen && depth > 0 && region.item < 0 && !region.open && !inHeading &&
                outer.isNotEmpty() && column(line, line.indexOf('>')) <= outer.last().holder
            // No quote starts inside a paragraph, so neither does a fence in one.
            val textQuote = depth > 0 && paragraphOpen && !inHeading && (proseOpen || leftOfItemText || depth > proseDepth)
            if (!textQuote && !otherStyle && body.contains("```")) {
                val proseItem = depth == 0 && !regionSibling && outer.lastOrNull()?.let { it.list && indent(line) > it.marker } == true &&
                    ORDERED.containsMatchIn(line) && !startsNestedList(line)
                val opens = !inHeading && (!paragraphOpen || depth > prevDepth ||
                    (if (depth == 0) (inList || inDefinition) && !inDivText && !proseItem
                    else depth == prevDepth && proseMark == null && quoted.lastOrNull()?.list == true))
                val inDefinitionLine = depth == 0 && !paragraphOpen &&
                    (if (DESCRIPTION.containsMatchIn(line)) indent(line) == termColumn else line[0] == '[' && !divs.openAtRoot)
                val opened = openFence(body, depth, opens, inDefinitionLine)
                if (opened != null) {
                    if (caret != null && caret <= lineStart + line.length) fenced()
                    verbatim(lineStart..lineStart + line.length)
                    if (depth != prevDepth) quoted.clear()
                    if (depth > 0) prune(outer, line)
                    fence = opened.withOwners(body, depth, outer, quoted)
                    QUOTE.find(line)?.let { spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.QUOTE_MARKER) }
                    opened.markers.forEach { spans += Span(it.range.shiftRight(lineStart + bodyStart), it.key) }
                    hideMarks(bodyStart)
                    paragraphOpen = false
                    lastWasTable = false
                    if (depth == 0 && indent(line) <= termColumn && !DESCRIPTION.containsMatchIn(line)) termColumn = -1
                    captionOver = if (opened.depth == depth) holderColumn() else -1
                    val host = region.host.takeIf { index == attachedLine }
                    val hostParent = region.hostParent
                    region.clear()
                    if (host != null) { region.host = host; region.hostParent = hostParent }
                    region.quoteHost = opened.depth > 0 || index == quotedLine
                    inList = outer.lastOrNull()?.list == true
                    prevDepth = opened.depth
                    prevQuoteCols = emptySet()
                    continue
                }
            }

            // A `%%` line is erased before layout, so the paragraph or table above continues past
            // it (markup-carve/carve#5012); a `%%%` block still ends them.
            if (caret != null && lineStart > caret) break
            if (index <= skipUntil) {
                paragraphOpen = false; lastWasTable = false
                region.clear(divs.size)
                continue
            }
            if (COMMENT_LINE.containsMatchIn(line)) {
                headingColumn = openHeading
                if (openHeading >= 0) paragraphOpen = false
                if (index == attachedLine) attachedLine++
                if (index == quotedLine) quotedLine++
                if (index == captionLine) captionLine++
                continue
            }

            if (line.isBlank()) {
                // The items of an attached list go on past it, and a `+` in their text stays text.
                val listStyle = region.listStyle
                region.clear(divs.size)
                if (listStyle != null) { region.open = true; region.listColumn = 0; region.listStyle = listStyle }
                // That list ends with the quote.
                if (quotedList) { outer.clear(); inList = false }
                // The open item goes on, also past a quote inside it.
                if (outer.lastOrNull()?.list == true) inList = true
                paragraphOpen = false; lastWasTable = false
                prevDepth = 0; prevQuoteCols = emptySet()
                continue
            }

            // A quote takes a caption as well, on a line outside it.
            val captionMark = CAPTION.find(body)?.groups?.get(1)
            val caption = captionMark != null && when {
                depth < prevDepth -> !proseOpen && indent(body) > holderColumn()
                depth > prevDepth -> index == captionLine && depth == captionQuote
                else -> index == captionLine && indent(body) > captionOver
            }
            if (caption) { paragraphOpen = false; proseOpen = false }
            else if (captionMark != null) hide(range(lineStart + bodyStart, captionMark.range), CarveGrammarText.TEXT)
            DOTS.find(body)?.let { hide(range(lineStart + bodyStart, it.groups[1]!!.range), CarveGrammarText.TEXT) }
            if (!paragraphOpen) { attachedProse = false; proseDepth = 0; besideList = false }
            // A definition line at column 0 ends an open footnote (C2-B-016).
            if (paragraphOpen && outer.firstOrNull()?.footnote == true &&
                (REFERENCE.containsMatchIn(line) || (line.startsWith("[^") && DEFINITION.containsMatchIn(line)))
            ) {
                paragraphOpen = false; inList = false
            }

            // Attributes belong to the block below them, which the `+` attaches.
            if ((index == attachedLine || index == quotedLine) && depth == 0 && ATTRIBUTE_LINE.matches(line)) {
                if (index == attachedLine) attachedLine++ else quotedLine++
                continue
            }

            val lonePlus = LONE_PLUS.find(body)
            var plusAttaches = false
            // An open term refuses a `+`, which then starts a paragraph outside the item.
            var plusBelowTerm = false
            if (lonePlus != null && (depth == 0 || depth <= prevDepth)) {
                val at = lonePlus.groups[1]!!.range.first
                val col = column(body, at)
                val stack = if (depth == 0) outer else quoted
                val ownerAt = stack.binarySearchBy(col) { it.marker }
                // Below the block that it attached, a second `+` attaches to the same item.
                val host = region.host
                if (depth == 0 && col == 0 && host != null && (outer.lastOrNull()?.marker ?: -1) < host.marker && !region.inAttachedDiv(divs.size)) {
                    region.hostParent?.takeIf { it.marker > (outer.lastOrNull()?.marker ?: -1) }?.let { outer += it }
                    outer += host
                }
                val owner = stack.getOrNull(ownerAt)
                    // At column 0 it also attaches to an indented list.
                    ?: outer.lastOrNull()?.takeIf { depth == 0 && col == 0 && it.list }
                val toQuote = depth == 0 && col == 0 && region.quoteHost && divs.size < region.divs && index != quotedLine && index != cutLine &&
                    !(region.open && paragraphOpen) && !emptyAbove(lines[index - 1].first)
                val open = if (depth == 0) owner != null || toQuote || col in prevQuoteCols
                else owner != null || (col == 0 && deeperQuoteOpen(lines, index, depth))
                // After description or footnote content a `+` also attaches a list.
                val listOk = owner?.list == false || toQuote
                val marker = open && followerAttaches(lines, index + 1, depth, col, listOk, owner != null || (depth > 0 && deeperQuoteOpen(lines, index, depth)))
                plusBelowTerm = owner?.list == true && (termColumn > owner.marker || region.quotedTerm || (region.inQuote && termColumn >= 0))
                // After a blank line, below an open fence or div and in a footnote or description it attaches nothing,
                // so the line is text. It keeps its color there.
                val attaches = depth > 0 || toQuote ||
                    (owner?.list == true && col == 0 && index != quotedLine && !attachedProse && !(region.open && paragraphOpen) &&
                        !plusBelowTerm && index != cutLine && !emptyAbove(lines[index - 1].first) &&
                        !divs.openIn(outer, if (ownerAt >= 0) ownerAt else outer.lastIndex))
                plusAttaches = attaches && owner != null
                if (plusAttaches && depth == 0 && !marker && followerAttaches(lines, index + 1, 0, 0, listOk = true)) {
                    attachedList = index + 1
                }
                if (marker && !attaches) {
                    spans += Span(TextRange(lineStart + at, lineStart + at + 1), CarveColors.CONTINUATION_MARKER)
                } else if (marker) {
                    QUOTE.find(line)?.let { spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.QUOTE_MARKER) }
                    spans += Span(TextRange(lineStart + bodyStart + at, lineStart + bodyStart + at + 1), CarveColors.CONTINUATION_MARKER)
                    region.close()
                    region.open = depth == 0
                    region.quotedStyle = null
                    if (toQuote) {
                        // An attached table or heading leaves no depth, and the quote is still the one before.
                        maxOf(prevDepth, proseDepth).let { if (it > 0) region.quoteDepth = it }
                        // What it attaches belongs to the quote, so no list outside goes on below it.
                        quotedLine = index + 1; inList = false; region.inQuote = true
                        // Attached to an item in a quote in an item, a paragraph takes a nested list.
                        region.nests = outer.lastOrNull()?.let {
                            it.list && (it.holder in 0 until it.marker || quoted.lastOrNull()?.list == true || heldItem >= 0)
                        } == true
                    } else if (depth == 0 && owner?.list == true) {
                        attachedLine = index + 1; inList = true
                        region.host = outer.last(); region.hostParent = outer.getOrNull(outer.lastIndex - 1)
                    }
                    paragraphOpen = false; lastWasTable = false
                    prevDepth = depth; prevQuoteCols = emptySet()
                    continue
                }
            }

            // The text of this line goes on with the paragraph, heading or term above.
            val textGoesOn = paragraphOpen
            // It attaches to the item, whose text takes no quote mark.
            if (lonePlus != null && depth == 0 && besideList) proseDepth = 0

            firstBlockPlus(line, depth, prevDepth, outer.isEmpty(), paragraphOpen && !inList)
                ?.takeIf { firstBlockFollower(lines, index + 1, line, minOf(depth, prevDepth), it) }?.let {
                spans += Span(TextRange(lineStart + it, lineStart + it + 1), CarveColors.CONTINUATION_MARKER)
            }
            if (!paragraphOpen || inHeading) proseOpen = false
            // No quote starts inside an item's paragraph.
            if ((inList || outer.isNotEmpty()) && paragraphOpen && !inHeading && depth > 0 && prevDepth == 0 && proseDepth == 0) {
                proseOpen = true
            }
            if (leftOfItemText) proseOpen = true
            val quoteIsText = proseOpen && depth > 0
            // The body goes on with the paragraph above, so an item marker in it is text.
            val lazyBody = paragraphOpen && body.isNotBlank() &&
                (depth != prevDepth || quoted.lastOrNull()?.list != true || proseMark != null)
            val quoteCols = HashSet<Int>()
            // No heading starts inside a paragraph.
            val heading = HEADING.find(body).takeUnless { paragraphOpen }
            // A description without its term is text, as is a footnote in a paragraph, a div or an item.
            val description = DESCRIPTION.containsMatchIn(line)
            val term = DESCRIPTION_TERM.containsMatchIn(line)
            val definition = DEFINITION.find(line)
            val proseDefinition = definition != null && (
                if (description) indent(line) != termColumn
                else paragraphOpen || line[0].isWhitespace() || divs.openAtRoot || index == attachedLine || index == quotedLine
            )
            val nestedText = !regionSibling && paragraphOpen && outer.isNotEmpty() && outer.last().let {
                (indent(line) > it.marker && !startsNestedList(line)) || (!it.list && indent(line) == it.marker)
            }
            // That marker goes on with the paragraph outside the list, and so do the lines below it.
            if (otherStyle && region.item < 0) {
                outer.clear(); inList = false; region.quotedStyle = null
                // The paragraph stands in the quote, so only a deeper quote mark below it is text.
                proseDepth = region.quoteDepth; besideList = true
            }
            val markersAllowed = !paragraphOpen || ((inList || inDefinition) && !inDivText && !nestedText && !otherStyle)
            val div = if (depth == 0) DIV.find(line) else null
            // A heading, break, div or table row interrupts the paragraph, so it is no lazy line.
            val interrupts = depth == 0 && (heading != null || THEMATIC_BREAK.matches(line) ||
                div != null || TABLE_ROW.containsMatchIn(line))
            // The next row of an attached table, or the caption of an attached block.
            val tableGoesOn = depth == 0 && (region.host != null || region.inQuote) &&
                (caption || (lastWasTable && (TABLE_ROW.containsMatchIn(line) || CONTINUATION_ROW.containsMatchIn(line))))
            if (interrupts && index != quotedLine) region.quotedStyle = null
            if (depth > 0) {
                if (!quoteIsText && !paragraphOpen && !inHeading) {
                    region.quotedTerm = DESCRIPTION_TERM.containsMatchIn(body.substring(itemTextStart(body).coerceAtLeast(0))) ||
                        (region.quotedTerm && (DESCRIPTION.containsMatchIn(body) || body.isBlank() || body[0].isWhitespace()))
                    region.quoteHost = !region.quotedTerm
                }
            } else if ((interrupts || !paragraphOpen) && !tableGoesOn && (index != quotedLine || term || div != null)) {
                region.quoteHost = false; region.quotedTerm = false
            }
            if (index == attachedLine && isItem(line)) attachedList = index
            if (index == quotedLine && outer.isEmpty()) {
                region.quotedStyle = markerStyle(line)
                quotedList = region.quotedStyle != null
            }
            if (index == attachedList) {
                region.item = -1; region.open = true; region.listColumn = 0
                region.listStyle = markerStyle(line)?.takeIf { !it.continues(outer.lastOrNull()?.style) }
                region.aroundStyle = if (region.listStyle != null) outer.lastOrNull()?.style else null
            } else if (index == attachedLine) {
                val host = outer.lastOrNull().takeIf { div == null }
                region.item = host?.marker ?: -1
                region.style = host?.style
                region.term = term
                region.parent = outer.getOrNull(outer.lastIndex - 1)?.marker ?: -1
            } else if (region.listStyle != null && !interrupts && line[0].isWhitespace()) {
                // Further text of an attached item.
            } else if (index != quotedLine && !tableGoesOn && (interrupts || (!paragraphOpen && (depth == 0 || prevDepth == 0) && !region.term))) {
                region.close(divs.size)
            }
            if (depth == 0) {
                val lazy = index == attachedLine || index == quotedLine || tableGoesOn || (paragraphOpen && !interrupts)
                track(outer, line, lazy, !proseDefinition && markersAllowed, quoteCols)
                divs.dropEnded(outer)
                if (term && (!paragraphOpen || termColumn in 0..indent(line))) termColumn = indent(line)
                else if (!description && (!paragraphOpen || interrupts) && indent(line) <= termColumn) termColumn = -1
            } else {
                val quoteAt = column(line, line.indexOf('>'))
                outer.lastOrNull()?.let { if (it.list && it.holder in 0 until it.marker) heldItem = it.marker }
                if (!paragraphOpen && body.isNotBlank() && indent(body) + column(line, bodyStart) <= heldItem) heldItem = -1
                // Below an item's open paragraph the line is its text, so the item goes on.
                if (!paragraphOpen && index != attachedLine && index != quotedLine && region.item < 0) {
                    while (outer.isNotEmpty() && outer.last().marker >= quoteAt) outer.removeAt(outer.size - 1)
                }
                if (!paragraphOpen && quoteAt <= termColumn) termColumn = -1
                if (depth != prevDepth) quoted.clear()
                track(quoted, body, (paragraphOpen || (quotedHeading && plusAttaches)) && depth == prevDepth, !lazyBody, HashSet())
            }
            // An attached div also ends with its container.
            if (divs.size < region.divs) region.divs = Int.MAX_VALUE
            if (depth > 0 && (!quoteIsText || inList)) quoteCols += column(line, line.indexOf('>'))

            prevDepth = depth; prevQuoteCols = quoteCols

            QUOTE.find(line)?.let { spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.QUOTE_MARKER) }
            val tableRow = !quoteIsText &&
                (TABLE_ROW.containsMatchIn(body) || (lastWasTable && CONTINUATION_ROW.containsMatchIn(body)))
            if (tableRow) {
                inlineFrom(bodyStart, false)
                // Never a `|` inside an inline `code` span - that pipe is cell content.
                if (caret == null) for (at in cellPipes(body)) {
                    val start = lineStart + bodyStart + at
                    spans += Span(TextRange(start, start + 1), CarveColors.TABLE_PIPE)
                }
                if (depth == 0) {
                    CONTINUATION.find(line)?.let { spans += Span(range(lineStart, it.groups[2]!!.range), CarveColors.CONTINUATION_MARKER) }
                }
                paragraphOpen = false; lastWasTable = true; captionBelow()
                inList = outer.lastOrNull()?.list == true
                continue
            }
            lastWasTable = false
            if (caption) {
                inlineFrom(bodyStart, false)
                // Deeper lines go on with a caption as they do with a heading.
                headingColumn = indent(body)
                isHeading = false
                inList = outer.lastOrNull()?.list == true
                continue
            }

            FIGURE_DIV.find(body.substring(itemTextStart(body).coerceAtLeast(0)))?.let { figureRun = it.groupValues[1].length }
            if (DIV_CLOSE.find(body)?.groupValues?.get(1)?.length == figureRun) { figureRun = 0; captionBelow() }
            if (index == captionLine && COMMENT_LINE.containsMatchIn(body)) captionLine++

            if (depth > 0) {
                // A `>` below an open item is the item's text, so the list goes on.
                val listGoesOn = inList && paragraphOpen
                // What a `+` attached to a quote takes no list of the item around it.
                quotedItem = outer.lastOrNull()?.takeIf { it.list && !region.inQuote }?.marker ?: -1
                // A quoted paragraph takes lazy lines, so a list marker below it is text too.
                val textAt = itemTextStart(body).coerceAtLeast(0)
                val bodyText = body.substring(textAt)
                val bodyTerm = DESCRIPTION_TERM.containsMatchIn(bodyText) &&
                    (!paragraphOpen || region.quotedTerm || body.substring(0, textAt).isNotBlank())
                // The grammar reads a quoted term that starts with a pipe as a row.
                if (bodyTerm) {
                    val term = body.indexOf("::", textAt) + 2
                    val at = (term until body.length).firstOrNull { body[it] != ' ' } ?: term
                    if (body.getOrNull(at) == '|') hide(TextRange(lineStart + bodyStart + at, lineStart + bodyStart + at + 1), 'x')
                }
                val itemHeading = body.substring(0, textAt).isNotBlank() && !lazyBody && HEADING.containsMatchIn(bodyText)
                quotedHeading = itemHeading
                val bodyIsText = body.isNotBlank() && heading == null && !itemHeading && DIV.find(bodyText) == null && !bodyTerm &&
                    !THEMATIC_BREAK.matches(bodyText) && (paragraphOpen || !(ATTRIBUTE_LINE.matches(bodyText) || isStandalone(bodyText) || COMMENT_LINE.containsMatchIn(bodyText)))
                paragraphOpen = quoteIsText || bodyIsText ||
                    (lazyBody && DIV.find(body) == null && !THEMATIC_BREAK.matches(body))
                val beginsHere = proseDepth == 0 || (textAt > 0 && !lazyBody)
                proseDepth = if (!paragraphOpen || quoteIsText) 0 else if (beginsHere) depth else proseDepth
                proseMark?.let { hide(range(lineStart + bodyStart, it), 'x') }
                val goesOn = textGoesOn && (lazyBody || quoteIsText || !isItem(body))
                if (!goesOn && takesCaption(bodyText)) captionBelow()
                if (!goesOn && textAt > 0) hideMarks(bodyStart)
                if (heading != null || itemHeading || paragraphOpen) inlineFrom(bodyStart + if (goesOn) 0 else textAt, goesOn)
                headingColumn = if (heading != null) bodyIndent else if (itemHeading) bodyColumn(textAt)
                    else if (inHeading && paragraphOpen) openHeading else -1
                if (heading != null || itemHeading) openHeadingAt(bodyStart + (heading?.range?.last?.plus(1) ?: textAt)) else if (headingColumn >= 0) headingLine(bodyStart)
                if (headingColumn >= 0) paragraphOpen = false
                inList = if (paragraphOpen) listGoesOn else outer.lastOrNull()?.list == true
                continue
            }

            // In an open paragraph an attribute line is text, as is a term outside a description list (C2-B-014 to C2-B-019).
            if (heading != null || div != null || THEMATIC_BREAK.matches(line) ||
                (markersAllowed && SPACED_BREAK.matches(line)) ||
                (!paragraphOpen && ATTRIBUTE_LINE.matches(line)) ||
                (term && (!paragraphOpen || termColumn in 0..indent(line)))
            ) {
                heading?.let {
                    spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.HEADING_MARKER)
                    inlineFrom(it.range.last + 1, false)
                    openHeadingAt(it.range.last + 1)
                }
                if (heading == null) isHeading = false
                if (term) inlineFrom(line.indexOf("::") + 2, false)
                div?.let { spans += Span(range(lineStart, it.groups[1]!!.range), CarveColors.DIV_MARKER) }
                // A flush-left body stays in a div that a `+` attaches, so that div has no owner.
                if ((index == attachedLine || index == quotedLine) && div != null) prune(outer, line)
                if (div != null) {
                    divs.track(outer, line, div.groupValues[1].length)
                    // A `+` inside a div that a `+` attached is text.
                    if (index == attachedLine || index == quotedLine) region.divs = minOf(region.divs, divs.size)
                }
                paragraphOpen = false
                // A term goes on over indented lines as a heading does.
                headingColumn = if (heading != null || (term && index != attachedLine)) indent(line) else -1
                if (!line[0].isWhitespace()) {
                    if (region.item < 0 && index != quotedLine) outer.clear()
                    if (region.item < 0 || heading != null) inList = false
                }
                continue
            }

            // List markers and a lone `+` do not interrupt a paragraph; inside a list they
            // start a sibling or nested item, or continue the item.
            val bullet = BULLET.find(line)
            val ordered = ORDERED.find(line)
            if (markersAllowed && (bullet != null || ordered != null)) {
                hideMarks(0)
                if (caret == null) bullet?.let { m ->
                    val chain = m.groups[2]!!.range
                    for (i in chain.first..chain.last) {
                        if (line[i] == '-' || line[i] == '*') {
                            spans += Span(TextRange(lineStart + i, lineStart + i + 1), CarveColors.LIST_MARKER)
                        }
                    }
                }
                ordered?.let { spans += Span(range(lineStart, it.groups[2]!!.range), CarveColors.LIST_MARKER) }
                val state = CarveItemSyntax.items(line).lastOrNull()?.state ?: -1
                if (caret == null && state >= 0) {
                    spans += Span(TextRange(lineStart + state, lineStart + state + 1), CarveColors.task(line[state]))
                }
                inList = true
                heldItem = -1
                if (indent(line) == 0 && markerStyle(line)?.continues(region.aroundStyle) == true) region.aroundStyle = null
                // Items nested in the attached block, or in a quote's list, go on as any other.
                if (region.item >= 0) region.close(divs.size)
                if (!quotedList) region.inQuote = false
                val textAt = itemTextStart(line)
                val itemText = line.substring(textAt)
                skipComment(itemText)
                val itemDiv = DIV.find(itemText)
                if (itemDiv != null) divs.track(outer, itemText, itemDiv.groupValues[1].length)
                val itemTerm = DESCRIPTION_TERM.containsMatchIn(itemText)
                if (itemTerm) termColumn = column(line, textAt)
                else if (outer.size == 1 || indent(line) <= termColumn) termColumn = -1
                val itemHeading = HEADING.containsMatchIn(itemText)
                if (itemDiv == null) inlineFrom(textAt, false)
                if (itemHeading || itemTerm) headingColumn = column(line, textAt)
                if (itemHeading) openHeadingAt(textAt) else isHeading = false
                val itemQuote = QUOTE_PREFIX.find(itemText)
                val quotedText = itemQuote?.let { itemText.substring(it.range.last + 1) }
                if (quotedText != null && takesCaption(quotedText)) captionBelow(itemQuote.value.count { it == '>' })
                else if (itemQuote != null || takesCaption(itemText)) captionBelow()
                region.quotedTerm = quotedText != null && DESCRIPTION_TERM.containsMatchIn(quotedText)
                paragraphOpen = opensParagraph(itemText)
                proseOpen = false
                // Its own text takes a `+` again.
                attachedProse = false
                proseDepth = itemQuote?.value?.count { it == '>' } ?: 0
                region.quoteHost = itemQuote != null && !region.quotedTerm
                continue
            }
            // Paragraph text. After a blank line or a div opener, a line left of the items ends the list.
            if (!paragraphOpen && divs.isEmpty && !region.open && REFERENCE.containsMatchIn(line)) {
                inList = false
                // Indented lines go on with an abbreviation as they do with a heading.
                if (line[0] == '*') { headingColumn = 0; isHeading = false }
                continue
            }
            val standalone = !paragraphOpen && isStandalone(line)
            // A `+` right below an item's heading, table or attributes still belongs to the item.
            val plusInItem = lonePlus != null && (openHeading >= 0 || plusAttaches) && !plusBelowTerm && !line[0].isWhitespace() &&
                followerAttaches(lines, index + 1, 0, indent(line), listOk = true)
            if (plusInItem && plusAttaches && index != quotedLine) inList = true
            val leftOfItems = !line[0].isWhitespace() || outer.none { it.list }
            if (!paragraphOpen && !plusInItem && index != attachedLine && leftOfItems) inList = false
            proseOpen = proseOpen || (!paragraphOpen && !inList && (definition == null || proseDefinition))
            headingColumn = if (inHeading) openHeading else -1
            if (inHeading) headingLine(0)
            val defines = definition != null && !proseDefinition
            inlineFrom(if (defines) definition!!.range.last + 1 else 0, textGoesOn && !defines)
            if (!textGoesOn && CAPTIONED_LINE.matches(line)) captionBelow()
            paragraphOpen = !inHeading && !standalone
            if (index == attachedLine) attachedProse = true
            if (definition != null && !proseDefinition) {
                // A definition may hold a list, or a div, which leaves no paragraph open.
                inList = outer.any { it.list }
                val content = line.substring(definition.range.last + 1)
                val held = content.substring(itemTextStart(content).coerceAtLeast(0))
                proseDepth = QUOTE_PREFIX.find(held)?.value?.count { it == '>' } ?: 0
                // A footnote label takes a space behind it.
                val separated = content.startsWith(' ') || !line.startsWith('[')
                val heldHeading = if (separated) HEADING.find(held) else null
                if (separated && !opensParagraph(held)) paragraphOpen = false
                if (separated) skipComment(held)
                if (heldHeading != null) {
                    val textAt = line.length - held.length
                    headingColumn = column(line, textAt)
                    spans += Span(range(lineStart + textAt, heldHeading.groups[1]!!.range), CarveColors.HEADING_MARKER)
                    openHeadingAt(textAt + heldHeading.value.length, defines = true)
                }
                if (takesCaption(held)) captionBelow()
                DIV.find(held)?.let {
                    divs.track(outer, held, it.groupValues[1].length)
                    paragraphOpen = false
                }
            }
        }
        return spans
    }

    private data class Fence(
        val run: String,
        val depth: Int,
        val markers: List<Span>,
        val owners: List<Int?> = emptyList(),
    ) {
        // Every quote starts a fresh coordinate system. Keep the enclosing stack
        // intact while tracking markers in the new quote body.
        fun withOwners(body: String, initial: Int, outer: ArrayList<Box>, quoted: ArrayList<Box>): Fence {
            val boundaries = MutableList<Int?>(depth + 1) { null }
            boundaries[0] = outer.lastOrNull()?.marker
            var start = 0
            var level = initial
            for (marker in markers) {
                val quote = marker.key == CarveColors.QUOTE_MARKER
                if (!quote && marker.key != CarveColors.FENCE_MARKER) continue
                val owners = if (level == 0) outer else quoted
                val segment = body.substring(start, marker.range.endOffset)
                track(owners, segment, false, true, HashSet())
                boundaries[level] = owners.lastOrNull()?.marker
                if (quote) {
                    quoted.clear()
                    level++
                    start = marker.range.endOffset + 1
                }
            }
            return copy(owners = boundaries)
        }

        fun bodyOffset(line: String, actualDepth: Int): Int? {
            if (actualDepth < depth) return null
            var start = 0
            for (level in owners.indices) {
                val owner = owners[level]
                if (owner != null && !pastMarker(line, start, owner)) return null
                if (level < depth) start = afterQuote(line, start)
            }
            return start
        }
    }

    private fun openFence(body: String, depth: Int, opens: Boolean, definition: Boolean): Fence? {
        var at = body.indexOfFirst { !it.isWhitespace() }
        var levels = depth
        val markers = ArrayList<Span>()
        while (opens && at in body.indices) {
            val step = CarveItemSyntax.stepAt(body, at) ?: break
            when (step.kind) {
                Kind.QUOTE -> { levels++; markers += Span(range(0, step.marker), CarveColors.QUOTE_MARKER) }
                Kind.DEFINITION -> if (!definition || markers.isNotEmpty()) break
                Kind.ITEM -> {
                    markers += Span(range(0, step.marker), CarveColors.LIST_MARKER)
                    if (step.state >= 0) markers += Span(TextRange(step.state, step.state + 1), CarveColors.task(body[step.state]))
                }
            }
            at = step.next
        }
        val tail = body.substring(at)
        val run = FENCE.find(tail)?.groups?.get(2) ?: return null
        if (!FENCE_OPEN_INFO.matches(tail)) return null
        markers += Span(range(at, run.range), CarveColors.FENCE_MARKER)
        return Fence(run.value, levels, markers)
    }

    /** A nested list needs no blank line above it when its marker is a bullet or has the value 1 (C2-B-015). */
    private fun startsNestedList(line: String): Boolean =
        BULLET.containsMatchIn(line) || ORDERED.find(line)?.let {
            val value = it.groupValues[2].dropLast(1)
            value.trimStart('0') == "1" || value.lowercase() in setOf("", "a", "i")
        } == true

    /** Whether [text] is paragraph text behind its quote marks and list markers, so that the paragraph may go on below it. */
    private fun opensParagraph(text: String): Boolean {
        var at = text.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
        while (true) at = CarveItemSyntax.stepAt(text, at)?.takeIf { it.kind != Kind.DEFINITION }?.next ?: break
        val block = text.substring(at)
        return !(HEADING.containsMatchIn(block) || DIV.containsMatchIn(block) || DESCRIPTION_TERM.containsMatchIn(block) ||
            ATTRIBUTE_LINE.matches(block) || isStandalone(block) || TABLE_ROW.containsMatchIn(block) || THEMATIC_BREAK.matches(block) || COMMENT_LINE.containsMatchIn(block))
    }

    /** Whether [line] is a block of its own: a snippet use, an include or a leaf extension `::name[label]` (C2-B-239). */
    private fun isStandalone(line: String): Boolean {
        if (DIRECTIVE.matches(line)) return true
        var at = LEAF_OPEN.find(line)?.range?.last?.plus(1) ?: return false
        var depth = 1
        while (depth > 0) {
            when (line.getOrNull(at) ?: return false) {
                '\\' -> at++
                '[' -> depth++
                ']' -> depth--
                '`' -> {
                    val run = BACKTICKS.matchAt(line, at)!!.value
                    at = BACKTICKS.findAll(line, at + run.length).firstOrNull { it.value == run }?.range?.last ?: (at + run.length - 1)
                }
            }
            at++
        }
        return at <= line.length && LEAF_END.matchesAt(line, at)
    }

    /** Whether [text], the first line of a block, takes a caption on the line below. */
    private fun takesCaption(text: String): Boolean = TABLE_ROW.containsMatchIn(text) || CAPTIONED_LINE.matches(text)

    private fun isItem(line: String): Boolean = BULLET.containsMatchIn(line) || ORDERED.containsMatchIn(line)

    /** The part of a list marker that the items of one list share, or null when [line] has none. */
    private fun markerStyle(line: String): MarkerStyle? =
        (BULLET.find(line) ?: ORDERED.find(line))?.let { MarkerStyle.of(it.groupValues[2]) }

    /**
     * The parts of an item line in front of its last marker, the box of an ordered item in front of another
     * block, and attributes in front of a block other than a term or in a quote. The grammar reads none of them, so they are blanked for
     * it. The markers and boxes among them are colored here.
     */
    private fun unreadMarks(line: String, marks: List<CarveItemSyntax.Step>, quoted: Boolean): List<IntRange> {
        val last = marks.lastOrNull() ?: return emptyList()
        val hidden = ArrayList<IntRange>()
        val before = marks.dropLast(1)
        val blockFollows = line.getOrNull(last.next)?.let { it in BLOCK_STARTS } == true
        // The grammar takes only spaces between attributes and the next marker.
        val tabBehindAttrs = before.any { !it.attrs.isEmpty() } && line.indexOf('\t') in 0 until last.marker.first
        if (before.isNotEmpty() && (last.isOrdered(line) || tabBehindAttrs || before.any { it.isOrdered(line) || it.state >= 0 })) {
            hidden += before.first().marker.first until last.marker.first
        }
        // Without the attributes the grammar would misread a fence below a term.
        val term = line.startsWith("::", last.next) && !line.startsWith(":::", last.next)
        if (!term) for (mark in marks) {
            if (mark.attrs.isEmpty() || (!quoted && mark === last && !blockFollows)) continue
            hidden += mark.attrs
            if (mark.state >= 0) hidden += mark.state - 1..mark.state + 1
        }
        if (last.state >= 0 && last.isOrdered(line) && blockFollows) {
            hidden += last.state - 1..last.state + 1
        }
        return hidden
    }

    private fun CarveItemSyntax.Step.isOrdered(line: String) = line[marker.first] !in "-*"

    /** The colors of the marks that [unreadMarks] hides. */
    private fun unreadSpans(line: String, marks: List<CarveItemSyntax.Step>, hidden: BitSet): List<Span> = marks.flatMap { mark ->
        val spans = ArrayList<Span>()
        if (hidden[mark.marker.first]) spans += Span(range(0, mark.marker), CarveColors.LIST_MARKER)
        if (mark.state >= 0 && hidden[mark.state]) {
            spans += Span(TextRange(mark.state - 1, mark.state), KEYWORD)
            spans += Span(TextRange(mark.state, mark.state + 1), CarveColors.task(line[mark.state]))
            spans += Span(TextRange(mark.state + 1, mark.state + 2), KEYWORD)
        }
        spans
    }

    /** Offset of an item's text on its marker line, past every list marker and task box. */
    private fun itemTextStart(line: String): Int =
        CarveItemSyntax.items(line).lastOrNull()?.next ?: line.indexOfFirst { it != ' ' && it != '\t' }

    /**
     * Offset of a first-block `+` that closes a run of openers on [line], or null. A quote prefix
     * that only continues the quote above is not an opener; that `+` is a separate-line marker.
     */
    private fun firstBlockPlus(line: String, depth: Int, prevDepth: Int, noContainer: Boolean, inParagraph: Boolean): Int? {
        val m = FIRST_BLOCK_PLUS.find(line) ?: return null
        val plus = m.groups[1]!!.range.first
        val head = line.substring(0, plus)
        val lead = head.indexOfFirst { it != ' ' && it != '\t' }
        val onlyQuotes = head.all { it == ' ' || it == '\t' || it == '>' }
        if (onlyQuotes && depth in 1..prevDepth) return null
        // An indented `>` with nothing open is paragraph text, not a quote.
        if (head[lead] == '>' && lead > 0 && noContainer) return null
        // A list marker cannot interrupt a paragraph.
        if (inParagraph && head[lead] != '>' && head[lead] != ':' && head[lead] != '[') return null
        if (Regex("""^[ \t]*$ORDERED_MARK[ \t]+\[""").containsMatchIn(head)) return null
        return plus
    }

    /**
     * Applies [text]'s openers to [stack]; collects the columns of its `>` markers into [quotes].
     * Without [opens] a list marker cannot interrupt the open paragraph, so the line is text.
     */
    private fun track(stack: ArrayList<Box>, text: String, lazy: Boolean, opens: Boolean, quotes: MutableSet<Int>) {
        var i = 0
        while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
        if (i >= text.length) return
        val indent = column(text, i)
        var first = true
        // Column of the item around the quote that this line opens.
        var holder: Int? = null
        var at = indent
        while (opens && i < text.length) {
            val step = CarveItemSyntax.stepAt(text, i) ?: break
            val definition = step.kind == Kind.DEFINITION
            val footnote = definition && text[i] == '['
            // A footnote starts only at column 0.
            if (at > 0 && footnote) break
            val next = step.next
            val content = column(text, next, i, at)
            if (step.kind == Kind.QUOTE) {
                if (first) prune(stack, text)
                quotes += at
                if (holder == null) holder = stack.lastOrNull()?.marker ?: -1
            } else {
                var style = if (definition) null else MarkerStyle.of(text.substring(step.marker))
                // A list keeps the style of its first item.
                if (first) while (stack.isNotEmpty() && stack.last().marker >= at) {
                    val ended = stack.removeAt(stack.size - 1)
                    if (ended.marker == at && style?.continues(ended.style) == true) style = ended.style
                }
                stack += Box(at, content, !definition, footnote, style, holder ?: at)
            }
            first = false
            i = next
            while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
            at = column(text, i, next, content)
        }
        if (first) {
            val top = stack.lastOrNull() ?: return
            if (lazy && indent < top.content) return
            while (stack.isNotEmpty() && stack.last().marker >= indent) stack.removeAt(stack.size - 1)
        }
    }

    /** Whether [line] is blank apart from quote marks; a `+` below it attaches nothing. */
    private fun emptyAbove(line: String): Boolean = line.all { it == '>' || it == ' ' || it == '\t' }

    /** True when a quote deeper than [depth] is still open above [index], through lazy lines. */
    private fun deeperQuoteOpen(lines: List<Pair<String, Int>>, index: Int, depth: Int): Boolean {
        var j = index - 1
        while (j >= 0 && lines[j].first.isNotBlank()) {
            val line = lines[j].first
            val d = QUOTE_PREFIX.find(line)?.value?.count { it == '>' } ?: 0
            if (d > depth) return true
            val body = line.substring(quotePrefixEnd(line, d)).trimStart()
            if (body.isEmpty() || LAZY_BREAKER.containsMatchIn(body)) return false
            j--
        }
        return false
    }

    /** True when line [next] carries a block that starts at [col] under the same quote depth. */
    private fun followerAttaches(
        lines: List<Pair<String, Int>>, next: Int, depth: Int, col: Int, listOk: Boolean = false, deeperOk: Boolean = false,
    ): Boolean {
        var at = next
        while (depth == 0 && at < lines.size && COMMENT_LINE.containsMatchIn(lines[at].first)) at++
        if (at >= lines.size) return false
        val line = lines[at].first
        if (line.isBlank()) return false
        val prefix = QUOTE_PREFIX.find(line)
        val d = prefix?.value?.count { it == '>' } ?: 0
        val text = if (depth > 0) {
            // A deeper quote line at the marker's column is a quote the `+` attaches.
            if (d < depth || (d > depth && !deeperOk)) return false
            line.substring(quotePrefixEnd(line, depth))
        } else line
        val start = text.indexOfFirst { it != ' ' && it != '\t' }
        if (start < 0 || column(text, start) != col) return false
        // A list item right below at the marker's column is a sibling; the `+` attaches nothing.
        return listOk || at > next || (BULLET.find(text) == null && ORDERED.find(text) == null)
    }

    /**
     * Whether a first-block `+` at [plus] on [line] stays a marker. After a list item or a
     * description it always does (a refused follower leaves the item empty). After a quote it needs
     * a non-list block at column 0, the line's own column or the innermost quote's column when the
     * run starts with an item; after a
     * footnote label, a block other than a column-0 list. Otherwise it is text.
     */
    private fun firstBlockFollower(lines: List<Pair<String, Int>>, next: Int, line: String, hostDepth: Int, plus: Int): Boolean {
        val depth = hostDepth
        val host = if (depth > 0) quotePrefixEnd(line, depth) else 0
        val head = line.substring(host, plus)
        var i = head.indexOfFirst { it != ' ' && it != '\t' }
        if (i < 0) return false
        val lead = column(head, i)
        var quoteCol = -1
        var lastKind = 0
        var firstKind = 0
        var quotes = 0
        var footnote = false
        while (i < head.length) {
            val m = OPENER_STEP.matchAt(head, i) ?: break
            val kind = (1..4).first { m.groups[it] != null }
            if (firstKind == 0) firstKind = kind
            // The innermost quote's column counts only when the run starts with an item or description.
            if (kind == 3 && firstKind != 3) quoteCol = column(head, i)
            if (kind == 3) quotes++
            lastKind = kind
            footnote = lastKind == 4 && m.groups[4]!!.value.startsWith("[^")
            i = m.range.last + 1
            while (i < head.length && (head[i] == ' ' || head[i] == '\t')) i++
        }
        if (lastKind != 3 && !footnote) return true
        if (next >= lines.size) return false
        val follow = lines[next].first
        if (follow.isBlank()) return false
        val prefix = QUOTE_PREFIX.find(follow)
        val d = prefix?.value?.count { it == '>' } ?: 0
        // A line that reaches the quote this run opened continues it, so the `+` is its text.
        if (firstKind == 3 && follow[0] == '>' && d >= depth + quotes) return false
        val text: String
        if (d >= depth) {
            text = if (depth > 0) follow.substring(quotePrefixEnd(follow, depth)) else follow
        } else {
            // Inside a host quote, an unprefixed block at document column 0 still attaches.
            if (follow[0] == ' ' || follow[0] == '\t') return false
            text = follow
        }
        val start = text.indexOfFirst { it != ' ' && it != '\t' }
        if (start < 0) return false
        val col = column(text, start)
        val isList = BULLET.find(text) != null || ORDERED.find(text) != null
        if (footnote) return !(isList && col == 0)
        return !isList && (col == 0 || col == lead || col == quoteCol)
    }

    private fun range(lineStart: Int, r: IntRange): TextRange =
        TextRange(lineStart + r.first, lineStart + r.last + 1)

    /** Unescaped pipes outside code spans. A backtick run without a closing run of its length is text (C2-I-017). */
    private fun cellPipes(row: String): List<Int> {
        val runs = BACKTICKS.findAll(row).map { it.range }.toList()
        val runsOfLength = HashMap<Int, ArrayDeque<Int>>()
        runs.forEachIndexed { index, run -> runsOfLength.getOrPut(run.count()) { ArrayDeque() }.addLast(index) }
        val pipes = ArrayList<Int>()
        var at = 0
        var next = 0
        while (at < row.length) {
            if (next < runs.size && at == runs[next].first) {
                val same = runsOfLength.getValue(runs[next].count())
                while (same.isNotEmpty() && same.first() <= next) same.removeFirst()
                if (same.isNotEmpty()) next = same.first()
                at = runs[next].last + 1
                next++
                continue
            }
            if (row[at] == '|' && !escaped(row, at)) pipes += at
            at++
        }
        return pipes
    }

    /** An odd number of backslashes escapes the character behind them. */
    private fun escaped(row: String, at: Int): Boolean {
        var from = at
        while (from > 0 && row[from - 1] == '\\') from--
        return (at - from) % 2 == 1
    }

    /** Splits into (lineText, absoluteStartOffset) pairs; newline handling is `\n`-based. */
    private fun splitKeepingOffsets(text: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var start = 0
        var i = 0
        while (i <= text.length) {
            if (i == text.length || text[i] == '\n') {
                out += (if (i > start && text[i - 1] == '\r') text.substring(start, i - 1) else text.substring(start, i)) to start
                start = i + 1
            }
            i++
        }
        return out
    }
}
