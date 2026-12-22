package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.VersionFacts

/** Several files of one book that was changed over time. [old] begins with the newest of them. */
data class VersionGroup(val newest: VersionFacts, val old: List<VersionFacts>)

/**
 * Finds older versions of the same book. The title alone says little: many files are called "Unknown".
 * The number that programs write into a book stays the same in all its versions, so it decides when
 * there is one, and the authors when there is none. What the user wanted to keep is not offered again.
 */
fun versions(books: List<VersionFacts>): List<VersionGroup> = books
    .groupBy { book ->
        val mark = book.identifier?.let { "id $it" } ?: book.authors?.let { "by ${folded(it)}" } ?: "book ${book.id}"
        listOf(book.format, folded(book.title), book.seriesNumber, mark)
    }
    .values.filter { it.size > 1 }
    .map { group -> group.sortedWith(compareByDescending<VersionFacts> { it.modifiedAt }.thenByDescending { it.id }) }
    .map { VersionGroup(it.first(), it.drop(1).filterNot(VersionFacts::kept)) }
    .filter { it.old.isNotEmpty() }
    .sortedByDescending { it.newest.modifiedAt }
