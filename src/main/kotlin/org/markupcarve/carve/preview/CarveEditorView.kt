package org.markupcarve.carve.preview

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ex.CustomComponentAction
import com.intellij.openapi.actionSystem.impl.ActionButtonWithText
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import org.markupcarve.carve.settings.CarveSettings
import java.awt.BorderLayout
import java.awt.event.KeyEvent
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JSplitPane
import javax.swing.KeyStroke

internal enum class EditorMode(val label: String, val icon: Icon) {
    EDITOR("Editor only", AllIcons.General.LayoutEditorOnly),
    BOTH("Editor and preview", AllIcons.General.LayoutEditorPreview),
    PREVIEW("Preview only", AllIcons.General.LayoutPreviewOnly);

    companion object {
        fun restore(value: String?) = entries.firstOrNull { it.name == value } ?: BOTH
    }
}

internal class CarveEditorView(
    editor: JComponent,
    preview: JComponent,
    private val settings: CarveSettings,
    private val parentDisposable: Disposable,
    initial: EditorMode,
    private val remember: (EditorMode) -> Unit,
) : JPanel(BorderLayout()) {
    private val split = JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editor, preview).apply {
        resizeWeight = 0.5
    }
    private var dividerProportion = 0.5
    var mode = initial
        private set
    val actions: List<AnAction> = EditorMode.entries.map(::ModeAction) + Separator.getInstance() + listOf(
        ZoomAction("Zoom out", AllIcons.General.ZoomOut, KeyEvent.VK_MINUS) { settings.previewZoom -= 10 },
        ResetZoomAction(),
        ZoomAction("Zoom in", AllIcons.General.ZoomIn, KeyEvent.VK_EQUALS) { settings.previewZoom += 10 },
    )
    private val toolbar = ActionManager.getInstance().createActionToolbar("CarveEditorView", DefaultActionGroup(actions), true)

    /** Navigation to a source position needs the editor pane; preview-only switches to both panes. */
    fun revealSource() {
        if (mode == EditorMode.PREVIEW) select(EditorMode.BOTH)
    }

    init {
        toolbar.targetComponent = this
        toolbar.component.border = JBUI.Borders.customLineBottom(JBColor.border())
        add(toolbar.component, BorderLayout.NORTH)
        add(split, BorderLayout.CENTER)
        settings.observeView(parentDisposable, ::refresh)
        refresh()
        updateLayoutMode()
    }

    private fun select(choice: EditorMode) {
        if (mode == choice) return
        if (mode == EditorMode.BOTH) saveDivider()
        mode = choice
        updateLayoutMode()
        remember(choice)
        toolbar.updateActionsAsync()
    }

    private inner class ModeAction(private val choice: EditorMode) : DumbAwareToggleAction(choice.label, null, choice.icon) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent) = mode == choice
        override fun setSelected(e: AnActionEvent, state: Boolean) = select(choice)
    }

    private open inner class ZoomAction(label: String, icon: Icon?, key: Int, private val change: () -> Unit) :
        DumbAwareAction(label, null, icon) {
        init {
            // On the button itself, the shortcut of the reset would underline a digit of the percentage.
            DumbAwareAction.create { change() }.registerCustomShortcutSet(
                CustomShortcutSet(KeyStroke.getKeyStroke(key, KeyEvent.CTRL_DOWN_MASK or KeyEvent.ALT_DOWN_MASK)),
                this@CarveEditorView, parentDisposable,
            )
            val hint = "$label (Ctrl+Alt+${KeyEvent.getKeyText(key)})"
            templatePresentation.setText(hint, false)
            // A button with text takes its tooltip from the description.
            if (icon == null) templatePresentation.description = hint
        }

        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) = change()
    }

    /** Shows the current zoom, and tells a screen reader what the button does. */
    private inner class ResetZoomAction : ZoomAction("Reset zoom", null, KeyEvent.VK_0, { settings.previewZoom = 100 }), CustomComponentAction {
        override fun update(e: AnActionEvent) = e.presentation.setText("${settings.previewZoom}%", false)

        override fun createCustomComponent(presentation: Presentation, place: String): JComponent =
            ActionButtonWithText(this, presentation, place, ActionToolbar.DEFAULT_MINIMUM_BUTTON_SIZE).apply {
                accessibleContext.accessibleName = "Reset zoom"
            }
    }

    private fun refresh() {
        toolbar.updateActionsAsync()
        val orientation = if (settings.verticalSplit) JSplitPane.VERTICAL_SPLIT else JSplitPane.HORIZONTAL_SPLIT
        if (split.orientation != orientation) {
            split.orientation = orientation
            dividerProportion = 0.5
            split.resetToPreferredSizes()
        }
    }

    private fun saveDivider() {
        val extent = (if (split.orientation == JSplitPane.HORIZONTAL_SPLIT) split.width else split.height) - split.dividerSize
        if (extent > 0) dividerProportion = (split.dividerLocation.toDouble() / extent).coerceIn(0.05, 0.95)
    }

    // Proportional setDividerLocation ignores pane minimums, so clamp to the legal range when one exists.
    private fun restoreDivider() {
        val extent = (if (split.orientation == JSplitPane.HORIZONTAL_SPLIT) split.width else split.height) - split.dividerSize
        if (extent <= 0) return split.setDividerLocation(dividerProportion)
        val wanted = (extent * dividerProportion).toInt()
        val horizontal = split.orientation == JSplitPane.HORIZONTAL_SPLIT
        fun minimum(pane: java.awt.Component) = pane.minimumSize.let { if (horizontal) it.width else it.height }
        val fits = minimum(split.leftComponent) + minimum(split.rightComponent) <= extent
        split.dividerLocation = if (fits) wanted.coerceIn(split.minimumDividerLocation, split.maximumDividerLocation) else wanted
    }

    private fun updateLayoutMode() {
        split.leftComponent.isVisible = mode != EditorMode.PREVIEW
        split.rightComponent.isVisible = mode != EditorMode.EDITOR
        split.dividerSize = if (mode == EditorMode.BOTH) 3 else 0
        split.resetToPreferredSizes()
        split.revalidate()
        if (mode == EditorMode.BOTH) restoreDivider()
        split.repaint()
    }
}
