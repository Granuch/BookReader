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
}
