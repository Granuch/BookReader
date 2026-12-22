package io.github.granuch.tomesmith.data

import android.util.Log
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class Removal {
    DONE,

    /** The app may only read the folder so far. Nothing was deleted. */
    NEEDS_PERMISSION,

    /** At least one file is still there, and so is the book. */
    FAILED,
}

/** Deletes the files of a book, the only change that the app ever makes in the user's folder. */
class BookRemover(private val library: LibraryDao, private val settings: SettingsStore, private val access: FolderAccess, private val own: OwnBooks) {
    /** What is known about the book and its reading time stays, as with a file that was deleted elsewhere. */
    suspend fun remove(bookId: Long): Removal = withContext(Dispatchers.IO) {
        val files = library.filesOf(bookId).filter { !it.isOwn }
        if (files.isNotEmpty()) {
            val address = settings.folder.first()?.takeIf { access.has(it, write = true) } ?: return@withContext Removal.NEEDS_PERMISSION
            val folder = access.open(address)
            for (file in files) {
                try {
                    if (!delete(folder, file.documentId)) return@withContext Removal.FAILED
                } catch (e: IOException) {
                    Log.w(TAG, "The folder cannot be read", e)
                    return@withContext Removal.FAILED
                }
                library.removeFiles(listOf(file.documentId))
            }
        }
        own.remove(bookId)
        Removal.DONE
    }

    /** Remembers the permission that the folder picker has just given. False when it is another folder. */
    suspend fun allow(folder: String): Boolean {
        if (folder != settings.folder.first()) return false
        access.keep(folder, write = true)
        return true
    }

    private fun delete(folder: BookFolder, documentId: String): Boolean = try {
        folder.delete(documentId)
        true
    } catch (e: IOException) {
        Log.w(TAG, "A file cannot be deleted", e)
        // Somebody else may have been faster.
        folder.list().none { it.documentId == documentId }
    }

    private companion object {
        const val TAG = "BookRemover"
    }
}
