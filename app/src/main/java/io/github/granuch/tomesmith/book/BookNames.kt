package io.github.granuch.tomesmith.book

/**
 * The names that a text uses most, with how often it does. Volumes of one series share their people and places, so
 * they can be told from other books even when nothing else is known about them.
 *
 * A name is a word with a capital letter in the middle of a sentence that is hardly ever written small. Its last two
 * letters are left out, because many languages change them.
 */
fun namesIn(lines: List<String>): Map<String, Int> {
    val capital = HashMap<String, Int>()
    val small = HashMap<String, Int>()
    for (line in lines) {
        for (match in NAME.findAll(line)) capital.merge(match.value, 1, Int::plus)
        for (match in WORD.findAll(line)) small.merge(match.value, 1, Int::plus)
    }
    val names = HashMap<String, Int>()
    for ((word, count) in capital) {
        if (count < 3 || (small[word.lowercase()] ?: 0) * 4 >= count) continue
        names.merge(folded(word).take((word.length - 2).coerceAtLeast(4)), count, Int::plus)
    }
    return names.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(NAMES).associate { it.key to it.value }
}

/**
 * How much two books have in common, from 0 to 1. It is 0 when they only share a few usual names: among 60 books that
 * do not belong together no two shared more than four, and every one of 12 volumes had another with at least six.
 */
fun kinship(a: Map<String, Int>, b: Map<String, Int>): Double {
    val shared = a.keys intersect b.keys
    if (shared.size < SHARED) return 0.0
    val all = a.values.sum().toDouble() to b.values.sum().toDouble()
    return shared.sumOf { minOf(a.getValue(it) / all.first, b.getValue(it) / all.second) }.takeIf { it >= CLOSE } ?: 0.0
}

private const val NAMES = 25
private const val SHARED = 6
private const val CLOSE = 0.2
private val NAME = Regex("(?<=[\\p{L}\\p{N},] )\\p{Lu}\\p{Ll}{3,}")
private val WORD = Regex("(?<!\\p{L})\\p{Ll}{4,}")
