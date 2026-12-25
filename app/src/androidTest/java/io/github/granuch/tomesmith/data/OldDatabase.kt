package io.github.granuch.tomesmith.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookFormat
import java.io.File
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.assertEquals

/** Databases of earlier versions of the app, built from the schemas in Git and filled with a reading history. */
object OldDatabase {
    const val READ_MS = 90_000L

    fun create(file: File, version: Int) {
        val text = InstrumentationRegistry.getInstrumentation().context.assets.open("${AppDatabase::class.java.name}/$version.json").use { it.readBytes().decodeToString() }
        val schema = JSONObject(text).getJSONObject("database")
        val connection = BundledSQLiteDriver().open(file.path)
        try {
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                fun run(sql: String) = connection.execSQL(sql.replace("\${TABLE_NAME}", entity.getString("tableName")))
                run(entity.getString("createSql"))
                entity.optJSONArray("indices")?.let { indices -> for (k in 0 until indices.length()) run(indices.getJSONObject(k).getString("createSql")) }
            }
            schema.getJSONArray("setupQueries").let { for (i in 0 until it.length()) connection.execSQL(it.getString(i)) }
            HISTORY.trim().lines().forEach { connection.execSQL(it) }
            if (version >= 2) connection.execSQL("INSERT INTO book_correction (bookId, title, authors, authorSort, series, seriesNumber) VALUES (7, 'Исправлено', NULL, NULL, NULL, NULL)")
            connection.execSQL("PRAGMA user_version = $version")
            if (version >= 4) connection.execSQL("INSERT INTO book_encoding (bookId, encoding) VALUES (7, 'KOI8')")
            if (version >= 5) connection.execSQL("INSERT INTO version_kept (bookId) VALUES (7)")
            if (version >= 6) connection.execSQL("INSERT INTO bookmark (id, bookId, charOffset, excerpt, createdAt) VALUES (3, 7, 120, 'Бричка', 13)")
            if (version >= 7) connection.execSQL("INSERT INTO quote (id, bookId, startOffset, endOffset, text, note, createdAt) VALUES (4, 7, 120, 126, 'Бричка', 'Чья она?', 14)")
            if (version >= 8) connection.execSQL("INSERT INTO book_direction (bookId, direction) VALUES (7, 'RIGHT_TO_LEFT')")
            if (version >= 9) connection.execSQL("INSERT INTO quote (id, bookId, startOffset, endOffset, text, note, createdAt, startLetter, endLetter) VALUES (6, 7, 130, 131, 'Степь', NULL, 16, 2, 7)")
            if (version >= 10) {
                connection.execSQL("INSERT INTO favorite (bookId) VALUES (7)")
                connection.execSQL("INSERT INTO own_cover (bookId, name, picture) VALUES (7, 'own-b.webp', x'0102')")
            }
            if (version >= 11) connection.execSQL("UPDATE book_correction SET annotation = 'Другое' WHERE bookId = 7")
            if (version >= 12) connection.execSQL("INSERT INTO left_as_is (bookId) VALUES (8)")
            if (version >= 13) {
                connection.execSQL("INSERT INTO book_names (bookId, names) VALUES (7, 'егору 40')")
                // The second book was read to its end.
                connection.execSQL("INSERT INTO reading_position (bookId, charOffset, bookLength, updatedAt) VALUES (8, 0, 60, 3)")
            }
            if (version >= 14) connection.execSQL("INSERT INTO book_finish (id, bookId, finishedAt, zone) VALUES (1, 8, 2500, 'UTC')")
            if (version >= 15) connection.execSQL("INSERT INTO book_text (bookId, size) VALUES (7, 25)")
            if (version >= 3) {
                connection.execSQL("INSERT INTO shelf (id, name) VALUES (5, 'Дача')")
                connection.execSQL("INSERT INTO shelf_book (shelfId, bookId) VALUES (5, 7)")
            }
        } finally {
            connection.close()
        }
    }

    // Written by hand with the names of version 1: this is what is on the phones of the users.
    private const val HISTORY = """
        INSERT INTO series (id, name) VALUES (4, 'Повести')
        INSERT INTO author (id, name, sortName) VALUES (3, 'Антон Чехов', 'Чехов, Антон')
        INSERT INTO book (id, contentHash, format, title, language, annotation, seriesId, seriesNumber, coverFile, status, addedAt, metadataVersion) VALUES (7, 'hash', 'FB2', 'Степь', 'ru', 'О поездке', 4, 1.5, NULL, 'READING', 11, 1)
        INSERT INTO book (id, contentHash, format, title, language, annotation, seriesId, seriesNumber, coverFile, status, addedAt, metadataVersion) VALUES (8, 'gone', 'EPUB', 'Без файла', NULL, NULL, NULL, NULL, NULL, 'FINISHED', 12, 1)
        INSERT INTO book_author (bookId, authorId, position) VALUES (7, 3, 0)
        INSERT INTO book_genre (bookId, genre) VALUES (7, 'prose_classic')
        INSERT INTO book_file (documentId, bookId, name, path, size, modifiedAt, error) VALUES ('d', 7, 'a.fb2', 'Books', 100, 5, NULL)
        INSERT INTO reading_position (bookId, charOffset, bookLength, updatedAt) VALUES (7, 120, 500, 9)
        INSERT INTO reading_session (id, bookId, startedAt, zone) VALUES (1, 7, 1000, 'Europe/Kyiv')
        INSERT INTO reading_session (id, bookId, startedAt, zone) VALUES (2, 8, 2000, 'UTC')
        INSERT INTO page_visit (id, sessionId, openedAt, shownMs, countedMs, startOffset, endOffset) VALUES (1, 1, 1000, 70000, 60000, 0, 60)
        INSERT INTO page_visit (id, sessionId, openedAt, shownMs, countedMs, startOffset, endOffset) VALUES (2, 2, 2000, 30000, 30000, 0, 60)
    """

    /** Everything from [HISTORY] has to be there in the current version. */
    suspend fun check(database: AppDatabase, shelves: String? = null) {
        val book = database.library().books().first().single()
        assertEquals(
            LibraryBook(
                7, "Степь", "Антон Чехов", null, BookFormat.FB2, BookStatus.READING, 11, 120, 500, 9,
                own = false, authorSort = "Чехов, Антон", series = "Повести", seriesNumber = 1.5, genres = "prose_classic", shelves = shelves, language = "ru",
            ),
            book,
        )
        assertEquals("О поездке", database.library().book(7)?.annotation)
        assertEquals(listOf("Books/a.fb2"), database.library().filesOf(7).map { "${it.path}/${it.name}" })
        assertEquals(ReadingSummary(books = 2, reading = 1, finished = 1, readMs = READ_MS, lastReadAt = 2000), database.reading().summary())
        assertEquals(setOf(Triple(7L, "Europe/Kyiv", 60_000L), Triple(8L, "UTC", 30_000L)), database.reading().readTimes().first().map { Triple(it.bookId, it.zone, it.readMs) }.toSet())
    }
}
