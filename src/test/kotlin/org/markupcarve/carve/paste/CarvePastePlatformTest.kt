package org.markupcarve.carve.paste

import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.nio.file.Files

class CarvePastePlatformTest : BasePlatformTestCase() {
    private fun open(source: String) {
        val path = Files.createTempDirectory("paste").resolve("document.crv")
        Files.writeString(path, source)
        val file = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))
        myFixture.configureFromExistingVirtualFile(file)
        myFixture.editor.caretModel.moveToOffset(source.length)
    }

    private fun paste(source: String, data: Transferable = StringSelection("A\tB")) {
        open(source)
        CopyPasteManager.getInstance().setContents(data)
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
    }

    fun testNativeCopyLeavesSourceAlone() {
        open("= Heading")
        myFixture.editor.selectionModel.setSelection(0, 9)
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_COPY)
        val data = requireNotNull(CopyPasteManager.getInstance().contents)
        assertNull(TransferContent.read(data))
    }

    fun testTableSeparatesSurroundingText() {
        open("beforenext")
        myFixture.editor.caretModel.moveToOffset(6)
        CopyPasteManager.getInstance().setContents(StringSelection("A\tB\n1\t2\n"))
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
        PlatformTestUtil.waitWhileBusy { '\t' in myFixture.editor.document.text }
        assertEquals("before\n|= A |= B |\n| 1 | 2 |\nnext", myFixture.editor.document.text)
    }

    fun testPasteAndUndoConversion() {
        paste("")
        PlatformTestUtil.waitWhileBusy { myFixture.editor.document.text != "|= A |= B |" }
        assertEquals("|= A |= B |", myFixture.editor.document.text)
        val editor = FileEditorManager.getInstance(project).selectedEditor
        UndoManager.getInstance(project).undo(editor)
        assertEquals("A\tB", myFixture.editor.document.text)
    }

    fun testPasteImageWithoutTextFlavor() {
        val image = BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB)
        val data = object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
            override fun getTransferData(flavor: DataFlavor): BufferedImage {
                if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
                return image
            }
        }
        paste("here ", data)
        WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "edit ") }
        PlatformTestUtil.waitWhileBusy { "images/" !in myFixture.editor.document.text }
        val link = myFixture.editor.document.text.removePrefix("edit here ")
        assertTrue(link, link.startsWith("![](images/image"))
        val path = myFixture.file.virtualFile.toNioPath().parent.resolve(link.removePrefix("![](").removeSuffix(")"))
        assertTrue(Files.isRegularFile(path))
    }

    fun testPasteInsideCodeUsesDefaultAction() {
        paste("```\n")
        assertEquals("```\nA\tB", myFixture.editor.document.text)
    }

    fun testBoldHtmlInsideAWordStaysBold() {
        open("unable")
        myFixture.editor.caretModel.moveToOffset(2)
        CopyPasteManager.getInstance().setContents(object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
            override fun getTransferData(flavor: DataFlavor) =
                if (flavor == DataFlavor.stringFlavor) "believ" else "<strong>believ</strong>"
        })
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
        PlatformTestUtil.waitWhileBusy { "*" !in myFixture.editor.document.text }
        assertEquals("un{*believ*}able", myFixture.editor.document.text)
    }

    fun testBlockHtmlDoesNotSwallowFollowingText() {
        open("following")
        myFixture.editor.caretModel.moveToOffset(0)
        CopyPasteManager.getInstance().setContents(object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.fragmentHtmlFlavor, DataFlavor.stringFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in transferDataFlavors
            override fun getTransferData(flavor: DataFlavor) =
                if (flavor == DataFlavor.stringFlavor) "snippet" else "<pre>snippet</pre>"
        })
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
        PlatformTestUtil.waitWhileBusy { "```" !in myFixture.editor.document.text }
        assertEquals("```\nsnippet\n```\n\nfollowing", myFixture.editor.document.text)
    }
}
