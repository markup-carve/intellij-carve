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
                    if (edge.start == null && edge.to != null) {
                        add(LinkRow(text, edge.to))
                    } else {
                        add(LinkRow(text, uri, edge))
                    }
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
private val DIRECTIVE_OPEN = Regex("""^ {0,3}(:{3,})[ \t]*(?:references|bibliography)\b""")
private val LABEL = Regex("""]\[([^\[\]]+)]|\[([^\[\]]+)]\[]""")
private val LABEL_OR_SHORTCUT = Regex("""]\[([^\[\]]+)]|\[([^\[\]]+)]\[]|(?<![\]!])\[([^\[\]]+)](?![\[(:])""")

internal data class LinkStart(val line: Int, val character: Int) {
    // IntelliJ snapshots use LF and count UTF-16 code units, as LSP does for columns.
    fun offset(text: CharSequence): Int {
        var start = 0
        repeat(line) {
            val newline = text.indexOf('\n', start)
            if (newline < 0) return text.length
            start = newline + 1
        }
        val end = text.indexOf('\n', start).takeIf { it >= 0 } ?: text.length
        return start + character.coerceAtMost(end - start)
    }

    companion object {
        fun read(range: JsonElement?): LinkStart? {
            val start = range?.takeIf { it.isJsonObject }?.asJsonObject?.get("start")
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            fun coordinate(name: String): Int? {
                val number = start[name]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
                    ?: return null
                return number.toInt().takeIf { it >= 0 && it.toDouble() == number }
            }
            return LinkStart(coordinate("line") ?: return null, coordinate("character") ?: return null)
        }
    }
}

