package org.markupcarve.carve.preview

import java.nio.file.Path

/** Keeps the renders of one preview in order. What is not synchronized belongs to the EDT. */
internal class CarvePreviewUpdates {
    private var started = 0
    private var shown = 0
    private var missed = false
    private val unfinished = HashSet<Int>()

    /** The files that changed while a render ran, each with the newest render that may have read it before. */
    private val changes = HashMap<Path, Int>()

    val running: Boolean @Synchronized get() = unfinished.isNotEmpty()

    /** The number of a new render, which has to be taken before the text is read. */
    @Synchronized
    fun start(): Int = (++started).also(unfinished::add)

    /** Notes changes on disk, since what a running render includes is known only when it ends. */
    @Synchronized
    fun changed(paths: Collection<Path>) {
        if (unfinished.isNotEmpty()) paths.forEach { changes[it] = started }
    }

    /** Ends [render], shown or not, and returns the files that may have changed after it read them. */
    @Synchronized
    fun finish(render: Int): Set<Path> {
        if (!unfinished.remove(render)) return emptySet()
        val late = changes.filterValues { it >= render }.keys
        val oldest = unfinished.minOrNull()
        changes.values.removeIf { oldest == null || it < oldest }
        return late
    }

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
    fun loaded(render: Int) { shown = render }

    /** Asks for a render when the page has loaded. */
    fun miss() { missed = true }

    /** Whether the page that has loaded needs a render, once. */
    fun takeMissed(): Boolean = missed.also { missed = false }
}
