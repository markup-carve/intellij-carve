package org.markupcarve.carve

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.markupcarve.carve.settings.CarveRenderer
import org.markupcarve.carve.settings.CarveSettings

/** An export must fail where the preview shows an error fragment. */
class CarveExportFailureTest : BasePlatformTestCase() {

    fun testABrokenPhpRendererFailsTheExportAndShowsInThePreview() {
        val settings = CarveSettings.getInstance(project)
        val before = settings.renderer to settings.phpPath
        settings.renderer = CarveRenderer.CARVE_PHP
        settings.phpPath = "/missing/php"
        try {
            val export = CarveConverter.renderHtml("= Hello", project)
            assertTrue("the export must fail: $export", export.isFailure)
            assertTrue(export.exceptionOrNull()!!.message!!.isNotBlank())

            val preview = CarveConverter.toHtml("= Hello", project)
            assertTrue(preview, preview.contains("<strong>Carve PHP error:</strong>"))
        } finally {
            settings.renderer = before.first
            settings.phpPath = before.second
        }
    }

    fun testAWorkingRenderSucceeds() {
        assertTrue(CarveConverter.renderHtml("= Hello", project).getOrThrow().contains("<h1"))
        assertEquals("# Hello", CarveConverter.toMarkdown("= Hello").getOrThrow().trim())
    }
}
