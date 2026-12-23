package io.github.granuch.tomesmith.book

/** What the name of a file says about a book that says nothing itself. */
data class NamedFile(val title: String, val author: String?)

/** Programs write such words when nobody has filled in the real ones, or the name of a file, or the address of whoever has made it. */
fun isPlaceholder(text: String): Boolean =
    folded(text).trim(' ', '[', ']', '(', ')', '.', '?', '-', '_') in PLACEHOLDERS || EMAIL.matches(text.trim()) || HASH.matches(text.trim()) && text.any(Char::isDigit)

private val PLACEHOLDERS = setOf(
    "", "unknown", "unknown author", "unknown title", "untitled", "no title", "no name", "noname", "title", "author", "anonymous author", "n/a", "none", "null", "no data",
    "без названия", "без имени", "без автора", "неизвестно", "неизвестен", "неизвестный", "неизвестный автор", "автор неизвестен", "автор", "название", "нет данных",
    "без назви", "невідомо", "невідомий", "невідомий автор",
)

/**
 * Reads names like "Anton Chekhov - The Steppe.epub". Null when the name says nothing either, for example a
 * number. Only what stands before a dash and looks like the name of a person is taken for the author.
 */
fun readFileName(file: String): NamedFile? {
    var name = file
    for (ending in listOf(".zip", ".fb2", ".epub", ".txt", ".pdf", ".cbz")) if (name.endsWith(ending, ignoreCase = true)) name = name.dropLast(ending.length)
    // Websites have no spaces in their names, and some add a number of their own at the end.
    if (' ' !in name) name = name.replace('_', ' ')
    name = collapse(name.replace(SITE_NUMBER, "").replace(SITE_NAME, " ").replace('_', ' ')).trim(' ', '-', '\u2013', '\u2014', '.')
    if (name.none { it.isLetter() } || HASH.matches(name.replace(" ", ""))) return null
    val dash = DASH.find(name) ?: return NamedFile(name, null)
    val before = name.substring(0, dash.range.first).trim()
    val after = name.substring(dash.range.last + 1).trim()
    return if (after.any { it.isLetter() } && isPerson(before)) NamedFile(after, before) else NamedFile(name, null)
}

/** Two to four words that begin with capital letters, without numbers. */
private fun isPerson(text: String): Boolean = text.split(' ', ',').filter { it.isNotEmpty() }.let { words ->
    words.size in 2..4 && words.all { word -> word.first().isUpperCase() && word.all { it.isLetter() || it in ".-'\u2019" } }
}

private val DASH = Regex(" [-\u2013\u2014] ")
private val SITE_NUMBER = Regex("[._]\\d{4,}$")
private val SITE_NAME = Regex("[\\[(][^\\])]*\\.(?:org|com|net|ru|ua|io|lib|sk|cc)[^\\])]*[\\])]", RegexOption.IGNORE_CASE)
private val EMAIL = Regex("\\S+@\\S+\\.\\w+")
private val HASH = Regex("[0-9a-fA-F-]{16,}")
