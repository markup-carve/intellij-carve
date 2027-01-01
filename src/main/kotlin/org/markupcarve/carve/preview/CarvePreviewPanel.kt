package org.markupcarve.carve.preview

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.colors.EditorColorsListener
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.VisibleAreaListener
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.FocusChangeListener
import com.intellij.ide.impl.isTrusted
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.BaseProjectDirectories
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import com.intellij.util.messages.MessageBusConnection
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.network.CefRequest
import org.markupcarve.carve.CarveConverter
import org.markupcarve.carve.includes.CarveIncludeRoot
import org.markupcarve.carve.includes.CarveIncludeExpansion
import org.markupcarve.carve.includes.CarvePreviewIncludes
import org.markupcarve.carve.settings.CarveSettings
import java.awt.BorderLayout
import java.awt.Point
import java.awt.datatransfer.StringSelection
import java.io.File
import java.nio.file.Path
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.Timer

/**
 * Live HTML preview for a Carve file.
 *
 * Rendering always happens server-side (GraalJS carve-js or the carve-php CLI,
 * per [org.markupcarve.carve.settings.CarveSettings]); the resulting HTML is
 * injected into a JCEF browser. The browser only displays HTML and runs
 * highlight.js for code blocks, so no Carve renderer ships in the WebView.
 *
 * The page itself is built by [CarvePreviewHtml] and loads only assets unpacked
 * from the plugin by [CarvePreviewAssets], so a preview makes no network request
 * of any kind.
 */
