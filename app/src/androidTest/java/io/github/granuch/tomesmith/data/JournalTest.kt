package io.github.granuch.tomesmith.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JournalTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "journal-test-${System.nanoTime()}").apply { mkdirs() }

    @After fun clean() {
        directory.deleteRecursively()
    }

    private fun quote(text: String) = QuoteEntity(bookId = 7, startOffset = text.length, endOffset = 99, text = text, note = null, createdAt = 1)

    /** What would be left of [file] if its journal were lost. */
    private suspend fun quotesWithoutJournal(file: File, name: String): List<String> {
        val copy = file.copyTo(File(directory, name))
        val database = AppDatabase.open(context, copy.path)
        return try { database.notes().quotes(7).first().map { it.text } } finally { database.close() }
    }

    @Test fun afterwardsTheMainFileHasEverythingByItself() = runBlocking {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 5)
        val database = AppDatabase.open(context, file.path)
        try {
            assertTrue(database.mergeJournal())
            database.notes().save(quote("One"))
            assertEquals("Only the journal has it", emptyList<String>(), quotesWithoutJournal(file, "before.db"))
            assertTrue(database.mergeJournal())
            assertEquals(listOf("One"), quotesWithoutJournal(file, "after.db"))
            assertEquals("Nothing old is left in the journal", 0L, File(file.path + "-wal").length())
            database.notes().save(quote("Second"))
            assertEquals("The database goes on working", listOf("One", "Second"), database.notes().quotes(7).first().map { it.text })
        } finally {
            database.close()
        }
        val again = AppDatabase.open(context, file.path)
        again.library().removeCorrection(7)
        OldDatabase.check(again, shelves = "5")
        again.close()
    }
}
