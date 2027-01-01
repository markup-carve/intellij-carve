package org.markupcarve.carve.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Path

class CarvePreviewUpdatesTest {
    private val updates = CarvePreviewUpdates()

    @Test
    fun `an older render never replaces a newer one`() {
        val older = updates.start()
        val newer = updates.start()
        assertTrue(updates.show(newer, pageReady = true))
        assertFalse(updates.show(older, pageReady = true))
        assertFalse("nothing is lost, so the page needs no further render", updates.takeMissed())
    }

    /** With edits coming faster than renders, each one that is newer than the page is shown. */
    @Test
    fun `a render is shown while a newer one still runs`() {
        val first = updates.start()
        val second = updates.start()
        assertTrue(updates.show(first, pageReady = true))
        assertTrue(updates.show(second, pageReady = true))
    }

    @Test
    fun `updates sent before the page has loaded cost one render after it`() {
        repeat(3) { assertFalse(updates.show(updates.start(), pageReady = false)) }
        assertTrue(updates.takeMissed())
        assertFalse(updates.takeMissed())
        assertTrue(updates.show(updates.start(), pageReady = true))
    }

    private val chapter = Path.of("/book/chapter.crv")

    @Test
    fun `a file that changes during a render makes it stale`() {
        val render = updates.start()
        updates.changed(chapter)
        assertTrue(updates.isStale(render) { it == chapter })
        assertFalse("the render does not use the file", updates.isStale(render) { false })
    }

    @Test
    fun `a render that starts after the change has read the new file`() {
        val older = updates.start()
        updates.changed(chapter)
        val newer = updates.start()
        assertTrue(updates.isStale(older) { true })
        assertFalse(updates.isStale(newer) { true })
        updates.changed(chapter)
        assertTrue(updates.isStale(newer) { true })
    }

    @Test
    fun `a change while no render runs is not kept`() {
        val render = updates.start()
        assertTrue(updates.show(render, pageReady = true))
        updates.changed(chapter)
        assertFalse(updates.isStale(render) { true })
    }

    @Test
    fun `the render that loads the page counts as shown`() {
        val shell = updates.start()
        updates.loaded(shell)
        assertFalse(updates.show(shell, pageReady = true))
        updates.changed(chapter)
        assertFalse(updates.isStale(shell) { true })
    }

    private val panel = File("src/main/kotlin/org/markupcarve/carve/preview/CarvePreviewPanel.kt").readText()

    private fun body(function: String) = panel.substringAfter("private fun $function() {").substringBefore("\n    }\n")

    @Test
    fun `the panel looks for changed includes behind every render it shows`() {
        assertTrue(panel.substringAfter("override fun after(").substringBefore("/** Last line").contains("updates::changed"))
        for (function in listOf("loadPreviewShell", "updatePreview")) {
            val body = body(function)
            val start = body.indexOf("updates.start()")
            assertTrue(function, start in 0 until body.indexOf("readDocumentText()"))
            assertTrue(function, body.indexOf("watchIncludes(render, rendered.dependencies)") > start)
        }
        assertEquals(1, Regex("""\n +includeDependencies = """).findAll(panel).count())
    }

    /** A bare list marker holds the render back, whatever asks for it. */
    @Test
    fun `a replayed update goes through the hold`() {
        for (function in listOf("updateTheme", "loadPreviewShell")) {
            assertTrue(function, body(function).contains("updatePreviewUnlessHeld()"))
            assertFalse(function, body(function).contains("updatePreview()"))
        }
    }

    /** The panel needs a browser, which the headless test IDE has not, so this pins its wiring in the source. */
    @Test
    fun `the panel asks before it writes to the page`() {
        val write = panel.indexOf("updateContentHtml(`")
        assertEquals("one place writes the content", write, panel.lastIndexOf("updateContentHtml(`"))
        val check = panel.indexOf("if (!updates.show(render, pageReady)) return@invokeLater")
        assertTrue(check in 0 until write)
        assertTrue(panel.indexOf("updates.start()") in 0 until check)
        val loaded = panel.substringAfter("override fun onLoadEnd").substringBefore("browser.cefBrowser,")
        assertTrue(loaded.contains("if (updates.takeMissed()) updateTheme()"))
    }
}
