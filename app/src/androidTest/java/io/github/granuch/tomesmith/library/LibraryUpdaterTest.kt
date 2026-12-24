package io.github.granuch.tomesmith.library

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookFolder
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.FakeFolder
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.LibraryScanner
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.OwnCovers
import io.github.granuch.tomesmith.settings.AppTheme
import io.github.granuch.tomesmith.settings.PageTheme
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryUpdaterTest {
    private class FakeAccess : FolderAccess {
        val folders = HashMap<String, FakeFolder>()
        val kept = LinkedHashSet<String>()

        override fun keep(folder: String, write: Boolean) {
            kept += folder
        }

        override fun release(folder: String) {
            kept -= folder
        }

        override fun has(folder: String, write: Boolean) = folder in kept

        override fun open(folder: String): BookFolder = folders.getValue(folder)

        override fun openForBackup(folder: String) = error("Not used")
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "updater-test-${System.nanoTime()}")
    private val database = AppDatabase.open(context, NAME)
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val access = FakeAccess()
    private val job = Job()
    private val indexer = BookIndexer(database.library(), CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser())
    private val updater = LibraryUpdater(
        CoroutineScope(Dispatchers.Main + job),
        settings,
        LibraryScanner(database.library(), indexer, File(directory, "tmp")),
        OwnBooks(database.library(), indexer, File(directory, "own"), { false }),
        access,
        OwnCovers(database.library(), CoverStore(File(directory, "covers"))),
    )

    private fun folder(name: String, vararg titles: String) = FakeFolder().also { folder ->
        access.folders[name] = folder
        titles.forEach { folder.put(it, "$it.fb2", "<FictionBook><description><title-info><book-title>$it</book-title></title-info></description><body><section><p>$it</p></section></body></FictionBook>") }
    }

    /** Runs [action] on the main thread, like the app does, and waits for the work it has started. */
    private fun update(action: LibraryUpdater.() -> Unit) = runBlocking {
        withContext(Dispatchers.Main) { updater.action() }
        job.children.toList().joinAll()
    }

    private fun titles() = runBlocking { database.library().books().first().map { it.title } }

    @After fun close() {
        job.cancel()
        database.close()
        context.deleteDatabase(NAME)
        directory.deleteRecursively()
    }

    @Test fun choosingAnotherFolderReplacesTheBooksAndTheAccess() = runBlocking {
        folder("one", "A", "B")
        folder("two", "C")
        update { chooseFolder("one") }
        assertEquals(listOf("A", "B"), titles())
        update { chooseFolder("two") }
        assertEquals(listOf("C"), titles())
        assertEquals("two", settings.folder.first())
        assertEquals(setOf("two"), access.kept)
        update { chooseFolder("two") }
        assertEquals(setOf("two"), access.kept)
    }

    @Test fun lostAccessIsReportedAndKeepsTheBooks() {
        folder("one", "A")
        update { chooseFolder("one") }
        access.kept.clear()
        update { refresh() }
        assertEquals(ScanState.NO_ACCESS, updater.state.value)
        assertEquals(listOf("A"), titles())
        update { chooseFolder("one") }
        assertEquals(ScanState.IDLE, updater.state.value)
    }

    @Test fun unreadableFolderIsReportedAndCanBeTriedAgain() {
        val folder = folder("one", "A")
        update { chooseFolder("one") }
        folder.broken = true
        update { refresh() }
        assertEquals(ScanState.FAILED, updater.state.value)
        assertEquals(listOf("A"), titles())
        folder.broken = false
        update { refresh() }
        assertEquals(ScanState.IDLE, updater.state.value)
    }

    @Test fun settingsDoNotEraseEachOther() = runBlocking {
        settings.setFolder("one")
        settings.setTheme(AppTheme.DARK)
        assertEquals("one", settings.folder.first())
        assertEquals(AppTheme.DARK, settings.theme.first())
    }

    @Test fun textSettingsAreSavedAndKeptInRange() = runBlocking {
        settings.updateText { it.copy(size = 23, font = TextFont.LITERATA, theme = PageTheme.PAPER, justify = false) }
        repeat(3) { settings.updateText { it.copy(size = it.size + 1) } }
        assertEquals(TextSettings(size = 26, font = TextFont.LITERATA, theme = PageTheme.PAPER, justify = false), settings.text.first())
        settings.updateText { it.copy(size = 500, margin = -3, font = TextFont.OWN) }
        assertEquals(TextSettings(size = 40, margin = 8, theme = PageTheme.PAPER, justify = false), settings.text.first())
        // A setting that an old backup does not know keeps its value.
        settings.import(JSONObject().put("theme", "DARK").put("size", 20).put("font", "COMIC"))
        assertEquals(AppTheme.DARK, settings.theme.first())
        assertEquals(TextSettings(size = 20, margin = 8, theme = PageTheme.PAPER, justify = false), settings.text.first())
    }

    @Test fun everyTextSettingReturnsFromABackup() = runBlocking {
        val changed = TextSettings(TextFont.LITERATA, null, 23, 170, 32, justify = false, hyphens = false, theme = PageTheme.BLACK, animation = false, scroll = true, volumeKeys = true, cropMargins = false, scrollPages = true)
        settings.updateText { changed }
        val saved = settings.export()
        settings.updateText { TextSettings() }
        settings.import(saved)
        assertEquals(changed, settings.text.first())
    }

    private companion object {
        const val NAME = "updater-test.db"
    }
}
