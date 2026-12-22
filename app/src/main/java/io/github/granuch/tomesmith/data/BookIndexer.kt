package io.github.granuch.tomesmith.data

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.ComicParser
import io.github.granuch.tomesmith.book.EpubParser
import io.github.granuch.tomesmith.book.Fb2Parser
import io.github.granuch.tomesmith.book.PdfParser
import io.github.granuch.tomesmith.book.TxtParser
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Extracts what the library shows about a book and saves it. */
class BookIndexer(
    private val library: LibraryDao,
    private val covers: CoverStore,
    private val fb2: Fb2Parser,
    private val epub: EpubParser,
    private val txt: TxtParser = TxtParser(),
    private val pdf: PdfParser = PdfParser(),
    private val comics: ComicParser = ComicParser(),
) {
    /** Reads [content], whose hash is [hash], and links it with [file]. Returns the id of the book. */
    suspend fun add(content: File, hash: String, format: BookFormat, file: BookFileEntity, time: Long): Long {
        val metadata = when (format) {
            BookFormat.FB2 -> fb2.metadata(content)
            BookFormat.EPUB -> epub.metadata(content)
            BookFormat.TXT -> txt.metadata(content)
            BookFormat.PDF -> pdf.metadata(content)
            BookFormat.CBZ -> comics.metadata(content)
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
            identifier = metadata.identifier,
        )
        return library.saveBook(book, metadata, file)
    }

    /** Books that have to be read again: with old metadata, or without the picture of their cover. */
    suspend fun outdated(): Set<Long> {
        // A backup has no covers, so after a restore they have to be extracted again.
        val withoutCover = library.covers().filter { !covers.file(it.coverFile).exists() }.map { it.id }
        return library.booksWithOldMetadata(METADATA_VERSION).toSet() + withoutCover
    }

    companion object {
        /** Increase it when the parsers learn to extract more, and every book will be read again. */
        const val METADATA_VERSION = 2

        fun copyWithHash(input: InputStream, target: File): String {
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
