package org.markupcarve.carve.corpus

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CarveSiblingScopeTest {
    private val tokenizer = CarveTextMateTokenizer

    @Test
    fun repeatedSiblingTermsReleaseTheirDefinitionScopes() {
        val pair = "- :: term\n  : ```js\n    code\n    ```\n\n:: term\n: d\n  2. text\n- lazy\n: next\n\n"
        val tokens = tokenizer.tokenize(pair.repeat(32) + "# After\n")
        assertTrue(tokens.last { "After" in it.text }.scope.contains("markup.heading.carve"))
        assertTrue(tokens.count { "code" in it.text && "meta.embedded.block.javascript" in it.scope } == 32)
    }

    @Test
    fun orphanAfterThreeBlanksGetsDocumentRules() {
        val tokens = tokenizer.tokenize(":: t\n: a\n\n\n\n: *second*\n  ```js\nx\n  ```\n# After\n")
        assertTrue(tokens.any { "second" in it.text && "markup.bold.carve" in it.scope })
        assertTrue(tokens.any { "After" in it.text && "markup.heading.carve" in it.scope })
    }

    @Test
    fun chainedMarkersUseVisualColumns() {
        for (marker in listOf("- - - ", "\t- ")) {
            val tokens = tokenizer.tokenize("${marker}:: t\n\t  : body\n")
            assertTrue(tokens.any { it.text == ":" && "markup.list.definition.carve" in it.scope })
        }
    }

    @Test
    fun innerCloserReleasesCarveExampleText() {
        val tokens = tokenizer.tokenize("- ````carve\n  ```js\n  x\n  ```\n  *text*\n  ````\n# After\n")
        assertTrue(tokens.any { "text" in it.text && "markup.bold.carve" in it.scope })
    }

    @Test
    fun javascriptPrefixAndCommentStayInsideFence() {
        val js = tokenizer.grammarsTogether(File("src/test/resources/grammars/open-blocks.tmLanguage.json"))
        for (line in listOf("const v = 2 / 3; /* note", "const answer = compute(")) {
            val tokens = js.tokenize("- item\n\n  ```js\n  $line\n  ```\n# After\n")
            assertTrue(tokens.any { "const" in it.text && "keyword.control.stub.js" in it.scope })
            assertTrue(tokens.any { "After" in it.text && "markup.heading.carve" in it.scope })
        }
    }

    private fun scope(input: String, text: String): String =
        tokenizer.tokenize(input).last { text in it.text }.scope

    @Test
    fun indentedBlocksStillBelongToTheirItemOrDefinition() {
        val term = "- :: t\n  : d\n\n"
        assertTrue("markup.table.row.carve" in scope(term + "  | cell |\n", "cell"))
        val continued = ":: t\n: first\n\n\n\n"
        assertTrue("markup.list.definition.carve" in scope(continued + "  paragraph\n: second\n", ":"))
        assertTrue("markup.heading.carve" in scope(continued + "  ```js\n# After\n", "After"))
    }

    @Test
    fun laterParagraphsAndLazyTextKeepApparentTermsInline() {
        for (marker in listOf("- ", "1. ")) {
            val indent = " ".repeat(marker.length)
            for (line in listOf("\n${indent}paragraph", "lazy")) {
                val src = "${marker}item\n$line\n${indent}:: t\n$indent: ```js\n$indent  code\n\n$indent  *after*\n"
                assertTrue("markup.bold.carve" in scope(src, "after"))
            }
        }
    }

    @Test
    fun outerCloserWinsAtEqualWidth() {
        val src = "  ```carve\n  ```js\n  x\n  ```\n# After\n"
        assertTrue("markup.raw.block" !in scope(src, "After"))
    }

    @Test
    fun blockDeclarationsAndJsonKeysHaveBoundedScopes() {
        for ((language, line, name) in listOf(
            Triple("js", "class Foo {", "Foo"),
            Triple("ts", "interface Bar {", "Bar"),
            Triple("java", "public class Main {", "Main"),
        )) {
            val src = "- item\n\n  ```$language\n  $line\n  }\n  ```\n# After\n"
            assertTrue("entity.name.type" in scope(src, name))
            assertTrue("meta.embedded" !in scope(src, "After"))
        }
        val json = "- item\n\n  ```json\n  {\n    \"name\": 1\n  }\n  ```\n"
        assertTrue("support.type.property-name.json" in scope(json, "name"))
    }
}
