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
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.editor.actions.PasteAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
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
    private class Paste(val context: DataContext, val target: TransferTarget, val content: TransferContent)

    private var pending: Paste? = null

    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun isPastePossible(dataContext: DataContext) =
        CommonDataKeys.EDITOR.getData(dataContext)?.let { TransferTarget.find(it) } != null

    override fun isPasteEnabled(dataContext: DataContext): Boolean {
        val editor = CommonDataKeys.EDITOR.getData(dataContext) ?: return false
        val target = TransferTarget.find(editor) ?: return false
        val data = PasteAction.TRANSFERABLE_PROVIDER.getData(dataContext)?.produce() ?: return false
        val content = TransferContent.read(data) ?: return false
        if (CarveMarkerScanner.inFence(editor.document.text, editor.caretModel.offset)) return false
        pending = Paste(dataContext, target, content)
        ApplicationManager.getApplication().invokeLater {
            if (pending?.context === dataContext) pending = null
        }
        return true
    }

    override fun performPaste(dataContext: DataContext) {
        val paste = pending?.takeIf { it.context === dataContext } ?: return
        pending = null
        paste.target.insert(paste.content, replaceSelection = true)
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
        if (CarveMarkerScanner.inFence(editor.document.text, editor.caretModel.offset)) return@withContext false
        if (!EditorModificationUtil.requestWriting(editor)) return@withContext false
        target.insert(content, replaceSelection = false)
        true
    }
}

private class TransferTarget(val editor: Editor, val project: Project, val parent: Path) {
    private val document = editor.document

    /** A drop inserts at the drop caret; only a clipboard paste replaces the selection. */
    fun insert(content: TransferContent, replaceSelection: Boolean) {
        val caret = editor.caretModel.primaryCaret
        val start = if (replaceSelection) caret.selectionStart else caret.offset
        val selectionEnd = if (replaceSelection) caret.selectionEnd else caret.offset
        val before = document.charsSequence.getOrNull(start - 1)
        val after = document.charsSequence.getOrNull(selectionEnd)
        val plain = content.plain
        if (plain.isNotEmpty()) {
            replace(start, selectionEnd, plain, "Paste Text")
        }
        val end = if (plain.isEmpty()) selectionEnd else start + plain.length
        val marker = document.createRangeMarker(start, end)
        val original = document.getText(TextRange(start, end))
        val folder = CarveSettings.getInstance(project).imageFolder
        val app = ApplicationManager.getApplication()
        app.executeOnPooledThread {
            val result = try {
                content.convert(parent, folder)
                    ?.let { if (content is TransferContent.Html) content.join(it, before, after) else it }
            } catch (_: IOException) {
                null
            }
            if (content.isImage && result != null) {
                val relative = result.removePrefix("![](").removeSuffix(")")
                LocalFileSystem.getInstance().refreshAndFindFileByNioFile(parent.resolve(relative))
            }
            app.invokeLater {
                try {
                    if (!project.isDisposed && !editor.isDisposed) finish(marker, original, content, result)
                } finally {
                    marker.dispose()
                }
            }
        }
    }

    private fun finish(marker: RangeMarker, original: String, content: TransferContent, result: String?) {
        if (result == null) {
            HintManager.getInstance().showErrorHint(editor, "Could not import clipboard content or image")
            return
        }
        val range = if (marker.isValid) TextRange(marker.startOffset, marker.endOffset) else null
        if (range == null || !document.isWritable || document.getText(range) != original) {
            if (content.isImage) {
                HintManager.getInstance().showErrorHint(editor, "Image insertion canceled. Saved link: $result")
            }
            return
        }
        val text = when {
            content is TransferContent.Cells -> block(range, result, content.plain, 1)
            content is TransferContent.Html && content.block -> block(range, result, content.plain, 2)
            else -> result
        }
        if (text != content.plain) replace(range.startOffset, range.endOffset, text, "Convert to Carve")
    }

    /** Puts [lines] line breaks between the converted block and any neighboring text. */
    private fun block(range: TextRange, body: String, plain: String, lines: Int): String {
        val chars = document.charsSequence
        var before = 0
        while (before < lines && range.startOffset - before > 0 && chars[range.startOffset - before - 1] == '\n') before++
        val leading = if (range.startOffset - before == 0) "" else "\n".repeat(lines - before)
        var after = 0
        while (after < lines && range.endOffset + after < chars.length && chars[range.endOffset + after] == '\n') after++
        // A trailing newline in the pasted text lies inside the replaced range and must be restored.
        val restored = if (plain.endsWith('\n')) 1 else 0
        val trailing = if (range.endOffset == chars.length) "\n".repeat(restored)
        else "\n".repeat(maxOf(lines - after, restored))
        return leading + body + trailing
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
            return TransferTarget(editor, project, file.toNioPath().parent ?: return null)
        }
    }
}
