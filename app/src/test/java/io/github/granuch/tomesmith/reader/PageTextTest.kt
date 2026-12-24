package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.PageLetter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTextTest {
    /** Every letter has 8 of 10 with ink; a space has none, and neither has the end of a line. A hyphen at the end of a line is one letter. */
    private fun line(text: String, x: Int, y: Int, last: Boolean = false): List<PageLetter?> = text.mapIndexed { i, c ->
        val left = x + 10f * i
        when {
            c == ' ' -> null
            c == '-' && i == text.lastIndex -> PageLetter("-", left, y + 6f, left + 8, y + 8f, endsLine = true)
            c in "acemnorsuvwxz" -> PageLetter(c.toString(), left, y + 4f, left + 8, y + 12f)
            else -> PageLetter(c.toString(), left, y.toFloat(), left + 8, y + 12f)
        }
    } + if (last || text.endsWith('-')) emptyList() else listOf(null, null)

    // Two columns: "The well-" / "known con-" / "nection." and, beside the first lines, "A big" / "tree".
    private val source = line("The well-", 0, 0) + line("known con-", 0, 20) + line("nection.", 0, 40) + line("A big", 200, 1) + line("tree", 200, 21, last = true)
    private val page = PageText(source)

    private fun at(text: String, from: Int = 0) = source.joinToString("") { it?.text ?: " " }.indexOf(text, from)

    @Test fun findsWordsAlsoOverTheEndOfALine() {
        assertEquals("The", page.words(page.letters.wordAt(15f, 5f)))
        assertEquals("connection", page.words(page.letters.wordAt(75f, 25f)))
        assertEquals("connection", page.words(page.letters.wordAt(5f, 45f)))
        assertEquals("The words of a page are one line", "The wellknown connection. A big tree", page.words(TextRange(0, source.size)))
    }

    @Test fun aSearchFindsTheSamePlacesAsInTheWholeBook() {
        assertEquals(listOf(TextRange(at("known con-") + 6, at("nection.") + 7)), page.find("Connection"))
        assertEquals("known", page.words(page.find("KNOWN").single()))
        assertEquals("In the order of the page", listOf(0 to 1, at("tree") to at("tree") + 1), page.find("t").let { listOf(it.first(), it.last()) }.map { it.start to it.end })
        assertEquals("Over the end of a line", "A big tree", page.words(page.find("a  big\ntree").single()))
        assertEquals(emptyList<TextRange>(), page.find("nowhere"))
        assertEquals(emptyList<TextRange>(), page.find("  "))
    }

    @Test fun theOtherColumnIsNotTouched() {
        assertEquals("big", page.words(page.letters.wordAt(235f, 5f)))
        assertEquals("Its line lies a little lower", "big", page.words(page.letters.wordAt(235f, 6f)))
        assertEquals("tree", page.words(page.letters.wordAt(500f, 28f)))
        assertEquals("Right of the line, but not yet in the other column", "wellknown", page.words(page.letters.wordAt(110f, 7f)))
        val selector = TextSelector()
        selector.begin(page.letters, 15f, 5f)
        selector.grab(end = true)
        selector.drag(page.letters, 300f, 900f)
        assertEquals("A quote stays on its page", 0, selector.wantedTurn)
    }

    @Test fun spacesLieBetweenTheLetters() {
        val areas = page.letters.areas(TextRange(0, at("well")))
        assertEquals(1, areas.size)
        assertEquals("Up to the next word", 0f to 40f, areas[0].left to areas[0].right)
        assertTrue("The ink and a little more", areas[0].top < 0 && areas[0].bottom > 12)
        assertEquals("One area for every line", 3, page.letters.areas(TextRange(0, at("A big"))).size)
        assertEquals("In the middle of the gap", 9f, page.letters.areas(TextRange(0, 1)).single().right)
    }

    @Test fun lettersThatAreDrawnAsOneShareItsPlace() {
        val word = PageText(listOf(PageLetter("f", 0f, 0f, 12f, 10f), PageLetter("i", 0f, 0f, 12f, 10f), PageLetter("t", 13f, 0f, 19f, 10f)))
        assertEquals("fit", word.words(word.letters.wordAt(3f, 5f)))
        assertEquals(listOf(6f), word.letters.areas(TextRange(0, 1)).map { it.right })
        assertEquals(1, word.letters.areas(TextRange(0, 3)).size)
    }

    @Test fun wordsAreFoundAgainWhenTheLettersAreCountedDifferently() {
        val big = TextRange(at("big"), at("big") + 3)
        assertEquals(big, page.locate("big", big))
        assertEquals(big, page.locate("big", TextRange(3, 6)))
        assertEquals("connection. A", page.words(page.locate("connection. A", TextRange(0, 1))!!))
        assertNull(page.locate("river", big))
        assertNull(page.locate("", big))
        val twice = PageText(line("tree and tree", 0, 0, last = true))
        assertEquals("The nearest one", TextRange(9, 13), twice.locate("tree", TextRange(8, 12)))
    }

    @Test fun aScannedPageHasNoWords() {
        val empty = PageText(emptyList())
        assertTrue(empty.letters.isEmpty)
        assertEquals("", empty.words(TextRange(0, 5)))
        assertTrue(PageText(listOf(null, null)).letters.isEmpty)
    }
}
