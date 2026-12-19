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
    fun attributesDoNotExtendTheOwnerAndTheChainSurvivesItsFirstLine() {
        for (prefix in listOf("- - ", "- - item\n\n    ", "- - item\nlazy\n    ", "- outer\n  - item\n\n    ")) {
            for (sibling in listOf("-{#a} sibling\n", "- sibling {#ok}", "- sibling {#ok}\n")) {
                val text = "$prefix```js {.x}\n   code\n  $sibling"
                scope(text, ".x", "meta.attributes.carve")
                scope(text, "code", raw)
                scope(text, "sibling", raw, false)
            }
        }
    }

    @Test
    fun successiveDedentsAndTabStops() {
        val chain = "- - - ```js\n     x\n    ```\n  - sibling\n"
        scope(chain, "```", "keyword.control.raw.begin.carve")
        scope(chain, "sibling", raw, false)
        val tabbed = "- outer\n  - ```js\n\t```\n    *bold*\n"
        scope(tabbed, "```", closer)
        scope(tabbed, "bold", raw, false)
    }

    @Test
    fun gapsBetweenQuotesDoNotChangeDepth() {
        val source = "> > ```js\n>   > *code*\n> > > ```\n> > x\n>   > ```\n> after\n"
        scope(source, "*code*", raw)
        scope(source, "x", raw)
        scope(source, "```", closer)
        scope(source, "after", raw, false)
    }

    @Test
    fun losingAQuoteMarkerReleasesBothScopes() {
        val source = "> > ```js\n> > x\n> parent\n\n# after\n"
        scope(source, "parent", raw, false)
        scope(source, "after", "markup.quote.carve", false)
    }

    @Test
    fun scannerUsesQuoteRelativeMarkerColumns() {
        val text = "- > - ````js\n  >   ```\n  >   ````\n# after\n"
        val spans = CarveMarkerScanner.scan(text)
        val runs = spans.filter { it.key == CarveColors.FENCE_MARKER }
        assertEquals(listOf(4, 4), runs.map { it.range.length })
        assertEquals(CarveColors.HEADING_MARKER, spans.last().key)
    }

    @Test
    fun scannerRejectsFalseMarkerLineOpeners() {
        for (text in listOf("- ~~~js\n  - child\n", "> text\n> - ```js\n>   x\n", "-\t```js\n")) {
            assertTrue(text, CarveMarkerScanner.scan(text).none { it.key == CarveColors.FENCE_MARKER })
        }
    }

    @Test
    fun nestedQuoteCloserAndEscapedDelimiter() {
        for (depth in listOf(1, 2, 3, 4, 5, 17, 65)) {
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
