package io.github.granuch.tomesmith.book

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * What a PDF with [pageCount] pages says about itself and Android does not tell. Null when it cannot be read, because
 * the pages can be shown without it.
 */
internal fun pdfStructure(file: File, pageCount: Int, password: String? = null): PdfStructure? = strange("The structure cannot be read") { PdfStructure(PdfFile(file, password), pageCount) }

/** Android has opened the file, so nothing that is strange in it may close the app. */
private fun <T> strange(message: String, read: () -> T): T? = try {
    read()
} catch (e: IOException) {
    Log.w("PdfContents", message, e)
    null
} catch (e: RuntimeException) {
    Log.w("PdfContents", message, e)
    null
}

internal class PdfStructure(private val file: PdfFile, private val pageCount: Int) : Closeable {
    override fun close() = file.close()

    /** The table of contents: a chapter begins at its page. Empty when the file has none, and also when it cannot be found. */
    val chapters: List<Chapter> by lazy { strange("The contents cannot be read") { contents.chapters() }.orEmpty() }

    private val contents = PdfContents(file, pageCount)
    private var failures = 0

    /**
     * The links to other pages. Android tells only about some of them: not about those that name their place without
     * an action, nor about those that show a whole page. [width] and [height] are how large Android says that the
     * page is. Null when they cannot be read.
     */
    fun links(page: Int, width: Float, height: Float): List<PageLink>? {
        // A file that is too strange must not hold up every page.
        if (failures == MAX_FAILURES) return null
        file.allow(LINKS_MS)
        return strange("The links cannot be read") { contents.links(page, width, height) }.also { if (it == null) failures++ }
    }

    private companion object {
        /** Somebody is waiting for the page. */
        const val LINKS_MS = 1_000L
        const val MAX_FAILURES = 3
    }
}

/** The same for a file that is open. */
internal fun PdfFile.chapters(pageCount: Int): List<Chapter> = PdfContents(this, pageCount).chapters()

private class PdfContents(private val file: PdfFile, private val pageCount: Int) {
    private class Entry(val title: ByteArray, val depth: Int, var page: Int?)

    private val entries = ArrayList<Entry>()
    private val seen = HashSet<Any>()

    fun chapters(): List<Chapter> {
        val first = file.dictionary(file.catalog["Outlines"])["First"] ?: return emptyList()
        read(first, 0)
        // A heading that leads nowhere stands for what is below it.
        for (i in entries.indices.reversed()) {
            val entry = entries[i]
            if (entry.page == null) entry.page = entries.getOrNull(i + 1)?.takeIf { it.depth > entry.depth }?.page
        }
        val titles = titles(entries.map { it.title })
        return entries.mapIndexedNotNull { i, entry -> entry.page?.takeIf { it in 0 until pageCount && titles[i].isNotEmpty() }?.let { Chapter(titles[i], it, entry.depth) } }
    }

    private fun read(first: Any?, depth: Int) {
        var next = first
        while (next != null && entries.size < MAX_ENTRIES) {
            // Entries that lead to each other in a circle.
            if (next !is PdfRef || !seen.add(next)) return
            val item = file.dictionary(next)
            entries += Entry((file.resolve(item["Title"]) as? PdfString)?.bytes ?: ByteArray(0), depth, pageOf(item))
            if (depth < MAX_DEPTH) read(item["First"], depth + 1)
            next = item["Next"]
        }
    }

    // Where an entry leads.

    private fun pageOf(item: Map<*, *>): Int? {
        val action = file.dictionary(item["A"])
        val target = item["Dest"] ?: action["D"]?.takeIf { (file.resolve(action["S"]) as? PdfName)?.name == "GoTo" }
        return pageAt(target)
    }

    private fun pageAt(target: Any?, named: Boolean = false): Int? = when (val place = file.resolve(target)) {
        is List<*> -> when (val page = place.firstOrNull()) {
            is PdfRef -> pages[page.number]
            // Wrong in this file, but clear.
            is Double -> page.toInt()
            else -> null
        }
        is Map<*, *> -> if (named) pageAt(place["D"], named = true) else null
        is PdfName -> if (named) null else pageAt(file.dictionary(file.catalog["Dests"])[place.name] ?: find(place.name.toByteArray(Charsets.ISO_8859_1)), named = true)
        is PdfString -> if (named) null else pageAt(find(place.bytes) ?: file.dictionary(file.catalog["Dests"])[String(place.bytes, Charsets.ISO_8859_1)], named = true)
        else -> null
    }

