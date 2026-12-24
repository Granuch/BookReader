package io.github.granuch.tomesmith.reader

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Which page of the book is on the screen, and [of] how many. Both are a guess until every part was laid out; then they are [exact]. */
data class PageNumber(val page: Int, val of: Int, val exact: Boolean)

/**
 * How big every part of a book is with the look it has now: in pages, or in pixels when the text is scrolled.
 * Only the engine knows that, and only after it has laid out a part. The others are guessed from the number of
 * their characters. [saved] is what was found out the last time.
 */
class PartSizes(private val lengths: List<Int>, saved: List<Int>? = null) {
    private var restored = saved != null && saved.size == lengths.size && saved.all { it > 0 }

    /** 0 while a part was not laid out. */
    private val sizes = if (restored) saved!!.toIntArray() else IntArray(lengths.size)

    /** The first part that has to be laid out, or null when all sizes are known. */
    val missing: Int? get() = sizes.indexOf(0).takeIf { it >= 0 }

    fun toList(): List<Int> = sizes.toList()

    /** Returns whether this is news. */
    fun put(part: Int, size: Int): Boolean {
        val real = size.coerceAtLeast(1)
        if (sizes[part] == real) return false
        // When one of the saved sizes is wrong, nobody knows about the others.
        if (restored) sizes.fill(0)
        restored = false
        sizes[part] = real
        return true
    }

    /** The number of the page [page], counted from 0, of the part [part]. Null while there is too little to guess from. */
    fun page(part: Int, page: Int, atEnd: Boolean): PageNumber? {
        val before = sum(part) ?: return null
        val all = sum(sizes.size) ?: return null
        return number(before.roundToInt() + page + 1, all.roundToInt(), atEnd)
    }

    /**
     * The same for a text that is scrolled, where [hidden] pixels of the part [part] are above the screen. A tap moves
     * the text by [step], a little less than its [height], and that is what counts as a page: so every tap is one more.
     */
    fun screen(part: Int, hidden: Float, height: Int, step: Int, atEnd: Boolean): PageNumber? {
        val before = sum(part) ?: return null
        val all = sum(sizes.size) ?: return null
        val count = 1 + ceil((all - height) / step).toInt().coerceAtLeast(0)
        return number(1 + ((before + hidden) / step).roundToInt(), count, atEnd)
    }

    private fun number(page: Int, count: Int, atEnd: Boolean): PageNumber = if (missing == null) {
        PageNumber(if (atEnd) count else page.coerceAtMost(count), count, exact = true)
    } else {
        PageNumber(page, if (atEnd) page else maxOf(count, page + 1), exact = false)
    }

    /** The size of all parts before [end] together. */
    private fun sum(end: Int): Double? {
        var size = 0L
        var length = 0L
        for (i in sizes.indices) if (sizes[i] > 0) {
            size += sizes[i]
            length += lengths[i]
        }
        // A cover would make a page of every character.
        if (missing != null && length < ENOUGH) return null
        return (0 until end).sumOf { if (sizes[it] > 0) sizes[it].toDouble() else (lengths[it] * size.toDouble() / length).coerceAtLeast(1.0) }
    }

    private companion object {
        /** So many characters are laid out before anything is guessed from them. */
        const val ENOUGH = 2_000
    }
}

/**
 * What is shown after [step] pages were turned, when [last] was shown before and [now] is the best that is known.
 * As long as the numbers are guessed, every new part changes them a little. The reader must not see that: a turned
 * page is one more or one less, and the guesses are corrected once, when all pages are counted.
 */
internal fun numberAfter(last: PageNumber?, step: Int, now: PageNumber?): PageNumber? {
    if (now == null) return last
    if (now.exact || last == null || last.exact) return now
    if (now.page == 1) return PageNumber(1, last.of, exact = false)
    val page = (last.page + step).coerceAtLeast(2)
    val atEnd = now.page == now.of
    return PageNumber(page, if (atEnd) page else maxOf(last.of, page + 1), exact = false)
}

/**
 * Remembers the sizes of the parts of one book, so that they are not counted every time it is opened. The names
 * are the looks they belong to; see [lookOf]. Nothing is lost with the [file]: the pages are only counted again.
 */
class SavedSizes(private val file: File? = null) {
    private val looks = LinkedHashMap<String, List<Int>>()

    init {
        try {
            file?.takeIf(File::exists)?.forEachLine { line ->
                val sizes = line.substringAfter('=', "").split(',').map { it.toIntOrNull() ?: 0 }
                if (sizes.all { it > 0 }) looks[line.substringBefore('=')] = sizes
            }
        } catch (_: IOException) {
            looks.clear()
        }
    }

    @Synchronized operator fun get(look: String): List<Int>? = looks[look]

    /** The file is written in the background. */
    operator fun set(look: String, sizes: List<Int>) {
        synchronized(this) {
            // The newest one is the last.
            looks.remove(look)
            looks[look] = sizes
            while (looks.size > LOOKS) looks.remove(looks.keys.first())
        }
        if (file != null) thread(name = "page-sizes", isDaemon = true) { write() }
    }

    @Synchronized internal fun write() {
        val folder = file?.absoluteFile?.parentFile ?: return
        val copy = File(folder, "${file.name}.new")
        try {
            folder.mkdirs()
            copy.writeText(looks.entries.joinToString("\n") { (look, sizes) -> "$look=${sizes.joinToString(",")}" })
            // Never half of a file.
            Files.move(copy.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(BOOKS)?.forEach { it.delete() }
        } catch (_: IOException) {
            copy.delete()
        }
    }

    private companion object {
        /** Upright and sideways, and a few sizes that were tried out. */
        const val LOOKS = 8
        const val BOOKS = 100
    }
}
