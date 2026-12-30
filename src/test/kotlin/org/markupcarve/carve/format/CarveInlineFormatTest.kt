package org.markupcarve.carve.format

import com.intellij.openapi.util.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.CarveConverter

/** `«` and `»` mark the selection, `¦` a caret. */
class CarveInlineFormatTest {

    private fun <T> format(body: CarveInlineFormat.() -> T): T =
        CarveConverter.withFormatCheck { CarveInlineFormat(it).body() }.getOrThrow()

    private fun toggle(marked: String, style: InlineStyle): String {
        val caret = marked.indexOf('¦')
        val range = if (caret >= 0) TextRange(caret, caret)
        else TextRange(marked.indexOf('«'), marked.indexOf('»') - 1)
        val text = marked.filterNot { it in "«»¦" }
        return format { toggle(text, listOf(range), style) }.asReversed()
            .fold(text) { result, edit -> result.replaceRange(edit.offset, edit.offset + edit.length, edit.text) }
    }

    private fun check(marked: String, style: InlineStyle, expected: String, html: String? = null) {
        assertEquals(expected, toggle(marked, style))
        if (html != null) {
            val rendered = CarveConverter.toHtml(expected)
            assertTrue("$expected rendered as $rendered", html in rendered)
        }
    }

    private fun unchanged(marked: String, style: InlineStyle = InlineStyle.BOLD) =
        check(marked, style, marked.filterNot { it in "«»¦" })

    @Test
    fun wrapsAStandaloneWordInTheBareForm() {
        check("a «word» here", InlineStyle.BOLD, "a *word* here", "<strong>word</strong>")
        check("a «word».", InlineStyle.ITALIC, "a /word/.", "<em>word</em>")
        check("a «word» here", InlineStyle.UNDERLINE, "a {_word_} here", "<u>word</u>")
        check("a «word» here", InlineStyle.STRIKE, "a {~word~} here", "<s>word</s>")
        check("a «word» here", InlineStyle.HIGHLIGHT, "a {=word=} here", "<mark>word</mark>")
        check("a «word» here", InlineStyle.CODE, "a `word` here", "<code>word</code>")
    }

    @Test
    fun usesBracesWhereBareMarkersWouldStayText() {
        check("un«believ»able", InlineStyle.BOLD, "un{*believ*}able", "un<strong>believ</strong>able")
        check("«a*b»", InlineStyle.BOLD, "{*a*b*}", "<strong>a*b</strong>")
        check("«and/or»", InlineStyle.ITALIC, "{/and/or/}", "<em>and/or</em>")
    }

    @Test
    fun codeFenceOutgrowsBackticksInTheText() {
        check("«a`b»", InlineStyle.CODE, "``a`b``", "<code>a`b</code>")
        check("«`a»", InlineStyle.CODE, "`` `a``", "<code>`a</code>")
        check("«a`»", InlineStyle.CODE, "``a` ``", "<code>a`</code>")
        check("`` «`a»``", InlineStyle.CODE, "`a")
        check("``«a`» ``", InlineStyle.CODE, "a`")
    }

    @Test
    fun togglesOffFromInsideOrAroundTheSpan() {
        for (source in listOf("a *«two words»* b", "a «*two words*» b", "a *two w¦ords* b", "a {*«two words»*} b")) {
            check(source, InlineStyle.BOLD, "a two words b")
        }
        check("{_«x»_}", InlineStyle.UNDERLINE, "x")
        check("`«x»`", InlineStyle.CODE, "x")
    }

    @Test
    fun nestsDifferentStyles() {
        check("*«word»*", InlineStyle.ITALIC, "*/word/*", "<strong><em>word</em></strong>")
        check("/*«word»*/", InlineStyle.BOLD, "/word/")
    }

    @Test
    fun codeKeepsTheBlockMarker() = check("«- item»", InlineStyle.CODE, "- `item`", "<code>item</code>")

    @Test
    fun codeTakesTextThatIsHalfOfOtherMarkup() {
        check("Use «{=» for markup", InlineStyle.CODE, "Use `{=` for markup", "<code>{=</code>")
        check("in «C:\\dir\\» now", InlineStyle.CODE, "in `C:\\dir\\` now", "<code>C:\\dir\\</code>")
    }

    @Test
    fun codeNeverPairsWithMarkupOutsideTheSelection() {
        unchanged("a «some {*bold» here*}", InlineStyle.CODE)
        val items = "- use ` in docs\n- two\n- three\n- "
        assertEquals("$items`five` `six`", toggle("$items«five» `six`", InlineStyle.CODE))
        unchanged("see «https://example.com»/path", InlineStyle.CODE)
        check("[https://example.com/«path»](old)", InlineStyle.CODE, "[https://example.com/`path`](old)")
        unchanged("«Mailto:foo@ex»ample.com", InlineStyle.CODE)
        check("Type «https»://.", InlineStyle.CODE, "Type `https`://.")
        check("«{^abc^}»", InlineStyle.CODE, "`{^abc^}`")
        check("ü é «word» ö", InlineStyle.CODE, "ü é `word` ö")
    }

