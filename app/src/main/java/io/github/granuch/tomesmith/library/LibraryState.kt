package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.LengthUnit
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.book.unit
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.BrokenFile
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ShelfEntity
import io.github.granuch.tomesmith.settings.BookOrder
import io.github.granuch.tomesmith.settings.LibraryGroup
import io.github.granuch.tomesmith.settings.LibraryView
import java.text.Collator

/** Everything the library screen shows. [folder] is null until the user has chosen one. */
data class LibraryState(
    val folder: String?,
    val bookCount: Int,
    /** The book being read now, or the volume after the one that was finished last. It is shown large above the others. */
    val current: LibraryBook?,
    val books: List<LibraryBook>,
    val broken: List<BrokenFile>,
    val scan: ScanState,
    val view: LibraryView,
    val shelves: List<ShelfEntity> = emptyList(),
    /** How many older versions of books could be deleted. */
    val oldVersions: Int = 0,
    /** Set when [current] follows a finished book. */
    val finished: EndOfBook? = null,
)

/** [books] come from the database with the book read last at the top. */
fun libraryState(folder: String?, books: List<LibraryBook>, broken: List<BrokenFile>, scan: ScanState, view: LibraryView, shelves: List<ShelfEntity> = emptyList()): LibraryState {
    // Only right after the end of a volume. When another book was opened since then, that one is what the user wants.
    val finished = books.firstOrNull()?.takeIf { it.status == BookStatus.FINISHED && it.lastReadAt != null }
        ?.let { EndOfBook(it, nextVolume(it, books)) }?.takeIf { it.next?.book?.status == BookStatus.PLANNED }
    val current = finished?.next?.book ?: books.firstOrNull { it.status == BookStatus.READING && it.lastReadAt != null }
    return LibraryState(folder, books.size, current, books, broken, scan, view, shelves, finished = finished)
}

/**
 * Books under one heading. [name] is null for all books together, and for those without an author or
 * a series, which come last.
 */
data class Section(val name: String?, val status: BookStatus?, val books: List<LibraryBook>, val shelf: Long? = null) {
    /** Different for every section on the screen, and the same after the books have changed. */
    val key: String get() = "$status/$shelf/${name?.let(::folded)}"
}

/** The books in the chosen form. A book with several genres or on several shelves
 * is under each of them. Every word of [query] has to occur in the title, the authors or the series. */
fun LibraryState.sections(query: String = "", genres: GenreNames = GenreNames()): List<Section> {
    val words = folded(query).split(' ').filter { it.isNotEmpty() }
    // The current book is shown above all others already.
    val shown = when {
        words.isNotEmpty() -> books.filter { book -> folded(listOfNotNull(book.title, book.authors, book.series).joinToString(" ")).let { text -> words.all { it in text } } }
        view.group == LibraryGroup.ALL -> books.filter { it !== current }
        else -> books
    }
    val collator = Collator.getInstance()
    val alphabet = Comparator<String> { a, b -> collator.compare(folded(a), folded(b)) }
    val byTitle = compareBy(alphabet, LibraryBook::title)
    val order = when (view.order) {
        BookOrder.RECENT -> compareByDescending<LibraryBook> { it.lastReadAt ?: 0L }.thenByDescending { it.addedAt }.then(byTitle)
        BookOrder.ADDED -> compareByDescending<LibraryBook> { it.addedAt }.then(byTitle)
        BookOrder.TITLE -> byTitle
        BookOrder.AUTHOR -> compareBy<LibraryBook> { it.authorSort == null }.thenBy(alphabet) { it.authorSort.orEmpty() }.then(byTitle)
    }
    // Files often spell the same name in slightly different ways.
    fun named(names: (LibraryBook) -> List<String>, inside: Comparator<LibraryBook>) = shown
        .flatMap { book -> names(book).ifEmpty { listOf(null) }.map { it to book } }
        .groupBy { (name, _) -> name?.let(::folded) }.values.map { it.first().first to it.map { (_, book) -> book } }
        .sortedWith(compareBy<Pair<String?, List<LibraryBook>>> { it.first == null }.thenBy(alphabet) { it.first.orEmpty() })
        .map { (title, books) -> Section(title, null, books.sortedWith(inside)) }
    return when (view.group) {
        LibraryGroup.ALL -> if (shown.isEmpty()) emptyList() else listOf(Section(null, null, shown.sortedWith(order)))
        LibraryGroup.FAVORITES -> shown.filter { it.favorite }.let { stars -> if (stars.isEmpty()) emptyList() else listOf(Section(null, null, stars.sortedWith(order))) }
        LibraryGroup.AUTHORS -> named({ listOfNotNull(it.authorSort) }, byTitle)
        LibraryGroup.SERIES -> named({ listOfNotNull(it.series) }, compareBy<LibraryBook> { it.seriesNumber ?: Double.MAX_VALUE }.then(byTitle))
        LibraryGroup.SHELVES -> {
            val own = shelves.sortedWith(compareBy(alphabet, ShelfEntity::name)).map { shelf -> Section(shelf.name, null, shown.filter { it.isOn(shelf.id) }.sortedWith(order), shelf.id) }
            val others = Section(null, null, shown.filter { it.shelves == null }.sortedWith(order))
            // An empty shelf is shown too, but not among the results of a search.
            own.filter { words.isEmpty() || it.books.isNotEmpty() } + listOf(others).filter { it.books.isNotEmpty() }
        }
        LibraryGroup.GENRES -> named(genres::of, byTitle)
        LibraryGroup.STATUS -> listOf(BookStatus.READING, BookStatus.PLANNED, BookStatus.FINISHED, BookStatus.DROPPED)
            .map { status -> Section(null, status, shown.filter { it.status == status }.sortedWith(order)) }.filter { it.books.isNotEmpty() }
    }
}

/** For the narrow index at the side: the first letter of every section and the number of the section. */
fun letters(sections: List<Section>): List<Pair<String, Int>> = sections
    .mapIndexedNotNull { i, section -> section.name?.firstOrNull { it.isLetterOrDigit() }?.let { folded(it.toString()).uppercase() to i } }
    .distinctBy { it.first }

/** For the thickness of the book in the library, in characters. A page of a PDF or a comic counts as a printed one. */
val LibraryBook.thickness: Int?
    get() = length?.let { if (format.unit == LengthUnit.CHARACTERS) it else (it * 1_800L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }

/** The part of the book before the current position, from 0 to 1. A finished book is always full. */
val LibraryBook.progress: Float
    get() {
        val offset = charOffset ?: 0
        val total = length ?: 0
        return when {
            status == BookStatus.FINISHED -> 1f
            total <= 0 -> 0f
            else -> (offset.toFloat() / total).coerceIn(0f, 1f)
        }
    }

/** Rounded down, so that "100%" is only shown at the very end. */
val LibraryBook.percent: Int
    get() = (progress * 100).toInt()
