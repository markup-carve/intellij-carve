package org.markupcarve.carve.highlight

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.editor.colors.TextAttributesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.CarveConverter

/** The syntax behind a list marker is written down once and read by the scanner and by the grammar. */
class CarveItemSyntaxTest {

    private fun covered(text: String): List<Pair<String, TextAttributesKey>> =
        CarveMarkerScanner.scan(text).map { text.substring(it.range.startOffset, it.range.endOffset) to it.key }

    private fun pipes(text: String) =
        CarveMarkerScanner.scan(text).filter { it.key == CarveColors.TABLE_PIPE }.map { it.range.startOffset }

    private fun patterns(element: JsonElement, into: MutableList<String>): List<String> {
        when {
            element.isJsonArray -> element.asJsonArray.forEach { patterns(it, into) }
            element.isJsonObject -> for ((name, value) in element.asJsonObject.entrySet()) {
                if (name in setOf("begin", "end", "while", "match") && value.isJsonPrimitive) into += value.asString else patterns(value, into)
            }
        }
        return into
    }

    /** The marker rules of the grammar hold the scanner's text for an attribute, and only inside its block forms. */
    @Test
    fun theGrammarHoldsTheSameAttributeSyntax() {
        val source = javaClass.classLoader.getResourceAsStream("textmate/carve.tmLanguage.json")!!.bufferedReader().readText()
        val rules: JsonObject = JsonParser.parseString(source).asJsonObject.getAsJsonObject("repository")
        for (name in listOf("headings", "lists", "heading-on-marker-line")) {
            val withAttributes = patterns(rules[name], ArrayList()).filter { CarveItemSyntax.ATTR_ITEM in it }
            assertTrue(name, withAttributes.isNotEmpty())
            for (pattern in withAttributes) {
                val rest = pattern.replace(CarveItemSyntax.TABBED_ATTRS, "").replace(CarveItemSyntax.ATTR_BLOCK, "")
                assertTrue("$name: $pattern", CarveItemSyntax.ATTR_ITEM !in rest)
            }
        }
        assertEquals(1, patterns(rules["lists"], ArrayList()).count { CarveItemSyntax.TABBED_ATTRS in it })
    }

