package io.github.granuch.tomesmith.book

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookCluesTest {
    private val text = "It was a long and quiet evening on the old road to the mill."

    private fun page(vararg lines: String) = readTitlePage(lines.toList() + text.repeat(3))?.let { it.title to it.author }

    @Test fun readsATitlePage() {
        assertEquals("Moby-Dick" to "Herman Melville", page("MOBY-DICK;".replace("MOBY-DICK", "Moby-Dick"), "or, THE WHALE.", "By Herman Melville", "CONTENTS", "Loomings"))
        assertEquals("Dracula" to "Bram Stoker", page("Dracula", "_by_", "Bram Stoker", "Grosset, Publishers"))
        assertEquals("Степь" to "А. П. Чехов", page("А. П. Чехов", "Степь", "(История одной поездки)"))
        assertEquals("Обломов" to "Иван Александрович Гончаров", page("Иван Александрович Гончаров", "Обломов", "Роман в четырех частях"))
        assertEquals("Лісова пісня" to "Леся Українка", page("Леся Українка", "Лісова пісня"))
        assertEquals("Герой нашего времени" to "Михаил Лермонтов", page("Михаил Лермонтов. Герой нашего времени", "Предисловие"))
        assertEquals("Treasure Island" to "Robert Louis Stevenson", page("cover", "Treasure Island", "Robert Louis Stevenson"))
        assertEquals("Brackets hold remarks", "Вий" to "Николай Васильевич Гоголь", page("Николай Васильевич Гоголь", "Вий [*]"))
    }

    @Test fun doesNotTakeATitleForAPerson() {
        assertEquals("Тарас Бульба" to null, page("Тарас Бульба", "Повесть"))
        assertEquals("Тарас Бульба" to "Н. В. Гоголь", page("Н. В. Гоголь", "Тарас Бульба"))
        assertEquals("The Time Machine" to "H. G. Wells", page("/", "The Time Machine", "An Invention", "by H. G. Wells"))
        assertEquals("Frankenstein" to null, page("Frankenstein", "The Modern Prometheus"))
    }

    @Test fun aTextThatBeginsAtOnceHasNoTitlePage() {
        assertNull(page())
        assertNull(page("Глава первая", "Степь"))
        assertNull(page("I", "Степь"))
        assertNull(page("Unknown"))
        assertNull(readTitlePage(emptyList()))
    }

    @Test fun volumesHaveTitlesOfTheirOwn() {
        assertEquals("Школа у моря. Второй год. Девятый том" to null, page("Школа у моря", "Второй год", "Девятый том", "Перевод выполнен Кем-то", "t.me/somebody"))
        assertEquals("Второй год 9.5 том" to null, page("Второй год 9.5 том", "ПЕРЕВОД ВЫПОЛНЕН", "КЕМ-ТО"))
        assertEquals("The School. Volume 2" to "Ann Example", page("The School", "Volume 2", "by Ann Example"))
        assertEquals("The author stands between them", "The School" to "Ann Example", page("The School", "by Ann Example", "Volume 2"))
        assertNull("A chapter is no title", page("Монолог Марены", "Мне было холодно."))
        assertNull(page("Пролог: «Начало»"))
    }

    @Test fun readsWhichVolumeItIs() {
        fun volume(vararg lines: String) = findClues(lines.toList()).volume
        for ((line, number) in listOf("Второй год 9.5 том" to 9.5, "2 ГОД 12 ТОМ" to 12.0, "Восьмой том второй год" to 8.0, "Девятый\u00A0том" to 9.0, "Том 3" to 3.0, "The School, Vol. 4" to 4.0, "Volume 7,5" to 7.5, "Том первый" to 1.0)) assertEquals(line, number, volume("Школа", line))
        for (line in listOf("Второй год", "Томск 12", "Volume of trade", "Собрание сочинений, том 10")) assertNull(line, volume(line))
        assertNull("In the text it may be any book", volume("Она читала весь вечер и никак не могла остановиться, потому что книга была о ней самой и о море.", "Том 3"))
    }

    @Test fun findsTheNumberOfTheBook() {
        assertEquals("9780141439518", findIsbn(listOf("Printed in 2003", "ISBN 978-0-14-143951-8 (paperback)")))
        assertEquals("With an X", "080442957X", findIsbn(listOf("ISBN: 0-8044-2957-X")))
        assertEquals("On the last page", "9780141439518", findIsbn(List(1000) { text } + "ISBN 9780141439518"))
        assertNull("A wrong check digit", findIsbn(listOf("ISBN 978-0-14-143951-9")))
        assertNull("Any other number", findIsbn(listOf("Tel. 9780141439518")))
        assertNull("Not in the middle, where other books are named", findIsbn(List(500) { text } + "ISBN 9780141439518" + List(500) { text }))
        assertEquals("The file may know it", "9780141439518", findClues(emptyList(), "isbn:9780141439518").isbn)
        assertNull(findClues(emptyList(), "0b5a3c1e-1111-2222-3333-444455556666").isbn)
        assertNull(readIsbn("0000000000"))
    }

    @Test fun passagesComeFromTheMiddle() {
        val words = listOf("alpha", "bravo", "carol", "delta", "early", "fancy", "grand", "hotel", "india", "jolly", "karma")
        val lines = List(100) { i -> words.joinToString(" ") { it + ('a' + i / 26) + ('a' + i % 26) } + "." }
        val passages = findPassages(lines)
        assertEquals(20, passages.size)
        assertEquals("Always the same", passages, findPassages(lines))
        for (passage in passages) {
            assertEquals(passage, 8, passage.split(' ').size)
            val line = lines.indexOfFirst { passage in it }
            assertTrue("$line", line in 20 until 80)
        }
        assertEquals(emptyList<String>(), findPassages(emptyList()))
        assertEquals("Numbers and short sentences", emptyList<String>(), findPassages(List(50) { "Short one. In 1888 there were a few more words than that here." }))
    }

    @Test fun aLineBrokenByTheBookIsALine() = runBlocking {
        val content = ContentBuilder().apply {
            startBlock(ContentBuilder.Block.TITLE)
            text("Tom & Jerry")
            lineBreak()
            text("by <Nobody>")
            startBlock(ContentBuilder.Block.PARAGRAPH)
            text("Com\u00ADplete")
        }.build(emptyMap(), "en")
        assertEquals(listOf("Tom & Jerry", "by <Nobody>", "Complete"), BookText(content).lines())
    }

    @Test fun lettersOfAPageBecomeLines() {
        fun line(words: String, top: Float) = words.mapIndexed { i, c -> if (c == ' ') null else PageLetter(c.toString(), i * 5f, top, i * 5f + 4, top + 10) }
        val long = "a line that reaches the right edge of its own page"
        assertEquals(listOf("The Steppe", "by Anton Chekhov", "$long and goes on"), linesOf(line("The Steppe", 0f) + line("by Anton Chekhov", 40f) + line(long, 80f) + line("and goes on", 92f)))
        assertEquals(emptyList<String>(), linesOf(listOf(null, null)))
    }
}
