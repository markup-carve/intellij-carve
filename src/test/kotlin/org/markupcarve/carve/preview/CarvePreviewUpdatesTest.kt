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
    fun `a change is kept for the renders that run`() {
        val older = updates.start()
        updates.changed(listOf(chapter))
        val newer = updates.start()
        assertEquals(setOf(chapter), updates.finish(older))
        assertEquals("it started after the change, so it has read the new file", emptySet<Path>(), updates.finish(newer))
        val last = updates.start()
        updates.changed(listOf(chapter))
        assertEquals(setOf(chapter), updates.finish(last))
    }

    @Test
    fun `a change while no render runs is not kept`() {
        assertFalse(updates.running)
        updates.changed(listOf(chapter))
        val older = updates.start()
        val newer = updates.start()
        assertTrue(updates.running)
        assertEquals(emptySet<Path>(), updates.finish(newer))
        assertTrue(updates.show(newer, pageReady = true))
        updates.finish(older)
        assertFalse(updates.show(older, pageReady = true))
        assertFalse(updates.running)
    }

    @Test
    fun `a render that the page rejects runs no longer`() {
        val render = updates.start()
        updates.finish(render)
        assertFalse(updates.show(render, pageReady = false))
        assertFalse(updates.running)
        updates.changed(listOf(chapter))
        assertEquals(emptySet<Path>(), updates.finish(render))
    }

    @Test
    fun `the render that loads the page counts as shown`() {
        val shell = updates.start()
        updates.loaded(shell)
        assertFalse(updates.show(shell, pageReady = true))
    }

    private val panel = File("src/main/kotlin/org/markupcarve/carve/preview/CarvePreviewPanel.kt").readText()

    private fun body(function: String) = panel.substringAfter("private fun $function() {").substringBefore("\n    }\n")

    @Test
    fun `the panel looks for changed includes behind every render it shows`() {
        assertTrue(panel.substringAfter("override fun after(").substringBefore("/** Last line").contains("updates.changed("))
        for (function in listOf("loadPreviewShell", "updatePreview")) {
            val body = body(function)
            val start = body.indexOf("updates.start()")
            assertTrue(function, start in 0 until body.indexOf("readDocumentText()"))
            val finish = body.indexOf("invokeLater {\n                val changed = updates.finish(render)")
            assertTrue("$function ends the render before anything can reject it", finish > start)
            assertTrue(function, body.indexOf("includeDependencies = rendered.dependencies") > finish)
            assertTrue(function, body.indexOf("updateIfIncluded(changed)") > finish)
            assertTrue("$function ends a render that fails", body.contains("renderInPool(render)"))
        }
    }

    /** Resolving a path reads the disk, and a checkout can change thousands. */
    @Test
    fun `the panel resolves changed paths off the EDT and only for a document with includes`() {
        assertEquals(1, Regex("dependsOn").findAll(panel).count())
        val check = panel.substringAfter("private fun updateIfIncluded(").substringBefore("\n    }\n")
        val steps = listOf("if (watched.isEmpty() || paths.isEmpty()) return", "executeOnPooledThread", "dependsOn", "invokeLater").map(check::indexOf)
        assertEquals(check, steps.sorted(), steps)
        assertFalse(check, -1 in steps)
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
