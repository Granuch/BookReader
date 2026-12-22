package io.github.granuch.tomesmith.library

import android.util.Log
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.ForeignProgress
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.TransferredBook
import io.github.granuch.tomesmith.reader.BookOpener
import java.io.IOException
import kotlinx.coroutines.flow.first

/**
 * What the user decides about. [failed] files could not be read, so nothing is known about them.
 * [missing] books were begun in the other reader, but are not in this library.
 */
data class TransferPlan(val books: List<PlannedBook>, val failed: Int, val missing: Int = 0)

/** [from] and [to] are percentages. */
data class PlannedBook(val title: String, val from: Int, val to: Int, val change: TransferredBook)

/**
 * The place of [progress] in this app, or null when there is nothing to gain: a place here that is
 * further, or a book that the user has finished or dropped here, is never touched.
 */
fun plan(book: LibraryBook, progress: ForeignProgress, length: Int): PlannedBook? {
    if (book.status == BookStatus.DROPPED || length <= 0) return null
    val finished = progress.read >= progress.total
    val offset = (progress.read.toDouble() / progress.total * length).toInt().coerceIn(0, length - 1)
    val percent = if (finished) 100 else (offset * 100L / length).toInt()
    // Two readers never agree on the exact character, so less than one percent is no progress. A book
    // finished here has 100 already.
    if (percent <= book.percent) return null
    val change = TransferredBook(
        ReadingPositionEntity(book.id, offset, length, progress.openedAt),
        if (finished) BookStatus.FINISHED else BookStatus.READING,
    )
    return PlannedBook(book.title, book.percent, percent, change)
}

/** Takes over the progress from another reader. Books are recognized by the content of their files. */
class ProgressTransfer(private val library: LibraryDao, private val reading: ReadingDao, private val opener: BookOpener) {
    /** Looks through all books and changes nothing. */
    suspend fun prepare(foreign: List<ForeignProgress>, onProgress: (done: Int, total: Int) -> Unit): TransferPlan {
        val known = foreign.associateBy { it.sha1 }
        val books = library.books().first()
        val planned = ArrayList<PlannedBook>()
        val found = HashSet<String>()
        var failed = 0
        books.forEachIndexed { i, book ->
            onProgress(i, books.size)
            try {
                val (progress, length) = opener.measure(book.id) { known[it] } ?: return@forEachIndexed
                found += progress.sha1
                plan(book, progress, length)?.let { planned += it }
            } catch (e: IOException) {
                Log.w("ProgressTransfer", "A book cannot be read", e)
                failed++
            }
        }
        return TransferPlan(planned.sortedByDescending { it.change.position.updatedAt }, failed, known.values.count { it.read > 0 && it.sha1 !in found })
    }

    suspend fun apply(plan: TransferPlan) = reading.takeOver(plan.books.map { it.change })
}
