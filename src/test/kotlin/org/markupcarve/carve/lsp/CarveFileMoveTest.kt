package org.markupcarve.carve.lsp

import com.google.gson.Gson
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.refactoring.move.moveFilesOrDirectories.MoveFilesOrDirectoriesProcessor
import com.intellij.refactoring.rename.RenameProcessor
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.redhat.devtools.lsp4ij.LanguageServerManager
import org.eclipse.lsp4j.ExecuteCommandParams
import org.markupcarve.carve.lsp.Lsp4ijListIndentBackend.SERVER_ID
import java.util.concurrent.TimeUnit

/** Moves and renames files through the IDE refactorings, LSP4IJ and the bundled Node server. */
class CarveFileMoveTest : HeavyPlatformTestCase() {

    private lateinit var root: VirtualFile

    override fun setUp() {
        super.setUp()
        root = getOrCreateProjectBaseDir()
        PsiTestUtil.addContentRoot(module, root)
    }

    override fun tearDown() {
        try {
            FileEditorManager.getInstance(project).run { openFiles.forEach(::closeFile) }
            LanguageServerManager.getInstance(project).stop(SERVER_ID, LanguageServerManager.StopOptions().setWillDisable(false))
            pumpUntil("the server stops") {
                LanguageServerManager.getInstance(project).getStartedLanguageServers(SERVER_ID).isEmpty()
            }
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    private fun pumpUntil(what: String, done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!done()) {
            assertTrue("Timed out waiting until $what", System.nanoTime() < deadline)
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
            Thread.sleep(20)
        }
    }

    private fun write(path: String, text: String): VirtualFile = WriteAction.computeAndWait<VirtualFile, Throwable> {
        val parent = VfsUtil.createDirectoryIfMissing(root, path.substringBeforeLast('/', ""))
        parent.createChildData(this, path.substringAfterLast('/')).also { VfsUtil.saveText(it, text) }
    }

    private fun text(file: VirtualFile) = FileDocumentManager.getInstance().getDocument(file)!!.text

    /** Opens [open] and waits until the server has indexed the link to [target]. */
    private fun startServer(open: VirtualFile, target: VirtualFile) {
        FileEditorManager.getInstance(project).openFile(open, true)
        val manager = LanguageServerManager.getInstance(project)
        manager.start(SERVER_ID)
        val item = manager.getLanguageServer(SERVER_ID)
        pumpUntil("the server starts") { item.isDone }
        val server = requireNotNull(item.get()) { "no $SERVER_ID server" }.initializedServer
        pumpUntil("the server is initialized") { server.isDone }
        val params = ExecuteCommandParams(LinkView.BACKLINKS.command, listOf(target.toNioPath().toUri().toString()))
        pumpUntil("the server knows the links") {
            val reply = server.get().workspaceService.executeCommand(params)
            pumpUntil("backlinks arrive") { reply.isDone }
            Gson().toJsonTree(reply.get()).toString().contains("index.crv")
        }
    }

    fun testMovingAFileUpdatesLinksToItAndFromIt() {
        val index = write("index.crv", "See [guide](guide.crv#setup).\n\n{{ guide.crv }}\n")
        val guide = write("guide.crv", "= Setup\n\nBack to [index](index.crv).\n")
        val docs = WriteAction.computeAndWait<VirtualFile, Throwable> { root.createChildDirectory(this, "docs") }
        startServer(index, guide)

        val psi = PsiManager.getInstance(project)
        MoveFilesOrDirectoriesProcessor(
            project, arrayOf(psi.findFile(guide)!!), psi.findDirectory(docs)!!, false, false, null, null,
        ).run()

        pumpUntil("the moved links are updated") { "docs/" in text(index) && "../" in text(guide) }
        assertEquals("See [guide](docs/guide.crv#setup).\n\n{{ docs/guide.crv }}\n", text(index))
        assertEquals("= Setup\n\nBack to [index](../index.crv).\n", text(guide))
    }

    fun testRenamingAFileUpdatesLinksToIt() {
        val index = write("index.crv", "See [guide](guide.crv).\n")
        val guide = write("guide.crv", "= Setup\n")
        startServer(index, guide)

        RenameProcessor(project, PsiManager.getInstance(project).findFile(guide)!!, "manual.crv", false, false).run()

        pumpUntil("the link is updated") { "manual" in text(index) }
        assertEquals("See [guide](manual.crv).\n", text(index))
    }

    fun testOldLsp4ijVersionsTurnFileRenamesOff() {
        val off = mapOf("CARVE_FILE_RENAMES" to "off")
        assertEquals(off, CarveLspServer.fileRenameEnvironment("0.20.1"))
        assertEquals(off, CarveLspServer.fileRenameEnvironment(null))
        assertEquals(emptyMap<String, String>(), CarveLspServer.fileRenameEnvironment("0.30.3"))
        assertEquals(emptyMap<String, String>(), CarveLspServer.fileRenameEnvironment("0.31.0"))
    }
}
