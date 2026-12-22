package io.github.granuch.tomesmith.library

import android.util.Log
import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.data.BookRemover
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.Removal
import io.github.granuch.tomesmith.data.TransferredBook
import io.github.granuch.tomesmith.reader.BookOpener
import java.io.IOException
import kotlinx.coroutines.flow.first

/** Deletes old versions of a book and hands what the user did with them on to the newest one. */
class VersionCleaner(
    private val library: LibraryDao,
    private val reading: ReadingDao,
    private val notes: NotesDao,
    private val opener: BookOpener,
    private val remover: BookRemover,
) {
    private class Marks(val bookmarks: List<BookmarkEntity>, val quotes: List<QuoteEntity>)

    /** Stops at the first version that cannot be deleted. Those before it are gone, and nothing about them is lost. */
    suspend fun clean(newest: Long, old: List<Long>): Removal {
        val last = old.mapNotNull { reading.position(it) }.maxByOrNull { it.updatedAt }
        // Read only when something needs it, because a large book takes a moment.
        var read: BookContent? = null
        suspend fun content() = read ?: opener.content(newest).also { read = it }
        // Found out before anything is deleted, because it can fail.
        val place: ReadingPositionEntity?
        val marks: Map<Long, Marks>
        try {
            place = last?.takeIf { hasPlaceFor(newest, it) }?.let { ReadingPositionEntity(newest, scaled(it.charOffset, it.bookLength, content().length), content().length, it.updatedAt) }
            marks = old.associateWith { id ->
                val bookmarks = notes.bookmarks(id).first()
                val quotes = notes.quotes(id).first()
                if (bookmarks.isEmpty() && quotes.isEmpty()) Marks(bookmarks, quotes) else placed(bookmarks, quotes, reading.position(id)?.bookLength, content())
            }
        } catch (e: IOException) {
            Log.w("VersionCleaner", "The newest version cannot be read, so the old ones stay", e)
            return Removal.FAILED
        }
        for (id in old) {
            val result = remover.remove(id)
            if (result != Removal.DONE) return result
            library.inherit(from = id, to = newest)
            marks.getValue(id).let { notes.move(newest, it.bookmarks, it.quotes) }
            if (id == last?.bookId && place != null) reading.takeOver(listOf(TransferredBook(place, BookStatus.READING)))
        }
        return Removal.DONE
    }

    /** Only for a book in the middle of reading: a version that was read to the end says nothing about the new one. */
    private suspend fun hasPlaceFor(newest: Long, old: ReadingPositionEntity): Boolean =
        library.book(old.bookId)?.status == BookStatus.READING && old.bookLength > 0 && library.book(newest)?.status == BookStatus.PLANNED && reading.position(newest) == null

    /** The words decide about the new places. Where they are gone, the same part of the book has to do. */
    private suspend fun placed(bookmarks: List<BookmarkEntity>, quotes: List<QuoteEntity>, oldLength: Int?, content: BookContent): Marks {
        val text = BookText(content)
        fun guess(offset: Int) = scaled(offset, oldLength ?: content.length, content.length)
        return Marks(
            bookmarks.map { it.copy(charOffset = text.locate(it.excerpt.removeSuffix("\u2026"), guess(it.charOffset))?.first ?: guess(it.charOffset)) },
            quotes.map {
                val guess = guess(it.startOffset)
                // On the page of a PDF the words are looked for when it is shown.
                if (it.startLetter != null) return@map it.copy(startOffset = guess, endOffset = guess + 1)
                val (start, end) = text.locate(it.text, guess) ?: (guess to guess)
                it.copy(startOffset = start, endOffset = end)
            },
        )
    }

    private fun scaled(offset: Int, oldLength: Int, length: Int): Int =
        if (oldLength <= 0) 0 else (offset.toDouble() / oldLength * length).toInt().coerceIn(0, (length - 1).coerceAtLeast(0))
}
