package io.github.granuch.tomesmith.book

import kotlin.random.Random

/**
 * What the text of a book says about the book itself, for files that have no useful data. All of it is a guess
 * that the user sees and can change. [passages] are short pieces from the middle of the text.
 */
data class BookClues(
    val title: String? = null, 
    val author: String? = null,
    val isbn: String? = null,
    val passages: List<String> = emptyList(),
    /** Which volume of a series it is. */
    val volume: Double? = null,
    /** As [namesIn] finds them. */
    val names: Map<String, Int> = emptyMap(),
)

/** [paragraphs] are those of the book from its beginning. [identifier] is the number that the file gives itself. */
fun findClues(paragraphs: List<String>, identifier: String? = null): BookClues {
    // Spaces that hold two words together look like all others.
    val lines = paragraphs.map { it.replace('\u00A0', ' ').replace('\u202F', ' ') }
    val page = readTitlePage(lines)
    return BookClues(page?.title, page?.author, identifier?.let(::readIsbn) ?: findIsbn(lines), findPassages(lines), findVolume(lines), namesIn(lines))
}

/** The short lines in front of the first chapter. Null when the text begins at once. */
internal fun readTitlePage(lines: List<String>): NamedFile? {
    val short = ArrayList<String>()
    for (raw in lines.asSequence().take(TITLE_PAGE_LINES)) {
        val line = collapse(raw).trim(' ', '_', '*')
        if (line.none(Char::isLetter)) continue
        if (line.length > 90 || BEGINNING.matches(line)) break
        if (!PUBLISHER.containsMatchIn(line)) short += line
        if (short.size == 8) break
    }
    // "The Road", "Second year", "Volume nine": without the last one all volumes would have the same title.
    val volume = short.indexOfFirst { volumeIn(it) != null }
    if (volume in 1..2 && short.take(volume).none { BY.matches(it) || isSurelyPerson(it) }) {
        val whole = short.take(volume + 1).joinToString(". ")
        repeat(volume + 1) { short.removeAt(0) }
        short.add(0, whole)
    }
    var title: String? = null
    var author: String? = null
    var i = 0
    while (i < short.size) {
        val line = short[i++]
        val by = BY.matchEntire(line)
        when {
            by != null && author == null -> author = by.groupValues[1].ifEmpty { short.getOrNull(i++) }
            author == null && isSurelyPerson(line) -> author = line
            title == null -> title = line
        }
    }
    // Without initials, a patronymic or "by" only the order tells who wrote it: a name next to a title.
    if (author == null && title != null) {
        val next = short.getOrNull(short.indexOf(title) + 1)
        val split = NAME_AND_TITLE.matchEntire(title)?.destructured?.takeIf { (name) -> isName(name) }
        if (split != null) {
            author = split.component1()
            title = split.component2()
        } else if (next != null && isName(next) && !KIND.matches(next)) {
            author = next
        } else if (next != null && isName(title) && !KIND.matches(next) && CYRILLIC.containsMatchIn(title)) {
            // Russian and Ukrainian titles have one capital letter, and names have several.
            author = title
            title = next
        }
    }
    return title?.trim(' ', ';', ':', ',')?.takeIf { text -> text.any(Char::isLetter) && !isPlaceholder(text) }?.let { NamedFile(it.replace(BRACKETS, "").ifEmpty { it }, author?.replace(BRACKETS, "")?.trim(' ', ',')?.ifEmpty { null }) }
}

/** Only in front of the text: later a volume may be the one that somebody reads. */
internal fun findVolume(lines: List<String>): Double? = lines.asSequence().map(::collapse).filter { it.isNotBlank() && !PUBLISHER.containsMatchIn(it) }.take(8).takeWhile { it.length <= 90 }.firstNotNullOfOrNull(::volumeIn)

private fun volumeIn(line: String): Double? {
    val number = VOLUME.find(line)?.let { match -> match.groupValues.drop(1).first { it.isNotEmpty() } } ?: return null
    return number.replace(',', '.').toDoubleOrNull() ?: ORDINALS.indexOfFirst { folded(number).startsWith(it) }.takeIf { it >= 0 }?.let { it + 1.0 }
}

/** Two to four words that begin with capital letters. */
private fun isName(text: String): Boolean = text.trim(' ', ',', '.').split(' ').let { words ->
    words.size in 2..4 && words.all { word -> word.first().isUpperCase() && word.all { it.isLetter() || it in ".-'\u2019" } } && words.none { it.lowercase() in SMALL_WORDS }
}

private fun isSurelyPerson(text: String): Boolean = isName(text) && (INITIAL.containsMatchIn(text) || PATRONYMIC.containsMatchIn(text))

