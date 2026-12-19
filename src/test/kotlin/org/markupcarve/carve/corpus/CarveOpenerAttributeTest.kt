package org.markupcarve.carve.corpus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Code fence and div openers take a trailing attribute run (C2-B-254, C2-B-255).
 *
 * Measured against carve-js 0.2.3: a backtick opener opens a code block whatever
 * words follow the language, as long as the info holds no backtick, and the run
 * is applied only when it ends the opener line. Before this rule a fence with
 * `{.x}` matched no fence rule, so its backticks became inline code that ran
 * across the following lines.
 */
class CarveOpenerAttributeTest {

    private val code = "markup.raw.block.fenced.code.carve"
    private val attrs = "meta.attributes.carve"

    private fun scopesOf(src: String, needle: String, from: Int = 0): String {
        val at = src.indexOf(needle, from)
        assertTrue("Test input has no ${needle.replace("\n", "\\n")}", at >= 0)
        val end = at + needle.length
        val sb = StringBuilder()
        var offset = 0
        for (token in CarveTextMateTokenizer.tokenize(src)) {
            val start = offset
            offset += token.text.length
            if (start < end && offset > at) sb.append(token.scope).append(' ')
        }
        return sb.toString()
    }

    private fun fence(opener: String) = "$opener\nlet body = 1\n${opener.takeWhile { it == '`' }}\n\nafter\n"

    private fun assertFenceWithBody(opener: String) {
        val src = fence(opener)
        assertTrue("$opener: body is code", scopesOf(src, "let body").contains(code))
        assertFalse("$opener: text after the closer is not code", scopesOf(src, "after").contains(code))
        assertFalse("$opener: no inline code", scopesOf(src, "let body").contains("markup.raw.inline.carve"))
    }

    @Test
    fun attributeRunEndingTheOpenerOpensTheFenceAndIsScoped() {
        for (opener in listOf(
            "```js {.x}", "```js{.x}", "``` {.x}", "```{.x}", "```js \"T\" {.x}",
            "```js [l] {#a}{.b}", "```js \"T\"{.x}", "````js {.x}", "```js {.x}  ",
            "```python {#id key=\"v\"}",
        )) {
            assertFenceWithBody(opener)
            val brace = opener.indexOf('{')
            assertTrue("$opener: attribute run scoped", scopesOf(fence(opener), "{", brace).contains(attrs))
        }
    }

    @Test
    fun aBraceThatDoesNotEndTheOpenerIsFurtherWords() {
        for (opener in listOf("```js {.x} y", "```js {.x} {.y}", "```js foo {.x}", "```js {.x", "```js foo")) {
            assertFenceWithBody(opener)
        }
        assertFalse(scopesOf(fence("```js {.x} y"), "{.x}").contains(attrs))
    }

    @Test
    fun aBacktickInTheInfoIsStillNoFence() {
        assertFalse(scopesOf(fence("```js `x`"), "let body").contains(code))
    }

    @Test
    fun embeddedLanguageSurvivesTheAttributeRun() {
        assertTrue(scopesOf(fence("```js {.x}"), "let body").contains("meta.embedded.block.javascript"))
    }

    @Test
    fun fencesInContainersTakeTheRunToo() {
        for (src in listOf(
            "- ```js {.x}\n  let body = 1\n  ```\n",
            "- item\n\n  ```js {.x}\n  let body = 1\n  ```\n",
            "> ```js {.x}\n> let body = 1\n> ```\n",
        )) {
            assertTrue(src, scopesOf(src, "let body").contains(code))
            assertTrue(src, scopesOf(src, "{.x}").contains(attrs))
        }
    }

    @Test
    fun divOpenersScopeTheRun() {
        for (src in listOf("::: note {.x}\n", "::: {.x}\n", "::: note \"T\" {.x}\n", "- ::: note {.x}\n")) {
            assertTrue(src, scopesOf(src, "{.x}").contains(attrs))
            assertTrue(src, scopesOf(src, ":::").contains("keyword.control.div.carve"))
        }
        assertFalse(scopesOf("::: note {.x} \"T\"\n", "{.x}").contains(attrs))
        assertFalse(scopesOf(":::{.x}\n", ":::").contains("keyword.control.div.carve"))
    }

    @Test
    fun figureWithAnOpenerAttributeIsStillAGroup() {
        val src = "::: figure {#f}\n![a](a.png)\n:::\n"
        assertTrue(scopesOf(src, "figure").contains("entity.name.type.figure-group.carve"))
        assertTrue(scopesOf(src, "{#f}").contains(attrs))
    }

