package io.github.granuch.tomesmith.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.ComicBook
import io.github.granuch.tomesmith.book.FixedPages
import io.github.granuch.tomesmith.book.PageLink
import io.github.granuch.tomesmith.book.PdfBook
import io.github.granuch.tomesmith.book.comic
import io.github.granuch.tomesmith.book.linkedPdf
import io.github.granuch.tomesmith.book.newPdf
import io.github.granuch.tomesmith.book.page
import io.github.granuch.tomesmith.book.pdf
import io.github.granuch.tomesmith.book.textPdf
import io.github.granuch.tomesmith.data.QuoteColor
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real pages on a real display, moved by real touches. */
@RunWith(AndroidJUnit4::class)
class FixedPagerViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val activity = instrumentation.startActivitySync(
        Intent(instrumentation.targetContext, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as ComponentActivity
    private val file = File.createTempFile("pdf-test", null, instrumentation.targetContext.cacheDir).apply { writeBytes(pdf(*Array(6) { 300 to 400 })) }
    private var book: FixedPages = PdfBook(file)
    private val shown = LinkedBlockingQueue<Pair<Int, Boolean>>()
    private val slides = LinkedBlockingQueue<Float>()
    private var centerTaps = 0
    private val selections = LinkedBlockingQueue<Selection>()
    private val tappedQuotes = LinkedBlockingQueue<Long>()
    private val noWords = LinkedBlockingQueue<Unit>()
    private var selected: Selection? = null
    private var ends = 0
    private lateinit var pager: FixedPagerView

    @After fun close() {
        main {
            if (::pager.isInitialized) pager.release()
            activity.finish()
        }
        book.close()
        file.delete()
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun next() = requireNotNull(shown.poll(5, TimeUnit.SECONDS)) { "No page was shown" }

    private fun nothing() = assertEquals(null, shown.poll(500, TimeUnit.MILLISECONDS))

    private fun open(offset: Int = 0, look: PagesLook = PagesLook(Color.WHITE, Color.BLACK, true), sideways: Boolean = false, memory: PagesMemory = PagesMemory()) {
        main {
            pager = FixedPagerView(activity)
            pager.onPage = { page, turned ->
                assertEquals(page.start + 1, page.end)
                shown += page.start to turned
            }
            pager.onCenterTap = { centerTaps++ }
            pager.onEnd = { ends++ }
            pager.onSelection = {
                selected = it
                if (it?.settled == true) selections += it
            }
            pager.onQuote = { tappedQuotes += it }
            pager.onNoWords = { noWords += Unit }
            pager.onEdgeSlide = { if (it != null) slides += it }
            // A part of the screen has the shape of a phone held sideways.
            if (sideways) activity.setContentView(FrameLayout(activity).apply { addView(pager, FrameLayout.LayoutParams(800, 400)) }) else activity.setContentView(pager)
            pager.open(book, look, offset, memory)
        }
        assertEquals(offset to false, next())
        instrumentation.waitForIdleSync()
    }

    /**
     * From and to are parts of the width and the height. The movements have the times of a real finger, however slowly the
     * emulator takes them, or Android sees a finger that rests before it is lifted.
     */
    private fun touch(vararg way: Pair<Float, Float>, wait: Long = 12) {
        val start = SystemClock.uptimeMillis()
        var time = start
        fun send(action: Int, at: Pair<Float, Float>, time: Long) = main {
            val event = MotionEvent.obtain(start, time, action, pager.width * at.first, pager.height * at.second, 0)
            pager.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, way.first(), start)
        way.toList().zipWithNext().forEach { (a, b) ->
            for (i in 1..6) {
                Thread.sleep(wait)
                time += wait
                send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * i / 6 to a.second + (b.second - a.second) * i / 6, time)
            }
        }
        send(MotionEvent.ACTION_UP, way.last(), if (way.size > 1) time + wait else SystemClock.uptimeMillis())
    }

    /**
     * A tap that takes nearly as long as one may. On a slow emulator it can take longer, and then Android is right to call
     * it a long press. Such a try says nothing about the app, so everything is done once more, beginning with [prepare].
     */
    private fun slowTap(at: Pair<Float, Float>, prepare: () -> Unit) {
        repeat(10) {
            prepare()
            val start = SystemClock.uptimeMillis()
            fun send(action: Int) = main { MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, pager.width * at.first, pager.height * at.second, 0).let { pager.dispatchTouchEvent(it); it.recycle() } }
            send(MotionEvent.ACTION_DOWN)
            Thread.sleep((start + 290 - SystemClock.uptimeMillis()).coerceAtLeast(0))
            send(MotionEvent.ACTION_UP)
            if (SystemClock.uptimeMillis() - start < ViewConfiguration.getLongPressTimeout()) return
            Thread.sleep(1_000)
            main { pager.clearSelection() }
            shown.clear()
        }
        error("This emulator is too slow for a tap")
    }

    private fun picture(): Bitmap {
        val picture = Bitmap.createBitmap(pager.width, pager.height, Bitmap.Config.ARGB_8888)
        main { pager.draw(Canvas(picture)) }
        return picture
    }

    /** Waits until the page has been drawn, and returns how wide its red square is. */
    private fun redWidth(): Int {
        var last = -1
        repeat(40) {
            val picture = picture()
            val y = (0 until picture.height).maxBy { y -> if (isRed(picture.getPixel(picture.width / 20, y))) 1 else 0 } + 5
            val width = (0 until picture.width).count { x -> isRed(picture.getPixel(x, y.coerceAtMost(picture.height - 1))) }
            if (width > 0 && width == last) return width
            last = width
            Thread.sleep(50)
        }
        error("The page never came to rest")
    }

    private fun isRed(color: Int) = Color.red(color) > Color.green(color) + 60 && Color.red(color) > Color.blue(color) + 60

    @Test fun tapsAndSwipesTurnPages() {
        open()
        touch(0.9f to 0.5f)
        assertEquals(1 to true, next())
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        assertEquals(2 to true, next())
        touch(0.2f to 0.5f, 0.8f to 0.5f)
        assertEquals(1 to true, next())
        touch(0.1f to 0.5f)
        assertEquals(0 to true, next())
        // In front of the first page there is nothing.
        touch(0.1f to 0.5f)
        touch(0.2f to 0.5f, 0.8f to 0.5f)
        nothing()
        assertEquals(0, ends)
        // Behind the last one is the end of the book, by a tap and by a swipe, quick or slow.
        main { pager.goTo(book.pageCount - 1) }
        next()
        touch(0.9f to 0.5f)
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        touch(0.9f to 0.5f, 0.3f to 0.5f, 0.3f to 0.5f, wait = 60)
        main { assertEquals(3, ends) }
        main { pager.goTo(0) }
        next()
        // A short way back and forth is no turn.
        touch(0.6f to 0.5f, 0.5f to 0.5f, 0.59f to 0.5f, wait = 30)
        nothing()
    }

    /** The page is there at once, but nobody has gone on from it yet. */
    @Test fun arrivingAtTheLastPageWithoutSlidingIsNotTheEnd() {
        open(book.pageCount - 2, PagesLook(Color.WHITE, Color.BLACK, false))
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        assertEquals(book.pageCount - 1 to true, next())
        main { assertEquals(0, ends) }
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        main { assertEquals(1, ends) }
        nothing()
    }

    @Test fun aSwipeRightAfterATapIsNoDoubleTap() {
        open()
        touch(0.85f to 0.5f)
        assertEquals(1, next().first)
        Thread.sleep(60)
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        assertEquals(2, next().first)
        nothing()
        // Two quick taps are two turns.
        touch(0.85f to 0.5f)
        Thread.sleep(60)
        touch(0.85f to 0.5f)
        assertEquals(listOf(3, 4), List(2) { next().first })
        nothing()
        val whole = redWidth()
        touch(0.5f to 0.5f)
        Thread.sleep(60)
        touch(0.5f to 0.5f, 0.1f to 0.5f)
        assertEquals(5, next().first)
        assertEquals("The page is not enlarged", whole, redWidth())
    }

    @Test fun quickTurnsAreNotLost() {
        open()
        main { repeat(9) { pager.turn(1) } }
        assertEquals(listOf(1, 2, 3, 4, 5), List(5) { next().first })
        nothing()
        main { pager.goTo(2) }
        assertEquals(2 to false, next())
        repeat(2) { touch(0.1f to 0.5f) }
        assertEquals(listOf(1, 0), List(2) { next().first })
    }

    @Test fun anEnlargedPageMovesBeforeItTurns() {
        open()
        val whole = redWidth()
        doubleTap()
        val enlarged = redWidthAfter(whole)
        // Enlarged 2.2 times around the middle, so its left part is outside of the screen now.
        assertEquals(whole * 2.2 - pager.width * 0.5 * 1.2, enlarged.toDouble(), 6.0)
        // The page is wider than the screen now, so a finger moves it first.
        touch(0.8f to 0.5f, 0.3f to 0.5f)
        nothing()
        repeat(4) { touch(0.8f to 0.5f, 0.3f to 0.5f); Thread.sleep(80) }
        assertEquals(1 to true, next())
        assertEquals("Not a menu", 0, centerTaps)
    }

    /** Android takes two taps for one when less than 40 ms are between them. */
    private fun doubleTap() = doubleTapAt(0.5f to 0.4f)

    private fun doubleTapAt(spot: Pair<Float, Float>) {
        touch(spot)
        Thread.sleep(80)
        touch(spot)
    }

    /** The page reacts with the next picture. */
    private fun redWidthAfter(before: Int): Int {
        repeat(20) { redWidth().let { if (it != before) return it } }
        return before
    }

    @Test fun oneTapInTheMiddleOpensTheMenu() {
        open()
        touch(0.5f to 0.5f)
        Thread.sleep(600)
        assertEquals(1, centerTaps)
        nothing()
    }

    @Test fun slidingAlongTheLeftEdgeSetsTheBrightness() {
        open()
        touch(0.05f to 0.7f, 0.05f to 0.3f)
        assertTrue(slides.last() in 0.2f..0.45f)
        nothing()
    }

    @Test fun onDarkPaperRedStaysRed() {
        val paper = Color.rgb(20, 22, 28)
        open(look = PagesLook(paper, Color.rgb(180, 186, 196), true))
        redWidth()
        val picture = picture()
        val middle = picture.getPixel(picture.width / 2, picture.height / 2)
        for (channel in listOf(Color::red, Color::green, Color::blue)) assertEquals(channel(paper).toDouble(), channel(middle).toDouble(), 3.0)
    }

    @Test fun inAMangaTheNextPageIsOnTheLeft() {
        open(look = PagesLook(Color.WHITE, Color.BLACK, true, rightToLeft = true))
        touch(0.1f to 0.5f)
        assertEquals(1 to true, next())
        touch(0.2f to 0.5f, 0.8f to 0.5f)
        assertEquals(2 to true, next())
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        assertEquals(1 to true, next())
        touch(0.9f to 0.5f)
        assertEquals(0 to true, next())
        touch(0.9f to 0.5f)
        touch(0.8f to 0.5f, 0.2f to 0.5f)
        nothing()
        main {
            pager.restyle(PagesLook(Color.WHITE, Color.BLACK, true))
            pager.goTo(2)
        }
        next()
        touch(0.9f to 0.5f)
        assertEquals("The user has changed the direction", 3 to true, next())
    }

    private fun openComic(vararg pages: ByteArray, look: PagesLook, sideways: Boolean = false) {
        if (::pager.isInitialized) main { pager.release() }
        book.close()
        file.writeBytes(comic(*Array(pages.size) { "$it.png" to pages[it] }))
        book = ComicBook(file)
        open(look = look, sideways = sideways)
    }

    /** Waits until [expected] is drawn at this part of the view. */
    private fun awaitColor(message: String, expected: Int, x: Float, y: Float) {
        var color = 0
        repeat(60) {
            color = picture().let { it.getPixel((it.width * x).toInt(), (it.height * y).toInt()) }
            if (listOf(Color::red, Color::green, Color::blue).all { abs(it(color) - it(expected)) <= 6 }) return
            Thread.sleep(50)
        }
        error("$message: ${Integer.toHexString(color)} instead of ${Integer.toHexString(expected)}")
    }

    private val dark = PagesLook(Color.rgb(20, 22, 28), Color.rgb(180, 186, 196), true)

    @Test fun aComicKeepsItsColorsOnDarkPaper() {
        val cream = Color.rgb(250, 240, 220)
        openComic(page(300, 300, cream), look = dark)
        awaitColor("The paper of the comic", cream, 0.3f, 0.45f)
        awaitColor("Around it", dark.paper, 0.3f, 0.05f)
        doubleTap()
        // The sharp picture of the enlarged page as well.
        Thread.sleep(500)
        awaitColor("Enlarged", cream, 0.4f, 0.4f)
        awaitColor("Enlarged, the lower half", Color.GREEN, 0.9f, 0.6f)
    }

    @Test fun theNextPageComesFromItsSide() {
        for (rightToLeft in listOf(false, true)) {
            openComic(page(300, 300, Color.RED), page(300, 300, Color.BLUE), page(300, 300, Color.YELLOW), look = PagesLook(Color.WHITE, Color.BLACK, true, rightToLeft))
            main { pager.goTo(1) }
            next()
            awaitColor("The middle page", Color.BLUE, 0.3f, 0.45f)
            val (left, right) = if (rightToLeft) Color.YELLOW to Color.RED else Color.RED to Color.YELLOW
            drag(0.2f, 0.9f)
            awaitColor("From the left, right to left: $rightToLeft", left, 0.05f, 0.45f)
            drag(0.95f, 0.2f)
            // The first tenth of every page is black.
            awaitColor("From the right, right to left: $rightToLeft", right, 0.6f, 0.45f)
        }
    }

    /** Pulls the page and does not let go. Before that, the page glides back from the last time. */
    private fun drag(from: Float, to: Float) {
        fun send(action: Int, x: Float) = MotionEvent.obtain(1, 2, action, pager.width * x, pager.height * 0.7f, 0).let { pager.dispatchTouchEvent(it); it.recycle() }
        main { send(MotionEvent.ACTION_CANCEL, from) }
        Thread.sleep(600)
        main {
            send(MotionEvent.ACTION_DOWN, from)
            send(MotionEvent.ACTION_MOVE, from + (to - from) / 10)
            send(MotionEvent.ACTION_MOVE, to)
        }
    }

    @Test fun aFingerCatchesAPageThatIsStillMoving() {
        open()
        repeat(3) { touch(0.8f to 0.5f, 0.3f to 0.5f, wait = 8) }
        assertEquals(listOf(1, 2, 3), List(3) { next().first })
        nothing()
        // On its way to the next page it is pulled back.
        main { pager.turn(1) }
        Thread.sleep(100)
        touch(0.3f to 0.5f, 0.8f to 0.5f)
        assertEquals(listOf(4, 3), List(2) { next().first })
        nothing()
    }

    @Test fun aDamagedPageDoesNotStopTheNextOne() {
        openComic("no picture".toByteArray(), page(300, 300, Color.RED), look = dark)
        main { pager.brokenPage = "Broken" }
        Thread.sleep(300)
        val picture = picture()
        val written = (0 until picture.width).any { x -> (picture.height / 2 - 60 until picture.height / 2).any { y -> picture.getPixel(x, y) != dark.paper } }
        assertTrue("The user is told", written)
        touch(0.9f to 0.5f)
        assertEquals(1 to true, next())
        awaitColor("The next page", Color.RED, 0.3f, 0.45f)
    }

    @Test fun sidewaysAComicIsShownWhole() {
        openComic(page(300, 400, Color.RED), look = PagesLook(Color.WHITE, Color.BLACK, true), sideways = true)
        // 300 wide in the middle of 800, so its black frame begins at 250.
        awaitColor("The frame of the page", Color.BLACK, 0.33f, 0.98f)
        awaitColor("Beside the page", Color.WHITE, 0.2f, 0.5f)
    }

    @Test fun aTapShowsTheRestOfThePageFirst() {
        // 300 x 400 on 800 x 400: the page is 800 wide and nearly 1067 high.
        open(sideways = true)
        Thread.sleep(400)
        val top = redWidth()
        assertEquals("The width of the page fills the screen", 800 / 3.0, top.toDouble(), 3.0)
        fun reds() = picture().let { picture -> (0 until picture.height).count { y -> isRed(picture.getPixel(20, y)) } }
        assertEquals("The square is 267 high", 267.0, reds().toDouble(), 3.0)
        repeat(2) {
            touch(0.9f to 0.5f)
            Thread.sleep(500)
        }
        nothing()
        assertEquals("The lower part has no square", 0, reds())
        touch(0.9f to 0.5f)
        assertEquals("Now the page was seen", 1 to true, next())
        Thread.sleep(400)
        assertEquals("The next one begins at its top", 267.0, reds().toDouble(), 3.0)
        touch(0.1f to 0.5f)
        assertEquals(0 to true, next())
        Thread.sleep(400)
        assertEquals("Back means the end of the page before", 0, reds())
        // Quick taps are not lost on the way.
        main { repeat(3) { pager.turn(-1) } }
        Thread.sleep(700)
        assertEquals(267.0, reds().toDouble(), 3.0)
        main { repeat(3) { pager.turn(1) } }
        assertEquals(1 to true, next())
    }

    @Test fun theMarginsAreCutOff() {
        val lines = List(12) { "Some words of a line" }
        openText(lines, lines, listOf("The end"))
        fun inkFrom(): Int = picture().let { picture -> (0 until picture.width).first { x -> (0 until picture.height).any { y -> Color.red(picture.getPixel(x, y)) < 100 } } }
        val whole = inkFrom()
        val cut = PagesLook(Color.WHITE, Color.BLACK, true, accent = accent, crop = true)
        main { pager.restyle(cut) }
        Thread.sleep(800)
        val left = inkFrom()
        assertTrue("The text begins further left: $whole, $left", left < whole / 2)
        // The finger still meets the words. The first line stands at the top now.
        val first = book.letters(0).first()!!
        assertEquals(20f, first.left, 2f)
        var at = 0
        picture().let { picture -> at = (0 until picture.height).first { y -> (0 until picture.width).any { x -> Color.red(picture.getPixel(x, y)) < 100 } } }
        hold((left + 12f) / pager.width to (at + 12f) / pager.height)
        assertEquals("Some", selection().words)
        main { pager.goTo(2) }
        next()
        Thread.sleep(500)
        assertEquals("A short page looks like the others", left.toDouble(), inkFrom().toDouble(), 6.0)
    }

    @Test fun theArrangementComesBack() {
        val memory = PagesMemory()
        open(memory = memory)
        val whole = redWidth()
        doubleTap()
        val enlarged = redWidthAfter(whole)
        Thread.sleep(400)
        main { pager.release() }
        open(memory = memory)
        assertEquals("After opening the book again", enlarged.toDouble(), redWidth().toDouble(), 4.0)
        main { pager.goTo(3) }
        next()
        assertEquals("After a jump", enlarged.toDouble(), redWidth().toDouble(), 4.0)
        doubleTap()
        assertEquals("Another double tap shows the whole page", whole.toDouble(), redWidthAfter(enlarged).toDouble(), 4.0)
    }

    private val accent = Color.rgb(30, 72, 180)

    @Test fun aTapOnALinkFollowsItInsteadOfTurning() {
        book.close()
        file.writeBytes(linkedPdf())
        book = PdfBook(file)
        val followed = LinkedBlockingQueue<PageLink>()
        open()
        main { pager.onLink = { followed += it } }
        Thread.sleep(300)
        touch(spot(250f, 50f))
        assertEquals("At the side, where a tap turns", 1, followed.poll(5, TimeUnit.SECONDS)?.page)
        if (newPdf) {
            touch(spot(150f, 90f))
            assertEquals("In the middle, where a tap opens the menu", "https://example.org/book", followed.poll(5, TimeUnit.SECONDS)?.address)
            nothing()
            assertEquals(0, centerTaps)
        }
        touch(spot(290f, 200f))
        assertEquals(1 to true, next())
    }

    /** The page stands still when the tap is complete, but it was moving when the finger came. */
    @Test fun aTapOnAMovingPageFollowsNoLink() {
        book.close()
        file.writeBytes(linkedPdf())
        book = PdfBook(file)
        val followed = LinkedBlockingQueue<PageLink>()
        open(1)
        main { pager.onLink = { followed += it } }
        Thread.sleep(300)
        main { pager.turn(-1) }
        Thread.sleep(150)
        touch(spot(150f, 90f))
        assertEquals(0 to true, next())
        assertEquals("In the middle", null, followed.poll(1, TimeUnit.SECONDS))
        assertEquals(1, centerTaps)
        slowTap(spot(250f, 50f)) {
            main { pager.goTo(1) }
            assertEquals(1 to false, next())
            main { pager.turn(-1) }
            Thread.sleep(150)
        }
        assertEquals("At the side", listOf(0, 1), List(2) { next().first })
        assertEquals(null, followed.poll())
    }

    /** Opens a PDF with [pages] of text and waits for it to be drawn. */
    private fun openText(vararg pages: List<String>, paper: Int = Color.WHITE, ink: Int = Color.BLACK) {
        assumeTrue("This Android cannot tell the letters", newPdf)
        book.close()
        file.writeBytes(textPdf(*pages))
        book = PdfBook(file)
        open(look = PagesLook(paper, ink, true, accent = accent))
        Thread.sleep(300)
    }

    /** A point of the page of 300 x 400 as a part of the view, while the page is not enlarged. */
    private fun spot(x: Float, y: Float): Pair<Float, Float> {
        val scale = minOf(pager.width / 300f, pager.height / 400f)
        return ((pager.width - 300 * scale) / 2 + x * scale) / pager.width to ((pager.height - 400 * scale) / 2 + y * scale) / pager.height
    }

    private fun hold(at: Pair<Float, Float>, vararg way: Pair<Float, Float>, wait: Long = 900) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, at: Pair<Float, Float>) = main { MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, pager.width * at.first, pager.height * at.second, 0).let { pager.dispatchTouchEvent(it); it.recycle() } }
        send(MotionEvent.ACTION_DOWN, at)
        Thread.sleep(wait)
        for (next in way) for (i in 1..5) {
            Thread.sleep(12)
            send(MotionEvent.ACTION_MOVE, next)
        }
        send(MotionEvent.ACTION_UP, way.lastOrNull() ?: at)
    }

    private fun selection() = requireNotNull(selections.poll(5, TimeUnit.SECONDS)) { "Nothing was selected" }

    /** How much of the accent lies on the paper at a point of the page: 0 without a mark. */
    private fun mark(x: Float, y: Float): Int = spot(x, y).let { (a, b) -> picture().let { it.getPixel((it.width * a).toInt(), (it.height * b).toInt()) } }.let { Color.blue(it) - Color.red(it) }

    @Test fun wordsAreSelectedOnThePage() {
        openText(listOf("Hello, дорога и поле.", "The next line"), listOf("Second page"))
        // On the Russian word for "road".
        hold(spot(80f, 46f))
        val word = selection()
        assertEquals(listOf("дорога", 0, true), listOf(word.words, word.page, word.settled))
        assertEquals("Above the middle, so the bar comes below", false, word.below)
        nothing()
        assertEquals("No menu", 0, centerTaps)

        // Its right end is pulled to the last word of the next line. The end hangs below the line.
        val end = right("дорога")
        hold(spot(end, 55f), spot(100f, 75f), wait = 50)
        assertEquals("дорога и поле. The next line", selection().words)
        // A tap takes it away and does nothing else.
        touch(0.9f to 0.9f)
        nothing()
        assertEquals(null, selected)
        touch(0.9f to 0.9f)
        assertEquals(1 to true, next())
        hold(spot(30f, 46f))
        assertEquals("Second" to 1, selection().let { it.words to it.page })
        touch(0.1f to 0.9f)
        nothing()
        // Another page takes the selection along.
        hold(spot(30f, 46f))
        selection()
        touch(0.2f to 0.6f, 0.8f to 0.6f)
        assertEquals(0 to true, next())
        assertEquals(null, selected)
    }

    /** Where the ink of [word] on the first page ends. */
    private fun right(word: String): Float {
        val letters = book.letters(0)
        val at = letters.joinToString("") { it?.text ?: " " }.indexOf(word)
        return letters[at + word.length - 1]!!.right
    }

    @Test fun quotesAreMarkedWhereTheWordsAre() {
        for ((paper, ink) in listOf(Color.WHITE to Color.BLACK, Color.rgb(20, 22, 28) to Color.rgb(180, 186, 196))) {
            openText(listOf("Hello, дорога и поле.", "The next line"), listOf("Another page"), paper = paper, ink = ink)
            val letters = book.letters(0).joinToString("") { it?.text ?: " " }
            val at = letters.indexOf("дорога")
            // Between "Hello," and the word there is only paper, and so is the space behind it.
            val behind = right("дорога") + 0.5f
            main {
                pager.markQuotes(
                    listOf(
                        PageMark(5, 0, TextRange(at, at + 8), "дорога и", noted = false),
                        // Another version of Android has counted the letters differently.
                        PageMark(6, 0, TextRange(0, 3), "next", noted = true),
                        PageMark(7, 0, TextRange(0, 3), "words that are gone", noted = false),
                        PageMark(8, 1, TextRange(0, 7), "Another", noted = false),
                    ),
                )
            }
            repeat(40) { if (mark(behind + 1, 46f) < 15) Thread.sleep(50) }
            val bare = mark(200f, 200f)
            assertTrue("The words are marked", mark(behind + 1, 46f) > bare + 15)
            assertEquals("Nothing else is", bare, mark(right("Hello,") + 1.5f, 40f))
            assertEquals("The words that are gone would be here", bare, mark(24.5f, 39f))

            touch(spot(120f, 46f).let { 0.5f to it.second })
            // In the middle of the view lies the empty part of the line or the menu; the words are at the left.
            Thread.sleep(500)
            tappedQuotes.clear()
            touch(spot(95f, 46f))
            assertEquals("The tap has met the quote", 5L, tappedQuotes.poll(2, TimeUnit.SECONDS))
            main { pager.release() }
        }
    }

    /** The part of the view that is marked, in pixels. */
    private fun marked(): Rect {
        val picture = picture()
        val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        val found = Rect(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
        pixels.forEachIndexed { i, color ->
            if (Color.blue(color) - Color.red(color) > 15) {
                found.left = minOf(found.left, i % picture.width)
                found.right = maxOf(found.right, i % picture.width)
                found.top = minOf(found.top, i / picture.width)
                found.bottom = maxOf(found.bottom, i / picture.width)
            }
        }
        return found
    }

    @Test fun everyColorOfAQuoteIsSeen() {
        openText(listOf("", "one two three four"))
        val at = book.letters(0).joinToString("") { it?.text ?: " " }.indexOf("two")
        fun shown(color: QuoteColor?): Triple<Int, Int, Int> {
            main { pager.markQuotes(listOfNotNull(color?.let { PageMark(5, 0, TextRange(at, at + 3), "two", noted = false, it) })) }
            Thread.sleep(300)
            // Of all colors around the word, the paper behind the letters is the most frequent one that is not white.
            val picture = picture()
            val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
            val most = pixels.filter { maxOf(Color.red(it), Color.green(it), Color.blue(it)) - minOf(Color.red(it), Color.green(it), Color.blue(it)) > 8 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: Color.WHITE
            return Triple(Color.red(most), Color.green(most), Color.blue(most))
        }
        assertEquals(Triple(255, 255, 255), shown(null))
        shown(QuoteColor.BLUE).let { (red, green, blue) -> assertTrue("$red $green $blue", blue > green && green > red) }
        shown(QuoteColor.YELLOW).let { (red, green, blue) -> assertTrue("$red $green $blue", red >= green && green > blue + 40) }
        shown(QuoteColor.GREEN).let { (red, green, blue) -> assertTrue("$red $green $blue", green > red + 15 && green > blue + 8) }
        shown(QuoteColor.RED).let { (red, green, blue) -> assertTrue("$red $green $blue", red > green + 15 && red > blue + 15) }
    }

    @Test fun marksStayOnTheWordsOfAnEnlargedAndMovedPage() {
        openText(List(9) { "" } + "one two three four five six")
        val at = book.letters(0).joinToString("") { it?.text ?: " " }.indexOf("four")
        main { pager.markQuotes(listOf(PageMark(5, 0, TextRange(at, at + 4), "four", noted = false))) }
        repeat(40) { if (marked().right < 0) Thread.sleep(50) }
        val whole = marked()
        doubleTapAt(0.5f to 0.5f)
        Thread.sleep(600)
        val large = marked()
        fun grown(from: Int, middle: Int) = middle + (from - middle) * 2.2
        assertEquals("From $whole to $large", grown(whole.left, pager.width / 2), large.left.toDouble(), 4.0)
        assertEquals("From $whole to $large", grown(whole.bottom, pager.height / 2), large.bottom.toDouble(), 4.0)

        touch(0.5f to 0.6f, 0.4f to 0.7f)
        Thread.sleep(800)
        val moved = marked()
        assertTrue("From $large to $moved", moved.left < large.left - 50 && moved.top > large.top + 100)
        hold(moved.exactCenterX() / pager.width to moved.exactCenterY() / pager.height)
        assertEquals("The finger meets the same word", "four", selection().words)
        // The page can be moved further without losing the selection.
        touch(0.5f to 0.3f, 0.5f to 0.4f)
        assertEquals("four", selected?.words)
        nothing()
    }

    @Test fun aTapThatClosesAMenuDoesNothingElse() {
        open()
        var open = true
        main { pager.onTap = { open.also { open = false } } }
        touch(0.95f to 0.5f)
        nothing()
        assertEquals("At the side", false to 0, open to centerTaps)
        open = true
        touch(0.5f to 0.5f)
        Thread.sleep(600)
        assertEquals("In the middle, and the menu does not come back", false to 0, open to centerTaps)
        touch(0.95f to 0.5f)
        assertEquals("The next one turns", 1 to true, next())
    }

    @Test fun aFoundPlaceIsMarkedAndBroughtIntoTheScreen() {
        openText(listOf("first tree") + List(14) { "" } + "second tree", listOf("Another tree"))
        main { pager.markFound("TREE", null) }
        repeat(40) { if (marked().right < 0) Thread.sleep(50) }
        val both = marked()
        assertTrue("Both places: $both", both.height() > pager.height / 4)
        // Enlarged at the top, so that the second place is below the screen.
        doubleTapAt(0.5f to 0.15f)
        Thread.sleep(600)
        main { pager.markFound("tree", 0 to 1) }
        Thread.sleep(600)
        val place = marked()
        // It stands near the end of the page, which never leaves the lower edge of the screen.
        assertTrue("All of it is on the screen: $place", place.top > 0 && place.bottom < pager.height - 1 && place.height() > 10)
        nothing()
        main {
            pager.goTo(1)
            pager.markFound("tree", 1 to 0)
        }
        next()
        repeat(40) { if (marked().right < 0) Thread.sleep(50) }
        assertTrue(marked().right > 0)
        main { pager.markFound("", null) }
        assertEquals("The marks go with the search", -1, marked().right)
    }

    @Test fun aPageWithoutWordsSaysSo() {
        open()
        hold(0.5f to 0.5f)
        assertTrue("The user is told", noWords.poll(2, TimeUnit.SECONDS) != null)
        assertEquals(null, selected)
        assertEquals(0, centerTaps)
        nothing()
        touch(0.9f to 0.5f)
        assertEquals("Everything else works", 1 to true, next())
        // Far away from the only words there is nothing to select either.
        openText(listOf("Words"))
        hold(spot(150f, 350f))
        assertTrue(noWords.poll(2, TimeUnit.SECONDS) != null)
    }

    @Test fun placesStayOnTheScreen() {
        val area = android.graphics.RectF(0f, 100f, 1000f, 1900f)
        val zoomed = PagePlace(1f, 0f, 0f).zoomed(2f, 500f, 1000f)
        assertEquals("What is under the fingers stays there", 500f, 500f * zoomed.zoom + zoomed.x)
        val far = zoomed.copy(x = 5000f, y = -9000f).within(area, 1000, 2000)
        assertEquals(0f, far.apply(area).left)
        assertEquals(2000f, far.apply(area).bottom)
        assertEquals("A small page stands in the middle", 100f, PagePlace(1f, 7f, -50f).within(area, 1000, 2000).apply(area).top)
    }
}
