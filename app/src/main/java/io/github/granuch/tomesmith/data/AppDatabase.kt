package io.github.granuch.tomesmith.data

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers

@Database(
    version = 13,
    entities = [
        BookEntity::class, BookFileEntity::class, AuthorEntity::class, BookAuthorEntity::class, SeriesEntity::class,
        BookGenreEntity::class, ReadingPositionEntity::class, ReadingSessionEntity::class, PageVisitEntity::class,
        BookCorrectionEntity::class, ShelfEntity::class, ShelfBookEntity::class, BookEncodingEntity::class, VersionKeptEntity::class,
        BookmarkEntity::class, QuoteEntity::class, BookDirectionEntity::class,
        FavoriteEntity::class, OwnCoverEntity::class, LeftAsIsEntity::class, BookNamesEntity::class,
    ],
    // Room writes these from the schemas in Git. A schema that was released must never change.
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao

    abstract fun reading(): ReadingDao

    abstract fun notes(): NotesDao

    companion object {
        private const val NAME = "library.db"

        /** A restored database that waits for the next start. */
        fun pendingRestore(context: Context): File = File(context.getDatabasePath(NAME).path + ".restored")

        /**
         * Puts a restored database in place. Has to be called before the database is opened. When it
         * is interrupted, the restored file is still there and the next start repeats it.
         */
        fun finishRestore(context: Context) {
            val restored = pendingRestore(context)
            if (!restored.exists()) return
            val current = context.getDatabasePath(NAME)
            // These belong to the old database and would damage the new one.
            listOf("-wal", "-shm", "-journal").forEach { File(current.path + it).delete() }
            if (!restored.renameTo(current)) throw IOException("Cannot put the restored database in place")
        }

        /** There is no destructive fallback on purpose: a missing migration must fail, not erase statistics. */
        fun open(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder<AppDatabase>(context, name)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
