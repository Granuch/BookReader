package io.github.granuch.tomesmith.reader

/**
 * One page on the screen. The same [number] may be saved several times with a growing [shownMs],
 * because reading of one page can be interrupted. Visits with the same [session] belong together.
 */
data class Visit(
    val number: Long,
    val session: Long,
    val bookId: Long,
    val sessionStartedAt: Long,
    val openedAt: Long,
    val shownMs: Long,
    val page: Page,
    /** Whoever stays longer has put the phone down. */
    val limitMs: Long = IDLE_MS,
) {
    /** The part of the time that counts as reading. */
    val countedMs: Long
        get() = if (shownMs < SHORTEST_MS) 0 else shownMs.coerceAtMost(limitMs)

    companion object {
        /** Whoever leaves a page faster is looking for something, not reading. */
        const val SHORTEST_MS = 3_000L

        /** The limit while nobody knows how fast the user reads. The same as in KOReader. */
        const val IDLE_MS = 2 * 60_000L

        /** Three times as long as this page usually takes. [usualMs] is null while that is not known. */
        fun limitFor(usualMs: Long?): Long = usualMs?.let { (3 * it).coerceIn(30_000L, 5 * 60_000L) } ?: IDLE_MS
    }
}

/**
 * Measures how long every page is really on the screen. It only returns what has to be saved.
 * [elapsed] is a clock that nobody can set, [now] is the time of day.
 */
class PageTimer(private val elapsed: () -> Long, private val now: () -> Long) {
    private var visit: Visit? = null
    private var session = 0L
    private var sessionStartedAt = 0L
    private var sessionBook: Long? = null
    private var visits = 0L

    /** When the page became visible, or null while the reader is not on the screen. */
    private var visibleSince: Long? = null
    private var pausedAt: Long? = null
    private var visible = false

    /** A new page is on the screen. Returns the previous one. */
    fun show(bookId: Long, page: Page, limitMs: Long = Visit.IDLE_MS): Visit? {
        // The same page is reported again when only its look has changed.
        if (visit?.bookId == bookId && visit?.page == page) return null
        val finished = measured()
        if (sessionBook != bookId) startSession(bookId)
        startVisit(bookId, page, limitMs)
        return finished
    }

    fun resume() {
        if (visible) return
        visible = true
        val interrupted = visit
        val away = pausedAt?.let { elapsed() - it }
        pausedAt = null
        if (interrupted != null && away != null && away > SESSION_GAP_MS) {
            startSession(interrupted.bookId)
            startVisit(interrupted.bookId, interrupted.page, interrupted.limitMs)
        }
        visibleSince = elapsed()
    }

    /** The current page with its time until now, while it is on the screen. Goes on counting. */
    fun soFar(): Visit? = if (visible) measured() else null

    /** The screen was turned off or the reader was left. Returns the current page. */
    fun pause(): Visit? {
        if (!visible) return null
        val current = measured()
        visit = current
        visible = false
        visibleSince = null
        pausedAt = elapsed()
        return current
    }

    /** The book was closed. Returns the last page if it is not saved yet. */
    fun close(): Visit? {
        val last = pause()
        visit = null
        sessionBook = null
        pausedAt = null
        return last
    }

    private fun startSession(bookId: Long) {
        session++
        sessionBook = bookId
        sessionStartedAt = now()
    }

    private fun startVisit(bookId: Long, page: Page, limitMs: Long) {
        visit = Visit(++visits, session, bookId, sessionStartedAt, now(), 0, page, limitMs)
        visibleSince = if (visible) elapsed() else null
    }

    private fun measured(): Visit? = visit?.let { v -> v.copy(shownMs = v.shownMs + (visibleSince?.let { elapsed() - it } ?: 0)) }

    private companion object {
        /** After a longer break it is a new session, and the time belongs to the new hour. */
        const val SESSION_GAP_MS = 5 * 60_000L
    }
}
