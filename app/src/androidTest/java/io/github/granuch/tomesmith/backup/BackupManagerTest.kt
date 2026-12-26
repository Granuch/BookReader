package io.github.granuch.tomesmith.backup

import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BackupFile
import io.github.granuch.tomesmith.data.BackupFolder
import io.github.granuch.tomesmith.data.BookCorrectionEntity
import io.github.granuch.tomesmith.data.BookEntity
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.CoverStore
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.OldDatabase
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.PageVisitEntity
import io.github.granuch.tomesmith.data.ReadingPositionEntity
import io.github.granuch.tomesmith.data.ReadingSessionEntity
import io.github.granuch.tomesmith.settings.AppTheme
import io.github.granuch.tomesmith.settings.BookOrder
import io.github.granuch.tomesmith.settings.LibraryGroup
import io.github.granuch.tomesmith.settings.LibraryView
import io.github.granuch.tomesmith.settings.PageRotation
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.settings.TextSettings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupManagerTest {
    /** A folder in memory. [limit] cuts files off silently, like a full memory card may do, and [bookLimit] only books. */
    private class MemoryFolder : BackupFolder {
        val files = LinkedHashMap<String, ByteArray>()
        var limit = Int.MAX_VALUE
        var bookLimit = Int.MAX_VALUE

        /** Nothing is listed, although everything is there and there is no error. */
        var silent = false
        val books get() = files.keys.filter { "-book-" in it }

        override fun list() = if (silent) emptyList() else files.keys.map { BackupFile(it, it) }
        override fun create(name: String) = BackupFile(name, name).also { files[name] = ByteArray(0) }
        override fun write(file: BackupFile): OutputStream = object : ByteArrayOutputStream() {
            override fun close() {
                files[file.name] = toByteArray().let { it.copyOf(minOf(it.size, limit, if ("-book-" in file.name) bookLimit else limit)) }
            }
        }
        override fun read(file: BackupFile): InputStream = files.getValue(file.name).inputStream()
        override fun rename(file: BackupFile, name: String): BackupFile {
            // Android does not replace a file either.
            val free = generateSequence(0) { it + 1 }.map { if (it == 0) name else "$name ($it)" }.first { it !in files }
            files[free] = files.remove(file.name)!!
            return BackupFile(free, free)
        }
        override fun delete(file: BackupFile) {
            files.remove(file.name)
        }
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "backup-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "current.db").path)
    private val pending = File(directory, "pending.db")
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val folder = MemoryFolder()
    private val kept = File(directory, "own")
    private val own = OwnBooks(database.library(), BookIndexer(database.library(), CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser()), kept, { true }, { time })
    private var allowed = true
    private var time = 1_797_900_000_000L
    private val job = Job()
    private val manager = BackupManager(
        CoroutineScope(Dispatchers.Main + job), database, settings,
        object : FolderAccess {
            override fun keep(folder: String, write: Boolean) = Unit
            override fun release(folder: String) = Unit
            override fun has(folder: String, write: Boolean) = allowed
            override fun open(folder: String) = error("Not used")
            override fun openForBackup(folder: String) = this@BackupManagerTest.folder
        },
        BackupArchive(context), own, File(directory, "tmp"), pending, { time },
    )

    @After fun close() {
        job.cancel()
        database.close()
        directory.deleteRecursively()
    }

    private fun work(action: BackupManager.() -> Unit) = runBlocking {
        manager.action()
        // Work can start more work, so wait until nothing is left.
        while (job.children.any()) job.children.toList().joinAll()
    }

    private fun read(hash: String, minutes: Int) = runBlocking {
        val book = database.library().insertBook(BookEntity(contentHash = hash, format = BookFormat.FB2, title = "Книга $hash", language = null, annotation = null, seriesId = null, seriesNumber = null, coverFile = null, status = BookStatus.READING, addedAt = 1, metadataVersion = 1))
        database.reading().savePosition(ReadingPositionEntity(book, 77, 500, time))
        val session = database.reading().startSession(ReadingSessionEntity(bookId = book, startedAt = time, zone = "UTC"))
        database.reading().addVisit(PageVisitEntity(sessionId = session, openedAt = time, shownMs = minutes * 60_000L, countedMs = minutes * 60_000L, startOffset = 0, endOffset = 5))
    }

    private fun fb2(title: String) = "<FictionBook><description><title-info><book-title>$title</book-title></title-info></description><body><section><p>Текст книги $title</p></section></body></FictionBook>".toByteArray()

    /** A book that came from another app. Returns the hash of its content. */
    private fun receive(title: String): String = runBlocking { database.library().book(own.add("$title.fb2") { fb2(title).inputStream() })!!.contentHash }

    private fun nextDay() {
        time += 86_400_000
        work { backUpNow() }
    }

    private fun prepareNewest() = runBlocking { manager.prepare(manager.list().first()) }

    @Test fun everythingReturnsFromABackup() = runBlocking {
        read("a", minutes = 30)
        settings.setTheme(AppTheme.DARK)
        settings.updateText { it.copy(size = 27, paragraphGap = 40, indent = 50, thickness = 2, letterSpacing = 3, warmth = 4, rotation = PageRotation.SIDEWAYS) }
        settings.updateLibrary { LibraryView(LibraryGroup.SERIES, BookOrder.TITLE, list = true) }
        work { chooseFolder("folder") }
        assertEquals(BackupState.IDLE, manager.state.value)
        assertEquals(time, settings.lastBackupAt.first())

        // Later there is more reading and another theme, and the user wants to go back.
        read("b", minutes = 5)
        settings.setTheme(AppTheme.LIGHT)
        settings.updateText { it.copy(size = 15) }
        settings.updateLibrary { LibraryView() }
        val prepared = prepareNewest()
        assertEquals(1, prepared.info.summary.books)
        assertEquals(30 * 60_000L, prepared.info.summary.readMs)
        assertEquals("Looking must not change anything", 2, database.reading().summary().books)
        time += 60_000
        manager.restore(prepared)

        assertEquals(AppTheme.DARK, settings.theme.first())
        assertEquals(TextSettings(size = 27, paragraphGap = 40, indent = 50, thickness = 2, letterSpacing = 3, warmth = 4, rotation = PageRotation.SIDEWAYS), settings.text.first())
        assertEquals(LibraryView(LibraryGroup.SERIES, BookOrder.TITLE, list = true), settings.library.first())
        val restored = AppDatabase.open(context, pending.path)
        assertEquals(30 * 60_000L, restored.reading().summary().readMs)
        val book = restored.library().bookByHash("a")!!
        assertEquals("Книга a", book.title)
        assertEquals(77, restored.reading().position(book.id)?.charOffset)
        restored.close()

        // The state before the restore is a backup as well.
        assertEquals(2, folder.files.size)
        assertEquals(2, prepareNewest().info.summary.books)
    }

    @Test fun theFirstBackupsHadTheThemeOnly() {
        read("a", minutes = 30)
        work { chooseFolder("folder") }
        val name = folder.files.keys.single()
        val database = java.util.zip.ZipInputStream(folder.files.getValue(name).inputStream()).use { zip ->
            while (zip.nextEntry.name != "library.db") Unit
            zip.readBytes()
        }
        folder.files[name] = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("backup.json"))
                zip.write("{\"format\":1,\"createdAt\":5,\"theme\":\"DARK\"}".toByteArray())
                zip.putNextEntry(java.util.zip.ZipEntry("library.db"))
                zip.write(database)
            }
        }.toByteArray()
        runBlocking { manager.restore(prepareNewest()) }
        assertEquals(AppTheme.DARK, runBlocking { settings.theme.first() })
    }

    @Test fun correctionsAndShelvesReturnToo() = runBlocking {
        read("a", minutes = 30)
        val id = database.library().bookByHash("a")!!.id
        database.library().saveCorrection(BookCorrectionEntity(id, title = "Исправлено"))
        val shelf = database.library().saveShelf(null, "Дача", listOf(id), setOf(id))
        work { chooseFolder("folder") }
        database.library().removeCorrection(id)
        database.library().removeShelf(shelf)
        manager.restore(prepareNewest())
        val restored = AppDatabase.open(context, pending.path)
        assertEquals("Исправлено", restored.library().title(id))
        assertEquals(true, restored.library().shownBook(id).first()?.isOn(shelf))
        assertEquals("Дача", restored.library().shelves().first().single().name)
        restored.close()
    }

    /** Version 0.1.0 had the first version of the database. */
    @Test fun aBackupOfAnOlderVersionIsBroughtUpToDate() = runBlocking {
        val old = File(directory, "old.db")
        OldDatabase.create(old, version = 1)
        work { chooseFolder("folder") }
        val name = folder.files.keys.single()
        folder.files[name] = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("backup.json"))
                zip.write("{\"format\":1,\"createdAt\":5,\"settings\":{\"theme\":\"DARK\"}}".toByteArray())
                zip.putNextEntry(java.util.zip.ZipEntry("library.db"))
                zip.write(old.readBytes())
            }
        }.toByteArray()
        val prepared = prepareNewest()
        assertEquals(OldDatabase.READ_MS, prepared.info.summary.readMs)
        manager.restore(prepared)
        val restored = AppDatabase.open(context, pending.path)
        OldDatabase.check(restored)
        restored.close()
    }

    @Test fun onlyTheLastTenAreKept() {
        folder.files["my.zip"] = ByteArray(3)
        work { chooseFolder("folder") }
        repeat(12) {
            time += 86_400_000
            work { backUpNow() }
        }
        assertEquals(11, folder.files.size)
        assertTrue("my.zip" in folder.files)
        assertEquals(backupName(time, java.time.ZoneId.systemDefault(), false), runBlocking { manager.list().first().name })
    }

    @Test fun anIncompleteCopyIsAFailureAndNotABackup() = runBlocking {
        work { chooseFolder("folder") }
        val good = manager.list()
        val saved = settings.lastBackupAt.first()
        folder.limit = 100
        time += 86_400_000
        work { backUpNow() }
        assertEquals(BackupState.FAILED, manager.state.value)
        assertEquals(good, manager.list())
        assertEquals(saved, settings.lastBackupAt.first())
        // The next success clears the state and the unfinished file.
        folder.limit = Int.MAX_VALUE
        time += 1_000
        work { backUpNow() }
        assertEquals(BackupState.IDLE, manager.state.value)
        assertEquals(2, folder.files.size)
    }

    @Test fun nothingIsRestoredWhenTheCurrentStateCannotBeSaved() {
        read("a", minutes = 30)
        work { chooseFolder("folder") }
        val prepared = prepareNewest()
        allowed = false
        assertThrows(IOException::class.java) { runBlocking { manager.restore(prepared) } }
        assertFalse(pending.exists())
    }

    @Test fun damagedAndForeignFilesAreRefused() {
        read("a", minutes = 30)
        work { chooseFolder("folder") }
        val name = folder.files.keys.single()
        val good = folder.files.getValue(name)
        folder.files[name] = "not a zip".toByteArray()
        assertThrows(NotABackupException::class.java) { prepareNewest() }
        folder.files[name] = good.copyOf(good.size / 2)
        assertThrows(NotABackupException::class.java) { prepareNewest() }
        assertThrows(NotABackupException::class.java) {
            folder.files[name] = zip("backup.json" to "{\"format\":1}", "library.db" to "this is not a database, only some text ".repeat(50))
            prepareNewest()
        }
        assertThrows(NotABackupException::class.java) {
            folder.files[name] = zip("backup.json" to "{\"format\":99}", "library.db" to "")
            prepareNewest()
        }
        folder.files[name] = good
        assertEquals(1, prepareNewest().info.summary.books)
    }

    @Test fun theAutomaticBackupWaitsForReading() {
        work { backUpIfDue() }
        assertTrue(folder.files.isEmpty())
        runBlocking { settings.setBackupFolder("folder") }
        work { backUpIfDue() }
        assertTrue(folder.files.isEmpty())
        read("a", minutes = 3)
        work { backUpIfDue() }
        work { backUpIfDue() }
        assertEquals(1, folder.files.size)
    }

    @Test fun booksThatOnlyTheAppHasReturn() = runBlocking {
        val hashes = listOf(receive("Первая"), receive("Вторая"))
        work { chooseFolder("folder") }
        assertEquals(hashes.map(::bookCopyName), folder.books)
        // Another phone: the app has nothing.
        kept.deleteRecursively()
        val prepared = prepareNewest()
        assertEquals(hashes.toSet() to emptySet<String>(), prepared.info.books to prepared.missing)
        assertFalse("Looking must not change anything", kept.exists())
        assertEquals(null, manager.restore(prepared))
        assertEquals(listOf("Первая", "Вторая").map { fb2(it).decodeToString() }, hashes.map { own.content(it)!!.readText() })
        val restored = AppDatabase.open(context, pending.path)
        OwnBooks(restored.library(), BookIndexer(restored.library(), CoverStore(File(directory, "covers")), Fb2Parser { Xml.newPullParser() }, EpubParser()), kept, { true }).tidy()
        assertEquals(setOf("Первая", "Вторая"), restored.library().books().first().map { it.title }.toSet())
        restored.close()
    }

    @Test fun theUserDecidesAgainWhenABookIsDamaged() = runBlocking {
        val (gone, damaged, good) = listOf(receive("Нет"), receive("Плохая"), receive("Хорошая"))
        work { chooseFolder("folder") }
        kept.deleteRecursively()
        folder.files.remove(bookCopyName(gone))
        folder.files[bookCopyName(damaged)] = fb2("Другая")
        val prepared = prepareNewest()
        assertEquals(setOf(gone), prepared.missing)
        val again = manager.restore(prepared)
        assertEquals(setOf(gone, damaged), again?.missing)
        assertFalse("Nothing may be replaced before the user knows", pending.exists())
        assertEquals(null, manager.restore(again!!))
        assertTrue(pending.exists())
        assertEquals(listOf(false, false, true), listOf(gone, damaged, good).map { own.content(it) != null })
    }

    @Test fun aRemovedBookStaysAsLongAsABackupNeedsIt() {
        val removed = receive("Старая")
        val stays = receive("Новая")
        work { chooseFolder("folder") }
        runBlocking { own.remove(database.library().bookByHash(removed)!!.id) }
        repeat(9) { nextDay() }
        assertEquals(setOf(bookCopyName(removed), bookCopyName(stays)), folder.books.toSet())
        nextDay()
        assertEquals("The last backup with the book is gone", listOf(bookCopyName(stays)), folder.books)
    }

    @Test fun noBookIsDeletedWhileABackupCannotBeRead() {
        val removed = receive("Старая")
        work { chooseFolder("folder") }
        runBlocking { own.remove(database.library().bookByHash(removed)!!.id) }
        repeat(9) { nextDay() }
        val damaged = runBlocking { manager.list()[4].name }
        folder.files[damaged] = "not a zip".toByteArray()
        nextDay()
        assertEquals(listOf(bookCopyName(removed)), folder.books)
        assertEquals("The backup itself is good", BackupState.IDLE, manager.state.value)
    }

    @Test fun progressIsSavedAlsoWhenThereIsNoRoomForTheBooks() = runBlocking {
        read("a", minutes = 30)
        val hash = receive("Большая")
        folder.bookLimit = 50
        work { chooseFolder("folder") }
        assertEquals(BackupState.BOOKS_FAILED, manager.state.value)
        assertEquals("Neither a whole copy nor a part of one", emptyList<String>(), folder.books)
        val prepared = prepareNewest()
        assertEquals(30 * 60_000L to setOf(hash), prepared.info.summary.readMs to emptySet<String>().plus(prepared.info.books))
        assertThrows("The current books have to be safe before a restore", IOException::class.java) { runBlocking { manager.restore(prepared) } }
        assertFalse(pending.exists())
        // Nothing was read, but the next day the app tries again.
        folder.bookLimit = Int.MAX_VALUE
        time += 86_400_000
        work { backUpIfDue() }
        assertEquals(BackupState.IDLE, manager.state.value)
        assertEquals(listOf(bookCopyName(hash)), folder.books)
        val files = folder.files.size
        time += 86_400_000
        work { backUpIfDue() }
        assertEquals("Everything is saved already", files, folder.files.size)
    }

    /** Seen on a phone on 2026-12-26. */
    @Test fun noBookIsCopiedTwiceWhenTheFolderListsNothing() = runBlocking {
        val hash = receive("Первая")
        work { chooseFolder("folder") }
        assertEquals(listOf(bookCopyName(hash)), folder.books)
        read("a", minutes = 1)
        folder.silent = true
        time += 86_400_000
        work { backUpNow() }
        assertEquals("The user is told", BackupState.BOOKS_FAILED, manager.state.value)
        assertEquals(listOf(bookCopyName(hash)), folder.books)
        assertEquals("The progress is saved all the same", 2, folder.files.size - 1)
        folder.silent = false
        time += 86_400_000
        work { backUpIfDue() }
        // Nothing was read since then, and still the books are looked after.
        work { backUpNow() }
        assertEquals(BackupState.IDLE, manager.state.value)
        assertEquals(listOf(bookCopyName(hash)), folder.books)
    }

    /** Before an update somebody waits for the answer. */
    @Test fun whoeverAsksIsToldHowItWent() = runBlocking {
        assertEquals("There is no folder", null, manager.backUpAndTell())
        assertTrue(folder.files.isEmpty())
        assertEquals(BackupState.IDLE, manager.backUpAndTell("folder"))
        assertEquals("folder", settings.backupFolder.first())
        assertEquals(1, folder.files.size)
        time += 60_000
        assertEquals(BackupState.IDLE, manager.backUpAndTell())
        assertEquals(2, folder.files.size)
        time += 60_000
        folder.limit = 100
        assertEquals(BackupState.FAILED, manager.backUpAndTell())
        folder.limit = Int.MAX_VALUE
        folder.bookLimit = 50
        receive("Large")
        assertEquals(BackupState.BOOKS_FAILED, manager.backUpAndTell())
        allowed = false
        assertEquals("The folder is not ours any more", BackupState.FAILED, manager.backUpAndTell())
    }

    /** The user has cancelled the update, but the backup is not left half done. */
    @Test fun aBackupIsFinishedAlsoWhenNobodyWaits() = runBlocking {
        settings.setBackupFolder("folder")
        val waiting = launch(Dispatchers.Main) { manager.backUpAndTell() }
        while (manager.state.value != BackupState.RUNNING && waiting.isActive) yield()
        waiting.cancel()
        while (job.children.any()) job.children.toList().joinAll()
        assertEquals(BackupState.IDLE, manager.state.value)
        assertEquals(1, manager.list().size)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        java.util.zip.ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
