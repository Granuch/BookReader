package io.github.granuch.tomesmith.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageLettersTest {
    /** Every letter is 10 wide and every line 20 high. */
    private fun run(block: Int, start: Int, line: Int, text: String, x: Int = 0, top: Int = 0, height: Int = 20) =
        LetterRun(block, start, text, line * 20f + top, line * 20f + top + height, FloatArray(text.length + 1) { (x + it) * 10f })

    // "It's a well-", "known road," / "Yes"; the comma is followed by the mark of a footnote.
    private val page = PageLetters(
        listOf(
            run(0, 100, 0, "It's a well-"),
            run(0, 112, 1, "known road,"),
            run(0, 123, 1, "1", x = 11, top = 2, height = 9),
            run(1, 124, 2, "Yes"),
        ),
    )

    private fun word(x: Int, line: Int) = page.wordAt(x * 10f + 5, line * 20f + 10)

    @Test fun findsWholeWords() {
        assertEquals(TextRange(100, 104), word(1, 0))
        assertEquals("Also over the end of a line", TextRange(107, 117), word(8, 0))
        assertEquals(TextRange(107, 117), word(0, 1))
        assertEquals("The space after a word", TextRange(107, 117), word(5, 1))
        assertEquals("The next paragraph is another word, although nothing lies between them", TextRange(124, 127), word(0, 2))
        assertEquals("Beside the text the nearest one", TextRange(124, 127), word(30, 2))
    }

    @Test fun findsGapsAndLetters() {
        assertEquals("An end never cuts a word", 100, page.gapAt(11f, 10f))
        assertEquals(104, page.gapAt(31f, 10f))
        assertEquals(105, page.gapAt(51f, 10f))
        assertEquals("The word began in the line above", 117, page.gapAt(21f, 30f))
        assertEquals("After the comma", 123, page.gapAt(108f, 30f))
        assertEquals("Right of a short line, not in the longer one above", 127, page.gapAt(100f, 45f))
        assertEquals("Below the page", 127, page.gapAt(500f, 900f))
        assertEquals(100, page.gapAt(-5f, -50f))
        assertEquals(125, page.letterUnder(15f, 50f))
        assertEquals(123, page.letterUnder(115f, 32f))
        assertNull(page.letterUnder(50f, 50f))
        assertNull(page.letterUnder(5f, 90f))
    }

    @Test fun aSelectionHasOneAreaInEveryLine() {
        assertEquals(
            listOf(Area(70f, 0f, 120f, 20f), Area(0f, 20f, 120f, 40f), Area(0f, 40f, 10f, 60f)),
            page.areas(TextRange(107, 125)),
        )
        assertEquals("From the page before", listOf(Area(0f, 0f, 20f, 20f)), page.areas(TextRange(50, 102)))
        assertEquals(emptyList<Area>(), page.areas(TextRange(50, 100)))
    }

    @Test fun theFirstDragGoesByWordsInBothDirections() {
        val selector = TextSelector()
        selector.begin(page, 55f, 10f)
        assertEquals(TextRange(105, 106), selector.range)
        selector.drag(page, 5f, 30f)
        assertEquals(TextRange(105, 117), selector.range)
        selector.drag(page, 5f, 10f)
        assertEquals(TextRange(100, 106), selector.range)
    }

    @Test fun anEndCanBePulledOverTheOther() {
        val selector = TextSelector()
        selector.begin(page, 5f, 10f)
        selector.grab(end = true)
        selector.drag(page, 60f, 10f)
        assertEquals(TextRange(100, 106), selector.range)
        selector.drag(page, 0f, 10f)
        assertEquals("Something always stays selected", TextRange(100, 106), selector.range)
        selector.grab(end = false)
        selector.drag(page, 110f, 30f)
        assertEquals(TextRange(106, 123), selector.range)
    }

    /** The space behind the last line used to come with the place where the next page begins. */
    @Test fun aLetterWithAWrongPlaceIsNotTheEndOfThePage() {
        val divided = PageLetters(
            listOf(run(0, 100, 0, "One two"), run(0, 107, 1, " three four"), run(0, 118, 2, " five six"), LetterRun(0, 127, " ", 0f, 20f, floatArrayOf(400f, 400f))),
        )
        val selector = TextSelector()
        selector.begin(divided, 25f, 30f)
        assertEquals(TextRange(108, 113), selector.range)
        selector.grab(end = true)
        selector.drag(divided, 110f, 30f)
        assertEquals("Along the line", TextRange(108, 118), selector.range)
        assertEquals(0, selector.wantedTurn)
        selector.drag(divided, 45f, 50f)
        assertEquals("One line further", TextRange(108, 123), selector.range)
        selector.grab(end = false)
        selector.drag(divided, 40f, 10f)
        assertEquals("The beginning goes up", TextRange(104, 123), selector.range)
        assertEquals(0, selector.wantedTurn)
        selector.grab(end = true)
        selector.drag(divided, 45f, 70f)
        assertEquals("The end of the page is still below its last line", 1, selector.wantedTurn)
    }

    @Test fun onlyTheEndOfThePageAsksForTheNextOne() {
        val selector = TextSelector()
        selector.begin(page, 5f, 50f)
        assertEquals("Nobody has moved yet", 0, selector.wantedTurn)
        selector.begin(page, 5f, 10f)
        selector.grab(end = true)
        selector.drag(page, 28f, 50f)
        assertEquals(TextRange(100, 127), selector.range)
        assertEquals("The last word can be selected in peace", 0, selector.wantedTurn)
        selector.drag(page, 300f, 70f)
        assertEquals(1, selector.wantedTurn)
        // The next page: the beginning of the selection is not on it.
        val next = PageLetters(listOf(run(2, 127, 0, "Then more")))
        selector.drag(next, 40f, 10f)
        assertEquals(TextRange(100, 131), selector.range)
        assertEquals(0, selector.wantedTurn)
        selector.grab(end = false)
        selector.drag(next, -1f, 10f)
        assertEquals("Back to the page where it began", -1, selector.wantedTurn)
    }
}
