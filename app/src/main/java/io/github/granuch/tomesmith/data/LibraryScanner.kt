package io.github.granuch.tomesmith.data

import android.util.Log
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.MIN_TEXT_BYTES
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ScanResult(val added: Int, val removed: Int, val failed: Int)

/** Brings the library in line with the folder. It never changes the folder itself. */
class LibraryScanner(
    private val library: LibraryDao,
    private val indexer: BookIndexer,
    private val temporary: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** Throws [IOException] and changes nothing when the folder cannot be listed. */
    suspend fun scan(folder: BookFolder): ScanResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            // A scan that was killed leaves its temporary copy behind.
            temporary.deleteRecursively()
            val listed = folder.list()
            val found = listed.filter { isBook(it) }
            val known = library.files().filter { !it.isOwn }.associateBy { it.documentId }
            checkAnswer(folder, listed, known.keys)
            val outdated = indexer.outdated()

            // New files go first: a moved book then never disappears from the library in between.
            // Books found together get the same time, so that they are ordered by title.
            val time = now()
            var added = 0
            var failed = 0
            for (file in found) {
                ensureActive()
                val old = known[file.documentId]
                if (old != null && old.size == file.size && old.modifiedAt == file.modifiedAt && old.bookId !in outdated && !old.hadPassword) continue
                if (read(folder, file, time)) added++ else failed++
            }
            val gone = known.keys - found.map { it.documentId }.toSet()
            gone.chunked(500).forEach { library.removeFiles(it) }
            ScanResult(added, gone.size, failed)
        }
    }

    /**
     * Android sometimes lists a folder as empty although nothing in it has changed, and reports no error. Taken for
     * deleted files, that would hide the whole library. So a folder without anything never counts as an answer, and
     * a file that is not listed but can still be opened proves that the list is not complete.
     */
    private fun checkAnswer(folder: BookFolder, listed: List<FolderFile>, known: Set<String>) {
        if (listed.isEmpty() && known.isNotEmpty()) throw IOException("The folder is empty all of a sudden")
        val missing = known - listed.mapTo(HashSet()) { it.documentId }
        if (missing.any { opens(folder, it) }) throw IOException("The folder does not list every file")
    }

    private fun opens(folder: BookFolder, documentId: String): Boolean = try {
        folder.open(documentId).close()
        true
    } catch (e: IOException) {
        false
    }

    /** Until 0.8.0 a PDF with a password was no book. */
    private val BookFileEntity.hadPassword get() = error == BookError.PROTECTED && formatOf(name) == BookFormat.PDF

    private suspend fun read(folder: BookFolder, file: FolderFile, time: Long): Boolean {
        val row = BookFileEntity(file.documentId, null, file.name, file.path, file.size, file.modifiedAt, null)
        temporary.mkdirs()
        val copy = File.createTempFile("scan", null, temporary)
        try {
            val hash = folder.open(file.documentId).use { input -> BookIndexer.copyWithHash(input, copy) }
            indexer.add(copy, hash, formatOf(file.name)!!, row, time)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: BookException) {
            library.saveFile(row.copy(error = e.error))
        } catch (e: IOException) {
            // Not remembered as broken: a file that is still being copied will be read next time.
            Log.w(TAG, "Cannot read a file in the book folder", e)
        } catch (e: RuntimeException) {
            Log.e(TAG, "A parser failed", e)
            library.saveFile(row.copy(error = BookError.DAMAGED))
        } finally {
            copy.delete()
        }
        return false
    }

    companion object {
        private const val TAG = "LibraryScanner"

        /** Folders often contain small text files that no one wants to see among books. */
        private fun isBook(file: FolderFile): Boolean = when (formatOf(file.name)) {
            null -> false
            BookFormat.TXT -> file.size >= MIN_TEXT_BYTES
            else -> true
        }

        fun formatOf(name: String): BookFormat? {
            val lower = name.lowercase()
            return when {
                lower.endsWith(".fb2") || lower.endsWith(".fb2.zip") -> BookFormat.FB2
                lower.endsWith(".epub") -> BookFormat.EPUB
                lower.endsWith(".txt") -> BookFormat.TXT
                lower.endsWith(".pdf") -> BookFormat.PDF
                lower.endsWith(".cbz") -> BookFormat.CBZ
                else -> null
            }
        }
    }
}
