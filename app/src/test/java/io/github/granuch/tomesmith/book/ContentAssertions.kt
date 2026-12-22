package io.github.granuch.tomesmith.book

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals

/** The text a browser would see, which is what the offsets count. */
internal fun BookPart.plainText(): String = Jsoup.parseBodyFragment(html).select("[data-o]").joinToString("") { it.wholeText() }

internal fun BookPart.assertOffsets(bookText: String) {
    for (block in Jsoup.parseBodyFragment(html).select("[data-o]")) {
        val start = block.attr("data-o").toInt()
        assertEquals(block.wholeText(), bookText.substring(start, start + block.wholeText().length))
    }
}
