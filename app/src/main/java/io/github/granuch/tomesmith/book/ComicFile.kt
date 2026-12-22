package io.github.granuch.tomesmith.book

import java.io.InputStream
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

/** To which side a book is turned. In a manga the next page is on the left. */
enum class ReadingDirection { LEFT_TO_RIGHT, RIGHT_TO_LEFT }

private val PICTURES = setOf("jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "avif", "heic", "heif", "bmp")

/** What programs and people put next to the pages. */
private val EXTRAS = setOf("xml", "txt", "nfo", "json", "url", "htm", "html", "md", "md5", "sfv", "db", "ini", "acbf")

private fun extension(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()

/** Computers leave files of their own in archives, and some of them are called like a picture. */
private fun isHidden(path: String) = path.split('/').any { it.startsWith('.') && it != "." || it.equals("__MACOSX", ignoreCase = true) }

/** The pages among the files of an archive, in the order in which they are read. */
internal fun comicPages(files: List<String>): List<String> = files.filter { extension(it) in PICTURES && !isHidden(it) }.sortedWith(naturalPaths)

/** Whether an archive holds pictures and nothing that would make it something else, such as a program. */
internal fun isComic(files: List<String>): Boolean = comicPages(files).isNotEmpty() && files.all { it.endsWith('/') || isHidden(it) || extension(it) in PICTURES || extension(it) in EXTRAS }

/** Folder by folder, and "2" before "10". A picture next to folders comes first, because it is usually the cover. */
internal val naturalPaths = Comparator<String> { a, b ->
    val left = a.split('/')
    val right = b.split('/')
    for (i in 0 until minOf(left.size, right.size)) {
        val leftIsFile = i == left.lastIndex
        if (leftIsFile != (i == right.lastIndex)) return@Comparator if (leftIsFile) -1 else 1
        val order = compareNames(left[i], right[i])
        if (order != 0) return@Comparator order
    }
    a.compareTo(b)
}

private fun compareNames(a: String, b: String): Int {
    var i = 0
    var k = 0
    while (i < a.length && k < b.length) {
        if (isDigit(a[i]) && isDigit(b[k])) {
            val left = a.substring(i).takeWhile(::isDigit)
            val right = b.substring(k).takeWhile(::isDigit)
            // Compared as texts of the same length, because a number may be too long for any type.
            val (x, y) = left.trimStart('0') to right.trimStart('0')
            val order = if (x.length != y.length) x.length - y.length else x.compareTo(y)
            if (order != 0) return order
            i += left.length
            k += right.length
        } else {
            val order = a[i].lowercaseChar().compareTo(b[k].lowercaseChar())
            if (order != 0) return order
            i++
            k++
        }
    }
    return (a.length - i) - (b.length - k)
}

private fun isDigit(c: Char) = c in '0'..'9'

/** One chapter for every folder. A comic in a single folder has none, because its name is the name of the comic. */
internal fun comicChapters(pages: List<String>): List<Chapter> {
    val starts = pages.indices.filter { it == 0 || folder(pages[it]) != folder(pages[it - 1]) }
    return if (starts.size < 2) emptyList() else starts.mapNotNull { i -> folder(pages[i]).substringAfterLast('/').ifEmpty { null }?.let { Chapter(it, i, 0) } }
}

private fun folder(path: String) = path.substringBeforeLast('/', "")

/** What the file `ComicInfo.xml` says, which most programs for comics write into the archive. */
internal class ComicInfo(val metadata: BookMetadata, val direction: ReadingDirection?) {
    companion object {
        const val NAME = "ComicInfo.xml"

        val NONE = ComicInfo(BookMetadata(null, emptyList(), null, emptyList(), null, null, null), null)

        fun parse(input: InputStream): ComicInfo {
            val document = Jsoup.parse(input, null, "", Parser.xmlParser())
            val fields = document.children().firstOrNull { it.tagName() == "ComicInfo" }?.children().orEmpty()
            fun raw(name: String) = fields.firstOrNull { it.tagName() == name }?.wholeText()?.trim()?.ifEmpty { null }
            fun field(name: String) = raw(name)?.let(::collapse)
            fun list(name: String) = field(name)?.split(',')?.map(::collapse)?.filter { it.isNotEmpty() }.orEmpty()

            val series = field("Series")
            // The volume of an American comic is the year in which its series began, and that is no number.
            val number = field("Number") ?: field("Volume")?.takeIf { volume -> (volume.toIntOrNull() ?: 0) in 1 until 1900 }
            val title = field("Title") ?: series?.let { if (number == null) it else "$it $number" }
            val language = field("LanguageISO")
            return ComicInfo(
                BookMetadata(
                    title = title,
                    authors = list("Writer").map { Author(it, sortNameOf(it)) },
                    series = series?.let { SeriesRef(it, number?.toDoubleOrNull()) },
                    genres = list("Genre"),
                    language = language,
                    annotation = raw("Summary"),
                    cover = null,
                    // Many titles are only "Volume 1", so without the series two different comics would look
                    // like two versions of one, and the older one would be offered for deleting.
                    identifier = series?.let { identifierOf(listOf("comic", folded(it), number, field("Volume"), language).joinToString("|")) },
                ),
                direction = when (field("Manga")) {
                    "YesAndRightToLeft" -> ReadingDirection.RIGHT_TO_LEFT
                    // "Yes" says only where it comes from; many translations are mirrored.
                    "No" -> ReadingDirection.LEFT_TO_RIGHT
                    else -> null
                },
            )
        }
    }
}
