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
    fun browserCopyLosesItsComputedStyles() {
        // The attributes are what Chrome writes when a page is copied.
        val style = "style=\"color: rgb(31, 35, 40); font-family: Arial; font-weight: 400; white-space: normal;\""
        assertEquals("only a few words", paste("<meta charset='utf-8'><span $style>only a few words</span>", "", ""))
        assertEquals(
            "Some *bold* text, a [link](https://example.com/){.lnk}\n\n- one\n\n|={>} A |\n| 1 |",
            paste(
                "<meta charset='utf-8'><p $style>Some <strong $style>bold</strong> text, a " +
                    "<a href=\"https://example.com/\" class=\"lnk\" $style>link</a></p><ul $style><li>one</li></ul>" +
                    "<table $style><tr><th style=\"text-align: right;\">A</th></tr><tr><td>1</td></tr></table>",
                "", "",
            ),
        )
    }

    @Test
    fun googleDocsCopyKeepsOnlyItsRealFormatting() {
        val html = "<meta charset=\"utf-8\"><b style=\"font-weight:normal;\" id=\"docs-internal-guid-1a\">" +
            "<h1 dir=\"ltr\"><span style=\"font-weight:400\">Title</span></h1><p dir=\"ltr\">" +
            "<span style=\"font-weight:400\">Plain </span><span style=\"font-weight:700\">bold</span>" +
            "<span style=\"font-weight:700\"> </span><span style=\"font-style:italic\">more</span></p>" +
            "<ul><li dir=\"ltr\" aria-level=\"1\"><p dir=\"ltr\" role=\"presentation\">item</p></li></ul></b><br>"
        assertEquals("= Title\n\nPlain *bold* /more/\n\n- item", paste(html, "", "").replace(Regex("\n{3,}"), "\n\n").trim())
    }

    @Test
    fun googleDocsCopyKeepsNestedBoldAndUnderline() {
        val docs = "<b id=\"docs-internal-guid-1\" style=\"font-weight:normal\"><p>hello <b>world</b> " +
            "<span style=\"text-decoration:underline\">again</span> <a href=\"/u\" style=\"text-decoration:none\">" +
            "<span style=\"text-decoration:underline\">link</span></a></p></b>"
        assertEquals("hello *world* {_again_} [link](/u)", paste(docs, "", ""))
    }

    @Test
    fun captionsLoseTheirStylesToo() {
        val text = "<b style=\"color: red\">A</b> <a href=\"/u\" style=\"color: red\">link</a>"
        for (html in listOf(
            "<figure><img src=\"a.png\" alt=\"a\"><figcaption style=\"color: red\">$text</figcaption></figure>",
            "<table><caption style=\"color: red\">$text</caption><tr><td>1</td></tr></table>",
        )) {
            val carve = paste(html, "", "")
            assertTrue(carve, "*A* [link](/u)" in carve && "style" !in carve)
        }
    }

    @Test
    fun lineBreaksInsidePastedCodeStay() {
        assertEquals("```\na\nb\n```\n\ntext", paste("<pre style=\"color: red\">a<br title=\"x > y\">b</pre><p>text</p>", "", ""))
    }

    @Test
    fun codeCopiedFromAnEditorStaysText() {
        fun read(html: String) = TransferContent.read(object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
            override fun getTransferData(flavor: DataFlavor) = if (flavor == DataFlavor.stringFlavor) "f()" else html
        })
        assertNull(
            read(
                "<meta charset='utf-8'><div style=\"color: #d4d4d4;font-family: 'Fira Code', monospace;white-space: pre;\">" +
                    "<div><span style=\"color: #dcdcaa;\">f</span>()</div></div>",
            ),
        )
        assertNull(
            read(
                "<html><head><meta http-equiv=\"content-type\" content=\"text/html; charset=UTF-8\"></head><body>" +
                    "<pre style=\"background-color:#2b2b2b;color:#a9b7c6;\"><span>f</span>()</pre></body></html>",
            ),
        )
        val pre = "<pre style=\"background-color:#eee\">x</pre>"
        for (rich in listOf("$pre<p><a href=\"/u\">link</a></p>", "$pre<div>text</div>", " ".repeat(100_000) + "<p>x</p>")) {
            assertNotNull(rich.take(60), read(rich))
        }
        assertNull(read("<!-- x -->\n".repeat(20_000) + pre))
        assertEquals("```\nf()\n```", requireNotNull(read("<pre style=\"color: rgb(0, 0, 0);\">f()</pre>")).convert(parent, "i"))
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

    private fun clip(text: String, html: String, image: Boolean = false): TransferContent? {
        val flavors = listOfNotNull(DataFlavor.imageFlavor.takeIf { image }, DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor).toTypedArray()
        return TransferContent.read(object : Transferable {
            override fun getTransferDataFlavors() = flavors
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in flavors
            override fun getTransferData(flavor: DataFlavor): Any = when (flavor) {
                DataFlavor.stringFlavor -> text
                DataFlavor.imageFlavor -> BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB)
                else -> html
            }
        })
    }

    @Test
    fun aTableCopiedFromAWebPageKeepsItsFormatting() {
        val html = "<meta charset='utf-8'><table><thead><tr><th style=\"text-align: right\">A</th><th>B</th></tr></thead>" +
            "<tbody><tr><td style=\"text-align: right\"><b>1</b></td><td><a href=\"https://example.com/\">x</a></td></tr></tbody></table>"
        val content = requireNotNull(clip("A\tB\n1\tx", html))
        assertEquals("|={>} A |= B |\n| *1* | [x](https://example.com/) |", content.convert(parent, "images"))
        // Without a table the cells are all that the clipboard says about the columns.
        assertTrue(clip("A\tB\n1\tx", "<span>A B 1 x</span>") is TransferContent.Cells)
        val large = "<table><tr><td>" + "x".repeat(TransferContent.LIMIT) + "</td></tr></table>"
        assertTrue(clip("A\tB\n1\tx", large) is TransferContent.Cells)
    }

    @Test
    fun aSpreadsheetCopyGetsAHeaderRowWithoutAnImage() {
        val table = "<table><tr><td></td><td>A</td></tr><tr><td></td><td>1</td></tr></table>"
        val sheets = listOf(
            "<meta charset='utf-8'><google-sheets-html-origin><style type=\"text/css\">td {border: 1px}</style>$table",
            "<html xmlns:x=\"urn:schemas-microsoft-com:office:excel\"><head></head><body>$table</body></html>",
            "<html><head><meta name=ProgId content=Excel.Sheet></head><body>$table</body></html>",
        )
        for (html in sheets) {
            assertEquals(html, "|=  |= A |\n|  | 1 |", clip("\tA\n\t1", html)?.convert(parent, "images"))
            assertEquals(html, "|= A |= B |\n| 1 | 2 |", clip("A\tB\n1\t2", html)?.convert(parent, "images"))
        }
        assertTrue(clip("\tA\n\t1", table) is TransferContent.Html)
        assertTrue(clip("A\tB\n1\t2", table, image = true) is TransferContent.Cells)
    }

    /** The JDK offers both flavors on Windows, and the fragment has nothing of the head around it. */
    @Test
    fun aSpreadsheetMarkOutsideTheFragmentCounts() {
        fun clip(all: String, fragment: String): TransferContent? {
            val flavors = arrayOf(DataFlavor.fragmentHtmlFlavor, DataFlavor.allHtmlFlavor, DataFlavor.stringFlavor)
            return TransferContent.read(object : Transferable {
                override fun getTransferDataFlavors() = flavors
                override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in flavors
                override fun getTransferData(flavor: DataFlavor): Any = when (flavor) {
                    DataFlavor.stringFlavor -> "A\tB\n1\t2"
                    DataFlavor.allHtmlFlavor -> all
                    else -> fragment
                }
            })
        }
        val table = "<table><tr><td>A</td><td>B</td></tr><tr><td><b>1</b></td><td>2</td></tr></table>"
        for (head in listOf(
            "<html xmlns:x=\"urn:schemas-microsoft-com:office:excel\"><head></head>",
            "<html><head><meta name=ProgId content=Excel.Sheet></head>",
        )) {
            assertEquals(head, "|= A |= B |\n| 1 | 2 |", clip("$head<body>$table</body></html>", table)?.convert(parent, "i"))
        }
        for (body in listOf("<google-sheets-html-origin><!--StartFragment-->$table<!--EndFragment--></google-sheets-html-origin>", "<google-sheets-html-origin>$table")) {
            assertTrue(body, clip("<html><body>$body</body></html>", table) is TransferContent.Cells)
        }
        for (body in listOf(
            "<google-sheets-html-origin>x</google-sheets-html-origin>$table", "$table<google-sheets-html-origin>x",
            "<!--<google-sheets-html-origin>-->$table", "<google-sheets-html-originator>$table</google-sheets-html-originator>",
        )) {
            assertTrue(body, clip("<html><body>$body</body></html>", table) is TransferContent.Html)
        }
        // A fragment that the page spells in another way has no place in it.
        assertTrue(clip("<html><body>$table<google-sheets-html-origin>x</body></html>", "$table\n") is TransferContent.Html)
        val marks = "<p>urn:schemas-microsoft-com:office:excel Excel.Sheet</p><a href=\"/Excel.Sheet\">x</a>"
        val about = "<td title=\"Excel.Sheet\">1</td><td>urn:schemas-microsoft-com:office:excel</td>"
        for ((all, part) in listOf("<html><body>$marks$table</body></html>" to table, "" to "$marks<table><tr>$about</tr></table>")) {
            assertTrue(all, clip(all, part) is TransferContent.Html)
        }
        // The page around a web table stays out of the text.
        val web = clip("<html><body><p>around</p>$table</body></html>", table)
        assertEquals("| A | B |\n| *1* | 2 |", web?.convert(parent, "i"))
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
