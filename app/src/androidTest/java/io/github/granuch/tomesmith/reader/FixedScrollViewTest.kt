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
import io.github.granuch.tomesmith.book.newPdf
import io.github.granuch.tomesmith.book.textPdf
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real pages in one long strip, moved by real touches. Every page has a red square in its corner. */
@RunWith(AndroidJUnit4::class)
class FixedScrollViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val activity = instrumentation.startActivitySync(
        Intent(instrumentation.targetContext, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as ComponentActivity
    private val file = File.createTempFile("pdf-test", null, instrumentation.targetContext.cacheDir)
    private lateinit var book: PdfBook
    private lateinit var view: FixedScrollView
    private val shown = ArrayList<Pair<Int, Boolean>>()
    private var selected: Selection? = null
    private var ends = 0

    @After fun close() {
        main {
            if (::view.isInitialized) view.release()
            activity.finish()
        }
        // A test that this Android cannot run ends before it opens anything.
        if (::book.isInitialized) book.close()
        file.delete()
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun open(content: ByteArray, offset: Int = 0) {
        file.writeBytes(content)
        book = PdfBook(file)
        main {
            view = FixedScrollView(activity)
            view.onPage = { page, turned -> shown += page.start to turned }
            view.onSelection = { selected = it }
            view.onEnd = { ends++ }
            activity.setContentView(view)
            view.open(book, PagesLook(Color.WHITE, Color.BLACK, true), offset)
        }
        rest()
    }

    private fun rest() {
        Thread.sleep(700)
        instrumentation.waitForIdleSync()
    }

    /** From and to are parts of the width and the height. The movements have the times of a real finger, however slow the emulator is. */
    private fun touch(from: Pair<Float, Float>, to: Pair<Float, Float> = from, hold: Long = 0) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, at: Pair<Float, Float>, time: Long = SystemClock.uptimeMillis()) = main {
            MotionEvent.obtain(start, time, action, view.width * at.first, view.height * at.second, 0).let { view.dispatchTouchEvent(it); it.recycle() }
        }
        send(MotionEvent.ACTION_DOWN, from)
        Thread.sleep(hold)
        if (from != to) {
            for (i in 1..10) {
                Thread.sleep(16)
                send(MotionEvent.ACTION_MOVE, from.first + (to.first - from.first) * i / 10 to from.second + (to.second - from.second) * i / 10, start + hold + i * 16)
            }
            send(MotionEvent.ACTION_UP, to, start + hold + 11 * 16)
        } else {
            send(MotionEvent.ACTION_UP, to)
        }
        rest()
    }

    /** How far below the upper edge every red square begins. */
    private fun squares(): List<Int> {
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        main { view.draw(Canvas(picture)) }
        val red = (0 until picture.height).map { y -> picture.getPixel(10, y).let { Color.red(it) > Color.green(it) + 60 } }
        return red.indices.filter { red[it] && (it == 0 || !red[it - 1]) }
    }

    /** The same as soon as all pages on the screen are drawn. */
    private fun settledSquares(): List<Int> {
        var last = squares()
        repeat(20) {
            Thread.sleep(200)
            val now = squares()
            if (now == last) return now
            last = now
        }
        return last
    }

    @Test fun pagesThatFlowAreReportedOneByOneUntilTheEnd() {
        open(pdf(*Array(8) { 300 to 200 }))
        assertTrue(view.canFlow)
        assertEquals("One page", view.width * 2 / 3f, view.flowHeight, 3f)
        var going = true
        var steps = 0
        while (going) {
            main {
                going = view.flow(view.flowHeight / 30)
                if (++steps % 10 == 0) view.tellPlace()
            }
            Thread.sleep(8)
            check(steps < 2_000) { "The end was never reached" }
        }
        main { view.tellPlace() }
        rest()
        val pages = shown.filter { it.second }.map { it.first }
        assertEquals("Forward only", pages.sorted().distinct(), pages)
        assertEquals(7, pages.last())
        assertEquals("Arriving is not going on", 0, ends)
    }

    @Test fun pagesFollowEachOther() {
        open(pdf(*Array(8) { 300 to 200 }))
        repeat(20) { if (squares().size < 4) Thread.sleep(200) }
        val squares = settledSquares()
        val room = view.height - squares.last()
        assertEquals("From the upper edge", 0, squares.first())
        val page = view.width * 2 / 3
        assertTrue("As wide as the screen, and with a small gap: $squares", squares[1] in page..page + view.width / 10)
        assertTrue("Nobody has touched it yet, and no page is left empty: $squares in ${view.height}", room <= page + view.width / 10)
        assertEquals(0 to false, shown.last())
        // One screen on, and the same way back.
        touch(0.9f to 0.5f)
        assertTrue("$shown", shown.last().let { (at, turned) -> at > 0 && turned })
        touch(0.1f to 0.5f)
        assertEquals(squares, settledSquares())
        // Nothing comes above the first page or below the last one.
        touch(0.5f to 0.3f, 0.5f to 0.8f)
        assertEquals(squares, squares())
        main { view.goTo(7) }
        rest()
        assertEquals(7 to false, shown.last())
        val end = squares()
        touch(0.5f to 0.8f, 0.5f to 0.75f)
        assertEquals(end, squares())
        assertEquals(0, ends)
        touch(0.5f to 0.8f, 0.5f to 0.4f)
        touch(0.9f to 0.5f)
        assertEquals("By a finger and by a tap", 2, ends)
    }

    @Test fun wordsAreSelectedOnTheirPage() {
        assumeTrue("This Android cannot tell the letters", newPdf)
        open(textPdf(listOf("First page"), listOf("Second one")))
        // The book ends with its second page of 300 x 400, so that page lies at the lower edge.
        main { view.goTo(1) }
        rest()
        val scale = view.width / 300f
        touch(0.1f to (view.height - (400 - 46) * scale) / view.height, hold = 900)
        assertEquals("Second" to 1, selected?.let { it.words to it.page })
    }
}