internal data class LinkEdge(
    val from: String,
    val to: String?,
    val kind: LinkKind,
    val key: String,
    val start: LinkStart? = null,
) {
    companion object {
        fun read(value: JsonElement): LinkEdge {
            val edge = value.asJsonObject
            return LinkEdge(
                edge["from"].asString,
                edge["to"]?.takeUnless { it.isJsonNull }?.asString,
                LinkKind.entries.first { it.wire == edge["kind"].asString },
                edge["key"].asString,
                LinkStart.read(edge["range"]),
            )
        }
    }

    fun offset(text: CharSequence): Int {
        start?.let { return it.offset(text) }
        // Older servers omit ranges. Approximate the first use in live text off the EDT.
        if (key.isEmpty()) return 0
        val source = text.toString()
        val k = Regex.escape(key)
        val excluded = Excluded(source)
        val cites = if (kind == LinkKind.CITATION) CiteSpans(source, excluded) else null
        val (preferred, rest) = when (kind) {
            LinkKind.LINK -> targets(source, image = false) to emptyList()
            LinkKind.ASSET -> targets(source, image = true) to emptyList()
            LinkKind.INCLUDE -> uses(source, """\{\{\s*(?:"($k)"|'($k)'|($k)(?=[\s}|]))""") to emptyList()
            LinkKind.CITATION -> citations(source, requireNotNull(cites)) +
                uses(source, """\[[^\[\]\n]*?@($k)(?![\p{L}\p{N}_:.+\-])(?=[^\[\]\n]*])""")
                    .filterNot { definition(source, it, legacy = true) || cites.all.find(it) != null } to emptyList()
            LinkKind.REFERENCE -> references(source, excluded)
        }
        if (preferred.isEmpty() && rest.isEmpty()) return 0
        fun first(candidates: List<Int>) = candidates.sorted().firstOrNull { (cites?.uses?.find(it) ?: it) !in excluded }
        return first(preferred) ?: first(rest)
            // The server scans file dependencies in raw text, fenced examples included.
            ?: preferred.minOrNull()?.takeIf { kind == LinkKind.LINK || kind == LinkKind.ASSET || kind == LinkKind.INCLUDE }
            ?: 0
    }

    // Footnotes and link references never leave their document. A self edge prefers those with a
    // local definition, an unresolved edge those without one; anchors come after.
    private fun references(source: String, excluded: Excluded): Pair<List<Int>, List<Int>> {
        val k = Regex.escape(key)
        val anchors = uses(source, """</#($k)>""") + fragments(source) + uses(source, """\{\{\s*\$($k)(?=[\s}|])""")
        if (to != null && to != from) return anchors to emptyList()
        val footnoteDefined = Regex("""(?m)^ {0,3}\[\^$k]: [ \t]*\S""").findAll(source).any { it.range.first !in excluded }
        val labelDefined = Regex("""(?m)^ {0,3}\[([^\[\]]+)]:[ \t]+\S""").findAll(source)
            .any { it.range.first !in excluded && it.groupValues[1].replace(WHITESPACE, " ").trim() == key }
        val resolved = to != null
        val footnotes = uses(source, """\[\^($k)]""").filterNot { definition(source, it) }
        val local = footnotes.takeIf { footnoteDefined == resolved }.orEmpty() +
            labels(source, shortcuts = resolved).takeIf { labelDefined == resolved }.orEmpty()
        return local to anchors
    }

    private fun uses(text: String, pattern: String): List<Int> =
        Regex(pattern).findAll(text).filterNot { escaped(text, it.range.first) }
            .mapNotNull { match -> match.groups.drop(1).firstNotNullOfOrNull { it }?.range?.first }.toList()

    // `[text](#key)`: the opening bracket must not be escaped.
    private fun fragments(text: String): List<Int> =
        Regex("""]\(#(${Regex.escape(key)})(?=[\s)])""").findAll(text).mapNotNull { match ->
            val open = openingBracket(text, match.range.first) ?: return@mapNotNull null
            if (escaped(text, open) || open > 0 && text[open - 1] == '!') return@mapNotNull null
            match.groups[1]?.range?.first
        }.toList()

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

    // `:cite[a; *key*]`: the server keys each item by its plain text, so wrapping inline markup is
    // ignored, also when it wraps several items.
    private fun citations(text: String, cites: CiteSpans): List<Int> = cites.uses.ranges.flatMap { span ->
        var start = span.first + ":cite[".length
        var end = span.last
        while (true) {
            while (start < end && text[start].isWhitespace()) start++
            while (end > start && text[end - 1].isWhitespace()) end--
            if (end - start < 2 || text[start] !in "*/`" || text[end - 1] != text[start]) break
            if (text.indexOf(text[start], start + 1) != end - 1) break
            start++
            end--
        }
        text.substring(start, end).split(';').mapNotNull { item ->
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

    // Full and collapsed references, and shortcut ones when a local definition exists, matched with
    // the server's label normalization (case-sensitive).
    private fun labels(text: String, shortcuts: Boolean): List<Int> {
        val pattern = if (shortcuts) LABEL_OR_SHORTCUT else LABEL
        return pattern.findAll(text).mapNotNull { match ->
            val shortcut = if (shortcuts) match.groups[3] else null
            val group = match.groups[1] ?: match.groups[2] ?: shortcut ?: return@mapNotNull null
            if (escaped(text, group.range.first - 1)) return@mapNotNull null
            if (shortcut != null && definition(text, group.range.first)) return@mapNotNull null
            val label = group.value
            if (label.replace(WHITESPACE, " ").trim() != key) return@mapNotNull null
            group.range.first + label.indexOfFirst { !it.isWhitespace() }
        }.toList()
    }

    // `[^key]: ` and `[@key]:` define only at a line start indented at most three spaces; a legacy
    // citation declaration needs no space after the colon.
    private fun definition(text: String, at: Int, legacy: Boolean = false): Boolean {
        val open = text.lastIndexOf('[', at)
        if (open < 0) return false
        var indent = 0
        while (indent <= 3 && open - indent > 0 && text[open - indent - 1] == ' ') indent++
        if (indent > 3 || open - indent > 0 && text[open - indent - 1] != '\n') return false
        val close = text.indexOf(']', at)
        if (close < 0 || text.getOrNull(close + 1) != ':') return false
        return if (legacy) text.getOrNull(open + 1) == '@' else text.getOrNull(close + 2).let { it == null || it.isWhitespace() }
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
        // Once no `%}` follows, no later `{%` can close either.
        var bracedClosers = true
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
                char == '{' && codeStart < 0 && bracedClosers && text.startsWith("{%", index) -> {
                    val close = text.indexOf("%}", index + 2)
                    if (close < 0) {
                        bracedClosers = false
                        index++
                    } else {
                        ranges += index until close + 2
                        index = close + 2
                    }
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

/**
 * `:cite[...]` spans in one forward pass. An opener in verbatim text or escaped is skipped; one that
 * meets a blank line, another opener or the length limit before `]` is unclosed and swallows nothing.
 * [all] keeps spans inside references or bibliography directives, which are no uses but still hide
 * their content from legacy citation matching.
 */
private class CiteSpans(text: String, excluded: Excluded) {
    val all: SortedRanges
    val uses: SortedRanges

    init {
        val directives = bibliographies(text, excluded)
        val every = ArrayList<IntRange>()
        val used = ArrayList<IntRange>()
        var from = 0
        while (true) {
            val open = text.indexOf(":cite[", from)
            if (open < 0) break
            from = open + 1
            if (escaped(text, open) || open in excluded) continue
            val close = closing(text, open + ":cite[".length) ?: continue
            every += open..close
            if (directives.find(open) == null) used += open..close
            from = close + 1
        }
        all = SortedRanges(every)
        uses = SortedRanges(used)
    }

    // References and bibliography directives, found line by line outside verbatim text.
    private fun bibliographies(text: String, excluded: Excluded): SortedRanges {
        val ranges = ArrayList<IntRange>()
        var open = -1
        var run = ""
        var lineStart = 0
        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            if (lineStart !in excluded) {
                val line = text.substring(lineStart, lineEnd)
                if (open < 0) {
                    DIRECTIVE_OPEN.find(line)?.let { open = lineStart; run = it.groupValues[1] }
                } else if (line.trim().let { it.length >= run.length && it.all { c -> c == ':' } }) {
                    ranges += open..lineEnd
                    open = -1
                }
            }
            lineStart = lineEnd + 1
        }
        if (open >= 0) ranges += open until text.length
        return SortedRanges(ranges)
    }

    private fun closing(text: String, start: Int): Int? {
        val limit = minOf(text.length, start + CITE_LIMIT)
        var index = start
        while (index < limit) {
            when {
                text[index] == ']' -> return index
                text.startsWith("\n\n", index) || text.startsWith(":cite[", index) -> return null
            }
            index++
        }
        return null
    }
}
