package org.markupcarve.carve.lsp

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkRangeTest {
    private val source = "file:///book/source.crv"
    private val chapter = "file:///book/chapter.crv"

    private data class Use(val prefix: String, val token: String, val suffix: String, val key: String, val kind: LinkKind, val to: String?)

    private val cases = listOf(
        Use("</#", "Section", ">", "Section", LinkKind.REFERENCE, chapter),
        Use("</#Section> {{ \$", "Section", " }}", "Section", LinkKind.REFERENCE, "file:///book/snippet.crv"),
        Use(":cite[abc] [", "abc", "]", "abc", LinkKind.REFERENCE, source),
        Use("![", "abc", "]", "abc", LinkKind.REFERENCE, source),
        Use("See [", "abc", "]:", "abc", LinkKind.REFERENCE, source),
        Use(":cite[", "a *book*", "]", "a book", LinkKind.CITATION, chapter),
        Use(":cite[", "smith--2024", "]", "smith–2024", LinkKind.CITATION, null),
        Use("", "[go](chapter.crv)", " [go](chapter.crv)", "chapter.crv", LinkKind.LINK, chapter),
    )

    private fun Use.edge(range: String = ""): String {
        val target = to?.let { "\"$it\"" } ?: "null"
        return """{"from":"$source","to":$target,"kind":"${kind.wire}","key":"$key"$range}"""
    }

    private fun rows(edge: String) = listOf(
        LinkView.BACKLINKS.rows(JsonParser.parseString("[$edge]"), null).single(),
        LinkView.GRAPH.rows(JsonParser.parseString("""{"documents":["$source"],"edges":[$edge]}"""), null).last(),
    )

    @Test
    fun bothViewsUseTheReportedTokenEvenWhenTextMatchingWouldMissIt() {
        for (use in cases) {
            for (line in 0..7) {
                for (column in 0..15) {
                    val before = "previous\n".repeat(line)
                    val prefix = "😀" + " ".repeat(column) + use.prefix
                    val text = before + prefix + use.token + use.suffix + "\n\n[abc]: url"
                    val start = """{"line":$line,"character":${prefix.length}}"""
                    val end = """{"line":$line,"character":${prefix.length + use.token.length}}"""
                    for (row in rows(use.edge(""","range":{"start":$start,"end":$end}"""))) {
                        assertEquals(source, row.uri)
                        assertEquals(text, before.length + prefix.length, row.source?.offset(text))
                    }
                }
            }
        }
    }

    @Test
    fun sharedKeyKeepsEachTargetsOccurrenceInTheSameSource() {
        val text = "</#Section> {{ \$Section }}"
        val heading = cases[0].edge(""","range":{"start":{"line":0,"character":3},"end":{"line":0,"character":10}}""")
        val snippet = cases[1].edge(""","range":{"start":{"line":0,"character":16},"end":{"line":0,"character":23}}""")
        val graph = """{"documents":["$source"],"edges":[$heading,$snippet]}"""
        val edges = LinkView.GRAPH.rows(JsonParser.parseString(graph), null).drop(1)
        assertEquals(listOf(text.indexOf("Section"), text.lastIndexOf("Section")), edges.map { it.source?.offset(text) })
        assertEquals(listOf(chapter, "file:///book/snippet.crv"), edges.map { it.source?.to })
    }

    @Test
    fun olderRepliesKeepTheMatcherAndResolvedGraphTargets() {
        for (use in cases) {
            val text = "Read " + use.prefix + use.token + use.suffix + "\n\n[abc]: url"
            val expected = LinkEdge(source, use.to, use.kind, use.key).offset(text)
            val (backlink, graph) = rows(use.edge())
            assertEquals(expected, backlink.source?.offset(text))
            assertEquals(use.to ?: source, graph.uri)
            if (use.to == null) assertEquals(expected, graph.source?.offset(text)) else assertNull(graph.source)
        }
    }

    @Test
    fun stalePositionsClampAndInvalidPositionsLeaveTheFallbackAvailable() {
        assertEquals(3, LinkStart(0, Int.MAX_VALUE).offset("abc\ndef"))
        assertEquals(7, LinkStart(2, 0).offset("abc\ndef"))
        for (range in listOf("null", "{}", """{"start":{"line":-1,"character":0}}""")) {
            val (backlink, graph) = rows(cases.first().edge(""","range":$range"""))
            assertNull(backlink.source?.start)
            assertEquals(chapter, graph.uri)
        }
    }
}
