package org.markupcarve.carve.preview

import java.nio.file.Path

/** Keeps the renders of one preview in order. All but [start], [changed] and [isStale] belongs to the EDT. */
internal class CarvePreviewUpdates {
    private var started = 0
    private var shown = 0
    private var missed = false

    /** The files that changed while a render ran, each with the newest render that may have read it before. */
    private val changes = HashMap<Path, Int>()

    /** The number of a new render, which has to be taken before the text is read. */
    @Synchronized
    fun start(): Int = ++started

    /** Notes a change on disk, since what a running render includes is known only when it ends. */
    @Synchronized
    fun changed(path: Path) {
        if (started > shown) changes[path] = started
    }

    /** Whether a file that [render] [uses] may have changed after it was read. */
    @Synchronized
    fun isStale(render: Int, uses: (Path) -> Boolean): Boolean = changes.any { (path, newest) -> newest >= render && uses(path) }

    /**
     * Whether the page takes [render]: not once it shows a newer one, and not before it has loaded, when its script
     * cannot run and the update would be lost.
     */
    fun show(render: Int, pageReady: Boolean): Boolean {
        if (render <= shown) return false
        if (!pageReady) {
            miss()
            return false
        }
        loaded(render)
        return true
    }

    /** The page shows [render], with its script or as the document that it loads. */
    @Synchronized
    fun loaded(render: Int) {
        shown = render
        // A render that is older than the page is never shown.
        changes.values.removeIf { it < render }
    }

    /** Asks for a render when the page has loaded. */
    fun miss() { missed = true }

    /** Whether the page that has loaded needs a render, once. */
    fun takeMissed(): Boolean = missed.also { missed = false }
}
