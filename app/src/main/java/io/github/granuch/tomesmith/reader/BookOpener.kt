package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookException
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookPictures
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.book.ComicBook
import io.github.granuch.tomesmith.book.ComicParser
import io.github.granuch.tomesmith.book.EpubImages
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.book.FixedPages
import io.github.granuch.tomesmith.book.PagesText
import io.github.granuch.tomesmith.book.PdfBook
import io.github.granuch.tomesmith.book.PdfParser
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.SearchResult
import io.github.granuch.tomesmith.book.TxtParser
import io.github.granuch.tomesmith.book.findClues
import io.github.granuch.tomesmith.book.someLines
import io.github.granuch.tomesmith.data.BookEntity
import io.github.granuch.tomesmith.data.BookFileEntity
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
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A parsed book. Has to be closed when it is no longer shown. */
class OpenBook(
    val title: String,
    val content: BookContent,
    private val images: BookImages,
    val format: BookFormat,
    /** The pages of a PDF or a comic, which have no text to lay out. */
    val pages: FixedPages? = null,
    /** To which side the pages turn. */
    val direction: ReadingDirection = ReadingDirection.LEFT_TO_RIGHT,
    /** How big its parts were on the screen the last time, or how its pages were arranged; see [PagesMemory]. */
    val sizes: SavedSizes = SavedSizes(),
) : Closeable {

    /** Returns null for an unknown picture. May be called from any thread. */
    fun image(id: String): ByteArray? = images.read(id)

    /** The pictures inside of the text. Found only when somebody wants to look at one. */
    val pictures by lazy { BookPictures(content, ::image) }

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
    private val txt: TxtParser = TxtParser(),
    private val pdf: PdfParser = PdfParser(),
    private val comics: ComicParser = ComicParser(),
    /** For what [SavedSizes] remembers about every book. */
    private val sizes: File = directory.resolveSibling("pages"),
) {
    private val mutex = Mutex()

    /**
     * Throws [IOException] when the file cannot be read and `BookException` when it is not a good book, or when it
     * needs another [password].
     */
    suspend fun open(bookId: Long, password: String? = null): OpenBook = mutex.withLock {
        withContext(Dispatchers.IO) {
            val book = library.book(bookId) ?: throw FileNotFoundException("No such book")
            val title = library.title(bookId) ?: book.title
            val kept = library.filesOf(bookId).firstNotNullOfOrNull { own.file(it.documentId) }?.takeIf(File::exists)
            val file = kept ?: File(directory, book.contentHash)
            // Only one book is kept, together with nothing else: pictures are unpacked again every time.
            directory.listFiles()?.filter { it != file }?.forEach { it.deleteRecursively() }
            if (!file.exists()) copy(bookId, book.contentHash, file)
            val saved = SavedSizes(File(sizes, book.contentHash))
            when (book.format) {
                BookFormat.EPUB -> {
                    val content = epub.content(file)
                    val images = EpubImages(file)
                    OpenBook(title, content, BookImages(images::read, images::close), book.format, sizes = saved)
                }
                BookFormat.TXT -> OpenBook(title, txt.content(file, library.encoding(bookId)), BookImages({ null }, { }), book.format, sizes = saved)
                BookFormat.PDF -> PdfBook(file, password).let { pages(title, pdf.content(it), book, it, null, saved) }
                BookFormat.CBZ -> ComicBook(file).let { pages(title, comics.content(it), book, it, it.info.direction, saved) }
                BookFormat.FB2 -> {
                    val folder = File(directory, "images-${System.nanoTime()}").apply { mkdirs() }
                    val pictures = HashMap<String, File>()
                    val content = fb2.content(file) { id, data -> pictures[id] = File(folder, pictures.size.toString()).apply { writeBytes(data) } }
                    OpenBook(title, content, BookImages({ pictures[it]?.takeIf(File::exists)?.readBytes() }, { folder.deleteRecursively() }), book.format, sizes = saved)
                }
            }
        }
    }

    /** What the user has chosen goes before what the file says about its [direction]. */
    private suspend fun pages(title: String, content: BookContent, book: BookEntity, pages: FixedPages, direction: ReadingDirection?, sizes: SavedSizes) =
        OpenBook(title, content, BookImages({ null }, pages::close), book.format, pages, library.direction(book.id) ?: direction ?: ReadingDirection.LEFT_TO_RIGHT, sizes)

    /**
     * Shows the SHA-1 of the file to [wanted]. When that knows the book, its answer is returned together
     * with the length of the text. Throws [IOException] when the file cannot be read.
     */
    suspend fun <T : Any> measure(bookId: Long, wanted: (sha1: String) -> T?): Pair<T, Int>? = withFile(bookId) { book, file ->
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input -> DigestInputStream(input, digest).copyTo(OutputStream.nullOutputStream()) }
        wanted(digest.digest().toHexString())?.let { it to parse(book, file).length }
    }

    /** The text of a book that is not shown. Throws [IOException] when the file cannot be read. */
    suspend fun content(bookId: Long): BookContent = withFile(bookId, ::parse)

    /** What the text says about the book itself. A comic and a scanned PDF say nothing. Throws like [content]. */
    suspend fun clues(bookId: Long): BookClues = withFile(bookId) { book, file ->
        when (book.format) {
            BookFormat.CBZ -> BookClues()
            BookFormat.PDF -> PdfBook(file).use { findClues(it.someLines(), book.identifier) }
            else -> findClues(BookText(parse(book, file)).lines(), book.identifier)
        }
    }

    /** Looks for [query] in a book that is not open. Null when it has no words, such as a scan. Throws like [content]. */
    suspend fun find(bookId: Long, query: String, limit: Int): SearchResult? = withFile(bookId) { book, file ->
        when (book.format) {
            BookFormat.CBZ -> null
            BookFormat.PDF -> PdfBook(file).use { pdf -> if (pdf.hasLetters) PagesText(pdf).find(query, limit).last().takeIf { it.hasWords } else null }
            else -> BookText(parse(book, file)).find(query, limit)
        }
    }

    private suspend fun parse(book: BookEntity, file: File): BookContent = when (book.format) {
        BookFormat.EPUB -> epub.content(file)
        BookFormat.FB2 -> fb2.content(file) { _, _ -> }
        BookFormat.TXT -> txt.content(file, library.encoding(book.id))
        BookFormat.PDF -> PdfBook(file).use { pdf.content(it) }
        BookFormat.CBZ -> ComicBook(file).use { comics.content(it) }
    }

    private suspend fun <T> withFile(bookId: Long, action: suspend (BookEntity, File) -> T): T = withContext(Dispatchers.IO) {
        val book = library.book(bookId) ?: throw FileNotFoundException("No such book")
        val files = library.filesOf(bookId)
        val kept = files.firstNotNullOfOrNull { own.file(it.documentId) }?.takeIf(File::exists)
        // Not in the folder of the open book, because everything else is deleted there.
        val copy = if (kept == null) File.createTempFile("measure", null) else null
        try {
            action(book, kept ?: copy!!.also { target -> source(files).use { input -> target.outputStream().use(input::copyTo) } })
        } catch (e: BookException) {
            throw IOException("The book cannot be parsed", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            // One strange file must not stop the search in all the others.
            throw IOException("A parser failed", e)
        } finally {
            copy?.delete()
        }
    }

    /** Whether the book can be opened now, without asking the user for anything. */
    suspend fun isAvailable(bookId: Long): Boolean = withContext(Dispatchers.IO) {
        val book = library.book(bookId) ?: return@withContext false
        val files = library.filesOf(bookId)
        files.any { own.file(it.documentId)?.exists() == true } || File(directory, book.contentHash).exists() ||
            files.any { !it.isOwn } && settings.folder.first()?.let(access::has) == true
    }

    private suspend fun source(files: List<BookFileEntity>): InputStream {
        val file = files.firstOrNull { !it.isOwn } ?: throw FileNotFoundException("The book has no file")
        val folder = settings.folder.first()?.takeIf(access::has) ?: throw FileNotFoundException("No access to the folder")
        return access.open(folder).open(file.documentId)
    }

    private suspend fun copy(bookId: Long, hash: String, target: File) {
        val input = source(library.filesOf(bookId))
        directory.mkdirs()
        val copy = File.createTempFile("copy", null, directory)
        try {
            val copied = input.use { BookIndexer.copyWithHash(it, copy) }
            if (copied != hash) throw BookChangedException()
            if (!copy.renameTo(target)) throw IOException("Cannot save a copy of the book")
        } finally {
            copy.delete()
        }
    }
}
