package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.EpubImages
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.data.BookIndexer
import io.github.granuch.tomesmith.data.FolderAccess
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.OwnBooks
import io.github.granuch.tomesmith.data.isOwn
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A parsed book. Has to be closed when it is no longer shown. */
class OpenBook(val title: String, val content: BookContent, private val images: BookImages) : Closeable {
    /** Returns null for an unknown picture. May be called from any thread. */
    fun image(id: String): ByteArray? = images.read(id)

    override fun close() = images.close()
}

/** The page may still ask for a picture while the book is being closed, so both are synchronized. */
class BookImages(private val source: (String) -> ByteArray?, private val onClose: () -> Unit) : Closeable {
    private var closed = false

    @Synchronized fun read(id: String): ByteArray? = if (closed) null else source(id)

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        onClose()
    }
}

/** The file is not the book from the library any more: it was replaced after the last scan. */
class BookChangedException : IOException("The file has changed")

/**
 * Opens books through a private copy. The copy makes reading independent of the folder: the book
 * stays open, and opens again, even when the file is moved or the access is lost.
 */
class BookOpener(
    private val library: LibraryDao,
    private val settings: SettingsStore,
    private val access: FolderAccess,
    private val own: OwnBooks,
    private val fb2: Fb2Parser,
    private val epub: EpubParser,
    private val directory: File,
) {
    private val mutex = Mutex()

    /** Throws [IOException] when the file cannot be read and `BookException` when it is not a good book. */
    suspend fun open(bookId: Long): OpenBook = mutex.withLock {
        withContext(Dispatchers.IO) {
            val book = library.book(bookId) ?: throw FileNotFoundException("No such book")
            val title = library.title(bookId) ?: book.title
            val kept = library.filesOf(bookId).firstNotNullOfOrNull { own.file(it.documentId) }?.takeIf(File::exists)
            val file = kept ?: File(directory, book.contentHash)
            // Only one book is kept, together with nothing else: pictures are unpacked again every time.
            directory.listFiles()?.filter { it != file }?.forEach { it.deleteRecursively() }
            if (!file.exists()) copy(bookId, book.contentHash, file)
            when (book.format) {
                BookFormat.EPUB -> {
                    val content = epub.content(file)
                    val images = EpubImages(file)
                    OpenBook(title, content, BookImages(images::read, images::close))
                }
                BookFormat.FB2 -> {
                    val folder = File(directory, "images-${System.nanoTime()}").apply { mkdirs() }
                    val pictures = HashMap<String, File>()
                    val content = fb2.content(file) { id, data -> pictures[id] = File(folder, pictures.size.toString()).apply { writeBytes(data) } }
                    OpenBook(title, content, BookImages({ pictures[it]?.takeIf(File::exists)?.readBytes() }, { folder.deleteRecursively() }))
                }
            }
        }
    }

    /** Whether the book can be opened now, without asking the user for anything. */
    suspend fun isAvailable(bookId: Long): Boolean = withContext(Dispatchers.IO) {
        val book = library.book(bookId) ?: return@withContext false
        val files = library.filesOf(bookId)
        files.any { own.file(it.documentId)?.exists() == true } || File(directory, book.contentHash).exists() ||
            files.any { !it.isOwn } && settings.folder.first()?.let(access::has) == true
    }

    private suspend fun copy(bookId: Long, hash: String, target: File) {
        val source = library.filesOf(bookId).firstOrNull { !it.isOwn } ?: throw FileNotFoundException("The book has no file")
        val folder = settings.folder.first()?.takeIf(access::has) ?: throw FileNotFoundException("No access to the folder")
        directory.mkdirs()
        val copy = File.createTempFile("copy", null, directory)
        try {
            val copied = access.open(folder).open(source.documentId).use { BookIndexer.copyWithHash(it, copy) }
            if (copied != hash) throw BookChangedException()
            if (!copy.renameTo(target)) throw IOException("Cannot save a copy of the book")
        } finally {
            copy.delete()
        }
    }
}