    /** The place with this name. The names are sorted and lie in a tree. */
    private fun find(name: ByteArray): Any? = find(name, file.dictionary(file.catalog["Names"])["Dests"], 0)

    private fun find(name: ByteArray, branch: Any?, depth: Int): Any? {
        val node = file.dictionary(branch)
        if (depth > 0) {
            val (from, to) = file.list(node["Limits"]).map { (file.resolve(it) as? PdfString)?.bytes }.let { it.getOrNull(0) to it.getOrNull(1) }
            if (from != null && to != null && (compare(name, from) < 0 || compare(name, to) > 0)) return null
        }
        val names = file.list(node["Names"])
        for (i in 0 until names.size - 1 step 2) if ((file.resolve(names[i]) as? PdfString)?.bytes?.contentEquals(name) == true) return names[i + 1]
        if (depth < MAX_DEPTH) for (kid in file.list(node["Kids"])) find(name, kid, depth + 1)?.let { return it }
        return null
    }

    private fun compare(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
        return a.size - b.size
    }

    // Links.

    fun links(page: Int, width: Float, height: Float): List<PageLink> {
        val node = file.dictionary(nodes.getOrNull(page))
        val links = file.list(node["Annots"]).take(MAX_LINKS).map(file::dictionary).filter { (file.resolve(it["Subtype"]) as? PdfName)?.name == "Link" }
        if (links.isEmpty()) return emptyList()
        val sheet = box(inherited(node, "MediaBox")) ?: LETTER
        // Nothing outside of the sheet is ever shown.
        val shown = box(inherited(node, "CropBox"))?.let { LinkArea(maxOf(it.left, sheet.left), maxOf(it.top, sheet.top), minOf(it.right, sheet.right), minOf(it.bottom, sheet.bottom)) }
            ?.takeIf { it.right > it.left && it.bottom > it.top } ?: sheet
        val turned = (((inherited(node, "Rotate") as? Double)?.toInt() ?: 0) / 90).mod(4)
        val (across, down) = (shown.right - shown.left to shown.bottom - shown.top).let { (w, h) -> if (turned % 2 == 0) w to h else h to w }
        return links.mapNotNull { link ->
            val to = pageOf(link)?.takeIf { it in 0 until pageCount } ?: return@mapNotNull null
            val area = box(link["Rect"]) ?: return@mapNotNull null
            // A PDF counts from below, and a turned page is described as it was before.
            val (left, top, right, bottom) = when (turned) {
                0 -> listOf(area.left - shown.left, shown.bottom - area.bottom, area.right - shown.left, shown.bottom - area.top)
                1 -> listOf(area.top - shown.top, area.left - shown.left, area.bottom - shown.top, area.right - shown.left)
                2 -> listOf(shown.right - area.right, area.top - shown.top, shown.right - area.left, area.bottom - shown.top)
                else -> listOf(shown.bottom - area.bottom, shown.right - area.right, shown.bottom - area.top, shown.right - area.left)
            }
            PageLink(listOf(LinkArea(left * width / across, top * height / down, right * width / across, bottom * height / down)), to)
        }
    }

    /** What a page does not say itself is said by the branch that it belongs to. */
    private fun inherited(node: Map<*, *>, name: String): Any? {
        var now = node
        repeat(MAX_DEPTH) {
            file.resolve(now[name])?.let { return it }
            now = file.dictionary(now["Parent"] ?: return null)
        }
        return null
    }

    /** Two opposite corners, whichever they are. Here the top is the smaller number. */
    private fun box(value: Any?): LinkArea? {
        val (a, b, c, d) = file.list(value).map { (file.resolve(it) as? Double)?.toFloat() ?: return null }.takeIf { it.size == 4 } ?: return null
        return LinkArea(minOf(a, c), minOf(b, d), maxOf(a, c), maxOf(b, d)).takeIf { it.right > it.left && it.bottom > it.top }
    }

    /** The pages in their order. */
    private val nodes: List<Any?> get() = tree.first

