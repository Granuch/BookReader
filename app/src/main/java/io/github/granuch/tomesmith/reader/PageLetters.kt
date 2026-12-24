package io.github.granuch.tomesmith.reader

import kotlin.math.abs
import kotlin.math.hypot
import org.json.JSONArray

/** Characters of the text from [start] up to, but not including, [end]. */
data class TextRange(val start: Int, val end: Int)

/** A place on the screen, in pixels of the page. */
data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Letters next to each other in one line and one size. Letter number `i` lies between `edges[i]` and
 * `edges[i + 1]`. [block] is the number of the paragraph.
 */
class LetterRun(val block: Int, val start: Int, val text: String, val top: Float, val bottom: Float, val edges: FloatArray) {
    val end get() = start + text.length
}

/**
 * Where every letter of a page lies. The page hands this over once, and everything that a finger does with
 * the text is worked out here, without asking the page again. [hasNeighbors] says whether a selection may go on
 * over the next page.
 */
class PageLetters(private val runs: List<LetterRun>, private val hasNeighbors: Boolean = true) {
    /** Runs in the same line: the mark of a footnote stands higher and is smaller, but belongs to its line. */
    private class Line(val runs: List<LetterRun>) {
        private val tallest = runs.maxBy { it.bottom - it.top }
        val top = tallest.top
        val bottom = tallest.bottom
        val center = (top + bottom) / 2
        val left = runs.minOf { it.edges.first() }
        val right = runs.maxOf { it.edges.last() }

        fun beside(x: Float) = maxOf(left - x, x - right, 0f)
    }

    private val lines = ArrayList<MutableList<LetterRun>>().also { lines ->
        for (run in runs) {
            val before = lines.lastOrNull()?.last()
            val overlap = if (before == null || before.block != run.block) 0f else minOf(before.bottom, run.bottom) - maxOf(before.top, run.top)
            val smaller = if (before == null) 0f else minOf(before.bottom - before.top, run.bottom - run.top)
            if (before != null && overlap > smaller / 2 && run.edges.first() >= before.edges.last() - 1) lines.last() += run else lines += mutableListOf(run)
        }
    }.map(::Line)

    val isEmpty get() = runs.isEmpty()

    /** The first letter of the page and the end of the last one. */
    val start get() = runs.first().start
    val end get() = runs.last().end

    /** The line at this height, also when the finger is beside its end. Of the lines of several columns it is the nearest one. */
    private fun nearestLine(x: Float, y: Float): Line? {
        val line = lines.minByOrNull { abs(it.center - y) } ?: return null
        if (line.beside(x) == 0f) return line
        val columns = lines.filter { (it.left > line.right || it.right < line.left) && abs(it.center - y) < (it.bottom - it.top) * 0.75f }
        return (columns + line).minWith(compareBy({ it.beside(x) }, { abs(it.center - y) }))
    }

    private fun nearestRun(x: Float, y: Float): LetterRun {
        val line = nearestLine(x, y)!!
        return line.runs.minBy { maxOf(it.edges.first() - x, x - it.edges.last(), 0f) }
    }

    /**
     * The place between two letters that is nearest to a finger. In the middle of a word it is the nearer end
     * of that word, because hardly anybody wants a half of it and a finger is too thick to be exact.
     */
    fun gapAt(x: Float, y: Float): Int {
        val run = nearestRun(x, y)
        val gap = run.start + run.edges.indices.minBy { abs(run.edges[it] - x) }
        val word = wordAround(gap, run.block)?.takeIf { gap > it.start && gap < it.end } ?: return gap
        return if (gap - word.start < word.end - gap) word.start else word.end
    }

    /** The lines at the edges, found by where they lie: a single letter that got a wrong place must not decide about the whole page. */
    private val highest = lines.minByOrNull { it.top }
    private val lowest = lines.maxByOrNull { it.bottom }

    /** 1 behind the last letter of the page, -1 before the first one, and 0 between them. */
    fun beyond(x: Float, y: Float): Int {
        if (!hasNeighbors) return 0
        val first = highest ?: return 0
        val last = lowest ?: return 0
        return when {
            y > last.bottom || y > last.top && x > last.right -> 1
            y < first.top || y < first.bottom && x < first.left -> -1
            else -> 0
        }
    }

    /** The letter exactly under a finger, or null beside the text. */
    fun letterUnder(x: Float, y: Float): Int? {
        val line = nearestLine(x, y) ?: return null
        if (abs(line.center - y) > (line.bottom - line.top) * 0.7f || x < line.left || x > line.right) return null
        return nearestLetter(x, y)
    }

    /** How far the nearest letter is from a finger. */
    fun distance(x: Float, y: Float): Float {
        val run = nearestRun(x, y)
        return hypot(maxOf(run.edges.first() - x, x - run.edges.last(), 0f), maxOf(run.top - y, y - run.bottom, 0f))
    }

