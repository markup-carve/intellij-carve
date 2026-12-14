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
    fun `heading fragment locates explicit and generated ids`() {
        val source = "= Introduction\n\n== Custom title {#chosen}\n\n= Introduction\n"
        assertEquals(0, CarveLocalLink.headingLine(source, "Introduction"))
        assertEquals(2, CarveLocalLink.headingLine(source, "chosen"))
        assertEquals(4, CarveLocalLink.headingLine(source, "Introduction-2"))
        assertNull(CarveLocalLink.headingLine(source, "missing"))
    }
}
