package io.github.granuch.tomesmith.book

enum class BookFormat { FB2, EPUB, TXT, PDF, CBZ }

/** What the length of a book is counted in. A page of a PDF takes minutes and one of a comic seconds, so they are different units too. */
enum class LengthUnit { CHARACTERS, PAGES, COMIC_PAGES }

val BookFormat.unit: LengthUnit
    get() = when (this) {
        BookFormat.FB2, BookFormat.EPUB, BookFormat.TXT -> LengthUnit.CHARACTERS
        BookFormat.PDF -> LengthUnit.PAGES
        BookFormat.CBZ -> LengthUnit.COMIC_PAGES
    }

/** [sortName] is the form used for alphabetical lists, for example "Chekhov, Anton". */
data class Author(val name: String, val sortName: String)

/** A guess for a name whose parts are not known: the last word is the family name. */
fun sortNameOf(name: String): String {
    if (',' in name) return name
    val words = name.split(' ')
    return if (words.size < 2) name else words.last() + ", " + words.dropLast(1).joinToString(" ")
}

data class SeriesRef(val name: String, val number: Double?)

class BookMetadata(
    val title: String?,
    val authors: List<Author>,
    val series: SeriesRef?,
    val genres: List<String>,
    val language: String?,
    val annotation: String?,
    val cover: ByteArray?,
    /** A number inside of the file that stays the same when a new version of the book is made. */
    val identifier: String? = null,
    /** Nobody has called [cover] a cover: it is only the first picture of the book. */
    val coverGuessed: Boolean = false,
) {
    fun withCover(cover: ByteArray?) = BookMetadata(title, authors, series, genres, language, annotation, cover, identifier)
}

/** The same number is written with and without its kind in front. */
internal fun identifierOf(text: String?): String? = text?.trim()?.lowercase()?.removePrefix("urn:")?.removePrefix("uuid:")?.ifEmpty { null }

/**
 * A piece of the book small enough for one web page. [start] and [length] count the characters
 * of the text, so a position in the book does not depend on the font or the screen.
 */
class BookPart(val html: String, val start: Int, val length: Int)

data class Chapter(val title: String, val start: Int, val depth: Int)

/**
 * Links in the text carry the name of their target in `data-t`. [notes] has the texts of footnotes by
 * that name, and [places] the characters that links lead to. A footnote that is also a part of the
 * text is in both.
 */
class BookContent(
    val parts: List<BookPart>,
    val chapters: List<Chapter>,
    val notes: Map<String, String>,
    val places: Map<String, Int>,
    val language: String?,
) {
    val length: Int = parts.lastOrNull()?.let { it.start + it.length } ?: 0
}

/** [LOCKED] is a file that opens with a password, [PROTECTED] is one that belongs to another app. */
enum class BookError { DAMAGED, PROTECTED, EMPTY, TOO_LARGE, LOCKED }

class BookException(val error: BookError, message: String, cause: Throwable? = null) : Exception(message, cause)
