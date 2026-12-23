package io.github.granuch.tomesmith.library

import android.util.Log
import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.book.isPlaceholder
import io.github.granuch.tomesmith.book.kinship
import io.github.granuch.tomesmith.book.namesIn
import io.github.granuch.tomesmith.data.BookNamesEntity
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.reader.BookOpener
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/** Finds the book of the library that uses the same names as another one. All of it happens on the phone. */
class SeriesFinder(private val library: LibraryDao, private val opener: BookOpener) {
    /** Better and better matches for [bookId], whose names are [own]. Every book is read only once, and then its names are kept. */
    fun find(bookId: Long, own: Map<String, Int>): Flow<LibraryBook> = flow {
        if (own.isEmpty()) return@flow
        val known = library.names().associate { it.bookId to read(it.names) }
        val books = library.books().first()
        val bare = withoutData(books, emptyList()).mapTo(HashSet()) { it.id }
        val others = books.filter { it.id != bookId && it.id !in bare && it.format in TEXTS }
        var best = 0.0
        // Those that are known already answer at once.
        for (book in others.sortedByDescending { it.id in known }) {
            val kin = kinship(own, known[book.id] ?: names(book.id) ?: continue)
            if (kin > best) {
                best = kin
                emit(book)
            }
        }
    }

    private suspend fun names(bookId: Long): Map<String, Int>? {
        if (library.filesOf(bookId).all { it.size > LARGEST }) return null
        return try {
            namesIn(BookText(opener.content(bookId)).lines()).also { library.saveNames(BookNamesEntity(bookId, write(it))) }
        } catch (e: IOException) {
            Log.w("SeriesFinder", "A book cannot be compared", e)
            null
        }
    }

    private companion object {
        val TEXTS = setOf(BookFormat.FB2, BookFormat.EPUB, BookFormat.TXT)

        /** Such a file consists of pictures, and copying it would take longer than anybody waits. */
        const val LARGEST = 50_000_000L

        fun write(names: Map<String, Int>) = names.entries.joinToString("\n") { "${it.key} ${it.value}" }

        fun read(text: String): Map<String, Int> = text.lines().filter { ' ' in it }.associate { it.substringBeforeLast(' ') to it.substringAfterLast(' ').toInt() }
    }
}

/** What the form gets from [kin], a book of the same series. The volume and the title are those of the book itself, as far as [clues] knows them. */
fun BookFields.like(kin: LibraryBook, clues: BookClues): BookFields = copy(
    title = clues.title ?: if (isPlaceholder(title)) kin.series ?: kin.title else title,
    authors = kin.authors.orEmpty().split(", ").joinToString("\n"),
    series = kin.series ?: series,
    number = if (kin.series == null) number else clues.volume?.let(::seriesNumber) ?: "",
)
