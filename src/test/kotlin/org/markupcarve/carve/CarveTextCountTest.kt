package org.markupcarve.carve

import org.junit.Assert.assertEquals
import org.junit.Test
import org.markupcarve.carve.wordcount.CarveTextCounter

class CarveTextCountTest {
    @Test fun countsVisibleTextWithoutTagsOrEntities() {
        val result = CarveTextCounter.countHtml("<h1>One &amp; two</h1><p>Three <strong>four</strong>.</p>")
        assertEquals(5, result.words)
        assertEquals(21, result.characters)
        assertEquals(1, result.readingMinutes)
    }

    @Test fun countsRenderedCarveInsteadOfSourceMarkers() {
        val result = CarveTextCounter.count("= Title\n\nA *bold* word.")
        assertEquals(4, result.words)
        assertEquals(18, result.characters)
    }

    @Test fun separatesHardBreaksAndNonbreakingSpaces() {
        val result = CarveTextCounter.countHtml("<p>a<br>b&nbsp;c</p>")
        assertEquals(3, result.words)
        assertEquals(5, result.characters)
    }

    @Test fun ignoresNonRenderedElementsAndCountsUnicodeCharacters() {
        val result = CarveTextCounter.countHtml("<script>hidden</script><p>😀 word</p>")
        assertEquals(2, result.words)
        assertEquals(6, result.characters)
    }
}
