package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.settings.LibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesTest {
    private fun volume(id: Long, number: Double?, series: String? = "Дорога", format: BookFormat = BookFormat.EPUB, status: BookStatus = BookStatus.PLANNED, readAt: Long? = null) =
        LibraryBook(id, "Том $id", null, null, format, status, 0, null, null, readAt, series = series, seriesNumber = number)

    private fun next(book: LibraryBook, vararg others: LibraryBook) = nextVolume(book, others.toList() + book)?.let { it.book.id to it.skipped }

    @Test fun theNearestLaterVolumeIsNext() {
        assertEquals(3L to null, next(volume(1, 2.0), volume(2, 4.0), volume(3, 3.0), volume(4, 1.0), volume(5, null), volume(6, 3.0, "Другая")))
        assertEquals("Spelled in another way", 2L to null, next(volume(1, 1.0, "Чёрный лес"), volume(2, 2.0, "черный Лес")))
        assertNull("The last one", next(volume(1, 4.0), volume(2, 4.0, format = BookFormat.FB2), volume(3, 3.0)))
        assertNull(next(volume(1, null), volume(2, 2.0)))
        assertNull("Books without a series do not belong together", next(volume(1, 1.0, null), volume(2, 2.0, null)))
    }

    @Test fun halfVolumesComeInBetween() {
        assertEquals(3L to null, next(volume(1, 9.0), volume(2, 10.0), volume(3, 9.5)))
        assertEquals(2L to null, next(volume(3, 9.5), volume(1, 9.0), volume(2, 10.0)))
    }

    @Test fun missingVolumesAreNamed() {
        assertEquals(2L to 2..2, next(volume(1, 1.0), volume(2, 3.0)))
        assertEquals(2L to 10..12, next(volume(1, 9.5), volume(2, 12.5)))
    }

    @Test fun theSameFormatGoesFirst() {
        assertEquals(3L to null, next(volume(1, 1.0), volume(2, 2.0, format = BookFormat.FB2), volume(3, 2.0)))
        assertEquals(2L to null, next(volume(1, 1.0), volume(2, 2.0, format = BookFormat.FB2), volume(3, 3.0)))
    }

    @Test fun aSeriesCountsVolumesAndNotFiles() {
        val books = listOf(
            volume(4, 5.0), volume(1, 1.0, status = BookStatus.FINISHED), volume(2, 1.0, format = BookFormat.FB2), volume(3, 2.5),
            volume(5, null), volume(6, null, status = BookStatus.FINISHED), volume(7, 2.0, "Другая"),
        )
        val series = seriesDetails("дорога", books, mapOf(1L to 5L, 2L to 6L, 7L to 100L))
        assertEquals("Дорога", series.name)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), series.books.map { it.id })
        assertEquals(5 to 2, series.volumes to series.finished)
        assertEquals(listOf(2, 3, 4), series.missing)
        assertEquals(11L, series.readMs)
        assertEquals("A year is no volume", emptyList<Int>(), seriesDetails("Дорога", listOf(volume(1, 2024.0)), emptyMap()).missing)
    }

    @Test fun numbersInARowAreShort() {
        assertEquals("2, 5\u20137, 9", rangesOf(listOf(2, 5, 6, 7, 9)))
        assertEquals("", rangesOf(emptyList()))
    }

    private fun state(vararg books: LibraryBook) = libraryState("folder", books.sortedByDescending { it.lastReadAt ?: 0 }, emptyList(), ScanState.IDLE, LibraryView())

    @Test fun theLibraryOffersTheNextVolumeRightAfterTheEnd() {
        val first = volume(1, 1.0, status = BookStatus.FINISHED, readAt = 9)
        val other = volume(3, null, null, status = BookStatus.READING, readAt = 5)
        state(first, volume(2, 2.0), other).let {
            assertEquals(2L, it.current?.id)
            assertEquals(1L, it.finished?.book?.id)
            assertEquals("Everything else is below", listOf(1L, 3L), it.sections().single().books.map { book -> book.id })
        }
        state(first, volume(2, 2.0), other.copy(lastReadAt = 10)).let { assertEquals(3L to null, it.current?.id to it.finished) }
        state(first, volume(2, 2.0, status = BookStatus.DROPPED), other).let { assertEquals("The user does not want it", 3L to null, it.current?.id to it.finished) }
        assertNull(state(first).current)
    }
}
