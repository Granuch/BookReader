package com.bookreader.app.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

data class ReadTime(val bookId: Long, val zone: String, val startedAt: Long, val readMs: Long)

@Dao
interface ReadingDao {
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

    @Insert
    suspend fun startSession(session: ReadingSessionEntity): Long

    @Insert
    suspend fun addVisit(visit: PageVisitEntity): Long

    @Update
    suspend fun updateVisit(visit: PageVisitEntity)

    /**
     * Reading time in pieces of a quarter of an hour. Every time zone differs from UTC by whole
     * quarters, so a piece always belongs to one local day and one local hour.
     */
    @Query(
        """
        SELECT s.bookId AS bookId, s.zone AS zone, v.openedAt / 900000 * 900000 AS startedAt, SUM(v.countedMs) AS readMs
        FROM page_visit v JOIN reading_session s ON s.id = v.sessionId
        WHERE v.countedMs > 0
        GROUP BY s.bookId, s.zone, v.openedAt / 900000
        """,
    )
    fun readTimes(): Flow<List<ReadTime>>
}
