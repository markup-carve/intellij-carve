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
    // skipping verbatim code as the server's index does. Runs off the EDT.
    fun offset(text: CharSequence): Int {
        if (key.isEmpty()) return 0
        val source = text.toString()
        val k = Regex.escape(key)
        val candidates = when (kind) {
            LinkKind.LINK -> targets(source, image = false)
            LinkKind.ASSET -> targets(source, image = true)
            LinkKind.INCLUDE -> uses(source, """\{\{\s*(?:"($k)"|'($k)'|($k)(?=[\s}|]))""")
            LinkKind.CITATION -> uses(source, """:cite\[(?:[^]\n]*?;)?\s*($k)(?=\s*[;\]])""") +
                uses(source, """\[[^\[\]\n]*?@($k)(?![\p{L}\p{N}_:.+\-])(?=[^\[\]\n]*])""")
                    .filterNot { legacyDefinition(source, it) }
            LinkKind.REFERENCE -> uses(source, """</#($k)>""") +
                uses(source, """\[\^($k)](?!:)""") +
                uses(source, """\]\(#($k)(?=[\s)])""") +
                uses(source, """\{\{\s*\$($k)(?=[\s}|])""") +
                labels(source)
        }
        return candidates.sorted().firstOrNull { !verbatim(source, it) } ?: 0
    }

    private fun uses(text: String, pattern: String): List<Int> =
        Regex(pattern).findAll(text).mapNotNull { match -> match.groups.drop(1).firstNotNullOfOrNull { it }?.range?.first }
            .toList()

    // `[text](key)` or `![alt](key)`: anchor on the target, then walk back to the bracket that opens the text.
    private fun targets(text: String, image: Boolean): List<Int> =
        Regex("""]\((${Regex.escape(key)})(?=[\s)])""").findAll(text).mapNotNull { match ->
            val open = openingBracket(text, match.range.first) ?: return@mapNotNull null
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

    // Full and collapsed references, matched with the server's label normalization (case-sensitive).
    private fun labels(text: String): List<Int> =
        Regex("""]\[([^\[\]]+)]|\[([^\[\]]+)]\[]""").findAll(text).mapNotNull { match ->
            val group = match.groups[1] ?: match.groups[2] ?: return@mapNotNull null
            val label = group.value
            if (label.replace(WHITESPACE, " ").trim() != key) return@mapNotNull null
            group.range.first + label.indexOfFirst { !it.isWhitespace() }
        }.toList()

    // `[@key]: ...` defines a legacy citation only at a line start indented at most three spaces.
    private fun legacyDefinition(text: String, at: Int): Boolean {
        val open = text.lastIndexOf('[', at)
        val lineStart = text.lastIndexOf('\n', open) + 1
        val close = text.indexOf(']', at)
        return open - lineStart <= 3 && text.substring(lineStart, open).isBlank() &&
            close >= 0 && text.getOrNull(close + 1) == ':'
    }

    private fun verbatim(text: String, at: Int): Boolean {
        if (CarveMarkerScanner.inFence(text, at)) return true
        val lineStart = text.lastIndexOf('\n', at - 1) + 1
        return inlineCode(text, lineStart, at)
    }

    // A backtick run opens code that only a run of the same length closes.
    private fun inlineCode(text: String, from: Int, at: Int): Boolean {
        var index = from
        var open = 0
        while (index < at) {
            if (text[index] != '`') {
                index++
                continue
            }
            var run = 0
            while (index < text.length && text[index] == '`') { run++; index++ }
            if (open == 0) open = run else if (open == run) open = 0
            if (index > at) return open != 0
        }
        return open != 0
    }
}
