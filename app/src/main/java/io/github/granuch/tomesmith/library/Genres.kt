package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.LibraryBook

/**
 * Names for the genres in the files. FB2 has a list of codes like `sf_history`, and EPUB any words.
 * [lines] have the form `code|name`.
 */
class GenreNames(lines: List<String> = emptyList()) {
    private val names = lines.associate { it.substringBefore('|') to it.substringAfter('|') }

    /** An unknown code is shown in a readable form instead of being lost. */
    fun nameOf(genre: String): String =
        names[genre.lowercase()] ?: if (' ' in genre) genre else genre.replace('_', ' ').replaceFirstChar(Char::uppercase)

    /** Several codes may have the same name. */
    fun of(book: LibraryBook): List<String> = book.genres?.lines().orEmpty().map(::nameOf).distinctBy(::folded)
}
