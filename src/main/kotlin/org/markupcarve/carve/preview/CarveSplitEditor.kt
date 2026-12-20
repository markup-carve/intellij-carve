package org.markupcarve.carve.preview

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.NavigatableFileEditor
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.pom.Navigatable
import java.beans.PropertyChangeListener
import javax.swing.JComponent
import org.markupcarve.carve.settings.CarveSettings

class CarveSplitEditor(
    project: Project,
    file: VirtualFile,
    private val textEditor: TextEditor,
    private val previewEditor: FileEditor,
) : NavigatableFileEditor {

    override fun canNavigateTo(navigatable: Navigatable) = textEditor.canNavigateTo(navigatable)

    override fun navigateTo(navigatable: Navigatable) {
        view.revealSource()
        textEditor.navigateTo(navigatable)
    }

    private val workspace = PropertiesComponent.getInstance(project)
    private val view = CarveEditorView(
        textEditor.component,
        previewEditor.component,
        CarveSettings.getInstance(project),
        this,
        EditorMode.restore(workspace.getValue("carve.layout.${file.url}")),
    ) { mode -> workspace.setValue("carve.layout.${file.url}", mode.name, EditorMode.BOTH.name) }

    private val userData = UserDataHolderBase()

    init {
        Disposer.register(this, textEditor)
        Disposer.register(this, previewEditor)
    }

    override fun getComponent(): JComponent = view

    override fun getPreferredFocusedComponent(): JComponent? =
        if (view.mode == EditorMode.PREVIEW) previewEditor.preferredFocusedComponent
        else textEditor.preferredFocusedComponent

    override fun getName(): String = "Carve Editor"

    override fun setState(state: FileEditorState) {
        textEditor.setState(state)
    }

    override fun isModified(): Boolean = textEditor.isModified

    override fun isValid(): Boolean = textEditor.isValid

    override fun addPropertyChangeListener(listener: PropertyChangeListener) {
        textEditor.addPropertyChangeListener(listener)
    }

    override fun removePropertyChangeListener(listener: PropertyChangeListener) {
        textEditor.removePropertyChangeListener(listener)
    }

    override fun dispose() {}

    override fun getFile(): VirtualFile? = textEditor.file

    override fun <T : Any?> getUserData(key: Key<T>): T? = userData.getUserData(key)

    override fun <T : Any?> putUserData(key: Key<T>, value: T?) = userData.putUserData(key, value)

    fun getTextEditor(): TextEditor = textEditor
}