    /** The place of every page by the number of its object. */
    private val pages: Map<Int, Int> get() = tree.second

    private val tree: Pair<List<Any?>, Map<Int, Int>> by lazy {
        val found = ArrayList<Any?>()
        val result = HashMap<Int, Int>()
        var count = 0
        val seen = HashSet<Int>()
        fun walk(branch: Any?, depth: Int) {
            if (count >= pageCount) return
            val number = (branch as? PdfRef)?.number
            val node = file.dictionary(branch)
            // A page has no kids, whatever it calls itself.
            if (node["Kids"] == null) {
                // The same page may come again.
                if (number != null) result.putIfAbsent(number, count)
                found += branch
                count++
            } else if (depth < MAX_DEPTH && (number == null || seen.add(number))) {
                for (kid in file.list(node["Kids"])) walk(kid, depth + 1)
            }
        }
        walk(file.catalog["Pages"], 0)
        found to result
    }

    private companion object {
        const val MAX_ENTRIES = 20_000
        const val MAX_DEPTH = 32

        /** More than any page of an index has. */
        const val MAX_LINKS = 5_000

        /** The size of a page that does not tell its own. */
        val LETTER = LinkArea(0f, 0f, 612f, 792f)
    }
}

/** Titles say themselves that they are Unicode. The others should have Latin letters, but in old files they often have Cyrillic ones. */
internal fun titles(raw: List<ByteArray>): List<String> {
    val old = raw.filter { !isUnicode(it) }.fold(ByteArrayOutputStream()) { all, title -> all.apply { write(title); write('\n'.code) } }.toByteArray()
    val detected = detectEncoding(old)
    val encoding = when {
        detected == TextEncoding.UTF_8 -> detected
        // In DOS most letters lie below those of the other encodings.
        detected == TextEncoding.DOS && hasForeignWords(old, from = 0x80) -> detected
        hasForeignWords(old) -> if (detected == TextEncoding.KOI8) detected else TextEncoding.WINDOWS_1251
        else -> null
    }
    return raw.map { title ->
        when {
            starts(title, 0xFE, 0xFF) -> String(title, 2, title.size - 2, Charsets.UTF_16BE).replace(LANGUAGE, "")
            starts(title, 0xFF, 0xFE) -> String(title, 2, title.size - 2, Charsets.UTF_16LE).replace(LANGUAGE, "")
            starts(title, 0xEF, 0xBB, 0xBF) -> String(title, 3, title.size - 3, Charsets.UTF_8)
            encoding != null -> decode(title, encoding)
            else -> title.map { byte -> (byte.toInt() and 0xFF).let { SPECIAL.getOrNull(it - 0x80) ?: it.toChar() } }.joinToString("")
        }.map { if (it.isWhitespace() || it.isISOControl()) ' ' else it }.joinToString("").trim().replace(SPACES, " ")
    }
}

private fun starts(title: ByteArray, vararg bytes: Int) = title.size >= bytes.size && bytes.indices.all { title[it] == bytes[it].toByte() }

private fun isUnicode(title: ByteArray) = starts(title, 0xFE, 0xFF) || starts(title, 0xFF, 0xFE) || starts(title, 0xEF, 0xBB, 0xBF)

/** An accent in a Western word mostly stands between simple letters, but in a Cyrillic word no letter is simple. */
private fun hasForeignWords(text: ByteArray, from: Int = 0xC0): Boolean {
    fun isLetter(i: Int) = text.getOrElse(i) { 0 }.toInt() and 0xFF >= from
    val letters = text.indices.filter(::isLetter)
    return letters.count { isLetter(it - 1) || isLetter(it + 1) } * 2 > letters.size
}

/** The name of a language between two signs, which is not a part of the title. */
private val LANGUAGE = Regex("\u001B[^\u001B]{0,16}\u001B")
private val SPACES = Regex(" {2,}")

/** What PDF has at 0x80 and above instead of control signs. */
private const val SPECIAL = "\u2022\u2020\u2021\u2026\u2014\u2013\u0192\u2044\u2039\u203A\u2212\u2030\u201E\u201C\u201D\u2018\u2019\u201A\u2122\uFB01\uFB02\u0141\u0152\u0160\u0178\u017D\u0131\u0142\u0153\u0161\u017E\uFFFD\u20AC"
