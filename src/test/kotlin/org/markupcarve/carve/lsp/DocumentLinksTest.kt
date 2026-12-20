package org.markupcarve.carve.lsp

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path

class DocumentLinksTest {
    private val source = "file:///book/a%20b.crv"
    private val target = "file:///book/c.crv"
    private val link = """{"from":"$source","to":"$target","kind":"document-link","key":"c.crv#id"}"""

    @Test
    fun backlinksUseUriStringAndNavigateToSource() {
        assertEquals(listOf(target), LinkView.BACKLINKS.arguments(target))
        val row = LinkView.BACKLINKS.rows(JsonParser.parseString("[$link]"), null).single()
        assertEquals(source, row.uri)
        assertEquals("a b.crv", localPath(row.uri)?.fileName.toString())
        val text = "c.crv#id ![asset](c.crv#id) [read](c.crv#id \"title\")"
        assertEquals(text.lastIndexOf("c.crv"), row.source?.offset(text))
    }

    @Test
    fun graphGroupsBySourceIncludingIsolatedAndUnresolvedDocuments() {
        assertEquals(emptyList<String>(), LinkView.GRAPH.arguments(source))
        val missing = """{"from":"$source","to":null,"kind":"include","key":"x.crv"}"""
        val graph = """{"documents":["$target","$source"],"edges":[$link,$missing],"unresolved":[$missing]}"""
        val rows = LinkView.GRAPH.rows(JsonParser.parseString(graph), Path.of("/book"))
        assertEquals(listOf(target, source, target, source), rows.map { it.uri })
        assertNull(rows[2].source)
        assertEquals("x.crv", rows.last().source?.key)
    }

    @Test
    fun findsTheFirstMatchingUseByKindAndLiteralKey() {
        val cases = mapOf(
            LinkKind.INCLUDE to """{{ "a.b" }}""",
            LinkKind.ASSET to "![image](a.b)",
            LinkKind.CITATION to ":cite[x; a.b; y]",
            LinkKind.REFERENCE to "</#a.b>",
            LinkKind.LINK to "[see](a.b)",
        )
        for ((kind, syntax) in cases) {
            val edge = LinkEdge(source, target, kind, "a.b")
            val text = "a.b\n${syntax.replace("a.b", "axb")}\n$syntax $syntax"
            assertEquals(kind.name, text.indexOf("a.b", 4), edge.offset(text))
            assertEquals(0, edge.offset("removed"))
        }
    }

    @Test
    fun emptyBacklinksAndNonFileLocations() {
        assertEquals(0, LinkView.BACKLINKS.rows(JsonParser.parseString("[]"), null).size)
        assertNull(localPath("https://example.org/a.crv"))
        assertNull(localPath("bad uri"))
    }

    @Test
    fun referenceLabelsAreNotUsesAndDefinitionsAreSkipped() {
        val edge = LinkEdge(source, target, LinkKind.REFERENCE, "target")
        for (use in listOf("</#target>", "[click](#target \"Title\")", "{{ \$target }}", "[x][target]", "[^target]", "[target][]")) {
            val text = "[^target]: definition\nRead [target](b.crv) then $use"
            assertEquals(use, text.lastIndexOf("target"), edge.offset(text))
        }
    }

    @Test
    fun firstCitationWinsAcrossBothSpellings() {
        val edge = LinkEdge(source, target, LinkKind.CITATION, "key")
        val prefix = "[@key]: definition\n[@key2]\n"
        for (uses in listOf("[see @other; @key] :cite[key]", ":cite[key] [@key]")) {
            assertEquals(prefix.length + uses.indexOf("key"), edge.offset(prefix + uses))
        }
    }
}
