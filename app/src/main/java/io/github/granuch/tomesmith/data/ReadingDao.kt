package io.github.granuch.tomesmith.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import io.github.granuch.tomesmith.book.BookFormat
import kotlinx.coroutines.flow.Flow

data class ReadTime(
    val bookId: Long,
    val zone: String,
    val startedAt: Long,
    val readMs: Long,
    /** For the speed: how much was read, in characters or in pages of a PDF, and the whole time it took; see [ReadingDao.paces]. */
    val length: Long = 0,
    val paceMs: Long = 0,
)

/** How much of a book was read, in characters or in pages of a PDF, and how long it took. */
data class BookPace(val bookId: Long, val format: BookFormat, val length: Long, val readMs: Long)

data class SessionTime(val id: Long, val bookId: Long, val zone: String, val startedAt: Long, val readMs: Long)

/** The whole reading history in a few numbers. */
data class ReadingSummary(val books: Int, val reading: Int, val finished: Int, val readMs: Long, val lastReadAt: Long?)

/** A place and a status that come from another reader. */
data class TransferredBook(val position: ReadingPositionEntity, val status: BookStatus)

@Dao
interface ReadingDao {
    /** All books together or none. */
    @Transaction
    suspend fun takeOver(books: List<TransferredBook>) {
        for (book in books) {
            savePosition(book.position)
            setStatus(book.position.bookId, book.status)
        }
    }

    @Query("UPDATE book SET status = :status WHERE id = :bookId")
    suspend fun setStatus(bookId: Long, status: BookStatus)

    @Query("SELECT * FROM reading_position WHERE bookId = :bookId")
    suspend fun position(bookId: Long): ReadingPositionEntity?

    @Upsert
    suspend fun savePosition(position: ReadingPositionEntity)

    /** The book to open on launch: the one read last, if its file is still there and it is not over. */
    @Query(
        """
        SELECT p.bookId FROM reading_position p JOIN book b ON b.id = p.bookId
        WHERE b.status NOT IN ('FINISHED', 'DROPPED') AND EXISTS (SELECT 1 FROM book_file f WHERE f.bookId = p.bookId)
        ORDER BY p.updatedAt DESC LIMIT 1
        """,
    )
    suspend fun lastBook(): Long?

    @Query(
        """
        SELECT (SELECT COUNT(*) FROM book) AS books,
            (SELECT COUNT(*) FROM book WHERE status = 'READING') AS reading,
            (SELECT COUNT(*) FROM book WHERE status = 'FINISHED') AS finished,
            (SELECT COALESCE(SUM(countedMs), 0) FROM page_visit) AS readMs,
            (SELECT MAX(openedAt) FROM page_visit WHERE countedMs > 0) AS lastReadAt
        """,
    )
    suspend fun summary(): ReadingSummary

    @Insert
    suspend fun startSession(session: ReadingSessionEntity): Long

    @Insert
    suspend fun addVisit(visit: PageVisitEntity): Long

    @Update
    suspend fun updateVisit(visit: PageVisitEntity)

    /**
     * Counts the whole time of a page and not only the part that counts as reading: otherwise the limit
     * for idle time would decide about the speed that it depends on. After five minutes nobody was there.
     */
    @Query(
        """
        SELECT s.bookId, b.format, SUM(v.endOffset - v.startOffset) AS length, SUM(v.shownMs) AS readMs
        FROM page_visit v JOIN reading_session s ON s.id = v.sessionId JOIN book b ON b.id = s.bookId
        WHERE v.countedMs > 0 AND v.shownMs <= 300000
        GROUP BY s.bookId
        """,
    )
    fun paces(): Flow<List<BookPace>>

    /** Removes a session with its pages. The place in the book stays. */
    @Query("DELETE FROM reading_session WHERE id = :id")
    suspend fun deleteSession(id: Long)

    /** Sessions in which something was really read. */
    @Query(
        """
        SELECT s.id, s.bookId, s.zone, s.startedAt, SUM(v.countedMs) AS readMs
        FROM reading_session s JOIN page_visit v ON v.sessionId = s.id
        GROUP BY s.id HAVING SUM(v.countedMs) > 0
        """,
    )
    fun sessionTimes(): Flow<List<SessionTime>>

    /**
     * Reading time in pieces of a quarter of an hour. Every time zone differs from UTC by whole
     * quarters, so a piece always belongs to one local day and one local hour.
     */
    @Query(
        """
        SELECT s.bookId AS bookId, s.zone AS zone, v.openedAt / 900000 * 900000 AS startedAt, SUM(v.countedMs) AS readMs,
            SUM(CASE WHEN v.shownMs <= 300000 THEN v.endOffset - v.startOffset ELSE 0 END) AS length,
            SUM(CASE WHEN v.shownMs <= 300000 THEN v.shownMs ELSE 0 END) AS paceMs
        FROM page_visit v JOIN reading_session s ON s.id = v.sessionId
        WHERE v.countedMs > 0
        GROUP BY s.bookId, s.zone, v.openedAt / 900000
        """,
    )
    fun readTimes(): Flow<List<ReadTime>>
}
