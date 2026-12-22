package io.github.granuch.tomesmith.book

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.Assert.assertEquals

/** A picture between paragraphs counts as one character. */
private fun Element.counted() = if (hasClass("image")) "\uFFFC" else wholeText()

/** The text a browser would see, which is what the offsets count. */
internal fun BookPart.plainText(): String = Jsoup.parseBodyFragment(html).select("[data-o]").joinToString("") { it.counted() }

internal fun BookPart.assertOffsets(bookText: String) {
    for (block in Jsoup.parseBodyFragment(html).select("[data-o]")) {
        val start = block.attr("data-o").toInt()
        assertEquals(block.counted(), bookText.substring(start, start + block.counted().length))
    }
}
