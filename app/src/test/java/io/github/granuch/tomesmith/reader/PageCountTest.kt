package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookPart
import io.github.granuch.tomesmith.settings.PageTheme
import io.github.granuch.tomesmith.settings.TextSettings
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PageCountTest {
    @get:Rule val folder = TemporaryFolder()

    private fun exact(page: Int, of: Int) = PageNumber(page, of, exact = true)
    private fun guess(page: Int, of: Int) = PageNumber(page, of, exact = false)

    @Test fun pagesAreGuessedUntilAllPartsWereLaidOut() {
        val sizes = PartSizes(listOf(10_000, 20_000, 5_000))
        assertEquals(0, sizes.missing)
        assertTrue(sizes.put(1, 20))
        assertEquals(guess(11, 35), sizes.page(1, 0, atEnd = false))
        assertTrue(sizes.put(0, 12))
        assertEquals(2, sizes.missing)
        assertEquals("The parts before are known, but not the total", guess(13, 37), sizes.page(1, 0, atEnd = false))
        assertTrue(sizes.put(2, 6))
        assertNull(sizes.missing)
        assertEquals(exact(1, 38), sizes.page(0, 0, atEnd = false))
        assertEquals(exact(13, 38), sizes.page(1, 0, atEnd = false))
        assertEquals(exact(38, 38), sizes.page(2, 5, atEnd = true))
    }

    @Test fun aCoverSaysNothingAboutTheOtherPages() {
        val sizes = PartSizes(listOf(1, 20_000))
        sizes.put(0, 1)
        assertNull(sizes.page(0, 0, atEnd = false))
        sizes.put(1, 25)
        assertEquals(exact(1, 26), sizes.page(0, 0, atEnd = false))
        // A very short book does not need a guess.
        assertEquals(exact(1, 1), PartSizes(listOf(5)).apply { put(0, 1) }.page(0, 0, atEnd = true))
    }

    /** Reads a whole book there and back while its pages are still being counted, as the view does it. */
    @Test fun everyTurnedPageIsOneMoreOrOneLess() {
        repeat(300) { seed ->
            val random = Random(seed)
            val lengths = List(random.nextInt(1, 12)) { random.nextInt(1, 40_000) }
            val real = lengths.map { (it / 900.0 * random.nextDouble(0.6, 1.7)).toInt().coerceAtLeast(1) }
            val sizes = PartSizes(lengths)
            val pages = real.flatMapIndexed { part, count -> List(count) { part to it } }
            var shown: PageNumber? = null
            val start = random.nextInt(pages.size)
            var at = start
            fun lay(part: Int) = real.getOrNull(part)?.let { sizes.put(part, it) }
            for (step in listOf(0) + List(pages.lastIndex - start) { 1 } + List(pages.lastIndex) { -1 }) {
                at += step
                val (part, page) = pages[at]
                (part - 1..part + 1).forEach(::lay)
                val before = shown
                shown = numberAfter(before, step, sizes.page(part, page, atEnd = at == pages.lastIndex))
                if (random.nextInt(40) == 0) sizes.missing?.let(::lay)
                val now = shown ?: continue
                assertTrue("$seed: $now", now.page in 1..now.of)
                if (now.exact) assertEquals("$seed", exact(at + 1, pages.size), now)
                assertEquals("$seed: only the last page is the last one: $now", at == pages.lastIndex, now.page == now.of)
                if (before != null && before.exact == now.exact && at > 0) assertEquals("$seed: $before $now", step, now.page - before.page)
                if (!now.exact && before?.exact == false && at < pages.lastIndex) assertTrue("$seed: $before $now", now.of >= before.of || before.page == before.of)
            }
            assertEquals(1, shown?.page)
        }
    }

    @Test fun aNewGuessDoesNotReplaceTheOneThatIsShown() {
        assertEquals(guess(118, 340), numberAfter(null, 0, guess(118, 340)))
        assertEquals("Another part was counted", guess(118, 340), numberAfter(guess(118, 340), 0, guess(121, 352)))
        assertEquals(guess(119, 340), numberAfter(guess(118, 340), 1, guess(122, 352)))
        assertEquals("All pages are counted", exact(123, 351), numberAfter(guess(119, 340), 1, exact(123, 351)))
        assertEquals("The end comes later than it seemed", guess(341, 342), numberAfter(guess(340, 341), 1, guess(330, 352)))
        assertEquals("The end is the end", guess(331, 331), numberAfter(guess(330, 340), 1, guess(352, 352)))
        assertEquals("The first page is the first one", guess(1, 340), numberAfter(guess(3, 340), -1, guess(1, 352)))
        assertEquals("Not there yet", guess(2, 340), numberAfter(guess(2, 340), -1, guess(5, 352)))
        assertEquals("No page is on the screen", guess(5, 340), numberAfter(guess(5, 340), 0, null))
    }

    @Test fun everyTapIsOneMoreWhenTheTextIsScrolled() {
        val (height, step) = 2_000 to 1_876
        for (total in listOf(1, 1_999, 2_000, 2_001, 3_876, 3_877, 50_000, 1_234_567)) {
            val parts = if (total < 10) listOf(total) else listOf(total / 3, total - total / 3)
            val sizes = PartSizes(parts.map { it * 3 }, parts)
            var top = 0f
            var last = 0
            while (true) {
                val atEnd = total - top - height < 1
                val inFirst = top < parts[0]
                val now = sizes.screen(if (inFirst) 0 else 1, if (inFirst) top else top - parts[0], height, step, atEnd)!!
                assertEquals("$total", last + 1, now.page)
                assertEquals("$total: $now", atEnd, now.page == now.of)
                assertTrue(now.exact)
                last = now.page
                if (atEnd) break
                // Never past the end.
                top = (top + step).coerceAtMost((total - height).toFloat())
            }
        }
    }

    @Test fun savedSizesAreUsedUntilOneOfThemIsWrong() {
        val lengths = listOf(10_000, 20_000)
        val sizes = PartSizes(lengths, listOf(12, 25))
        assertEquals(exact(13, 37), sizes.page(1, 0, atEnd = false))
        assertEquals("Nothing new", false, sizes.put(0, 12))
        assertTrue(sizes.put(1, 24))
        assertEquals("The other one is counted again", 0, sizes.missing)
        assertTrue(sizes.put(0, 11))
        // Now they come from the engine, and a difference concerns one part only.
        assertTrue(sizes.put(0, 12))
        assertEquals(listOf(12, 24), sizes.toList())
        assertNull(sizes.missing)
        // Of another book, or damaged.
        assertEquals(0, PartSizes(lengths, listOf(12)).missing)
        assertEquals(0, PartSizes(lengths, listOf(12, 0)).missing)
    }

    @Test fun sizesAreRememberedForSeveralLooks() {
        val file = File(folder.root, "pages/book")
        SavedSizes(file).apply {
            for (i in 1..9) this["look $i"] = listOf(i, 20)
            this["look 2"] = listOf(3, 4)
            write()
        }
        // What was written in the background must not come after the test has changed the file.
        Thread.getAllStackTraces().keys.filter { it.name == "page-sizes" }.forEach { it.join() }
        val saved = SavedSizes(file)
        assertNull("The oldest one is gone", saved["look 1"])
        assertEquals(listOf(3, 4), saved["look 2"])
        assertEquals(listOf(9, 20), saved["look 9"])
        assertEquals(listOf("book"), file.parentFile!!.list()!!.toList())
        file.writeText("look 1=5,x\n\nnonsense\nlook 2=7,8")
        val damaged = SavedSizes(file)
        assertNull(damaged["look 1"])
        assertEquals(listOf(7, 8), damaged["look 2"])
        // Without a file they are kept as long as the book is open.
        assertEquals(listOf(1), SavedSizes().apply { this["look"] = listOf(1) }["look"])
    }

    @Test fun onlyWhatMovesTheTextIsAnotherLook() {
        fun book(html: String) = BookContent(listOf(BookPart(html, 0, 5)), emptyList(), emptyMap(), emptyMap(), "en")
        fun style(settings: TextSettings, text: String = "#000000") = PageStyle(text, "#ffffff", "#0000ff", settings)
        val settings = TextSettings()
        val look = lookOf(book("<p>Hello</p>"), style(settings), "1080-2000")
        assertEquals(look, lookOf(book("<p>Hello</p>"), style(settings.copy(theme = PageTheme.BLACK, animation = !settings.animation, volumeKeys = !settings.volumeKeys, cropMargins = !settings.cropMargins, scrollPages = !settings.scrollPages), text = "#ffffff"), "1080-2000"))
        assertEquals("Marks of quotes move nothing", look, lookOf(book("<p>Hello</p>"), style(settings).copy(accent = "#8fb0ff", dark = true), "1080-2000"))
        val others = listOf(
            lookOf(book("<p>Hallo</p>"), style(settings), "1080-2000"),
            lookOf(book("<p>Hello</p>"), style(settings), "2000-1080"),
            lookOf(book("<p>Hello</p>"), style(settings.copy(size = settings.size + 1)), "1080-2000"),
            lookOf(book("<p>Hello</p>"), style(settings.copy(lineHeight = settings.lineHeight + 10)), "1080-2000"),
            lookOf(book("<p>Hello</p>"), style(settings.copy(margin = settings.margin + 4)), "1080-2000"),
            lookOf(book("<p>Hello</p>"), style(settings.copy(justify = !settings.justify)), "1080-2000"),
            lookOf(book("<p>Hello</p>"), style(settings.copy(hyphens = !settings.hyphens)), "1080-2000"),
            lookOf(book("<p>Hello</p>"), style(settings.copy(scroll = !settings.scroll)), "1080-2000"),
        )
        others.forEach { assertNotEquals(look, it) }
        assertEquals(others.size, others.toSet().size)
    }

    @Test fun everyQuoteHasARuleOnThePage() {
        fun html(dark: Boolean) = pageHtml(BookPart("", 0, 0), "en", PageStyle("#000000", "#ffffff", "#1e48b4", TextSettings(), dark))
        assertEquals(8, quoteMarkNames.toSet().size)
        for (name in quoteMarkNames) assertTrue(name, "::highlight($name){background-color:#" in html(dark = false))
        // The transparency comes last.
        assertTrue("::highlight(blue){background-color:#1e48b426}" in html(dark = false))
        assertTrue("::highlight(yellowNoted){background-color:#f5c51866;text-decoration:underline;text-decoration-color:#cb9100ff}" in html(dark = false))
        assertTrue("::highlight(yellow){background-color:#e8be4a38}" in html(dark = true))
    }
}
