package org.markupcarve.carve.preview

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.markupcarve.carve.settings.CarveSettings
import javax.swing.AbstractButton
import javax.swing.JPanel
import javax.swing.JSplitPane
import javax.swing.JToolBar

class CarveEditorViewTest : BasePlatformTestCase() {
    private val settings = CarveSettings()
    private val editor = JPanel()
    private val preview = JPanel()
    private var saved: String? = null

    private fun createView() = CarveEditorView(
        editor, preview, settings, testRootDisposable, EditorMode.restore(saved),
    ) { saved = it.name }

    private fun CarveEditorView.click(label: String) {
        val toolbar = components.filterIsInstance<JToolBar>().single()
        toolbar.components.filterIsInstance<AbstractButton>().single { it.text == label }.doClick(0)
    }

    fun testModesAndOrientation() {
        saved = "obsolete"
        val view = createView()
        val split = view.components.filterIsInstance<JSplitPane>().single()
        assertEquals(EditorMode.BOTH, view.mode)
        assertEquals(JSplitPane.HORIZONTAL_SPLIT, split.orientation)
        view.click("Editor only")
        assertTrue(editor.isVisible)
        assertFalse(preview.isVisible)
        assertEquals(0, split.dividerSize)
        settings.verticalSplit = true
        view.click("Preview only")
        assertFalse(editor.isVisible)
        assertTrue(preview.isVisible)
        assertEquals(EditorMode.PREVIEW, EditorMode.restore(saved))
        view.click("Editor and preview")
        assertTrue(editor.isVisible && preview.isVisible)
        assertEquals(JSplitPane.VERTICAL_SPLIT, split.orientation)
        assertTrue(split.dividerSize > 0)
    }

    fun testZoomPersistsAndResets() {
        val view = createView()
        view.click("+")
        assertEquals(110, CarveSettings().apply { loadState(settings.getState().copy()) }.previewZoom)
        view.click("−")
        view.click("−")
        assertEquals(90, settings.previewZoom)
        view.click("90%")
        assertEquals(100, settings.previewZoom)
        settings.previewZoom = 300
        view.click("+")
        assertEquals(300, settings.previewZoom)
        settings.previewZoom = 50
        view.click("−")
        assertEquals(50, settings.previewZoom)
    }
}
