package org.markupcarve.carve.lsp

import com.google.gson.JsonElement
import org.markupcarve.carve.highlight.CarveMarkerScanner
import java.net.URI
import java.nio.file.Path

internal enum class LinkView(val command: String, val title: String) {
    BACKLINKS("carve.backlinks", "Backlinks"),
    GRAPH("carve.workspaceGraph", "Document Graph");

    fun arguments(uri: String) = if (this == BACKLINKS) listOf(uri) else emptyList()

    fun rows(reply: JsonElement, base: Path?): List<LinkRow> {
        fun label(uri: String): String {
            val path = localPath(uri) ?: return uri
            return if (base != null && path.startsWith(base)) base.relativize(path).toString() else path.toString()
        }
        if (this == BACKLINKS) {
            return reply.asJsonArray.map {
                val edge = LinkEdge.read(it)
                LinkRow("${label(edge.from)}  ·  ${edge.kind.wire}  ${edge.key}", edge.from, edge)
            }
        }
        val graph = reply.asJsonObject
        val outgoing = graph["edges"].asJsonArray.map(LinkEdge::read).groupBy { it.from }
        return buildList {
            for (document in graph["documents"].asJsonArray) {
                val uri = document.asString
                add(LinkRow(label(uri), uri))
                for (edge in outgoing[uri].orEmpty()) {
                    val target = edge.to?.let(::label) ?: "unresolved"
                    val text = "    ↳ ${edge.kind.wire}  ${edge.key} → $target"
                    add(LinkRow(text, edge.to ?: uri, edge.takeIf { it.to == null }))
                }
            }
        }
    }
}

internal fun localPath(uri: String): Path? = try {
    Path.of(URI.create(uri).also { require(it.scheme.equals("file", true)) })
} catch (_: IllegalArgumentException) {
    null
}

internal data class LinkRow(val label: String, val uri: String, val source: LinkEdge? = null) {
    override fun toString() = label
}

internal enum class LinkKind(val wire: String) {
    LINK("document-link"), ASSET("asset"), INCLUDE("include"), CITATION("citation"), REFERENCE("reference")
}

private const val SCAN_LIMIT = 4096
private val WHITESPACE = Regex("\\s+")
private const val CITE_LIMIT = 1024
private val SOFT_BREAK = Regex("""[ \t]*\n[ \t]*""")
private val BIBLIOGRAPHY = Regex("""(?ms)^ {0,3}(:{3,})[ \t]*(?:references|bibliography)\b.*?^ {0,3}\1[ \t]*$""")

internal data class LinkEdge(val from: String, val to: String?, val kind: LinkKind, val key: String) {
    companion object {
        fun read(value: JsonElement): LinkEdge {
            val edge = value.asJsonObject
            return LinkEdge(
                edge["from"].asString,
                edge["to"]?.takeUnless { it.isJsonNull }?.asString,
                LinkKind.entries.first { it.wire == edge["kind"].asString },
                edge["key"].asString,
            )
        }
    }

