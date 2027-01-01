package org.markupcarve.carve.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    /** The panel needs a browser, which the headless test IDE has not, so this pins its wiring in the source. */
    @Test
    fun `the panel asks before it writes to the page`() {
        val panel = File("src/main/kotlin/org/markupcarve/carve/preview/CarvePreviewPanel.kt").readText()
        val write = panel.indexOf("updateContentHtml(`")
        assertEquals("one place writes the content", write, panel.lastIndexOf("updateContentHtml(`"))
        val check = panel.indexOf("if (!updates.show(render, pageReady)) return@invokeLater")
        assertTrue(check in 0 until write)
        assertTrue(panel.indexOf("updates.start()") in 0 until check)
        val loaded = panel.substringAfter("override fun onLoadEnd").substringBefore("browser.cefBrowser,")
        assertTrue(loaded.contains("if (updates.takeMissed()) updateTheme()"))
    }
}
