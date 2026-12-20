package org.markupcarve.carve.paste

import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.awt.datatransfer.StringSelection
import java.nio.file.Files

class CarvePastePlatformTest : BasePlatformTestCase() {
    private fun paste(source: String) {
        val path = Files.createTempFile("paste", ".crv")
        Files.writeString(path, source)
        val file = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))
        myFixture.configureFromExistingVirtualFile(file)
        myFixture.editor.caretModel.moveToOffset(source.length)
        CopyPasteManager.getInstance().setContents(StringSelection("A\tB"))
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
    }

    fun testPasteAndUndoConversion() {
        paste("")
        PlatformTestUtil.waitWhileBusy { myFixture.editor.document.text != "|= A |= B |" }
        assertEquals("|= A |= B |", myFixture.editor.document.text)
        val editor = FileEditorManager.getInstance(project).selectedEditor
        UndoManager.getInstance(project).undo(editor)
        assertEquals("A\tB", myFixture.editor.document.text)
    }

    fun testPasteInsideCodeUsesDefaultAction() {
        paste("```\n")
        assertEquals("```\nA\tB", myFixture.editor.document.text)
    }
}
