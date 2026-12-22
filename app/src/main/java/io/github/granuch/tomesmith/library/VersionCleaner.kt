package io.github.granuch.tomesmith.library

import android.util.Log
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.Removal
import io.github.granuch.tomesmith.data.TransferredBook
import io.github.granuch.tomesmith.reader.BookOpener
import java.io.IOException

/** Deletes old versions of a book and hands what the user did with them on to the newest one. */
class VersionCleaner(private val library: LibraryDao, private val reading: ReadingDao, private val opener: BookOpener, private val remover: BookRemover) {
    /** Stops at the first version that cannot be deleted. Those before it are gone, and nothing about them is lost. */
    suspend fun clean(newest: Long, old: List<Long>): Removal {
        val last = old.mapNotNull { reading.position(it) }.maxByOrNull { it.updatedAt }
        // Found out before anything is deleted, because it can fail.
        val place = try {
            last?.let { placeInNewest(newest, it) }
        } catch (e: IOException) {
            Log.w("VersionCleaner", "The newest version cannot be read, so the old ones stay", e)
            return Removal.FAILED
        }
        for (id in old) {
            val result = remover.remove(id)
            if (result != Removal.DONE) return result
            library.inherit(from = id, to = newest)
            if (id == last?.bookId && place != null) reading.takeOver(listOf(TransferredBook(place, BookStatus.READING)))
        }
        return Removal.DONE
    }

    /** Only for a book in the middle of reading: a version that was read to the end says nothing about the new one. */
    private suspend fun placeInNewest(newest: Long, old: ReadingPositionEntity): ReadingPositionEntity? {
        if (library.book(old.bookId)?.status != BookStatus.READING || old.bookLength <= 0) return null
        if (library.book(newest)?.status != BookStatus.PLANNED || reading.position(newest) != null) return null
        val length = opener.measure(newest) { }?.second ?: return null
        val offset = (old.charOffset.toDouble() / old.bookLength * length).toInt().coerceIn(0, (length - 1).coerceAtLeast(0))
        return ReadingPositionEntity(newest, offset, length, old.updatedAt)
    }
}
