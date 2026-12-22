package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.data.BookCorrectionEntity
import io.github.granuch.tomesmith.data.FileMetadata

/** The fields of the form as they are typed. [authors] has one name in every line, and [annotation] one paragraph. */
data class BookFields(val title: String, val authors: String, val series: String, val number: String, val annotation: String = "")

fun FileMetadata.fields() = BookFields(title, authors.orEmpty(), series.orEmpty(), seriesNumber?.let(::seriesNumber).orEmpty(), annotation.orEmpty())

/** What the form shows at first: the corrections, and the file where nothing was corrected. */
fun FileMetadata.fields(correction: BookCorrectionEntity?): BookFields {
    val file = fields()
    if (correction == null) return file
    return BookFields(
        title = correction.title ?: file.title,
        authors = correction.authors ?: file.authors,
        series = correction.series ?: file.series,
        number = if (correction.series == null) file.number else correction.seriesNumber?.let(::seriesNumber).orEmpty(),
        annotation = correction.annotation ?: file.annotation,
    )
}

/** An empty number is fine, because many series have none. */
fun isSeriesNumber(text: String): Boolean = text.isBlank() || parseNumber(text) != null

private fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

private fun oneLine(text: String): String = text.trim().replace(Regex("\\s+"), " ")

/**
 * Compares [entered] with the file and keeps only what differs, so that everything else still follows
 * the file. Null when nothing differs. A book cannot be without a title: an empty one means the file's.
 */
fun FileMetadata.correction(bookId: Long, entered: BookFields, sortName: (String) -> String): BookCorrectionEntity? {
    val title = oneLine(entered.title).takeIf { it.isNotEmpty() && it != title }
    val names = entered.authors.lines().map(::oneLine).filter { it.isNotEmpty() }.distinct()
    val authors = names.joinToString("\n").takeIf { it != authors.orEmpty() }
    val name = oneLine(entered.series)
    val number = if (name.isEmpty()) null else parseNumber(entered.number)
    val sameSeries = name == series.orEmpty() && (name.isEmpty() || number == seriesNumber)
    val annotation = entered.annotation.trim().takeIf { it != annotation.orEmpty().trim() }
    if (title == null && authors == null && sameSeries && annotation == null) return null
    return BookCorrectionEntity(
        bookId = bookId,
        title = title,
        authors = authors,
        authorSort = if (authors == null) null else names.firstOrNull()?.let(sortName),
        series = if (sameSeries) null else name,
        seriesNumber = if (sameSeries) null else number,
        annotation = annotation,
    )
}
