package org.markupcarve.carve.wordcount

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.SelectionEvent
import com.intellij.openapi.editor.event.SelectionListener
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import org.markupcarve.carve.CarveFileType
import java.awt.event.MouseEvent
import java.util.concurrent.atomic.AtomicLong

class CarveWordCountWidgetFactory : StatusBarWidgetFactory {
    override fun getId(): String = "CarveWordCount"
    override fun getDisplayName(): String = "Carve word count"
    override fun isAvailable(project: Project): Boolean = true
    override fun createWidget(project: Project): StatusBarWidget = CarveWordCountWidget(project)
    override fun disposeWidget(widget: StatusBarWidget) = widget.dispose()
    override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true
}

private class CarveWordCountWidget(private val project: Project) : StatusBarWidget, StatusBarWidget.TextPresentation {
    private var statusBar: StatusBar? = null
    private var current = CarveTextCount(0, 0)
    private var selected = false
    private var active = false
    private val generation = AtomicLong()

    override fun ID(): String = "CarveWordCount"
    override fun install(statusBar: StatusBar) {
        this.statusBar = statusBar
        val events = EditorFactory.getInstance().eventMulticaster
        events.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) = refresh()
        }, this)
        events.addSelectionListener(object : SelectionListener {
            override fun selectionChanged(event: SelectionEvent) = refresh()
        }, this)
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun selectionChanged(event: FileEditorManagerEvent) = refresh()
        })
        refresh()
    }

    private fun refresh() {
        val editor = FileEditorManager.getInstance(project).selectedTextEditor
        val file = FileEditorManager.getInstance(project).selectedFiles.firstOrNull()
        val revision = generation.incrementAndGet()
        if (editor == null || !CarveFileType.matches(file?.extension)) {
            active = false
            selected = false
            current = CarveTextCount(0, 0)
            statusBar?.updateWidget(ID())
            return
        }
        active = true
        val selection = editor.selectionModel.selectedText
        selected = selection != null
        val source = selection ?: editor.document.text
        ApplicationManager.getApplication().executeOnPooledThread {
            val result = CarveTextCounter.count(source)
            ApplicationManager.getApplication().invokeLater {
                if (revision == generation.get() && !project.isDisposed) {
                    current = result
                    statusBar?.updateWidget(ID())
                }
            }
        }
    }

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this
    override fun getText(): String = if (!active) "" else if (selected) "${current.words} words selected" else "${current.words} words"
    override fun getTooltipText(): String = "${current.words} words, ${current.characters} characters; about ${current.readingMinutes} min read"
    override fun getAlignment(): Float = 0.5f
    override fun getClickConsumer(): com.intellij.util.Consumer<MouseEvent>? = null
    override fun dispose() { generation.incrementAndGet(); statusBar = null }
}
