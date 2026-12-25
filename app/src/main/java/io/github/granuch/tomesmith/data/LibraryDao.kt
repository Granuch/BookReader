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
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.TextEncoding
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
    /** Codes or names as they are in the file, one in every line. */
    val genres: String? = null,
    /** Ids of the shelves, one in every line. */
    val shelves: String? = null,
    /** As it is in the file, for example "en" or "ru-RU". */
    val language: String? = null,
    val favorite: Boolean = false,
) {
    fun isOn(shelfId: Long): Boolean = shelves != null && shelfId.toString() in shelves.lines()
}

data class BrokenFile(val name: String, val path: String, val error: BookError)

data class BookCoverFile(val id: Long, val coverFile: String)

/** What tells versions of one book from different books, as it is in the files. */
data class VersionFacts(
    val id: Long,
    val format: BookFormat,
    val title: String,
    val authors: String?,
    val seriesNumber: Double?,
    val identifier: String?,
    val modifiedAt: Long,
    /** The user wants to keep this version. */
    val kept: Boolean = false,
)

/** What the file itself says, without the corrections. [authors] has one name in every line. */
data class FileMetadata(val title: String, val authors: String?, val series: String?, val seriesNumber: Double?, val annotation: String? = null)

/** The corrections made by hand go before what the file says. */
private const val BOOK_COLUMNS = """
    SELECT b.id, COALESCE(c.title, b.title) AS title, COALESCE((SELECT o.name FROM own_cover o WHERE o.bookId = b.id), b.coverFile) AS coverFile,
        EXISTS (SELECT 1 FROM favorite f WHERE f.bookId = b.id) AS favorite, b.format, b.status, b.addedAt, b.language,
        CASE WHEN c.authors IS NOT NULL THEN NULLIF(replace(c.authors, char(10), ', '), '') ELSE (SELECT group_concat(name, ', ') FROM (
            SELECT a.name AS name FROM book_author ba JOIN author a ON a.id = ba.authorId
            WHERE ba.bookId = b.id ORDER BY ba.position)) END AS authors,
        p.charOffset AS charOffset, p.bookLength AS length, p.updatedAt AS lastReadAt,
        EXISTS (SELECT 1 FROM book_file o WHERE o.bookId = b.id AND o.documentId LIKE '$OWN_PREFIX%') AS own,
        CASE WHEN c.authors IS NOT NULL THEN c.authorSort
            ELSE (SELECT a.sortName FROM book_author ba JOIN author a ON a.id = ba.authorId WHERE ba.bookId = b.id ORDER BY ba.position LIMIT 1) END AS authorSort,
        CASE WHEN c.series IS NOT NULL THEN NULLIF(c.series, '') ELSE (SELECT s.name FROM series s WHERE s.id = b.seriesId) END AS series,
        CASE WHEN c.series IS NOT NULL THEN c.seriesNumber ELSE b.seriesNumber END AS seriesNumber,
        (SELECT group_concat(g.genre, char(10)) FROM book_genre g WHERE g.bookId = b.id) AS genres,
        (SELECT group_concat(h.shelfId, char(10)) FROM shelf_book h WHERE h.bookId = b.id) AS shelves
    FROM book b LEFT JOIN reading_position p ON p.bookId = b.id LEFT JOIN book_correction c ON c.bookId = b.id
"""

@Dao
interface LibraryDao {
    @Query("$BOOK_COLUMNS WHERE EXISTS (SELECT 1 FROM book_file f WHERE f.bookId = b.id) ORDER BY COALESCE(p.updatedAt, 0) DESC, b.addedAt DESC, b.title")
    fun books(): Flow<List<LibraryBook>>

    /** Books with recorded time or a day when they were finished, also those whose file is gone. */
    @Query("$BOOK_COLUMNS WHERE EXISTS (SELECT 1 FROM reading_session s WHERE s.bookId = b.id) OR EXISTS (SELECT 1 FROM book_finish e WHERE e.bookId = b.id)")
    fun readBooks(): Flow<List<LibraryBook>>

    /** Books with quotes, also those whose file is gone. */
    @Query("$BOOK_COLUMNS WHERE EXISTS (SELECT 1 FROM quote q WHERE q.bookId = b.id)")
    fun quotedBooks(): Flow<List<LibraryBook>>

    @Query("SELECT name, path, error FROM book_file WHERE error IS NOT NULL ORDER BY path, name")
    fun brokenFiles(): Flow<List<BrokenFile>>

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun book(id: Long): BookEntity?

    /** The book as the library shows it, with the corrections. */
    @Query("$BOOK_COLUMNS WHERE b.id = :id")
    fun shownBook(id: Long): Flow<LibraryBook?>

