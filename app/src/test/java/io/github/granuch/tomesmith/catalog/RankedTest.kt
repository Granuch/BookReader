package io.github.granuch.tomesmith.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class RankedTest {
    private fun book(title: String, author: String = "Иван Гончаров") = CatalogBook(title, listOf(author), null, null, null, "Google Books")

    @Test fun theTitleInMostAnswersGoesFirst() {
        val list = "Мертвые души, Тарас Бульба, Идиот, Обломов"
        val answers = listOf(
            listOf(book(list), book("Обыкновенная история. Обломов. Обрыв"), book("Обломов")),
            listOf(book("Типы характеров"), book("ОБЛОМОВ", "ИВАН ГОНЧАРОВ"), book("Обломов. Роман")),
        )
        val titles = ranked(answers).map { it.title }
        assertEquals("The same book twice counts once", 5, titles.size)
        assertEquals("обломов", titles.first().lowercase())
        assertEquals(list, titles.last())
    }

    @Test fun oneAnswerKeepsItsOrder() {
        val books = listOf(book("Степь"), book("Вий"), book("Нос"))
        assertEquals(books, ranked(listOf(books, emptyList())))
        assertEquals(emptyList<CatalogBook>(), ranked(emptyList()))
    }
}
