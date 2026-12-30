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
        val tokens = CarveHighlightScanner.scanWithMarkers(source, highlighter)
        for (span in CarveMarkerScanner.scan(source) + tokens.markers) cover(span.range.startOffset, span.range.endOffset, listOf(span.key))
        for (range in tokens.highlights) cover(range.startOffset, range.endOffset, listOf(CarveColors.HIGHLIGHT))
        return source.filterIndexed { index, char -> !visible[index] && !char.isWhitespace() }
    }

    fun testEveryMarkerOfAConstructIsColored() {
        val wrong = CONSTRUCTS.flatMap { (source, text) ->
            schemes.mapNotNull { (name, scheme) ->
                plainText(source, scheme).takeIf { it != text }?.let { "$name: ${source.replace("\n", "\\n")}: plain is `$it`, not `$text`" }
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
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
            "a `b\n| x |\nc" to "axc",
            "a `b\n::: note\nx\n:::" to "ax",
            "> a `b\n> ```\n> ```\n> c" to "ac",
            "a `b\n***\nc" to "ac",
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