    /** Markers with attribute blocks, with every separator, are items and have boxes where the bundled engine says so. */
    @Test
    fun markersAgreeWithTheEngine() {
        val wrong = ArrayList<String>()
        for (marker in listOf("-", "1.", ".")) {
            for (blocks in listOf("{.a}{.b}", "{.a}{ .b  #c }", "{.a}{\t.b}", "{.a}{.b\t.c}", "{.a}{k=\"\t}\"}", "{.a}{}")) {
                for (gap in listOf(" ", "  ", "\t", " \t")) for (text in listOf("item", "[x] item")) {
                    val line = "$marker$blocks$gap$text"
                    val html = CarveConverter.toHtml("$line\n")
                    val keys = covered("$line\n").map { it.second }
                    if ((CarveColors.LIST_MARKER in keys) != ("<li" in html)) wrong += "item: $line"
                    if ((CarveColors.task('x') in keys) != ("checkbox" in html)) wrong += "box: $line"
                }
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    /** C2-B-015: only a bullet or a first value opens a list below an item's heading, so `2.` holds no fence. */
    @Test
    fun aLaterOrderedMarkerOpensNoFenceInAHeading() {
        val dash = "-" to CarveColors.LIST_MARKER
        val fence = "```" to CarveColors.FENCE_MARKER
        for (marker in listOf("2.", "2.{.a}", "2.{.a}{.b}")) {
            assertEquals(marker, listOf(dash, dash), covered("- # H\n   $marker ```js\n   x\n- next\n"))
        }
        assertEquals(listOf(dash, fence, fence, dash), covered("- # H\n   ```js\n   x\n   ```\n- next\n"))
        assertEquals(
            listOf(dash, "1." to CarveColors.LIST_MARKER, fence, fence, dash),
            covered("- # H\n   1.{.a}{.b} ```js\n      x\n      ```\n- next\n"),
        )
    }

    /** C2-B-046: a box has exactly the space of its marker in front of it. */
    @Test
    fun aBoxBehindAttributesTakesOneSpace() {
        fun boxes(text: String) = covered(text).count { it.second == CarveColors.task('x') }
        for (blocks in listOf("", "{.a}", "{.a}{.b}")) {
            assertEquals(blocks, 1, boxes("-$blocks [x] item\n"))
            assertEquals(blocks, 0, boxes("-$blocks  [x] item\n"))
            assertEquals(blocks, 0, boxes("-$blocks \t[x] item\n"))
            assertEquals(blocks, 0, boxes("-$blocks  [x] - next\n"))
        }
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{.a}{.b}  [x] - next\n"))
        for (text in listOf("1. [x] :: t\n", "> 1. [x] :: t\n")) assertTrue(text, "[" in covered(text).map { it.first })
    }

    /** C2-I-029 to C2-I-031: spaces separate the parts of a block. A tab may stand in a quoted value. */
    @Test
    fun aTabInABlockMakesTheMarkerText() {
        for (line in listOf("-{.a}{\t.b} item", "1.{.a}{.b\t.c} item", "-{.a\t} item", ".{.a}{.b\t} item", "*{.a\t.b} item")) {
            assertEquals(line, emptyList<Any>(), covered("$line\n"))
        }
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{.a}{k=\"x\ty\"} item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{k='\t'}{ .b  .c } item\n"))
    }

    /** An even run of backslashes escapes itself and leaves the pipe a cell border. */
    @Test
    fun aPipeBehindAnEscapedBackslashEndsItsCell() {
        assertEquals(listOf(0, 6), pipes("| a \\\\|\n"))
        assertEquals(listOf(0, 6, 10), pipes("| a \\\\| b |\n"))
        assertEquals(listOf(0, 11), pipes("| a \\\\\\| b |\n"))
    }

    /** C2-B-015 in a quote: a later value goes on with the paragraph of the item above it. */
    @Test
    fun theGrammarSeesNoMarkerInAQuotedItemsParagraph() {
        val text = "> - a\n>  3.{.k} b\n"
        assertTrue(CarveGrammarText.of(text)!!.text.endsWith("  ··{.k} b\n"))
        assertEquals(null, CarveGrammarText.of("> - a\n>\n>   3. b\n"))
        assertTrue(CarveGrammarText.of("> - 1. a\n>  \t2. b\n")!!.text.endsWith("2. b\n"))
        for (tabbed in listOf("> - \t- b\n>      2. c\n", "> - a\n>   \t- b\n%% c\n>      2. c\n")) {
            assertTrue(tabbed, CarveGrammarText.of(tabbed)?.text.orEmpty().ifEmpty { tabbed }.endsWith("2. c\n"))
        }
    }

    /** Heading lines that the grammar cannot tell from text come from the scanner. */
    @Test
    fun headingLinesInQuotesAndBehindTabs() {
        fun headings(text: String) = CarveGrammarText.of(text)?.headings.orEmpty().map { text.substring(it.startOffset, it.endOffset) }
        assertEquals(listOf(" H", "2. b"), headings("> # H\n>   2. b\n> c\n"))
        assertEquals(listOf(" H", "b", "c"), headings("# H\n\tb\n  c\nd\n"))
        assertEquals(emptyList<String>(), headings("# H\n  b\nd\n"))
        assertEquals(emptyList<String>(), headings("> # H\n>  %%%\n>  b\n"))
        assertEquals(emptyList<String>(), headings("# H\n%%%\n\tb\n"))
        assertEquals(listOf(" H"), headings("\t## H\n"))
        assertEquals(emptyList<String>(), headings("#\tH\n\tb\n"))
    }

    /** A comment without a closer ends with its item, and the markers below have their colors again. */
    @Test
    fun anOpenCommentHidesOnlyItsItem() {
        assertTrue("1." to CarveColors.LIST_MARKER in covered("- %%% x\n\npara\n\n- 1. a\n"))
        assertTrue("1." to CarveColors.LIST_MARKER in covered("[^1]: d\n\n  %%% x\n\npara[^1]\n\n- 1. a\n"))
        assertTrue("1." to CarveColors.LIST_MARKER !in covered("- %%% x\n  - 1. a\n"))
    }
}
