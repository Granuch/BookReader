package io.github.granuch.tomesmith.backup

import android.util.Log
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BackupFile
import io.github.granuch.tomesmith.data.BackupFolder
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class BackupState { IDLE, RUNNING, FAILED }

/** A backup that was checked and waits for the user's decision. */
class PreparedRestore(val info: BackupInfo, internal val database: File)

/** Makes backups, keeps the last ten and restores them. */
class BackupManager(
    private val scope: CoroutineScope,
    private val database: AppDatabase,
    private val settings: SettingsStore,
    private val access: FolderAccess,
    private val archive: BackupArchive,
    private val temporary: File,
    /** The database that replaces the current one at the next start; see `AppDatabase.finishRestore`. */
    private val pending: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(BackupState.IDLE)
    val state: StateFlow<BackupState> = _state.asStateFlow()
    private val mutex = Mutex()

    fun chooseFolder(folder: String) {
        scope.launch {
            access.keep(folder, write = true)
            val old = settings.backupFolder.first()
            settings.setBackupFolder(folder)
            if (old != null && old != folder && old != settings.folder.first()) access.release(old)
            backUp()
        }
    }

    fun backUpNow() {
        scope.launch { backUp() }
    }

    /** Called when the app is opened and when a book is left. */
    fun backUpIfDue() {
        scope.launch {
            if (settings.backupFolder.first() == null) return@launch
            val lastReadAt = database.reading().summary().lastReadAt
            if (isBackupDue(settings.lastBackupAt.first(), lastReadAt, now(), ZoneId.systemDefault())) backUp()
        }
    }

    private suspend fun backUp() = mutex.withLock {
        _state.value = BackupState.RUNNING
        _state.value = try {
            withContext(Dispatchers.IO) { save(folder(), beforeRestore = false) }
            BackupState.IDLE
        } catch (e: IOException) {
            Log.w(TAG, "The backup failed", e)
            BackupState.FAILED
        }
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
                PreparedRestore(archive.read(copy, database), database)
            } finally {
                copy.delete()
            }
        }
    }

    /**
     * Saves the current state as one more backup and puts the prepared database in its place. The app
     * has to be started again right after this. Changes nothing when the current state cannot be saved.
     */
    suspend fun restore(prepared: PreparedRestore) = mutex.withLock {
        withContext(Dispatchers.IO) {
            save(folder(), beforeRestore = true)
            prepared.info.theme?.let { settings.setTheme(it) }
            // Renaming is the last step and cannot be interrupted halfway.
            if (!prepared.database.renameTo(pending)) throw IOException("Cannot put the database in place")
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
        try {
            archive.write(database, settings.theme.first(), time, local)
            // An interrupted copy keeps the unfinished name and is never taken for a backup.
            val part = folder.create(name + UNFINISHED)
            folder.write(part).use { output -> local.inputStream().use { it.copyTo(output) } }
            val same = folder.read(part).use { saved -> saved.buffered().contentEquals(local) }
            if (!same) throw IOException("The backup was not written correctly")
            folder.rename(part, name)
        } finally {
            local.delete()
        }
        settings.setLastBackupAt(time)
        // Not before a restore: the backup being restored could be the oldest one.
        if (!beforeRestore) {
            try {
                outdated(folder.list()).forEach(folder::delete)
            } catch (e: IOException) {
                // The new backup is there; the old files will be deleted next time.
                Log.w(TAG, "Cannot delete old backups", e)
            }
        }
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
