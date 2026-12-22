package io.github.granuch.tomesmith.book

import io.github.granuch.tomesmith.book.ContentBuilder.Block
import io.github.granuch.tomesmith.book.ContentBuilder.Style
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTextTest {
    private fun content(build: ContentBuilder.() -> Unit) = ContentBuilder(mergeBelow = 0).apply(build).build(emptyMap(), "ru")

    private fun ContentBuilder.paragraph(text: String) {
        startBlock(Block.PARAGRAPH)
        text(text)
        endBlock()
    }

    private fun BookContent.find(query: String, limit: Int = 1_000) = runBlocking { BookText(this@find).find(query, limit) }

    /** The text that a browser would see at the place of the hit. */
    private fun BookContent.at(hit: SearchHit) = parts.joinToString("") { it.plainText() }.substring(hit.start, hit.end)

    @Test fun placesMatchThePage() {
        val content = content {
            startBlock(Block.TITLE)
            text("Tom & <Jerry>")
            image("cover")
            // A link without a target would lose its name before the search sees it.
            anchor("a>b \"c\"")
            startBlock(Block.QUOTE)
            text("A ")
            startLink("a>b \"c\"", raised = true)
            text("ca")
            endStyle()
            startStyle(Style.EMPHASIS)
            text("t data-o=\"5\" &lt;")
            startSection()
            paragraph("Another cat, one more CAT")
        }
        val hits = content.find("cat").hits
        assertEquals(listOf("cat", "cat", "CAT"), hits.map { content.at(it) })
        assertEquals(hits.map { it.match }, hits.map { content.at(it) })
        assertEquals("<Jerry>", content.at(content.find("<jerry>").hits.single()))
        // Exactly what the author wrote, although it looks like our own markup.
        assertEquals("data-o=\"5\" &lt;", content.at(content.find("data-o=\"5\" &lt;").hits.single()))
    }

    @Test fun ignoresCaseYoStressAndHiddenHyphens() {
        val content = content { paragraph("Ещ\u0451 д\u00ADа\u00ADл\u0451\u00ADкая звезда\u0301 горе\u00A0ла") }
        assertEquals("д\u00ADа\u00ADл\u0451\u00ADкая", content.at(content.find("ДАЛЕКАЯ").hits.single()))
        assertEquals(1, content.find("далёкая").hits.size)
        assertEquals(1, content.find("  звезда   горе ла ").hits.size)
        assertEquals(1, content.find("еще").hits.size)
    }

    @Test fun wordsAreNotGluedTogetherAcrossParagraphs() {
        val content = content { paragraph("One"); paragraph("Two") }
        assertEquals(0, content.find("onetwo").hits.size)
        assertEquals(0, content.find(" ").hits.size)
    }

    @Test fun showsTheWordsAroundAndStopsAtTheLimit() {
        val content = content { repeat(5) { paragraph("begin " + "word ".repeat(30) + "target " + "word ".repeat(30) + "end") } }
        val result = content.find("target", limit = 3)
        assertFalse(result.complete)
        assertEquals(3, result.hits.size)
        val hit = result.hits.first()
        assertTrue(hit.before, hit.before.startsWith("\u2026word") && hit.before.endsWith("word ") && hit.before.length <= 41)
        assertTrue(hit.after, hit.after.startsWith(" word") && hit.after.endsWith("word\u2026"))
        assertTrue(content.find("target", limit = 5).complete)
        assertEquals("begin ", content.find("word").hits.first().before)
    }
}
