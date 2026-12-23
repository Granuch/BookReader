package io.github.granuch.tomesmith.catalog

import java.io.IOException
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.Jsoup

/**
 * The catalogue of Google. It knows more books than Open Library, above all in Russian and Ukrainian and single
 * volumes of a series, but it needs a key. The user brings their own: one inside of an open app would soon be
 * used up by others.
 */
class GoogleBooks(private val key: String, private val fetch: Fetch = ::download) : Catalog {
    override val name = "Google Books"

    override fun search(title: String, author: String): List<CatalogBook> {
        // A title with its volume or its subtitle is often written in another way there.
        val short = title.split(TITLE_END).first().trim()
        return find(title, author).ifEmpty { if (short.isEmpty() || short == title.trim()) emptyList() else find(short, author) }
    }

    private fun find(title: String, author: String): List<CatalogBook> {
        // The quotation marks keep several words together, so there must be none inside.
        val words = listOf("intitle" to title, "inauthor" to author).mapNotNull { (field, text) -> text.replace('"', ' ').trim().ifEmpty { null }?.let { "$field:\"$it\"" } }
        return if (words.isEmpty()) emptyList() else ask(words.joinToString(" "))
    }

    override fun byIsbn(isbn: String): List<CatalogBook> = ask("isbn:$isbn")

    /** Looks for these words inside of the books. */
    fun byPassage(words: String): List<CatalogBook> = words.replace('"', ' ').trim().let { if (it.isEmpty()) emptyList() else ask("\"$it\"") }

    private fun ask(words: String): List<CatalogBook> {
        val query = query("q" to words, "maxResults" to "10", "printType" to "books", "fields" to FIELDS)
        // In a header, because addresses end up in more places than headers do.
        return parse(fetch("https://www.googleapis.com/books/v1/volumes?$query", mapOf("X-goog-api-key" to key), ANSWER_BYTES).decodeToString())
    }

    private fun parse(answer: String): List<CatalogBook> = try {
        // Without any book the list itself is missing.
        val books = JSONObject(answer).optJSONArray("items")
        if (books == null) emptyList() else List(books.length()) { read(books.getJSONObject(it).getJSONObject("volumeInfo")) }.filterNotNull().distinct()
    } catch (e: JSONException) {
        throw IOException("The catalogue gave another answer", e)
    }

    private fun read(book: JSONObject): CatalogBook? {
        val title = book.text("title") ?: return null
        val picture = book.optJSONObject("imageLinks")?.text("thumbnail")?.let(::plain)
        return CatalogBook(
            title = listOfNotNull(title, book.text("subtitle")).joinToString(". "),
            authors = book.optJSONArray("authors")?.texts().orEmpty(),
            year = book.text("publishedDate")?.take(4)?.toIntOrNull(),
            thumbnail = picture,
            picture = picture?.let { "$it&fife=w600-h900" },
            source = name,
            // Mostly plain text, but some publishers send HTML.
            annotation = book.text("description")?.replace(LINE_END, "\n")?.lines()?.map { Jsoup.parse(it).text().trim() }?.filter { it.isNotEmpty() }?.joinToString("\n")?.ifEmpty { null },
        )
    }

    /** Encrypted, without the paper curl that Google draws into the corner, and only from Google itself. */
    private fun plain(address: String): String? =
        address.replaceFirst("http://", "https://").replace("&edge=curl", "").takeIf { it.startsWith("https://books.google.") }

    private companion object {
        const val FIELDS = "items(volumeInfo(title,subtitle,authors,publishedDate,imageLinks/thumbnail,description))"
        val LINE_END = Regex("<br[^>]*>|</p>", RegexOption.IGNORE_CASE)
    }
}