    @Test
    fun codeNeverCutsAUrlAtItsClosingParenthesisOrFragment() {
        unchanged("see «https://example.com/A_(b»)", InlineStyle.CODE)
        unchanged("see «https://example.com/»#part", InlineStyle.CODE)
        unchanged("see https://example.com/«#part»", InlineStyle.CODE)
        check("see «https://example.com/#part».", InlineStyle.CODE, "see `https://example.com/#part`.")
        check("(see «https://example.com/a»)", InlineStyle.CODE, "(see `https://example.com/a`)")
        check("see https://example.com/ «#part»", InlineStyle.CODE, "see https://example.com/ `#part`")
        check("see «https://example.com/#part»\\!", InlineStyle.CODE, "see `https://example.com/#part`\\!")
        check("see «https://example.com/a»\\!.", InlineStyle.CODE, "see `https://example.com/a`\\!.")
        unchanged("see «https://example.com/#pa»rt\\!", InlineStyle.CODE)
    }

    @Test
    fun proseRightAfterACodeBlockIsStillProse() =
        check("```\na\n\nb\n```\n1\n2\n3\n4\n«five»", InlineStyle.BOLD, "```\na\n\nb\n```\n1\n2\n3\n4\n*five*")

    @Test
    fun seesSpansThatStartManyLinesAbove() {
        unchanged("`a\nb\nc\nd\ne\n«fifth»\ng`")
        check("*a\nb\nc\nd\ne\n«fifth»\ng*", InlineStyle.BOLD, "a\nb\nc\nd\ne\nfifth\ng")
    }

    @Test
    fun linesThatTakeNoStyleDoNotDecideTheDirection() =
        check("«*one*\n%% comment\n*two*»", InlineStyle.BOLD, "one\n%% comment\ntwo")

    @Test
    fun aLongParagraphStaysFast() {
        val lines = List(200) { "line $it of a long paragraph with *some* text in it" }.joinToString("\n")
        val started = System.nanoTime()
        val edits = format { toggle(lines, listOf(TextRange(0, lines.length)), InlineStyle.ITALIC) }
        assertEquals(400, edits.size)
        val seconds = (System.nanoTime() - started) / 1_000_000_000
        assertTrue("took $seconds s", seconds < 20)
    }

    @Test
    fun manyBareDotsInAQuoteCostAboutAsMuchAsBullets() {
        fun nanos(marker: String): Long {
            val lines = List(40) { "> $marker item $it" }.joinToString("\n")
            val started = System.nanoTime()
            assertEquals(80, format { toggle(lines, listOf(TextRange(0, lines.length)), InlineStyle.BOLD) }.size)
            return System.nanoTime() - started
        }
        nanos("-")
        val bullets = nanos("-")
        val dots = nanos(".")
        assertTrue("$dots ns against $bullets ns", dots < 4 * bullets)
    }

    @Test
    fun absorbsSpansOfTheSameStyle() {
        check("«*a* and *b*»", InlineStyle.BOLD, "*a and b*", "<strong>a and b</strong>")
        check("«foo *a* and {*b*}»", InlineStyle.BOLD, "*foo a and b*", "<strong>foo a and b</strong>")
        check("«hello *world*»", InlineStyle.BOLD, "*hello world*", "<strong>hello world</strong>")
    }

    @Test
    fun caretTakesItsWordOrOpensAnEmptyPair() {
        check("one tw¦o three", InlineStyle.BOLD, "one *two* three")
        check("one ¦ three", InlineStyle.BOLD, "one ** three")
    }

    @Test
    fun trimsBlanksAndSkipsBlockMarkers() {
        check("a« word »b", InlineStyle.BOLD, "a *word* b", "<strong>word</strong>")
        check("«- one\n- [ ] two\n\n> three»", InlineStyle.BOLD, "- *one*\n- [ ] *two*\n\n> *three*")
        check("«= Title»", InlineStyle.ITALIC, "= /Title/")
    }

    @Test
    fun multiLineSelectionTogglesOffOnlyWhenEveryLineIsStyled() {
        check("«*one*\ntwo»", InlineStyle.BOLD, "*one*\n*two*")
        check("«*one*\n*two*»", InlineStyle.BOLD, "one\ntwo")
    }

