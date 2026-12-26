package io.github.granuch.tomesmith.reader

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookPart
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.book.ContentBuilder
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.settings.TextFont
import io.github.granuch.tomesmith.settings.TextSettings
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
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
    private val numbers = LinkedBlockingQueue<PageNumber>()
    private val sizes = SavedSizes()
    private var fontDelay = 0L
    private var ends = 0
    private lateinit var pager: BookPagerView

    @After fun close() = main {
        pager.release()
        activity.finish()
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun next(): Pair<Page, Boolean> = requireNotNull(shown.poll(20, TimeUnit.SECONDS)) { "No page was shown" }

    private fun text(parts: Int, paragraphs: Int, picture: Boolean = false, merge: Boolean = false): BookContent {
        val out = if (merge) ContentBuilder() else ContentBuilder(mergeBelow = 0)
        repeat(parts) { part ->
            out.startSection()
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

    private var style = style()

    private fun style(settings: TextSettings = TextSettings()) = PageStyle("#000000", "#ffffff", "#0000ff", settings)

    private val fonts = FontStore(instrumentation.targetContext.assets, instrumentation.targetContext.contentResolver, instrumentation.targetContext.cacheDir)

    private fun open(content: BookContent, offset: Int, width: Int = FrameLayout.LayoutParams.MATCH_PARENT, image: ByteArray? = null) = main {
        pager = BookPagerView(activity)
        pager.onPage = { page, turned -> shown += page to turned }
        pager.onNumber = { numbers += it }
        pager.onFailure = { failures += Unit }
        pager.onEnd = { ends++ }
        activity.setContentView(FrameLayout(activity).apply { addView(pager, width, FrameLayout.LayoutParams.MATCH_PARENT) })
        pager.fonts = { name -> fonts.open(name).also { if (it != null) Thread.sleep(fontDelay) } }
        val images = BookImages({ requested += it; image }, {})
        pager.open(OpenBook("Test", content, images, BookFormat.FB2, sizes = sizes), style, offset)
    }

    /** Turns pages one by one until the book does not move any more. */
    private fun turnAll(step: Int, first: Page, isLast: (Page) -> Boolean): List<Page> {
        val pages = arrayListOf(first)
        while (!isLast(pages.last())) {
            main { pager.turn(step) }
            val (page, turned) = next()
            assertTrue(turned)
            assertAligned(page)
            pages += page
            check(pages.size < 200) { "The end was never reached" }
        }
        return pages
    }

    /** The left edge of every paragraph on the screen has to be exactly at the margin. */
    private fun assertAligned(page: Page) {
        val answer = LinkedBlockingQueue<String>()
        main {
            val web = pager.getChildAt(pager.childCount - 1) as WebView
            assertEquals(0f, web.translationX)
            web.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) = web.evaluateJavascript(EDGES) { answer += it }
            })
        }
        val edges = requireNotNull(answer.poll(20, TimeUnit.SECONDS)).trim('"').split(',').map { it.toDouble() }
        for (edge in edges) assertEquals("Shifted $page", TextSettings().margin.toDouble(), edge, 0.6)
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
        assertEquals("Arriving is not going on", 0, ends)
        main { pager.turn(1) }
        assertEquals(1, ends)
        swipe(1)
        assertEquals("A swipe means the same", 2, ends)
        assertEquals(forward.reversed(), turnAll(-1, forward.last()) { it.start == 0 })
    }

    /** The space below the last paragraph of a part must not become an empty page. */
    @Test fun spaceBetweenParagraphsMakesNoEmptyPages() {
        val content = text(parts = 6, paragraphs = 9)
        for (size in listOf(17, 19, 23)) {
            style = style(TextSettings(size = size, paragraphGap = 150, indent = 300, thickness = 5, letterSpacing = 10))
            open(content, 0)
            val pages = turnAll(1, next().first) { it.end == content.length }
            pages.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
            assertTrue("$size: $pages", pages.all { it.end > it.start })
            main { pager.release() }
        }
        // Something has to be there for the cleaning up afterwards.
        open(content, 0)
        next()
    }

    /** The number when all pages are counted. */
    private fun counted(): PageNumber = generateSequence { requireNotNull(numbers.poll(20, TimeUnit.SECONDS)) { "The pages were not counted" } }.first { it.exact }

    @Test fun everyTurnedPageIsOneMore() {
        val content = text(parts = 5, paragraphs = 25)
        open(content, 0)
        val first = next().first
        val number = counted()
        assertEquals(1, number.page)
        val pages = turnAll(1, first) { it.end == content.length }
        assertEquals("The parts that nobody had seen were counted as they are read", pages.size, number.of)
        assertEquals((2..pages.size).map { PageNumber(it, pages.size, exact = true) }, generateSequence { numbers.poll() }.toList())
        // Another width, other pages.
        main { pager.layoutParams = pager.layoutParams.apply { width = pager.width * 2 / 3 } }
        val last = next().first
        val narrow = counted()
        assertTrue("$narrow", narrow.of > pages.size)
        // The text of the last wide page may take two narrow ones.
        val end = turnAll(1, last) { it.end == content.length }.last()
        assertEquals(PageNumber(narrow.of, narrow.of, exact = true), generateSequence { numbers.poll() }.lastOrNull() ?: narrow)
        assertEquals(narrow.of, turnAll(-1, end) { it.start == 0 }.size)
        assertEquals(1, generateSequence { numbers.poll() }.last().page)
        // The next time nothing has to be counted.
        val width = pager.width
        main { pager.release() }
        open(content, content.parts[4].start, width)
        next()
        assertEquals(narrow.of, numbers.poll()?.takeIf { it.exact }?.of)
    }

    @Test fun aTurnGoesBeforeTheCounting() {
        val content = text(parts = 8, paragraphs = 120)
        open(content, 0)
        next()
        // The page that is read, its neighbor, and the part that is only counted.
        val reading = 2
        repeat(200) { if (pager.childCount <= reading) Thread.sleep(20) }
        main {
            assertEquals(reading + 1, pager.childCount)
            pager.turn(1)
            assertEquals("The engine is free for the next page", reading, pager.childCount)
        }
        next()
        assertEquals("And then it goes on", 2, counted().page)
    }

    @Test fun aTapThatClosesAMenuDoesNotTurn() {
        val content = text(parts = 1, paragraphs = 30)
        open(content, 0)
        next()
        var open = true
        var taps = 0
        main {
            pager.onTap = { open.also { open = false } }
            pager.onCenterTap = { taps++ }
        }
        Finger(pager.width - 10f, pager.height / 2f).lift()
        assertEquals("The menu is closed and nothing else", null, shown.poll(600, TimeUnit.MILLISECONDS))
        assertEquals(false, open)
        Finger(pager.width - 10f, pager.height / 2f).lift()
        assertEquals("The next one turns", true, next().second)
        open = true
        Finger(pager.width / 2f, pager.height / 2f).lift()
        assertEquals("It does not open again", false to 0, open to taps)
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

    /** A quick swipe with a finger, 60 ms long. With [hold] the finger rests a moment before it is lifted. */
    private fun swipe(step: Int, hold: Long = 0) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, moved: Float, time: Long) = main {
            val x = pager.width * (0.5f - step * (moved - 0.5f) * 0.6f)
            val event = MotionEvent.obtain(start, start + time, action, x, pager.height / 2f, 0)
            pager.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0f, 0)
        for (i in 1..6) {
            Thread.sleep(10)
            send(MotionEvent.ACTION_MOVE, i / 6f, i * 10L)
        }
        Thread.sleep(hold)
        send(MotionEvent.ACTION_UP, 1f, 60 + maxOf(hold, 10))
    }

    /** Without speed only the distance counts, also when the page itself could hardly move. */
    @Test fun aSwipeThatStopsBeforeTheFingerIsLiftedIsNotLost() {
        val content = text(parts = 9, paragraphs = 1)
        open(content, 0)
        next()
        repeat(4) { swipe(1, hold = 60) }
        var last = next().first
        while (last.start != content.parts[4].start) last = next().first
        assertEquals("Turned too far", null, shown.poll(700, TimeUnit.MILLISECONDS))
    }

    /** A cover, a title page and a list of contents are parts of a single page each. */
    @Test fun quickTurnsThroughVeryShortPartsAreNotLost() {
        val content = text(parts = 9, paragraphs = 1)
        open(content, 0)
        next()
        fun arriveAt(part: Int) {
            var last = next().first
            while (last.start != content.parts[part].start) last = next().first
            assertEquals("Turned too far", null, shown.poll(700, TimeUnit.MILLISECONDS))
        }
        repeat(5) { swipe(1) }
        arriveAt(5)
        repeat(4) { swipe(-1) }
        arriveAt(1)
        repeat(7) { main { pager.turn(1) } }
        arriveAt(8)
        // Turning back takes back a turn that is still waiting.
        repeat(3) { main { pager.turn(-1) } }
        main { pager.turn(1) }
        arriveAt(6)
    }

    /** The engine asks to be drawn one picture later when it is scrolled, and then every second step was never seen. */
    @Test fun everyStepOfAPageIsDrawn() {
        open(text(parts = 1, paragraphs = 60), 0)
        next()
        val movements = mapOf<String, () -> Unit>(
            "tap" to { Finger(pager.width * 0.95f, pager.height / 2f).lift() },
            "swipe" to {
                val finger = Finger(pager.width * 0.8f, pager.height / 2f)
                finger.moveTo(pager.width * 0.4f, pager.height / 2f)
                finger.lift()
            },
        )
        for ((name, move) in movements) {
            Thread.sleep(700)
            val steps = LinkedHashSet<Int>()
            val drawn = LinkedHashSet<Int>()
            val web = pager.getChildAt(pager.childCount - 1) as WebView
            val watch = ViewTreeObserver.OnDrawListener { if (web.isDirty) drawn += web.scrollX }
            val look = object : Choreographer.FrameCallback {
                override fun doFrame(now: Long) {
                    steps += web.scrollX
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
            main {
                pager.viewTreeObserver.addOnDrawListener(watch)
                Choreographer.getInstance().postFrameCallback(look)
            }
            move()
            next()
            main {
                pager.viewTreeObserver.removeOnDrawListener(watch)
                Choreographer.getInstance().removeFrameCallback(look)
            }
            assertTrue("$name: $steps", steps.size >= 8)
            assertTrue("$name: only ${drawn.size} of ${steps.size} steps were drawn: $drawn of $steps", drawn.size >= steps.size - 2)
        }
    }

    /** The part before is a neighbor too. It was seen here instead, until the turn was complete. */
    @Test fun theNextPartIsSeenWhileItComes() {
        val content = text(parts = 5, paragraphs = 1)
        open(content, 0)
        next()
        for (part in 1..4) {
            // The next part needs a moment.
            Thread.sleep(700)
            val finger = Finger(pager.width * 0.9f, pager.height / 2f)
            finger.moveTo(pager.width * 0.4f, pager.height / 2f)
            val title = LinkedBlockingQueue<String>()
            main {
                val drawn = List(pager.childCount) { pager.getChildAt(it) as WebView }.sortedBy { it.translationZ }
                val web = drawn.last { pager.width - 2 - it.translationX in 0f..pager.width.toFloat() }
                web.evaluateJavascript("document.querySelector('h2').textContent") { title += it }
            }
            assertEquals("\"Глава ${part + 1}\"", title.poll(20, TimeUnit.SECONDS))
            finger.lift()
            assertEquals(content.parts[part].start, next().first.start)
        }
    }

    @Test fun theOpenedPageContainsTheSavedPlaceWithAnyWidth() {
        val content = text(parts = 3, paragraphs = 25)
        val offset = content.parts[1].start + 1_234
        open(content, offset)
        val wide = next()
        assertEquals(false, wide.second)
        assertTrue(offset in wide.first.start until wide.first.end)
        assertAligned(wide.first)
        main { pager.layoutParams = pager.layoutParams.apply { width = pager.width * 2 / 3 } }
        val (narrow, turned) = next()
        assertEquals(false, turned)
        assertTrue(offset in narrow.start until narrow.end)
        assertTrue(narrow.end - narrow.start < wide.first.end - wide.first.start)
    }

    @Test fun theLastPageOfAPartOpensAligned() {
        val content = text(parts = 2, paragraphs = 25)
        open(content, content.parts[1].start - 1)
        val (page, _) = next()
        assertEquals(content.parts[1].start, page.end)
        assertAligned(page)
    }

    @Test fun theTextDoesNotDriftInALongPart() {
        val content = text(parts = 1, paragraphs = 350)
        open(content, content.length - 1)
        val (page, _) = next()
        assertEquals(content.length, page.end)
        assertAligned(page)
        main { pager.turn(-1) }
        assertAligned(next().first)
        // Opening right at the far end used to fail only now and then.
        repeat(5) {
            main { pager.release() }
            open(content, content.length - 1)
            assertAligned(next().first)
        }
    }

    /** A tap at the place in the middle of [area], moved by ([dx], [dy]) dp. */
    private fun tap(area: List<Double>, dx: Float = 0f, dy: Float = 0f) = main {
        val density = activity.resources.displayMetrics.density
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start, start + 20, action, ((area[0] + area[2] / 2 + dx) * density).toFloat(), ((area[1] + area[3] / 2 + dy) * density).toFloat(), 0)
            pager.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    @Test fun linksAreTappedOnEveryPageAndTheRestTurnsPages() {
        val out = ContentBuilder()
        repeat(60) { i ->
            out.startBlock(ContentBuilder.Block.PARAGRAPH)
            out.text("Дорога тянулась по холмам")
            out.startLink("note $i & \"more\"", raised = true)
            out.text("$i")
            out.endStyle()
            out.text(", и бричка медленно катилась вдоль поля, пока солнце не опустилось за далёкую мельницу.")
            out.anchor("note $i & \"more\"")
        }
        val content = out.build(emptyMap(), "ru")
        assertEquals(60, content.places.size)
        val tapped = LinkedBlockingQueue<String>()
        open(content, 0)
        main { pager.onLink = { tapped += it } }
        var page = next().first
        var links = 0
        while (true) {
            val answer = LinkedBlockingQueue<String>()
            main { (pager.getChildAt(pager.childCount - 1) as WebView).evaluateJavascript(LINKS) { answer += it } }
            val visible = JSONArray(answer.poll(20, TimeUnit.SECONDS))
            for (i in 0 until visible.length()) {
                val link = visible.getJSONArray(i)
                val area = List(4) { link.getDouble(it + 1) }
                tap(area)
                // The mark is smaller than a finger.
                tap(area, dx = 5f, dy = -8f)
                repeat(2) { assertEquals(link.getString(0), tapped.poll(5, TimeUnit.SECONDS)) }
                links++
            }
            if (page.end == content.length) break
            main { pager.turn(1) }
            page = next().first
        }
        assertEquals(60, links)
        assertEquals(null, shown.poll(300, TimeUnit.MILLISECONDS))
        // Below the last paragraph there is nothing but the edge that turns the page.
        tap(listOf(5.0, pager.height / activity.resources.displayMetrics.density - 20.0, 0.0, 0.0))
        assertEquals(page.start, next().first.end)
        assertEquals(0, tapped.size)
    }

    @Test fun foundWordsAreMarkedInEveryPartWithoutMovingTheText() {
        val content = text(parts = 3, paragraphs = 12)
        val hits = runBlocking { BookText(content).find("и бричка медленно кат") }.hits
        assertEquals(36, hits.size)
        open(content, 0)
        val first = next().first
        main { pager.mark(hits, 1) }
        assertEquals(List(12) { "и бричка медленно кат" }, highlighted("found"))
        assertEquals(listOf("и бричка медленно кат"), highlighted("current"))
        // A part that is laid out later is marked as well.
        main {
            pager.mark(hits, 30)
            pager.goTo(hits[30].start)
        }
        val page = next().first
        assertTrue(hits[30].start in page.start until page.end)
        assertAligned(page)
        assertEquals(12, highlighted("found").size)
        assertEquals(1, highlighted("current").size)
        main {
            pager.mark(emptyList(), -1)
            pager.goTo(0)
        }
        assertEquals(first, next().first)
        assertEquals(0, highlighted("found").size)
    }

    /**
     * Its movements have the times of a real finger, however slowly the emulator takes them. With its own times a swipe
     * had holes, and Android is right to call that a finger that rests: the page went back instead of turning.
     */
    private inner class Finger(private var x: Float, private var y: Float) {
        private val start = SystemClock.uptimeMillis()
        private var movedAt = 0L

        init {
            send(MotionEvent.ACTION_DOWN, start)
        }

        private fun send(action: Int, time: Long) = main {
            val event = MotionEvent.obtain(start, time, action, x, y, 0)
            pager.dispatchTouchEvent(event)
            event.recycle()
        }

        fun moveTo(x: Float, y: Float) {
            val (fromX, fromY) = this.x to this.y
            movedAt = maxOf(movedAt, SystemClock.uptimeMillis())
            for (i in 1..5) {
                this.x = fromX + (x - fromX) * i / 5
                this.y = fromY + (y - fromY) * i / 5
                movedAt += TOUCH_MS
                send(MotionEvent.ACTION_MOVE, movedAt)
            }
        }

        fun lift() = send(MotionEvent.ACTION_UP, if (movedAt > 0) movedAt + TOUCH_MS else SystemClock.uptimeMillis())
    }

    private class Found(val range: TextRange, val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val x = (left + right) / 2
        val y = (top + bottom) / 2
    }

    /** All places of [word] on the screen, measured by the page in its own way. */
    private fun find(word: String): List<Found> {
        val answer = LinkedBlockingQueue<String>()
        main { (pager.getChildAt(pager.childCount - 1) as WebView).evaluateJavascript(WORDS.replace("WORD", word)) { answer += it } }
        val list = JSONArray(answer.poll(20, TimeUnit.SECONDS))
        val density = activity.resources.displayMetrics.density
        return List(list.length()) { i ->
            val place = list.getJSONArray(i)
            fun side(n: Int) = place.getDouble(n).toFloat() * density
            Found(TextRange(place.getInt(0), place.getInt(0) + word.length), side(1), side(2), side(3), side(4))
        }
    }

    private val selections = LinkedBlockingQueue<List<Selection>>()

    /** The next selection that no finger is changing any more; null when it was taken away. */
    private fun settled(): Selection? {
        while (true) {
            val selection = requireNotNull(selections.poll(20, TimeUnit.SECONDS)) { "Nothing was selected" }.firstOrNull() ?: return null
            if (selection.settled) return selection
        }
    }

    private fun hold(x: Float, y: Float) = Finger(x, y).also { SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 250L) }

    /** Holds the finger until the word is selected. The page may need a moment to tell where its letters are, and nobody lifts the finger before. */
    private fun select(word: Found) {
        val finger = hold(word.x, word.y)
        waitForSelection()
        finger.lift()
    }

    private fun waitForSelection() = repeat(400) { if (selections.isEmpty()) Thread.sleep(25) }

    @Test fun aHeldFingerSelectsAWordAndItsEndsCanBePulled() {
        val content = text(parts = 1, paragraphs = 30)
        val text = BookText(content)
        open(content, 0)
        val page = next().first
        main { pager.onSelection = { selections += listOfNotNull(it) } }
        val word = find("бричка")[1]
        select(word)
        assertEquals(word.range, settled()!!.range)

        val last = find("мельницу")[2]
        val radius = 9 * activity.resources.displayMetrics.density
        Finger(word.right, word.bottom + radius).run {
            moveTo(last.right, last.bottom + radius)
            lift()
        }
        val longer = settled()!!.range
        assertEquals(TextRange(word.range.start, last.range.end), longer)
        val words = runBlocking { text.text(longer.start, longer.end) }
        assertTrue(words, words.startsWith("бричка медленно катилась") && words.endsWith("за далёкую мельницу") && words.lines().size == 2)

        // Beside the text a tap only takes the selection away, also where it would turn the page.
        Finger(pager.width - 10f, 10f).lift()
        assertEquals(null, settled())
        assertEquals("The page was turned", null, shown.poll(500, TimeUnit.MILLISECONDS))
        Finger(pager.width - 10f, 10f).lift()
        assertEquals(page.end, next().first.start)
    }

    /** One long paragraph, so every page ends inside of it: with a space that the line swallowed or in a divided word. */
    @Test fun theEndsFollowTheFingerWhereAPageDividesAParagraph() {
        val sentence = "Дорога тянулась по холмам, и бричка медленно катилась вдоль поля, пока солнце не опустилось за далёкую мельницу. "
        val out = ContentBuilder(mergeBelow = 0)
        out.startSection()
        out.startBlock(ContentBuilder.Block.PARAGRAPH)
        out.text(sentence.repeat(80).trim())
        val content = out.build(emptyMap(), "ru")
        val radius = 9 * activity.resources.displayMetrics.density
        open(content, 0)
        next()
        main { pager.onSelection = { selections += listOfNotNull(it) } }
        for (size in 14..24 step 2) {
            main { pager.restyle(style(TextSettings(size = size))) }
            val page = next().first
            assertTrue("$page", page.end < content.length)
            selections.clear()
            val word = find("бричка")[1]
            select(word)
            assertEquals("Size $size", word.range, settled()!!.range)

            val end = find("поля").first { it.range.start > word.range.end }
            Finger(word.right, word.bottom + radius).run {
                moveTo(end.right, end.bottom + radius)
                assertEquals("The finger is far from the end of the page", null, shown.poll(1_000, TimeUnit.MILLISECONDS))
                lift()
            }
            assertEquals("Size $size", TextRange(word.range.start, end.range.end), settled()!!.range)

            val start = find("холмам").first()
            Finger(word.left, word.bottom + radius).run {
                moveTo(start.left, start.bottom + radius)
                assertEquals("Nor is it at its beginning", null, shown.poll(1_000, TimeUnit.MILLISECONDS))
                lift()
            }
            assertEquals("Size $size", TextRange(start.range.start, end.range.end), settled()!!.range)
        }
    }

    @Test fun aSelectionGoesOnOverTheNextPartAndBecomesAQuote() {
        // Two short parts, a page each.
        val content = text(parts = 2, paragraphs = 3)
        open(content, 0)
        val first = next().first
        assertEquals(content.parts[1].start, first.end)
        main { pager.onSelection = { selections += listOfNotNull(it) } }
        val word = find("солнце").last()
        hold(word.x, word.y).run {
            // A finger that moves before that turns the page as usual.
            waitForSelection()
            moveTo(pager.width - 5f, pager.height - 5f)
            val (second, turned) = next()
            assertEquals(first.end to true, second.start to turned)
            assertEquals("One page is enough for a finger that does not move", null, shown.poll(1_200, TimeUnit.MILLISECONDS))
            val end = find("холмам").first()
            moveTo(end.x, end.y)
            SystemClock.sleep(100)
            lift()
            val range = settled()!!.range
            assertEquals(TextRange(word.range.start, end.range.end), range)

            val tapped = LinkedBlockingQueue<Long>()
            main {
                pager.clearSelection()
                pager.onQuote = { tapped += it }
                pager.onCenterTap = { tapped += -1L }
                pager.markQuotes(listOf(QuoteMark(5, range, noted = false), QuoteMark(6, TextRange(end.range.start, end.range.end), noted = true, QuoteColor.YELLOW)))
            }
            assertEquals(listOf(runBlocking { BookText(content).text(first.end, end.range.end) }.replace("\n", "")), highlighted("blue"))
            assertEquals(listOf("холмам"), highlighted("yellowNoted"))
            main { pager.goTo(second.start) }
            next()
            SystemClock.sleep(300)
            val middle = find("холмам").first()
            val x = middle.x.coerceIn(pager.width * 0.35f, pager.width * 0.65f)
            Finger(x, middle.y).lift()
            Finger(pager.width / 2f, pager.height - 20f).lift()
            assertEquals(if (x in middle.left..middle.right) 6L else 5L, tapped.poll(5, TimeUnit.SECONDS))
            assertEquals("Beside the quote the menu opens", -1L, tapped.poll(5, TimeUnit.SECONDS))
        }
        main { pager.turn(-1) }
        next()
        assertEquals("The quote begins in the part before", 1, highlighted("blue").size)
        assertTrue(highlighted("blue").single().startsWith("солнце"))
    }

    private fun highlighted(name: String): List<String> {
        val answer = LinkedBlockingQueue<String>()
        main { (pager.getChildAt(pager.childCount - 1) as WebView).evaluateJavascript("Array.from(CSS.highlights.get('$name')||[]).map(String)") { answer += it } }
        return JSONArray(answer.poll(20, TimeUnit.SECONDS)).let { list -> List(list.length()) { list.getString(it) } }
    }

    @Test fun slidingAlongTheLeftEdgeDoesNotTurnPages() {
        open(text(parts = 1, paragraphs = 60), 0)
        next()
        val slides = LinkedBlockingQueue<Float>()
        var lifted = 0
        main { pager.onEdgeSlide = { if (it == null) lifted++ else slides += it } }
        fun drag(fromX: Float, toX: Float, fromY: Float, toY: Float) {
            val start = SystemClock.uptimeMillis()
            for (i in 0..11) main {
                val part = minOf(i, 10) / 10f
                val action = if (i == 0) MotionEvent.ACTION_DOWN else if (i == 11) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
                val event = MotionEvent.obtain(start, start + i * 10, action, pager.width * (fromX + (toX - fromX) * part), pager.height * (fromY + (toY - fromY) * part), 0)
                pager.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        drag(0.05f, 0.08f, 0.8f, 0.3f)
        assertEquals(1, lifted)
        // The first movement only tells what is meant.
        assertEquals(0.45f, slides.last(), 0.06f)
        assertEquals(slides.sorted(), slides.toList())
        slides.clear()
        // In the middle nothing happens, and sideways the edge turns pages as before.
        drag(0.5f, 0.5f, 0.8f, 0.3f)
        assertEquals(null, shown.poll(500, TimeUnit.MILLISECONDS))
        main { pager.turn(1) }
        assertEquals(true, next().second)
        drag(0.05f, 0.7f, 0.5f, 0.5f)
        assertEquals(0, next().first.start)
        assertEquals(1, lifted)
        assertEquals(0, slides.size)
    }

    @Test fun aJumpShowsThePageWithTheChosenPlace() {
        val content = text(parts = 4, paragraphs = 40)
        open(content, 0)
        var page = next().first
        // Inside the part, into the next one, far away, back to the start and to the very end.
        for (offset in listOf(page.end + 700, content.parts[1].start + 900, content.parts[3].start + 5, 0, content.length - 1, content.parts[3].start - 1)) {
            main { pager.goTo(offset) }
            val (shown, turned) = next()
            assertEquals(false, turned)
            assertTrue("$offset is not on $shown", offset in shown.start until shown.end)
            assertAligned(shown)
            page = shown
        }
        // The neighbors belong to the new place.
        main { pager.turn(1) }
        assertEquals(page.end, next().first.start)
        main { pager.turn(-1) }
        assertEquals(page, next().first)
    }

    @Test fun aJumpWinsOverATurnThatIsStillRunning() {
        val content = text(parts = 2, paragraphs = 40)
        open(content, 0)
        next()
        main { pager.turn(1) }
        main { pager.goTo(content.parts[1].start - 300) }
        val (page, turned) = next()
        assertEquals(false, turned)
        assertTrue(content.parts[1].start - 300 in page.start until page.end)
        assertEquals(null, shown.poll(700, TimeUnit.MILLISECONDS))
    }

    @Test fun aNewLookKeepsThePlace() {
        val content = text(parts = 3, paragraphs = 40)
        val offset = content.parts[1].start + 2_345
        open(content, offset)
        val before = next().first
        for (settings in listOf(
            TextSettings(size = 30), TextSettings(TextFont.LITERATA, size = 14), TextSettings(TextFont.PT_SANS, margin = 64, lineHeight = 220),
            TextSettings(TextFont.PT_SERIF, justify = false, hyphens = false), TextSettings(paragraphGap = 100, indent = 0, thickness = 3, letterSpacing = 5), TextSettings(),
        )) {
            main { pager.restyle(style(settings)) }
            val (page, turned) = next()
            assertEquals(false, turned)
            assertTrue("$settings lost the place: $page", offset in page.start until page.end)
            main { assertEquals("The old page is still there", 0, pager.getChildAt(pager.childCount - 1).translationX.toInt()) }
        }
        // The same look again is the same page, so the place did not creep.
        main { pager.restyle(style(TextSettings(size = 25))) }
        next()
        main { pager.restyle(style()) }
        assertEquals(before, next().first)
        // The animation is not a part of the page: nothing is laid out again.
        main { pager.restyle(style(TextSettings(animation = false))) }
        assertEquals(null, shown.poll(700, TimeUnit.MILLISECONDS))
        main { pager.turn(1) }
        assertEquals(before.end, next().first.start)
    }

    @Test fun pagesAreCountedOnlyAfterASlowFontHasArrived() {
        val content = text(parts = 1, paragraphs = 40)
        style = style(TextSettings(TextFont.PT_SANS, size = 24))
        open(content, content.length / 2)
        val expected = next().first
        main { pager.release() }
        fontDelay = 700
        open(content, content.length / 2)
        assertEquals(expected, next().first)
        main { pager.release() }
        // With the fallback font the page would be a different one, so the comparison above means something.
        style = style(TextSettings(size = 24))
        open(content, content.length / 2)
        assertTrue(expected != next().first)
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

    @Test fun aFingerHeldOnAPictureOpensIt() {
        val picture = ByteArrayOutputStream().also { Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        open(text(parts = 1, paragraphs = 30, picture = true), 0, image = picture)
        next()
        val opened = LinkedBlockingQueue<String>()
        var taps = 0
        main {
            pager.onPicture = { opened += it }
            pager.onCenterTap = { taps++ }
            pager.onSelection = { selections += listOfNotNull(it) }
        }
        val answer = LinkedBlockingQueue<String>()
        main { (pager.getChildAt(pager.childCount - 1) as WebView).evaluateJavascript("(function(){var r=document.querySelector('img').getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2]})()") { answer += it } }
        val place = JSONArray(answer.poll(20, TimeUnit.SECONDS))
        val density = activity.resources.displayMetrics.density
        val (x, y) = List(2) { place.getDouble(it).toFloat() * density }
        hold(x, y).run {
            assertEquals("a picture & more.png", opened.poll(5, TimeUnit.SECONDS))
            // The finger is still there and moves a little before it goes.
            moveTo(x - pager.width / 3f, y)
            lift()
        }
        assertEquals("The page stays", null, shown.poll(700, TimeUnit.MILLISECONDS))
        assertEquals(0 to 0, taps to selections.size)
        Finger(x, y).lift()
        main { assertEquals("A tap is still for the menu", 1, taps) }
        val word = find("бричка")[1]
        hold(word.x, word.y).lift()
        assertEquals(word.range, settled()!!.range)
        assertEquals(0, opened.size)
    }

    /** A tall cover, a title page and chapters in one web page. */
    @Test fun aCoverHasAPageOfItsOwnAndSectionsBeginOnNewPages() {
        val picture = ByteArrayOutputStream().also { Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val out = ContentBuilder()
        out.image("cover")
        val starts = arrayListOf(0)
        repeat(3) { section ->
            out.startSection()
            starts += out.position
            repeat(1 + section * 12) {
                out.startBlock(ContentBuilder.Block.PARAGRAPH)
                out.text("Дорога тянулась по холмам, и бричка медленно катилась вдоль поля, пока солнце не опустилось за далёкую мельницу.")
            }
        }
        val content = out.build(emptyMap(), "ru")
        assertEquals(1, content.parts.size)
        open(content, 0, image = picture)
        val cover = next().first
        assertEquals(Page(0, 1), cover)
        val pages = turnAll(1, cover) { it.end == content.length }
        assertTrue("$pages do not begin at $starts", pages.map { it.start }.containsAll(starts))
        pages.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        // The title page is not confused with the cover when it is laid out again.
        main { pager.release() }
        open(content, 1, image = picture)
        assertEquals(pages[1], next().first)
    }

    /** The app may use the network since it can receive books, but a book must not be able to. */
    @Test fun aBookCannotReachTheNetwork() {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            val address = "http://127.0.0.1:${server.localPort}"
            val html = "<p data-o=\"0\">Text<img src=\"$address/a.png\"></p><style>@import url($address/b.css);p{background:url($address/c.png)}</style>" +
                "<iframe src=\"$address/d\"></iframe><script>fetch('$address/e')</script><link rel=\"stylesheet\" href=\"$address/f.css\"><meta http-equiv=\"refresh\" content=\"0;url=$address/g\">"
            open(BookContent(listOf(BookPart(html, 0, 4)), emptyList(), emptyMap(), emptyMap(), null), 0)
            next()
            server.soTimeout = 2_000
            assertThrows(SocketTimeoutException::class.java) { server.accept() }
        }
    }

    @Test fun aPartWithoutTextIsAFailureAndNotAPage() {
        open(BookContent(listOf(BookPart("<div class=\"gap\"></div>", 0, 100)), emptyList(), emptyMap(), emptyMap(), null), 0)
        assertNotNull(failures.poll(20, TimeUnit.SECONDS))
        assertEquals(0, shown.size)
    }

    private companion object {
        /** How often a screen with 60 pictures in a second tells where the finger is. */
        const val TOUCH_MS = 16L

        const val WORDS = "[].concat.apply([],[].map.call(document.querySelectorAll('[data-o]'),function(e){var out=[],at=-1,t=document.createTreeWalker(e,4),n,o=+e.dataset.o;" +
            "while(n=t.nextNode()){while((at=n.data.indexOf('WORD',at+1))>=0){var r=document.createRange();r.setStart(n,at);r.setEnd(n,at+4);r=r.getBoundingClientRect();" +
            "var q=document.createRange();q.setStart(n,at);q.setEnd(n,at+'WORD'.length);q=q.getClientRects();q.length==1&&r.left>=0&&r.right<=innerWidth&&out.push([o+at,r.left,r.top,q[0].right,r.bottom])}" +
            "o+=n.length}return out}))"

        const val LINKS = "[].map.call(document.querySelectorAll('a[data-t]'),function(e){var r=e.getClientRects()[0];return [e.dataset.t,r.left,r.top,r.width,r.height]})" +
            ".filter(function(r){return r[1]>=0&&r[1]<innerWidth})"

        /** Where the text begins in all paragraphs that cross the middle of the screen. */
        const val EDGES = "[].concat.apply([],[].map.call(document.querySelectorAll('[data-o]'),function(e){var p=parseFloat(getComputedStyle(e).paddingLeft);" +
            "return [].map.call(e.getClientRects(),function(r){return [r.left+p,r.right]})}))" +
            ".filter(function(r){return r[0]<innerWidth/2&&r[1]>innerWidth/2}).map(function(r){return r[0]}).join()"
    }
}
