package io.github.granuch.tomesmith.data

import android.database.SQLException
import android.util.Log
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.LimitedInputStream
import io.github.granuch.tomesmith.book.MAX_BOOK_BYTES
import io.github.granuch.tomesmith.book.detectFormat
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Marks files that the app keeps itself, next to the document ids of files in the user's folder. */
internal const val OWN_PREFIX = "tomesmith-own:"

val BookFileEntity.isOwn: Boolean
    get() = documentId.startsWith(OWN_PREFIX)

/** The hash of the content of a file that the app keeps itself. */
val BookFileEntity.ownHash: String
    get() = documentId.removePrefix(OWN_PREFIX)

/**
 * Books that were opened from another app. The access to such a file ends soon, so the book is
 * copied and stays in the library even when the original is deleted.
 */
class OwnBooks(
    private val library: LibraryDao,
    private val indexer: BookIndexer,
    private val directory: File,
    /** Whether books can be read from the user's folder at the moment. */
    private val folderReadable: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    fun file(documentId: String): File? =
        if (documentId.startsWith(OWN_PREFIX)) File(directory, documentId.removePrefix(OWN_PREFIX)) else null

    /**
     * Adds a book and returns its id. A book that is already in the library is not copied again.
     * Throws [BookException] when it is not a readable book and [IOException] when reading fails.
     */
    suspend fun add(name: String, open: () -> InputStream): Long = mutex.withLock {
        withContext(Dispatchers.IO) {
            directory.mkdirs()
            val copy = File.createTempFile(TEMPORARY, null, directory)
            try {
                val hash = LimitedInputStream(open(), MAX_BOOK_BYTES).use { BookIndexer.copyWithHash(it, copy) }
                val known = library.bookByHash(hash)
                if (known != null && library.filesOf(known.id).any { if (it.isOwn) file(it.documentId)!!.exists() else folderReadable() }) return@withContext known.id
                val format = detectFormat(copy) ?: throw BookException(BookError.DAMAGED, "Not a book")
                val row = BookFileEntity(OWN_PREFIX + hash, null, name, "", copy.length(), now(), null)
                // The file goes first: a row without a file would be a book that does not open.
                val target = File(directory, hash)
                if (!copy.renameTo(target)) throw IOException("Cannot keep a copy of the book")
                try {
                    indexer.add(target, hash, format, row, now())
                } catch (e: Exception) {
                    target.delete()
                    // A full phone says nothing about the book.
                    if (e is SQLException) throw IOException("The book cannot be stored", e)
                    // A parser that stumbles over a strange file must not close the app.
                    throw if (e is RuntimeException && e !is CancellationException) BookException(BookError.DAMAGED, "A parser failed", e) else e
                }
            } finally {
                copy.delete()
            }
        }
    }

    /** All books of which the app keeps the only copy. */
    suspend fun kept(): List<BookFileEntity> = library.files().filter { it.isOwn }

    /** The content of a kept book, or null when it is not on this phone. */
    fun content(hash: String): File? = File(directory, hash).takeIf { it.exists() }

    /**
     * Puts the content of a book from a backup back in its place. The library shows it as soon as its database
     * knows the book. Throws [IOException] when it is not exactly the same content.
     */
    suspend fun bringBack(hash: String, open: () -> InputStream) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (content(hash) != null) return@withContext
            directory.mkdirs()
            val copy = File.createTempFile(TEMPORARY, null, directory)
            try {
                if (open().use { BookIndexer.copyWithHash(it, copy) } != hash) throw IOException("The copy of the book is damaged")
                if (!copy.renameTo(File(directory, hash))) throw IOException("Cannot put the book back")
            } finally {
                copy.delete()
            }
        }
    }

    /** Deletes the copy. What is known about the book and its reading time stays. */
    suspend fun remove(bookId: Long) = mutex.withLock {
        withContext(Dispatchers.IO) { library.filesOf(bookId).filter { it.isOwn }.forEach { delete(it) } }
    }

    /** Brings the rows and the copies in line with each other and with the user's folder. */
    suspend fun tidy() = mutex.withLock {
        withContext(Dispatchers.IO) {
            directory.listFiles { file -> file.name.startsWith(TEMPORARY) }?.forEach { it.delete() }
            val files = library.files()
            val outdated = indexer.outdated()
            val inFolder = files.filter { !it.isOwn }.mapNotNull { it.bookId }.toSet()
            for (row in files.filter { it.isOwn }) {
                val file = file(row.documentId)!!
                when {
                    // After a restore on another phone the copies are not there.
                    !file.exists() -> library.removeFiles(listOf(row.documentId))
                    // The folder has the same book now. Its file decides whether the book is shown.
                    row.bookId in inFolder -> delete(row)
                    row.bookId in outdated -> refresh(file, row)
                }
            }
        }
    }

    private suspend fun refresh(file: File, row: BookFileEntity) {
        try {
            detectFormat(file)?.let { indexer.add(file, file.name, it, row, now()) }
        } catch (e: BookException) {
            // The book was readable when it was added, so what is known about it stays.
            Log.e(TAG, "Cannot read a kept book again", e)
        }
    }

    private suspend fun delete(row: BookFileEntity) {
        library.removeFiles(listOf(row.documentId))
        file(row.documentId)!!.delete()
    }

    private companion object {
        const val TAG = "OwnBooks"
        const val TEMPORARY = "copy"
    }
}
