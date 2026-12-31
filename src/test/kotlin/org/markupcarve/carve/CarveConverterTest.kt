package org.markupcarve.carve

import org.graalvm.polyglot.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Verifies the bundled carve.iife.js renders correctly on GraalJS - the same
 * path the preview and HTML export use. No external dependency required.
 */
class CarveConverterTest {

    @Test
    fun testDisposedRuntimeCannotCreateEngine() {
        val runtime = CarveJsRuntime()
        runtime.dispose()
        assertThrows(IllegalStateException::class.java) { runtime.engine }
    }

    @Test
    fun testConsecutivePreviewRendersShareEngine() {
        val carve = "# Preview\n\nA short paragraph."
        val engine = CarveConverter.sharedEngineForTest()
        val firstStart = System.nanoTime()
        val first = CarveConverter.toHtml(carve, sourceLine = true)
        val secondStart = System.nanoTime()
        val second = CarveConverter.toHtml(carve, sourceLine = true)
        val done = System.nanoTime()

        assertEquals(first, second)
        assertTrue(first.contains("<h1"))
        assertSame(engine, CarveConverter.sharedEngineForTest())
        System.err.println("Preview render timing: first=${(secondStart - firstStart) / 1_000_000} ms, second=${(done - secondStart) / 1_000_000} ms")
    }

