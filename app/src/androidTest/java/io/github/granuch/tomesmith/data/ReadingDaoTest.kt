package io.github.granuch.tomesmith.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "reading-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = run {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 1)
        AppDatabase.open(context, file.path)
    }
    private val reading = database.reading()

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    @Test fun sessionsHaveTheirTimeAndEmptyOnesAreLeftOut() = runBlocking {
        // A page that was only leafed through does not count.
        val leafed = reading.startSession(ReadingSessionEntity(bookId = 7, startedAt = 3000, zone = "UTC"))
        reading.addVisit(PageVisitEntity(sessionId = leafed, openedAt = 3000, shownMs = 900, countedMs = 0, startOffset = 0, endOffset = 50))
        reading.addVisit(PageVisitEntity(sessionId = 1, openedAt = 90_000, shownMs = 5_000, countedMs = 5_000, startOffset = 60, endOffset = 120))
        reading.startSession(ReadingSessionEntity(bookId = 7, startedAt = 4000, zone = "UTC"))
        assertEquals(
            setOf(SessionTime(1, 7, "Europe/Kyiv", 1000, 65_000), SessionTime(2, 8, "UTC", 2000, 30_000)),
            reading.sessionTimes().first().toSet(),
        )
    }
}
