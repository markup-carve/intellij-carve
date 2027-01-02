package org.markupcarve.carve.highlight

import com.intellij.openapi.editor.colors.TextAttributesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.CarveConverter

class CarveMarkerScannerTest {

    private fun scan(text: String) =
        CarveMarkerScanner.scan(text).map { Triple(it.range.startOffset, it.range.endOffset, it.key) }

    /** The exact substring a span covers, plus its colour key - the thing that actually matters. */
    private fun covered(text: String): List<Pair<String, TextAttributesKey>> =
        CarveMarkerScanner.scan(text).map { text.substring(it.range.startOffset, it.range.endOffset) to it.key }

    @Test
    fun headingMarkerOnly() {
        assertEquals(listOf("###" to CarveColors.HEADING_MARKER), covered("### Title\n"))
    }

    @Test
    fun equalsHeadingsAndTheBlocksBelowThem() {
        val dash = "-" to CarveColors.LIST_MARKER
        fun heading(run: String) = run to CarveColors.HEADING_MARKER
        for (level in 1..6) assertEquals(listOf(heading("=".repeat(level))), covered("${"=".repeat(level)} Title\n"))
        assertEquals(listOf(heading("=="), dash, dash), covered("== Title\n- a\n- b\n"))
        assertEquals(listOf(heading("=="), "1." to CarveColors.LIST_MARKER), covered("== Title\n1. a\n"))
        assertEquals(listOf(heading("="), heading("==")), covered("= A\n== B\n"))
        assertEquals(listOf(heading("=="), dash), covered("para\n\n== Title\n- a\n"))
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(quote, heading("==")), covered("> == A\n== B\n"))
        assertEquals(
            listOf(heading("=="), dash, "```" to CarveColors.FENCE_MARKER, "```" to CarveColors.FENCE_MARKER),
            covered("== Title\n- ```\n  = x\n  ```\n"),
        )
    }

    @Test
    fun commentTextAndProseInDoubleBracesHoldNoListMarker() {
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash), covered("%%%\n%%% keep writing\n\n- hidden\n%%%\n\n- visible\n"))
        assertEquals(emptyList<Any>(), covered("{{ customer name }}\n- pending\n"))
    }

    /** C2-B-154: a heading goes on over indented lines, and a marker there is text. */
    @Test
    fun indentedLinesBelowAHeadingAreItsText() {
        val dash = "-" to CarveColors.LIST_MARKER
        for (run in listOf("=", "#")) {
            val heading = run to CarveColors.HEADING_MARKER
            assertEquals(listOf(heading, dash), covered("$run T\n  - p\n- o\n"))
            assertEquals(listOf(heading, dash), covered("$run T\n  a\n  - p\n- o\n"))
            assertEquals(listOf(heading, dash), covered("$run T\n%% c\n  - p\n- o\n"))
            assertEquals(listOf(heading, dash), covered("$run T\n  - ```\n- o\n"))
            assertEquals(listOf(heading, dash), covered("$run T\n\n  - p\n"))
            val fence = "```" to CarveColors.FENCE_MARKER
            assertEquals(listOf(heading, fence, fence, dash), covered("$run T\n  ```\n  x\n  ```\n- o\n"))
        }
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(quote, quote, quote, dash), covered("> = T\n>   a\n> == U\n- c\n"))
        assertEquals(listOf("#" to CarveColors.HEADING_MARKER, dash), covered("# T\n  > = T\n  - p\n- o\n"))
        assertEquals(listOf(dash, dash), covered("- o\n# T\n  - p\n"))
    }

    @Test
    fun proseWithALaterMarkerInAnItemIsNoCode() {
        val source = "- p\n  2.{.a}{.b} ```js\n  text\n- next\n"
        assertFalse(CarveMarkerScanner.inFence(source, source.indexOf("text")))
        assertEquals(emptyList<IntRange>(), CarveMarkerScanner.verbatimRanges(source))
    }

    @Test
    fun equalsSignsInProseAreNoHeading() {
        for (text in listOf("==\n", "== \n", "==T\n", "=\tT\n", "======= T\n", "{= mark =}\n", "a\n= b\n- c\n")) {
            assertEquals(text, none, covered(text))
        }
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(quote), covered("> a\n= b\n- c\n"))
        assertEquals(listOf(quote, quote), covered("> a\n> = b\n- c\n"))
        assertEquals(listOf(quote), covered("a\n> == b\n- c\n"))
        assertEquals(none, covered("a\n# b\n= c\n- d\n"))
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash, dash), covered("- a\n= b\n- c\n"))
    }

    /** carve-js reads a `#` line inside a paragraph as its text, so the paragraph goes on below it. */
    @Test
    fun hashLineInsideAParagraphDoesNotEndIt() {
        val quote = ">" to CarveColors.QUOTE_MARKER
        for (below in listOf("- c", "1. c", "= c", "  - c", "- ```", "%% x\n- c", "%% x\n= c")) {
            assertEquals(below, none, covered("a\n# b\n$below\n"))
        }
        assertEquals(none, covered("a\n# b\n# c\n- d\n= e\n"))
        assertEquals(listOf(quote, quote, quote), covered("> a\n> # b\n> - c\n"))
        assertEquals(listOf(quote, quote, quote), covered("> a\n> # b\n> = c\n"))
        assertEquals(listOf(quote, quote), covered("> a\n> # b\n- c\n"))
        // In a list item the next marker still starts an item.
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash, dash), covered("- a\n# b\n- c\n"))
        assertEquals(listOf(dash, dash), covered("- a\n# b\n  - c\n"))
        assertEquals(listOf(dash), covered("- a\n# b\n= c\n"))
        for (text in listOf("# b", "b")) assertEquals(listOf(dash, quote, dash), covered("- a\n> $text\n- c\n"))
        assertEquals(listOf(dash, quote), covered("- a\n\n> b\n- c\n"))
    }

    @Test
    fun blocksThatEndAParagraphWithAHashLineAllowAHeadingBelow() {
        val equals = "=" to CarveColors.HEADING_MARKER
        val dash = "-" to CarveColors.LIST_MARKER
        val fences = List(2) { "```" to CarveColors.FENCE_MARKER }
        for ((block, markers) in listOf(
            "```\nx\n```" to fences,
            "%%%\nx\n%%%" to emptyList(),
            "| x |" to List(2) { "|" to CarveColors.TABLE_PIPE },
            ":::" to listOf(":::" to CarveColors.DIV_MARKER),
            "" to emptyList(),
        )) {
            assertEquals(block, markers + equals, covered("a\n# b\n$block\n= c\n"))
            assertEquals(block, markers + dash, covered("a\n# b\n$block\n- c\n"))
        }
        val plus = "+" to CarveColors.CONTINUATION_MARKER
        assertEquals(listOf(dash, plus, equals), covered("- a\n  # b\n+\n= c\n"))
        val quote = ">" to CarveColors.QUOTE_MARKER
        // Only an open paragraph makes the `- d` below the quote text.
        assertEquals(
            listOf(quote, quote, quote) + fences[0] + quote + quote + fences[1] + quote + dash,
            covered("> a\n> # b\n> ```\n> x\n> ```\n> = c\n- d\n"),
        )
    }

    @Test
    fun indentedHeadingEndsAtItsOwnColumn() {
        val hash = "#" to CarveColors.HEADING_MARKER
        val equals = "=" to CarveColors.HEADING_MARKER
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        for (below in listOf("- c", "  - c", " - c", "# b\n- c")) {
            val markers = if (below.startsWith("#")) listOf(hash, dash) else listOf(dash)
            assertEquals(below, listOf(hash) + markers, covered("  # k\n$below\n"))
        }
        assertEquals(listOf(equals, equals), covered("  = k\n= c\n"))
        assertEquals(listOf(hash), covered("  # k\n   - c\n"))
        assertEquals(listOf(hash), covered("  # k\n%% x\n   = c\n"))
        assertEquals(listOf(hash, dash), covered("  # k\n   > g\n- c\n"))
        assertEquals(listOf(hash, quote), covered("  # k\n > g\n- c\n"))
        assertEquals(listOf(quote, quote, dash), covered(">   # k\n>    x\n- c\n"))
        assertEquals(listOf(hash, dash), covered("\t# k\n- c\n"))
        assertEquals(listOf(hash), covered(" \t# k\n\t - c\n"))
        // A no-break space is text, not indentation.
        assertEquals(listOf(hash), covered(" # k\n \u00a0text\n- c\n"))
        for (below in listOf("  - c", "   - c", "- c")) {
            assertEquals(below, listOf(dash, hash, dash), covered("- a\n\n  # k\n$below\n"))
        }
        assertEquals(listOf(dash), covered("- a\n  = k\n"))
    }

    @Test
    fun quoteInsideAnItemKeepsTheList() {
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(dash, quote, dash), covered("- a\n\n  > b\n- c\n"))
        assertEquals(listOf(dash, quote, quote, dash), covered("- a\n\n  > b\n  > # c\n- d\n"))
        assertEquals(listOf(dash, quote, dash), covered("- a\n\n  > b\nx\n- d\n"))
        // Deeper lines are the quote's text, a fence included.
        assertEquals(listOf(dash, quote), covered("- a\n\n  > q\n  2. b\n"))
        assertEquals(listOf(dash, quote), covered("- a\n\n  > q\n  2. ```\n     c\n\n  tail\n"))
        assertEquals(listOf(dash, quote, dash) + List(2) { "```" to CarveColors.FENCE_MARKER }, covered("- a\n\n  > q\n- ```\n  c\n  ```\n"))
    }

    @Test
    fun headingAsItemTextLeavesNoParagraphOpen() {
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        val hash = "#" to CarveColors.HEADING_MARKER
        for (item in listOf("- # a", "- = a", "- [ ] # a", "1. [ ] # a")) {
            val markers = covered("$item\n")
            assertEquals(item, markers + quote, covered("$item\n> b\n- c\n"))
            assertEquals(item, markers, covered("$item\ntext\n- c\n"))
            assertEquals(item, markers + ("=" to CarveColors.HEADING_MARKER), covered("$item\n= b\n"))
            assertEquals(item, markers + dash, covered("$item\n  - c\n"))
        }
        assertEquals(listOf(dash, dash), covered("- # a\n   # b\n- c\n"))
        assertEquals(listOf(dash, hash, dash), covered("- # a\n  # b\n- c\n"))
        for (heading in listOf("- # a", "- a\n\n  # b")) {
            assertEquals(heading, covered("$heading\n") + dash, covered("$heading\n+\n- c\n"))
            assertEquals(heading, covered("$heading\n"), covered("$heading\n+\n  - c\n"))
        }
    }

    @Test
    fun quoteMarkBelowAParagraphIsItsText() {
        val quote = ">" to CarveColors.QUOTE_MARKER
        val dash = "-" to CarveColors.LIST_MARKER
        for (line in listOf(">", ">\n>", "> :::", "> | x |")) {
            val marks = List(line.count { it == '>' }) { quote }
            assertEquals(line, marks, covered("a\n$line\n  = c\n- d\n"))
        }
        assertEquals(listOf(quote, quote, dash), covered("> a\n>\n- d\n"))
        assertEquals(listOf(dash, quote, dash), covered("- a\n>\n- c\n"))
        assertEquals(listOf(dash, quote, quote, dash), covered("- > a\n  >\n  > # b\n- c\n"))
        // Below these a quote is a real one, with its table.
        val pipes = List(2) { "|" to CarveColors.TABLE_PIPE }
        for (above in listOf("[r]: /u\n", "*[AB]: x\n", ":: t\n: > q\n  ", "[^a]: > q\n  ", "- {.x}\n  ", "- | a |\n  ", "- > q\n  ")) {
            assertEquals(above, listOf(quote) + pipes, covered("$above> | x |\n").takeLast(3))
        }
        assertEquals(listOf(quote, dash), covered("[r]: /u\n>\n- b\n"))
    }

    @Test
    fun referenceLinesOpenNoParagraph() {
        val hash = "#" to CarveColors.HEADING_MARKER
        val dash = "-" to CarveColors.LIST_MARKER
        for (line in listOf("[r]: u", "*[A]: b")) {
            assertEquals(line, listOf(dash), covered("$line\n- d\n"))
            assertEquals(line, listOf(hash, dash), covered("$line\n# b\n- d\n"))
            assertEquals(line, covered("1. [x] # x\n") + dash, covered("1. [x] # x\n$line\n- a\n"))
            assertEquals(line, emptyList<Any>(), covered("a\n$line\n- d\n"))
        }
        assertEquals(emptyList<Any>(), covered("[^a]: u\n- d\n"))
        for (text in listOf("[r]: u v", "[Note]: see \"quoted\" text", "[r]: /u \"T", "[r]:\t/u", "[ ]: /u")) {
            assertEquals(text, emptyList<Any>(), covered("$text\n- d\n"))
        }
        for (line in listOf("[r]: /u \"T\"", "[r]: /u 'a \"b\" c'", "[r]: /u {.x}", "[r]: /u \"T\" {.x}")) {
            assertEquals(line, listOf(dash), covered("$line\n- d\n"))
        }
        assertEquals(listOf(dash), covered("*[A]: b\n  - c\n- d\n"))
        val div = ":::" to CarveColors.DIV_MARKER
        assertEquals(listOf(div), covered("::: x\n[r]: u\n- d\n"))
        assertEquals(listOf(div, div, dash), covered("::: x\n:::\n[r]: u\n- d\n"))
        assertEquals(listOf("::::" to CarveColors.DIV_MARKER, div), covered(":::: x\n:::\n[r]: u\n- a\n"))
        assertEquals(listOf(div, dash, div), covered("::: x\n- ::: y\n  a\n  :::\n\n[r]: u\n- b\n"))
    }

    /** A bare run closes only a div of its own container, and a div ends with its list item. */
    @Test
    fun aDivBelongsToTheItemThatOpensIt() {
        val dash = "-" to CarveColors.LIST_MARKER
        val div = ":::" to CarveColors.DIV_MARKER
        val tail = "\n[a]: x\n- b\n"
        // `:::` on an item's own line takes no color, as before.
        // A div is still open, so the reference is a paragraph and `- b` its text.
        assertEquals(listOf(div, dash), covered("::: note\n\n- :::\n$tail"))
        assertEquals(listOf(div, dash, div), covered("::: note\n\n- a\n\n  :::\n$tail"))
        assertEquals(listOf(dash, div), covered("- ::: note\n\nfoo\n\n:::\n$tail"))
        assertEquals(listOf(dash, div), covered("- ::: note\n:::\n$tail"))
        assertEquals(listOf(dash, div), covered("- :::\nfoo\n  :::\n$tail"))
        assertEquals(listOf(div), covered(": ::: d\n :::\n$tail"))
        // No div is open, so the reference stands alone and `- b` is an item.
        assertEquals(listOf(dash, dash), covered("- ::: note\n$tail"))
        assertEquals(listOf(dash, div, dash), covered("- ::: note\n\n  foo\n\n  :::\n$tail"))
        assertEquals(listOf(dash, dash, dash), covered("- ::: note\n\n- :::\n$tail"))
        assertEquals(listOf(dash, dash, div, dash), covered("- - ::: note\n\n  :::\n$tail"))
        assertEquals(listOf(div, dash, div, dash), covered("::: note\n\n- ::: note\n\n  foo\n\nbar\n\n:::\n$tail"))
        assertEquals(listOf(div, dash), covered(":: t\n: ::: d\n  :::\n$tail"))
        assertEquals(listOf(div, div, dash), covered(":::\n[^f]: ::: n\n :::\n$tail"))
        assertEquals(
            listOf(dash, ">" to CarveColors.QUOTE_MARKER, div, dash),
            covered("- :::\n  foo\n> q\n  :::\n$tail"),
        )
        assertEquals(
            listOf(dash, div, dash),
            covered("- :::\n  foo\n# H\n  :::\n$tail"),
        )
    }

    /** An item that opens a div holds no paragraph, so a flush-left line ends the list. */
    @Test
    fun aDivOpenerLeavesNoParagraphOpen() {
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash), covered("- :::\nfoo\n- b\n"))
        assertEquals(listOf(dash, dash), covered("- a\nfoo\n- b\n"))
        assertEquals(listOf(dash, dash), covered("- :::\n- b\n"))
        // Text in the item's div takes no nested item, but a sibling ends it.
        assertEquals(listOf(dash), covered("- :::\n  foo\n  - b\n"))
        assertEquals(listOf(dash, dash), covered("- :::\n  foo\n- b\n"))
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(quote, dash), covered("> - :::\n- b\n"))
        assertEquals(listOf(quote, quote), covered("> q\n> - :::\n- b\n"))
    }

    @Test
    fun itemsGoOnBelowQuotesTermsAndAttributes() {
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        val fence = "```" to CarveColors.FENCE_MARKER
        assertEquals(
            listOf(dash, quote, dash, dash, dash, fence, fence),
            covered("- ::: note\n  > q\n\n  text\n- b\n- c\n- ```\n  x\n  ```\n"),
        )
        assertEquals(listOf(dash, quote, dash), covered("- a\n\n  > q\n\n  text\n- b\n"))
        assertEquals(listOf(dash, dash, dash), covered("  - c\n  {.k}\n  foo\n  - d\n  - e\n"))
        assertEquals(List(3) { quote }, covered("> text\n> - a\n> - ::: note\n- b\n"))
        assertEquals(listOf(dash, quote, quote, dash), covered("- a\n> - q\n> - ::: d\nfoo\n- b\n"))
        assertEquals(listOf(dash, dash, quote, dash), covered("- - ::: n\n  > q\n  - p\n"))
        assertEquals(listOf(dash, dash), covered("- ::: n\n[^f]: note\n  - c\n"))
        assertEquals(listOf(dash), covered(":: t\n: d\n  - c\n"))
        assertEquals(none, covered("[^f]: ::: n\n  foo\n  - c\n"))
        assertEquals(listOf(dash, dash), covered("- :::\n[^f]: - x\n- b\n"))
        assertEquals(listOf(quote, quote), covered("> > r\n> - ::: d\n- p\n"))
        assertEquals(listOf(dash, dash), covered("- :: t\n  : d\n- b\n"))
        assertEquals(none, covered("[^f]: - x\n\n  foo\n- b\n"))
        assertEquals(listOf(dash, quote, dash), covered("- ::: n\n  > - ::: n\n\n    foo\n- b\n"))
        assertEquals(none, covered("foo\n:: t\n: ::: d\n- a\n"))
        assertEquals(listOf(quote), covered(":: t\n> q\n: ::: d\n- a\n"))
        assertEquals(listOf(dash, quote, dash, dash), covered("- :::\n> :: t\n- a\n- b\n"))
        assertEquals(listOf(dash, ":::" to CarveColors.DIV_MARKER), covered("- :: t\nbar\n  :::\n[a]: x\n- b\n"))
    }

    /** Only six constructs end an open paragraph (C2-B-014 to C2-B-019, C2-B-200). */
    @Test
    fun attributesTermsRulesAndQuotesInAParagraphAreText() {
        val dash = "-" to CarveColors.LIST_MARKER
        for (text in listOf("---", "___", "{.k}", ":: t")) {
            assertEquals(text, none, covered("foo\n$text\n- b\n"))
            assertEquals(text, listOf(dash, dash), covered("- a\n$text\n  foo\n- b\n"))
        }
        assertEquals(none, covered("foo\n\n---\n- b\n"))
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(dash, quote, dash), covered("- b\n> :::\n---\n- b\n"))
        assertEquals(listOf(quote, quote, dash), covered("> q\n> :::\n- b\n"))
        // A definition line at column 0 ends a footnote (C2-B-016).
        assertEquals(none, covered("[^f]: n\n*[A]: b\n  - c\n"))
        assertEquals(listOf(dash), covered("[^f]: n\n[a]: x\n- b\n"))
        assertEquals(listOf(dash, "1." to CarveColors.LIST_MARKER), covered("- :::\n[^f]: n\n[a]: x\n1. ::: n\n"))
    }

    /** Without a blank line, a nested list starts with a bullet or the value 1 (C2-B-015). */
    @Test
    fun aLaterNumberStartsNoNestedList() {
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(none, covered(":: t\n: d\n  2024. text\n- c\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered(":: t\n: d\n  1. text\n"))
        assertEquals(listOf(dash), covered("- a\n  2. b\n"))
        assertEquals(listOf(dash, "a)" to CarveColors.LIST_MARKER), covered("- a\n  a) b\n"))
        assertEquals(listOf(dash), covered("- a\n  b) b\n"))
    }

    /** A break, a comment or attributes leave an item without a paragraph. */
    @Test
    fun anItemWithoutTextEndsAtAFlushLeftLine() {
        val dash = "-" to CarveColors.LIST_MARKER
        for (text in listOf("***", "%% c", "{.k}")) assertEquals(text, listOf(dash), covered("- $text\nfoo\n- b\n"))
    }

    @Test
    fun fencesInQuotesAndDefinitions() {
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        val fence = "```" to CarveColors.FENCE_MARKER
        assertEquals(
            listOf(quote, quote, dash, fence, quote, quote, fence),
            covered("> - a\nlazy\n> - ```\n>   x\n>   ```\n"),
        )
        assertEquals(listOf(quote, quote, quote, fence, dash), covered("> foo\n> > ```\nfoo\n> ```\n- b\n"))
        assertEquals(1, covered("> # H\n>   ```\n").count { it == fence })
        assertEquals(listOf(quote, quote, quote, fence), covered("> > x\n> q\n> > ```\n"))
        assertEquals(listOf(fence, fence, dash), covered("[^f]: ```\n  - c\n  ```\n- a\n"))
        assertEquals(listOf(fence, fence, dash), covered(":: t\n: ```\n  - c\n  ```\n- a\n"))
    }

    /** A term goes on over indented lines, as a heading does. */
    @Test
    fun indentedLinesBelowATermAreItsText() {
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash), covered(":: t\n  - c\n- b\n"))
        assertEquals(listOf(dash), covered(":: t\n  foo\n{.k}\n- b\n"))
    }

    @Test
    fun aQuoteInAnItemKeepsItsTextAndEndsWithTheItem() {
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        val lazyFence = "- a\n  ::: note\n  > q\n  - ```\n    | x |\n  :::\n"
        assertEquals(emptyList<IntRange>(), CarveMarkerScanner.verbatimRanges(lazyFence))
        assertEquals(emptyList<IntRange>(), CarveMarkerScanner.verbatimRanges("- a\n> ```\n> x\n"))
        assertTrue(CarveMarkerScanner.verbatimRanges("[^f]: n\n  - ```\n").isNotEmpty())
        assertEquals(listOf(dash, quote), covered("  - a\n\n    > q\n\n  foo\n  - b\n"))
        assertEquals(listOf(dash, quote, quote), covered("- {.x}\n> q\n> - b\n- c\n"))
    }

    @Test
    fun aPlusKeepsTheItemOpenOnlyWhereItAttaches() {
        val dash = "-" to CarveColors.LIST_MARKER
        val plus = "+" to CarveColors.CONTINUATION_MARKER
        assertEquals(listOf(dash, plus, dash), covered("- a\n+\nfoo\n- b\n"))
        assertEquals(listOf(dash, plus, dash), covered("- a\n+\n---\n- b\n"))
        val div = ":::" to CarveColors.DIV_MARKER
        // A div it attaches holds its flush-left body.
        assertEquals(listOf(dash, plus, div, div), covered("- a\n+\n::: note\n[r]: url\n- b\n:::\n"))
        // The attached paragraph takes no second one (C2-B-242).
        assertEquals(listOf(dash, plus, plus, dash), covered("- a\n+\nfoo\n+\n= h\n- b\n"))
        assertEquals(listOf(dash, plus, dash), covered("  - a\n+\nfoo\n  - b\n"))
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(dash, plus, quote, dash), covered("- a\n+\n> q\n- b\n"))
        val pipe = "|" to CarveColors.TABLE_PIPE
        assertEquals(listOf(dash, pipe, pipe, plus, dash), covered("- a\n  | a |\n+\n---\n- b\n"))
        assertEquals(listOf(dash, dash, dash), covered("- | a |\n+\n- b\n- c\n"))
        assertEquals(listOf(dash, dash, dash, dash), covered("- b\n+\n:: t\n  - x\n  - y\n- c\n").filter { it != plus })
        // The `+` is text here, with its color, and the lines below go on with it.
        assertEquals(listOf(dash, plus), covered("- a\n\n+\nfoo\n- b\n"))
        assertEquals(listOf(dash, plus), covered("- ::: n\n+\n[a]: x\n- b\n"))
    }

    /** A `+` attaches what follows to the innermost quote, a list included (markup-carve/intellij-carve#412). */
    @Test
    fun aPlusAttachesAListToAQuote() {
        val dash = "-" to CarveColors.LIST_MARKER
        val plus = "+" to CarveColors.CONTINUATION_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(quote, plus, dash), covered("> # h\n+\n- d\n"))
        assertEquals(listOf(quote, plus, dash, dash), covered("> q\n+\n- a\n- b\n"))
        assertEquals(listOf(quote, plus, "2." to CarveColors.LIST_MARKER), covered("> q\n+\n2. a\n"))
        assertEquals(listOf(quote, plus, dash), covered("  > q\n+\n- a\n"))
        assertEquals(listOf(quote, plus, dash), covered("> q\npara\n+\n- a\n"))
        assertEquals(listOf(quote, plus, dash), covered("> q\n+\n{.k}\n- a\n"))
        assertEquals(listOf(quote, quote, dash), covered("> q\n> ***\n- a\n"))
        // Only its own list goes on there.
        assertEquals(listOf(quote, plus, dash), covered("> q\n+\n- a\n1. b\n- c\n"))
        assertEquals(listOf(dash, plus, dash, "1." to CarveColors.LIST_MARKER), covered("- > q\n+\n- a\n1. b\n"))
        // It attaches nothing below an empty quote line or a term, and the line below it is text.
        assertEquals(listOf(quote), covered(">\n+\n- a\n"))
        assertEquals(listOf(quote), covered("> :: t\n+\n- a\n"))
        // An attached paragraph takes a second `+` and the list below it.
        for (text in listOf("> q\n+\n+\n- a\n", "> q\n+\npara\n- a\n")) assertEquals(text, 0, covered(text).count { it == dash })
        assertEquals(1, covered("- > q\n+\npara\n- b\n").count { it == dash })
    }

    @Test
    fun siblingsGoOnBelowWhatAPlusAttached() {
        val dash = "-" to CarveColors.LIST_MARKER
        for (text in listOf(
            "- a\n+\npara\n- b\n",
            "- a\n+\n> q\n>\n> r\n- b\n",
            "- a\n+\n:: T\n: D\n- b\n",
            "- a\n+\n:: T\n: D\n: E\n:: U\n- b\n",
            "- a\n+\n:: T\n+\n- b\n",
            "- a\n+\n{.k}\n> q\n>\n> r\n- b\n",
            "- a\n+\n:: T\n: D\n  - b\n",
            "- a\n+\n> q\n>\n> r\n  - b\n",
        )) assertEquals(text, 2, covered(text).count { it == dash })
        // A block outside the item ends it.
        assertEquals(1, covered("- a\n+\n> q\n***\n> r\n- b\n").count { it == dash })
        assertEquals(1, covered("- :: t\n+\n- a\n").count { it == dash })
        assertEquals(1, covered("- a\n+\n>\n+\n- b\n").count { it == dash })
        // A number other than 1 starts no list in a paragraph.
        assertEquals(none, covered("- a\n+\npara\n2. b\n").filter { it.first == "2." })
    }

    /** The number of list markers that the engine reads below blocks attached in and around other containers. */
    @Test
    fun attachedBlocksKeepTheContainersAroundThem() {
        for ((text, items) in listOf(
            // The item around the quote goes on.
            "- > q\n+\npara\n\n  more\n- b\n- c\n" to 3,
            "- > q\n+\n| a |\n\n  more\n- b\n" to 2,
            "- a\n\n  > q\n+\npara\n\n  more\n- b\n" to 2,
            "- > q\n+\n> r\n- b\n" to 1,
            // A description list takes only siblings of the item that it is attached to.
            "* a\n+\n:: T\n: D\n- b\n" to 1,
            "1. a\n+\n:: T\n: D\n- b\n- c\n" to 1,
            "- a\n  - b\n+\n:: T\n: D\n- c\n- d\n" to 2,
            // An indented `+` attaches nothing, and neither does one in attached text.
            "1. a\n   - x\n   +\n   para\n2. b\n" to 3,
            "- a\n+\n- b\n+\n+\n2. t\n" to 3,
            // The term ends with its div or at a fence.
            "- a\n  ::: n\n  :: T\n  : D\n  :::\n+\npara\n- b\n- c\n" to 3,
            "- :: T\n  ```\n  ```\n+\n- b\n" to 2,
            // The attached div holds the second `+` as text.
            "- a\n+\n::: n\n> q\n+\n- b\n:::\n- c\n" to 2,
            "::: n\n> q\n+\n- b\n- c\n:::\n" to 2,
            // The sibling and the lists below it stand outside the attached block.
            "1. x\n+\n2. > x\n   >\n   > y\n3. z\n4. t\n" to 4,
            "- x\n+\n- y\n- z\n- > q\n  >\n  > r\n- w\n- v\n" to 6,
            "- a\n+\n{.k}\n1. b\n2. c\n3. d\n- e\n" to 5,
            "- a\n+\n%% c\na) b\nb) c\n- e\n" to 4,
            "- x\n  - y\n  +\n  :: T\n  : D\n  - z\n  - zz\n- w\n" to 5,
            "- - a\n\n  | t |\n  +\n  para\n  - b\n" to 3,
            // A paragraph attached to an item in the quote of an item.
            "- > - a\n+\npara\n- b\n" to 2,
            "- > x\n+\n# H\n+\npara\n- b\n" to 1,
            // A second `+` below an attached block.
            "- a\n+\n```\nx\n```\n+\npara\n- b\n" to 2,
            "- a\n+\n# H\n+\npara\n- b\n" to 2,
            "- a\n+\n# H\n+\n- sub\n- sib\n" to 3,
            "- a\n+\n| a |\n| b |\n+\n- b\n" to 2,
            "- a\n+\n::: n\nx\n:::\n+\n- b\n" to 2,
            "- a\n  - b\n+\n```\nx\n```\n+\n:: T\n: D\n- c\n" to 2,
            // A list attached to a quote ends at a blank line.
            "> q\n+\n- a\n\n  more\n- b\n" to 1,
            "> q\n+\n- a\n\n- b\n- c\n" to 3,
            // Items nested below the attached block go on as any other.
            "- a\n+\npara\n  - c\n2. y\n3. z\n" to 4,
            "- > a\n+\n- > b\n  >\n  > c\n- d\n" to 3,
            "- > a\n+\n> - # h\n- c\n- d\n" to 3,
            // The items of an attached list take no `+` of their own.
            "1. a\n+\n- x\n- y\n+\npara\n2. b\n" to 4,
            "1. a\n+\n- x\n\n  more\n+\npara\n2. b\n" to 3,
            "1. a\n+\n- b\n\n  # H\n+\npara\n2. c\n" to 3,
            "> q\n+\n- a\n***\n1. x\n2. y\n3. z\n" to 4,
            // The marker at 4 stands in a quote.
            "- > - q\n  >\n  >   more\n+\npara\n- b\n- c\n" to 3,
            "> :: T\n>\n> : D\n+\n- a\n" to 0,
            // Nested below an attached heading.
            "- a\n+\n# H\n  - n\n- b\n" to 3,
            "> q\n+\n| a |\n| b |\n+\n- x\n" to 1,
            // Neither a term in a quote nor one attached to it takes a list.
            "> :: T\n> : one\n>\n>   text\n+\n- a\n" to 0,
            "- > q\n+\n:: T\n+\n- b\n" to 1,
            // A footnote starts only at column 0, and a comment leaves no paragraph open.
            "- [^1]: x\n  - y\n" to 2,
            "- > a\n+\n> %% c\n- g\n" to 2,
            // The attached div ends with the item.
            "- > q\n+\n::: n\nx\n:::\n- c\n\n> q\n+\n- a\n" to 3,
            "- a\n+\n***\n+\npara\n- b\n" to 2,
            "- a\n+\n::: n\nx\n\ny\n:::\n+\npara\n- b\n" to 2,
        )) assertEquals(text, items, covered(text).count { it.second == CarveColors.LIST_MARKER })
        // The fence ends at the dedent, so the heading below is one.
        val fenced = covered("- > q\n+\npara\n\n  ```\n  x\n\npara\n- b\n# H\n\n# I\n")
        assertEquals("#" to CarveColors.HEADING_MARKER, fenced.last())
    }

    /** The lines of the list markers and of the fence markers, as the engine reads them. */
    @Test
    fun attachedBlocksOpenItemsAndFencesOnTheLinesOfTheEngine() {
        fun linesOf(text: String, key: TextAttributesKey) = CarveMarkerScanner.scan(text).filter { it.key == key }
            .map { span -> text.take(span.range.startOffset).count { it == '\n' } }
        for ((text, items, fences) in listOf(
            // A marker of another style is text, and so is a fence on its line.
            Triple("> q\n+\n- a\n1. ```\n   code\n   ```\n- b\n", listOf(2), listOf(5)),
            Triple("> q\n+\n- a\n1. b\n> ```\n> - x\n> ```\n", listOf(2), listOf(4, 6)),
            // A deeper quote mark is text, and so is one below a further `+`.
            Triple("> q\n+\n- a\n1. b\n> > ```\n> > - z\n> > ```\n- b\n", listOf(2), listOf()),
            Triple("> > q\n+\n- a\n1. b\n> > ```\n> > ```\n", listOf(2), listOf(4, 5)),
            Triple("> q\n+\n- a\n1. b\n+\npara\n> ```\n", listOf(2), listOf()),
            // An attached heading takes no list that starts at another number.
            Triple("- a\n+\n# H\n  2. b\n", listOf(0), listOf()),
            Triple("- a\n  3. b\n+\n# H\n  4. c\n", listOf(0), listOf()),
            Triple("- a\n+\n# H\n  1. b\n", listOf(0, 3), listOf()),
            // The attached description stands at column 0.
            Triple("- a\n  - y\n+\n:: T\n: d\n  1. b\n", listOf(0, 1, 5), listOf()),
            // Letters and Roman numerals are two styles, and a lone Roman digit fits both.
            Triple("> q\n+\na) x\nii) y\n", listOf(2), listOf()),
            Triple("> q\n+\ni) x\nj) y\n", listOf(2), listOf()),
            Triple("> q\n+\na) x\ni) y\n", listOf(2, 3), listOf()),
            Triple("> q\n+\ni) x\nv) y\nvi) z\n", listOf(2, 3, 4), listOf()),
            Triple("i) x\nv) y\n+\npara\nvi) z\n", listOf(0, 1, 4), listOf()),
            // A footnote label attached to a quote is text.
            Triple("- > q\n+\n[^f]: foo\n\n  more\n- b\n", listOf(0, 5), listOf()),
            // The second `+` is the attached paragraph.
            Triple("- > q\n+\n{.k}\n+\npara\n- b\n", listOf(0), listOf()),
            Triple("- > q\n+\n+\npara\n- b\n", listOf(0), listOf()),
            // A quote mark left of the item's text starts no quote, and so no fence.
            Triple("- > q\n  +\n  more\n> ```\n> - x\n> ```\n", listOf(0), listOf()),
            Triple("- > q\n> ```\n> - x\n> ```\n- c\n", listOf(0, 4), listOf()),
        )) {
            assertEquals(text, items, linesOf(text, CarveColors.LIST_MARKER))
            assertEquals(text, fences, linesOf(text, CarveColors.FENCE_MARKER))
        }
    }

    /** A fence in a quote is code, also below an earlier `+` or a list in that quote. */
    @Test
    fun quotedFencesInItemsStayCode() {
        for (text in listOf(
            "- a\n+\n> q\n- b\n+\n> ```\n> - x\n> ```\n- c\n",
            "- a\n+\npara\n- b\n+\n> ```\n> - x\n> ```\n- c\n",
            "- > - a\n  >\n  > ```\n  > # c\n  > ```\n",
        )) {
            assertEquals(text, 2, covered(text).count { it.second == CarveColors.FENCE_MARKER })
            assertEquals(text, 3, CarveMarkerScanner.verbatimRanges(text).size)
        }
    }

    @Test
    fun aQuoteMarkInTheTextOfAnItemOrDescriptionStartsNoQuote() {
        val dash = "-" to CarveColors.LIST_MARKER
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(listOf(dash, quote, dash), covered("- a\n\n  > q\n  - d\n"))
        assertEquals(listOf(dash, quote, quote, dash), covered("- d\n>\n> a\n- e\n"))
        assertEquals(listOf(quote), covered(":: t\n: def\n>\n- d\n"))
        assertEquals(listOf(quote), covered("[^f]: n\n>\n- d\n"))
        assertEquals(1, covered("- > q\n>\n>\n  2. b\n").count { it.second == CarveColors.LIST_MARKER })
        assertEquals(listOf(dash), covered("- :: t\n  : d\n  - b\n"))
        assertEquals(listOf(dash, dash), covered("- :: t\n  : d\n    - b\n"))
    }

    /** Each of these overflowed the stack of `java.util.regex`. */
    @Test
    fun longAttributeBlocksAreScanned() {
        val dash = "-" to CarveColors.LIST_MARKER
        for (quote in listOf("\"", "'")) {
            val value = "A\\$quote}".repeat(20_000)
            assertEquals(listOf(dash), covered("-{title=$quote$value$quote} item\n"))
            assertEquals(listOf("a." to CarveColors.LIST_MARKER), covered("a.{title=$quote$value$quote}  item\n"))
            assertEquals(
                listOf("#" to CarveColors.HEADING_MARKER),
                covered("{title=$quote$value$quote}\n# Heading\n"),
            )
            // Unclosed, so the brace is text and the line is prose.
            assertEquals(none, covered("-{title=$quote$value} item\n"))
        }
        assertEquals(listOf(dash), covered("-{${".a ".repeat(20_000)}} item\n"))
        assertEquals(listOf(dash), covered("-{:en${"-de".repeat(20_000)}} item\n"))
    }

    @Test
    fun bulletAndOrdered() {
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("- item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1. item\n"))
    }

    @Test
    fun taskStateCharactersHaveDistinctEditorKeys() {
        val states = listOf(
            ' ' to CarveColors.TASK_OPEN, '_' to CarveColors.TASK_OPEN,
            '/' to CarveColors.TASK_PROGRESS, '!' to CarveColors.TASK_BLOCKED,
            'x' to CarveColors.TASK_DONE, '-' to CarveColors.TASK_DROPPED,
            '>' to CarveColors.TASK_DEFERRED, '?' to CarveColors.TASK_UNCERTAIN,
        )
        for ((state, key) in states) {
            assertEquals(listOf("-" to CarveColors.LIST_MARKER, state.toString() to key), covered("- [$state] task\n"))
        }
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("- [|] literal\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("- [/]\n"))
    }

    @Test
    fun continuationIsNotABullet() {
        // A lone `+` is a continuation, not a list bullet (bullets are `-` / `*`).
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash, "+" to CarveColors.CONTINUATION_MARKER), covered("- a\n+\nb\n"))
        // With no open container it is text (markup-carve/carve#3445).
        assertEquals(none, covered("+\n"))
    }

    /**
     * A `>` marker takes a space, or stands alone on its line. Verified against
     * carve-rs: every shape below except the last two renders as a paragraph.
     * `>>` is not a nested marker - that is written `> > x`, a space per marker -
     * and a TAB does not separate (markup-carve/carve#525).
     */
    /**
     * MARKER REQUIRES CONTENT (markup-carve/carve#513).  A marker alone on its
     * line is prose, and trailing whitespace is not content: carve-rs renders
     * both `#` and `#<space>` as `<p>#</p>`.
     *
     * The separator is a space or tab, never any other Unicode space, so a
     * heading whose content starts with NBSP is still a heading.
     */
    @Test
    fun blockMarkersNeedContent() {
        val none = emptyList<Pair<String, TextAttributesKey>>()
        assertEquals(none, covered("#\n"))
        assertEquals(none, covered("# \n"))
        assertEquals(none, covered("-\n"))
        assertEquals(none, covered("- \n"))
        assertEquals(none, covered("1.\n"))
        assertEquals(none, covered("1. \n"))

        assertEquals(listOf("#" to CarveColors.HEADING_MARKER), covered("# H\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("- item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1. item\n"))
        assertEquals(listOf("#" to CarveColors.HEADING_MARKER), covered("# \u00a0Title\n"))
    }

    @Test
    fun quoteMarkerNeedsASpace() {
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered(">no space\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered(">>x\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered(">> x\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered(">\tx\n"))
        assertEquals(listOf(">" to CarveColors.QUOTE_MARKER), covered(">\n"))
        assertEquals(listOf(">" to CarveColors.QUOTE_MARKER), covered("> real quote\n"))
    }

    @Test
    fun divAndQuote() {
        assertEquals(listOf(":::" to CarveColors.DIV_MARKER), covered("::: note\n"))
        assertEquals(listOf(">" to CarveColors.QUOTE_MARKER), covered("> quote\n"))
    }

    @Test
    fun tablePipesButNotStrayPipe() {
        assertEquals(
            listOf("|" to CarveColors.TABLE_PIPE, "|" to CarveColors.TABLE_PIPE, "|" to CarveColors.TABLE_PIPE),
            covered("| a | b |\n"),
        )
        // A single pipe in prose is not a table row.
        assertTrue(scan("use a | b in text\n").isEmpty())
    }

    @Test
    fun fenceMarkersColoredAndBodyLeftAlone() {
        val text = "```js\nconst a = 1 <1>\n# not a heading in code\n```\n"
        val spans = covered(text)
        // Two fence markers, nothing from the body (no heading marker for the `#` inside).
        assertEquals(listOf("```" to CarveColors.FENCE_MARKER, "```" to CarveColors.FENCE_MARKER), spans)
    }

    @Test
    fun plusFollowedByProseIsNotAContinuation() {
        // Only a lone `+` line, or a `+ ... |` table row, is a continuation.
        assertTrue(scan("+ not a continuation\n").isEmpty())
        assertTrue(scan("- a\n+ not a continuation\n").none { it.third == CarveColors.CONTINUATION_MARKER })
        // A `+ ... |` row continues a table row and nothing else: on its own, carve-js
        // renders it as a paragraph.
        assertEquals(
            listOf(
                "|" to CarveColors.TABLE_PIPE,
                "|" to CarveColors.TABLE_PIPE,
                "|" to CarveColors.TABLE_PIPE,
                "+" to CarveColors.CONTINUATION_MARKER,
            ),
            covered("| a |\n+ x |\n"),
        )
        assertTrue(scan("+ x |\n").isEmpty())
    }

    @Test
    fun orderedItemsHoldTaskBoxes() {
        val done = "x" to CarveColors.TASK_DONE
        for (marker in listOf("1.", "2)", "a.", "iv.", "A)", ".")) {
            val item = marker to CarveColors.LIST_MARKER
            assertEquals(marker, listOf(item, done), covered("$marker [x] a\n"))
            assertEquals(marker, listOf(item), covered("$marker  [x] a\n"))
        }
        val upper = "A." to CarveColors.LIST_MARKER
        assertEquals(listOf(upper, done), covered("A.  [x] a\n"))
        assertEquals(listOf(upper), covered("A.   [x] a\n"))
        val number = "1." to CarveColors.LIST_MARKER
        assertEquals(listOf(number), covered("1. [x]\ta\n"))
    }

    @Test
    fun aHeadingFollowsAnItemWhoseMarkerHasAttributes() {
        assertEquals("#" to CarveColors.HEADING_MARKER, covered("A.{.c}  [x] # H\n# Next\n").last())
    }

    @Test
    fun aTabBeforeABoxMakesItText() {
        for (text in listOf("a", "```\n   b\n   ```")) {
            assertFalse(text, covered("1. \t [x] $text\n").any { it.second == CarveColors.TASK_DONE })
        }
    }

    @Test
    fun tildesAreNoFence() {
        assertEquals(listOf("#" to CarveColors.HEADING_MARKER), covered("~~~\n\n# a\n\n~~~\n"))
        assertFalse(CarveMarkerScanner.inFence("~~~\nx\n~~~", 4))
    }

    @Test
    fun strayBacktickKeepsThePipes() {
        val pipe = "|" to CarveColors.TABLE_PIPE
        assertEquals(List(3) { pipe }, covered("| a ` b | c |\n"))
        assertEquals(List(2) { pipe }, covered("| `` a ` | b `` |\n"))
    }

    @Test
    fun orderedMarkerForms() {
        // Digit run or single letter, with `.` or `)`.
        assertEquals(listOf("10." to CarveColors.LIST_MARKER), covered("10. item\n"))
        assertEquals(listOf("1)" to CarveColors.LIST_MARKER), covered("1) item\n"))
        assertEquals(listOf("a." to CarveColors.LIST_MARKER), covered("a.  item\n"))
        assertEquals(listOf("a)" to CarveColors.LIST_MARKER), covered("a) item\n"))
        // An uppercase `.` marker takes two spaces; with one it is an initial (C2-B-040).
        for (marker in listOf("a.", "iv.")) assertEquals(listOf(marker to CarveColors.LIST_MARKER), covered("$marker item\n"))
        for (marker in listOf("A.", "IV.")) {
            assertTrue(marker, scan("$marker item\n").isEmpty())
            assertEquals(listOf(marker to CarveColors.LIST_MARKER), covered("$marker  item\n"))
        }
        assertTrue(scan("J. R. R. Tolkien wrote it\n").isEmpty())
        assertTrue(scan("a.\titem\n").isEmpty())
        assertEquals(listOf("a." to CarveColors.LIST_MARKER), covered("a.{.c}  item\n"))
        assertEquals(listOf("a." to CarveColors.LIST_MARKER), covered("a.{.c} item\n"))
        assertTrue(scan("A.{.c} item\n").isEmpty())
        assertEquals(listOf("a." to CarveColors.LIST_MARKER), covered("a.{title=\"a}b\"}  item\n"))
        // Prose must not be recoloured: a multi-letter word, or a parenthesized counter.
        assertTrue(scan("Note. This is prose\n").isEmpty())
        assertTrue(scan("(1) explain\n").isEmpty())
    }

    @Test
    fun nestedBulletChainColorsEachMarker() {
        assertEquals(
            listOf("-" to CarveColors.LIST_MARKER, "-" to CarveColors.LIST_MARKER),
            covered("- - item\n"),
        )
    }

    @Test
    fun prosePipesAreNotTableSeparators() {
        assertTrue(scan("choose a | b | c here\n").isEmpty())
        // A real row (leading + trailing pipe) is coloured.
        assertEquals(
            List(3) { "|" to CarveColors.TABLE_PIPE },
            covered("| a | b |\n"),
        )
    }

    @Test
    fun shorterFenceRunInsideLongerBlockIsCodeNotACloser() {
        // Opener ```` (4). An inner ``` (3) is code content, not a closer.
        val text = "````\n```\n# still code\n````\n"
        val keys = CarveMarkerScanner.scan(text).map { it.key }
        assertEquals(listOf(CarveColors.FENCE_MARKER, CarveColors.FENCE_MARKER), keys)
    }

    @Test
    fun fenceOpenerWithFurtherWordsSuppressesMarkersBelow() {
        // Further words still open the fence (C2-B-122, spec example syntax-blocks-129), so
        // the line below is code. Only a backtick in the info makes the line prose.
        for (opener in listOf("```js title=\"x\"", "```python {.x}", "```js {.x} y")) {
            assertEquals(opener, listOf("```" to CarveColors.FENCE_MARKER, "```" to CarveColors.FENCE_MARKER), covered("$opener\n# comment\n```\n"))
            assertEquals(
                opener,
                listOf("```" to CarveColors.FENCE_MARKER, "```" to CarveColors.FENCE_MARKER, "#" to CarveColors.HEADING_MARKER),
                covered("$opener\n\n# comment\n```\n# heading\n"),
            )
        }
        assertEquals(none, covered("```js `x`\n# heading\n"))
    }

    @Test
    fun pipeInsideInlineCodeIsNotATableSeparator() {
        // The three outer pipes are separators; the one inside `a|b` is code content.
        assertEquals(
            List(3) { "|" to CarveColors.TABLE_PIPE },
            covered("| `a|b` | c |\n"),
        )
    }

    @Test
    fun headingInsideFenceIsNotColored() {
        val text = "# real heading\n\n```\n# fake\n```\n"
        val keys = CarveMarkerScanner.scan(text).map { it.key }
        assertEquals(
            listOf(CarveColors.HEADING_MARKER, CarveColors.FENCE_MARKER, CarveColors.FENCE_MARKER),
            keys,
        )
    }

    /**
     * A marker may be GLUED to an attribute block, and then the required space comes
     * after the block. Both patterns demanded the space immediately, so the annotator
     * left the marker uncoloured on a line that IS a list item - the bundled grammar
     * colours it (markup-carve/intellij-carve#55). Every shape below was run through
     * carve-js.
     */
    @Test
    fun markerGluedToAnAttributeBlock() {
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{#x} item\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{#x} item\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER, "x" to CarveColors.TASK_DONE), covered("-{#x} [x] done\n"))
        assertEquals(listOf("." to CarveColors.LIST_MARKER), covered(".{#x} item\n"))
    }

    @Test
    fun anAttributeValueMayHoldABrace() {
        // The block is spelled out rather than skipped with a `\{[^}]*\}` run: a quoted
        // value may contain `}` and may escape its own quote, and both of these are list
        // items. A short run stops at the inner brace and loses the marker.
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{title=\"a}b\"} item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{title='a}b'} item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{title=\"a\\\"b\"} item\n"))
    }

    @Test
    fun anAttributeBlockWithNoContentAfterItIsNotAMarker() {
        // MARKER REQUIRES CONTENT applies past the block too: `1.{#x}` alone is a
        // paragraph (#54), also behind two blocks.
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.{#x}\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("-{#x}\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.{#x}{.y}\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{#x}{.y} item\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{#x}{.y} item\n"))
        assertEquals(listOf("A." to CarveColors.LIST_MARKER), covered("A.{#x}{.y}  item\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.{#x}{} item\n"))
        // The space behind the blocks is a literal one, as behind a bare marker (C2-B-033).
        for (line in listOf("-{.a}", "-{#x}{.y}", "*{#x}{.y}", "1.{.a}", "1.{#x}{.y}", "a){#x}{.y}", ".{#x}{.y}")) {
            assertEquals(line, emptyList<Pair<String, TextAttributesKey>>(), covered("$line\titem\n"))
        }
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("- -{#x}{.y}\titem\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{#x}{.y} \titem\n"))
    }

    /**
     * The bare dot continues an ordered sequence and is the only marker allowed to drop
     * its value (markup-carve/carve#472). The grammar carried it; this did not.
     */
    @Test
    fun bareDotIsAMarker() {
        assertEquals(listOf("." to CarveColors.LIST_MARKER), covered(". first\n"))
        // Not a marker without the separator, and not with nothing after it.
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered(".5 million\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered(". \n"))
    }

    /**
     * Roman runs, which the grammar carried and this did not. A run is CASE-CONSISTENT:
     * `ivx.` and `IVX.` are lists, `Vim.` and `Mix.` are paragraphs. Checked against
     * carve-js, which is also why this does not copy the grammar's single mixed-case
     * class - that colours `Vim. text` as a list.
     */
    @Test
    fun romanRunsAreMarkersWhenTheCaseIsConsistent() {
        assertEquals(listOf("iv." to CarveColors.LIST_MARKER), covered("iv.  fourth\n"))
        assertEquals(listOf("IV." to CarveColors.LIST_MARKER), covered("IV.  fourth\n"))
        assertEquals(listOf("xi)" to CarveColors.LIST_MARKER), covered("xi) eleventh\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("Vim. text\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("Mix. text\n"))
        // A multi-letter non-roman word was already prose and stays prose.
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("Note. text\n"))
    }

    /**
     * An invalid payload means the `{` is literal content and the line is prose - a
     * brace-delimited run is not enough. Checked against carve-js; the two bundled
     * TextMate grammars disagree with each other on this set, and neither is right.
     */
    @Test
    fun anInvalidGluedPayloadIsNotAMarker() {
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.{2=v} text\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.{bad!!} text\n"))
        // `{+a+}` is an insertion span, not attributes.
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.{+a+} text\n"))
        // The other direction: bare keys ARE attributes (two booleans), so this IS a
        // list item and the marker is coloured.
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{not attrs} text\n"))
        // An empty block is valid and attaches nothing.
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{} text\n"))
    }

    /**
     * The identifier is STRICT (spec PART 9 §14). Every shape here was run through
     * carve-js; the dash-first and colon forms are paragraphs, which is easy to get
     * wrong in both directions - the highlighting grammars admit a colon in a key.
     */
    @Test
    fun theGluedPayloadUsesStrictIdentifiers() {
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{data-x=y} item\n"))
        // A BARE boolean may not start with `_` (spec PART 9 §14, markup-carve/carve#1450):
        // `{_x_}` is a forced underline, so the bare attribute reading gave the collision up.
        // Measured through the bundled engine: `-{_k} item` is a paragraph and `-{_k=1} item`
        // is a list item, because only the bare form is narrowed.
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("-{_k} item\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{_k=1} item\n"))
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("-{#_id} item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{#a-b} item\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("-{--flag} item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1.{#-id} item\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("-{a:b} item\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("-{a:b=v} item\n"))
    }

    @Test
    fun theUnattributedFormsAreUntouched() {
        // The boundary: widening the guard must not change the plain markers.
        assertEquals(listOf("-" to CarveColors.LIST_MARKER), covered("- item\n"))
        assertEquals(listOf("1." to CarveColors.LIST_MARKER), covered("1. item\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("1.\n"))
        assertEquals(emptyList<Pair<String, TextAttributesKey>>(), covered("- \n"))
    }

    private val none = emptyList<Pair<String, TextAttributesKey>>()
    private fun fences(n: Int) = List(n) { "```" to CarveColors.FENCE_MARKER }

    /** The fence info token is the spec's `language_info`, punctuation included. */
    @Test
    fun aLanguageTokenMayHoldPunctuation() {
        val text = "```c++\nint a; # x\n- y\n| a |\n```\n# after\n"
        assertEquals(fences(2) + ("#" to CarveColors.HEADING_MARKER), covered(text))
        for (lang in listOf("c#", "f#", "asp.net", "text/html")) {
            assertEquals(lang, fences(2), covered("```$lang\n# code\n```\n"))
        }
    }

    /** Whether a `# H` below [above] is a heading, as the scanner colors it and as the bundled engine renders it. */
    private fun assertHeadingBelow(above: String) {
        val source = "$above\n# H\n"
        assertEquals(source, "<h1" in CarveConverter.toHtml(source), CarveColors.HEADING_MARKER in covered(source).map { it.second })
    }

    /** C2-B-237, C2-B-201, C2-B-239: what only looks like a block of one line is paragraph text, which takes lazy lines. */
    @Test
    fun aHeadingBelowALineThatIsNoBlockIsText() {
        for (above in listOf(
            "::a[x]", "::a[x] and [y]", "::a[x]{.b}", "::a[x]{.b} ", "::a[x] {.b}", "::a[x [z] y]", "::a[x](u)", "::a[x\\] y]", "::a[`]`]",
            "::a[``]`]``]", "::a[`]", "::a[]", "::a[x]]", "::a[[x]", "::a[x]{bad!}", "::a[x]{.b} c", "::a[[[[[x]]]]]",
            "::_[a]", "::_a[a]", "::-a[a]", "::a_b[a]", "::a-[a]", "::a_[a]", "::a-b[a]", "::a1[a]", "::1[a]", "::A[a]",
        )) assertHeadingBelow(above)
        for (above in listOf(
            "{{ a.crv }}", "{{ a.crv}}", "{{a.crv }}", "{{  a.crv  }} ", "{{ }}", "{{  }}", "{{ a b }}", "{{ \"a b.crv\" }}", "{{ \"a{b}.crv\" }}",
            "{{ a.crv#s }}", "{{ a.crv #s @x }}", "{{ a.crv#s@shift:1 }}", "{{ a.crv @x:\"}}\" }}", "{{ a.crv @x:'a b' @y }}", "{{ #s }}", "{{ a.crv foo }}",
            "{{ “a b.crv” }}", "{{ “a b.crv”#s @x }}", "{{ “a}} b” }}", "{{ “a\"b” }}", "{{ “a\\” }}", "{{ “” }}", "{{ “a b }}", "{{ “a” b }}", "{{ “a”b }}",
            "{{“a b” }}", "{{ a“b }}", "{{ a”b }}", "{{ a\"b }}", "{{ \"\" }}", "{{ a\tb }}", "{{ a @x#s }}", "{{ a @x:\"b }}", "{{ a @x:“b” }}",
            "{{\ta.crv }}", "{{ a.crv }} x", "{{ \$v }}", "{{ \$v}}", "{{ \$v x }}", "{{ \$a.crv }}", "{{ \$v @shift:1 }}",
        )) assertHeadingBelow(above)
    }

    /** C2-B-046: a box behind further spaces is text, and so is the `+` behind it. */
    @Test
    fun aPlusBehindABoxThatIsTextIsText() {
        val fence = "```" to CarveColors.FENCE_MARKER
        for (head in listOf("- +", "-  +", "- [x] +", "- [x]  +", "-  [x] +", "1. -  [x] +", ": -  [x] +")) {
            val source = (if (head[0] == ':') ":: T\n" else "") + "$head\n```\nb\n```\n"
            val opens = Regex("<pre>.*</(?:li|dd)>", RegexOption.DOT_MATCHES_ALL).containsMatchIn(CarveConverter.toHtml(source))
            assertEquals(source, opens, covered(source).any { it.first == "+" })
            assertEquals(source, 2, covered(source).count { it == fence })
        }
    }

    /** C2-B-236: an id or another part that is no attribute makes no snippet definition. */
    @Test
    fun aHeadingBelowASnippetDefinitionWithAnIdIsText() {
        for (above in listOf(
            "{\$v}: 1", "{\$v #x}: 1", "{\$v .c}: 1", "{\$v .c #x}: 1", "{\$v .c}{#x}: 1", "{\$v .c lang=en open}: 1", "{\$v .c }: 1", "{\$v }: 1",
            "{\$v}{.c}{.d}: 1", "{\$v}{ .c }: 1", "{\$v}{}: 1", "{\$v k='#x'}: 1", "{\$v k=#x}: 1", "{\$v k=\"a}b\"}: 1", "{\$v :en}: 1", "{\$v x!}: 1",
            "{\$v\t.c}: 1", "{\$v}:\t1", "{\$v}: \t1", "{\$v}:  1", "{\$v}: ", "{\$v}:1", "{\$1a}: 1", "{\$_v}: 1", "{\$-v}: 1", "{\$a.b}: 1",
        )) assertHeadingBelow(above)
    }

    /** C2-B-109, C2-B-110: a bare run of at least the opener's length closes a comment block, and a run with text does not. */
    @Test
    fun onlyABareRunThatIsLongEnoughClosesAComment() {
        for (above in listOf(
            "%%%\nx\n%%%", "%%%\nx\n%%%%", "%%%\nx\n  %%%%  ", "%%% open\nx\n%%%\t", "%%%\nx\n%%% note\ny\n%%%", "%%%%\n%%%\nx\n%%%% n\ny\n%%%%%",
        )) assertHeadingBelow(above)
        val dash = "-" to CarveColors.LIST_MARKER
        val heading = "#" to CarveColors.HEADING_MARKER
        for (start in listOf(":: T\n:", "[^1]:")) {
            assertEquals(start, listOf(heading), covered("$start %%%\n  # a\n  %%% note\n  # b\n  %%%\n\n# z\n"))
            assertEquals(start, listOf(heading), covered("$start %%%\n  # a\n  %%%%\n\n# y\n\n%%%\n# z\n%%%\n"))
        }
        assertEquals(listOf(dash, heading), covered("- %%%\n  # a\n  %%% note\n  # b\n  %%%%\n\n# z\n"))
        assertEquals(listOf(dash, heading), covered("- a\n\n  %%%\n  # b\n  %%% note\n  # c\n  %%%%\n  # z\n"))
    }

    /** A tab is no space behind `:`, `::` or a footnote label, so the line is a paragraph. */
    @Test
    fun aTabBehindADefinitionMarkerMakesText() {
        for (above in listOf(":: T\n:\tx", ":: T\n: \tx", ":\tx", "::\tT", ":: \tT", ":: T\n: d\n\n:\tx", "[^1]:\tx", "[^1]: \tx")) assertHeadingBelow(above)
    }

    @Test
    fun aCommentBlockHidesItsBody() {
        assertEquals(
            listOf("#" to CarveColors.HEADING_MARKER),
            covered("%%%\n# x\n- y\n| a |\n%%%\n# after\n"),
        )
        // The closer matches the opener's run exactly, so a shorter run is body text.
        assertEquals(
            listOf("#" to CarveColors.HEADING_MARKER),
            covered("%%%% open\n%%%\n# x\n%%%%\n# after\n"),
        )
        // With no closer ahead the fence line is a plain `%%` comment.
        assertEquals(listOf("#" to CarveColors.HEADING_MARKER), covered("%%%\n# x\n"))
    }

    @Test
    fun frontMatterIsNotScanned() {
        assertEquals(
            listOf("#" to CarveColors.HEADING_MARKER),
            covered("---toml\n# c\n- x\n| a |\n---\n# after\n"),
        )
        assertEquals(none, covered("---\n- a\n---\n"))
        // Without a closer the frontmatter runs to the end of the document (carve#5016).
        assertEquals(none, covered("---\n- a\n"))
        assertEquals(none, covered("--- toml\n# a\n"))
    }

    @Test
    fun displayMathLinesAreParagraphText() {
        assertEquals(none, covered("\$\$`\n- a\n+\n1. c\n`\n"))
    }

    @Test
    fun aQuotedFenceHidesItsBody() {
        val quote = ">" to CarveColors.QUOTE_MARKER
        assertEquals(
            listOf(quote) + fences(1) + listOf(quote, quote, quote) + fences(1) + ("#" to CarveColors.HEADING_MARKER),
            covered("> ```js\n> # c\n> | a |\n> ```\n# real\n"),
        )
        // An unprefixed line is not lazy inside a fence: carve-js ends the quote and the
        // fence there, so the heading is real.
        assertEquals(
            listOf(quote) + fences(1) + listOf(quote, "#" to CarveColors.HEADING_MARKER),
            covered("> ```js\n> a\n# code\n"),
        )
    }

    /** List markers and a lone `+` do not interrupt a paragraph (carve-js keeps one `<p>`). */
    @Test
    fun markersAfterAParagraphLineAreText() {
        assertEquals(none, covered("para\n- not a list\n1. x\na. y\n* z\n+\n"))
        assertEquals(listOf(">" to CarveColors.QUOTE_MARKER), covered("> q\n- x\n"))
        assertEquals(
            List(2) { ":::" to CarveColors.DIV_MARKER },
            covered("::: note\npara\n- x\n:::\n"),
        )
    }

    @Test
    fun aBlockBetweenAParagraphAndAMarkerEndsTheParagraph() {
        val dash = "-" to CarveColors.LIST_MARKER
        // An erased `%%` line ends nothing (carve#5012); a `%%%` block does.
        assertEquals(none, covered("para\n%% c\n- x\n"))
        assertEquals(listOf(dash), covered("para\n%%%\nc\n%%%\n- x\n"))
        // An attribute line is text there (C2-B-014 to C2-B-019).
        assertEquals(none, covered("para\n{.c}\n- x\n"))
        assertEquals(listOf(dash), covered("para\n***\n- x\n"))
        assertEquals(listOf("#" to CarveColors.HEADING_MARKER, dash), covered("# H\n- x\n"))
        assertEquals(listOf(dash), covered("para\n\n- x\n"))
    }

    @Test
    fun spacedThematicBreaksAreNotListMarkers() {
        // Single spaces only, and never `_` (carve#4814).
        assertEquals(none, covered("- - -\n"))
        assertEquals(none, covered("* * * *\n"))
        assertEquals(List(3) { "-" to CarveColors.LIST_MARKER }, covered("-  -  - x\n"))
    }

    @Test
    fun itemsInsideAListStayMarkers() {
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(listOf(dash, dash), covered("- a\n- b\n"))
        // A lazy line keeps the list open; a flush-left paragraph after a blank line ends it.
        assertEquals(listOf(dash, dash), covered("- a\nlazy\n- b\n"))
        assertEquals(listOf(dash), covered("- a\n\nlazy\n- b\n"))
        assertEquals(listOf(dash, dash), covered("- a\n\n  more\n- b\n"))
        assertEquals(listOf(dash, "+" to CarveColors.CONTINUATION_MARKER), covered("- a\n+\nmore\n"))
        // A block at another column refuses the marker, so the `+` is text.
        assertEquals(listOf(dash), covered("- a\n+\n  more\n"))
        // A list marker that cannot interrupt a paragraph opens no item for the `+` to reach.
        assertEquals(none, covered("para\n- x\n+\ny\n"))
    }

    /** A row needs its opening AND its closing pipe; carve-js renders the rest as paragraphs. */
    @Test
    fun aTableRowNeedsBothPipes() {
        assertEquals(none, covered("| a | b\n"))
        assertEquals(none, covered("a | b |\n"))
        assertEquals(listOf(">" to CarveColors.QUOTE_MARKER), covered("> | a | b\n"))
        assertEquals(
            listOf(">" to CarveColors.QUOTE_MARKER) + List(3) { "|" to CarveColors.TABLE_PIPE },
            covered("> | a | b |\n"),
        )
        assertEquals(List(3) { "|" to CarveColors.TABLE_PIPE }, covered("| a | b |{.x}\n"))
    }

    @Test
    fun rowPipesSkipEscapesAndCode() {
        val pipe = CarveColors.TABLE_PIPE
        assertEquals(
            listOf(Triple(0, 1, pipe), Triple(6, 7, pipe), Triple(12, 13, pipe), Triple(15, 16, pipe)),
            scan("|a\\|b |`c|d`|e |\n").filter { it.third == pipe },
        )
    }

    /** A leading form feed is an indent for a div and text for a list. */
    @Test
    fun markersAfterUnusualIndents() {
        assertEquals(listOf(":::" to CarveColors.DIV_MARKER), covered("\u000C::: note\n"))
        assertEquals(emptyList<Any>(), covered("\u000C- a\n"))
        assertEquals(listOf("iv." to CarveColors.LIST_MARKER), covered("\tiv.  a\n"))
        assertEquals(listOf("." to CarveColors.LIST_MARKER), covered(". a\n"))
    }

    /** A plain regex loop over the markers of such a line overflows the stack. */
    @Test
    fun thousandsOfMarkersOnOneLine() {
        val dash = "-" to CarveColors.LIST_MARKER
        assertEquals(List(50_000) { dash }, covered("- ".repeat(50_000) + "x\n"))
        assertEquals("+" to CarveColors.CONTINUATION_MARKER, covered("- ".repeat(50_000) + "+\n").first())
        assertEquals(listOf(dash), covered("- -\n"))
        assertEquals(listOf(dash, dash), covered("- - -x\n"))
        assertEquals(listOf(dash, dash), covered("- -{.a} x\n"))
    }

    /** Many `+` lines, quotes and comments below one item, each of which looks at the lines around it. */
    @Test
    fun attachedBlocksScanInLinearTime() {
        val started = System.nanoTime()
        val blocks = "> q\n+\n- a\n- b\n+\n> q\n>\n> r\n- c\n+\n:: T\n: D\n- d\n\n".repeat(5_000)
        assertEquals(20_000, covered(blocks).count { it.second == CarveColors.LIST_MARKER })
        assertEquals(2, covered("- a\n+\n" + "%% c\n".repeat(25_000) + "- b\n").count { it.second == CarveColors.LIST_MARKER })
        assertEquals(1, covered("- a\n+\n> q\n" + ">\n> r\n".repeat(25_000)).count { it.second == CarveColors.LIST_MARKER })
        assertTrue((System.nanoTime() - started) / 1_000_000 < 10_000)
    }

    /** One pass per row and a lookup by column: these took minutes when each marker rescanned its line or stack. */
    @Test
    fun longRowsAndDeepItemsScanInLinearTime() {
        val row = "|a".repeat(100_000) + "|\n"
        val deep = "- ".repeat(8_000) + "x\n" + "+\n".repeat(8_000)
        val started = System.nanoTime()
        assertEquals(100_001, scan(row).size)
        assertTrue(scan(deep).size >= 8_000)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 10_000)
    }

    @Test
    fun aBlockAloneOnItsLineLeavesNoParagraphOpen() {
        val d = '$'
        val blocks = listOf(
            "{{ a.crv }}", "{{ a.js @code:js @lines:1-2 }}", "{{ \"a b.crv\"#s }}", "{{ ${d}v }}", "{{  ${d}v  }}", "{${d}v}: 1", "{${d}2 .a :en}{.c}: 1",
            "::youtube[id]", "::youtube[id]{width=1}", "::a[b[c]]", "::a[`]`]", "::a[x`y]", "{${d}v${" .a".repeat(10_000)}}: 1",
        )
        for (block in blocks) {
            for ((next, key) in listOf("# H" to CarveColors.HEADING_MARKER, "- a" to CarveColors.LIST_MARKER)) {
                val source = "$block\n$next"
                assertEquals(source, listOf(key), CarveMarkerScanner.scan(source).filter { it.range.startOffset > block.length }.map { it.key })
                val inText = "text\n$source"
                assertEquals(inText, emptyList<Any>(), CarveMarkerScanner.scan(inText).filter { it.range.startOffset > block.length + 5 })
            }
        }
        for (text in listOf("{{ a.crv }} text", "{{ a.crv }}{{ b.crv }}", "::youtube[id] text", "{${d}v} text")) {
            assertEquals(text, emptyList<Any>(), CarveMarkerScanner.scan("$text\n# H"))
        }
    }
}