    @Query("SELECT * FROM book WHERE id = :id")
    fun bookChanges(id: Long): Flow<BookEntity?>

    @Query("SELECT * FROM book_file WHERE bookId = :bookId ORDER BY path, name")
    fun fileChanges(bookId: Long): Flow<List<BookFileEntity>>

    @Query("SELECT COALESCE((SELECT c.title FROM book_correction c WHERE c.bookId = b.id), b.title) FROM book b WHERE b.id = :id")
    suspend fun title(id: Long): String?

    @Query(
        """
        SELECT b.title, b.seriesNumber, b.annotation, (SELECT s.name FROM series s WHERE s.id = b.seriesId) AS series,
            (SELECT group_concat(name, char(10)) FROM (
                SELECT a.name AS name FROM book_author ba JOIN author a ON a.id = ba.authorId
                WHERE ba.bookId = b.id ORDER BY ba.position)) AS authors
        FROM book b WHERE b.id = :id
        """,
    )
    suspend fun fileMetadata(id: Long): FileMetadata?

    @Query("SELECT * FROM book_correction WHERE bookId = :bookId")
    suspend fun correction(bookId: Long): BookCorrectionEntity?

    /** What the book is about, with the correction. */
    @Query("SELECT NULLIF(COALESCE((SELECT c.annotation FROM book_correction c WHERE c.bookId = b.id), b.annotation), '') FROM book b WHERE b.id = :bookId")
    fun annotationChanges(bookId: Long): Flow<String?>

    @Upsert
    suspend fun saveCorrection(correction: BookCorrectionEntity)

    @Query("DELETE FROM book_correction WHERE bookId = :bookId")
    suspend fun removeCorrection(bookId: Long)

    @Query(
        """
        SELECT b.id, b.format, b.title, b.seriesNumber, b.identifier,
            (SELECT group_concat(name, ', ') FROM (
                SELECT a.name AS name FROM book_author ba JOIN author a ON a.id = ba.authorId
                WHERE ba.bookId = b.id ORDER BY ba.position)) AS authors,
            (SELECT MAX(f.modifiedAt) FROM book_file f WHERE f.bookId = b.id) AS modifiedAt,
            EXISTS (SELECT 1 FROM version_kept k WHERE k.bookId = b.id) AS kept
        FROM book b WHERE EXISTS (SELECT 1 FROM book_file f WHERE f.bookId = b.id)
        """,
    )
    fun versionFacts(): Flow<List<VersionFacts>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun keepVersions(versions: List<VersionKeptEntity>)

    /** Puts the book [to] on the shelves of [from] and gives it the corrections, the direction and the look, unless it has its own. */
    @Transaction
    suspend fun inherit(from: Long, to: Long) {
        inheritShelves(from, to)
        inheritDirection(from, to)
        inheritFavorite(from, to)
        inheritCover(from, to)
        inheritLeftAsIs(from, to)
        moveFinishes(from, to)
        if (bookText(to) == null) bookText(from)?.let { saveBookText(it.copy(bookId = to)) }
        if (correction(to) == null) correction(from)?.let { saveCorrection(it.copy(bookId = to)) }
    }

    @Query("INSERT OR IGNORE INTO shelf_book (shelfId, bookId) SELECT shelfId, :to FROM shelf_book WHERE bookId = :from")
    suspend fun inheritShelves(from: Long, to: Long)

    @Query("INSERT OR IGNORE INTO favorite (bookId) SELECT :to FROM favorite WHERE bookId = :from")
    suspend fun inheritFavorite(from: Long, to: Long)

    @Query("INSERT OR IGNORE INTO own_cover (bookId, name, picture) SELECT :to, name, picture FROM own_cover WHERE bookId = :from")
    suspend fun inheritCover(from: Long, to: Long)

    @Query("INSERT OR IGNORE INTO left_as_is (bookId) SELECT :to FROM left_as_is WHERE bookId = :from")
    suspend fun inheritLeftAsIs(from: Long, to: Long)

    /** Moved and not copied, or the statistics would count the book twice. */
    @Query("UPDATE book_finish SET bookId = :to WHERE bookId = :from")
    suspend fun moveFinishes(from: Long, to: Long)

    @Query("INSERT OR IGNORE INTO left_as_is (bookId) VALUES (:bookId)")
    suspend fun leaveAsIs(bookId: Long)

    @Query("SELECT * FROM book_names")
    suspend fun names(): List<BookNamesEntity>

    @Upsert
    suspend fun saveNames(names: BookNamesEntity)

