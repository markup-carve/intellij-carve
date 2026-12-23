package org.markupcarve.carve.preview

import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ex.CustomComponentAction
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.markupcarve.carve.settings.CarveSettings
import javax.swing.JPanel
import javax.swing.JSplitPane

class CarveEditorViewTest : BasePlatformTestCase() {
    private val settings = CarveSettings()
    private val editor = JPanel()
    private val preview = JPanel()
    private var saved: String? = null

    private fun createView() = CarveEditorView(
        editor, preview, settings, testRootDisposable, EditorMode.restore(saved),
    ) { saved = it.name }

    private fun CarveEditorView.click(label: String) {
        val (action, event) = actions.filter { it !is Separator }.map { it to TestActionEvent.createTestEvent(it) }
            .single { (action, event) -> action.update(event); event.presentation.text.substringBefore(" (") == label }
        action.actionPerformed(event)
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

    fun testReloadUpdatesAnOpenView() {
        val view = createView()
        settings.loadState(CarveSettings.State(verticalSplit = true, previewZoom = 130))
        assertEquals(JSplitPane.VERTICAL_SPLIT, view.components.filterIsInstance<JSplitPane>().single().orientation)
        view.click("130%")
        assertEquals(100, settings.previewZoom)
    }

    fun testZoomPersistsAndResets() {
        val view = createView()
        view.click("Zoom in")
        assertEquals(110, CarveSettings().apply { loadState(settings.getState().copy()) }.previewZoom)
        view.click("Zoom out")
        view.click("Zoom out")
        assertEquals(90, settings.previewZoom)
        view.click("90%")
        assertEquals(100, settings.previewZoom)
        settings.previewZoom = 300
        view.click("Zoom in")
        assertEquals(300, settings.previewZoom)
        settings.previewZoom = 50
        view.click("Zoom out")
        assertEquals(50, settings.previewZoom)
    }

    fun testResetButtonKeepsItsAccessibleName() {
        val reset = createView().actions.filterIsInstance<CustomComponentAction>().single()
        val button = reset.createCustomComponent(Presentation("130%"), "test")
        assertEquals("Reset zoom", button.accessibleContext.accessibleName)
    }

    fun testModeSwitchKeepsTheUserDivider() {
        val view = createView()
        val split = view.components.filterIsInstance<JSplitPane>().single()
        view.setSize(603, 300)
        view.doLayout()
        split.doLayout()
        split.dividerLocation = 150
        view.click("Editor and preview")
        assertEquals(150, split.dividerLocation)
        view.click("Editor only")
        view.click("Editor and preview")
        split.doLayout()
        assertEquals(150, split.dividerLocation)
    }

    fun testRestoredDividerRespectsPaneMinimums() {
        val view = createView()
        val split = view.components.filterIsInstance<JSplitPane>().single()
        view.setSize(603, 300)
        view.doLayout()
        split.doLayout()
        split.dividerLocation = 150
        view.click("Editor only")
        editor.minimumSize = java.awt.Dimension(250, 0)
        view.setSize(403, 300)
        view.doLayout()
        view.click("Editor and preview")
        assertTrue(split.dividerLocation >= 250)
        view.click("Editor only")
        view.setSize(203, 300)
        view.doLayout()
        view.click("Editor and preview")
        assertTrue(split.dividerLocation < 200)
    }

    fun testRevealSourceLeavesPreviewOnly() {
        saved = EditorMode.PREVIEW.name
        val view = createView()
        assertFalse(editor.isVisible)
        view.revealSource()
        assertEquals(EditorMode.BOTH, view.mode)
        assertTrue(editor.isVisible && preview.isVisible)
        view.revealSource()
        assertEquals(EditorMode.BOTH, view.mode)
    }
}
