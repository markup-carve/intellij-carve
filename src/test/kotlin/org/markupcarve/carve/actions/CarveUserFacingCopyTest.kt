package org.markupcarve.carve.actions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarveUserFacingCopyTest {
    private fun resource(path: String): String =
        requireNotNull(javaClass.classLoader.getResource(path)).readText()

    @Test
    fun headingTemplatesUseCanonicalMarkers() {
        val templates = resource("liveTemplates/Carve.xml")
        for (level in 1..6) {
            assertTrue(templates.contains("name=\"ch$level\" value=\"${"=".repeat(level)} "))
            assertFalse(templates.contains("name=\"ch$level\" value=\"${"#".repeat(level)} "))
        }
    }

    @Test
    fun bundledHoverShowsCurrentSyntax() {
        val server = resource("lsp/server.js")
        assertTrue(server.contains("`=` through `======` create section headings."))
        assertFalse(server.contains("`#` through `######` create section headings."))
        for (example in listOf("{_underlined_}", "{~removed~}", "{=marked=}")) {
            assertTrue(server.contains(example))
        }
    }

    @Test
    fun importActionHasSharedLabel() {
        val plugin = resource("META-INF/plugin.xml")
        assertTrue(plugin.contains("id=\"Carve.ImportAsCarve\""))
        assertTrue(plugin.contains("text=\"Import as Carve\""))
    }
}
