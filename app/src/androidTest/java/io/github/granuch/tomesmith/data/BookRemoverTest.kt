package io.github.granuch.tomesmith.data

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookRemoverTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "remover-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "library.db").path)
    private val library = database.library()
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val folder = FakeFolder()
    private val writable = HashSet<String>()
    private val access = object : FolderAccess {
        override fun keep(folder: String, write: Boolean) {
            if (write) writable += folder
        }
        override fun release(folder: String) = Unit
        override fun has(folder: String, write: Boolean) = !write || folder in writable
        override fun open(folder: String): BookFolder = this@BookRemoverTest.folder
        override fun openForBackup(folder: String) = error("Not used")
    }
    private val indexer = BookIndexer(library, CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser())
    private val own = OwnBooks(library, indexer, File(directory, "own"), { true })
    private val remover = BookRemover(library, settings, access, own)

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    private fun book(title: String) = "<FictionBook><description><title-info><book-title>$title</book-title></title-info></description><body><section><p>$title</p></section></body></FictionBook>"

    private suspend fun scan() = LibraryScanner(library, indexer, File(directory, "tmp")).scan(folder)

    private suspend fun id(title: String) = library.books().first().single { it.title == title }.id

    @Test fun deletesEveryCopyOfOneBookAndNothingElse() = runBlocking {
        settings.setFolder("folder")
        folder.put("1", "a.fb2", book("A"))
        folder.put("2", "copy.fb2", book("A"), path = "Copy")
        folder.put("3", "b.fb2", book("B"))
        scan()
        val id = id("A")
        database.reading().savePosition(ReadingPositionEntity(id, 1, 2, 7))

        assertEquals("Reading is allowed, deleting is not", Removal.NEEDS_PERMISSION, remover.remove(id))
        assertEquals(3, folder.files.size)
        assertFalse("Another folder", remover.allow("other"))
        assertTrue(writable.isEmpty())
        assertTrue(remover.allow("folder"))

        assertEquals(Removal.DONE, remover.remove(id))
        assertEquals(setOf("3"), folder.files.keys)
        assertEquals(listOf("B"), library.books().first().map { it.title })
        assertEquals("What was read is remembered", 1, database.reading().position(id)?.charOffset)
    }

    @Test fun aFileThatCannotBeDeletedStaysInTheLibrary() = runBlocking {
        settings.setFolder("folder")
        writable += "folder"
        folder.put("1", "a.fb2", book("A"))
        scan()
        folder.locked = true
        assertEquals(Removal.FAILED, remover.remove(id("A")))
        assertEquals(1, library.books().first().size)
        folder.broken = true
        assertEquals(Removal.FAILED, remover.remove(id("A")))
        assertEquals(1, library.books().first().size)
    }

    @Test fun aFileThatIsGoneAlreadyIsNoFailure() = runBlocking {
        settings.setFolder("folder")
        writable += "folder"
        folder.put("1", "a.fb2", book("A"))
        scan()
        folder.files.clear()
        assertEquals(Removal.DONE, remover.remove(id("A")))
        assertTrue(library.books().first().isEmpty())
    }

    @Test fun anOwnCopyNeedsNoFolder() = runBlocking {
        val id = own.add("a.fb2") { book("A").byteInputStream() }
        assertEquals(Removal.DONE, remover.remove(id))
        assertTrue(library.books().first().isEmpty())
        assertEquals(0, File(directory, "own").listFiles()?.size)
    }
}
