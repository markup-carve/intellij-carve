package org.markupcarve.carve.lsp

import com.google.gson.JsonElement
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

    // The server deduplicates by kind/from/to/key and sends no range. Find the first use in live text.
    fun offset(text: CharSequence): Int {
        if (key.isEmpty()) return 0
        val k = Regex.escape(key)
        val pattern = when (kind) {
            LinkKind.LINK -> """(?<!!)\[[^]]*]\(($k)(?=[\s)])"""
            LinkKind.ASSET -> """!\[[^]]*]\(($k)(?=[\s)])"""
            LinkKind.INCLUDE -> """\{\{\s*["']?($k)(?=["'\s}|]|$)"""
            LinkKind.CITATION -> return firstUse(
                text,
                """:cite\[(?:[^]]*?;)?\s*($k)(?=\s*[;\]])""",
                """\[[^\[\]\n]*?@($k)(?![\p{L}\p{N}_:.+\-])(?=[^\[\]\n]*](?!:))""",
            )
            LinkKind.REFERENCE -> return firstUse(
                text,
                """</#($k)>""",
                """\[\^($k)](?!:)""",
                """\]\(#($k)(?=[\s)])""",
                """\{\{\s*\$($k)(?=[\s}|])""",
                """(?i)\]\[($k)]""",
                """(?i)\[($k)]\[\]""",
            )
        }
        return firstUse(text, pattern)
    }

    private fun firstUse(text: CharSequence, vararg patterns: String): Int =
        patterns.mapNotNull { Regex(it).find(text)?.groups?.get(1)?.range?.first }.minOrNull() ?: 0
}
