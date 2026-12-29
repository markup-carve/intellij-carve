package org.markupcarve.carve.highlight

/**
 * What the items of one list share: the [kind] of their markers (`-`, `*`, `1`, or `a` and `i` for letters and
 * Roman numerals, in the case of the marker) and the [delimiter] after them.
 */
internal data class MarkerStyle(val kind: Char, val delimiter: Char, private val either: Boolean = false) {
    /** Whether a marker of this style goes on with a list of the style [list]. A lone Roman digit fits both letter kinds. */
    fun continues(list: MarkerStyle?): Boolean = list != null && delimiter == list.delimiter &&
        (kind == list.kind || (either && list.kind.isLetter() && kind.isLowerCase() == list.kind.isLowerCase()))

    companion object {
        fun of(marker: String): MarkerStyle {
            val first = marker[0]
            if (first == '-' || first == '*') return MarkerStyle(first, first)
            if (!first.isLetter()) return MarkerStyle('1', marker.last())
            val value = marker.dropLast(1).lowercase()
            val kind = if (value.length > 1 || value == "i") 'i' else 'a'
            val either = value.length == 1 && value[0] in "ivxlcdm"
            return MarkerStyle(if (first.isLowerCase()) kind else kind.uppercaseChar(), marker.last(), either)
        }
    }
}

/** An open container: the column of its marker, the column its content starts at, and the marker style of a list item. */
internal data class Box(
    val marker: Int, val content: Int, val list: Boolean = true, val footnote: Boolean = false, val style: MarkerStyle? = null,
    /** Column of the innermost item outside the quote that this one stands in; its own one outside a quote. */
    val holder: Int = marker,
)

/** The open divs of a document, innermost last. A div ends with the container it opened in. */
internal class OpenDivs {
    /** A colon count, and the container the div opened in with that one's index, -1 for none. */
    private class Div(val run: Int, val at: Int, val owner: Box?)

    private val open = ArrayList<Div>()

    val size get() = open.size
    val isEmpty get() = open.isEmpty()
    val openAtRoot get() = open.isNotEmpty() && open[0].owner == null
    val innermostOwner get() = open.lastOrNull()?.owner

    /** Drops the divs whose container has ended. An equal sibling item is another container. True when one went. */
    fun dropEnded(boxes: List<Box>): Boolean {
        val before = open.size
        while (open.isNotEmpty() && open.last().let { it.owner != null && boxes.getOrNull(it.at) !== it.owner }) {
            open.removeAt(open.lastIndex)
        }
        return open.size < before
    }

    /** Whether a div is open in the container at [index] of [boxes] or in one inside it. */
    fun openIn(boxes: List<Box>, index: Int): Boolean {
        dropEnded(boxes)
        return open.isNotEmpty() && open.last().at >= index
    }

    /**
     * A bare run closes the innermost div when it is at least as long and that div opened in the
     * same container; any other div line opens one.
     */
    fun track(boxes: List<Box>, line: String, run: Int) {
        dropEnded(boxes)
        val owner = boxes.lastOrNull()
        val last = open.lastOrNull()
        if (last != null && last.owner === owner && run >= last.run && line.trim().all { it == ':' }) {
            open.removeAt(open.lastIndex)
        } else {
            open += Div(run, boxes.lastIndex, owner)
        }
    }
}

/** The block that a lone `+` attached above, and the quote above that a `+` can attach to. */
internal class PlusRegion {
    /** The `+` attached the block above, so a `+` in its paragraph is text. */
    var open = false
    /** Marker column of the item that it attached to, -1 when none. A marker there or left of it is a sibling. */
    var item = -1
    /** Marker column of the item around that one, -1 when none. */
    var parent = -1
    /** The marker style of that item. */
    var style: MarkerStyle? = null
    /** It attached a description list, and the text and quotes below that still belong to the item. */
    var term = false
    /** The innermost open container is a quote or an item in one, so a `+` attaches to it, a list included. */
    var quoteHost = false
    /** That quote has a term, whose descriptions may follow. */
    var quotedTerm = false
    /** The depth of that quote. */
    var quoteDepth = 0
    /** The marker style of a list that a `+` attached to a quote outside every item. */
    var quotedStyle: MarkerStyle? = null

    /** The number of open divs from which on a `+` is text, because it stands in a div that a `+` attached. */
    var divs = Int.MAX_VALUE

    /** The item that the `+` attached to, while the block it attached goes on. */
    var host: Box? = null
    /** The item around the host. */
    var hostParent: Box? = null
    /** The `+` attached the block to a quote. */
    var inQuote = false
    /** The block is attached to an item in a quote that an item holds, and so takes a nested list. */
    var nests = false
    /** Marker column of the item that a list is attached to, -1 when none. */
    var listColumn = -1
    /** The marker style of that list where the item's own differs, so that its items are no siblings of that item. */
    var listStyle: MarkerStyle? = null
    /** The marker style of that item, which takes siblings again below the list. */
    var aroundStyle: MarkerStyle? = null

    fun inAttachedDiv(openDivs: Int) = openDivs >= divs

    /** Ends the attached block, and leaves the quote above. An attached div goes on while it is among the [openDivs]. */
    fun close(openDivs: Int = 0) {
        if (!inAttachedDiv(openDivs)) { host = null; hostParent = null }
        open = false; item = -1; inQuote = false; nests = false; listColumn = -1; listStyle = null
    }

    /**
     * Whether a marker at [column], not right of [item], opens an item. Below an open paragraph it goes on with the
     * list of that item, or it starts a [nested] one, which a description list takes only right of its own column 0.
     */
    fun allows(column: Int, marker: MarkerStyle?, inParagraph: Boolean, nested: Boolean): Boolean =
        !inParagraph || (marker != null && (marker.continues(style) || marker.continues(aroundStyle)) && column > parent) ||
            (nested && (!term || column > 0))

    /** Forgets all but the divs, which end on their own. */
    fun clear(openDivs: Int = 0) {
        close(openDivs); parent = -1; style = null; term = false
        quoteHost = false; quotedTerm = false; quotedStyle = null
    }
}

/** Closes the containers whose marker is not left of the text of [line]. */
internal fun prune(stack: ArrayList<Box>, line: String) {
    val at = line.indexOfFirst { it != ' ' && it != '\t' }
    if (at < 0) return
    val indent = column(line, at)
    while (stack.isNotEmpty() && stack.last().marker >= indent) stack.removeAt(stack.lastIndex)
}

internal fun indent(text: String): Int =
    column(text, text.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0))

/** Column of [index] in [text], tabs expanded to the next multiple of four (PART 7). */
internal fun column(text: String, index: Int, from: Int = 0, initial: Int = 0): Int {
    var col = initial
    for (i in from until index) col = if (text[i] == '\t') (col / 4 + 1) * 4 else col + 1
    return col
}

internal fun pastMarker(line: String, start: Int, marker: Int): Boolean {
    var at = start
    while (at < line.length && (line[at] == ' ' || line[at] == '\t')) at++
    return at == line.length || column(line, at, start) > marker
}

/** Offset just past the first [levels] `>` markers of a quoted line. */
internal fun quotePrefixEnd(line: String, levels: Int): Int {
    var i = 0
    repeat(levels) { i = afterQuote(line, i) }
    return i
}

internal fun afterQuote(line: String, start: Int): Int {
    var i = start
    while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
    if (line.getOrNull(i) != '>') return start
    return i + if (line.getOrNull(i + 1) == ' ') 2 else 1
}
