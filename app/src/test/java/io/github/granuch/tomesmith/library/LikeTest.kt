package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookClues
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import org.junit.Assert.assertEquals
import org.junit.Test

class LikeTest {
    private val kin = LibraryBook(1, "Школа у моря, 1", "Анна Пример, Второй Автор", null, BookFormat.EPUB, BookStatus.PLANNED, 0, null, null, null, series = "Школа у моря", seriesNumber = 1.0)
    private val bare = BookFields("897466496f6d01493e42c5c6c5e520fa", "Alex", "", "", "О море")

    @Test fun takesTheAuthorAndTheSeriesButNotTheVolume() {
        assertEquals(BookFields("Второй год 9.5 том", "Анна Пример\nВторой Автор", "Школа у моря", "9.5", "О море"), bare.like(kin, BookClues("Второй год 9.5 том", volume = 9.5)))
        assertEquals("Without a volume it stays open", BookFields("Школа у моря", "Анна Пример\nВторой Автор", "Школа у моря", "", "О море"), bare.like(kin, BookClues()))
    }

    @Test fun keepsWhatTheOtherBookDoesNotKnow() {
        val typed = BookFields("Мой заголовок", "", "Моя серия", "4")
        assertEquals(BookFields("Мой заголовок", "Анна Пример\nВторой Автор", "Моя серия", "4"), typed.like(kin.copy(series = null, seriesNumber = null), BookClues(volume = 9.0)))
    }
}
