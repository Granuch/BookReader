package io.github.granuch.tomesmith.book

import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Searches in the words of a PDF, page by page. A long book takes a few seconds the first time, so what was found
 * is told while the search goes on. A hit begins at its page and ends at the next one, as every place in a PDF.
 */
class PagesText(private val book: FixedPages) {
    /** Two searches at once would only wait for each other. */
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val pages = arrayOfNulls<SearchBlock>(book.pageCount)

    /** The last result is the only one whose [SearchResult.searched] is null. */
    fun find(query: String, limit: Int = 1_000, tellAfterMs: Long = 300): Flow<SearchResult> = flow {
        val wanted = folded(collapse(query))
        if (wanted.isBlank()) return@flow emit(SearchResult(query, emptyList(), complete = true))
        val hits = ArrayList<SearchHit>()
        var hasWords = false
        var told = System.nanoTime()
        for (page in pages.indices) {
            val block = pages[page] ?: SearchBlock(page, read(page)).also {
                pages[page] = it
                // Lets a page be drawn in between, because the file can do only one thing at a time.
                delay(1)
            }
            hasWords = hasWords || block.text.isNotEmpty()
            block.places(wanted).forEachIndexed { i, (from, to) ->
                if (hits.size == limit) return@flow emit(SearchResult(query, hits, complete = false))
                hits += block.hit(from, to).copy(start = page, end = page + 1, nth = i)
            }
            if (System.nanoTime() - told > tellAfterMs * 1_000_000) {
                told = System.nanoTime()
                emit(SearchResult(query, hits.toList(), complete = true, searched = page + 1))
            }
        }
        emit(SearchResult(query, hits, complete = true, hasWords = hasWords))
    }.flowOn(worker)

    private fun read(page: Int): String = try {
        pageWords(book.text(page))
    } catch (e: IOException) {
        Log.w("PagesText", "A page is damaged, the others may still be fine", e)
        ""
    }
}

/** The text of a page as one line: nobody knows where a paragraph ends, and a word that was divided is whole again. */
internal fun pageWords(text: String): String = collapse(text.replace(DIVIDED, "").replace(LINE_END_HYPHEN, "-"))

/** Such a hyphen is nearly always there only because the line was full; `PageText` thinks the same. */
private val DIVIDED = Regex("-\\r?\\n(?=\\p{Ll})")
private val LINE_END_HYPHEN = Regex("-\\r?\\n")