    @Query("SELECT bookId FROM left_as_is")
    fun leftAsIs(): Flow<List<Long>>

    @Query("INSERT OR IGNORE INTO favorite (bookId) VALUES (:bookId)")
    suspend fun addFavorite(bookId: Long)

    @Query("DELETE FROM favorite WHERE bookId = :bookId")
    suspend fun removeFavorite(bookId: Long)

    @Upsert
    suspend fun saveOwnCover(cover: OwnCoverEntity)

    @Query("DELETE FROM own_cover WHERE bookId = :bookId")
    suspend fun removeOwnCover(bookId: Long)

    @Query("SELECT EXISTS (SELECT 1 FROM own_cover WHERE bookId = :bookId)")
    suspend fun hasOwnCover(bookId: Long): Boolean

    @Query("SELECT bookId AS id, name AS coverFile FROM own_cover")
    suspend fun ownCovers(): List<BookCoverFile>

    @Query("SELECT picture FROM own_cover WHERE bookId = :bookId")
    suspend fun ownPicture(bookId: Long): ByteArray?

    /** Null while the encoding is found out by the app. */
    @Query("SELECT encoding FROM book_encoding WHERE bookId = :bookId")
    fun encodingChanges(bookId: Long): Flow<TextEncoding?>

    @Query("SELECT encoding FROM book_encoding WHERE bookId = :bookId")
    suspend fun encoding(bookId: Long): TextEncoding?

    @Upsert
    suspend fun saveEncoding(encoding: BookEncodingEntity)

    @Query("DELETE FROM book_encoding WHERE bookId = :bookId")
    suspend fun removeEncoding(bookId: Long)

    /** Null while the user has not chosen one. */
    @Query("SELECT direction FROM book_direction WHERE bookId = :bookId")
    suspend fun direction(bookId: Long): ReadingDirection?

    @Upsert
    suspend fun saveDirection(direction: BookDirectionEntity)

    @Query("INSERT OR IGNORE INTO book_direction (bookId, direction) SELECT :to, direction FROM book_direction WHERE bookId = :from")
    suspend fun inheritDirection(from: Long, to: Long)

    /** Null while the book looks like all others. */
    @Query("SELECT * FROM book_text WHERE bookId = :bookId")
    fun bookTextChanges(bookId: Long): Flow<BookTextEntity?>

    @Query("SELECT * FROM book_text WHERE bookId = :bookId")
    suspend fun bookText(bookId: Long): BookTextEntity?

    @Upsert
    suspend fun saveBookText(text: BookTextEntity)

    @Query("DELETE FROM book_text WHERE bookId = :bookId")
    suspend fun removeBookText(bookId: Long)

    @Query("SELECT * FROM shelf")
    fun shelves(): Flow<List<ShelfEntity>>

    /**
     * Saves the name and the books of a shelf, or makes a new one when [id] is null. Only the books in
     * [shown] are touched: one whose file is gone at the moment stays on its shelf. Returns the id.
     */
    @Transaction
    suspend fun saveShelf(id: Long?, name: String, shown: Collection<Long>, chosen: Set<Long>): Long {
        val shelf = if (id == null) insertShelf(ShelfEntity(name = name)) else id.also { renameShelf(it, name) }
        for (book in shown) if (book in chosen) putOnShelf(ShelfBookEntity(shelf, book)) else takeFromShelf(shelf, book)
        return shelf
    }

    @Insert
    suspend fun insertShelf(shelf: ShelfEntity): Long

    @Query("UPDATE shelf SET name = :name WHERE id = :id")
    suspend fun renameShelf(id: Long, name: String)

    /** The books themselves stay in the library. */
    @Query("DELETE FROM shelf WHERE id = :id")
    suspend fun removeShelf(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun putOnShelf(link: ShelfBookEntity)

    @Query("DELETE FROM shelf_book WHERE shelfId = :shelfId AND bookId = :bookId")
    suspend fun takeFromShelf(shelfId: Long, bookId: Long)

    @Query("SELECT sortName FROM author WHERE name = :name")
    suspend fun sortName(name: String): String?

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
            updateMetadata(existing.id, book.title, book.language, book.annotation, seriesId, book.seriesNumber, book.coverFile, book.metadataVersion, book.identifier)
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
            seriesNumber = :seriesNumber, coverFile = :coverFile, metadataVersion = :version, identifier = :identifier
        WHERE id = :id
        """,
    )
    suspend fun updateMetadata(
        id: Long, title: String, language: String?, annotation: String?, seriesId: Long?, seriesNumber: Double?, coverFile: String?, version: Int, identifier: String?,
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
