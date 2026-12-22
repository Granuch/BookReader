package com.bookreader.app.data

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Upsert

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
    suspend fun addVisit(visit: PageVisitEntity)
}
