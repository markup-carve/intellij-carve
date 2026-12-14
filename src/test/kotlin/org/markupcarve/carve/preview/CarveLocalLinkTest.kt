package org.markupcarve.carve.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class CarveLocalLinkTest {
    @Test
    fun `relative and file links resolve within canonical root`() {
        val root = Files.createTempDirectory("carve-links")
        val chapters = Files.createDirectory(root.resolve("chapters"))
        val document = Files.createFile(chapters.resolve("index.crv"))
        val target = Files.createFile(root.resolve("other.crv"))
        assertEquals(target, CarveLocalLink.resolve("../other.crv#heading", document, root)?.path)
        assertEquals("heading", CarveLocalLink.resolve("../other.crv#heading", document, root)?.fragment)
        assertEquals(target, CarveLocalLink.resolve(target.toUri().toString(), document, root)?.path)
        assertNull(CarveLocalLink.resolve("../../outside.crv", document, root))
        assertNull(CarveLocalLink.resolve("https://example.com/other.crv", document, root))
        assertNull(CarveLocalLink.resolve("javascript:alert(1)", document, root))
        assertNull(CarveLocalLink.resolve("../missing.crv", document, root))
    }

    @Test
    fun `symlinks cannot escape the root`() {
        val root = Files.createTempDirectory("carve-link-root")
        val outside = Files.createTempFile("carve-link-outside", ".crv")
        val document = Files.createFile(root.resolve("index.crv"))
        val link = root.resolve("escape.crv")
        Files.createSymbolicLink(link, outside)
        assertNull(CarveLocalLink.resolve("escape.crv", document, root))
    }

    @Test
    fun `heading fragment uses rendered ids and lines`() {
        val html = """<section id="Introduction"><h1 data-source-line="1">Introduction</h1></section>
            <pre data-source-line="3"><code># Introduction</code></pre>
            <section id="Introduction-2"><h1 data-source-line="5">Introduction</h1></section>
            <h2 id="chosen" data-source-line="7">Custom</h2>"""
        assertEquals(0, CarveLocalLink.headingLine(html, "Introduction"))
        assertEquals(4, CarveLocalLink.headingLine(html, "Introduction-2"))
        assertEquals(6, CarveLocalLink.headingLine(html, "chosen"))
        assertNull(CarveLocalLink.headingLine(html, "missing"))
    }
}
