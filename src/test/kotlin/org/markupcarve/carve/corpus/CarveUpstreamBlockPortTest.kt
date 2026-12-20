package org.markupcarve.carve.corpus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Block shapes vscode-carve v0.2.4 gets right through rules the IDE's TextMate engine cannot
 * run (markup-carve/intellij-carve#382), each rendered through the bundled carve-js first.
 *
 * A continuation row needs a pipe row above it, a fence opened at an indent outside a list
 * item is a fenced block, and a description body needs a `::` term above it and holds block
 * content on its own marker line.
 */
class CarveUpstreamBlockPortTest {

    private val row = "markup.table.row.carve"
    private val continuation = "markup.table.continuation.carve"
    private val fenced = "markup.raw.block.fenced.code.carve"
    private val inlineRaw = "markup.raw.inline.carve"
    private val definition = "markup.list.definition.carve"

    private fun scopesOf(src: String, needle: String): String {
        val at = src.lastIndexOf(needle)
        assertTrue("test input has no ${needle.replace("\n", "\\n")}", at >= 0)
        val end = at + needle.length
        var offset = 0
        return buildString {
            for (token in CarveTextMateTokenizer.tokenize(src)) {
                val start = offset
                offset += token.text.length
                if (start < end && offset > at) append(token.scope).append(' ')
            }
        }
    }

    private fun assertHas(src: String, needle: String, scope: String) {
        val scopes = scopesOf(src, needle)
        assertTrue("${src.replace("\n", "\\n")}: $needle lacks $scope: $scopes", scopes.contains(scope))
    }

    private fun assertLacks(src: String, needle: String, scope: String) {
        val scopes = scopesOf(src, needle)
        assertFalse("${src.replace("\n", "\\n")}: $needle carries $scope: $scopes", scopes.contains(scope))
    }

    @Test
    fun aContinuationRowNeedsAPipeRowAboveIt() {
        // `<p>+ b |</p>` in each case: no table is open.
        assertLacks("+ b |\n", "+", continuation)
        assertLacks("para\n\n+ b |\n", "+", continuation)
        assertLacks("| a |\n\n+ b |\n", "+", continuation)
    }

    @Test
    fun aContinuationRowUnderARowStillFolds() {
        assertHas("| a |\n+ b |\n", "+", continuation)
        assertHas("| a |\n+ b |\n+ c |\n", "+", continuation)
        assertHas("| a |\n| c |\n+ e |\n", "+", continuation)
        assertHas("| a |\n+ b |\n| c |\n", "| c |", row)
        assertHas("> | a |\n> + b |\n", "+", continuation)
    }

    @Test
    fun aFenceAtAnIndentOutsideAListItemIsAFencedBlock() {
        for (
            src in listOf(
                "  ```js\n  x\n  ```\n",
                "   ```\n   y\n   ```\n",
                " ```\ny\n ```\n",
                "para\n  ```js\n  x\n  ```\n",
                "::: note\n  ```js\n  y\n  ```\n:::\n",
            )
        ) {
            assertHas(src, "```", fenced)
            assertLacks(src, "```", inlineRaw)
        }
        assertHas("  ```js\n  x\n  ```\n", "x", "meta.embedded.block.javascript")
        // The body runs to the closer; an unclosed fence runs to the end.
        assertHas("  ```\n  y\n\nz\n", "z", fenced)
    }

    @Test
    fun aDescriptionBodyNeedsATermAboveIt() {
        // `<p>: orphan text</p>`.
        assertLacks(": orphan text\n", ":", definition)
        assertLacks("para\n\n: orphan text\n", ":", definition)
        // A term's lazy line does not end the list.
        assertHas(":: term\n   indented line\n: desc\n", ": desc", definition)
        assertHas(":: t\n: a\n\n: b\n", ": b", definition)
    }

    @Test
    fun aDescriptionBodyHoldsBlocksOnItsMarkerLine() {
        val fence = ":: T\n: ```js\n  x\n  ```\n"
        assertHas(fence, "```js", fenced)
        assertLacks(fence, "```js", inlineRaw)
        assertHas(fence, "x", "meta.embedded.block.javascript")
        val table = ":: t\n: | a |\n  + b |\n"
        assertHas(table, "| a |", row)
        assertHas(table, "+", continuation)
        // On an indented definition's marker line, inside a list item.
        val nested = "- :: t\n  : ```js\n    x\n    ```\n"
        assertHas(nested, "```js", fenced)
        assertLacks(nested, "```js", inlineRaw)
        assertHas(nested, ":", definition)
        // A fence at the body column, under the marker line.
        assertHas(":: t\n: a\n  ```js\n  x\n  ```\n", "```js", fenced)
    }
}
