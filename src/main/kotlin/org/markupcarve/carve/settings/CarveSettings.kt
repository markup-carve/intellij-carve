package org.markupcarve.carve.settings

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import javax.swing.SwingUtilities

enum class CarveRenderer {
    CARVE_JS,
    CARVE_PHP,
}

/**
 * Whether the language server may resolve `{{ path }}` includes (spec PART 9
 * section 19). The three values are the server's own, and [AUTO] is its default:
 * resolve in a trusted project, refuse in an untrusted one. Section 19 makes the
 * capability opt-in, so the plugin has to say which one - sending nothing reads
 * as a refusal.
 */
enum class CarveIncludeMode(val wireValue: String) {
    AUTO("auto"),
    ON("on"),
    OFF("off"),
    ;

    /**
     * The server's own gate (`includeOptionsFor`), spelled once here so a
     * surface that has to explain a refusal BEFORE asking - an export action
     * with nothing to bundle - cannot drift from what the server decides. The
     * server still makes the decision; this only predicts it.
     */
    fun resolvesWhen(workspaceTrusted: Boolean): Boolean = when (this) {
        OFF -> false
        ON -> true
        AUTO -> workspaceTrusted
    }
}

@State(
    name = "CarveSettings",
    storages = [Storage("carve.xml")],
)
@Service(Service.Level.PROJECT)
class CarveSettings : PersistentStateComponent<CarveSettings.State> {

    data class State(
        var renderer: CarveRenderer = CarveRenderer.CARVE_JS,
        var phpPath: String = "php",
        var phpCarveScript: String = "",
        var customCssPath: String = "",
        var nodePath: String = "",
        var pdfToolPath: String = "",
        var pdfBrowserPath: String = "",
        var includeMode: CarveIncludeMode = CarveIncludeMode.AUTO,
        var includeRoot: String = "",
        var verticalSplit: Boolean = false,
        var previewZoom: Int = 100,
        var previewRawHtml: Boolean = false,
        var lintUpgrade: Boolean = false,
        var imageFolder: String = "images",
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        val previous = verticalSplit to previewZoom
        this.state = state
        if (previous != (verticalSplit to previewZoom)) notifyViews()
    }

    private val viewListeners = mutableListOf<() -> Unit>()

    private fun notifyViews() {
        if (SwingUtilities.isEventDispatchThread()) {
            viewListeners.toList().forEach { it() }
        } else {
            SwingUtilities.invokeLater { notifyViews() }
        }
    }

    fun observeView(parent: Disposable, listener: () -> Unit) {
        viewListeners.add(listener)
        Disposer.register(parent, Disposable { viewListeners.remove(listener) })
    }

    var verticalSplit: Boolean
        get() = state.verticalSplit
        set(value) {
            if (value == verticalSplit) return
            state.verticalSplit = value
            notifyViews()
        }

    var previewZoom: Int
        get() = state.previewZoom.coerceIn(ZOOM_RANGE)
        set(value) {
            val zoom = value.coerceIn(ZOOM_RANGE)
            if (zoom == previewZoom) return
            state.previewZoom = zoom
            notifyViews()
        }

    var renderer: CarveRenderer
        get() = state.renderer
        set(value) { state.renderer = value }

    var phpPath: String
        get() = state.phpPath
        set(value) { state.phpPath = value }

    var phpCarveScript: String
        get() = state.phpCarveScript
        set(value) { state.phpCarveScript = value }

    var customCssPath: String
        get() = state.customCssPath
        set(value) { state.customCssPath = value }

    var nodePath: String
        get() = state.nodePath
        set(value) { state.nodePath = value }

    var pdfToolPath: String
        get() = state.pdfToolPath
        set(value) { state.pdfToolPath = value }

    var pdfBrowserPath: String
        get() = state.pdfBrowserPath
        set(value) { state.pdfBrowserPath = value }

    var includeMode: CarveIncludeMode
        get() = state.includeMode
        set(value) { state.includeMode = value }

    /**
     * Containment root for include resolution. EMPTY MEANS UNSET, and unset is
     * not the same as "the current directory" - see
     * `CarveLspInitializationOptions`, which omits a blank value rather than
     * forwarding it. Left unset the server uses the project root, falling back
     * to the document's own directory.
     */
    var includeRoot: String
        get() = state.includeRoot
        set(value) { state.includeRoot = value }

    /**
     * Render `=html` blocks and `{=html}` spans as HTML in the preview. Off by
     * default: the preview runs inside the IDE, and a document from an untrusted
     * source must not get markup of its own choosing into it. Honored only in a
     * trusted project, see [previewAllowsRawHtml].
     */
    var previewRawHtml: Boolean
        get() = state.previewRawHtml
        set(value) { state.previewRawHtml = value }

    var imageFolder: String
        get() = state.imageFolder
        set(value) { state.imageFolder = value }

    /** Sent to the language server as `lint.upgrade`: run the 0.1 migration rules (C2-W-156). */
    var lintUpgrade: Boolean
        get() = state.lintUpgrade
        set(value) { state.lintUpgrade = value }

    companion object {
        val ZOOM_RANGE = 50..300

        /** The preview renders raw HTML only when the user opted in AND the project is trusted. */
        fun previewAllowsRawHtml(setting: Boolean, projectTrusted: Boolean): Boolean = setting && projectTrusted

        fun getInstance(project: Project): CarveSettings =
            project.getService(CarveSettings::class.java)
    }
}
