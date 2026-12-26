package io.github.granuch.tomesmith.reader

import android.os.SystemClock
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.PageVisitEntity
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.ReadingSessionEntity
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Saves the progress and the time of reading. It lives as long as the app, so that the last page is saved even
 * when the reader is already closed. All calls have to come from the main thread.
 */
class ReadingRecorder(
    private val scope: CoroutineScope,
    private val library: LibraryDao,
    private val reading: ReadingDao,
    private val now: () -> Long = System::currentTimeMillis,
    elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private val timer = PageTimer(elapsed, now)

    // The lock is fair, so pages are saved in the order in which they were shown.
    private val mutex = Mutex()

    /**
     * [offset] is the place to return to. It differs from the start of [page] when the book was only
     * opened: with another font the page starts earlier, and saving that would move the place back
     * a little every time. After [limitMs] on one page the time does not count any more.
     * During a [visit] somebody only looks at a quote, so the place in the book and its status stay.
     */
    fun pageShown(bookId: Long, page: Page, offset: Int, length: Int, turned: Boolean, limitMs: Long = Visit.IDLE_MS, visit: Boolean = false) {
        pageRead(bookId, page, limitMs)
        if (!visit) placeReached(bookId, page, offset, length, turned)
    }

    /** Only the time: [page] is being read from now on. */
    fun pageRead(bookId: Long, page: Page, limitMs: Long) {
        save(timer.show(bookId, page, limitMs))
    }

    /** Only the place: [page] is on the screen. */
    fun placeReached(bookId: Long, page: Page, offset: Int, length: Int, turned: Boolean) {
        val time = now()
        inTurn {
            reading.savePosition(ReadingPositionEntity(bookId, offset, length, time))
            val status = library.book(bookId)?.status ?: return@inTurn
            val next = statusAfter(page, length, status, turned)
            if (next == status) return@inTurn
            if (next == BookStatus.FINISHED) reading.finish(bookId, time, ZoneId.systemDefault().id, length) else library.setStatus(bookId, next)
        }
    }

    /** The reader is on the screen and the screen is on. */
    fun resumed() = timer.resume()

    /** Saves the time at once, because Android may stop the app from now on without a warning. */
    fun paused(): Job? = save(timer.pause())

    /** Returns when everything that was read until now is saved. */
    suspend fun finishSaving() {
        save(timer.soFar())
        saving.toList().joinAll()
    }

    fun closed() {
        save(timer.close())
    }

    // Used only under the lock.
    private var savedSession: Pair<Long, Long>? = null
    private var savedVisit: Pair<Long, Long>? = null

    private fun save(visit: Visit?): Job? {
        if (visit == null) return null
        val zone = ZoneId.systemDefault().id
        return inTurn {
            val sessionId = savedSession?.takeIf { it.first == visit.session }?.second
                ?: reading.startSession(ReadingSessionEntity(bookId = visit.bookId, startedAt = visit.sessionStartedAt, zone = zone))
                    .also { savedSession = visit.session to it }
            val old = savedVisit?.takeIf { it.first == visit.number }?.second ?: 0
            val row = PageVisitEntity(old, sessionId, visit.openedAt, visit.shownMs, visit.countedMs, visit.page.start, visit.page.end)
            if (old == 0L) savedVisit = visit.number to reading.addVisit(row) else reading.updateVisit(row)
        }
    }

    /** What may not be finished yet. */
    private val saving = ArrayList<Job>()

    private fun inTurn(action: suspend () -> Unit): Job {
        saving.removeAll { it.isCompleted }
        return scope.launch { mutex.withLock { action() } }.also { saving += it }
    }
}