    // The server deduplicates by kind/from/to/key and sends no range. Find the first use in live text,
    // skipping the regions the server's index skips. Runs off the EDT.
    // markup-carve/carve-lsp#796 asks for the range on the edge, which would replace this matching.
    fun offset(text: CharSequence): Int {
        if (key.isEmpty()) return 0
        val source = text.toString()
        val k = Regex.escape(key)
        val excluded = Excluded(source)
        val cites = if (kind == LinkKind.CITATION) citeSpans(source, excluded) else SortedRanges(emptyList())
        // A self edge prefers file-local uses; footnotes and link references never leave their document,
        // and an unresolved edge never names a use whose local definition exists.
        val (preferred, rest) = when (kind) {
            LinkKind.LINK -> targets(source, image = false) to emptyList()
            LinkKind.ASSET -> targets(source, image = true) to emptyList()
            LinkKind.INCLUDE -> uses(source, """\{\{\s*(?:"($k)"|'($k)'|($k)(?=[\s}|]))""") to emptyList()
            LinkKind.CITATION -> citations(source, cites) +
                uses(source, """\[[^\[\]\n]*?@($k)(?![\p{L}\p{N}_:.+\-])(?=[^\[\]\n]*])""")
                    .filterNot { definition(source, it) || cites.find(it) != null } to emptyList()
            LinkKind.REFERENCE -> {
                val anchors = uses(source, """</#($k)>""") + fragments(source) +
                    uses(source, """\{\{\s*\$($k)(?=[\s}|])""")
                val local = uses(source, """\[\^($k)]""").filterNot { definition(source, it) }
                    .takeUnless { to == null && Regex("""(?m)^ {0,3}\[\^$k]:""").containsMatchIn(source) }.orEmpty() +
                    labels(source).takeUnless { to == null && labelDefined(source) }.orEmpty()
                when (to) {
                    from -> local to anchors
                    null -> (local + anchors) to emptyList()
                    else -> anchors to emptyList()
                }
            }
        }
        if (preferred.isEmpty() && rest.isEmpty()) return 0
        fun first(candidates: List<Int>) = candidates.sorted().firstOrNull { (cites.find(it) ?: it) !in excluded }
        return first(preferred) ?: first(rest)
            // The server scans file dependencies in raw text, fenced examples included.
            ?: preferred.minOrNull()?.takeIf { kind == LinkKind.LINK || kind == LinkKind.ASSET || kind == LinkKind.INCLUDE }
            ?: 0
    }

    // `:cite[...]` spans in one forward pass; an opener in verbatim text, escaped or inside a
    // references or bibliography directive is no use and cannot swallow a later citation.
    private fun citeSpans(text: String, excluded: Excluded): SortedRanges {
        val directives = SortedRanges(BIBLIOGRAPHY.findAll(text).map { it.range }.toList())
        val spans = ArrayList<IntRange>()
        var from = 0
        while (true) {
            val open = text.indexOf(":cite[", from)
            if (open < 0) break
            val close = text.indexOf(']', open).takeIf { it >= 0 && it - open <= CITE_LIMIT }
            if (close == null || escaped(text, open) || open in excluded || directives.find(open) != null) {
                from = open + 1
                continue
            }
            spans += open..close
            from = close + 1
        }
        return SortedRanges(spans)
    }

    // `[text](#key)`: the opening bracket must not be escaped.
    private fun fragments(text: String): List<Int> =
        Regex("""]\(#(${Regex.escape(key)})(?=[\s)])""").findAll(text).mapNotNull { match ->
            openingBracket(text, match.range.first)?.takeUnless { escaped(text, it) } ?: return@mapNotNull null
            match.groups[1]?.range?.first
        }.toList()

    private fun labelDefined(text: String) =
        Regex("""(?m)^ {0,3}\[([^\[\]]+)]:""").findAll(text).any { it.groupValues[1].replace(WHITESPACE, " ").trim() == key }

    private fun uses(text: String, pattern: String): List<Int> =
        Regex(pattern).findAll(text).filterNot { escaped(text, it.range.first) }
            .mapNotNull { match -> match.groups.drop(1).firstNotNullOfOrNull { it }?.range?.first }.toList()

    // `[text](key)` or `![alt](key)`: anchor on the target, then walk back to the bracket that opens the text.
    private fun targets(text: String, image: Boolean): List<Int> =
        Regex("""]\((${Regex.escape(key)})(?=[\s)])""").findAll(text).mapNotNull { match ->
            val open = openingBracket(text, match.range.first)?.takeUnless { escaped(text, it) } ?: return@mapNotNull null
            val isImage = open > 0 && text[open - 1] == '!'
            match.groups[1]?.range?.first?.takeIf { isImage == image }
        }.toList()

    private fun openingBracket(text: String, close: Int): Int? {
        var depth = 0
        for (index in close downTo maxOf(0, close - SCAN_LIMIT)) {
            when (text[index]) {
                ']' -> depth++
                '[' -> if (--depth == 0) return index
            }
        }
        return null
    }

