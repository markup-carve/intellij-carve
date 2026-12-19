package org.markupcarve.carve.corpus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.highlight.CarveColors
import org.markupcarve.carve.highlight.CarveMarkerScanner

/** C2-B-025 and C2-B-109. Check both the delimiter and the first line outside it. */
class CarveFenceOwnershipTest {
    private val raw = "markup.raw.block.fenced.code.carve"
    private val closer = "keyword.control.raw.end.carve"

    private fun scope(source: String, needle: String, expected: String, present: Boolean = true) {
        var offset = source.lastIndexOf(needle)
        require(offset >= 0)
        val token = CarveTextMateTokenizer.tokenize(source).first {
            offset -= it.text.length
            offset < 0
        }
        assertEquals("$source\n$needle took ${token.scope}", present, expected in token.scope)
    }

    @Test
    fun partialDedentAndEmptyLinesKeepTheFence() {
        for (language in listOf("js", "other", "")) {
            val item = "- item\n\n  ```$language\n *bold*\n  ```\n"
            scope(item, "*bold*", raw)
            scope(item, "```", closer)
            val direct = "- ```$language\n  x\n\n  y\n  ```\n"
            scope(direct, "y", raw)
            scope(direct, "```", closer)
        }
    }

    @Test
    fun theInnermostMarkerDeterminesTheBoundary() {
        for (prefix in listOf("- - ", "- outer\n  - ", "*  - * ", "- ".repeat(6))) {
            val indent = " ".repeat(prefix.substringAfterLast('\n').length - 2)
            val source = "$prefix```js\n$indent x\n\n$indent- sibling\n"
            scope(source, "x", raw)
            scope(source, "- sibling", "markup.list.unnumbered.carve")
            scope(source, "- sibling", raw, false)
            val parent = "$prefix```js\n$indent x\n\n$indent```\n$indent parent\n$indent```\n"
            scope(parent, "```\n$indent parent", "keyword.control.raw.begin.carve")
            scope(parent, "```", closer)
        }
    }

    @Test
    fun nestedQuoteCloserAndEscapedDelimiter() {
        for (depth in 1..4) {
            val quote = "> ".repeat(depth)
            val source = "$quote```js\n$quote\\```\n$quote```\n${quote}after\n"
            scope(source, "\\```", raw)
            scope(source, "```", closer)
            scope(source, "after", raw, false)
        }
    }

    @Test
    fun divAndLazyParagraphKeepTheItemsMarkerColumn() {
        val source = "::: note\n- outer\n  - inner\nlazy\n     ```js\n   *code*\n  - sibling\n:::\n"
        scope(source, "*code*", raw)
        scope(source, "- sibling", raw, false)
    }

    @Test
    fun scannerResumesAtTheFirstUnownedLine() {
        for (marker in listOf("-", "*", "- [ ]", ".", "1.", "iv)", "a. ", "-{#a}", ".{#b}")) {
            for (opener in listOf("$marker item\n\n  ```js", "$marker ```js")) {
                val text = "$opener\n  x\n\n# after\n"
                val spans = CarveMarkerScanner.scan(text)
                assertTrue(text, spans.any { it.key == CarveColors.FENCE_MARKER })
                assertTrue(text, spans.any { it.key == CarveColors.HEADING_MARKER })
            }
        }
    }

    @Test
    fun scannerRetainsTheOuterItemAcrossQuoteAndChildFences() {
        for (child in listOf(" > ```js\n > x\n > ```", "  - ```js\n   x\n   ```")) {
            val text = "- [ ] task\n\n$child\n ```\n # code\n# after\n"
            val spans = CarveMarkerScanner.scan(text)
            assertEquals(text, 3, spans.count { it.key == CarveColors.FENCE_MARKER })
            assertEquals(text, listOf(text.indexOf("# after")), spans.filter {
                it.key == CarveColors.HEADING_MARKER
            }.map { it.range.startOffset })
        }
    }
}
