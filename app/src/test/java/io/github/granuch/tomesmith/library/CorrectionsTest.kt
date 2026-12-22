package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.sortNameOf
import io.github.granuch.tomesmith.data.BookCorrectionEntity
import io.github.granuch.tomesmith.data.FileMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionsTest {
    private val file = FileMetadata("стэпь", "Антон Чехов\nВторой", "Повести", 1.0)

    private fun correct(change: (BookFields) -> BookFields, from: FileMetadata = file) = from.correction(5, change(from.fields()), ::sortNameOf)

    @Test fun theFieldsOfTheFileAreNoCorrection() {
        assertNull(correct({ it }))
        assertNull(correct({ it.copy(title = "  стэпь ", authors = "Антон  Чехов\n\nВторой\n", number = "1,0") }))
        assertNull(correct({ it }, FileMetadata("a", null, null, null)))
    }

    @Test fun onlyWhatDiffersIsKept() {
        assertEquals(BookCorrectionEntity(5, title = "Степь"), correct({ it.copy(title = "Степь") }))
        assertEquals(BookCorrectionEntity(5, authors = "Антон Чехов", authorSort = "Чехов, Антон"), correct({ it.copy(authors = "Антон Чехов") }))
        // A number belongs to the name of its series, so they are kept together.
        assertEquals(BookCorrectionEntity(5, series = "Повести", seriesNumber = 2.5), correct({ it.copy(number = "2,5") }))
        assertEquals(BookCorrectionEntity(5, series = "Повести", seriesNumber = null), correct({ it.copy(number = " ") }))
    }

    @Test fun emptyFields() {
        assertNull("A book needs a title", correct({ it.copy(title = " ") }))
        assertEquals(BookCorrectionEntity(5, authors = "", authorSort = null), correct({ it.copy(authors = "\n") }))
        assertEquals(BookCorrectionEntity(5, series = "", seriesNumber = null), correct({ it.copy(series = "") }))
    }

    @Test fun theAnnotation() {
        val told = file.copy(annotation = "О поездке")
        assertNull(correct({ it }, told))
        assertNull(correct({ it.copy(annotation = " О поездке\n") }, told))
        assertEquals(BookCorrectionEntity(5, annotation = "Другое"), correct({ it.copy(annotation = "Другое") }, told))
        assertEquals("Empty means none", BookCorrectionEntity(5, annotation = ""), correct({ it.copy(annotation = "") }, told))
        assertEquals("", told.fields(BookCorrectionEntity(5, annotation = "")).annotation)
        assertEquals("A correction of the title leaves it alone", "О поездке", told.fields(BookCorrectionEntity(5, title = "Степь")).annotation)
    }

    @Test fun theFormShowsWhatWasSaved() {
        val changes = listOf<(BookFields) -> BookFields>({ it.copy(title = "Степь") }, { it.copy(authors = "") }, { it.copy(series = "", number = "") }, { it.copy(series = "Другая", number = "2.5") }, { it.copy(number = "") })
        for (change in changes) assertEquals(change(file.fields()), file.fields(correct(change)))
        assertEquals(file.fields(), file.fields(null))
    }

    @Test fun numbers() {
        for (good in listOf("", " ", "0", "3", "2.5", "2,5")) assertTrue(good, isSeriesNumber(good))
        for (bad in listOf("one", "-1", "NaN", "Infinity", "1.2.3")) assertFalse(bad, isSeriesNumber(bad))
    }
}
