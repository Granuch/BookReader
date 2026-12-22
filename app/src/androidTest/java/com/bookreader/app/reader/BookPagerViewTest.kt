package com.bookreader.app.reader

import android.content.Intent
import android.graphics.Bitmap
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bookreader.app.book.BookContent
import com.bookreader.app.book.BookPart
import com.bookreader.app.book.ContentBuilder
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real page engine on a real display. */
@RunWith(AndroidJUnit4::class)
class BookPagerViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val activity = instrumentation.startActivitySync(
        Intent(instrumentation.targetContext, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as ComponentActivity
    private val shown = LinkedBlockingQueue<Pair<Page, Boolean>>()
    private val failures = LinkedBlockingQueue<Unit>()
    private val requested = CopyOnWriteArrayList<String>()
    private lateinit var pager: BookPagerView

    @After fun close() = main {
        pager.release()
        activity.finish()
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun next(): Pair<Page, Boolean> = requireNotNull(shown.poll(20, TimeUnit.SECONDS)) { "No page was shown" }

    private fun text(parts: Int, paragraphs: Int, picture: Boolean = false): BookContent {
        val out = ContentBuilder()
        repeat(parts) { part ->
            out.startPart()
            out.startBlock(ContentBuilder.Block.TITLE)
            out.text("Глава ${part + 1}")
            if (picture && part == 0) out.image("a picture & more.png")
            repeat(paragraphs) {
                out.startBlock(ContentBuilder.Block.PARAGRAPH)
                out.text("Дорога тянулась по холмам, и ")
                out.startStyle(ContentBuilder.Style.EMPHASIS)
                out.text("бричка медленно")
                out.endStyle()
                out.text(" катилась вдоль поля, пока солнце не опустилось за далёкую мельницу.")
                if (it % 5 == 0) out.gap()
            }
        }
        return out.build(emptyMap(), "ru")
    }

    private fun open(content: BookContent, offset: Int, width: Int = FrameLayout.LayoutParams.MATCH_PARENT, image: ByteArray? = null) = main {
        pager = BookPagerView(activity)
        pager.onPage = { page, turned -> shown += page to turned }
        pager.onFailure = { failures += Unit }
        activity.setContentView(FrameLayout(activity).apply { addView(pager, width, FrameLayout.LayoutParams.MATCH_PARENT) })
        val images = BookImages({ requested += it; image }, {})
        pager.open(OpenBook("Test", content, images), PageStyle("#000000", "#ffffff", "#888888", "#0000ff"), offset)
    }

    /** Turns pages one by one until the book does not move any more. */
    private fun turnAll(step: Int, first: Page, isLast: (Page) -> Boolean): List<Page> {
        val pages = arrayListOf(first)
        while (!isLast(pages.last())) {
            main { pager.turn(step) }
            val (page, turned) = next()
            assertTrue(turned)
            pages += page
            check(pages.size < 200) { "The end was never reached" }
        }
        return pages
    }

    @Test fun everyCharacterIsShownExactlyOnceInBothDirections() {
        val content = text(parts = 3, paragraphs = 25)
        open(content, 0)
        val (first, turned) = next()
        assertEquals(false, turned)
        val forward = turnAll(1, first) { it.end == content.length }
        assertEquals(0, forward.first().start)
        forward.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        assertTrue(forward.all { it.end > it.start })
        // Every part begins on a new page.
        assertTrue(forward.map { it.start }.containsAll(content.parts.map { it.start }))
        assertEquals(forward.reversed(), turnAll(-1, forward.last()) { it.start == 0 })
    }

    @Test fun quickTurnsAreNotLost() {
        val content = text(parts = 1, paragraphs = 60)
        open(content, 0)
        val pages = turnAll(1, next().first) { it.end == content.length }
        repeat(pages.size - 1) { main { pager.turn(-1) } }
        // Pages passed too quickly may stay unreported, but the last one always is.
        var last = next().first
        while (last.start != 0) last = next().first
        main { repeat(4) { pager.turn(1) } }
        while (last != pages[4]) last = next().first
    }

    @Test fun theOpenedPageContainsTheSavedPlaceWithAnyWidth() {
        val content = text(parts = 3, paragraphs = 25)
        val offset = content.parts[1].start + 1_234
        open(content, offset)
        val wide = next()
        assertEquals(false, wide.second)
        assertTrue(offset in wide.first.start until wide.first.end)
        main { pager.layoutParams = pager.layoutParams.apply { width = pager.width * 2 / 3 } }
        val (narrow, turned) = next()
        assertEquals(false, turned)
        assertTrue(offset in narrow.start until narrow.end)
        assertTrue(narrow.end - narrow.start < wide.first.end - wide.first.start)
    }

    @Test fun picturesComeFromTheBook() {
        val picture = ByteArrayOutputStream().also { Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val content = text(parts = 1, paragraphs = 3, picture = true)
        open(content, 0)
        val without = next().first
        main { pager.release() }
        open(content, 0, image = picture)
        val with = next().first
        assertEquals("a picture & more.png", requested.last())
        assertTrue("The picture takes no space", with.end < without.end || without.end == content.length)
    }

    @Test fun aPartWithoutTextIsAFailureAndNotAPage() {
        open(BookContent(listOf(BookPart("<div class=\"gap\"></div>", 0, 100)), emptyList(), emptyMap(), null), 0)
        assertNotNull(failures.poll(20, TimeUnit.SECONDS))
        assertEquals(0, shown.size)
    }
}
