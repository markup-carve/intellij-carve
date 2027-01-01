package org.markupcarve.carve.preview

import java.util.concurrent.atomic.AtomicInteger

/** Keeps the renders of one preview in order. All but [start] belongs to the EDT. */
internal class CarvePreviewUpdates {
    private val started = AtomicInteger()
    private var shown = 0
    private var missed = false

    /** The number of a new render, which has to be taken before the text is read. */
    fun start(): Int = started.incrementAndGet()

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
        shown = render
        return true
    }

    /** Asks for a render when the page has loaded. */
    fun miss() { missed = true }

    /** Whether the page that has loaded needs a render, once. */
    fun takeMissed(): Boolean = missed.also { missed = false }
}