    private fun nearestLetter(x: Float, y: Float): Int {
        val run = nearestRun(x, y)
        return run.start + (run.edges.indexOfLast { it <= x }).coerceIn(0, run.text.length - 1)
    }

    /** The word nearest to a finger; a single sign where there is none around. */
    fun wordAt(x: Float, y: Float): TextRange {
        val letter = nearestLetter(x, y)
        val block = runs.first { letter in it.start until it.end }.block
        // Between two words the one before is meant, and at the beginning of a line the one after.
        return listOf(letter, letter - 1, letter + 1).firstNotNullOfOrNull { wordAround(it, block) } ?: TextRange(letter, letter + 1)
    }

    /** The word that the letter [at] belongs to; null for a space or another sign. */
    private fun wordAround(at: Int, block: Int): TextRange? {
        fun sign(at: Int): Char? = runs.firstOrNull { it.block == block && at in it.start until it.end }?.let { it.text[at - it.start] }
        fun inWord(at: Int): Boolean {
            val c = sign(at) ?: return false
            // "well-known" and "don't" are one word.
            return isLetter(c) || c in JOINERS && sign(at - 1)?.let(::isLetter) == true && sign(at + 1)?.let(::isLetter) == true
        }
        if (!inWord(at)) return null
        var from = at
        var to = at + 1
        while (inWord(from - 1)) from--
        while (inWord(to)) to++
        return TextRange(from, to)
    }

    /** One area for every line that has a part of [range]. */
    fun areas(range: TextRange): List<Area> = lines.mapNotNull { line ->
        val parts = line.runs.filter { it.start < range.end && it.end > range.start }
        if (parts.isEmpty()) return@mapNotNull null
        val left = parts.first().let { it.edges[(range.start - it.start).coerceAtLeast(0)] }
        val right = parts.last().let { it.edges[(range.end - it.start).coerceAtMost(it.text.length)] }
        if (right > left) Area(left, line.top, right, line.bottom) else null
    }

    companion object {
        private const val JOINERS = "-'\u2019\u2010\u2011"

        private fun isLetter(c: Char) = c.isLetterOrDigit() || c == '\u00AD' || c.category == CharCategory.NON_SPACING_MARK

        /**
         * Reads the answer of `lettersOn` or `lettersBetween` in the scripts of the page. [firstBlock] keeps the
         * paragraphs of several parts apart, and [shift] moves everything down.
         */
        fun runs(json: String, firstBlock: Int = 0, shift: Float = 0f): List<LetterRun> {
            val list = JSONArray(json)
            return List(list.length()) { i ->
                val run = list.getJSONArray(i)
                val edges = run.getJSONArray(5)
                LetterRun(
                    firstBlock + run.getInt(0), run.getInt(1), run.getString(2), run.getDouble(3).toFloat() + shift, run.getDouble(4).toFloat() + shift,
                    FloatArray(edges.length()) { edges.getDouble(it).toFloat() },
                )
            }
        }
    }
}

/**
 * The selected text while a finger changes it. A selection may begin on another page, so only places in
 * the text are remembered, never places on the screen.
 */
class TextSelector {
    var range: TextRange? = null
        private set

    /** What stays while the other end follows the finger. */
    private var fixed = TextRange(0, 0)
    private var byWords = false

    /** Which page the finger asks for by waiting behind the last letter (1) or before the first one (-1) of this one. */
    var wantedTurn = 0
        private set

    /** A finger was held on the text: selects a word and goes on by whole words. */
    fun begin(letters: PageLetters, x: Float, y: Float) {
        fixed = letters.wordAt(x, y)
        byWords = true
        wantedTurn = 0
        range = fixed
    }

    /** The finger takes one end of the selection; the other one stays. */
    fun grab(end: Boolean) {
        val now = range ?: return
        fixed = if (end) TextRange(now.start, now.start) else TextRange(now.end, now.end)
        byWords = false
        wantedTurn = 0
    }

    fun drag(letters: PageLetters, x: Float, y: Float) {
        val now = range ?: return
        val side = letters.beyond(x, y)
        val under = when {
            // With the full stop after the last word.
            side == 1 -> TextRange(letters.end, letters.end)
            side == -1 -> TextRange(letters.start, letters.start)
            byWords -> letters.wordAt(x, y)
            else -> letters.gapAt(x, y).let { TextRange(it, it) }
        }
        val next = TextRange(minOf(fixed.start, under.start), maxOf(fixed.end, under.end))
        // An end never passes over the last selected letter into nothing.
        range = if (next.start < next.end) next else now
        // On the last word itself a finger may rest as long as it wants.
        wantedTurn = when (side) {
            1 -> if (under.end > fixed.end) side else 0
            -1 -> if (under.start < fixed.start) side else 0
            else -> 0
        }
    }

    fun clear() {
        range = null
        wantedTurn = 0
    }
}
