package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.Folded
import io.github.granuch.tomesmith.book.PageLetter
import io.github.granuch.tomesmith.book.collapse
import io.github.granuch.tomesmith.book.folded
import kotlin.math.abs

/**
 * The words of a finished page, which is all that a PDF knows about its text: single letters and where their
 * ink is. Lines and the spaces between words are found out here. Letters are counted as Android counts them.
 */
class PageText(private val source: List<PageLetter?>) {
    private class Line(var top: Float, var bottom: Float, var start: Int) {
        val signs = StringBuilder()
        val edges = ArrayList<Float>()

        /** The end of the ink of the last letter. */
        var right = 0f
    }

    /** In the unit of the page. The selection stays on this page, because a quote belongs to one. */
    val letters: PageLetters = PageLetters(lines(), hasNeighbors = false)

    private fun lines(): List<LetterRun> {
        val lines = ArrayList<Line>()
        for ((i, letter) in split(source).withIndex()) {
            if (letter == null) continue
            val sign = letter.text.first()
            val line = lines.lastOrNull()?.takeIf { letter.continues(it) }
            if (line == null) {
                lines += Line(letter.top, letter.bottom, i).apply { edges += letter.left }
            } else {
                // What has no ink and lies in the middle of a line is a space.
                val middle = ((line.right + letter.left) / 2).coerceAtLeast(line.edges.last())
                line.edges += if (line.start + line.signs.length < i) line.right.coerceAtLeast(line.edges.last()) else middle
                while (line.start + line.signs.length < i) {
                    line.signs.append(' ')
                    line.edges += letter.left.coerceAtLeast(line.edges.last())
                }
                line.top = minOf(line.top, letter.top)
                line.bottom = maxOf(line.bottom, letter.bottom)
            }
            lines.last().apply {
                signs.append(sign)
                right = letter.right
            }
        }
        return lines.map { line ->
            line.edges += line.right.coerceAtLeast(line.edges.last())
            // Marks look better with a little room around the ink.
            val room = (line.bottom - line.top) * 0.12f
            LetterRun(0, line.start, line.signs.toString(), line.top - room, line.bottom + room, line.edges.toFloatArray())
        }
    }

    private fun PageLetter.continues(line: Line): Boolean {
        val height = bottom - top
        val lineHeight = line.bottom - line.top
        // A comma and an apostrophe do not touch each other, but both lie in the line.
        val overlap = minOf(line.bottom, bottom) - maxOf(line.top, top)
        return overlap > minOf(height, lineHeight) / 2 && left > line.right - maxOf(height, lineHeight) / 2
    }

    /** The whole text as one line, and the letter that every sign of it comes from. */
    private fun flat(range: TextRange): Pair<String, List<Int>> {
        val text = StringBuilder()
        val places = ArrayList<Int>()
        fun add(sign: Char, at: Int) {
            if (sign.isWhitespace() && (text.isEmpty() || text.last() == ' ')) return
            text.append(if (sign.isWhitespace()) ' ' else sign)
            places += at
        }
        for (i in range.start.coerceAtLeast(0) until range.end.coerceAtMost(source.size)) {
            val letter = source[i]
            when {
                letter == null -> add(' ', i)
                // Such a hyphen is nearly always there only because the line was full.
                letter.endsLine && letter.text.startsWith('-') -> if (source.getOrNull(i + 1)?.text?.first()?.isLowerCase() != true) add('-', i)
                else -> letter.text.forEach { add(it, i) }
            }
        }
        return text.toString() to places
    }

    /** One line without the breaks of the page, because nobody knows where a paragraph ends. */
    fun words(range: TextRange): String = flat(range).first.trim()

    /**
     * Finds [words] as they were given by [words], when another version of Android counts the letters differently
     * or the page has changed. Of several places the one nearest to [near] counts. Null when they are not here.
     */
    fun locate(words: String, near: TextRange): TextRange? {
        if (words.isEmpty()) return null
        if (words(near) == words) return near
        val (text, places) = flat(TextRange(0, source.size))
        return generateSequence(text.indexOf(words)) { text.indexOf(words, it + 1) }.takeWhile { it >= 0 }
            .map { TextRange(places[it], places[it + words.length - 1] + 1) }.minByOrNull { abs(it.start - near.start) }
    }

    /** Every place with the words of [query], in the order and with the rules of the search in the whole book. */
    fun find(query: String): List<TextRange> {
        val wanted = folded(collapse(query))
        if (wanted.isBlank()) return emptyList()
        val (text, places) = flat(TextRange(0, source.size))
        return Folded(text).places(wanted).map { (from, to) -> TextRange(places[from], places[to - 1] + 1) }.toList()
    }

    private companion object {
        /** Letters that are drawn as one sign, such as "fi", get equal parts of it. */
        fun split(letters: List<PageLetter?>): List<PageLetter?> {
            val result = letters.toMutableList()
            var from = 0
            while (from < letters.size) {
                val first = letters[from]
                var to = from + 1
                while (first != null && to < letters.size && letters[to]?.isAt(first) == true) to++
                if (first != null && to - from > 1) {
                    val width = (first.right - first.left) / (to - from)
                    for (i in from until to) result[i] = letters[i]!!.let { PageLetter(it.text, first.left + (i - from) * width, it.top, first.left + (i - from + 1) * width, it.bottom, it.endsLine) }
                }
                from = to
            }
            return result
        }
    }
}
