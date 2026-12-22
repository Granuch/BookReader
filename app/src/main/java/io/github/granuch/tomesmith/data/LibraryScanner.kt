package io.github.granuch.tomesmith.data

import android.util.Log
import io.github.granuch.tomesmith.book.BookError
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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
    private val covers: CoverStore,
    private val fb2: Fb2Parser,
    private val epub: EpubParser,
    private val temporary: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** Throws [IOException] and changes nothing when the folder cannot be listed. */
    suspend fun scan(folder: BookFolder): ScanResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            // A scan that was killed leaves its temporary copy behind.
            temporary.deleteRecursively()
            val found = folder.list().filter { formatOf(it.name) != null }
            val known = library.files().associateBy { it.documentId }
            // A backup has no covers, so after a restore they have to be extracted again.
            val withoutCover = library.covers().filter { !covers.file(it.coverFile).exists() }.map { it.id }
            val outdated = library.booksWithOldMetadata(METADATA_VERSION).toSet() + withoutCover

            // New files go first: a moved book then never disappears from the library in between.
            // Books found together get the same time, so that they are ordered by title.
            val time = now()
            var added = 0
            var failed = 0
            for (file in found) {
                ensureActive()
                val old = known[file.documentId]
                if (old != null && old.size == file.size && old.modifiedAt == file.modifiedAt && old.bookId !in outdated) continue
                if (read(folder, file, time)) added++ else failed++
            }
            val gone = known.keys - found.map { it.documentId }.toSet()
            gone.chunked(500).forEach { library.removeFiles(it) }
            ScanResult(added, gone.size, failed)
        }
    }

    private suspend fun read(folder: BookFolder, file: FolderFile, time: Long): Boolean {
        val row = BookFileEntity(file.documentId, null, file.name, file.path, file.size, file.modifiedAt, null)
        temporary.mkdirs()
        val copy = File.createTempFile("scan", null, temporary)
        try {
            val hash = folder.open(file.documentId).use { input -> copyWithHash(input, copy) }
            val format = formatOf(file.name)!!
            val metadata = when (format) {
                BookFormat.FB2 -> fb2.metadata(copy)
                BookFormat.EPUB -> epub.metadata(copy)
            }
            val book = BookEntity(
                contentHash = hash,
                format = format,
                title = metadata.title ?: file.name.substringBeforeLast('.').removeSuffix(".fb2"),
                language = metadata.language,
                annotation = metadata.annotation,
                seriesId = null,
                seriesNumber = metadata.series?.number,
                coverFile = metadata.cover?.let { covers.save(hash, it) },
                addedAt = time,
                metadataVersion = METADATA_VERSION,
            )
            library.saveBook(book, metadata, row)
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

        /** Increase it when the parsers learn to extract more, and every book will be read again. */
        const val METADATA_VERSION = 1

        fun formatOf(name: String): BookFormat? {
            val lower = name.lowercase()
            return when {
                lower.endsWith(".fb2") || lower.endsWith(".fb2.zip") -> BookFormat.FB2
                lower.endsWith(".epub") -> BookFormat.EPUB
                else -> null
            }
        }

        fun copyWithHash(input: java.io.InputStream, target: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