    @Test
    fun theRunFollowsTheAttributeBlockShapes() {
        for (opener in listOf("``` {#123}", "``` {.-x}", "```js \"a\\\"b\" {.x}", "```js \"T\"  [l]  {.x}")) {
            assertFenceWithBody(opener)
            assertTrue(opener, scopesOf(fence(opener), "{", opener.lastIndexOf('{')).contains(attrs))
        }
        for (opener in listOf("``` {key=a|b}", "``` {.x\t#a}", "```js \"T\"[l] {.x}", "```js [l] \"T\" {.x}", "```js! {.x}")) {
            assertFenceWithBody(opener)
            assertFalse(opener, scopesOf(fence(opener), "{", opener.lastIndexOf('{')).contains(attrs))
        }
        assertTrue(scopesOf(fence("```js! {.x}"), "let body").contains("meta.embedded.block.javascript"))
        assertTrue(scopesOf("::: figure {#123}\n![a](a.png)\n:::\n", "figure").contains("entity.name.type.figure-group.carve"))
    }

    @Test
    fun theRunKeepsItsItemScopes() {
        for (src in listOf(fence("```js {#id .x key=\"abc\"}"), "::: note {#id .x key=\"abc\"}\n")) {
            assertTrue(src, scopesOf(src, ".x").contains("entity.other.attribute-name.class.carve"))
            assertTrue(src, scopesOf(src, "key").contains("entity.other.attribute-name.carve"))
        }
    }

    @Test
    fun aBacktickAnywhereInTheInfoIsNoFence() {
        assertFalse(scopesOf(fence("```js {title=\"`x`\"}"), "let body").contains(code))
    }

    @Test
    fun divRunsOnlyFollowEligibleParts() {
        for (src in listOf("::: note [l] {.x}\n", "::: \"T\" {.x}\n", "::: [l] {.x}\n", "::: note-x_1 {.x}\n")) {
            assertTrue(src, scopesOf(src, "{.x}").contains(attrs))
        }
        for (src in listOf("::: > {.x}\n", "::: note! {.x}\n", "::: note [l] \"T\" {.x}\n", "::: note \"T\"[l] {.x}\n")) {
            assertFalse(src, scopesOf(src, "{.x}").contains(attrs))
        }
    }

    @Test
    fun digitAndHyphenNamesKeepTheirItemScopes() {
        for (src in listOf(fence("``` {#123 .-x}"), "::: note {#123 .-x}\n")) {
            assertTrue(src, scopesOf(src, "#123").contains("entity.other.attribute-name.id.carve"))
            assertTrue(src, scopesOf(src, ".-x").contains("entity.other.attribute-name.class.carve"))
        }
    }

    @Test
    fun anIndentedCloserEndsAColumnZeroFence() {
        for (closer in listOf("  ```", "    ```", "\t```")) {
            for (opener in listOf("```js {.x}", "```js", "```")) {
                val src = "$opener\nx\n$closer\n\nafter\n"
                assertFalse("$opener / $closer", scopesOf(src, "after").contains(code))
            }
        }
    }

    @Test
    fun aMarkerLineFenceClosesOnlyOnItsOwnWidth() {
        val src = "- ````js {.x}\n  ```\n  let body = 1\n  ````\n\nafter\n"
        assertTrue(scopesOf(src, "let body").contains(code))
        assertFalse(scopesOf(src, "after").contains(code))
    }

    @Test
    fun valuesAreNotIdsOrClasses() {
        val src = "::: note {color=#123 width=.5}\n"
        assertFalse(scopesOf(src, "#123").contains("entity.other.attribute-name.id.carve"))
        assertFalse(scopesOf(src, ".5").contains("entity.other.attribute-name.class.carve"))
    }

    @Test
    fun sigilDivsTakeNoParts() {
        for (src in listOf("::: >a {.x}\n", "::: > \"T\" {.x}\n", "::: > {.x}\n", "::: | [l] {.x}\n", "::: \\ {.x}\n")) {
            assertFalse(src, scopesOf(src, "{.x}").contains(attrs))
            assertFalse(src, scopesOf(src, "{.x}").contains("string.quoted.double.carve"))
            assertTrue(src, scopesOf(src, ":::").contains("keyword.control.div.carve"))
            assertTrue(src, scopesOf(src, src.substring(4, 5)).contains("entity.name.type.div.carve"))
        }
    }

    @Test
    fun aQuotedFenceClosesOnAnIndentedCloser() {
        val src = "> ```js {.x}\n> x\n>   ```\n> after\n"
        assertTrue(scopesOf(src, "x\n").contains(code))
        assertFalse(scopesOf(src, "after").contains(code))
    }

    @Test
    fun aMarkerLineFenceSpansBlankLines() {
        val src = "- ```js {.x}\n  x\n\n  yy\n  ```\n# after\n"
        assertTrue(scopesOf(src, "yy").contains(code))
        assertFalse(scopesOf(src, "after").contains(code))
    }

    @Test
    fun rawFormatsFollowTheirOwnShape() {
        assertFalse(scopesOf(fence("```=html+css {.x}"), "+css").contains("entity.name.type.language.carve"))
        assertTrue(scopesOf(fence("```=html+css {.x}"), "=html").contains("entity.name.type.language.carve"))
        assertFalse(scopesOf(fence("```=123 {.x}"), "=123").contains("entity.name.type.language.carve"))
    }
}
