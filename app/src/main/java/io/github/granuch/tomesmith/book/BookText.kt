package io.github.granuch.tomesmith.book

import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A place where the words were found, with a little of the text around it. In a PDF it is the [nth] one on its page, counted from 0. */
data class SearchHit(val start: Int, val end: Int, val before: String, val match: String, val after: String, val nth: Int = 0)

/**
 * [complete] is false when there are more hits than anybody would look through. While a PDF is still being searched,
 * [searched] is the number of pages that are done. [hasWords] is false for a book of pictures only, such as a scan.
 */
class SearchResult(val query: String, val hits: List<SearchHit>, val complete: Boolean, val searched: Int? = null, val hasWords: Boolean = true)

/**
 * The plain text of a book for searching. It is read from the HTML of the parts, so the places are
 * counted exactly as on the page. Words are found inside one paragraph only.
 */
class BookText(private val content: BookContent) {
    private val blocks by lazy { content.parts.flatMap { blocks(it.html) } }

    /** Ignores case, the dots of the Russian letter yo, and invisible hyphens. */
    suspend fun find(query: String, limit: Int = 1_000): SearchResult = withContext(Dispatchers.Default) {
        val wanted = Folded(collapse(query)).text
        val hits = ArrayList<SearchHit>()
        if (wanted.isBlank()) return@withContext SearchResult(query, hits, complete = true)
        for (block in blocks) {
            ensureActive()
            for ((from, to) in block.places(wanted)) {
                if (hits.size == limit) return@withContext SearchResult(query, hits, complete = false)
                hits += block.hit(from, to)
            }
        }
        SearchResult(query, hits, complete = true)
    }

    /** The words from [start] up to, but not including, [end]. Every paragraph is a line, and invisible hyphens are left out. */
    suspend fun text(start: Int, end: Int): String = withContext(Dispatchers.Default) {
        // A picture is a block without words.
        blocks.filter { it.text.isNotEmpty() && it.start < end && it.start + it.text.length > start }
            .joinToString("\n") { it.text.substring((start - it.start).coerceAtLeast(0), (end - it.start).coerceAtMost(it.text.length)) }
            .replace(SOFT_HYPHEN.toString(), "")
    }

    /** The whole text as one line, without invisible hyphens, and where every sign of it comes from. */
    private val line by lazy {
        val out = StringBuilder(content.length)
        val places = IntArray(content.length + blocks.size)
        for (block in blocks) {
            block.text.forEachIndexed { i, c ->
                if (c != SOFT_HYPHEN) {
                    places[out.length] = block.start + i
                    out.append(c)
                }
            }
            // The end of a paragraph separates words like a space does.
            places[out.length] = block.start + block.text.length
            out.append(' ')
        }
        out.toString() to places
    }

    /**
     * Finds [words], as [text] or [excerpt] gave them, in this book, which may be another version of the one
     * they come from. Of several places the one nearest to [near] counts. Null when the words have changed.
     */
    suspend fun locate(words: String, near: Int): Pair<Int, Int>? = withContext(Dispatchers.Default) {
        val wanted = words.replace('\n', ' ').trim()
        if (wanted.isEmpty()) return@withContext null
        val (text, places) = line
        generateSequence(text.indexOf(wanted)) { text.indexOf(wanted, it + 1) }.takeWhile { it >= 0 }
            .map { places[it] to places[it + wanted.length - 1] + 1 }.minByOrNull { abs(it.first - near) }
    }

    /** All paragraphs. A line that the book breaks itself, as on a title page, is a line here too. */
    suspend fun lines(): List<String> = withContext(Dispatchers.Default) {
        content.parts.flatMap { part -> eachBlock(part.html) { _, from, to -> plain(part.html.substring(from, to).replace("<br>", "\n")) } }
            .flatMap { it.replace(SOFT_HYPHEN.toString(), "").lines() }.filter { it.isNotBlank() }
    }

    /** The words that follow [start], as one line that ends with a whole word. */
    suspend fun excerpt(start: Int, limit: Int = 160): String {
        val words = text(start, start + limit).replace('\n', ' ').trim()
        return if (start + limit >= content.length) words else words.substringBeforeLast(' ') + "\u2026"
    }

