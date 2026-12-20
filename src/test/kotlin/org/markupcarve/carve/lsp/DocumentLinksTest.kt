package org.markupcarve.carve.lsp

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        for (use in listOf("</#target>", "[click](#target \"Title\")", "{{ \$target }}", "[x][target]", "[^target]", "[target][]")) {
            // Footnotes and link references are file-local, so the server resolves them to their own document.
            val local = use.startsWith("[x]") || use.startsWith("[^") || use.endsWith("[]")
            val edge = LinkEdge(source, if (local) source else target, LinkKind.REFERENCE, "target")
            val text = "[^target]: definition\n[target]: u\nRead [target](b.crv) then $use"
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

    private fun use(kind: LinkKind, key: String, text: String, to: String? = target) = LinkEdge(source, to, kind, key).offset(text)

    @Test
    fun manyOpenBracketsStayLinear() {
        val text = "[".repeat(15_000) + "[] [go](c.crv)"
        val started = System.nanoTime()
        assertEquals(text.lastIndexOf("c.crv"), use(LinkKind.LINK, "c.crv", text))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 500)
        assertEquals(0, use(LinkKind.ASSET, "c.crv", text))
    }

    @Test
    fun verbatimExamplesAreNotUses() {
        for (text in listOf("`:cite[test]` and :cite[test]", "```\n:cite[test]\n```\n:cite[test]", "``a ` :cite[test]`` :cite[test]")) {
            assertEquals(text, text.lastIndexOf("test"), use(LinkKind.CITATION, "test", text))
        }
        val reference = "`[x][abc]` [y][abc]\n\n[abc]: u"
        assertEquals(reference.indexOf("abc", 10), use(LinkKind.REFERENCE, "abc", reference, source))
    }

    @Test
    fun referenceLabelsFollowServerNormalization() {
        val cased = "[label][ABC] [label][abc]\n\n[abc]: u"
        assertEquals(cased.indexOf("abc"), use(LinkKind.REFERENCE, "abc", cased, source))
        val spaced = "[go][A   B] and [A\n B][]"
        assertEquals(spaced.indexOf("A   B"), use(LinkKind.REFERENCE, "A B", spaced, null))
    }

    @Test
    fun quotedIncludesMatchTheWholePath() {
        val text = """{{ "a b.crv" }} {{ "a" }} {{ a }}"""
        assertEquals(text.indexOf("\"a\"") + 1, use(LinkKind.INCLUDE, "a", text))
        assertEquals(text.indexOf("a b.crv"), use(LinkKind.INCLUDE, "a b.crv", text))
    }

    @Test
    fun onlyLineStartLegacyCitationsAreDefinitions() {
        val text = "   [@test]: definition\nSee [@test]: details"
        assertEquals(text.lastIndexOf("test"), use(LinkKind.CITATION, "test", text))
        val indented = "    [@test]: not a definition"
        assertEquals(indented.indexOf("test"), use(LinkKind.CITATION, "test", indented))
    }

    @Test
    fun commentsAndFrontMatterAreNotUses() {
        for (text in listOf(
            "%% :cite[test]\nRead :cite[test]",
            "a %% :cite[test]\nRead :cite[test]",
            "%%%\n:cite[test]\n%%%\nRead :cite[test]",
            "---\ntitle: :cite[test]\n---\nRead :cite[test]",
            "``\n:cite[test]\n`` :cite[test]",
        )) {
            assertEquals(text, text.lastIndexOf("test"), use(LinkKind.CITATION, "test", text))
        }
    }

    @Test
    fun manyFencedExamplesScanOnce() {
        val text = "```\n" + "[example](c.crv)\n".repeat(4_000) + "```\n[real](c.crv)"
        val started = System.nanoTime()
        assertEquals(text.lastIndexOf("c.crv"), use(LinkKind.LINK, "c.crv", text))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_000)
    }

    @Test
    fun fileLocalReferencesOnlyMatchLocalEdges() {
        val text = "See [^B] then </#B>\n\n[^B]: Foo"
        assertEquals(text.indexOf("B"), use(LinkKind.REFERENCE, "B", text, source))
        assertEquals(text.indexOf("B>"), use(LinkKind.REFERENCE, "B", text, "file:///book/b.crv"))
    }

    @Test
    fun formattedCitationKeysAndColonUses() {
        for (text in listOf("See :cite[*test*]", "See :cite[`test`]", "See :cite[a; /test/]")) {
            // Markup around the whole citation is skipped; around one item the use starts at its delimiter.
            val expected = text.indexOf("test") - if ("a;" in text) 1 else 0
            assertEquals(text, expected, use(LinkKind.CITATION, "test", text))
        }
        val footnote = "[^b]: early\nSee [^b]: this"
        assertEquals(footnote.lastIndexOf("b]"), use(LinkKind.REFERENCE, "b", footnote, source))
    }

    @Test
    fun citationItemsMatchServerKeys() {
        val punctuated = "See :cite[smith2024] and :cite[smith_2024]"
        assertEquals(punctuated.lastIndexOf("smith"), use(LinkKind.CITATION, "smith_2024", punctuated))
        val extension = "See :cite[@key] and :cite[key]"
        assertEquals(extension.lastIndexOf("key"), use(LinkKind.CITATION, "key", extension))
        val multiline = "See :cite[one;\n two]"
        assertEquals(multiline.indexOf("two"), use(LinkKind.CITATION, "two", multiline))
        val escaped = "Read \\:cite[key] then :cite[key]"
        assertEquals(escaped.lastIndexOf("key"), use(LinkKind.CITATION, "key", escaped))
        val percent = "See text%% and :cite[key]"
        assertEquals(percent.indexOf("key"), use(LinkKind.CITATION, "key", percent))
    }

    @Test
    fun manyLegacyCitationsInFencesStayFast() {
        val text = "```\n" + "[@key]\n".repeat(40_000) + "```\nSee [@key]"
        val started = System.nanoTime()
        assertEquals(text.lastIndexOf("key"), use(LinkKind.CITATION, "key", text))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_000)
    }

    @Test
    fun selfEdgesPreferLocalUsesAndRawDependenciesStayNavigable() {
        val text = "See [other](#title) and [^title]\n\n[^title]: text"
        assertEquals(text.indexOf("title]"), use(LinkKind.REFERENCE, "title", text, source))
        val fenced = "```\n[go](other.crv)\n```\n"
        assertEquals(fenced.indexOf("other.crv"), use(LinkKind.LINK, "other.crv", fenced))
    }

    @Test
    fun citationKeysKeepLiteralPunctuationAndSkipBibliographies() {
        val text = "See :cite[_test_] and :cite[test]"
        assertEquals(text.indexOf("_test_"), use(LinkKind.CITATION, "_test_", text))
        assertEquals(text.lastIndexOf("test"), use(LinkKind.CITATION, "test", text))
        val code = "Some `:cite[` and :cite[test]"
        assertEquals(code.lastIndexOf("test"), use(LinkKind.CITATION, "test", code))
        val bibliography = "::: references\n:cite[def]\n:::\n\nSee :cite[def]"
        assertEquals(bibliography.lastIndexOf("def"), use(LinkKind.CITATION, "def", bibliography))
    }

    @Test
    fun unresolvedEdgesSkipLocallyDefinedUsesAndEscapedFragments() {
        val text = "See [^a] and </#a>\n\n[^a]: Body"
        assertEquals(text.indexOf("a>"), use(LinkKind.REFERENCE, "a", text, null))
        assertEquals(text.indexOf("a]"), use(LinkKind.REFERENCE, "a", text, source))
        val fragment = "See \\[x](#foo) and [x](#foo)"
        assertEquals(fragment.lastIndexOf("foo"), use(LinkKind.REFERENCE, "foo", fragment))
    }

    @Test
    fun unmatchedCiteOpenersStayLinear() {
        val text = "```\n" + ":cite[\n".repeat(16_000) + "```\n[go](c.crv)"
        val started = System.nanoTime()
        assertEquals(text.lastIndexOf("c.crv"), use(LinkKind.LINK, "c.crv", text))
        assertEquals(0, use(LinkKind.CITATION, "missing", text))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_000)
    }

    @Test
    fun resolutionPicksBetweenLocalUsesAndAnchors() {
        val text = "See [link](#title) and [^title]\n\n# Title {#title}"
        assertEquals(text.indexOf("title)"), use(LinkKind.REFERENCE, "title", text, source))
        assertEquals(text.indexOf("title]"), use(LinkKind.REFERENCE, "title", text, null))
        val fenced = "```\n[^a]: Example\n```\nSee [^a]"
        assertEquals(fenced.lastIndexOf("a]"), use(LinkKind.REFERENCE, "a", fenced, null))
        val image = "See ![Image](#foo) and [jump](#foo)"
        assertEquals(image.lastIndexOf("foo"), use(LinkKind.REFERENCE, "foo", image))
    }

    @Test
    fun citationSpansRecoverAndShareWrappingMarkup() {
        val broken = "See :cite[broken\n\nNow :cite[test]"
        assertEquals(broken.lastIndexOf("test"), use(LinkKind.CITATION, "test", broken))
        val wrapped = "See :cite[*test; two*]"
        assertEquals(wrapped.indexOf("test"), use(LinkKind.CITATION, "test", wrapped))
        assertEquals(wrapped.indexOf("two"), use(LinkKind.CITATION, "two", wrapped))
        val bibliography = "::: references\n:cite[@test]\n:::\n\nSee [@test]"
        assertEquals(bibliography.lastIndexOf("test"), use(LinkKind.CITATION, "test", bibliography))
    }

    @Test
    fun manyUnclosedCiteOpenersStayLinear() {
        val text = "```\n" + ":cite[\n".repeat(128_000) + "```\nSee :cite[test] and :cite[x"
        val started = System.nanoTime()
        assertEquals(text.indexOf("test"), use(LinkKind.CITATION, "test", text))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
    }

    @Test
    fun shortcutReferencesAndIncompleteDefinitions() {
        val shortcut = "See [abc]\n\n[abc]: url"
        assertEquals(shortcut.indexOf("abc"), use(LinkKind.REFERENCE, "abc", shortcut, source))
        val incomplete = "See [link][foo]\n\n[foo]:text"
        assertEquals(incomplete.indexOf("foo"), use(LinkKind.REFERENCE, "foo", incomplete, null))
    }

    @Test
    fun citationItemsKeepTheirOwnMarkupAndFencedDirectivesAreIgnored() {
        val items = "See :cite[*test*; *two*]"
        assertEquals(items.indexOf("test") - 1, use(LinkKind.CITATION, "test", items))
        assertEquals(items.indexOf("two") - 1, use(LinkKind.CITATION, "two", items))
        val fenced = "```\n::: references\n```\nSee :cite[x]\n\n:::"
        assertEquals(fenced.indexOf("x]"), use(LinkKind.CITATION, "x", fenced))
    }

    @Test
    fun repeatedUsesAndDirectiveExamplesStayLinear() {
        val line = "[@test] ".repeat(30_000)
        var started = System.nanoTime()
        assertEquals(line.indexOf("test"), use(LinkKind.CITATION, "test", line))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
        val directives = "```\n" + "::: references\n".repeat(4_000) + "```\nSee :cite[x]"
        started = System.nanoTime()
        assertEquals(directives.indexOf("x]"), use(LinkKind.CITATION, "x", directives))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
    }

    @Test
    fun bracedCommentsLongerClosersAndDeclarationRules() {
        val braced = "See {% :cite[foo] %} then {%\n</#foo>\n%} :cite[foo] </#foo>"
        assertEquals(braced.lastIndexOf("foo]"), use(LinkKind.CITATION, "foo", braced))
        assertEquals(braced.lastIndexOf("foo>"), use(LinkKind.REFERENCE, "foo", braced))
        val closer = "::: references\n:cite[first]\n::::\n\nSee :cite[second]"
        assertEquals(closer.indexOf("second"), use(LinkKind.CITATION, "second", closer))
        val legacy = "[@key]:title\nSee [@key]"
        assertEquals(legacy.lastIndexOf("key"), use(LinkKind.CITATION, "key", legacy))
        val bare = "See [x][abc]\n\n[abc]:"
        assertEquals(bare.indexOf("abc"), use(LinkKind.REFERENCE, "abc", bare, null))
        val unclosed = "{%".repeat(100_000) + " :cite[k]"
        val started = System.nanoTime()
        assertEquals(unclosed.indexOf("k]"), use(LinkKind.CITATION, "k", unclosed))
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
    }

    @Test
    fun incompleteFootnotesAndNonAtDeclarations() {
        for (bare in listOf("Some [^a].\n\n[^a]:", "Some [^a].\n\n[^a]:\tx")) {
            assertEquals(bare, bare.indexOf("a]"), use(LinkKind.REFERENCE, "a", bare, null))
        }
        val tabbed = "Some [^a].\n\n[^a]: \tBody"
        assertEquals(tabbed.indexOf("a]"), use(LinkKind.REFERENCE, "a", tabbed, source))
        val see = "[see @key]: important"
        assertEquals(see.indexOf("key"), use(LinkKind.CITATION, "key", see))
    }
}
