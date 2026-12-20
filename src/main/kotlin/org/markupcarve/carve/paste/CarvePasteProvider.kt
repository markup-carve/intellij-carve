package org.markupcarve.carve.paste

import com.intellij.codeInsight.hint.HintManager
import com.intellij.ide.PasteProvider
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.EDT
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.editor.FileDropEvent
import com.intellij.openapi.editor.FileDropHandler
import com.intellij.openapi.editor.actions.PasteAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.markupcarve.carve.CarveFileType
import org.markupcarve.carve.highlight.CarveMarkerScanner
import org.markupcarve.carve.settings.CarveSettings
import java.io.IOException
import java.nio.file.Path

class CarvePasteProvider : PasteProvider {
    // PasteHandler calls enabled and perform consecutively. A clipboard Reader may only be read once.
    private var pending: Pair<DataContext, TransferContent>? = null

    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun isPastePossible(dataContext: DataContext) =
        CommonDataKeys.EDITOR.getData(dataContext)?.let { TransferTarget.find(it) } != null

    override fun isPasteEnabled(dataContext: DataContext): Boolean {
        if (!isPastePossible(dataContext)) return false
        val data = PasteAction.TRANSFERABLE_PROVIDER.getData(dataContext)?.produce() ?: return false
        val content = TransferContent.read(data) ?: return false
        pending = dataContext to content
        ApplicationManager.getApplication().invokeLater {
            if (pending?.first === dataContext) pending = null
        }
        return true
    }

    override fun performPaste(dataContext: DataContext) {
        val content = pending?.takeIf { it.first === dataContext }?.second ?: return
        pending = null
        val editor = CommonDataKeys.EDITOR.getData(dataContext) ?: return
        TransferTarget.find(editor)?.insert(content)
    }
}

class CarveImageDropHandler : FileDropHandler {
    override suspend fun handleDrop(e: FileDropEvent): Boolean = withContext(Dispatchers.EDT) {
        val editor = e.editor ?: return@withContext false
        val target = TransferTarget.find(editor) ?: return@withContext false
        val content = when (e.files.size) {
            0 -> TransferContent.read(e.transferable) as? TransferContent.Picture
            1 -> TransferContent.imageFile(e.files.single())
            else -> null
        } ?: return@withContext false
        if (!EditorModificationUtil.requestWriting(editor)) return@withContext false
        target.insert(content)
        true
    }
}

private class TransferTarget(val editor: Editor, val project: Project, val parent: Path) {
    private val document = editor.document

    fun insert(content: TransferContent) {
        val caret = editor.caretModel.primaryCaret
        val start = caret.selectionStart
        val plain = content.plain
        if (plain.isNotEmpty()) {
            replace(start, caret.selectionEnd, plain, "Paste Text")
        }
        val end = if (plain.isEmpty()) caret.selectionEnd else start + plain.length
        val stamp = document.modificationStamp
        val folder = CarveSettings.getInstance(project).imageFolder
        val app = ApplicationManager.getApplication()
        app.executeOnPooledThread {
            val result = try {
                content.convert(parent, folder)
            } catch (_: IOException) {
                null
            }
            if (result != null && (content is TransferContent.Picture || content is TransferContent.PictureFile)) {
                LocalFileSystem.getInstance().refreshAndFindFileByNioFile(parent.resolve(result.removePrefix("![](").removeSuffix(")")))
            }
            app.invokeLater {
                if (project.isDisposed || editor.isDisposed || !document.isWritable) return@invokeLater
                if (stamp != document.modificationStamp) return@invokeLater
                if (result == null) {
                    HintManager.getInstance().showErrorHint(editor, "Could not import clipboard content or image")
                } else if (result != plain) {
                    replace(start, end, result, "Convert to Carve")
                }
            }
        }
    }

    private fun replace(start: Int, end: Int, text: String, name: String) {
        WriteCommandAction.writeCommandAction(project).withName(name).run<RuntimeException> {
            val caret = editor.caretModel.primaryCaret
            val follows = caret.selectionStart == start && caret.selectionEnd == end ||
                !caret.hasSelection() && caret.offset == end
            document.replaceString(start, end, text)
            if (follows) {
                caret.removeSelection()
                caret.moveToOffset(start + text.length)
            }
        }
    }

    companion object {
        fun find(editor: Editor): TransferTarget? {
            val project = editor.project ?: return null
            if (editor.isDisposed || editor.isViewer || editor.caretModel.caretCount != 1) return null
            val document = editor.document
            val file = FileDocumentManager.getInstance().getFile(document) ?: return null
            if (file.fileType != CarveFileType || !file.isInLocalFileSystem || !document.isWritable) return null
            if (CarveMarkerScanner.inFence(document.text, editor.caretModel.offset)) return null
            return TransferTarget(editor, project, file.toNioPath().parent ?: return null)
        }
    }
}