    private companion object {
        /** Relies on the form that [ContentBuilder] writes. */
        fun blocks(html: String): List<SearchBlock> = eachBlock(html) { start, from, to -> SearchBlock(start, plain(html, from, to)) }

        /** Gives [read] the offset of every block and the place of its text in [html]. */
        inline fun <T> eachBlock(html: String, read: (start: Int, from: Int, to: Int) -> T): List<T> {
            val found = ArrayList<T>()
            var at = 0
            while (true) {
                val mark = html.indexOf(MARK, at)
                if (mark < 0) return found
                val quote = html.indexOf('"', mark + MARK.length)
                val tag = html.substring(html.lastIndexOf('<', mark) + 1, mark).substringBefore(' ')
                val end = html.indexOf("</$tag>", quote)
                found += read(html.substring(mark + MARK.length, quote).toInt(), quote + 2, end)
                at = end
            }
        }

        const val MARK = " data-o=\""

        fun plain(html: String, from: Int = 0, to: Int = html.length): String {
            val out = StringBuilder(to - from)
            var i = from
            while (i < to) {
                when (html[i]) {
                    '<' -> {
                        // The value of an attribute may contain the closing character.
                        var quoted = false
                        while (quoted || html[i] != '>') if (html[i++] == '"') quoted = !quoted
                    }
                    '&' -> {
                        val end = html.indexOf(';', i)
                        out.append(
                            when (html.substring(i + 1, end)) {
                                "lt" -> '<'
                                "gt" -> '>'
                                else -> '&'
                            },
                        )
                        i = end
                    }
                    else -> out.append(html[i])
                }
                i++
            }
            return out.toString()
        }
    }
}

/** A piece of text in which words are looked for: a paragraph, or a page of a PDF. */
internal class SearchBlock(val start: Int, val text: String) {
    private val folded = Folded(text)

    /** Where the [wanted] words, which have to be [folded], begin and end in the text. */
    fun places(wanted: String): Sequence<Pair<Int, Int>> = folded.places(wanted)

    fun hit(from: Int, to: Int) = SearchHit(
        start = start + from,
        end = start + to,
        before = text.substring(0, from).let { all ->
            if (all.length <= BEFORE) all else "\u2026" + all.takeLast(BEFORE).let { it.substring(it.indexOf(' ') + 1) }
        },
        match = text.substring(from, to),
        after = text.substring(to).let { all -> if (all.length <= AFTER) all else all.take(AFTER).substringBeforeLast(' ') + "\u2026" },
    )

    private companion object {
        const val BEFORE = 40
        const val AFTER = 80
    }
}

/** The text in the form in which it is compared. */
internal class Folded(source: String) {
    val text: String

    /** Where every character comes from; null when none was left out. */
    private val places: IntArray?

    init {
        val out = StringBuilder(source.length)
        var kept = IntArray(0)
        var skipped = false
        source.forEachIndexed { i, c ->
            if (c == SOFT_HYPHEN || c == STRESS) {
                if (!skipped) kept = IntArray(source.length) { it }
                skipped = true
            } else {
                if (skipped) kept[out.length] = i
                out.append(fold(c))
            }
        }
        text = out.toString()
        places = if (skipped) kept else null
    }

    private fun original(index: Int) = places?.get(index) ?: index

    /** The beginning and the end of every place with the [wanted] words, which are folded too, in the original text. */
    fun places(wanted: String): Sequence<Pair<Int, Int>> = generateSequence(text.indexOf(wanted)) { text.indexOf(wanted, it + wanted.length) }.takeWhile { it >= 0 }
        .map { original(it) to original(it + wanted.length - 1) + 1 }

    private fun fold(c: Char): Char = when (val small = c.lowercaseChar()) {
        '\u0451' -> '\u0435'
        '\u00A0', '\u202F' -> ' '
        '\u2019' -> '\''
        else -> small
    }
}

private const val SOFT_HYPHEN = '\u00AD'
private const val STRESS = '\u0301'

/** Texts that differ only in case, the dots of the Russian letter yo or invisible signs become the same. */
internal fun folded(text: String): String = Folded(text).text
