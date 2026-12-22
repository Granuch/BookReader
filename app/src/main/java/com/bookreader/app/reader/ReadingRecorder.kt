package com.bookreader.app.reader

import com.bookreader.app.data.LibraryDao
import com.bookreader.app.data.ReadingDao
import com.bookreader.app.data.ReadingPositionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Saves the progress of reading. It lives as long as the app, so that the last page is saved even
 * when the reader is already closed. All calls have to come from the main thread.
 */
class ReadingRecorder(
    private val scope: CoroutineScope,
    private val library: LibraryDao,
    private val reading: ReadingDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // The lock is fair, so pages are saved in the order in which they were shown.
    private val mutex = Mutex()

    /**
     * [offset] is the place to return to. It differs from the start of [page] when the book was only
     * opened: with another font the page starts earlier, and saving that would move the place back
     * a little every time.
     */
    fun pageShown(bookId: Long, page: Page, offset: Int, length: Int) {
        val time = now()
        scope.launch {
            mutex.withLock {
                reading.savePosition(ReadingPositionEntity(bookId, offset, length, time))
                val status = library.book(bookId)?.status ?: return@withLock
                val next = statusAfter(page, length, status)
                if (next != status) library.setStatus(bookId, next)
            }
        }
    }
}
