package io.github.granuch.tomesmith.backup

import android.database.SQLException
import android.util.Log
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BackupFile
import io.github.granuch.tomesmith.data.BackupFolder
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.ownHash
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class BackupState {
    IDLE,
    RUNNING,
    FAILED,

    /** Progress and statistics are saved, but not every book that only the app has. */
    BOOKS_FAILED,
}

/**
 * A backup that was checked and waits for the user's decision. [missing] are those of its books whose content is
 * neither in the backup folder nor on this phone.
 */
class PreparedRestore(val info: BackupInfo, internal val database: File, val missing: Set<String> = emptySet())

private class BooksNotSavedException(cause: IOException) : IOException("Not every book was saved", cause)

/** Makes backups, keeps the last ten and restores them. */
class BackupManager(
    private val scope: CoroutineScope,
    private val database: AppDatabase,
    private val settings: SettingsStore,
    private val access: FolderAccess,
    private val archive: BackupArchive,
    private val books: OwnBooks,
    private val temporary: File,
    /** The database that replaces the current one at the next start; see `AppDatabase.finishRestore`. */
    private val pending: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(BackupState.IDLE)
    val state: StateFlow<BackupState> = _state.asStateFlow()
    private val mutex = Mutex()

    fun chooseFolder(folder: String) {
        scope.launch { backUpInto(folder) }
    }

    private suspend fun backUpInto(folder: String): BackupState {
        access.keep(folder, write = true)
        val old = settings.backupFolder.first()
        settings.setBackupFolder(folder)
        if (old != null && old != folder && old != settings.folder.first()) access.release(old)
        return backUp()
    }

    /**
     * Makes a backup for somebody who has to know how it went, for example before an update. A [newFolder] is chosen
     * first, as in the settings. Null when there is no folder. The backup is finished even when nobody waits for it any more.
     */
    suspend fun backUpAndTell(newFolder: String? = null): BackupState? = scope.async {
        when {
            newFolder != null -> backUpInto(newFolder)
            settings.backupFolder.first() == null -> null
            else -> backUp()
        }
    }.await()

    fun backUpNow() {
        scope.launch { backUp() }
    }

    /** Called when the app is opened and when a book is left. */
    fun backUpIfDue() {
        scope.launch {
            if (settings.backupFolder.first() == null) return@launch
            val lastReadAt = database.reading().summary().lastReadAt
            val booksSavedAt = settings.booksSavedAt.first() ?: 0
            val newBooks = books.kept().any { it.modifiedAt > booksSavedAt }
            if (isBackupDue(settings.lastBackupAt.first(), lastReadAt, now(), ZoneId.systemDefault(), newBooks)) backUp()
        }
    }

    private suspend fun backUp(): BackupState = mutex.withLock {
        _state.value = BackupState.RUNNING
        val result = try {
            withContext(Dispatchers.IO) { save(folder(), beforeRestore = false) }
            BackupState.IDLE
        } catch (e: BooksNotSavedException) {
            Log.w(TAG, "Not every book was saved", e)
            BackupState.BOOKS_FAILED
        } catch (e: IOException) {
            Log.w(TAG, "The backup failed", e)
            BackupState.FAILED
        } catch (e: SQLException) {
            // For example because there is no room for a copy of the database.
            Log.w(TAG, "The database cannot be copied", e)
            BackupState.FAILED
        }
        _state.value = result
        result
    }

    /** Throws [IOException] when the folder cannot be read. */
    suspend fun list(): List<BackupFile> = withContext(Dispatchers.IO) { backups(folder().list()) }

    /** Copies and checks a backup without changing anything. */
    suspend fun prepare(file: BackupFile): PreparedRestore = mutex.withLock {
        withContext(Dispatchers.IO) {
            val copy = temporary("restore.zip")
            try {
                folder().read(file).use { input -> copy.outputStream().use { input.copyTo(it) } }
                val database = temporary("restore.db")
                val info = archive.read(copy, database)
                val copies = if (info.books.isEmpty()) emptyMap() else bookCopies(folder().list())
                PreparedRestore(info, database, info.books.filterTo(LinkedHashSet()) { it !in copies && books.content(it) == null })
            } finally {
                copy.delete()
            }
        }
    }

    /**
     * Saves the current state as one more backup and puts the prepared database in its place. The app
     * has to be started again right after this. Changes nothing when the current state cannot be saved.
     *
     * When the content of a book turns out to be damaged, nothing is changed either, and the answer is the same
     * backup with more [PreparedRestore.missing] books, so that the user can decide again. Otherwise it is null.
     */
    suspend fun restore(prepared: PreparedRestore): PreparedRestore? = mutex.withLock {
        withContext(Dispatchers.IO) {
            // Before the database: at the next start it forgets every book without content.
            val damaged = bringBooksBack(prepared)
            if (damaged.isNotEmpty()) return@withContext PreparedRestore(prepared.info, prepared.database, prepared.missing + damaged)
            save(folder(), beforeRestore = true)
            settings.import(prepared.info.settings)
            // Renaming is the last step and cannot be interrupted halfway.
            if (!prepared.database.renameTo(pending)) throw IOException("Cannot put the database in place")
            null
        }
    }

    /** Returns the books that could not be brought back. */
    private suspend fun bringBooksBack(prepared: PreparedRestore): Set<String> {
        val wanted = (prepared.info.books - prepared.missing).filter { books.content(it) == null }
        if (wanted.isEmpty()) return emptySet()
        val folder = folder()
        val copies = bookCopies(folder.list())
        return wanted.filterTo(LinkedHashSet()) { hash ->
            try {
                val copy = copies[hash] ?: throw IOException("The copy of the book is gone")
                books.bringBack(hash) { folder.read(copy) }
                false
            } catch (e: IOException) {
                Log.w(TAG, "A book cannot be brought back", e)
                true
            }
        }
    }

    private suspend fun folder(): BackupFolder {
        val folder = settings.backupFolder.first()?.takeIf { access.has(it, write = true) } ?: throw IOException("No access to the backup folder")
        return access.openForBackup(folder)
    }

    private suspend fun save(folder: BackupFolder, beforeRestore: Boolean) {
        val time = now()
        val name = backupName(time, ZoneId.systemDefault(), beforeRestore)
        val local = temporary("backup.zip")
        val saved: BackupFile
        try {
            archive.write(database, settings.export(), books.kept().mapTo(LinkedHashSet()) { it.ownHash }, time, local)
            saved = put(folder, local, name)
        } finally {
            local.delete()
        }
        settings.setLastBackupAt(time)
        // Without this every book would be copied once more, because its copy seems to be missing.
        if (folder.list().none { it.documentId == saved.documentId }) {
            Log.w(TAG, "The backup folder does not list the new backup")
            if (books.kept().isEmpty()) return
            throw BooksNotSavedException(IOException("Nobody can tell which books are saved"))
        }
        // Not before a restore: the backup being restored could be the oldest one.
        if (!beforeRestore) {
            try {
                outdated(folder.list()).forEach(folder::delete)
            } catch (e: IOException) {
                // The new backup is there; the old files will be deleted next time.
                Log.w(TAG, "Cannot delete old backups", e)
            }
        }
        // After the statistics, which are more important and much smaller.
        saveBooks(folder)
        settings.setBooksSavedAt(time)
        if (!beforeRestore) {
            try {
                cleanBooks(folder)
            } catch (e: IOException) {
                // A backup that cannot be read may need any of them, so all of them stay.
                Log.w(TAG, "Cannot delete old copies of books", e)
            }
        }
    }

    /** Copies [file] into the folder. An interrupted copy keeps the unfinished name and is never taken for a whole one. */
    private fun put(folder: BackupFolder, file: File, name: String): BackupFile {
        val part = folder.create(name + UNFINISHED)
        folder.write(part).use { output -> file.inputStream().use { it.copyTo(output) } }
        val same = folder.read(part).use { saved -> saved.buffered().contentEquals(file) }
        if (!same) throw IOException("The copy was not written correctly")
        return folder.rename(part, name)
    }

    /** Every book that only the app has is copied once. One that fails does not keep the others from being saved. */
    private suspend fun saveBooks(folder: BackupFolder) {
        var failure: IOException? = null
        try {
            val files = folder.list()
            unfinishedBooks(files).forEach(folder::delete)
            val saved = bookCopies(files)
            for (hash in books.kept().map { it.ownHash }.filter { it !in saved }) {
                // A book whose content is gone is not in the library any more after the next look at the folder.
                val content = books.content(hash) ?: continue
                try {
                    put(folder, content, bookCopyName(hash))
                } catch (e: IOException) {
                    failure = e
                    // The rest of it would take the room that a smaller book may need.
                    unfinishedBooks(folder.list()).forEach(folder::delete)
                }
            }
        } catch (e: IOException) {
            failure = e
        }
        failure?.let { throw BooksNotSavedException(it) }
    }

    /** Deletes the copies of books that neither the library nor any of the kept backups needs. */
    private suspend fun cleanBooks(folder: BackupFolder) {
        val files = folder.list()
        val needed = books.kept().mapTo(HashSet()) { it.ownHash }
        if (bookCopies(files).keys.all { it in needed }) return
        for (backup in backups(files)) needed += folder.read(backup).use(archive::booksOf)
        bookCopies(files).filterKeys { it !in needed }.values.forEach(folder::delete)
    }

    private fun temporary(name: String): File {
        temporary.mkdirs()
        return File(temporary, name).also { it.delete() }
    }

    private fun java.io.InputStream.contentEquals(file: File): Boolean = file.inputStream().buffered().use { other ->
        while (true) {
            val a = read()
            if (a != other.read()) return false
            if (a < 0) break
        }
        true
    }

    private companion object {
        const val TAG = "BackupManager"
    }
}