    @Test
    fun leavesSyntaxAlone() {
        unchanged("```\na «word»\n```")
        unchanged("a `co«de»d` b")
        unchanged("[a](/some/«path»)")
        unchanged("[a](/«path»/)", InlineStyle.ITALIC)
        unchanged("see https://exa«mple».com")
        unchanged("::: «note»")
        unchanged("«***»")
        unchanged("| «a | b» |", InlineStyle.CODE)
        unchanged("| «a | b» |")
        unchanged("«a\\»")
        unchanged("*one «two* three»", InlineStyle.ITALIC)
        unchanged("> «| a | b |»")
        unchanged("[x]{title=\"«demo»\"}")
        unchanged("[x]{.c title=\"*«test»*\"}")
        unchanged("[x](y \"`«a»`\")", InlineStyle.CODE)
    }

    @Test
    fun stylesATableCell() = check("| «a» | b |", InlineStyle.BOLD, "| *a* | b |", "<strong>a</strong>")

    @Test
    fun keepsEveryKindOfListMarker() {
        for (marker in listOf("- [!]", ".", "iv.", "-{#id}", "::", "- [-]", "2)")) {
            check("«$marker item»", InlineStyle.BOLD, "$marker *item*", "<strong>item</strong>")
        }
        val attached = "- a\n+\n```\nx\n```"
        val styled = toggle("«$attached»", InlineStyle.BOLD)
        assertEquals(CarveConverter.toHtml(attached), CarveConverter.toHtml(styled).replace(Regex("</?strong>"), ""))
    }

    @Test
    fun aDotAfterAnotherMarkerIsTextWhereTheEngineSaysSo() {
        check("«# . item»", InlineStyle.BOLD, "# *. item*")
        check("«> # . item»", InlineStyle.BOLD, "> # *. item*")
        check("«> . . item»", InlineStyle.BOLD, "> *. . item*")
        check("«# . *item*»", InlineStyle.BOLD, "# *. item*")
        check("«> . . *item*»", InlineStyle.BOLD, "> *. . item*")
        check("«> . A. Smith»", InlineStyle.BOLD, "> . *A. Smith*")
        check("«> . *A. Smith*»", InlineStyle.BOLD, "> . A. Smith")
    }

    @Test
    fun aDotInAQuoteOrAnotherListIsAMarker() {
        for (marker in listOf("> .", "> > .", "> .{#x}", "> . -", "> . [ ]", "- .", "1. .", "- [ ] .", "- > .", "- . > .")) {
            check("«$marker item»", InlineStyle.BOLD, "$marker *item*", "<strong>item</strong>")
            check("«$marker *item*»", InlineStyle.BOLD, "$marker item")
        }
        check("«> . item»", InlineStyle.CODE, "> . `item`", "<code>item</code>")
        check("«> . one\n> . two»", InlineStyle.ITALIC, "> . /one/\n> . /two/")
        check("«:: t\n: . item»", InlineStyle.BOLD, ":: *t*\n: . *item*")
    }

    @Test
    fun aStyledUrlTogglesOffAgain() {
        val url = "https://example.com"
        val styled = toggle("see «$url» now", InlineStyle.BOLD)
        assertTrue(styled, "<strong>" in CarveConverter.toHtml(styled))
        val start = styled.indexOf(url)
        assertEquals("see $url now", toggle("${styled.take(start)}«$url»${styled.drop(start + url.length)}", InlineStyle.BOLD))
    }

    private fun link(marked: String): String? {
        val range = TextRange(marked.indexOf('«'), marked.indexOf('»') - 1)
        return format { link(marked.filterNot { it in "«»" }, range) }?.text
    }

    @Test
    fun linksWrapTextOrAUrlButNeverAnotherLink() {
        assertEquals("[word]()", link("a «word» b"))
        assertEquals("[]()", link("a «» b"))
        assertEquals("[a *b* c]()", link("«a *b* c»"))
        assertEquals("[](https://en.wikipedia.org/wiki/A_(b))", link("«https://en.wikipedia.org/wiki/A_(b)»"))
        assertEquals(null, link("[«site»](old)"))
        assertEquals(null, link("«https://example.com»/path"))
        assertEquals(null, link("«https://example.com/a»_"))
        assertEquals(null, link("[home](https://example.com/path) «https://example.com»/path"))
        assertEquals(null, link("https://example.com «https://example.com»/path"))
        assertEquals(null, link("«https://example.com»/a\\_b"))
        assertEquals(null, link("«mailto:foo@ex»ample.com"))
        assertEquals(null, link("\\* «https://example.com/你»/path"))
        assertEquals("[](mailto:user@example.com)", link("see «mailto:user@example.com»."))
        assertEquals("[](https://example.com)", link("see \\* «https://example.com»."))
        assertEquals("[](https://example.com)", link("{\$v}: «https://example.com»"))
        assertEquals("[](https://example.com)", link("/«https://example.com»/"))
        assertEquals("[](https://example.com)", link("| «https://example.com» | b |"))
        assertEquals(null, link("«a] b»"))
        assertEquals(null, link("```\n«a»\n```"))
    }
}
