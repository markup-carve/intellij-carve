package org.markupcarve.carve.format

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.keymap.KeymapManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.KeyStroke

class CarveFormatActionsTest : BasePlatformTestCase() {

    private fun run(id: String, before: String, after: String) {
        myFixture.configureByText("a.crv", before)
        myFixture.performEditorAction("Carve.Format.$id")
        myFixture.checkResult(after)
    }

    private fun selections() = myFixture.editor.caretModel.allCarets.map { it.selectedText }

    fun testToggleKeepsTheTextSelectedSoASecondPressUndoesIt() {
        run("Bold", "a <selection>word</selection> b", "a *<selection>word</selection>* b")
        myFixture.performEditorAction("Carve.Format.Bold")
        myFixture.checkResult("a <selection>word</selection> b")
    }

    fun testEmptyPairPutsTheCaretInside() = run("Underline", "a <caret> b", "a {_<caret>_} b")

    fun testEveryCaretIsFormatted() {
        myFixture.configureByText("a.crv", "<selection>one<caret></selection> and <selection>two<caret></selection>")
        assertEquals(listOf("one", "two"), selections())
        myFixture.performEditorAction("Carve.Format.Italic")
        assertEquals("/one/ and /two/", myFixture.editor.document.text)
        assertEquals(listOf("one", "two"), selections())
    }

    fun testLink() {
        run("Link", "a <selection>word</selection> b", "a [word](<caret>) b")
        run("Link", "<selection>https://example.com/x</selection>", "[<caret>](https://example.com/x)")
        run("Link", "<caret>", "[<caret>]()")
    }

    private fun enabledFromKeyboard(): Boolean {
        val action = ActionManager.getInstance().getAction("Carve.Format.Bold")
        val key = KeyEvent(
            myFixture.editor.contentComponent, KeyEvent.KEY_PRESSED, 0L,
            InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_B, 'b',
        )
        val context = com.intellij.ide.DataManager.getInstance().getDataContext(myFixture.editor.contentComponent)
        val event = AnActionEvent.createFromInputEvent(key, ActionPlaces.KEYBOARD_SHORTCUT, action.templatePresentation.clone(), context)
        ActionUtil.performDumbAwareUpdate(action, event, false)
        return event.presentation.isEnabled
    }

    fun testShortcutYieldsToGoToDeclarationWithoutASelection() {
        myFixture.configureByText("a.crv", "wo<caret>rd")
        assertFalse(enabledFromKeyboard())
        myFixture.configureByText("a.crv", "<selection>word</selection>")
        assertTrue(enabledFromKeyboard())
        myFixture.configureByText("a.txt", "<selection>word</selection>")
        assertFalse(enabledFromKeyboard())
    }

    fun testPromotedAheadOfGoToDeclaration() {
        val manager = ActionManager.getInstance()
        val ids = KeymapManager.getInstance().getKeymap(KeymapManager.DEFAULT_IDEA_KEYMAP)!!
            .getActionIds(KeyStroke.getKeyStroke(KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK))
        assertContainsElements(ids.toList(), "Carve.Format.Bold", IdeActions.ACTION_GOTO_DECLARATION)
        val promoted = CarveFormatPromoter().promote(ids.mapNotNull(manager::getAction)) { null }
        assertEquals(listOf(manager.getAction("Carve.Format.Bold")), promoted)
    }

    fun testFloatingToolbarOffersEveryFormatAction() {
        val manager = ActionManager.getInstance()
        val toolbar = manager.getAction("Carve.Format.Toolbar") as DefaultActionGroup
        val menu = manager.getAction("Carve.Format") as DefaultActionGroup
        assertEquals(7, menu.childrenCount)
        assertEquals(menu.getChildren(manager).toList(), toolbar.getChildren(manager).toList())
    }
}
