package org.markupcarve.carve.corpus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.markupcarve.carve.CarveConverter
import java.io.File

/**
 * Block shapes vscode-carve v0.2.4 gets right through rules the IDE's TextMate engine cannot
 * run (markup-carve/intellij-carve#382), each rendered through the bundled carve-js first.
 *
 * A continuation row needs a pipe row above it, a fence opened at an indent outside a list
 * item is a fenced block, and a description body needs a `::` term above it and holds block
 * content on its own marker line.
 */
class CarveUpstreamBlockPortTest {

    @get:Rule
    val temp = TemporaryFolder()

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
        // On an indented definition's marker line, inside a list item's body.
        val nested = "- item\n\n  :: t\n  : ```js\n    x\n    ```\n"
        assertHas(nested, "```js", fenced)
        assertLacks(nested, "```js", inlineRaw)
        assertHas(nested, ":", definition)
        // A fence at the body column, under the marker line.
        assertHas(":: t\n: a\n  ```js\n  x\n  ```\n", "```js", fenced)
    }

    private val withCsv by lazy {
        CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/csv.tmLanguage.json"))
    }

    private fun scopesWith(grammar: CarveTextMateTokenizer.Grammar, src: String, needle: String): String {
        val at = src.lastIndexOf(needle)
        assertTrue("test input has no $needle", at >= 0)
        var offset = 0
        return buildString {
            for (token in grammar.tokenize(src)) {
                val start = offset
                offset += token.text.length
                if (start < at + needle.length && offset > at) append(token.scope).append(' ')
            }
        }
    }

    @Test
    fun aContinuationRowFoldsAcrossAComment() {
        // C2-B-175: `<tr><td>a b</td></tr>`.
        assertHas("| a |\n%% note\n+ b |\n", "+", continuation)
    }

    @Test
    fun aContinuationRowInADescriptionBodyNeedsARowAboveIt() {
        // `<dd>+ b |</dd>`.
        assertLacks(":: t\n: + b |\n", "+", continuation)
        assertLacks(":: t\n: d\n  + b |\n", "+", continuation)
    }

    @Test
    fun aDescriptionListOutlivesLazyLinesAndComments() {
        // Two `<dd>`s, and C2-B-137: a comment-only line is not a block boundary.
        assertHas(":: t\n: first\nlazy\n: second\n", ": second", definition)
        assertHas(":: term\n%% note\n: description\n", ": description", definition)
        // A paragraph after a blank line ends the list: `<p>para\n: x</p>`.
        assertLacks(":: t\n: d\n\npara\n: x\n", ": x", definition)
    }

    @Test
    fun aFenceInADescriptionBodyEndsAtTheContainerBoundary() {
        // C2-B-111: the heading is outside the `<dd>`.
        assertLacks(":: t\n: a\n  ```js\n  x\n# Outside\n", "# Outside", fenced)
        assertLacks(":: T\n: ```js\n  x\n# Outside\n", "# Outside", fenced)
    }

    @Test
    fun anIndentedDefinitionFenceEndsAtTheNextDefinition() {
        val src = "- item\n\n  :: t\n  : ```js\n    x\n  : next\n"
        assertLacks(src, ": next", fenced)
        assertHas(src, ": next", definition)
        // C2-B-074: no term above it, so `<p>: ```js</p>`.
        assertLacks("  : ```js\n\n  *more*\n", "```js", fenced)
        assertHas("  : ```js\n\n  *more*\n", "*more*", "markup.bold.carve")
    }

    /** C2-B-058: a marker with content may stand behind another marker. */
    @Test
    fun aMarkerBehindAnotherMarkerIsAMarker() {
        val marker = "keyword.control.list.begin.carve"
        for (item in listOf("-", "*", "1.", "a)", "iv.")) {
            for (source in listOf(":: T\n: $item x\n", "[^a]: $item x\n", "1. $item x\n", "- 1. $item x\n", "- :: T\n  : $item x\n")) {
                assertHas(source, "$item x", marker)
            }
            assertLacks(":: T\n: word $item x\n", "$item x", marker)
            assertLacks(":: T\n: *b* $item x\n", "$item x", marker)
        }
        assertLacks(":: T\n: . . x\n", ". . x", marker)
        assertHas(":: T\n: - [x] y\n", "[x]", "keyword.control.task-list.carve")
    }

    /** C2-B-202: a path in curly quotes may hold spaces. */
    @Test
    fun anIncludePathInCurlyQuotesIsOnePath() {
        for (path in listOf("“a b.crv”", "“a}} #b @c”", "\"a b.crv\"", "a.crv")) assertHas("{{ $path @x:1 }}\n", path, "string.other.link.include.carve")
        val scopes = CarveTextMateTokenizer.tokenize("{{ “a b.crv” }}\n").filter { "string.other.link.include.carve" in it.scope }
        assertEquals("“a b.crv”", scopes.joinToString("") { it.text })
    }

    /** C2-B-046, C2-B-040: a box has only the space of its marker in front of it, which is two behind `A.`. */
    @Test
    fun aTaskBoxNeedsTheExactSpaceOfItsMarker() {
        val cases = ArrayList<Pair<String, String>>()
        for (prefix in listOf("", "- ", "- 1. ", ":: T\n: ", "> ")) {
            for (marker in listOf("-", "*", "1.", "2)", ".", "a.", "a)", "A.", "B)", "iv.", "IV.")) {
                for (spaces in 1..3) for (state in listOf("[x] y", "[ ] y", "[-]  y", "[x]y", "[y] y")) {
                    cases += "$prefix$marker${" ".repeat(spaces)}$state\n" to state.substringBefore(']') + "]"
                }
            }
        }
        val boxes = rendered(cases.map { it.first }).map { "<input" in it }
        assertTrue(boxes.count { it } > 100)
        for ((case, box) in cases.zip(boxes)) {
            val (source, state) = case
            if (box) assertHas(source, state, "keyword.control.task-list.carve") else assertLacks(source, state, "keyword.control.task-list.carve")
        }
        assertLacks("[^a]: -  [x] y\n", "[x]", "keyword.control.task-list.carve")
    }

    /** The HTML of each of [sources], from one document for many, since a run of the engine for each takes minutes. */
    private fun rendered(sources: List<String>): List<String> = sources.chunked(100).flatMap { renderedTogether(it) }

    private fun renderedTogether(sources: List<String>): List<String> {
        val html = CarveConverter.toHtml(sources.joinToString("") { "$it\n\n###### split\n\n" }).split("<h6>split ")
        assertEquals(sources.size, html.size - 1)
        return html.dropLast(1)
    }

    /** C2-I-036: a block glued to an inline is its attributes, in a heading too. */
    @Test
    fun aBlockGluedToAnInlineInAHeadingIsAttributes() {
        for (inline in listOf("*b*", "/i/", "`c`", "[s]", "[l](/u)", "{+a+}", "\$`x`", "<https://a.b>")) {
            assertHas("# T $inline{.a} x\n", "{.a}", "meta.attributes.carve")
            assertHas("- # T $inline{.a} x\n", "{.a}", "meta.attributes.carve")
        }
        for (text in listOf("T{.a}", "T {.a}", "*b* {.a}", "*b*{bad!}")) assertLacks("# $text\n", "{", "meta.attributes.carve")
    }

    /** C2-I-036: an inline directly behind another opener, in emphasis of its own kind, or glued to another inline. */
    @Test
    fun aBlockBehindInlinesDirectlyBehindEachOtherIsAttributes() {
        val pairs = listOf("*" to "*", "/" to "/", "{=" to "=}", "{_" to "_}", "{~" to "~}", "{+" to "+}", "{-" to "-}", "{*" to "*}", "{/" to "/}", "`" to "`", "[" to "]")
        // The shared rules color these from an unclosed opener to the end of the line.
        val unclosed = setOf("*{*b*}*", "*a {*b*}*", "/`b/", "``b` c`")
        val spans = ArrayList<String>()
        for ((open, close) in pairs) for ((inner, end) in pairs) {
            listOf("${inner}b$end", "${inner}b$end c", "a ${inner}b$end", "${inner}b", "$inner b").mapTo(spans) { "$open$it$close" }
        }
        spans += listOf(
            "*/usr/bin*", "*/text/*", "*b**b*", "/i//i/", "/i//*b*/", "_u_*b*", "_u_/i/", "\\**b*", "-><https://a.b>", "<<a@b.cd>", "*^[*n*]", "*{*b*}", "/{/i/}", "*{.a} b{*b*}",
            "**b*", "//i/", "{=m=}=}", "{=m=} =}", "[b]]", "[[b]] ", "{={=b=}=} ", "*{*b*} c *", "*{*b*} c*d", "\\[[b]\\]", "{={=b=}=\\}", "-><b>", "*b**b*c",
        )
        val sources = (spans - unclosed).flatMap { span -> listOf("", "T (").flatMap { listOf("# $it$span{.q} x\n", "# $it$span{.q}{#r}\n") } }
        val attached = rendered(sources).map { html -> "{.q}" !in html.replace(Regex("<[^>]*>"), "") }
        assertTrue(attached.count { it } > 400 && attached.count { !it } > 40)
        val wrong = sources.zip(attached).filter { (source, attaches) -> attaches != scopesOf(source, "{.q}").contains("definition.attributes.carve") }
        assertTrue("${wrong.size}\n" + wrong.joinToString("\n") { it.first.trim() }, wrong.isEmpty())
    }

    /** C2-I-036: punctuation that closes no inline is no host. */
    @Test
    fun aBlockBehindPunctuationInAHeadingIsText() {
        val hosts = listOf(
            "*b*", "/i/", "{*b*}", "{/i/}", "{_u_}", "{~d~}", "{=m=}", "{^u^}", "{,d,}", "{+a+}", "{-d-}", "{# c #}", "`c`", "``c`d``", "!`c`", "\$`x`", "\$\$`x`",
            "[s]", "[l](/u)", "[l](/u \"t\")", "![i](/u)", "<https://a.b>", "<a@b.cd>", "^[n]", "{# c #}{.c}", "[l](tm)", "*{_b_}*", "/{hello}/", "*{b*", ":smile:", ":x[a]", "*b /i/*", "/*b*/", "*b*{.c}", "*/usr/bin*", "*/text/*",
        )
        val texts = listOf(
            "hello,", "(a)", "a:", "a/", "a*", "a>", "a_", "a~", "a=", "a^", "a}", "a`", "a]", "a.", "->", "=>", "a >=", "--", "...", "\\*", "\\]", "\\)", "\\`",
            "@me", "#tag", "</#split>", "</#none>", "<b>", "<", "{% c %}", "`r`{=html}", "{{ a.crv }}", "{}", "(tm)", "a (c)", "*b*,", "/i/)", "[s]:", "`c`/", "[l](/u))", "(*b*)", "x}", "::", "a\\",
        )
        val block = "{.q}"
        val sources = ArrayList<String>()
        for (before in listOf("", "T (", "`c`", "<https://a.b>")) for (host in hosts + texts) for (after in listOf("", " w", "*")) {
            sources += "# $before$host$block$after\n"
        }
        sources += hosts.map { "# $it{#q .r}{k=\"a}b\"}$block\n" }
        val attached = rendered(sources).map { html -> block !in html.replace(Regex("<[^>]*>"), "") }
        assertTrue(attached.count { it } > 300)
        val wrong = sources.zip(attached).filter { (source, attaches) ->
            attaches != scopesOf(source, block).contains("definition.attributes.carve")
        }.map { it.first.trim() }
        assertTrue("${wrong.size}\n${wrong.joinToString("\n")}", wrong.isEmpty())
    }

    /**
     * `heading-glued-host` starts in front of an inline and must hand every other construct on: without it, all text but
     * the attribute blocks keeps its scopes, over the corpus, the fixtures and pairs of constructs. What it adds is right.
     */
    @Test
    fun theRuleForGluedAttributesChangesNothingElse() {
        val path = "src/main/resources/textmate/carve.tmLanguage.json"
        val without = temp.newFile("grammar.json")
        val rule = Regex("""\{\s*"include":\s*"#heading-glued-host"\s*\},\s*""")
        without.writeText(File(path).readText().replace(rule, ""))
        assertFalse("#heading-glued-host" in without.readText())
        val plain = CarveTextMateTokenizer.grammarFrom(without)
        val parts = listOf(
            "*{_b_}*", "/{hello}/", "*b*", "/i/", "{*b*}", "{_u_}", "{=m=}", "{-d-}", "{+a+}", "{--}", "{# c #}", "<=", "<--", "->", "=>", ">=", "<", "<b>", "<!-- ",
            "<https://a.b>", "<a@b.cd>", "</#h>", "`c`", "`r`{=html}", "[s]", "[l](/u)", "^[n]", ":s:", "...", "--", "+-", "\\*", "\\<", "*", "/", "{", "{^", "/*b*/", "@me", "\"q\"",
        )
        val lines = parts.flatMap { a -> parts.flatMap { b -> listOf("$a$b", "$a$b{.q}") } } + listOf("left <= right", "left <-- right")
        val headings = lines.map { "# $it x\n" }
        val fences = lines.chunked(60).flatMap { some ->
            listOf("  ", "  # ", "  :: T\n  : ").map { start -> some.joinToString("", "- ```carve\n", "  ```\n") { "$start$it\n" } }
        }
        val files = File("src/test/resources/fixtures").listFiles { file -> file.extension == "crv" }!!.map { it.readText() }
        val block = Regex("""(?:\{(?:[.#][-\w]+|[a-z]+=[^}]*)\})+""")
        fun scopes(tokens: List<CarveTextMateTokenizer.Token>) = tokens.flatMap { token -> List(token.text.length) { token.scope } }
        val lost = ArrayList<String>()
        val added = ArrayList<String>()
        for (source in headings + fences + files + CarveCorpus.examples().map { it.input }) {
            val before = scopes(plain.tokenize(source))
            val after = scopes(CarveTextMateTokenizer.tokenize(source))
            val blocks = block.findAll(source).flatMap { it.range }.toSet()
            for (at in source.indices) if (before[at] != after[at]) {
                val line = source.substring(source.lastIndexOf('\n', at - 1) + 1).substringBefore('\n')
                if (at !in blocks || "attribute" !in after[at]) lost += line else if (source in headings) added += line
            }
        }
        assertTrue(lost.distinct().joinToString("\n"), lost.isEmpty())
        val right = added.distinct()
        assertTrue("${right.size}", right.size > 300)
        val wrong = right.zip(rendered(right.map { "$it\n" })).filter { "{.q}" in it.second.replace(Regex("<[^>]*>"), "") }
        assertTrue(wrong.joinToString("\n") { it.first }, wrong.isEmpty())
        for (host in listOf("*foo*", "/{hello}/", "<https://a.b>")) {
            for (line in listOf("# $host{.a}", ":: T\n  : $host{.a}", "$host{.a}")) assertHas("- ```carve\n  $line\n  ```\n", "{.a}", "definition.attributes.carve")
        }
    }

    @Test
    fun aTermEndsAtEveryBlockInterrupter() {
        assertLacks(":: t\n   %%%abc\nx\n%%%\nafter\n", "after", "comment")
    }

    @Test
    fun aDescriptionBodyReadsTheRootPatternsButTheParagraphRegion() {
        @Suppress("UNCHECKED_CAST")
        val grammar = groovy.json.JsonSlurper().parse(File("src/main/resources/textmate/carve.tmLanguage.json"), "UTF-8") as Map<String, Any?>
        fun includes(patterns: Any?) = (patterns as List<Map<String, Any?>>).map { it["include"] }
        @Suppress("UNCHECKED_CAST")
        val content = (grammar["repository"] as Map<String, Map<String, Any?>>).getValue("description-body-content")
        assertTrue(
            "description-body-content drifted from the root patterns",
            includes(grammar["patterns"]) - setOf("#description-lists", "#caption-paragraph") == includes(content["patterns"]),
        )
    }

    @Test
    fun anUnterminatedEmbeddedStringStopsAtTheCloser() {
        for (
            src in listOf(
                "  ```csv\n  foo,\"unfinished\n  ```\n# After\n",
                ":: T\n: ```csv\n  foo,\"unfinished\n  ```\n# After\n",
                ":: t\n: a\n  ```csv\n  foo,\"unfinished\n  ```\n# After\n",
            )
        ) {
            val closer = scopesWith(withCsv, src, "```\n#")
            assertTrue("$src: closer lost its fence scope: $closer", closer.contains("keyword.control.raw.end.carve"))
            val after = scopesWith(withCsv, src, "After")
            assertFalse("$src: heading still in the CSV string: $after", after.contains("string.quoted.double.csv"))
        }
    }

    @Test
    fun aNestedDefinitionFenceLeavesAShallowerCloserToTheItem() {
        // The two-space fence opens a block of the item, holding `  y`.
        val src = "- a\n\n  :: T\n  : ```js\n    x\n  ```\n    y\n  ```\n"
        assertHas(src, "    y", fenced)
    }

    @Test
    fun aMarkerLineTableKeepsItsOwnRowsOnly() {
        // A column-0 row is a table of its own, outside the `<dd>`.
        assertHas(":: T\n: | x |\n| y |\n+ z |\n", "| y |", row)
        assertHas(":: T\n: | x |\n| y |\n+ z |\n", "+", continuation)
        // C2-B-175: an indented comment-only line keeps the row open.
        assertHas(":: T\n: | x |\n  %% note\n  + z |\n", "+", continuation)
    }

    @Test
    fun aTermKeepsInlineMarkupAcrossItsLazyLines() {
        // `<dt><strong>T\nhere</strong></dt>`.
        assertHas(":: *T\n   here*\n: body\n", "here", "markup.bold.carve")
    }

    @Test
    fun aLazyDefinitionLineOpensNoBlock() {
        // `<dd>d\nmore\n—toml</dd>`: frontmatter, quotes, headings and list markers on a lazy line are text.
        val src = ":: t\n: d\nmore\n---toml\n\n*After*\n"
        assertLacks(src, "---toml", "meta.frontmatter.carve")
        assertHas(src, "After", "markup.bold.carve")
        assertLacks(":: t\n: d\n---toml\nx\n", "x", "meta.frontmatter.carve")
        assertLacks(":: t\n: d\n> q\n", "q", "markup.quote.carve")
        assertLacks(":: t\n: d\n# h\n", "h", "markup.heading.carve")
        assertLacks(":: t\n: d\n- x\n", "-", "markup.list.unnumbered.carve")
        assertLacks(":: t\n: b\npara\n  : y\n", ": y", definition)
        // An indented list marker and a column-0 thematic break still interrupt it.
        assertHas(":: t\n: d\n  - x\n", "-", "markup.list.unnumbered.carve")
        assertHas(":: t\n: d\n***\n", "***", "meta.separator.thematic-break.carve")
        assertHas(":: t\n: d\nmore\n: e\n", ": e", definition)
        // After a blank line the body's indented paragraph takes lazy lines the same way.
        assertLacks(":: t\n: d\n\n  para\n---toml\nx\n", "x", "meta.frontmatter.carve")
    }

    @Test
    fun aColumnZeroLineAfterABlockBodyEndsTheList() {
        // `<dl>…</dl><p>para\n: x</p>`: a closed fence or table takes no lazy line.
        assertLacks(":: t\n: ```js\n  x\n  ```\npara\n: x\n", ": x", definition)
        assertLacks(":: t\n: | a |\n  + b |\n+ b |\n: orphan\n", ": orphan", definition)
        assertLacks(":: t\n: | a |\n  + b |\n+ b |\n:: t\n: d\n", ": d", definition)
        // The next definition, or a paragraph after the block, keeps the list.
        assertHas(":: t\n: | a |\n: e\n", ": e", definition)
        assertHas(":: t\n: ```js\n  x\n  ```\n  para\nlazy\n: e\n", ": e", definition)
    }

    @Test
    fun aTermOnlyListEndsBeforeAnIndentedBlock() {
        // C2-B-070: `<dl><dt>t</dt></dl><pre><code class="language-js">x</code></pre>`.
        for (src in listOf(":: t\n  ```js\nx\n  ```\n*after*\n", ":: t\n\n  ```js\nx\n  ```\n*after*\n")) {
            assertHas(src, "x\n", fenced)
            assertHas(src, "after", "markup.bold.carve")
            assertLacks(src, "after", fenced)
        }
        // `<p>para <strong>after</strong></p>` after a blank line.
        assertLacks(":: t\n\n  ```js\n  x\n  ```\n: d\n", ": d", definition)
    }

    @Test
    fun aMarkerLineTableFoldsAcrossAColumnZeroComment() {
        // C2-B-137: `<td>x z</td>`.
        assertHas(":: t\n: | x |\n%% note\n  + z |\n", "+", continuation)
    }

    @Test
    fun aDefinitionParagraphEndsAtEveryBlockOpenerTheBodyReads() {
        // `<dd><p>d</p>` and the block after it, as carve-js renders each.
        val comment = ":: t\n: d\n  %%%abc\n  x\n  %%%\n# After\n"
        assertHas(comment, "After", "markup.heading.carve")
        assertLacks(comment, "After", "comment.block")
        assertHas(":: t\n: d\n  . item\n: next\n", ".", "markup.list.numbered.carve")
        assertHas(":: t\n: d\n  -{.my} item\n", "-", "markup.list.unnumbered.carve")
        // A nested list after a blank line: `<dl><dt>inner</dt><dd>second</dd></dl>` inside the `<dd>`.
        assertHas(":: t\n: first\n\n  :: inner\n  : second\n: last\n", ": second", definition)
        // C2-B-137: a comment-only line stays a comment inside the paragraph.
        assertHas(":: t\n: d\n%% *foo*\n: more\n", "*foo*", "comment.line.percent.carve")
        assertHas(":: t\n: d\n%% *foo*\n: more\n", ": more", definition)
    }

    @Test
    fun aTableBelowADefinitionEndsAtTheBodyBoundary() {
        // `<p>+ y |\n: next</p>` after the list.
        val src = ":: t\n: a\n  | x |\n+ y |\n: next\n"
        assertHas(src, "| x |", row)
        assertLacks(src, "+ y", continuation)
        assertLacks(src, ": next", definition)
        assertHas(":: t\n: a\n  | x |\n  + y |\n", "+", continuation)
    }

    @Test
    fun aFenceInAFootnoteEndsWithTheFootnote() {
        // The heading and `*outside*` are outside the footnote, as carve-js renders them.
        val src = "[^n]: body\n  ```js\n  x\n\n# After\n\n*outside*\n"
        assertHas(src, "x\n", "meta.embedded.block.javascript")
        assertHas(src, "After", "markup.heading.carve")
        assertHas(src, "outside", "markup.bold.carve")
        assertLacks(src, "outside", fenced)
    }

    @Test
    fun aCommentOnlyLineKeepsADescriptionOrFootnoteBodyOpen() {
        // C2-B-137: the fence stays in the `<dd>` and ends at the heading.
        val src = ":: t\n: a\n\n%% note\n  ```js\n  x\n# Outside\n\n*after*\n"
        assertHas(src, "Outside", "markup.heading.carve")
        assertHas(src, "after", "markup.bold.carve")
        val note = "[^n]: a\n\n%% note\n  ```js\n  x\n# Outside\n"
        assertHas(note, "Outside", "markup.heading.carve")
    }

    @Test
    fun aFenceOnAFootnoteMarkerLineIsAFencedBlock() {
        // `<li id="fn1"><pre><code class="language-js">x</code></pre><p><strong>more</strong></p>`.
        val src = "[^n]: ```js\n  x\n  ```\n\n  *more*\n\nSee [^n].\n"
        assertHas(src, "x\n", "meta.embedded.block.javascript")
        assertHas(src, "more", "markup.bold.carve")
        assertHas(src, "[^n]:", "entity.name.reference.footnote.carve")
    }

    @Test
    fun aNestedDefinitionFenceEndsAtItsOwnColumn() {
        // `<dl><dt>inner</dt><dd><pre>…</pre></dd><dd><strong>next</strong></dd></dl>` inside the outer `<dd>`.
        val src = ":: outer\n: a\n\n  :: inner\n  : ```js\n    x\n\n  : *next*\n: end\n"
        assertHas(src, "next", "markup.bold.carve")
        assertHas(src, ": end", definition)
    }

    @Test
    fun aWideMarkerSeparatorStillOpensTheParagraph() {
        // `<dd>description - x</dd><dd>second</dd>`.
        val src = ":: t\n:     description\n- x\n: second\n"
        assertLacks(src, "- x", "markup.list.unnumbered.carve")
        assertHas(src, ": second", definition)
    }

    @Test
    fun onlyATermAdmitsAnIndentedDefinition() {
        for (marker in listOf("- ", "1. ", "- [x] ", "- - ")) {
            val indent = " ".repeat(marker.length)
            val orphan = "${marker}item\n\n$indent: ```js\n\n$indent  *text*\n"
            assertLacks(orphan, ":", definition)
            assertLacks(orphan, "```js", fenced)
            assertHas(orphan, "text", "markup.bold.carve")
            for (term in listOf("${marker}:: t", "${marker}item\n\n$indent:: t")) {
                val src = "$term\n$indent: ```js\n$indent  code\n$indent  ```\n$indent: next\n"
                assertHas(src, "```js", fenced)
                assertHas(src, "code", "meta.embedded.block.javascript")
                assertHas(src, ": next", definition)
                assertLacks(src, ": next", fenced)
            }
        }
        val nested = ":: outer\n: a\n\n  :: inner\n  : ```js\n    code\n\n  : *next*\n: end\n"
        assertHas(nested, "code", "meta.embedded.block.javascript")
        assertLacks(nested, "next", fenced)
    }

    @Test
    fun markerLineBlocksKeepTheirOwner() {
        for (block in listOf("# Title", "| a |", "> quote", "***")) {
            val src = "- $block\n  ```js\n  x\n# After\n"
            assertHas(src, "x", "meta.embedded.block.javascript")
            assertLacks(src, "After", fenced)
        }
        val note = "[^n]: body\n  [label]: *bold*\n"
        assertHas(note, "bold", "markup.bold.carve")
        assertLacks(note, "bold", "meta.footnote.definition.carve")
        val table = "[^n]: body\n\n  | x |\n| y |\n  ```js\nx\n  ```\n*after*\n"
        assertHas(table, "after", "markup.bold.carve")
        assertHas(":: t\n: ![alt](url)\n  ^ caption\n", "^", "keyword.control.caption.carve")
    }

    @Test
    fun definitionParagraphAndTableBoundariesFollowTheMarkerSyntax() {
        for (gap in listOf(" ", " ".repeat(12))) {
            val src = ":: t\n:${gap}d\n  2. text\n- lazy\n: next\n"
            assertLacks(src, "2.", "markup.list.numbered.carve")
            assertHas(src, ": next", definition)
            assertHas(":: t\n:${gap}```js\n  code\n  ```\n", "code", "meta.embedded.block.javascript")
        }
        for (comment in listOf("%% #region-x", "%% #region", "%% #endregion!")) {
            assertHas("| a |\n$comment\n+ b |\n", "+", continuation)
        }
        assertLacks("| a |\n%% #region x\n+ b |\n", "+", continuation)
    }

    @Test
    fun aBlockOnTheItemMarkerKeepsLaterBlocksInThatItem() {
        for (first in listOf("::: note", "%%%\n  comment\n  %%%", "```\n  first\n  ```")) {
            val src = "- $first\n  ```js\n  code\n\n# After\n"
            assertHas(src, "code", "meta.embedded.block.javascript")
            assertHas(src, "After", "markup.heading.carve")
        }
        val nested = "- # h\n\n  - %%%\n    text\n    %%%\n\n# After\n"
        assertHas(nested, "text", "comment.block")
        assertHas(nested, "After", "markup.heading.carve")
    }

    @Test
    fun aNestedDefinitionOwnsBlocksBelowTheMarker() {
        val src = "- item\n\n  :: term\n  : desc\n    ```js\n    code\n    ```\n    | cell |\n  : next\n"
        assertHas(src, "code", "meta.embedded.block.javascript")
        assertHas(src, "cell", row)
        assertHas(src, ": next", definition)
        for (prefix in listOf("- - item\n\n  ", "- :: t\n    ", "1. :: t\n    ", "- [x] :: t\n       ")) {
            val orphan = "$prefix: ```js\n        code\n\n        *after*\n"
            assertLacks(orphan, ": ```js", definition)
            assertLacks(orphan, "code", fenced)
            assertHas(orphan, "after", "markup.bold.carve")
        }
    }

    @Test
    fun embeddedRecordsReleaseAllScopesAtTheCloser() {
        for (language in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$language.tmLanguage.json"))
            val sep = if (language == "csv") "," else "\t"
            for (prefix in listOf("  ", ":: t\n: ", "- :: t\n  : ", "- item\n\n  :: t\n  : desc\n    ")) {
                val src = "$prefix```$language\n    a${sep}b\n    1${sep}2\n    ```\n\n    *after*\n"
                assertTrue(scopesWith(grammar, src, "1").contains("meta.embedded.block.$language"))
                val after = scopesWith(grammar, src, "after")
                assertFalse("$src: $after", after.contains(fenced) || after.contains("meta.embedded.block"))
                assertTrue("$src: $after", after.contains("markup.bold.carve"))
            }
        }
    }

    @Test
    fun aTermCannotInterruptItemTextOrHoldAnIndependentFence() {
        val lazy = "- item\n  :: term\n  : ```js\n    code\n\n    *after*\n"
        assertLacks(lazy, "code", fenced)
        assertHas(lazy, "after", "markup.bold.carve")
        val block = "  :: T\n    ```js\nx\n    ```\n\n*after*\n"
        assertHas(block, "x", "meta.embedded.block.javascript")
        assertHas(block, "after", "markup.bold.carve")
        val multiline = "  :: *first\n    term*\n  : *foo\n    bar*\n"
        assertHas(multiline, "term", "markup.bold.carve")
        assertHas(multiline, "bar", "markup.bold.carve")
    }

    @Test
    fun orderedTermColumnsIncludeEveryDigit() {
        for (width in 1..9) {
            val marker = "1".repeat(width) + ". "
            for (shift in -1..1) {
                val indent = " ".repeat(marker.length + shift)
                val src = "${marker}:: t\n$indent: ```js\n$indent  code\n"
                if (shift == 0) assertHas(src, "code", fenced) else assertLacks(src, "code", fenced)
            }
        }
    }

    @Test
    fun aMarkerLineBlockRespectsItsColumnAndFigurePrecedence() {
        val sibling = "  - # H\n    ```js\n    x\n\n  - *next*\n"
        assertLacks(sibling, "next", fenced)
        assertHas(sibling, "next", "markup.bold.carve")
        val group = "- # Heading\n\n  ::: figure\n  ![one](a.png)\n  :::\n  ^ Caption\n"
        assertHas(group, "figure", "markup.other.figure-group.carve")
    }

    @Test
    fun aTermAndANestedHeadingKeepTheirOwnListBoundaries() {
        for (marker in listOf("- ", "12. ", "- [x] ")) {
            val indent = " ".repeat(marker.length)
            val src = "${marker}:: t\n$indent: body\n\n$indent```js\n${indent}code\n\n- sibling\n\n# After\n"
            assertHas(src, "code", "meta.embedded.block.javascript")
            assertLacks(src, "sibling", fenced)
            assertHas(src, "After", "markup.heading.carve")
        }
        val nested = "- # Parent\n\n  - # child\n    ```js\n    x\n\n  - *sibling*\n"
        assertLacks(nested, "sibling", fenced)
        assertHas(nested, "sibling", "markup.bold.carve")
    }

    @Test
    fun unclosedRecordsEndWithTheOwner() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            for ((prefix, suffix) in listOf(":: t\n: " to ": *after*", "- # H\n  " to "# after", "- :: t\n  : " to "  : *after*")) {
                val src = "$prefix```$lang\n    a${sep}b\n    1${sep}2\n$suffix\n"
                val after = scopesWith(grammar, src, "after")
                assertFalse("$src: $after", after.contains(fenced) || after.contains("meta.embedded.block"))
            }
        }
    }

    @Test
    fun attributeCapturesAndCommentOnlyLinesKeepTheirScopes() {
        for (gap in listOf("", " ")) {
            val src = "- :: t\n  : ```js$gap{#id}\n    code\n    ```\n"
            assertHas(src, "#id", "meta.attributes.carve")
            assertHas(src, "code", fenced)
            assertHas(src, "```\n", "keyword.control.raw.end.carve")
        }
        assertHas("para\n%% #region-x\n", "#region-x", "comment.line.percent.carve")
    }

    @Test
    fun openLanguageBlocksDoNotOutliveIndentedFences() {
        val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        for (prefix in listOf("  ", ":: t\n: ", "- :: t\n  : ")) {
            for (open in listOf("if (true) {", "/* open")) {
                val src = "$prefix```js\n    const result = run(1)\n    $open\n    ```\n\n    *after*\n"
                assertTrue(scopesWith(grammar, src, "const").contains("keyword.control.stub.js"))
                val after = scopesWith(grammar, src, "after")
                assertFalse("$src: $after", after.contains(fenced) || after.contains("meta.embedded.block"))
                assertTrue("$src: $after", after.contains("markup.bold.carve"))
            }
        }
    }

    @Test
    fun recordWhitespaceIsDataOutsideContainers() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "```$lang\n a${sep}b\n 1${sep}\"two\nmore\"\nlast${sep}row\n```\n"
            assertTrue(scopesWith(grammar, src, "more").contains("string.quoted.double.$lang"))
            assertFalse(scopesWith(grammar, src, "last").contains("markup.heading.$lang"))
        }
    }

    @Test
    fun termBoundariesAndParagraphFallbacks() {
        val tab = "12. :: t\n\t: ```js\n\t  code\n\t  ```\n\t: second\n"
        assertHas(tab, "code", fenced)
        assertHas(tab, ": second", definition)
        for (src in listOf("- :: T\n\n    para\n  : ```js\n    code\n", ":: t\n:  \n: ```js\n  code\n")) {
            assertLacks(src, "code", fenced)
        }
        for (text in listOf("+ b |", "| incomplete")) {
            val src = ":: t\n: $text\n- lazy\n: next\n"
            assertLacks(src, "- lazy", "markup.list.unnumbered.carve")
            assertHas(src, ": next", definition)
        }
    }

    @Test
    fun aSiblingWithCapturesStillEndsAnOpenFence() {
        val heading = "  - # first\n    ```js\n    code\n  - # second\n"
        assertLacks(heading, "second", fenced)
        assertHas(heading, "second", "markup.heading.carve")
        val definitionWithId = "- :: t\n  : ```js {#id}\n    code\n  : next {#next}\n"
        assertLacks(definitionWithId, "next", fenced)
        assertHas(definitionWithId, ": next", definition)
        assertHas(":: t\n: ```carve\n  hello\n: next\n", ": next", definition)
    }

    @Test
    fun aBalancedExpressionKeepsItsLanguageTokens() {
        val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        for (expr in listOf("f(g(42))", "`test`", "/* note */ 42")) {
            val src = "- item\n\n  ```js\n  const x = $expr;\n  ```\n"
            assertTrue("$src", scopesWith(grammar, src, "const").contains("keyword.control.stub.js"))
        }
        val py = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-triple.tmLanguage.json"))
        val source = "  ```py\n  a = \"\"\"test\n  ```\n# After\n"
        assertFalse(scopesWith(py, source, "After").contains(fenced))
    }

    @Test
    fun whitespaceInAContainerRecordDoesNotSetTheOwnerColumn() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- ```$lang\n    a${sep}b\n  1${sep}2\n    3${sep}\"two\n  more\"\n  ```\n"
            assertTrue(scopesWith(grammar, src, "a$sep").contains("markup.heading.$lang"))
            assertFalse(scopesWith(grammar, src, "1").contains("markup.heading.$lang"))
            assertTrue(scopesWith(grammar, src, "more").contains("string.quoted.double.$lang"))
        }
    }

    @Test
    fun aNestedItemKeepsTheParentFenceBoundary() {
        val src = "- # H\n  - item\n\n  ```js\n  x\n- sibling\n\n# After\n"
        assertHas(src, "x", fenced)
        assertLacks(src, "sibling", fenced)
        assertHas(src, "After", "markup.heading.carve")
        assertLacks(":: outer\n: :: inner\n    : ```js\n      code\n    : next\n", "code", fenced)
        assertLacks("Vim. :: t\n    : body\n", ": body", definition)
    }

    @Test
    fun anEmbeddedOpenerBeforeABalancedCallStopsAtTheFence() {
        val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        val src = "  ```js\n  const fn = () => { run();\n  ```\n# After\n"
        assertFalse(scopesWith(grammar, src, "After").contains(fenced))
        val literal = "  ```js\n  const s = \"{\";\n  ```\n"
        assertTrue(scopesWith(grammar, literal, "const").contains("keyword.control.stub.js"))
        assertHas(":: t\n: ```carve\n  %%%\n  ```\n# After\n", "After", "markup.heading.carve")
    }

    @Test
    fun aColonInsideAQuotedRecordIsData() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- ```$lang\n  a${sep}b\n  y${sep}\"two\n  : more\"\n  ```\n"
            assertTrue(scopesWith(grammar, src, "more").contains("string.quoted.double.$lang"))
        }
    }

    @Test
    fun paragraphContinuationsKeepTheirOriginalOwner() {
        for (line in listOf("more", "%% note")) {
            val src = "- item\n  $line\n  :: term\n  : ```js\n    code\n\n    *after*\n"
            assertLacks(src, "code", fenced)
            assertHas(src, "after", "markup.bold.carve")
        }
        val nested = "- item\n\n  :: term\n  : first\n  lazy\n  : ```js\n    code\n"
        assertHas(nested, "code", fenced)
        for (prefix in listOf(":: t\n", "- :: t\n  ")) {
            assertLacks("$prefix:\t```js\n\n  *after*\n", "```js", fenced)
        }
    }

    @Test
    fun eachMarkerContributesToAChainedTermColumn() {
        for (prefix in listOf("- - - ", "- - [x] ", "- - - - [ ] ")) {
            for (shift in -1..1) {
                val column = " ".repeat(prefix.length + shift)
                val src = "${prefix}:: t\n$column: ```js\n$column  code\n"
                if (shift == 0) assertHas(src, "code", fenced) else assertLacks(src, "code", fenced)
            }
        }
        assertLacks("  ```carve\n  - x\n  ```\n# After\n", "After", fenced)
    }

    @Test
    fun onlyTheFirstLogicalContainerRecordIsAHeader() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- ```$lang  \n  \"a\n  b\"${sep}c\n  1${sep}{}\n  2${sep}3\n  ```\n\n  *after*\n"
            val tail = scopesWith(grammar, src, "b\"")
            assertTrue(tail.contains("markup.heading.$lang") && tail.contains("string.quoted.double.$lang"))
            assertFalse(scopesWith(grammar, src, "2").contains("markup.heading.$lang"))
            assertFalse(scopesWith(grammar, src, "after").contains(fenced))
        }
    }

    @Test
    fun embeddedRegionsStopAtTheHostBoundary() {
        val html = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-html.tmLanguage.json"))
        for (start in listOf("<script>", "<style>", "<!--")) {
            val src = "  ```html\n  $start\n  ```\n# After\n"
            assertFalse(scopesWith(html, src, "After").contains(fenced))
        }
        val js = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        for (expr in listOf("1; /* note */", "1; // Done.", "/foo/")) {
            val src = "- item\n\n  ```js\n  const n = $expr\n  ```\n"
            assertTrue(scopesWith(js, src, "const").contains("keyword.control.stub.js"))
        }
        val carve = "- ```carve\n  | example |\n  - child\n  > hi\n  ```\n# After\n"
        assertHas(carve, "example", row)
        assertHas(carve, "- child", "markup.list.unnumbered.carve")
        assertHas(carve, "hi", "markup.quote.carve")
        assertLacks(carve, "After", fenced)
    }

    @Test
    fun aBlockInterruptingProseRetainsItsParentBoundary() {
        val src = "- :: term\n  : desc\n    ```js\n    x\n\n  : *next*\n"
        assertHas(src, "    x", fenced)
        assertLacks(src, "next", fenced)
        assertHas(src, "next", "markup.bold.carve")
        for (item in listOf("- item", "1. item")) {
            assertHas("$item\n   -{#id} child\n", "-{", "markup.list.unnumbered.carve")
            for (tail in listOf("{#tbl}", " %% note")) assertHas("$item\n   | one |$tail\n", "one", row)
        }
    }

    @Test
    fun listBodyRecordsKeepQuotedColons() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- item\n\n  ```$lang\n  a${sep}b\n  1${sep}\"value\n  : more\"\n  2${sep}end\n  ```\n"
            assertTrue(scopesWith(grammar, src, "more").contains("string.quoted.double.$lang"))
            assertTrue(scopesWith(grammar, src, "end").contains("string.unquoted.$lang"))
        }
    }

    @Test
    fun dedentingReleasesTableAndDefinitionChildren() {
        val table = "- item\n  | a |\n| b |\n  ```js\nx\n```\n\n*after*\n"
        assertHas(table, "x", fenced)
        assertHas(table, "after", "markup.bold.carve")
        val src = "- :: t\n  : desc\n    ```js\n    x\n  - *next*\n"
        assertHas(src, "    x", fenced)
        assertLacks(src, "next", fenced)
        assertHas(src, "next", "markup.bold.carve")
        val embedded = "- ```carve\n  - [x] task\n  :: term\n  : body\n  + x |\n  ```\n"
        assertHas(embedded, "[x]", "keyword.control.task-list.carve")
        assertHas(embedded, "::", "markup.list.definition.term.carve")
        assertHas(embedded, ": body", definition)
        assertLacks(embedded, "+ x", continuation)
    }

    @Test
    fun recordDataIndentedBeyondADefinitionStaysQuoted() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- :: t\n  : ```$lang\n    a${sep}b\n    1${sep}\"two\n    : more\"\n    2${sep}end\n    ```\n"
            assertTrue(scopesWith(grammar, src, "more").contains("string.quoted.double.$lang"))
            assertTrue(scopesWith(grammar, src, "end").contains("string.unquoted.$lang"))
        }
        val js = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        val src = "- item\n\n  ```js\n  const a = 1,\n    b = 2;\n  ```\n"
        assertTrue(scopesWith(js, src, "const").contains("keyword.control.stub.js"))
    }

    @Test
    fun aDefinitionOwnsTheFenceEvenWhenItsOpenerHasExtraSpaces() {
        val src = "- :: t\n  : desc\n      ```js\n    code\n    ```\n\n    *after*\n"
        assertHas(src, "code", fenced)
        assertHas(src, "after", "markup.bold.carve")
        for (marker in listOf("- ", "1. ")) {
            assertHas("${marker}![alt](url)\n   ^ caption\n", "^", "keyword.control.caption.carve")
        }
        val example = "- ```carve\n  ::: note\n  %%%\n  *example*\n  %%%\n  :::\n  ```\n# After\n"
        assertHas(example, "note", "markup.other.div.carve")
        assertHas(example, "example", "comment.block.carve")
        assertLacks(example, "After", fenced)
        val js = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        val comment = "- item\n\n  ```js\n  /* start\n  const a = 1\n  */\n  ```\n"
        assertTrue(scopesWith(js, comment, "const").contains("comment.block.js"))
    }

    @Test
    fun recordWhitespaceDoesNotDetermineThePeerTermColumn() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- :: t\n  : ```$lang\n      a${sep}b\n      1${sep}\"two\n    : more\"\n  :: term2\n\n# After\n"
            assertTrue(scopesWith(grammar, src, "more").contains("string.quoted.double.$lang"))
            assertFalse(scopesWith(grammar, src, "term2").contains(fenced))
            assertFalse(scopesWith(grammar, src, "After").contains("meta.embedded.block"))
        }
    }

    @Test
    fun aStandaloneAttributeAfterAnIndentedDefinitionCannotReenterTheParagraph() {
        val src = "- :: T\n  : d\n  {#id}\n"
        assertHas(src, "#id", "meta.attributes.carve entity.other.attribute-name.id.carve")
    }

    @Test
    fun openFieldsAndCommentsReleaseTheNextDefinition() {
        for (lang in listOf("csv", "tsv")) {
            val grammar = CarveTextMateTokenizer.grammarsTogether(File("src/main/resources/textmate/$lang.tmLanguage.json"))
            val sep = if (lang == "csv") "," else "\t"
            val src = "- :: t\n  : ```$lang\n    a${sep}b\n    1${sep}\"two\n  : next\n\n# After\n"
            assertFalse(scopesWith(grammar, src, "next").contains(fenced))
            assertFalse(scopesWith(grammar, src, "After").contains("meta.embedded.block"))
        }
        val example = ":: t\n: ```carve\n  %%%\n  example\n: next\n\n# After\n"
        assertHas(example, ": next", definition)
        assertLacks(example, "After", fenced)
        val js = CarveTextMateTokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        val comment = "- item\n\n  ```js\n  const x = 1; /* start\n  hidden\n  */\n  ```\n"
        assertTrue(scopesWith(js, comment, "hidden").contains("comment.block.js"))
    }

    @Test
    fun termAndRecordBoundariesFollowTheOwnerColumn() {
        for (prefix in listOf("  :: term", "- :: term")) {
            val src = "$prefix\n  paragraph\n  : ```js\n    code\n\n    *after*\n"
            assertLacks(src, "code", fenced)
            assertHas(src, "after", "markup.bold.carve")
        }
        val wide = "  ````md\n  ```js\n  text\n  ```\n  still\n  ````\n"
        assertHas(wide, "still", "meta.embedded.block.markdown")
        val prefix = "- :: T\n  : desc\n    ```csv\n    a,b\n"
        val open = "$prefix    1,\"unfinished\n  : next\n\n# After\n"
        assertTrue(scopesWith(withCsv, open, "unfinished").contains("string.quoted.double.csv"))
        assertFalse(scopesWith(withCsv, open, "next").contains(fenced))
        val closed = "$prefix    : one,two\n    other,end\n    ```\n    | cell |\n"
        assertTrue(scopesWith(withCsv, closed, "one").contains("string.unquoted.csv"))
        assertTrue(scopesWith(withCsv, closed, "cell").contains(row))
    }
}
