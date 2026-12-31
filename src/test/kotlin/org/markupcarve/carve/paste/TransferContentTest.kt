package org.markupcarve.carve.paste

import com.intellij.openapi.util.TextRange
import org.junit.Assert.*
import org.junit.Test
import org.markupcarve.carve.CarveConverter
import org.markupcarve.carve.highlight.CarveMarkerScanner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

class TransferContentTest {
    private val parent = Files.createTempDirectory("carve-paste")

    private class RichText(val text: String) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
        override fun getTransferData(flavor: DataFlavor) =
            if (flavor == DataFlavor.stringFlavor) text else "<strong>bold</strong>"
    }

    @Test
    fun htmlUsesImporterAndRetainsPlainFallback() {
        val content = requireNotNull(TransferContent.read(RichText("bold")))
        assertEquals("bold", content.plain)
        assertEquals("*bold*", content.convert(parent, "images"))
    }

    private fun paste(html: String, before: String, after: String): String {
        val content = TransferContent.Html("", html)
        val carve = requireNotNull(content.convert(parent, "images"))
        return content.fit(carve, before + after, TextRange(before.length, before.length))
    }

    @Test
    fun inlineHtmlKeepsItsFormattingInsideAWord() {
        val html = "<strong>bold</strong> and <em>more</em>"
        assertEquals("*bold* and /more/", paste(html, "", ""))
        assertEquals("*bold* and /more/", paste(html, "q (", ")."))
        assertEquals("{*bold*} and /more/", paste(html, "un", " q"))
        assertEquals("*bold* and {/more/}", paste(html, "q ", "able"))
        for (word in listOf("n", "1", "é", "²", "𝕒")) {
            val source = "q $word${paste(html, "q $word", "$word q")}$word q"
            val rendered = CarveConverter.toHtml(source)
            assertTrue("$source: $rendered", "$word$html$word" in rendered)
        }
        for (word in listOf("un" to "able", "un" to "", "" to "able")) {
            assertEquals("{*b*}", paste("<b>b</b>", word.first, word.second))
        }
    }

    @Test
    fun joiningAWordKeepsEscapesAndAttributes() {
        assertEquals("{*bold*}{.x}", paste("<b class=\"x\">bold</b>", "n", "a"))
        val nested = paste("<b>a{*y</b>", "n", "a")
        assertTrue(nested, "<strong>a{*y</strong>" in CarveConverter.toHtml("n${nested}a"))
        assertEquals("\\\\", paste("<p>\\</p>", "C:\\", "abc"))
        assertEquals("\\@anna {*test*}", paste("<p>@anna <b>test</b></p>", "n", "s"))
    }

    @Test
    fun rectangularCellsTakePrecedenceAndEscapeMarkup() {
        val content = requireNotNull(TransferContent.read(RichText("A\tB\r\nx|y\t\r\n")))
        assertEquals("|= A |= B |\n| x\\|y |  |", content.convert(parent, "images"))
        for (text in listOf("paragraph", "a\tb\nc", "\t", "a\nb\tc")) {
            assertNull(TransferContent.read(StringSelection(text)))
        }
    }

    @Test
    fun tabIndentedTextStaysText() {
        for (text in listOf("\tfoo()", "\tif (a)\n\treturn b\n", "\ta\tb\n\tc\td")) {
            assertNull(text, TransferContent.read(StringSelection(text)))
        }
        val crosstab = TransferContent.read(StringSelection("\tQ1\nNorth\t120"))
        assertTrue(crosstab is TransferContent.Cells)
    }

    @Test
    fun spreadsheetSelectionWithAnEmptyFirstColumnStaysATable() {
        val flavors = arrayOf(DataFlavor.imageFlavor, DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor)
        val sheet = object : Transferable {
            override fun getTransferDataFlavors() = flavors
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in flavors
            override fun getTransferData(flavor: DataFlavor): Any = when (flavor) {
                DataFlavor.stringFlavor -> "\tA\n\t1\n"
                DataFlavor.imageFlavor -> BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
                else -> "<table><tr><td></td><td>A</td></tr><tr><td></td><td>1</td></tr></table>"
            }
        }
        assertTrue(TransferContent.read(sheet) is TransferContent.Cells)
    }

    @Test
    fun cellsCannotBecomeSpansOrComments() {
        val content = requireNotNull(TransferContent.read(StringSelection("A\tB\n2\t<\n3\tabc %% remainder")))
        val html = CarveConverter.toHtml(requireNotNull(content.convert(parent, "images")))
        assertEquals(html, 4, Regex("<td[ >]").findAll(html).count())
        assertTrue(html, "&lt;" in html)
        assertTrue(html, "abc %% remainder" in html)
    }

    @Test
    fun generatedTablesKeepCellBoundaries() {
        for (height in 1..10) for (width in 2..11) for (variant in 0..9) {
            val value = "v$variant"
            val row = List(width) { value }.joinToString("\t")
            val input = List(height) { row }.joinToString(if (variant % 2 == 0) "\r\n" else "\n")
            val cells = requireNotNull(TransferContent.read(StringSelection(input)))
            val expected = List(height) { index ->
                (if (index == 0) "|= $value " else "| $value ").repeat(width) + "|"
            }
            assertEquals(expected, cells.convert(parent, "images")?.lines())
        }
    }

    @Test
    fun fenceOwnershipAndEndOfFile() {
        for (source in listOf("```js\n", "> ```\n> x", "- ```\n  x", "````\n```\nx")) {
            assertTrue(source, CarveMarkerScanner.inFence(source, source.length))
        }
        for (source in listOf("```\ncode\n```\n", "- ```\n  x\nnext", "> ```\nnext")) {
            assertFalse(source, CarveMarkerScanner.inFence(source, source.length))
        }
    }

    @Test
    fun imagesUseFreshNamesAndPreserveAlpha() {
        val image = BufferedImage(2, 3, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(1, 2, 0x40123456)
        val store = ImageStore(parent, "")
        assertEquals("![](images/image.png)", store.save(image))
        val png = parent.resolve("images/image.png").toFile()
        assertEquals(0x40123456, ImageIO.read(png).getRGB(1, 2))
        assertEquals("![](images/image-1.png)", store.copy(png))
        assertEquals("![](assets/img/image.png)", ImageStore(parent, "assets/img/").copy(png))
        assertArrayEquals(png.readBytes(), parent.resolve("assets/img/image.png").toFile().readBytes())
        assertNull(TransferContent.imageFile(parent.resolve("notes.txt").toFile()))
    }

    @Test
    fun imageDirectoryCannotEscapeDocument() {
        for (folder in listOf("../outside", "/tmp", "C:\\outside", "a/../b")) {
            assertThrows(IOException::class.java) { ImageStore(parent, folder) }
        }
        if (Path.of(".").fileSystem.separator == "/") {
            Files.createSymbolicLink(parent.resolve("link"), parent.parent)
            assertThrows(IOException::class.java) { ImageStore(parent, "link/images") }
        }
    }

    @Test
    fun cellsKeepSmartPunctuationMentionsAndTagsLiteral() {
        val values = listOf(
            "--help", "a...b", "(tm)", "@jack", "#ABC", "it's", "\"q\"", "---", ">=10", "!=", "==>", "+-", "<=", "3.5",
        )
        val content = requireNotNull(TransferContent.read(StringSelection(values.joinToString("\t"))))
        val html = CarveConverter.toHtml(requireNotNull(content.convert(parent, "images")))
        for (value in values) {
            assertTrue("$value in $html", value in html.replace("&quot;", "\"").replace("&#39;", "'").replace("&gt;", ">").replace("&lt;", "<"))
        }
        assertFalse(html, "mention" in html || "tag" in html.replace("<t", ""))
    }

    private fun block(fragment: String) = TransferContent.Html("", fragment).run {
        requireNotNull(convert(parent, "images"), { fragment })
        block
    }

    @Test
    fun blockImportsStandApartFromInlineOnes() {
        val blocks = listOf(
            "<h2>T</h2>", "<ul><li id=\"t\">hello</li></ul>", "<table><tr><th>A</th><th>B</th></tr></table>",
            "<pre>s</pre>", "<p>a</p><p>b</p>", "<div>plain</div>", "<HR>", "<blockquote>q</blockquote>",
            "<p class=\"abc\">Hi</p>", "<form>Foo</form>", "<fieldset>Foo</fieldset>", "<center>Foo</center>",
            "<p>hi</p><section class=\"footnotes\"><ol><li id=\"fn-1\">xx</li></ol></section>",
        )
        for (fragment in blocks) assertTrue(fragment, block(fragment))
        val inline = listOf(
            "<strong>first\nsecond</strong>", "<p>hi <em>x</em></p>", "a<br>b", "<!-- <div> --><span>x</span>",
            "<html><body><!--StartFragment--><b>x</b><!--EndFragment--></body></html>",
            "<span title=\"<div>\">inline</span>", "<div-editor>inline</div-editor>",
        )
        for (fragment in inline) assertFalse(fragment, block(fragment))
    }

    @Test
    fun oversizedClipboardsKeepTheDefaultPaste() {
        val row = "a\tb\n"
        val cells = row.repeat(TransferContent.LIMIT / row.length + 1)
        assertNull(TransferContent.read(StringSelection(cells)))
        assertNull(TransferContent.read(StringSelection("a\tb\r\n".repeat(TransferContent.LIMIT / 5 + 1))))
        assertNull(TransferContent.read(object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
            override fun getTransferData(flavor: DataFlavor) = if (flavor == DataFlavor.stringFlavor) cells else "<b>x</b>"
        }))
        val html = "<p>" + "x".repeat(TransferContent.LIMIT) + "</p>"
        assertNull(TransferContent.read(object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.fragmentHtmlFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
            override fun getTransferData(flavor: DataFlavor) = html
        }))
    }

    @Test
    fun settingsRejectFoldersTheStoreRefuses() {
        for (folder in listOf("", "images", "assets/img/", "a_b.c-d")) assertNull(folder, ImageStore.folderError(folder))
        for (folder in listOf("My Images", "bilder/ä", "a\\b", "../x", "/tmp", "a/./b")) {
            assertNotNull(folder, ImageStore.folderError(folder))
        }
    }

    @Test
    fun generatedPunctuationCellsRenderLiterally() {
        val random = java.util.Random(350)
        val alphabet = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~a1"
        val values = List(1_000) {
            buildString { repeat(1 + random.nextInt(6)) { append(alphabet[random.nextInt(alphabet.length)]) } }
                .trim('\\').ifEmpty { "a" }
        }
        val input = (listOf("H1\tH2") + values.chunked(2).map { it.joinToString("\t") }).joinToString("\n")
        val html = CarveConverter.toHtml(requireNotNull(requireNotNull(TransferContent.read(StringSelection(input))).convert(parent, "images")))
        val cells = Regex("<t[hd][^>]*>(.*?)</t[hd]>").findAll(html).map {
            it.groupValues[1].replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&")
        }.drop(2).toList()
        assertEquals(values, cells)
    }
}
