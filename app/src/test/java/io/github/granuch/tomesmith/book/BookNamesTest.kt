package io.github.granuch.tomesmith.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookNamesTest {
    private fun text(vararg names: String) = List(5) { i -> names.joinToString(" ") { "then $it went on, and the road was long $i." } }

    @Test fun findsNamesAndNotTheBeginningsOfSentences() {
        val lines = List(4) { "Suddenly old Maren saw the River. Then Maren laughed, and the river was quiet, a river like others." }
        assertEquals(mapOf("mare" to 8), namesIn(lines))
        assertEquals("Twice is not enough", emptyMap<String, Int>(), namesIn(lines.take(1)))
        assertEquals("The endings of a name do not matter", mapOf("тарас" to 6), namesIn(List(3) { "и вот Тараска увидел Тараску." }))
    }

    @Test fun volumesOfOneSeriesBelongTogether() {
        val first = namesIn(text("Maren", "Oswin", "Tilda", "Brannoc", "Ysolde", "Kestrel", "Harrow"))
        val second = namesIn(text("Maren", "Oswin", "Tilda", "Brannoc", "Ysolde", "Kestrel", "Lorimer"))
        val other = namesIn(text("Maren", "Oswin", "Tilda", "Brannoc", "Vesper", "Quill", "Ambrose"))
        assertTrue("${kinship(first, second)}", kinship(first, second) > 0.8)
        assertEquals("A few names are shared by chance", 0.0, kinship(first, other), 0.0)
        assertEquals(0.0, kinship(first, emptyMap()), 0.0)
        val rare = first.mapValues { 1 } + mapOf("vespe" to 500)
        assertEquals("The main people are others", 0.0, kinship(first, rare), 0.0)
    }
}
