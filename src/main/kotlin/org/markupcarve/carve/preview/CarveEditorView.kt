package org.markupcarve.carve.preview

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.project.DumbAwareAction
import org.markupcarve.carve.settings.CarveSettings
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.KeyEvent
import javax.swing.ButtonGroup
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.JToggleButton
import javax.swing.JToolBar
import javax.swing.KeyStroke

internal enum class EditorMode(val label: String) {
    EDITOR("Editor only"), BOTH("Editor and preview"), PREVIEW("Preview only");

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
    remember: (EditorMode) -> Unit,
) : JPanel(BorderLayout()) {
    private val split = JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editor, preview).apply {
        resizeWeight = 0.5
    }
    private val reset = JButton()
    private var dividerProportion = 0.5
    var mode = initial
        private set
    private val toggles = HashMap<EditorMode, JToggleButton>()

    /** Navigation to a source position needs the editor pane; preview-only switches to both panes. */
    fun revealSource() {
        if (mode == EditorMode.PREVIEW) toggles.getValue(EditorMode.BOTH).doClick(0)
    }

    init {
        val toolbar = JToolBar().apply { isFloatable = false }
        val group = ButtonGroup()
        for (choice in EditorMode.entries) {
            val toggle = JToggleButton(choice.label, choice == initial)
            toggles[choice] = toggle
            group.add(toggle)
            toolbar.add(toggle)
            toggle.addActionListener {
                if (mode == choice) return@addActionListener
                if (mode == EditorMode.BOTH) saveDivider()
                mode = choice
                updateLayoutMode()
                remember(choice)
            }
        }
        toolbar.addSeparator()
        toolbar.add(zoomButton(JButton("−"), "Zoom out", KeyEvent.VK_MINUS) { settings.previewZoom -= 10 })
        toolbar.add(zoomButton(reset, "Reset zoom", KeyEvent.VK_0) { settings.previewZoom = 100 })
        toolbar.add(zoomButton(JButton("+"), "Zoom in", KeyEvent.VK_EQUALS) { settings.previewZoom += 10 })
        add(object : JScrollPane(toolbar) {
            override fun getPreferredSize(): Dimension = super.getPreferredSize().apply {
                if (this@CarveEditorView.width in 1 until width) {
                    height += horizontalScrollBar.preferredSize.height
                }
            }
        }.apply {
            border = null
            verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_NEVER
            horizontalScrollBar.unitIncrement = 24
        }, BorderLayout.NORTH)
        add(split, BorderLayout.CENTER)
        settings.observeView(parentDisposable, ::refresh)
        refresh()
        updateLayoutMode()
    }

    private fun zoomButton(button: JButton, label: String, key: Int, change: () -> Unit): JButton {
        val shortcut = KeyStroke.getKeyStroke(key, KeyEvent.CTRL_DOWN_MASK or KeyEvent.ALT_DOWN_MASK)
        button.toolTipText = "$label (Ctrl+Alt+${KeyEvent.getKeyText(key)})"
        button.accessibleContext.accessibleName = label
        button.addActionListener { change() }
        object : DumbAwareAction(label) {
            override fun actionPerformed(e: AnActionEvent) = change()
        }.registerCustomShortcutSet(CustomShortcutSet(shortcut), this, parentDisposable)
        return button
    }

    private fun refresh() {
        reset.text = "${settings.previewZoom}%"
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
