package io.github.granuch.tomesmith.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.PdfBook
import io.github.granuch.tomesmith.book.pdf
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real pages on a real display, moved by real touches. */
@RunWith(AndroidJUnit4::class)
class PdfPagerViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val activity = instrumentation.startActivitySync(
        Intent(instrumentation.targetContext, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as ComponentActivity
    private val file = File.createTempFile("pdf-test", null, instrumentation.targetContext.cacheDir).apply { writeBytes(pdf(*Array(6) { 300 to 400 })) }
    private val book = PdfBook(file)
    private val shown = LinkedBlockingQueue<Pair<Int, Boolean>>()
    private val slides = LinkedBlockingQueue<Float>()
    private var centerTaps = 0
    private lateinit var pager: PdfPagerView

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

    private fun open(offset: Int = 0, look: PdfLook = PdfLook(Color.WHITE, Color.BLACK, true)) {
        main {
            pager = PdfPagerView(activity)
            pager.onPage = { page, turned ->
                assertEquals(page.start + 1, page.end)
                shown += page.start to turned
            }
            pager.onCenterTap = { centerTaps++ }
            pager.onEdgeSlide = { if (it != null) slides += it }
            activity.setContentView(pager)
            pager.open(book, look, offset)
        }
        assertEquals(offset to false, next())
        instrumentation.waitForIdleSync()
    }

    /** From and to are parts of the width and the height. */
    private fun touch(vararg way: Pair<Float, Float>, wait: Long = 12) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, at: Pair<Float, Float>) = main {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, pager.width * at.first, pager.height * at.second, 0)
            pager.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, way.first())
        way.toList().zipWithNext().forEach { (a, b) ->
            for (i in 1..6) {
                Thread.sleep(wait)
                send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * i / 6 to a.second + (b.second - a.second) * i / 6)
            }
        }
        send(MotionEvent.ACTION_UP, way.last())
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
        // A short way back and forth is no turn.
        touch(0.6f to 0.5f, 0.5f to 0.5f, 0.59f to 0.5f, wait = 30)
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
    private fun doubleTap() {
        touch(0.5f to 0.4f)
        Thread.sleep(80)
        touch(0.5f to 0.4f)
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
        open(look = PdfLook(paper, Color.rgb(180, 186, 196), true))
        redWidth()
        val picture = picture()
        val middle = picture.getPixel(picture.width / 2, picture.height / 2)
        for (channel in listOf(Color::red, Color::green, Color::blue)) assertEquals(channel(paper).toDouble(), channel(middle).toDouble(), 3.0)
    }

    @Test fun placesStayOnTheScreen() {
        val area = android.graphics.RectF(0f, 100f, 1000f, 1900f)
        val zoomed = PdfPlace(1f, 0f, 0f).zoomed(2f, 500f, 1000f)
        assertEquals("What is under the fingers stays there", 500f, 500f * zoomed.zoom + zoomed.x)
        val far = zoomed.copy(x = 5000f, y = -9000f).within(area, 1000, 2000)
        assertEquals(0f, far.apply(area).left)
        assertEquals(2000f, far.apply(area).bottom)
        assertEquals("A small page stands in the middle", 100f, PdfPlace(1f, 7f, -50f).within(area, 1000, 2000).apply(area).top)
    }
}
