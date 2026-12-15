package org.markupcarve.carve

import org.junit.Assert.assertEquals
import org.junit.Test
import org.markupcarve.carve.wordcount.CarveTextCount
import org.markupcarve.carve.wordcount.CarveTextCounter

class CarveTextCountBoundariesTest {
    @Test fun separatesRenderedTableCells() {
        val table = "|= Fruit |= Price |\n| Apples | Three  |"
        assertEquals(CarveTextCount(4, 24), CarveTextCounter.count(table))
    }

    @Test fun separatesTermsAndDefinitions() {
        val html = "<dl><dt>Fruit</dt><dd>Apples</dd><dt>Price</dt><dd>Three</dd></dl>"
        assertEquals(CarveTextCount(4, 24), CarveTextCounter.countHtml(html))
    }

    @Test fun collapsesNestedListBoundaries() {
        val html = "<ul><li>One<ol><li>Two</li><li>Three</li></ol>Four</li><li>Five</li></ul>"
        assertEquals(CarveTextCount(5, 23), CarveTextCounter.countHtml(html))
    }

    @Test fun separatesCaptionsAndBlocksWithoutSplittingInlineText() {
        val html = "<div>One<figure>Tw<em>o</em><figcaption>Three</figcaption></figure>" +
            "<table><caption>Four</caption><tr><td>Five</td></tr></table></div>"
        assertEquals(CarveTextCount(5, 23), CarveTextCounter.countHtml(html))
    }
}
