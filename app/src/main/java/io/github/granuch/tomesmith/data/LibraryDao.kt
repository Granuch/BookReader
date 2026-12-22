package io.github.granuch.tomesmith.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import io.github.granuch.tomesmith.book.Author
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookMetadata
import kotlinx.coroutines.flow.Flow

/** What the library screen shows. [length] is null until the book is opened for the first time. */
data class LibraryBook(
    val id: Long,
    val title: String,
    val authors: String?,
    val coverFile: String?,
    val format: BookFormat,
    val status: BookStatus,
    val addedAt: Long,
    val charOffset: Int?,
    val length: Int?,
    val lastReadAt: Long?,
    /** The app keeps a copy of its own, so the book can be removed from the library. */
    val own: Boolean = false,
    /** The first author in the form for alphabetical lists. */
    val authorSort: String? = null,
    val series: String? = null,
    val seriesNumber: Double? = null,
)

data class BrokenFile(val name: String, val path: String, val error: BookError)

data class BookCoverFile(val id: Long, val coverFile: String)

private const val BOOK_COLUMNS = """
    SELECT b.id, b.title, b.coverFile, b.format, b.status, b.addedAt,
        (SELECT group_concat(name, ', ') FROM (
            SELECT a.name AS name FROM book_author ba JOIN author a ON a.id = ba.authorId
            WHERE ba.bookId = b.id ORDER BY ba.position)) AS authors,
        p.charOffset AS charOffset, p.bookLength AS length, p.updatedAt AS lastReadAt,
        EXISTS (SELECT 1 FROM book_file o WHERE o.bookId = b.id AND o.documentId LIKE '$OWN_PREFIX%') AS own,
        (SELECT a.sortName FROM book_author ba JOIN author a ON a.id = ba.authorId WHERE ba.bookId = b.id ORDER BY ba.position LIMIT 1) AS authorSort,
        (SELECT s.name FROM series s WHERE s.id = b.seriesId) AS series, b.seriesNumber
    FROM book b LEFT JOIN reading_position p ON p.bookId = b.id
"""

@Dao
interface LibraryDao {
    @Query("$BOOK_COLUMNS WHERE EXISTS (SELECT 1 FROM book_file f WHERE f.bookId = b.id) ORDER BY COALESCE(p.updatedAt, 0) DESC, b.addedAt DESC, b.title")
    fun books(): Flow<List<LibraryBook>>

    /** Books with recorded time, also those whose file is gone. */
    @Query("$BOOK_COLUMNS WHERE EXISTS (SELECT 1 FROM reading_session s WHERE s.bookId = b.id)")
    fun readBooks(): Flow<List<LibraryBook>>

    @Query("SELECT name, path, error FROM book_file WHERE error IS NOT NULL ORDER BY path, name")
    fun brokenFiles(): Flow<List<BrokenFile>>

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun book(id: Long): BookEntity?

    @Query("SELECT * FROM book_file WHERE bookId = :bookId")
    suspend fun filesOf(bookId: Long): List<BookFileEntity>

    @Query("SELECT * FROM book_file")
    suspend fun files(): List<BookFileEntity>

    @Query("SELECT * FROM book WHERE contentHash = :hash")
    suspend fun bookByHash(hash: String): BookEntity?

    @Query("SELECT id, coverFile FROM book WHERE coverFile IS NOT NULL")
    suspend fun covers(): List<BookCoverFile>

    @Query("SELECT id FROM book WHERE metadataVersion < :version")
    suspend fun booksWithOldMetadata(version: Int): List<Long>

    @Upsert
    suspend fun saveFile(file: BookFileEntity)

    @Query("DELETE FROM book_file WHERE documentId IN (:documentIds)")
    suspend fun removeFiles(documentIds: List<String>)

    @Query("DELETE FROM book_file")
    suspend fun removeAllFiles()

    @Query("UPDATE book SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: BookStatus)

    /** Adds the book, or refreshes what the file says about it, and links the file to it. */
    @Transaction
    suspend fun saveBook(book: BookEntity, metadata: BookMetadata, file: BookFileEntity): Long {
        val seriesId = metadata.series?.let { seriesId(it.name) ?: insertSeries(SeriesEntity(name = it.name)) }
        val existing = bookByHash(book.contentHash)
        val id = if (existing == null) {
            insertBook(book.copy(seriesId = seriesId))
        } else {
            updateMetadata(existing.id, book.title, book.language, book.annotation, seriesId, book.seriesNumber, book.coverFile, book.metadataVersion)
            existing.id
        }
        clearAuthors(id)
        metadata.authors.distinctBy(Author::name).forEachIndexed { position, author ->
            val authorId = authorId(author.name) ?: insertAuthor(AuthorEntity(name = author.name, sortName = author.sortName))
            insertBookAuthor(BookAuthorEntity(id, authorId, position))
        }
        clearGenres(id)
        metadata.genres.distinct().forEach { insertGenre(BookGenreEntity(id, it)) }
        saveFile(file.copy(bookId = id, error = null))
        return id
    }

    @Insert
    suspend fun insertBook(book: BookEntity): Long

    @Query(
        """
        UPDATE book SET title = :title, language = :language, annotation = :annotation, seriesId = :seriesId,
            seriesNumber = :seriesNumber, coverFile = :coverFile, metadataVersion = :version
        WHERE id = :id
        """,
    )
    suspend fun updateMetadata(
        id: Long, title: String, language: String?, annotation: String?, seriesId: Long?, seriesNumber: Double?, coverFile: String?, version: Int,
    )

    @Query("SELECT id FROM series WHERE name = :name")
    suspend fun seriesId(name: String): Long?

    @Insert
    suspend fun insertSeries(series: SeriesEntity): Long

    @Query("SELECT id FROM author WHERE name = :name")
    suspend fun authorId(name: String): Long?

    @Insert
    suspend fun insertAuthor(author: AuthorEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookAuthor(link: BookAuthorEntity)

    @Query("DELETE FROM book_author WHERE bookId = :bookId")
    suspend fun clearAuthors(bookId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGenre(genre: BookGenreEntity)

    @Query("DELETE FROM book_genre WHERE bookId = :bookId")
    suspend fun clearGenres(bookId: Long)
}