/** The number printed next to the word ISBN: at the beginning, or else on the last page. */
internal fun findIsbn(lines: List<String>): String? =
    (lines.asSequence().take(ISBN_LINES) + lines.asSequence().drop(ISBN_LINES).toList().takeLast(ISBN_LINES)).filter { it.contains("ISBN", ignoreCase = true) }.firstNotNullOfOrNull(::readIsbn)

/** The first number in [text] whose check digit is right, without its hyphens. */
internal fun readIsbn(text: String): String? =
    ISBN.findAll(text).map { match -> match.value.filter { it.isDigit() || it in "Xx" }.uppercase() }.firstOrNull(::isIsbn)

private fun isIsbn(number: String): Boolean = when (number.length) {
    13 -> (number.startsWith("978") || number.startsWith("979")) && 'X' !in number && number.withIndex().sumOf { (i, c) -> c.digitToInt() * if (i % 2 == 0) 1 else 3 } % 10 == 0
    // The same digit ten times would pass, and is no book.
    10 -> 'X' !in number.dropLast(1) && number.toSet().size > 1 && number.withIndex().sumOf { (i, c) -> (if (c == 'X') 10 else c.digitToInt()) * (10 - i) } % 11 == 0
    else -> false
}

/** Pieces of [PASSAGE_WORDS] words, always the same ones for the same book. The edges are left out: they often hold remarks of the publisher. */
internal fun findPassages(lines: List<String>): List<String> {
    val pieces = lines.subList(lines.size / 5, lines.size - lines.size / 5).flatMap { it.split(SENTENCE) }.mapNotNull { piece ->
        val words = collapse(piece).trim().split(' ')
        // The first word is left out, because it may be a name with a dash or the rest of a sentence.
        if (words.size < PASSAGE_WORDS + 2 || piece.any(Char::isDigit)) null else words.subList(1, 1 + PASSAGE_WORDS).joinToString(" ").trim(' ', ',')
    }.distinct()
    return pieces.shuffled(Random(pieces.size)).take(PASSAGES)
}

private const val TITLE_PAGE_LINES = 40
private const val ISBN_LINES = 200
private const val PASSAGE_WORDS = 8
private const val PASSAGES = 20

private val IGNORE = RegexOption.IGNORE_CASE
private val BEGINNING = Regex("contents|содержание|оглавление|зміст|preface|foreword|introduction|предисловие|введение|вступ(ление)?|передмова|(prologue|пролог|monologue|монолог|chapter|book|part|глава|часть|книга|розділ|частина)\\b.*|.* (часть|частина)|[ivxlc]+\\.?|\\d+\\.?", IGNORE)
private val PUBLISHER = Regex("illustrat|иллюстрац|^cover$|copyright|\u00A9|publish|isbn|\\bocr\\b|издательств|видавництв|собрание сочинений|полное собрание|перевод|переклад|translat|http|t\\.me/|www\\.|\\bpress\\b", IGNORE)
// Beginnings, because the endings change.
private val ORDINALS = listOf("перв", "втор", "трет", "четверт", "пят", "шест", "седьм", "восьм", "девят", "десят", "одиннадцат", "двенадцат", "тринадцат", "четырнадцат", "пятнадцат")
private val VOLUME = Regex("(?:\\b(?:том|volume|vol\\.?)\\s*(?:№\\s*)?(\\d{1,3}(?:[.,]\\d)?)(?!\\d))|(?:(?<![\\d.,])(\\d{1,3}(?:[.,]\\d)?)(?:-?й)?\\s+том(?!\\p{L}))|(?:(\\p{L}+)\\s+том(?!\\p{L}))|(?:(?<!\\p{L})том\\s+(\\p{L}+))", IGNORE)
private val KIND = Regex("(a )?(novel|novella|stories|story|poems|a play|роман|повесть|повести|рассказ|рассказы|очерк|поэма|пьеса|повість|оповідання)\\b.*", IGNORE)
private val BY = Regex("by\\b\\s*(.*)", IGNORE)
private val BRACKETS = Regex("\\s*[\\[(].*")
private val NAME_AND_TITLE = Regex("(\\S+ \\S+)\\. (.+)")
private val CYRILLIC = Regex("[\\u0400-\\u04FF]")
private val INITIAL = Regex("(^|[ .])\\p{Lu}\\.")
private val PATRONYMIC = Regex("(вич|вна|ич|івна|ївна)( |$)", IGNORE)
private val SMALL_WORDS = setOf("the", "a", "an", "of", "and", "in", "to", "or", "и", "в", "на", "о", "і", "й", "та", "у")
private val ISBN = Regex("(?<!\\d)(?:97[89][- \u2010-\u2013]?)?(?:\\d[- \u2010-\u2013]?){9}[\\dXx](?!\\d)")
private val SENTENCE = Regex("(?<=[.!?\u2026])\\s+|[;:\"\u201C\u201D\u201E\u00AB\u00BB()\\[\\]_\u2014\n]|--| [-\u2013] ")
