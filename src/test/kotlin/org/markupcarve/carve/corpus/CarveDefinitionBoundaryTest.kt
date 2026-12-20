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

    @Test
    fun aTermCanSpanACommentButCannotTakeTheNextItem() {
        val src = "- :: term\n%% note\n  : description\n- sibling\n"
        assertTrue(scope(src, ":").contains("markup.list.definition.term.carve"))
        val tokens = CarveTextMateTokenizer.tokenize(src)
        assertTrue(tokens.last { ":" in it.text }.scope.contains(definition))
        assertTrue(tokens.last { "-" in it.text }.scope.contains("markup.list.unnumbered.carve"))
        val body = "    :: term\n    : ```js\n\t  code\n\t  ```\n    : next\n"
        assertTrue(scope(body, "code").contains(raw))
        assertFalse(scope(body, "next").contains(raw))
        val terms = ":: outer\n: :: inner\n  : first\n  :: other\n  : second\n"
        val subsequent = CarveTextMateTokenizer.tokenize(terms).last { "::" in it.text }
        assertTrue(subsequent.scope.contains("markup.list.definition.term.carve"))
        for (depth in listOf(2, 5)) {
            val task = "- ".repeat(depth) + "[x] :: term\n" + " ".repeat(2 * depth + 4) + ": body\n"
            assertTrue(scope(task, "[x]").contains("keyword.control.task-list.carve"))
        }
    }

    @Test
    fun innerCodeStaysRawWithinAWiderCarveExample() {
        val src = "- ````carve\n  ```js\n  *x*\n  ```\n  ````\n# After\n"
        assertFalse(scope(src, "x").contains("markup.bold.carve"))
        assertTrue(scope(src, "After").contains("markup.heading.carve"))
    }

    @Test
    fun aTermOnANestedMarkerLineHasItsOwnDefinitionColumn() {
        val src = "- :: t\n  : :: inner\n    : ```js\n      code\n      ```\n  : next\n"
        assertTrue(scope(src, "code").contains("meta.embedded.block.javascript"))
        assertFalse(scope(src, "next").contains(raw))
        for (marker in listOf("-   ", "1.  ", "- [x]   ")) {
            val indent = "\t".repeat(marker.length / 4)
            val term = "${marker}:: t\n$indent: body\n"
            assertTrue(CarveTextMateTokenizer.tokenize(term).last { ":" in it.text }.scope.contains(definition))
        }
        val nested = "  ```carve\n  ```js\n  x\n  ```\n# After\n"
        assertTrue(scope(nested, "After").contains("markup.heading.carve"))
    }

    @Test
    fun pythonTripleQuotesKeepTheirContentsUntilTheCloser() {
        val src = "- item\n\n  ```py\n  s = \"\"\"first\n  if x:\n  \"\"\"\n  ```\n# After\n"
        assertTrue(scope(src, "if x").contains("string.quoted.multi.python"))
        assertFalse(scope(src, "After").contains(raw))
    }

    @Test
    fun threeBlankLinesOrANestedItemInterruptATerm() {
        for (blanks in 1..3) {
            val src = ":: term\n" + "\n".repeat(blanks) + ": ```js\n  code\n"
            assertTrue(scope(src, "code").contains(raw) == (blanks < 3))
        }
        val nested = "- :: term\n    - second\n  : ```js\n    code\n"
        assertFalse(scope(nested, "code").contains(raw))
        val example = "- ````carve\n  ```\n  *x*\n  ```\n  ````\n# After\n"
        assertFalse(scope(example, "x").contains("markup.bold.carve"))
        assertTrue(scope(example, "After").contains("markup.heading.carve"))
    }

    @Test
    fun declarationAndCommentBoundariesRespectTheEmbeddedLanguage() {
        val ts = "  ```ts\n  let x: number\n  ```\n# After\n"
        assertTrue(scope(ts, "number").contains("meta.type.annotation.ts"))
        assertFalse(scope(ts, "After").contains(raw))
        val java = "- item\n\n  ```java\n  /* note\n  int count = 0;\n  */\n  ```\n"
        assertTrue(scope(java, "count").contains("comment.block.java"))
        val py = "- item\n\n  ```py\n  # Special \"\"\" string\n  print(1)\n  ```\n"
        assertFalse(scope(py, "print").contains("string.quoted.multi.python"))
    }

    @Test
    fun aMarkerRowOwnsItsContinuationAndThreeBlanksEndABody() {
        assertTrue(scope("- | a |\n  + b |\n", "+").contains("markup.table.continuation.carve"))
        for (src in listOf(":: term\n: body\n\n\n\n: next\n", "- :: term\n  : body\n\n\n\n  : next\n")) {
            assertFalse(CarveTextMateTokenizer.tokenize(src).last { ":" in it.text }.scope.contains(definition))
        }
        val ordered = "12. :: t\n\t: ```js\n      body\n      ```\n\t: next\n"
        assertTrue(scope(ordered, "body").contains(raw))
        assertFalse(scope(ordered, "next").contains(raw))
    }
}
