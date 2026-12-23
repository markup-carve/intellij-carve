package org.markupcarve.carve.format

import com.intellij.openapi.util.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.CarveConverter

/** `«` and `»` mark the selection, `¦` a caret. */
class CarveInlineFormatTest {

    private fun toggle(marked: String, style: InlineStyle): String {
        val caret = marked.indexOf('¦')
        val range = if (caret >= 0) TextRange(caret, caret)
        else TextRange(marked.indexOf('«'), marked.indexOf('»') - 1)
        val text = marked.filterNot { it in "«»¦" }
        return CarveInlineFormat.toggle(text, listOf(range), style).asReversed()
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
        check("*«word»*", InlineStyle.ITALIC, "*{/word/}*", "<strong><em>word</em></strong>")
        check("/*«word»*/", InlineStyle.BOLD, "/word/")
    }

    @Test
    fun twoSpansAreNotOne() = check("«*a* and *b*»", InlineStyle.BOLD, "{**a* and *b**}")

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
        unchanged("| «a | b» |")
        unchanged("«a\\»")
    }

    @Test
    fun stylesATableCell() = check("| «a» | b |", InlineStyle.BOLD, "| *a* | b |", "<strong>a</strong>")
}
