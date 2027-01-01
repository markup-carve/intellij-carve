package org.markupcarve.carve.highlight

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.colors.EditorColorsScheme
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.impl.EditorColorsSchemeImpl
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.util.JDOMUtil
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.jetbrains.plugins.textmate.language.syntax.highlighting.TextMateSyntaxHighlighterFactory
import org.jetbrains.plugins.textmate.language.syntax.lexer.TextMateElementType
import org.jetbrains.plugins.textmate.language.syntax.lexer.TextMateScope
import org.markupcarve.carve.CarveFileType

/** Compares the attributes a token ends up with against plain text, in the schemes the IDE ships. */
class CarveVisibleColorTest : BasePlatformTestCase() {

    private val highlighter: SyntaxHighlighter by lazy {
        TextMateSyntaxHighlighterFactory().getSyntaxHighlighter(project, LightVirtualFile("a.crv", CarveFileType, ""))
    }

    private val schemes: List<Pair<String, EditorColorsScheme>> by lazy {
        val all = EditorColorsManager.getInstance().allSchemes
        fun parent(name: String) = all.first { it.name.endsWith(name) }
        // The two default schemes of the current UI are not registered in a test.
        fun current(parent: String, file: String) = EditorColorsSchemeImpl(parent(parent)).apply {
            readExternal(JDOMUtil.load(EditorColorsManager::class.java.getResourceAsStream("/themes/expUI/$file")!!))
        }
        listOf(
            "Default" to parent("Default"),
            "Darcula" to parent("Darcula"),
            "Light" to current("Default", "expUI_lightScheme.xml"),
            "Dark" to current("Darcula", "expUI_darkScheme.xml"),
        )
    }

    private fun EditorColorsScheme.shows(key: TextAttributesKey): Boolean {
        val attributes = getAttributes(key) ?: return false
        val background = attributes.backgroundColor
        return attributes.foregroundColor.let { it != null && it.rgb != defaultForeground.rgb } ||
            background != null && background.rgb != defaultBackground.rgb ||
            attributes.fontType != 0 || attributes.effectColor != null
    }

    private fun plainIn(keys: List<TextAttributesKey>) = schemes.filter { (_, scheme) -> keys.none { scheme.shows(it) } }.map { it.first }

    private fun scopeNames(element: JsonElement, into: MutableSet<String>) {
        when {
            element.isJsonArray -> element.asJsonArray.forEach { scopeNames(it, into) }
            element.isJsonObject -> for ((name, value) in element.asJsonObject.entrySet()) {
                if (name in setOf("name", "contentName") && value.isJsonPrimitive) into += value.asString.split(' ') else scopeNames(value, into)
            }
        }
    }

    fun testEveryGrammarScopeIsVisibleInEveryScheme() {
        val grammar = javaClass.classLoader.getResourceAsStream("textmate/carve.tmLanguage.json")!!.bufferedReader().readText()
        val names = sortedSetOf<String>()
        scopeNames(JsonParser.parseString(grammar).asJsonObject["repository"], names)
        assertTrue(names.size > 100)
        val plain = names.filter { it.endsWith(".carve") }.filterNot { name -> TEXT_SCOPES.any { name.startsWith(it) } }.mapNotNull { name ->
            val scope = TextMateScope.EMPTY.add("source.carve").add(name)
            val keys = CarveHighlightScanner.colorKey(scope)?.let { listOf(it) }
                ?: highlighter.getTokenHighlights(TextMateElementType(scope)).toList()
            plainIn(keys).takeIf { it.isNotEmpty() }?.let { "$name: $it" }
        }
        assertEquals("Scopes painted like plain text:\n" + plain.joinToString("\n"), 0, plain.size)
    }

    fun testEmbeddedLanguagesKeepTheirColors() {
        val scope = TextMateScope.EMPTY.add("source.carve").add("entity.other.attribute-name.html")
        assertNull(CarveHighlightScanner.colorKey(scope))
    }