    // `:cite[a; *key*]`: the server keys each item by its plain text, so wrapping inline markup is ignored.
    private fun citations(text: String, cites: SortedRanges): List<Int> = cites.ranges.flatMap { span ->
        var start = span.first + ":cite[".length
        text.substring(start, span.last).split(';').mapNotNull { item ->
            val at = start + item.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            start += item.length + 1
            at.takeIf { plain(item) == key }
        }
    }

    // Soft breaks read as one space; only Carve's strong, emphasis and code delimiters are markup.
    private fun plain(item: String): String {
        var value = item.replace(SOFT_BREAK, " ").trim()
        while (value.length >= 2 && value.first() in "*/`" && value.last() == value.first()) {
            value = value.substring(1, value.length - 1).trim()
        }
        return value
    }

    // Full and collapsed references, matched with the server's label normalization (case-sensitive).
    private fun labels(text: String): List<Int> =
        Regex("""]\[([^\[\]]+)]|\[([^\[\]]+)]\[]""").findAll(text).mapNotNull { match ->
            val group = match.groups[1] ?: match.groups[2] ?: return@mapNotNull null
            if (escaped(text, group.range.first - 1)) return@mapNotNull null
            val label = group.value
            if (label.replace(WHITESPACE, " ").trim() != key) return@mapNotNull null
            group.range.first + label.indexOfFirst { !it.isWhitespace() }
        }.toList()

    // `[^key]:` and `[@key]:` define only at a line start indented at most three spaces.
    private fun definition(text: String, at: Int): Boolean {
        val open = text.lastIndexOf('[', at)
        val lineStart = text.lastIndexOf('\n', open) + 1
        val close = text.indexOf(']', at)
        return open - lineStart <= 3 && text.substring(lineStart, open).isBlank() &&
            close >= 0 && text.getOrNull(close + 1) == ':'
    }
}

/** Regions the server does not index: front matter, fenced code, comments and inline code spans. */
private class Excluded(text: String) {
    private val sorted: SortedRanges

    init {
        val ranges = ArrayList(CarveMarkerScanner.verbatimRanges(text))
        val blocks = ranges.toList()
        var block = 0
        var index = 0
        var codeStart = -1
        var codeRun = 0
        while (index < text.length) {
            while (block < blocks.size && blocks[block].last < index) block++
            if (block < blocks.size && index >= blocks[block].first) {
                index = blocks[block].last + 1
                codeStart = -1
                continue
            }
            val char = text[index]
            when {
                char == '\\' && codeStart < 0 -> index += 2
                char == '`' -> {
                    var run = 0
                    val runStart = index
                    while (index < text.length && text[index] == '`') { run++; index++ }
                    if (codeStart < 0) {
                        codeStart = runStart
                        codeRun = run
                    } else if (run == codeRun) {
                        ranges += codeStart until index
                        codeStart = -1
                    }
                }
                char == '\n' && codeStart >= 0 && text.startsWith("\n", index + 1) -> {
                    codeStart = -1
                    index++
                }
                char == '%' && codeStart < 0 && text.startsWith("%%", index) && opensComment(text, index) -> {
                    val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
                    ranges += index until end
                    index = end
                }
                else -> index++
            }
        }
        sorted = SortedRanges(ranges.sortedBy { it.first })
    }

    operator fun contains(at: Int) = sorted.find(at) != null

    // Like the parser: `%%` opens a comment at the start of a line or after whitespace.
    private fun opensComment(text: String, index: Int) = text.getOrNull(index - 1).let { it == null || it.isWhitespace() }
}

/** Non-overlapping ranges in document order, searched by binary search. */
private class SortedRanges(val ranges: List<IntRange>) {
    /** Start of the range holding [at], or null. */
    fun find(at: Int): Int? {
        var low = 0
        var high = ranges.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            when {
                at < ranges[mid].first -> high = mid - 1
                at > ranges[mid].last -> low = mid + 1
                else -> return ranges[mid].first
            }
        }
        return null
    }
}

private fun escaped(text: String, at: Int): Boolean {
    var backslashes = 0
    while (at - backslashes - 1 >= 0 && text[at - backslashes - 1] == '\\') backslashes++
    return backslashes % 2 == 1
}
