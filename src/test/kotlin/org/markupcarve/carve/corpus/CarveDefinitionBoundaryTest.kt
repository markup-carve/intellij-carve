package org.markupcarve.carve.corpus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CarveDefinitionBoundaryTest {
    private val raw = "markup.raw.block.fenced.code.carve"
    private val definition = "markup.list.definition.carve"

    private fun scope(src: String, word: String, grammar: CarveTextMateTokenizer.Grammar? = null): String {
        val tokens = grammar?.tokenize(src) ?: CarveTextMateTokenizer.tokenize(src)
        return tokens.first { word in it.text }.scope
    }

    @Test
    fun aPeerEndsEveryFenceIncludingItsComments() {
        for ((language, code) in listOf("" to "text", "unknown" to "text", "js" to "/* open", "carve" to "%%%")) {
            val src = "- :: t\n  : ```$language\n    $code\n  : next\n\n# After\n"
            assertTrue(scope(src, code.substringAfterLast(' ')).contains(raw))
            assertFalse(scope(src, "next").contains(raw))
            assertTrue(scope(src, "After").contains("markup.heading.carve"))
        }
    }

    @Test
    fun theRequiredTermSpaceAllowsFurtherIndentation() {
        for (prefix in listOf("  ", "- ")) {
            val src = "${prefix}:: \tterm\n  : body\n"
            assertTrue(scope(src, "::").contains("markup.list.definition.term.carve"))
            assertTrue(CarveTextMateTokenizer.tokenize(src).last { ":" in it.text }.scope.contains(definition))
        }
        val table = "- :: t\n  : a\n    | a |\n  + b |\n  : next\n"
        assertFalse(scope(table, "+").contains("markup.table.continuation.carve"))
        assertFalse(scope(table, "next").contains(definition))
    }

    @Test
    fun quotedRecordsStopAtAPeerAndIndentedHeadersMayStartWithAColon() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val open = ":: t\n: ```$lang\n  a${sep}b\n  1${sep}\"open\n: *after*\n"
            assertFalse(scope(open, "after", grammar).contains(raw))
            val closed = "- :: T\n  : ```$lang\n    : name${sep}score\n    Bob${sep}3\n    ```\n"
            assertTrue(scope(closed, "score", grammar).contains("markup.heading.$lang"))
            assertFalse(scope(closed, "Bob", grammar).contains("markup.heading.$lang"))
        }
    }

    @Test
    fun equivalentColumnsAndLongMarkerChainsKeepTheDefinition() {
        for ((term, indent) in listOf("\t" to "    ", "    " to "\t", "- ".repeat(5) to " ".repeat(10))) {
            val src = "${term}:: term\n$indent: body\n"
            assertTrue(CarveTextMateTokenizer.tokenize(src).last { ":" in it.text }.scope.contains(definition))
        }
        val nested = "- :: t\n  : ```carve\n    :: sub\n  : next\n"
        assertTrue(scope(nested, "sub").contains(raw))
        assertFalse(scope(nested, "next").contains(raw))
    }
}