    fun testEveryMarkerKeyIsVisibleInEveryScheme() {
        val plain = CarveColorSettingsPage().attributeDescriptors.associate { it.key to plainIn(listOf(it.key)) }.filterValues { it.isNotEmpty() }
        assertTrue(plain.toString(), plain.isEmpty())
    }

    /** The characters of [source] painted like plain text, without spaces, as the lexer and the annotator color them. */
    private fun plainText(source: String, scheme: EditorColorsScheme): String {
        val visible = BooleanArray(source.length)
        fun cover(from: Int, to: Int, keys: List<TextAttributesKey>) {
            if (keys.any { scheme.shows(it) }) visible.fill(true, from, to)
        }
        val lexer = highlighter.highlightingLexer
        lexer.start(source)
        while (lexer.tokenType != null) {
            cover(lexer.tokenStart, lexer.tokenEnd, highlighter.getTokenHighlights(lexer.tokenType).toList())
            lexer.advance()
        }
        val markers = CarveMarkerScanner.scan(source)
        val tokens = CarveHighlightScanner.scanWithMarkers(source, highlighter, markers)
        for (range in tokens.plain) visible.fill(false, range.startOffset, range.endOffset)
        for (span in markers + tokens.markers) cover(span.range.startOffset, span.range.endOffset, listOf(span.key))
        for (range in tokens.highlights) cover(range.startOffset, range.endOffset, listOf(CarveColors.HIGHLIGHT))
        return source.filterIndexed { index, char -> !visible[index] && !char.isWhitespace() }
    }

    fun testAHeadingBehindAnOverPaddedBoxOfANestedItemIsText() {
        val plain = plainText("- -  [x] # H\n          body", schemes.first().second)
        assertTrue(plain, plain.endsWith("#Hbody"))
    }

