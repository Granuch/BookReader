package io.github.granuch.tomesmith.catalog

import io.github.granuch.tomesmith.book.folded
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A book as a catalogue knows it. [thumbnail] and [picture] are the addresses of its cover, small and large. */
data class CatalogBook(
    val title: String,
    val authors: List<String>,
    val year: Int?,
    val thumbnail: String?,
    val picture: String?,
    val source: String,
    /** What the book is about, one paragraph in every line. */
    val annotation: String? = null,
)

/** The key of the user was refused, so trying again does not help. */
class CatalogKeyException(message: String) : IOException(message)

/**
 * Knows books by their titles. A catalogue is asked only when the user taps "Search", and only gets the words
 * that are on the screen then.
 */
interface Catalog {
    /** As the user knows it. */
    val name: String

    /** Throws [IOException] when there is no answer that makes sense. */
    fun search(title: String, author: String): List<CatalogBook>

    /** The book with this number. Throws like [search]. */
    fun byIsbn(isbn: String): List<CatalogBook>
}

/**
 * Orders the [answers] to several passages of one text. Collections contain the same words, but every one of
 * them has another title, while the title of the book itself is a part of many of theirs. So a title that comes
 * up most often goes first, and long lists of titles go last.
 */
internal fun ranked(answers: List<List<CatalogBook>>): List<CatalogBook> {
    val longest = answers.maxOfOrNull { it.size } ?: 0
    val books = (0 until longest).flatMap { i -> answers.mapNotNull { it.getOrNull(i) } }.distinctBy { folded(it.title) to it.authors.map(::folded) }
    val titles = books.map { folded(it.title) }
    fun votes(book: CatalogBook) = folded(book.title).let { title -> if (title.length < 3) 0 else titles.count { title in it } }
    return books.sortedWith(compareBy<CatalogBook> { it.title.length > 60 || ';' in it.title || it.title.count { c -> c == ',' } > 2 }.thenByDescending(::votes))
}

/** Loads an address with these headers and gives up after so many bytes. */
typealias Fetch = (address: String, headers: Map<String, String>, limit: Int) -> ByteArray

/** Behind it a title goes on with a subtitle or a volume. */
internal val TITLE_END = Regex("[.:;(]")

internal const val ANSWER_BYTES = 2 * 1024 * 1024
internal const val COVER_BYTES = 8 * 1024 * 1024

internal fun query(vararg fields: Pair<String, String>) = fields.joinToString("&") { (name, value) -> name + "=" + URLEncoder.encode(value, "UTF-8") }

/** Never writes the address or the headers anywhere: they hold the words and the key of the user. */
fun download(address: String, headers: Map<String, String>, limit: Int): ByteArray {
    val connection = URL(address).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        // Otherwise Android would name the model of the phone.
        connection.setRequestProperty("User-Agent", "Tomesmith")
        for ((name, value) in headers) connection.setRequestProperty(name, value)
        val status = connection.responseCode
        if (headers.isNotEmpty() && (status == 400 || status == 401 || status == 403)) throw CatalogKeyException("The key was refused: $status")
        if (status != HttpURLConnection.HTTP_OK) throw IOException("The catalogue answered $status")
        return connection.inputStream.use { it.readNBytes(limit + 1) }.also { if (it.size > limit) throw IOException("The answer is too large") }
    } finally {
        connection.disconnect()
    }
}
