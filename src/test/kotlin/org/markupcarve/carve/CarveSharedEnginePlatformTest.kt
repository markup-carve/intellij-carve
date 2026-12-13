package org.markupcarve.carve

import com.intellij.openapi.application.ApplicationManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class CarveSharedEnginePlatformTest : BasePlatformTestCase() {
    fun testApplicationRuntimeIsReusedAcrossRenders() {
        val runtime = ApplicationManager.getApplication().getService(CarveJsRuntime::class.java)
        val source = runtime.bundleSource
        val engine = runtime.engine
        val document = "# Preview\n\nA short paragraph."

        val first = CarveConverter.toHtml(document, sourceLine = true)
        val second = CarveConverter.toHtml(document, sourceLine = true)

        assertEquals(first, second)
        assertTrue(first.contains("<h1"))
        assertSame(engine, CarveConverter.sharedEngineForTest())
        assertSame(source, runtime.bundleSource)
    }
}
