package org.markupcarve.carve.lsp

import com.google.gson.Gson
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.content.ContentFactory
import com.redhat.devtools.lsp4ij.LanguageServerManager
import com.redhat.devtools.lsp4ij.client.features.FileUriSupport
import org.eclipse.lsp4j.ExecuteCommandParams
import org.markupcarve.carve.CarveFileType
import java.awt.BorderLayout
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.nio.file.Path
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.KeyStroke

internal abstract class DocumentLinksAction(private val view: LinkView) : AnAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null &&
            CarveFileType.matches(e.getData(CommonDataKeys.VIRTUAL_FILE)?.extension)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        val window = ToolWindowManager.getInstance(project).getToolWindow("Carve Links") ?: return
        window.activate {
            val panel = window.contentManager.getContent(0)?.component as? DocumentLinksPanel
            panel?.load(view, file)
        }
    }

    class Backlinks : DocumentLinksAction(LinkView.BACKLINKS)
    class Graph : DocumentLinksAction(LinkView.GRAPH)
}

internal class DocumentLinksWindow : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = DocumentLinksPanel(project, toolWindow)
        toolWindow.contentManager.addContent(ContentFactory.getInstance().createContent(panel, "", false))
    }
}

private class DocumentLinksPanel(private val project: Project, private val window: ToolWindow) : JPanel(BorderLayout()) {
    private val status = JLabel("Use Show Backlinks or Show Document Graph in a Carve editor.")
    private val rows = JBList<LinkRow>()
    private var generation = 0

    init {
        add(status, BorderLayout.NORTH)
        add(JBScrollPane(rows), BorderLayout.CENTER)
        rows.registerKeyboardAction({ navigate() }, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), WHEN_FOCUSED)
        rows.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                val index = rows.locationToIndex(e.point)
                if (e.clickCount == 2 && index >= 0 && rows.getCellBounds(index, index).contains(e.point)) {
                    navigate()
                }
            }
        })
    }

    fun load(view: LinkView, file: VirtualFile) {
        val request = ++generation
        val title = if (view == LinkView.BACKLINKS) "Backlinks to ${file.name}" else view.title
        status.text = "$title · Loading…"
        rows.setListData(emptyArray<LinkRow>())
        val manager = LanguageServerManager.getInstance(project)
        val base = project.basePath?.let { Path.of(it) }
        manager.getLanguageServer(Lsp4ijListIndentBackend.SERVER_ID).thenCompose { item ->
            check(item != null && item.serverCapabilities?.executeCommandProvider?.commands?.contains(view.command) == true)
            val uri = checkNotNull(FileUriSupport.toString(file, item.clientFeatures))
            item.initializedServer.thenCompose { server ->
                server.workspaceService.executeCommand(ExecuteCommandParams(view.command, view.arguments(uri)))
            }
        }.thenApplyAsync { reply ->
            view.rows(Gson().toJsonTree(reply), base)
        }.whenComplete { result, error ->
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed || generation != request) return@invokeLater
                status.text = when {
                    error != null -> "$title · Could not load links. Check the Carve language server and try again."
                    result.isEmpty() -> "$title · No results"
                    else -> "$title · Enter or double-click to open"
                }
                if (error == null && result.isNotEmpty()) {
                    rows.setListData(result.toTypedArray())
                    rows.selectedIndex = 0
                    if (window.isActive) rows.requestFocusInWindow()
                }
            }
        }
    }

    private fun navigate() {
        val row = rows.selectedValue ?: return
        val file = localPath(row.uri)?.let { LocalFileSystem.getInstance().refreshAndFindFileByNioFile(it) }
        if (file == null || file.isDirectory) {
            status.text = "Cannot open ${row.uri}"
            return
        }
        // A document row has no source position: open it as it was, keeping its caret and layout.
        val source = row.source ?: return run { FileEditorManager.getInstance(project).openFile(file, true) }
        val app = ApplicationManager.getApplication()
        app.executeOnPooledThread {
            // Only the snapshot is taken under the read lock; the scan runs outside it.
            val text = ReadAction.compute<CharSequence?, RuntimeException> {
                FileDocumentManager.getInstance().getDocument(file)?.immutableCharSequence
            }
            val offset = text?.let(source::offset) ?: 0
            app.invokeLater({
                if (project.isDisposed || rows.selectedValue !== row || !file.isValid) return@invokeLater
                val length = FileDocumentManager.getInstance().getDocument(file)?.textLength ?: 0
                OpenFileDescriptor(project, file, offset.coerceAtMost(length)).navigate(true)
            }, ModalityState.defaultModalityState())
        }
    }
}
