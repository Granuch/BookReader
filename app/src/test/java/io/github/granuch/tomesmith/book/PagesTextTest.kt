package io.github.granuch.tomesmith.book

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.SizeF
import io.github.granuch.tomesmith.reader.pageIn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesTextTest {
    /** Only the words of a book count here. */
    private class Pages(private vararg val texts: String) : FixedPages {
        var asked = 0
        override val pageCount get() = texts.size
        override val isArt get() = false
        override fun text(page: Int) = texts[page].also { asked++ }
        override fun size(page: Int): SizeF = error("Not needed")
        override fun draw(page: Int, target: Bitmap, place: Matrix) = error("Not needed")
        override fun close() = Unit
    }

    private val book = Pages("A tree and a Tree.\r\n", "", "The street has no-\r\nthing but trees", "Всё")

    private fun find(query: String, limit: Int = 1_000) = runBlocking { PagesText(book).find(query, limit).last() }

    @Test fun everyPlaceHasItsPage() {
        val result = find("TREE")
        assertEquals(listOf(Triple(0, 1, 0), Triple(0, 1, 1), Triple(2, 3, 0), Triple(2, 3, 1)), result.hits.map { Triple(it.start, it.end, it.nth) })
        assertEquals(listOf("tree", "Tree", "tree", "tree"), result.hits.map { it.match })
        assertEquals("nothing but " to "s", result.hits.last().let { it.before.takeLast(12) to it.after })
        assertTrue(result.complete && result.hasWords)
        assertNull("The search is over", result.searched)
    }

    @Test fun linesAreNoBorderForWords() {
        assertEquals("A divided word", 2, find("nothing").hits.single().start)
        assertEquals("Without the dots", 3, find("все").hits.single().start)
        assertEquals("well-Known", pageWords("well-\r\nKnown"))
        assertEquals("one two three", pageWords(" one\r\ntwo\nthree\r\n"))
    }

    @Test fun tooManyPlacesAreCut() {
        val result = find("tree", limit = 3)
        assertEquals(3, result.hits.size)
        assertFalse(result.complete)
        assertTrue(find("   ").hits.isEmpty())
    }

    @Test fun aScanSaysThatItHasNoWords() = runBlocking {
        assertFalse(PagesText(Pages("", " \r\n")).find("tree").last().hasWords)
        assertTrue(PagesText(book).find("nowhere").last().hasWords)
    }

    @Test fun whatWasFoundIsToldOnTheWay() = runBlocking {
        val text = PagesText(book)
        val results = text.find("tree", tellAfterMs = 0).toList()
        assertEquals(listOf(1, 2, 3, 4, null), results.map { it.searched })
        assertEquals(listOf(2, 2, 4, 4, 4), results.map { it.hits.size })
        text.find("street").last()
        assertEquals("Every page is read once", 4, book.asked)
    }

    @Test fun onlyPagesOfTheBookCanBeChosen() {
        assertEquals(listOf(1, 12, null, null, null, null), listOf("1", " 12 ", "0", "13", "", "x").map { pageIn(it, 12) })
    }
}
