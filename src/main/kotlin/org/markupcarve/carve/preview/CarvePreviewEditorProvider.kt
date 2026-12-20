package org.markupcarve.carve.preview

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import org.markupcarve.carve.CarveFileType
import java.beans.PropertyChangeListener
import javax.swing.JComponent

class CarvePreviewEditorProvider : FileEditorProvider, DumbAware {

    // The provider hides the default editor, so accepting a file whose preview
    // cannot be built would take the plain editor with it and leave the file
    // unopenable (#88). The optional descriptor dependency supplies JCEF class
    // access where needed; this check decides whether a browser can be built.
    override fun accept(project: Project, file: VirtualFile): Boolean =
        CarveFileType.matches(file.extension) && CarveJcefSupport.isSupported()

    override fun createEditor(project: Project, file: VirtualFile): FileEditor {
        val textEditor = TextEditorProvider.getInstance().createEditor(project, file) as TextEditor
        return CarveSplitEditor(project, file, textEditor, CarvePreviewFileEditor(project, file, textEditor.editor))
    }

    override fun getEditorTypeId(): String = "carve-preview-editor"

    override fun getPolicy(): FileEditorPolicy = FileEditorPolicy.HIDE_DEFAULT_EDITOR
}

class CarvePreviewFileEditor(
    project: Project,
    private val file: VirtualFile,
    editor: com.intellij.openapi.editor.Editor,
) : FileEditor {

    private val previewPanel = CarvePreviewPanel(project, file, editor)
    private val userData = UserDataHolderBase()

    init {
        // The panel parents its own listeners, so it lives in the Disposer tree and must leave it through Disposer.
        Disposer.register(this, previewPanel)
    }

    override fun getComponent(): JComponent = previewPanel.component

    override fun getPreferredFocusedComponent(): JComponent = previewPanel.focusComponent

    override fun getName(): String = "Carve Preview"

    override fun setState(state: FileEditorState) {}

    override fun isModified(): Boolean = false

    override fun isValid(): Boolean = file.isValid

    override fun addPropertyChangeListener(listener: PropertyChangeListener) {}

    override fun removePropertyChangeListener(listener: PropertyChangeListener) {}

    override fun dispose() {
        Disposer.dispose(previewPanel)
    }

    override fun getFile(): VirtualFile = file

    override fun <T : Any?> getUserData(key: Key<T>): T? = userData.getUserData(key)

    override fun <T : Any?> putUserData(key: Key<T>, value: T?) = userData.putUserData(key, value)
}
