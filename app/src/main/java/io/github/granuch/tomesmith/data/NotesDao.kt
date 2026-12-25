package io.github.granuch.tomesmith.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

/** What the user leaves in the books. */
@Dao
interface NotesDao {
    /** In the order of the book. */
    @Query("SELECT * FROM bookmark WHERE bookId = :bookId ORDER BY charOffset")
    fun bookmarks(bookId: Long): Flow<List<BookmarkEntity>>

    /**
     * Puts [bookmark] on the page that ends before [end], or takes away what is there. With another font a
     * page may hold several old bookmarks; they go together, because the page shows only one.
     */
    @Transaction
    suspend fun toggle(bookmark: BookmarkEntity, end: Int) {
        if (removeBookmarks(bookmark.bookId, bookmark.charOffset, end) == 0) add(bookmark)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmark WHERE bookId = :bookId AND charOffset >= :start AND charOffset < :end")
    suspend fun removeBookmarks(bookId: Long, start: Int, end: Int): Int

    @Query("DELETE FROM bookmark WHERE id = :id")
    suspend fun removeBookmark(id: Long)

    /** In the order of the book. */
    @Query("SELECT * FROM quote WHERE bookId = :bookId ORDER BY startOffset, startLetter, endOffset, endLetter")
    fun quotes(bookId: Long): Flow<List<QuoteEntity>>

    /** Marking the same words twice makes one quote, in the color of the last time. A note that is already there is never replaced. */
    @Transaction
    suspend fun save(quote: QuoteEntity) {
        val same = sameQuotes(quote.bookId, quote.startOffset, quote.endOffset, quote.startLetter, quote.endLetter)
        val free = same.firstOrNull { it.note == null }
        when {
            same.isEmpty() || quote.note != null && free == null -> add(quote)
            quote.note != null && free != null -> setNote(free.id, quote.note)
            else -> same.forEach { setColor(it.id, quote.color) }
        }
    }

    @Query("SELECT * FROM quote WHERE bookId = :bookId AND startOffset = :start AND endOffset = :end AND startLetter IS :startLetter AND endLetter IS :endLetter")
    suspend fun sameQuotes(bookId: Long, start: Int, end: Int, startLetter: Int?, endLetter: Int?): List<QuoteEntity>

    @Insert
    suspend fun add(quote: QuoteEntity)

    @Query("UPDATE quote SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String?)

    @Query("UPDATE quote SET color = :color WHERE id = :id")
    suspend fun setColor(id: Long, color: QuoteColor)

    @Query("DELETE FROM quote WHERE id = :id")
    suspend fun removeQuote(id: Long)

    @Query("SELECT * FROM quote ORDER BY startOffset, startLetter, endOffset, endLetter")
    fun allQuotes(): Flow<List<QuoteEntity>>

    /** What another version of the book takes over, already with its new places. */
    @Transaction
    suspend fun move(to: Long, bookmarks: List<BookmarkEntity>, quotes: List<QuoteEntity>) {
        for (bookmark in bookmarks) {
            removeBookmark(bookmark.id)
            // The page may have one already.
            add(bookmark.copy(bookId = to))
        }
        for (quote in quotes) place(quote.id, to, quote.startOffset, quote.endOffset)
    }

    @Query("UPDATE quote SET bookId = :bookId, startOffset = :start, endOffset = :end WHERE id = :id")
    suspend fun place(id: Long, bookId: Long, start: Int, end: Int)
}
