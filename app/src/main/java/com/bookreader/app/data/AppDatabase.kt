package com.bookreader.app.data

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

@Database(
    version = 1,
    entities = [
        BookEntity::class, BookFileEntity::class, AuthorEntity::class, BookAuthorEntity::class, SeriesEntity::class,
        BookGenreEntity::class, ReadingPositionEntity::class, ReadingSessionEntity::class, PageVisitEntity::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao

    abstract fun reading(): ReadingDao

    companion object {
        /** There is no destructive fallback on purpose: a missing migration must fail, not erase statistics. */
        fun open(context: Context, name: String = "library.db"): AppDatabase =
            Room.databaseBuilder<AppDatabase>(context, name)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