class CarvePreviewPanel(
    private val project: Project,
    private val file: VirtualFile,
    private val sourceEditor: Editor?,
) : Disposable {

    private val panel = JPanel(BorderLayout())
    private val browser = JBCefBrowser.createBuilder().build()

    /**
     * The copy button's route to the clipboard.
     *
     * A page-side `navigator.clipboard.writeText` is the obvious choice and the
     * wrong one to rely on: it is gated on a permission that CEF's default
     * handler may refuse, and a refusal is silent. Going through the IDE has no
     * permission in the path at all, and it puts the text on the clipboard the
     * rest of the IDE reads - which is the one the user is reaching for. The
     * page keeps `navigator.clipboard` and `execCommand` behind it, for the
     * exported-HTML case where no bridge exists.
     */
    private val copyQuery: JBCefJSQuery = JBCefJSQuery.create(browser as JBCefBrowserBase)
    private val scrollQuery: JBCefJSQuery = JBCefJSQuery.create(browser as JBCefBrowserBase)

    /**
     * Per-shell secret the copy bridge prefixes to every request. The bridge
     * itself is a `window.cefQuery_*` global any script on the page could call,
     * so the handler refuses a request that does not carry the current token.
     */
    @Volatile
    private var copyToken = ""

    /** The shell's own URL, captured from its first navigation; see [CarvePreviewNavigation]. */
    @Volatile
    private var pageUrl: String? = null

    @Volatile
    private var expectingShellLoad = false

    private val updates = CarvePreviewUpdates()
    private val updatePending = AtomicBoolean(false)
    private val updateTimer: Timer
    private var initialized = false
    @Volatile
    private var disposed = false
    private val messageBusConnection: MessageBusConnection

    private val documentListener = object : DocumentListener {
        override fun documentChanged(event: DocumentEvent) = scheduleUpdate()
    }

    /**
     * Targets the last render reached, resolved and merely attempted alike.
     *
     * Written with the render that the page shows and read on the VFS listener's
     * thread, hence the volatile: a stale read here means a missed re-render,
     * which is the one failure this set exists to prevent.
     */
    @Volatile
    private var includeDependencies: List<CarveIncludeExpansion.Dependency> = emptyList()

    /**
     * Re-render when an INCLUDED file changes, not only when the open document
     * does. Without it a preview of a book shows the chapter the glossary had
     * when the tab was opened.
     */
    private val includeListener = object : BulkFileListener {
        override fun after(events: List<VFileEvent>) {
            if (includeDependencies.isEmpty() && !updates.running) return
            val paths = events.mapNotNull { event -> runCatching { Path.of(event.path) }.getOrNull() }
            updates.changed(paths)
            updateIfIncluded(paths)
        }
    }

    /** Renders again if the page includes one of [paths], which the disk has to resolve. */
    private fun updateIfIncluded(paths: Collection<Path>) {
        val watched = includeDependencies
        if (watched.isEmpty() || paths.isEmpty()) return
        ApplicationManager.getApplication().executeOnPooledThread {
            if (disposed || paths.none { CarvePreviewIncludes.dependsOn(watched, it) }) return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater { if (!disposed) scheduleUpdate() }
        }
    }

    /** Runs [work], which ends [render] itself unless it fails. */
    private fun renderInPool(render: Int, work: () -> Unit) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                work()
            } catch (e: Throwable) {
                updates.finish(render)
                throw e
            }
        }
    }

    /** Last line pushed to the preview, so an unchanged scroll does not re-run JS. */
    private var lastSyncedLine = -1
    private var editorScrollSuppressedUntil = 0L
    private var programmaticEditorTopLine = -1
    private val editorSyncTimer = Timer(360) {
        val editor = sourceEditor?.takeUnless { it.isDisposed }
        if (!disposed && editor != null) scrollPreviewToLine(topVisibleLine(editor))
    }.apply { isRepeats = false }

    /**
     * `loadHTML` is asynchronous, so `initialized` only means "we asked the browser to load" -
     * `window.carveScrollToLine` may not exist yet. Scrolling is therefore gated on the CEF
     * load-end callback instead; otherwise the first sync silently no-ops while still being
     * cached, and the preview sits unsynced until the editor moves to a different line.
     */
    @Volatile
    private var pageReady = false

    /**
     * This file's document, resolved once under a read action.
     *
     * [VisibleAreaListener] fires on the EDT outside any read action, and
     * `FileDocumentManager.getDocument()` is model access - calling it there throws
     * "Read access is allowed from inside read-action only". Resolving the document once
     * here keeps the listener free of any model lookup: comparing `editor.document` to a
     * cached reference needs no read action.
     */
    private val document = ReadAction.compute<com.intellij.openapi.editor.Document?, RuntimeException> {
        FileDocumentManager.getInstance().getDocument(file)
    }

    /**
     * Scrolls the preview in step with the editor.
     *
     * The multicaster fires for every editor, so only events for *this* file's document are
     * acted on. The editor's top visible line maps onto the nearest preceding
     * `data-source-line` anchor in the rendered HTML (stamped by carve-js when
     * `sourceLine` is on). A preview-originated scroll briefly suppresses this listener.
     */
    private val visibleAreaListener = VisibleAreaListener { event ->
        val editor = event.editor
        if (editor !== sourceEditor) return@VisibleAreaListener
        if (System.currentTimeMillis() < editorScrollSuppressedUntil) {
            if (topVisibleLine(editor) != programmaticEditorTopLine) editorSyncTimer.restart()
        } else {
            scrollPreviewToLine(topVisibleLine(editor))
        }
    }

    /** Line (0-based) whose bare list marker is holding back a render, or -1. */
    private var heldLine = -1

    /** Editors already carrying [focusListener]; weak so a closed editor is not kept alive. */
    private val focusWiredEditors: MutableSet<Editor> = Collections.newSetFromMap(WeakHashMap())

    /** Leaving the held line, or giving it content, releases the hold. */
    private val caretListener = object : CaretListener {
        override fun caretPositionChanged(event: CaretEvent) {
            if (event.editor.document != document) return
            releaseHeldRender(event.editor.caretModel.logicalPosition.line)
        }
    }

    /** Focus moving elsewhere (another file, the preview itself) releases the hold. */
    private val focusListener = object : FocusChangeListener {
        override fun focusLost(editor: Editor) {
            if (heldLine >= 0) releaseHeldRender(-1)
        }
    }

    /** Editor's top visible line, 1-based to match `data-source-line`. */
    private fun topVisibleLine(editor: com.intellij.openapi.editor.Editor): Int =
        editor.xyToLogicalPosition(Point(0, editor.scrollingModel.visibleArea.y)).line + 1

    init {
        panel.add(browser.component, BorderLayout.CENTER)
        CarveSettings.getInstance(project).observeView(this) {
            if (pageReady && !disposed) applyZoom(initial = false)
        }

        copyQuery.addHandler { request ->
            val prefix = "$copyToken\n"
            if (copyToken.isEmpty() || !request.startsWith(prefix)) {
                return@addHandler JBCefJSQuery.Response(null, 403, "denied")
            }
            CopyPasteManager.getInstance().setContents(StringSelection(request.substring(prefix.length)))
            JBCefJSQuery.Response("ok")
        }

        scrollQuery.addHandler { request ->
            val prefix = "$copyToken\n"
            val line = if (copyToken.isNotEmpty() && request.startsWith(prefix)) {
                request.substring(prefix.length).toIntOrNull()
            } else null
            if (line == null || line < 1) {
                JBCefJSQuery.Response(null, 403, "denied")
            } else {
                ApplicationManager.getApplication().invokeLater {
                    if (!disposed && pageReady) scrollEditorToLine(line)
                }
                JBCefJSQuery.Response("ok")
            }
        }

        browser.jbCefClient.addRequestHandler(
            object : CefRequestHandlerAdapter() {
                override fun onBeforeBrowse(
                    cefBrowser: CefBrowser?,
                    frame: CefFrame?,
                    request: CefRequest?,
                    userGesture: Boolean,
                    isRedirect: Boolean,
                ): Boolean {
                    val url = request?.url ?: return true
                    val isMain = frame?.isMain != false
                    if (isMain && expectingShellLoad) {
                        expectingShellLoad = false
                        pageUrl = url
                        return false
                    }
                    return when (CarvePreviewNavigation.decide(url, pageUrl, isMain, userGesture)) {
                        CarvePreviewNavigation.Decision.ALLOW -> false
                        CarvePreviewNavigation.Decision.OPEN_EXTERNALLY -> {
                            BrowserUtil.browse(url)
                            true
                        }
                        CarvePreviewNavigation.Decision.OPEN_IN_IDE -> {
                            ApplicationManager.getApplication().invokeLater { openLocalLink(url) }
                            true
                        }
                        CarvePreviewNavigation.Decision.BLOCK -> true
                    }
                }
            },
            browser.cefBrowser,
        )


        // The page is only scrollable once its script has actually run.
        browser.jbCefClient.addLoadHandler(
            object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(cefBrowser: CefBrowser?, frame: CefFrame?, httpStatusCode: Int) {
                    if (disposed || frame?.isMain == false) return
                    pageReady = true
                    lastSyncedLine = -1 // fresh page: nothing has been synced to it yet
                    ApplicationManager.getApplication().invokeLater {
                        if (disposed) return@invokeLater
                        applyZoom(initial = true)
                        if (updates.takeMissed()) updateTheme()
                    }
                }
            },
            browser.cefBrowser,
        )

        updateTimer = Timer(300) {
            if (disposed) return@Timer
            if (updatePending.getAndSet(false)) {
                updatePreviewUnlessHeld()
            }
        }
        updateTimer.isRepeats = false

        document?.addDocumentListener(documentListener, this)

        messageBusConnection = ApplicationManager.getApplication().messageBus.connect(this)
        messageBusConnection.subscribe(
            EditorColorsManager.TOPIC,
            EditorColorsListener { updateTheme() },
        )
        messageBusConnection.subscribe(VirtualFileManager.VFS_CHANGES, includeListener)

        EditorFactory.getInstance().eventMulticaster
            .addVisibleAreaListener(visibleAreaListener, this)
        EditorFactory.getInstance().eventMulticaster
            .addCaretListener(caretListener, this)

        loadPreviewShell()
    }

    /**
     * Deliberately caches [lastSyncedLine] only *after* the call actually dispatches. Caching
     * it while the shell is still loading would swallow the first real sync: the JS never ran,
     * yet a later event for the same line would be deduped away and the preview would sit
     * unsynced until the editor happened to move to a different line.
     */
    private fun scrollPreviewToLine(line: Int) {
        if (!pageReady) return
        if (line == lastSyncedLine) return
        lastSyncedLine = line
        browser.cefBrowser.executeJavaScript(
            "window.carveScrollToLine && window.carveScrollToLine($line);",
            browser.cefBrowser.url,
            0,
        )
    }

    /**
     * Aligns the preview with the editor once the shell is up - the preview can be opened on a
     * document that is already scrolled, and no visible-area event fires for a viewport that
     * never moves.
     */
    private fun scrollEditorToLine(line: Int) {
        val doc = document ?: return
        if (includeDependencies.any { it.resolved }) return
        val editor = sourceEditor?.takeUnless { it.isDisposed } ?: return
        val target = (line - 1).coerceIn(0, doc.lineCount - 1)
        editorScrollSuppressedUntil = System.currentTimeMillis() + 350
        lastSyncedLine = line
        editor.scrollingModel.scrollVertically(editor.logicalPositionToXY(LogicalPosition(target, 0)).y)
        programmaticEditorTopLine = topVisibleLine(editor)
    }

    private fun syncFromEditor() {
        if (document == null) return
        val editor = sourceEditor?.takeUnless { it.isDisposed } ?: return
        scrollPreviewToLine(topVisibleLine(editor))
    }

    val component: JComponent get() = panel
    val focusComponent: JComponent get() = browser.component

    private fun isDarkTheme(): Boolean {
        val background = EditorColorsManager.getInstance().globalScheme.defaultBackground
        val luminance = (0.299 * background.red + 0.587 * background.green + 0.114 * background.blue) / 255
        return luminance < 0.5
    }

    private fun scheduleUpdate() {
        updatePending.set(true)
        updateTimer.restart()
    }

    /** On page load the editor always aligns the preview; a later zoom change does so only while the editor leads. */
    private fun applyZoom(initial: Boolean) {
        val percent = CarveSettings.getInstance(project).previewZoom
        browser.cefBrowser.executeJavaScript(
            "if (window.carveSetZoom) window.carveSetZoom($percent);",
            browser.cefBrowser.url,
            0,
        )
        val editorLeads = includeDependencies.none { it.resolved } &&
            sourceEditor?.takeUnless { it.isDisposed }?.component?.isShowing == true
        if (initial || editorLeads) {
            lastSyncedLine = -1
            syncFromEditor()
        }
    }

    private fun updateTheme() {
        if (disposed) return
        if (!pageReady) {
            updates.miss()
            return
        }
        val isDark = isDarkTheme()
        ApplicationManager.getApplication().invokeLater {
            if (disposed) return@invokeLater
            browser.cefBrowser.executeJavaScript(
                """
                document.documentElement.setAttribute('data-theme', '${if (isDark) "dark" else "light"}');
                document.body.classList.toggle('dark', $isDark);
                document.body.classList.toggle('light', ${!isDark});
                document.getElementById('hljs-light').disabled = $isDark;
                document.getElementById('hljs-dark').disabled = ${!isDark};
                """.trimIndent(),
                browser.cefBrowser.url,
                0,
            )
        }
        // Mermaid bakes the theme into the rendered SVG (and its source <pre> is
        // consumed on render), so a body-class swap alone leaves diagrams in the
        // old theme. Re-run the conversion + hydrate so diagrams repaint.
        updatePreviewUnlessHeld()
    }

    /**
     * Reads the current document text under a [ReadAction].
     *
     * Reading the PSI/document model is only allowed from inside a read action;
     * a bare read on the EDT (or any thread) trips the platform
     * `ThreadingAssertions` ("Read access is allowed from inside read-action
     * only"). We snapshot just the text here and hand the plain string to the
     * GraalJS conversion, which needs no IDE model - so no further model access
     * happens off this read action.
     */
    /**
     * Read once per panel: the files are a few hundred lines and never change
     * while the IDE is running.
     */
    private val cachedCarveCss: String by lazy {
        listOf("tokens", "recipes", "contrast", "extensions")
            .mapNotNull { name ->
                CarvePreviewPanel::class.java.getResourceAsStream("/css/$name.css")
                    ?.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            .joinToString("\n")
    }

    private fun readDocumentText(): String? =
        ReadAction.compute<String?, RuntimeException> {
            FileDocumentManager.getInstance().getDocument(file)?.text
        }

    /**
     * `file://` base for the vendored browser assets.
     *
     * Lazy, and every caller reads it from a pooled thread: the first read
     * unpacks 5.2 MB out of the plugin jar, and the EDT is not where that
     * belongs. Lazy alone would not have been enough - the value has to be
     * pulled BEFORE the `invokeLater` that builds the page, not inside it.
     */
    private val assetBase: String by lazy { CarvePreviewAssets.baseUrl(CarvePreviewAssets.directory()) }

    /**
     * The body of `window.carveCopyText(text, onDone)`, as JS.
     *
     * `inject` writes the CEF query call plus the two callbacks; the success one
     * is what turns the button green, so a refused or lost copy cannot be
     * reported as a successful one. Both close over `onDone`, the caller's own
     * callback, rather than a global: the round trip is asynchronous, and two
     * buttons clicked in quick succession would otherwise answer each other.
     */
    private fun copyBridgeJs(token: String): String =
        copyQuery.inject(
            "'$token\\n' + text",
            "function(response) { onDone(true); }",
            "function(errCode, errMsg) { onDone(false); }",
        )

    private fun openLocalLink(url: String) {
        if (disposed || project.isDisposed) return
        val documentPath = runCatching { Path.of(file.path) }.getOrNull() ?: return
        val base = BaseProjectDirectories.getInstance(project).getBaseDirectoryFor(file)
        val bases = listOfNotNull(base?.path?.let { runCatching { Path.of(it) }.getOrNull() })
        val root = CarveIncludeRoot.of(CarveSettings.getInstance(project).includeRoot, bases, documentPath)
            ?: return
        val target = CarveLocalLink.resolve(url, documentPath, root) ?: return
        val virtual = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(target.path) ?: return
        val fragment = target.fragment
        if (virtual.extension != "crv" || fragment == null) {
            FileEditorManager.getInstance(project).openFile(virtual, true)
            return
        }
        val text = ReadAction.compute<String?, RuntimeException> {
            FileDocumentManager.getInstance().getDocument(virtual)?.text
        } ?: return
        ApplicationManager.getApplication().executeOnPooledThread {
            val html = CarveConverter.toHtml(text, project, sourceLine = true, allowRawHtml = false)
            val line = CarveLocalLink.headingLine(html, fragment)
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed) return@invokeLater
                if (line != null) OpenFileDescriptor(project, virtual, line, 0).navigate(true)
                else FileEditorManager.getInstance(project).openFile(virtual, true)
            }
        }
    }

    /**
     * The document's includes expanded when the host is allowed to resolve them
     * (spec PART 9 section 19), otherwise the document as written.
     *
     * The setup is re-derived per render rather than cached: the containment
     * root follows a setting and the project's base directories, and both can
     * change while a preview is open.
     */
    private fun scrollBridgeJs(token: String): String =
        scrollQuery.inject(
            "'$token\\n' + line",
            "function(response) {}",
            "function(errCode, errMsg) {}",
        )

    private class Rendered(val html: String, val dependencies: List<CarveIncludeExpansion.Dependency> = emptyList())

    private fun renderHtml(content: String): Rendered {
        val allowRawHtml = rawHtmlAllowed()
        val documentPath = runCatching { Path.of(file.path) }.getOrNull()
        val setup = documentPath?.let {
            CarvePreviewIncludes.setupFor(
                mode = CarveSettings.getInstance(project).includeMode,
                workspaceTrusted = project.isTrusted(),
                settingRoot = CarveSettings.getInstance(project).includeRoot,
                baseDirectories = listOfNotNull(
                    BaseProjectDirectories.getInstance(project).getBaseDirectoryFor(file),
                ).mapNotNull { base -> runCatching { Path.of(base.path) }.getOrNull() },
                documentPath = it,
            )
        }
        if (setup == null) {
            return Rendered(CarveConverter.toHtml(content, project, sourceLine = true, allowRawHtml = allowRawHtml))
        }
        val expanded = CarveConverter.toHtmlWithIncludes(
            carve = content,
            root = setup.root,
            documentId = setup.documentId,
            sourceLine = true,
            allowRawHtml = allowRawHtml,
        )
        if (expanded == null ||
            !CarvePreviewIncludes.needsBundledEngine(CarveSettings.getInstance(project).renderer, expanded)
        ) {
            return Rendered(CarveConverter.toHtml(content, project, sourceLine = true, allowRawHtml = allowRawHtml))
        }
        return Rendered(
            CarvePreviewIncludes.warningsHtml(expanded.warnings, expanded.suppressedWarnings) + expanded.html,
            expanded.dependencies,
        )
    }

    private fun rawHtmlAllowed(): Boolean =
        CarveSettings.previewAllowsRawHtml(CarveSettings.getInstance(project).previewRawHtml, project.isTrusted())

    private fun loadPreviewShell() {
        if (disposed) return
        val render = updates.start()
        val content = readDocumentText() ?: ""
        val isDark = isDarkTheme()
        renderInPool(render) {
            if (disposed) return@renderInPool
            val rendered = renderHtml(content)
            val css = userCss()
            // Both touch the disk on first use; neither may run on the EDT below.
            val assets = assetBase
            val carveStyles = carveCss()
            val trustedHtml = rawHtmlAllowed()
            ApplicationManager.getApplication().invokeLater {
                val changed = updates.finish(render)
                if (disposed) return@invokeLater
                // An edit during the first render started a second one, and only one of them loads the page.
                if (initialized) {
                    updatePreviewUnlessHeld()
                    return@invokeLater
                }
                includeDependencies = rendered.dependencies
                updateIfIncluded(changed)
                updates.loaded(render)
                // Load with the file's directory as the document URL so relative image
                // paths (e.g. `![](logo.svg)`) resolve against the .crv file's folder.
                pageReady = false
                val token = CarvePreviewHtml.newNonce()
                copyToken = token
                val baseUrl = file.parent?.let { "file://${it.path}/preview.html" }
                val page = CarvePreviewHtml.create(
                    initialHtml = rendered.html,
                    isDark = isDark,
                    assetBase = assets,
                    carveCss = carveStyles,
                    userCss = css,
                    copyBridge = copyBridgeJs(token),
                    scrollBridge = scrollBridgeJs(token),
                    trustedHtml = trustedHtml,
                )
                pageUrl = null
                expectingShellLoad = true
                if (baseUrl != null) {
                    browser.loadHTML(page, baseUrl)
                } else {
                    browser.loadHTML(page)
                }
                initialized = true
            }
        }
    }

    /**
     * User-supplied CSS, concatenated so later sources override earlier ones:
     * project `carve-preview.css` (file folder, then project root, then
     * `.carve/preview.css`), then the settings "Custom CSS file". Injected after
     * the built-in styles, so user rules of equal specificity win.
     */
    private fun userCss(): String {
        val candidates = mutableListOf<File>()
        file.parent?.path?.let { candidates += File(it, "carve-preview.css") }
        project.basePath?.let { base ->
            candidates += File(base, "carve-preview.css")
            candidates += File(base, ".carve/preview.css")
        }
        CarveSettings.getInstance(project).customCssPath
            .takeIf { it.isNotBlank() }
            ?.let { candidates += File(it) }

        val seen = HashSet<String>()
        return candidates
            .filter { it.isFile && seen.add(it.absolutePath) }
            .mapNotNull { runCatching { it.readText() }.getOrNull() }
            .joinToString("\n")
    }

    /**
     * The vendored carve-css layers, cached after the first read.
     *
     * `tokens.css` defines the `--carve-*` custom properties and nothing else,
     * so it cannot argue with the built-in styles above it. `recipes.css` styles
     * the constructs the engine has no handler for - `::: tree`, `::: cards`,
     * `::: columns` and the rest - which reach the page as a generic
     * `<div class="name">` and would otherwise render unstyled here while every
     * other Carve consumer that installs carve-css shows them properly.
     *
     * `contrast.css` re-points the same tokens under `prefers-contrast: more`
     * and `forced-colors: active`. It redefines custom properties and adds one
     * focus outline, so like `tokens.css` it has almost nothing to argue with.
     *
     * Injected after the built-in block and before the user's own CSS, so the
     * precedence order the class docs promise is unchanged.
     */
    private fun carveCss(): String = cachedCarveCss

    /**
     * The debounced render, skipped while the focused editor's caret sits on a
     * bare list marker (see [CarvePreviewHold]). Display only: the last render
     * stays up until the caret leaves the line, the line gains content, or the
     * editor loses focus.
     */
    private fun updatePreviewUnlessHeld() {
        val editor = focusedEditor()
        if (editor != null && initialized) {
            val line = editor.caretModel.logicalPosition.line
            val text = ReadAction.compute<String, RuntimeException> { editor.document.text }
            if (CarvePreviewHold.shouldHoldRender(text, line)) {
                heldLine = line
                watchFocus(editor)
                return
            }
        }
        updatePreview()
    }

    /** Renders a held preview unless the caret is still on the held bare-marker line. */
    private fun releaseHeldRender(caretLine: Int) {
        if (heldLine < 0) return
        if (caretLine == heldLine) {
            val text = document?.let { doc -> ReadAction.compute<String, RuntimeException> { doc.text } }
            if (text != null && CarvePreviewHold.shouldHoldRender(text, caretLine)) return
        }
        // A pending debounce renders with the same rules; let it.
        if (updatePending.get()) return
        updatePreview()
    }

    /** The editor of this document that has keyboard focus, if any. */
    private fun focusedEditor(): Editor? {
        val doc = document ?: return null
        return EditorFactory.getInstance().getEditors(doc, project)
            .firstOrNull { it.contentComponent.isFocusOwner }
    }

    private fun watchFocus(editor: Editor) {
        if (editor !is EditorEx || !focusWiredEditors.add(editor)) return
        editor.addFocusListener(focusListener, this)
    }

    private fun updatePreview() {
        if (disposed) return
        heldLine = -1
        if (!initialized) {
            loadPreviewShell()
            return
        }
        val render = updates.start()
        renderInPool(render) {
            if (disposed) return@renderInPool
            val content = readDocumentText()
            if (content == null) {
                updates.finish(render)
                return@renderInPool
            }
            val rendered = renderHtml(content)
            val escaped = escapeForJs(rendered.html)
            ApplicationManager.getApplication().invokeLater {
                val changed = updates.finish(render)
                if (disposed) return@invokeLater
                if (!updates.show(render, pageReady)) return@invokeLater
                includeDependencies = rendered.dependencies
                updateIfIncluded(changed)
                browser.cefBrowser.executeJavaScript(
                    "updateContentHtml(`$escaped`);",
                    browser.cefBrowser.url,
                    0,
                )
                // The swap replaces every anchor and can change the height of content above the
                // viewport, so the browser's old pixel offset no longer means the same line.
                // Drop the dedupe and re-align, otherwise an edit that leaves the editor's top
                // line unchanged would leave the preview stale until the user scrolls elsewhere.
                lastSyncedLine = -1
                syncFromEditor()
            }
        }
    }

    private fun escapeForJs(content: String): String =
        content
            .replace("\\", "\\\\")
            .replace("`", "\\`")
            .replace("\$", "\\\$")
            .replace("\r\n", "\n")
            .replace("\r", "\n")

    override fun dispose() {
        disposed = true
        updateTimer.stop()
        editorSyncTimer.stop()
        copyQuery.dispose()
        scrollQuery.dispose()
        browser.dispose()
    }
}
