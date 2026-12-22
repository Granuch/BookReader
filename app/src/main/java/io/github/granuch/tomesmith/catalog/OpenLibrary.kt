package io.github.granuch.tomesmith.catalog

import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The open catalogue openlibrary.org. It needs no key. */
class OpenLibrary(private val fetch: Fetch = ::download) : Catalog {
    override val name = "Open Library"

    override fun search(title: String, author: String): List<CatalogBook> {
        val words = listOf("title" to title.trim(), "author" to author.trim()).filter { it.second.isNotEmpty() }
        return if (words.isEmpty()) emptyList() else ask(*words.toTypedArray())
    }

    override fun byIsbn(isbn: String): List<CatalogBook> = ask("isbn" to isbn)

    private fun ask(vararg words: Pair<String, String>): List<CatalogBook> {
        val query = query(*words, "fields" to FIELDS, "limit" to "10")
        return parse(fetch("https://openlibrary.org/search.json?$query", emptyMap(), ANSWER_BYTES).decodeToString())
    }

    private fun parse(answer: String): List<CatalogBook> = try {
        val books = JSONObject(answer).getJSONArray("docs")
        List(books.length()) { read(books.getJSONObject(it)) }.filterNotNull().distinct()
    } catch (e: JSONException) {
        throw IOException("The catalogue gave another answer", e)
    }

    private fun read(book: JSONObject): CatalogBook? {
        val edition = book.optJSONObject("editions")?.optJSONArray("docs")?.optJSONObject(0)
        val cover = edition?.number("cover_i") ?: book.number("cover_i")
        fun address(size: String) = cover?.let { "https://covers.openlibrary.org/b/id/$it-$size.jpg?default=false" }
        return CatalogBook(
            title = edition?.text("title") ?: book.text("title") ?: return null,
            authors = book.optJSONArray("author_name")?.texts().orEmpty(),
            year = book.optInt("first_publish_year").takeIf { it > 0 },
            thumbnail = address("M"),
            picture = address("L"),
            source = name,
        )
    }

    // A missing picture is -1 in some records.
    private fun JSONObject.number(name: String) = optLong(name).takeIf { it > 0 }

    private companion object {
        // The edition is the one that fits the words: it has the title and the cover in the same language.
        const val FIELDS = "title,author_name,first_publish_year,cover_i,editions,editions.title,editions.cover_i"
    }
}

internal fun JSONObject.text(name: String) = if (isNull(name)) null else optString(name).trim().ifEmpty { null }

internal fun JSONArray.texts() = List(length()) { optString(it).trim() }.filter { it.isNotEmpty() }