    fun testEveryMarkerOfAConstructIsColored() {
        val wrong = CONSTRUCTS.flatMap { (source, text) ->
            schemes.mapNotNull { (name, scheme) ->
                plainText(source, scheme).takeIf { it != text }?.let { "$name: ${source.replace("\n", "\\n")}: plain is `$it`, not `$text`" }
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    /** C2-I-028: an attribute value is no content, so a delimiter in it ends no run. */
    fun testADelimiterInAnAttributeValueEndsNoRun() {
        fun run(source: String, scope: String): String {
            val inside = StringBuilder()
            val lexer = highlighter.highlightingLexer
            lexer.start(source)
            while (lexer.tokenType != null) {
                var at: TextMateScope? = (lexer.tokenType as? TextMateElementType)?.scope
                while (at != null && at.scopeName != scope) at = at.parent
                if (at != null) inside.append(source, lexer.tokenStart, lexer.tokenEnd)
                lexer.advance()
            }
            return inside.toString()
        }
        for (value in listOf("\"a/b\"", "\"a/ b\"", "\"/a/\"", "'a/ b'", "a/b", "a/", "\"a\\\"/ b\"")) {
            for (host in listOf("[text]", "[text](/u/v)", "`c`", ":kbd[x]")) {
                val source = "/see $host{title=$value} now/"
                assertEquals(source, run("$source rest", "markup.italic.carve"))
                assertEquals(source, run("- $source rest", "markup.italic.carve"))
                assertEquals(source, run("# $source rest", "markup.italic.carve"))
                val bold = source.replace('/', '*')
                assertEquals(bold, run("$bold rest", "markup.bold.carve"))
            }
        }
    }

    fun testBlocksAboveDoNotTakeTheColorOfALaterHeading() {
        val scheme = schemes.first().second
        val above = listOf("- a\n\n" to "  ", "1. a\n\n" to "   ", "- a\n  - b\n\n" to "    ", "- a\n\n" to "", "> q\n\n" to "  ", "" to "")
        val blocks = listOf("T", "= H", "= H\n^ c", "= H\n\n~T", "= H\n\n~= H", "= H\n\n~- s", "= H\n\n~```\n~x\n~```", "- s\n~  - t")
        val wrong = above.flatMap { (start, indent) ->
            blocks.flatMap { block -> listOf("", "para\n\n").map { start + indent + block.replace("~", indent) + "\n\n" + it + "= Last" } }
        }.filter { plainText(it, scheme).endsWith("=Last") || plainText(it, scheme).endsWith("Last") }
        assertEquals(wrong.joinToString("\n") { it.replace("\n", "\\n") }, 0, wrong.size)
    }

    // The grammar stays in the scopes of these samples below their closing fence, and those must not show.
    fun testTextBelowACarveSampleKeepsItsOwnColors() {
        val samples = listOf(
            "````carve\n- ```\n x\n````", "````carve\n  ```\n\n````", "```carve\n- foo\n  - [ ] task\n  +\n  > q\n```",
            "```carve\n- a\n  ::: box\n   :: sub\n: def\n```", "```carve\n- - a\n    :: m\n  : l\n```",
        )
        val wrong = samples.flatMap { sample ->
            schemes.mapNotNull { (name, scheme) ->
                plainText("$sample\n\nprose *b* `c`\n\n# H\n\n- item\n", scheme).takeUnless { it.endsWith("proseitem") }
                    ?.let { "$name: ${sample.replace("\n", "\\n")}: plain is `$it`" }
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    fun testManyFencesDoNotTakeTheColorsOfTheTextBelow() {
        val fences = listOf("```js\nfunction f(v) {\n  return v;\n}\n```", "```php\n<?php\necho 1;\n```", "- `a\n  b`\n\n```php\n<?php\necho 1;\n```")
        val wrong = fences.flatMap { fence ->
            val source = "$fence\n\n".repeat(120) + "prose *b* /i/\n"
            schemes.mapNotNull { (name, scheme) -> plainText(source, scheme).takeUnless { it.endsWith("prose") }?.let { "$name: $fence: ${it.takeLast(20)}" } }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    fun testLinesThatTheGrammarMissesInAHeadingKeepTheColorsOfTheirMarkup() {
        fun headingText(source: String): String {
            val markers = CarveHighlightScanner.scanWithMarkers(source, highlighter, CarveMarkerScanner.scan(source)).markers
            val spans = markers.filter { it.key == CarveColors.HEADING_TEXT }
            return source.filterIndexed { index, char -> !char.isWhitespace() && spans.any { it.range.contains(index) } }
        }
        assertEquals("Hc", headingText("> # H\n>   %% comment\n>   c"))
        assertEquals("Hac", headingText("> # H\n>   a %% comment\n>   c"))
        assertEquals("Hc", headingText("\t# H %% note\n\t c"))
        assertEquals("Hab", headingText("> # H\n>   a *c* `d` b"))
        assertEquals("Ha", headingText(":: T\n: # H\n   a *c* %% d"))
    }

    private companion object {
        /** A source and what of it stays plain text. */
        val CONSTRUCTS = listOf(
            "{#a .c k=v open}\nx" to "x",
            "x [b]{hidden}" to "x",
            "x :kbd[a]{.c k=v}" to "x",
            "::toc[a]{.c}" to "",
            "{\$v .c lang=en}: x" to "x",
            "|={>}{.c} B |" to "B",
            "|{>}{.c} b |" to "b",
            "[^1]: Note *b* [d](/u)" to "Note",
            "# a\n  b" to "",
            "_a_ {_b_}" to "_a_",
            "1. [x] o" to "o",
            "a. [ ] o" to "o",
            "a.  o" to "o",
            "> 1. [x] o" to "o",
            "~~~\nx\n~~~" to "~~~x~~~",
            "a ` b *c*" to "a`b",
            "a ``` x" to "a```x",
            "a ``` x ```" to "a",
            "a `b\nc` and `d` e" to "aande",
            ":kbd[a]{.c}{*b*}" to "",
            "[r]: /u {.123 #-a :abcdefghij}" to "",
            ":kbd[a]{.-key}" to "",
            "a `b\n| x |\nc" to "a`bxc",
            "a `b\n::: note\nx\n:::" to "a`bx",
            "> a `b\n> ```\n> ```\n> c" to "a`bc",
            "a `b\n***\nc" to "a`bc",
            "[r]: /u {=hi=}" to "[r]:/u",
            "# H\n  :::note\n  c\n  :::" to "c",
            "# H\n  | a |{.c}\n  c" to "ac",
            "A.  [x] o" to "o",
            "1. [x]\to" to "[x]o",
            "[r]: /u \"T\" {.c}" to "",
            "[r]: /u extra" to "[r]:/uextra",
            "[a][r] [r][]" to "",
            "![i](/u \"T\") ![i][r]" to "",
            "a\n# b" to "a#b",
            "a\n%% c\nb" to "ab",
            "/usr/local/ /etc/hosts/" to "/usr/local//etc/hosts/",
            "A. x" to "A.x",
            "A.  x" to "x",
            "----\ntitle: x\nb" to "----title:xb",
            "::: note \"T\" [L]\nx\n:::" to "x",
            "``` js \"T\" [L]\n```" to "",
            "`x`{=html} \$`a`" to "",
            "x{^2^} y{,2,}" to "xy",
            ":: term\n: def" to "def",
            "@bob #tag [@key, p. 3]" to "",
            "*[AB]: x" to "",
            "{{ a.crv #sec @opt:1 }}" to "",
            "{{ \$v }}" to "",
            // A backtick run without a partner is text (C2-I-017).
            "| `a | *b* |" to "`a",
            "| a `b | c` *d* |" to "a",
            "a `b *c* d" to "a`bd",
            "> a `b\n> ```\n> x\n> ```\n> c" to "a`bxc",
            "# a `b *c*" to "",
            "- a `b *c* d\n- e` f" to "a`bde`f",
            "a \$`b *c* d" to "a\$`bd",
            "a `b\n%% c\nd` e" to "a`bd`e",
            "`a \\` b` *c*" to "b`",
            "\\`a` *b*" to "a`",
            // A code span may run over lines that look like blocks.
            "a `b\n> ***\nc` d" to "ad",
            "a `b\n:::{.x}\nc` d" to "ad",
            "a `b\n| x | {bad!}\nc` d" to "ad",
            "a `\nb` *c* d" to "ad",
            "> a `b\n> # c\n> d` e" to "ae",
            "a `b *c\nd* e` f" to "af",
            "a !`b\n*c*` d" to "ab*c*d",
            "a \$`b\nc` d" to "ad",
            // Paragraph and heading text.
            "> a\n> # b" to "a#b",
            "> a\n> = b" to "a=b",
            "> a\n> - b" to "a-b",
            "> a\n> 1. b" to "a1.b",
            "> a\n> :: b" to "a::b",
            "> a\n>\n> # b" to "a",
            // A caption ends the block above, so the line below it starts a new one.
            "| a |\n^ c\n# b" to "a",
            "| a |\n%% x\n^ c\n- b" to "ab",
            "> a\n^ c\n- b" to "ab",
            "```\na\n```\n^ c\n# b" to "a",
            "![a](/u)\n^ c\n# b" to "",
            "::: figure\na\n:::\n^ c\n# b" to "a",
            "- | a |\n  ^ c\n  - b" to "ab",
            // A tab is no space behind a definition marker.
            ":: T\n:\tdef" to ":def",
            ":: T\n: d\n\n:\tdef" to "d:def",
            "::\tT" to "::T",
            ":\tx" to ":x",
            "- :\tx" to ":x",
            // A bare run of at least the opener's length closes a comment.
            "%%%\nx\n%%%%\ny" to "y",
            "%%%\nx\n%%% n\ny\n%%%\nz" to "z",
            "- %%%\n  x\n  %%%%\n  y" to "y",
            "> %%%\n> x\n> %%%%\n> y" to "y",
            ":: T\n: d\n\n  %%%\n  x\n  %%%%\n  y" to "dy",
            ":: T\n: d\n\n  %%%\n  x\n  %%% n\n  y\n  %%%\n  z" to "dz",
            "a\n^ c\n# b" to "a^c#b",
            "| a |\n\n^ c\n# b" to "a^c#b",
            "::: note\na\n:::\n^ c\n# b" to "a^c#b",
            "> - a\n> - b" to "ab",
            "# H\n  | a |  {.c}\n  rest" to "",
            "# H\n  | a | {.c}\n  rest" to "arest",
            "- | a |\n ^ c\n# b" to "a",
            "- | a |\n^ c\n# b" to "a^c#b",
            "\$\$`a`\n^ c\n# b" to "",
            "{{ f.py @code }}\n^ c\n# b" to "",
            "a \$\$`a`\n^ c\n# b" to "a^c#b",
            "> - | a |\n^ c\n# b" to "a",
            "> > - | a |\n> ^ c\n> # b" to "a",
            "- > ![a](/u)\n  > ^ c\n  > - b" to "b",
            "- > ```\n  > a\n  > ```\n  > ^ c\n  > - b" to "ab",
            "- > a\n  > ^ c" to "a^c",
            "| a |\n> ^ c" to "a^c",
            "{{ a.php @code-x }}\n^ c" to "^c",
            // A comment holds no code, and a code span no comment.
            "a %% `w\nb `ok` *c*" to "ab",
            "a {% `w\nx %} b `ok` *c*" to "ab",
            "`a %% b\nc` *d*" to "",
            // Escapes keep their meaning in front of a code span and in paragraph text.
            "a \\\$`b\nc` d" to "a\\\$d",
            "a \\!`b\nc` d" to "ad",
            "a\n| x \\| y" to "a|xy",
            "a `b\n:::>\nc` d" to "ad",
            "a `b\n| a | b | %% note | x\nc` d" to "ad",
            // An indented heading, whose text goes on over lines indented deeper than its marker (C2-B-154).
            "- a\n\n  # b" to "a",
            "- a\n\n  = b *c*" to "a",
            "1. a\n\n   == b" to "a",
            "- a\n\n  =b" to "a=b",
            "- a\n\n  # b\n  c" to "ac",
            "- a\n\n  # b\n   c" to "a",
            "- a\n\n  # b\n  - c" to "ac",
            "- a\n\n  # b\n    - c" to "ac",
            "1. a\n\n   # b\n      - [ ] c\n      - d" to "acd",
            "# b\n  - c\n  d. e" to "",
            "  # b\n    - c" to "",
            "  # b\n c" to "c",
            "\t# b\n\t c" to "",
            "- a\n  # b" to "a#b",
            "[^f]: a\n\n  # b" to "a",
            "| a |\n\n  # d" to "a",
            // A heading ends the item above it, but not a paragraph that is still open.
            "- a\n  - b\n\n= c" to "ab",
            "- a\n  - b\n= c" to "ab=c",
            "- - a\n\n= c" to "a",
            "- - a\n= c" to "a=c",
            "- a\n  - b\n\n    c\n= d" to "abc=d",
            "- a\n  - b\n\n[^f]: c\n\n= d" to "abc",
            // Headings inside nested items.
            "- a\n  - b\n\n    = c *d*" to "ab",
            "1. a\n   - b\n\n     ##  c" to "ab",
            "- a\n  - b\n    - c\n\n      # d\n\n      e" to "abce",
            "- - a\n\n    # b" to "a",
            "- a\n  - b\n    # c" to "ab#c",
            "- a\n  - b\n\n    c # d" to "abc#d",
            // The same after any padding, below markers of every kind.
            "- a\n  - b\n\n    ##   H\n      continuation" to "ab",
            "- - a\n\n    =    H *b*\n      c" to "a",
            "1. a\n   1. b\n\n      #      H\n        c" to "ab",
            // A line left of a fence ends it, also when the line holds `= ` or `# `.
            "- a\n  - b\n\n    ```\n  *x* = y\n  t" to "ab=yt",
            "- a\n  - b\n\n    ```\n  *x* # y\n  t" to "ab#yt",
            "1. a\n   1. b\n\n      ```\n   *x* = y\n   t" to "ab=yt",
            "- - a\n\n    ```\n  *x* = y\n  t" to "a=yt",
            // Text that only resembles a list marker goes on with the heading (C2-B-015, C2-B-033, C2-B-040).
            "# H\n  J. R. R. Tolkien" to "",
            "- a\n\n  # H\n    J. R. R. Tolkien" to "a",
            "- a\n\n  # H\n    -{+x+} c" to "a",
            "- a\n\n  # H\n    1.{#x}" to "a",
            "- a\n\n  # H\n    - " to "a",
            "- a\n\n  # H\n    2. c" to "a",
            "- a\n\n  # H\n    iv. c" to "a",
            // A list marker ends the heading of an item, also with an attribute block.
            "- a\n\n  # H\n    .{#x} item" to "aitem",
            "- a\n\n  # H\n    . item" to "aitem",
            "- a\n\n  # H\n    1.{#x} item" to "aitem",
            "- a\n\n  # H\n    A.{#x}  item" to "aitem",
            "- a\n\n  # H\n    -{k=\"a}b\"} item" to "aitem",
            // An item directly below a heading, whose own item starts at another number.
            "# H\n- 2024. It was good" to "Itwasgood",
            "- a\n\n  # H\n  - x) e" to "ae",
            "# H\n1. B)  " to "B)",
            "# H\n- 1. " to "1.",
            "2. - [ ] " to "[]",
            "> 2.{#x} - " to "-",
            // Attribute blocks in a row.
            "- a\n\n  # H\n    -{.a}{.b} item" to "aitem",
            "# H\n .{.a}{.b} x\n  z" to "",
            "- a\n\n  # H\n    .{.a}{.b} item" to "aitem",
            "-{.a}{.b} item" to "item",
            "1.{.a}{.b}{.c} item" to "item",
            "A.{.a}{.b}  item" to "item",
            "- -{.a}{.b} item" to "item",
            "-{.a}{.b} [x] item" to "[]item",
            "-{.a}{} item" to "-{}item",
            "-{.a}{.b}" to "-",
            // Lines deeper than a heading on the line of a marker are its text (C2-B-154).
            "- # H\n    2. foo\n  - [x] item" to "item",
            "- # H\n   12. # K" to "",
            "- # H\n    more *b*\n\n  p" to "p",
            "- # H\n  p" to "p",
            "1. # H\n   p" to "p",
            "1. # H\n    c" to "",
            "-   = H\n     c\n    p" to "p",
            "- [ ] # H\n       c\n      p" to "p",
            "- - - # H\n\t\tc" to "",
            "- - - # H\n\tp" to "p",
            "- # H\n    c\n    - item" to "item",
            "- ${" ".repeat(253)}# H\n${" ".repeat(256)}c\n${" ".repeat(255)}p" to "p",
            "- ${" ".repeat(300)}# H" to "",
            "- a\n  - - # H\n    -  -  " to "a-",
            "- a\n\n  - - # H\n    # K\n   p" to "ap",
            "- a\n  - # H\n      c\n\n    p" to "ap",
            // Every block that ends a paragraph ends the heading, however its line goes on.
            "- # H\n   %%%comment\n   hidden\n   %%%\n   body" to "body",
            "- # H\n   | a |{.b}{.c}\n   after" to "aafter",
            "- # H\n   | a | {.b}{.c} %% n\n   after" to "aafter",
            "- # H\n   | a | %% note\n   after" to "aafter",
            "- # H\n   | a \\\\|\n   after" to "aafter",
            "- # H\n   :::box\t\n   body" to "body",
            "# H\n %%%comment\n hidden\n %%%\n body" to "body",
            "# H\n | a |{.b}{.c}\n after" to "aafter",
            "# H\n | a | {.b}{.c} %% n\n after" to "aafter",
            "# H\n | a | %% note\n after" to "aafter",
            "# H\n | a \\\\|\n after" to "aafter",
            "# H\n :::box\t\n body" to "body",
            "1. # H\n    %%%%x\n    hidden\n    %%%%\n    body" to "body",
            // Lines that only resemble a table row or a div go on with the heading.
            "- # H\n   | a |  {.b}\n   after" to "",
            "- # H\n   | a \\|\n   after" to "",
            "- # H\n   | a \\\\\\|\n   after" to "",
            "- # H\n   :::\tbox\n   body" to "",
            "# H\n | a |  {.b}\n after" to "",
            "# H\n | a \\|\n after" to "",
            "# H\n :::\tbox\n body" to "",
            // A box behind more than the space of its marker is text, and so is the heading behind it (C2-B-046).
            "-  [x] # H\n        body" to "[x]#Hbody",
            "-  - [x] # H\n          body" to "",
            // A tab does not separate a marker from its text, also behind attribute blocks (C2-B-033).
            "-{.a}{.b}\titem" to "-item",
            "1.{#a}{.b}\titem" to "1.item",
            "-{.a}\titem" to "-item",
            "-{.a}{.b} \titem" to "item",
            "- a\n*{.a}\titem\n- b\n\nd" to "a*itembd",
            "*{}\titem" to "*{}item",
            "*{.a}\titem*x\n- b" to "*item*x-b",
            "p\n*{.a}\titem\n\nq" to "p*itemq",
            "*{.a}\t*b* c" to "*c",
            "*{.a}\t`*`" to "*",
            // Headings behind other markers inside nested items.
            "- a\n  - b\n\n    > # H *h*" to "ab",
            "- - a\n\n    > >   # H" to "a",
            "- a\n  - b\n\n    - #  H h" to "ab",
            "1.   =   H h" to "",
            // Task boxes, and markers of items in items.
            "1. [x] # H" to "",
            "A.  [x] = H" to "",
            "1.  [x] a" to "[x]a",
            "1. [x] ```\n   # a\n   ```\n\nb" to "#ab",
            "- 1. [x] a" to "a",
            "- 1. [x] # H" to "",
            "1. - [x] a" to "a",
            "1. [x] - a" to "a",
            "- [x] 1. a" to "a",
            "- a. b" to "b",
            "-{.c} 1. a" to "a",
            "1.{.c} - a" to "a",
            "- 1. ```\n     # a\n     ```\n\nb" to "#ab",
            // Names, language tags and values (C2-I-029, C2-I-030).
            "-{.1} a" to "a",
            "1.{.1} a" to "a",
            "-{:de} a" to "a",
            "[a]{.1} b" to "b",
            "[a]{#-1 .-x} b" to "b",
            "[w]{:toolongtag} b" to "b",
            ":kbd[a]{k=a{b}" to "",
            "[a]{k=a{b} c" to "c",
            "[a]{k=a|b}" to "{k=a|b}",
            "| a | {.c}" to "a",
            "| a | {.c}{k=v} %% x" to "a",
            "| {a} b | {.c}" to "{a}b",
            "a `b\n:::!\nc` d" to "ad",
            // The same syntax behind attribute blocks: later values, boxes, tabs and blocks (C2-B-015, C2-B-046, C2-I-029).
            "- # H\n   2.{.a}{.b} ```js\n   x\n- next" to "next",
            "-{.a}{.b}  [x] - next" to "[x]-next",
            "-{.a}{\t.b} item" to "-item",
            "1.{.a}{.b\t.c} item" to "1.item",
            "-{.a}{k=\"x\ty\"} item" to "item",
            "-{.a}{.b} # H" to "",
            "1.{.a}{.b} [x] # H" to "",
            "> -{.a}{.b} item" to "item",
            "> - a\n>  3.{.k} b" to "a3.b",
            "> # H\n>   2. b" to "",
            "# H\n\tb\n  c" to "",
            "> - \t# H\n>       c" to "c",
            "| a \\\\| b |" to "ab",
            // A later marker in the paragraph of an item opens no fence (C2-B-015).
            "- p\n  2. ```js\n  text\n- next" to "p2.```jstextnext",
            "> - p\n>   2. ```js\n>   text\n> - next" to "p2.```jstextnext",
            "- p\n  1. ```\n     # a\n- next" to "p#anext",
            "- p\n2. ```\n   # a\n- next" to "p#anext",
            "- p\n\n  2. ```\n     # a\n- next" to "p#anext",
            // A bare dot in front of another one is text (C2-B-043).
            ". . . and" to "...and",
            "> . . b" to "..b",
            ". a\n. b" to "ab",
            // A comment on the line of a marker ends at its closer, or with its item.
            "- %%%\n  hidden\n  %%%\n  -{.a}{.b} # H" to "",
            "- %%%\n  - x\n  %%%\n- c" to "c",
            "- %%%\n  hidden\n- b\n  %%%\n  -{.a}{.b} # H" to "b",
            "- 1. a\n\n*{.c} %%%\n  hidden\n  %%%\n- b" to "ab",
            ":: T\n: %%%\n  # hidden\n  %%%\n# K" to "",
            "[^f]: %%%\n  # hidden\n  %%%\n# K" to "",
            // The heading of a definition or a footnote goes on over deeper lines.
            ":: Term\n: # H\n   2. b" to "",
            ":: Term\n: # H\n   more *b*\n  p" to "p",
            ":: Term\n: # H\n  - b" to "b",
            "[^f]: # H\n       2. b\n\np" to "p",
            // A definition or an item without paragraph text ends at a heading or a marker below it.
            ":: T\n: # H\n# K\n- c" to "c",
            ":: T\n: # H\n     2. b\n## K /i/\n  m" to "",
            ":: T\n: %% x\n# K\n- c" to "c",
            ":: T\n: | a |\n# K\n- c" to "ac",
            "[^f]: > # H\n# K" to ">#H",
            ":: T\n: > x\n# K" to ">x#K",
            "- > %% x\n  2. a" to "a",
            "run `a` first or `b`{=html} now" to "runfirstornow",
            "- [^a]: # v\n  2. x" to ":#v2.x",
            "[^x]:# H\n# K" to ":#H#K",
            "[^x]:\t# H\n# K" to "#H#K",
            "{.c}{#i}\n# H" to "",
            // Headings below markers that the grammar does not see.
            "1. [x] 1. a\n   b\n1. = H" to "ab",
            "- [x] 1. a\n  b\n  - = H\n      c" to "ab",
            "* 1. a\n  - b\n    *{#x .b} c\n      - d\n        *e*" to "abcd",
            // A marker that is text in a quote opens neither an item nor a heading.
            "> - a\n>  3. b\n>  4. c" to "a3.b4.c",
            "> - a\n>  3. # H\n>      more" to "a3.#Hmore",
            "> - a\n>  3. b\n>  - c" to "a3.bc",
            "> - a\n>\n>  3. b\n>  4. c" to "abc",
            "> - a\n>  3. b\tz\n>  4. c" to "a3.bz4.c",
            "> - a\tq\n>  3. b" to "aq3.b",
            // Attributes in front of a term, and tabs that separate nothing.
            "-{.a} :: t\n```\n- x\n```\n\npara *b*" to "::t-xpara",
            "> - 1. a\n>  \t2. b" to "ab",
            ">   \t1. a\n>   \t2. b" to "ab",
            ">   \t- a\n>       3. b" to "ab",
            "#\tH\n\tb" to "#Hb",
        )

        /** Scopes that span a construct or its prose. Their markers have scopes of their own. */
        val TEXT_SCOPES = listOf(
            "meta.", "markup.heading.", "markup.quote.", "markup.list.", "markup.table.", "markup.callout.",
            "markup.other.div.", "markup.other.figure-group.", "markup.other.math.display.", "markup.other.math.inline.",
            "markup.raw.block.", "markup.raw.inline.carve", "markup.raw.inline.literal.", "markup.raw.inline.passthrough.",
            "entity.name.mention.", "entity.name.tag.hashtag.",
        )
    }
}
