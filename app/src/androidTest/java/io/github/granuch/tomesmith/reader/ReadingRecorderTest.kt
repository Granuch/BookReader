package io.github.granuch.tomesmith.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.OldDatabase
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingRecorderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "recorder-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = File(directory, "library.db").let {
        OldDatabase.create(it, version = 13)
        AppDatabase.open(context, it.path)
    }
    private val job = Job()
    private var time = 1_000_000L
    private val recorder = ReadingRecorder(CoroutineScope(Dispatchers.Main + job), database.library(), database.reading(), { time }, { time })

    @After fun close() {
        job.cancel()
        database.close()
        directory.deleteRecursively()
    }

    private fun show(start: Int, end: Int, turned: Boolean = true) = runBlocking {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { recorder.pageShown(7, Page(start, end), start, 500, turned) }
        while (job.children.any()) job.children.toList().joinAll()
        time += 20_000
    }

    private fun days() = runBlocking { database.reading().finishesOf(7).first().map { it.finishedAt } }

    @Test fun theLastPageMakesADay() {
        recorder.resumed()
        show(200, 400)
        show(400, 500, turned = false)
        assertEquals("A jump to the end is only a look", emptyList<Long>(), days())
        show(200, 400)
        val end = time
        show(400, 500)
        assertEquals(listOf(end), days())
        assertEquals(BookStatus.FINISHED, runBlocking { database.library().book(7)?.status })
        // Back to the beginning and forward again, without reading.
        show(0, 10)
        show(400, 500)
        assertEquals(listOf(end), days())
        show(0, 200)
        show(200, 400)
        val again = time
        show(400, 500)
        assertEquals(listOf(end, again), days())
    }

    /** The app is about to be replaced by a newer version. */
    @Test fun nothingIsLostWhenTheAppEndsNow() = runBlocking {
        val before = database.reading().summary().readMs
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            recorder.resumed()
            recorder.pageShown(7, Page(200, 400), 200, 500, true)
        }
        time += 20_000
        withContext(Dispatchers.Main) { recorder.finishSaving() }
        assertEquals("Everything is there, without waiting for anything else", 200 to before + 20_000, database.reading().position(7)?.charOffset to database.reading().summary().readMs)
        // The page is still on the screen when there was no update after all, and its time is not counted twice.
        time += 10_000
        withContext(Dispatchers.Main) { recorder.paused()?.join() }
        assertEquals(before + 30_000, database.reading().summary().readMs)
    }
}