    @Test
    fun testConcurrentPreviewRenders() {
        val document = "# Preview\n\nA short paragraph."
        val expected = CarveConverter.toHtml(document, sourceLine = true)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val renders = (1..4).map {
                pool.submit<String> {
                    start.await()
                    CarveConverter.toHtml(document, sourceLine = true)
                }
            }
            start.countDown()
            renders.forEach { assertEquals(expected, it.get(30, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun testBasicConversion() {
        val html = CarveConverter.toHtml("# Hello World\n\nThis is *bold* and /italic/.")
        assertTrue("Should contain h1: $html", html.contains("<h1>"))
        assertTrue("Should contain strong: $html", html.contains("<strong>bold</strong>"))
        assertTrue("Should contain em: $html", html.contains("<em>italic</em>"))
    }

    @Test
    fun testParagraphInterruption() {
        // Per the Carve spec (grammar PART 9 section 10), a list marker does NOT
        // interrupt an open paragraph - a bullet needs a blank line before it; an
        // indented bullet right after a prose line folds in as lazy continuation.
        // A blank line is what actually opens the list.
        val foldedIn = CarveConverter.toHtml("intro\n- item")
        assertTrue("Bullet should fold into paragraph (no interrupt): $foldedIn", foldedIn.contains("<p>"))
        assertTrue("No list when bullet folds in: $foldedIn", !foldedIn.contains("<ul>"))

        val separated = CarveConverter.toHtml("intro\n\n- item")
        assertTrue("Paragraph should close before list: $separated", separated.contains("<p>intro</p>"))
        assertTrue("List should render after blank line: $separated", separated.contains("<li>item</li>"))
    }

    @Test
    fun testTableConversion() {
        val carve = """
            | Header 1 | Header 2 |
            |----------|----------|
            | Cell 1   | Cell 2   |
        """.trimIndent()
        val html = CarveConverter.toHtml(carve)
        assertTrue("Should contain table: $html", html.contains("<table"))
        assertTrue("Should contain td: $html", html.contains("<td"))
    }

    @Test
    fun testCodeBlock() {
        val carve = "``` kotlin\nfun main() {}\n```"
        val html = CarveConverter.toHtml(carve)
        assertTrue("Should contain pre: $html", html.contains("<pre"))
        assertTrue("Should contain code: $html", html.contains("<code"))
    }

    @Test
    fun testListTableExtension() {
        // listTable extension: a `::: list-table` div renders as a real <table>.
        val carve = "::: list-table\n- - A\n  - B\n:::"
        val html = CarveConverter.toHtml(carve)
        assertTrue("list-table should render a table: $html", html.contains("<table"))
        assertTrue("list-table cell should render: $html", html.contains("A"))
    }

    @Test
    fun testMathBlockExtension() {
        // mathBlock extension: a ```math fence renders display math markup.
        val carve = "```math\nx^2\n```"
        val html = CarveConverter.toHtml(carve)
        assertTrue("math block should render math markup: $html", html.contains("math"))
    }

    @Test
    fun testImgFenceExtension() {
        // imgFence extension (C2-X-059): an SVG `img` fence renders as a data-URL image.
        val carve = "```img\n<svg width=\"1\" height=\"1\"><rect width=\"1\" height=\"1\"/></svg>\n```"
        val html = CarveConverter.toHtml(carve)
        assertTrue("img fence should render an image: $html", html.contains("<img src=\"data:image/svg+xml,"))
    }

    @Test
    fun testHeadingPermalinksAndReferences() {
        val html = CarveConverter.toHtml("# Intro\n\nSee [Intro][].")
        assertTrue("heading should carry a permalink: $html", html.contains("<a href=\"#Intro\" class=\"permalink\""))
        assertTrue("heading reference should carry its class: $html", html.contains("class=\"heading-ref\""))
    }

    @Test
    fun testDetailsExtension() {
        // details extension: a `::: details "Title"` div renders a disclosure widget.
        val carve = "::: details \"More\"\nhidden\n:::"
        val html = CarveConverter.toHtml(carve)
        assertTrue("details should render <details>: $html", html.contains("<details"))
        assertTrue("details should render <summary>: $html", html.contains("<summary"))
    }

    @Test
    fun testImplicitHeadingReference() {
        // The plugin's cwiki template writes an implicit heading reference, so it
        // must resolve to the local heading id (#id), not render as an
        // off-document wiki page link. Carve 0.2 spells it `[Heading][]`
        // (C2-I-081, C2-I-084); `[[Heading]]` is text in 0.2.
        val html = CarveConverter.toHtml("# Home\n\nSee [Home][].")
        assertTrue("[Heading][] should resolve to local anchor: $html", html.contains("href=\"#Home\""))
        assertTrue("[Heading][] should not be a wiki page link: $html", !html.contains("class=\"wikilink\""))
    }

    @Test
    fun testBlockHeaderOnFence() {
        // #201 block header: ```lang "title" is core (no extension) and renders a title.
        val carve = "```js \"hello.js\"\nconst x = 1\n```"
        val html = CarveConverter.toHtml(carve)
        assertTrue("fence block header should render a title attribute: $html", html.contains("hello.js"))
    }

    @Test
    fun testSourceLineStampsAnchorsForScrollSync() {
        // The preview scrolls in step with the editor by jumping to the nearest preceding
        // data-source-line anchor, so the renderer must actually stamp them when asked.
        val carve = "# One\n\npara\n\n# Two\n"
        val html = CarveConverter.toHtml(carve, sourceLine = true)

        assertTrue("blocks should carry data-source-line: $html", html.contains("data-source-line="))
        assertTrue("first block is line 1: $html", html.contains("data-source-line=\"1\""))
        // The second heading starts on line 5 (1-based), not line 1.
        assertTrue("later blocks carry their own line: $html", html.contains("data-source-line=\"5\""))
    }

    @Test
    fun testSourceLineOffByDefaultKeepsExportClean() {
        // HTML export must not carry preview-only anchors.
        val html = CarveConverter.toHtml("# One\n\npara\n")
        assertTrue("export should have no anchors: $html", !html.contains("data-source-line"))
    }

    private val rawHtmlDocument =
        "```=html\n<script>window.pwned = 1</script>\n```\n\n" +
            "An image `<img src=x onerror=\"window.pwned = 2\">`{=html} inline.\n"

    @Test
    fun testRawHtmlPassesThroughByDefault() {
        // HTML export keeps the author's raw HTML.
        val html = CarveConverter.toHtml(rawHtmlDocument)
        assertTrue("raw block should pass through: $html", html.contains("<script>window.pwned = 1</script>"))
        assertTrue("raw span should pass through: $html", html.contains("<img src=x onerror="))
    }

    @Test
    fun testRawHtmlIsEscapedWhenDisallowed() {
        val html = CarveConverter.toHtml(rawHtmlDocument, allowRawHtml = false)
        assertTrue("raw block should not reach the page: $html", !html.contains("<script>"))
        assertTrue("raw span should not reach the page: $html", !html.contains("<img"))
        assertTrue("raw block shows as source: $html", html.contains("&lt;script&gt;"))
        assertTrue("raw span shows as source: $html", html.contains("&lt;img"))
    }

    @Test
    fun testTheFormatterRunsOnTheBundledTextEncoder() {
        // GraalJS has no TextEncoder. The formatter asks the bundle's polyfill from 128 characters on, in chunks of 4096.
        val bundle = requireNotNull(CarveJsRuntime().bundleSource)
        Context.newBuilder("js").engine(CarveConverter.sharedEngineForTest()).build().use { context ->
            assertTrue(context.eval("js", "typeof TextEncoder === 'undefined'").asBoolean())
            context.eval(bundle)
            val format = context.eval("js", "carve.format")
            for (length in listOf(126, 127, 128, 4095, 4096, 4097)) {
                for (last in listOf("a", "é", "€", "😀")) {
                    val text = "a".repeat(length - last.length) + last + "\n"
                    assertEquals("$length characters before the newline", text, format.execute(text).asString())
                }
            }
        }
    }
}
