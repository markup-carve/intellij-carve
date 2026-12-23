package org.markupcarve.carve.format

import com.intellij.codeInsight.hint.HintManager
import com.intellij.openapi.actionSystem.ActionPromoter
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import org.markupcarve.carve.CarveConverter
import org.markupcarve.carve.CarveFileType
import java.awt.event.KeyEvent

sealed class CarveFormatAction : AnAction(), DumbAware {

    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val editor = e.getData(CommonDataKeys.EDITOR)
        val visible = e.project != null && editor != null &&
            e.getData(CommonDataKeys.VIRTUAL_FILE)?.fileType == CarveFileType
        e.presentation.isVisible = visible
        // Without a selection the shortcut stays with the IDE: Ctrl+B is Go to Declaration.
        val yieldsKey = e.inputEvent is KeyEvent && editor?.selectionModel?.hasSelection(true) != true
        e.presentation.isEnabled = visible && editor?.isViewer == false && !yieldsKey
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        if (!EditorModificationUtil.requestWriting(editor)) return
        format(project, editor)
    }

    protected abstract fun format(project: Project, editor: Editor)

    /** Runs the engine off the EDT, or returns null when the user cancels. The modal progress keeps the text still. */
    protected fun compute(
        project: Project,
        body: CarveInlineFormat.() -> List<CarveInlineFormat.Edit>,
    ): List<CarveInlineFormat.Edit>? {
        var edits: List<CarveInlineFormat.Edit>? = null
        val done = ProgressManager.getInstance().runProcessWithProgressSynchronously(
            { edits = CarveConverter.withFormatCheck { CarveInlineFormat(it).body() }.getOrDefault(emptyList()) }, "Formatting Carve Text", true, project,
        )
        return edits.takeIf { done }
    }

    protected fun refuse(editor: Editor) {
        HintManager.getInstance().showInformationHint(editor, "$templateText cannot be applied here")
    }

    protected fun write(project: Project, body: () -> Unit) {
        WriteCommandAction.writeCommandAction(project).withName(templateText).run<RuntimeException> { body() }
    }
}

sealed class CarveStyleAction(private val style: InlineStyle) : CarveFormatAction() {

    override fun format(project: Project, editor: Editor) {
        val document = editor.document
        val carets = editor.caretModel.allCarets
        val ranges = carets.map { TextRange(it.selectionStart, it.selectionEnd) }
        val text = document.text
        val edits = compute(project) { toggle(text, ranges, style) } ?: return
        if (edits.isEmpty()) return refuse(editor)
        write(project) {
            // Markers keep each selection on its text, so a second press finds the same span.
            val kept = carets.filter { it.hasSelection() }
                .map { it to document.createRangeMarker(it.selectionStart, it.selectionEnd) }
            for (edit in edits.asReversed()) {
                document.replaceString(edit.offset, edit.offset + edit.length, edit.text)
            }
            for ((caret, marker) in kept) {
                if (marker.isValid) caret.setSelection(marker.startOffset, marker.endOffset)
                marker.dispose()
            }
            val lone = ranges.singleOrNull()?.takeIf { it.isEmpty }
            if (lone != null && edits.size == 2 && edits.all { it.offset == lone.startOffset && it.length == 0 }) {
                editor.caretModel.moveToOffset(lone.startOffset + edits.first().text.length)
            }
        }
    }
}

class ToggleBoldAction : CarveStyleAction(InlineStyle.BOLD)
class ToggleItalicAction : CarveStyleAction(InlineStyle.ITALIC)
class ToggleUnderlineAction : CarveStyleAction(InlineStyle.UNDERLINE)
class ToggleStrikeAction : CarveStyleAction(InlineStyle.STRIKE)
class ToggleHighlightAction : CarveStyleAction(InlineStyle.HIGHLIGHT)
class ToggleCodeAction : CarveStyleAction(InlineStyle.CODE)

class InsertLinkAction : CarveFormatAction() {

    override fun format(project: Project, editor: Editor) {
        val caret = editor.caretModel.primaryCaret
        val selection = TextRange(caret.selectionStart, caret.selectionEnd)
        val text = editor.document.text
        val edit = compute(project) { listOfNotNull(link(text, selection)) } ?: return
        val (offset, length, link) = edit.singleOrNull() ?: return refuse(editor)
        write(project) {
            editor.document.replaceString(offset, offset + length, link)
            caret.removeSelection()
            caret.moveToOffset(offset + if (link.startsWith("[]")) 1 else link.length - 1)
        }
    }
}

/** Puts these actions ahead of the platform actions that share Ctrl+B and Ctrl+I. */
class CarveFormatPromoter : ActionPromoter {
    override fun promote(actions: List<AnAction>, context: DataContext): List<AnAction> =
        actions.filterIsInstance<CarveFormatAction>()
}
