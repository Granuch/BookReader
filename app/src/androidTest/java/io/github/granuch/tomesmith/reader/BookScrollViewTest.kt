package io.github.granuch.tomesmith.reader

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookContent
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.book.ContentBuilder
import io.github.granuch.tomesmith.settings.TextSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real engine on a real display. */
@RunWith(AndroidJUnit4::class)
class BookScrollViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val activity = instrumentation.startActivitySync(
        Intent(instrumentation.targetContext, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as ComponentActivity
    private val shown = LinkedBlockingQueue<Pair<Page, Boolean>>()
    private val read = LinkedBlockingQueue<Page>()
    private val numbers = LinkedBlockingQueue<PageNumber>()
    private var ends = 0
    private lateinit var view: BookScrollView

    @After fun close() = main {
        view.release()
        activity.finish()
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun next(): Page = requireNotNull(shown.poll(20, TimeUnit.SECONDS)) { "The text did not come to rest" }.first

    /** What is on the screen when nothing changes any more, also when a part was added at the bottom. */
    private fun last(): Page {
        var page = next()
        while (true) page = shown.poll(700, TimeUnit.MILLISECONDS)?.first ?: return page
    }

    /** Every sentence has a number, so a place can be told from its words. The second part is only a few lines high. */
    private val content: BookContent = ContentBuilder(mergeBelow = 0).run {
        for ((part, paragraphs) in listOf(14, 1, 14).withIndex()) {
            startSection()
            startBlock(ContentBuilder.Block.TITLE)
            text("Глава ${part + 1}")
            repeat(paragraphs) {
                startBlock(ContentBuilder.Block.PARAGRAPH)
                text("Предложение $part-$it: дорога тянулась по холмам, и бричка медленно катилась вдоль поля, пока солнце не опустилось за далёкую мельницу.")
            }
        }
        build(emptyMap(), "ru")
    }

    private fun style(size: Int = 19, animation: Boolean = false) = PageStyle("#000000", "#ffffff", "#0000ff", TextSettings(size = size, animation = animation, scroll = true))

    private fun open(offset: Int) = main {
        view = BookScrollView(activity)
        view.onRest = { page, moved -> shown += page to moved }
        view.onRead = { piece, _ -> read += piece }
        view.onNumber = { numbers += it }
        view.onEnd = { ends++ }
        activity.setContentView(FrameLayout(activity).apply { addView(view) })
        view.open(OpenBook("Test", content, BookImages({ null }, {}), BookFormat.FB2), style(), offset)
    }

    private fun text(page: Page) = runBlocking { BookText(content).text(page.start, page.end) }

    @Test fun theWholeBookPassesWithoutGapsInBothDirections() {
        open(0)
        val screens = arrayListOf(last())
        assertEquals(0, screens.first().start)
        while (screens.last().end < content.length) {
            main { view.turn(1) }
            screens += last()
            check(screens.size < 50) { "The end was never reached: $screens" }
        }
        assertEquals("Arriving is not going on", 0, ends)
        main { view.turn(1) }
        assertEquals(1, ends)
        screens.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", b.start in a.start + 1..a.end) }
        assertTrue("Two parts share a screen", content.parts.drop(1).any { part -> screens.any { it.start < part.start && it.end > part.start } })

        val pieces = generateSequence { read.poll() }.toList()
        assertEquals(0 to content.length, pieces.first().start to pieces.last().end)
        pieces.zipWithNext().forEach { (a, b) -> assertEquals("$pieces", a.end, b.start) }

        while (screens.last().start > 0) {
            main { view.turn(-1) }
            screens += last()
            check(screens.size < 100) { "The beginning was never reached: $screens" }
        }
    }

    /** In small steps, as when the text moves by itself. */
    @Test fun aTextThatFlowsPassesWithoutGapsAndStopsAtTheEnd() {
        open(0)
        last()
        assertTrue(view.canFlow)
        var steps = 0
        var going = true
        while (going) {
            main { going = view.flow(view.flowHeight / 40) }
            // The next part has to be laid out while the text moves.
            Thread.sleep(16)
            if (++steps % 20 == 0) main { view.tellPlace() }
            check(steps < 5_000) { "The end was never reached" }
        }
        main { view.tellPlace() }
        assertEquals(content.length, last().end)
        assertEquals("Arriving is not going on", 0, ends)
        val pieces = generateSequence { read.poll() }.toList()
        assertEquals(0 to content.length, pieces.first().start to pieces.last().end)
        pieces.zipWithNext().forEach { (a, b) -> assertEquals("$pieces", a.end, b.start) }
    }

    /** Found by a slow phone: the text had left the screen when its links were told, and the app crashed. */
    @Test fun anAnswerThatComesLateDoesNoHarm() {
        open(0)
        last()
        repeat(200) {
            main {
                view.tellPlace()
                // In the same moment, so that the pages can only answer when the text is somewhere else.
                view.flow(view.height * 0.7f)
            }
            Thread.sleep(40)
        }
        main { view.tellPlace() }
        assertEquals("The end was reached", content.length, last().end)
    }

    /** Found by a slow emulator: the place was not saved and the piece not counted when the next part came in this very moment. */
    @Test fun aMovementIsToldAlthoughAnotherPartComes() {
        open(content.parts[1].start - 1)
        val came = CountDownLatch(1)
        main {
            var before = 0
            view.post(object : Runnable {
                override fun run() {
                    val now = (0 until view.childCount).count { view.getChildAt(it).translationZ > 0 }
                    // Its own report is on the way now, and nobody asks again.
                    if (before in 1 until now) return came.countDown()
                    if (now > 0) {
                        if (before == 0) view.flow(-20f)
                        before = now
                        // Again and again, so that no answer can come before the next part.
                        view.tellPlace()
                    }
                    view.post(this)
                }
            })
        }
        assertTrue("The next part has come", came.await(20, TimeUnit.SECONDS))
        // The pages answer all the questions first, which takes a slow emulator some seconds.
        val reports = arrayListOf(requireNotNull(shown.poll(30, TimeUnit.SECONDS)) { "Nobody told anything" })
        while (reports.none { (_, moved) -> moved }) reports += shown.poll(5, TimeUnit.SECONDS) ?: break
        assertTrue("$reports", reports.any { (_, moved) -> moved })
    }

    @Test fun aFingerHoldsATextThatFlows() {
        open(0)
        val page = last()
        val down = MotionEvent.obtain(1, 1, MotionEvent.ACTION_DOWN, view.width / 2f, view.height / 2f, 0)
        main {
            view.dispatchTouchEvent(down)
            repeat(20) { assertTrue("It only waits", view.flow(50f)) }
            view.dispatchTouchEvent(MotionEvent.obtain(1, 2, MotionEvent.ACTION_CANCEL, view.width / 2f, view.height / 2f, 0))
            view.tellPlace()
        }
        assertEquals(page.start, last().start)
        main {
            view.flow(view.height / 2f)
            view.tellPlace()
        }
        assertTrue(last().start > page.start)
    }

    @Test fun everyTapIsOnePageMore() {
        open(0)
        var page = last()
        var number = generateSequence { requireNotNull(numbers.poll(20, TimeUnit.SECONDS)) { "The pages were not counted" } }.first { it.exact }
        assertEquals(1, number.page)
        while (page.end < content.length) {
            main { view.turn(1) }
            page = last()
            val now = generateSequence { numbers.poll() }.last()
            assertEquals(number.copy(page = number.page + 1), now)
            number = now
        }
        assertEquals(number.of, number.page)
    }

    @Test fun aPlaceStaysAtTheTopWithAnotherFont() {
        val wanted = runBlocking { BookText(content).find("Предложение 2-3") }.hits.single().start
        open(wanted)
        assertTrue(text(last()).startsWith("Предложение 2-3"))
        main { view.restyle(style(size = 27)) }
        assertTrue(text(last()).startsWith("Предложение 2-3"))
        main { view.goTo(content.parts[1].start) }
        assertTrue(text(last()).startsWith("Глава 2"))
        // Nothing can be scrolled past the end.
        main { view.goTo(content.length - 1) }
        val end = last()
        assertEquals(content.length, end.end)
        assertTrue("$end", end.end - end.start > 200)
    }

    private fun send(start: Long, action: Int, x: Float, y: Float, time: Long = SystemClock.uptimeMillis()) = main {
        val event = MotionEvent.obtain(start, time, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    @Test fun thePlaceIsReportedAfterTheTextHasGlided() {
        open(0)
        val first = last()
        main {
            view.restyle(style(animation = true))
            view.turn(1)
        }
        val (second, moved) = requireNotNull(shown.poll(5, TimeUnit.SECONDS)) { "Nobody noticed that the text has stopped" }
        assertTrue("$first $second", moved && second.start in first.start + 1..first.end)
        // A quick finger, and the text goes on without it. On a slow emulator its own times would be those of a slow finger.
        val start = SystemClock.uptimeMillis()
        val x = view.width / 2f
        send(start, MotionEvent.ACTION_DOWN, x, view.height * 0.7f)
        for (i in 1..5) {
            SystemClock.sleep(12)
            send(start, MotionEvent.ACTION_MOVE, x, view.height * (0.7f - 0.05f * i), start + i * 12)
        }
        send(start, MotionEvent.ACTION_UP, x, view.height * 0.45f, start + 6 * 12)
        val (third, movedOn) = requireNotNull(shown.poll(5, TimeUnit.SECONDS)) { "Nobody noticed that the text has stopped" }
        assertTrue("$second $third", movedOn && third.start > second.start)
    }

    @Test fun aPictureBelowAnotherPartIsOpened() {
        val picture = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(400, 400, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val pictured = ContentBuilder(mergeBelow = 0).run {
            startSection()
            startBlock(ContentBuilder.Block.PARAGRAPH)
            text("Дорога тянулась по холмам.")
            startSection()
            image("map.png")
            startBlock(ContentBuilder.Block.PARAGRAPH)
            text("Дорога тянулась по холмам. ".repeat(80))
            build(emptyMap(), "ru")
        }
        val opened = LinkedBlockingQueue<String>()
        main {
            view = BookScrollView(activity)
            view.onRest = { page, moved -> shown += page to moved }
            view.onPicture = { opened += it }
            activity.setContentView(FrameLayout(activity).apply { addView(view) })
            view.open(OpenBook("Test", pictured, BookImages({ picture }, {}), BookFormat.FB2), style(), 0)
        }
        // On a slow emulator the second part is laid out later than anybody waits for one that may not come.
        var page = last()
        while (page.end <= pictured.parts[1].start) page = next()
        val second = (0 until view.childCount).map { view.getChildAt(it) as WebView }.first { it.translationZ > 0 && it.translationY > 0 }
        val start = SystemClock.uptimeMillis()
        val (x, y) = view.width / 2f to second.translationY + 60 * activity.resources.displayMetrics.density
        send(start, MotionEvent.ACTION_DOWN, x, y)
        assertEquals("map.png", opened.poll(5, TimeUnit.SECONDS))
        send(start, MotionEvent.ACTION_UP, x, y)
    }

    @Test fun aFingerScrollsAndSelectsOnBothSidesOfAPartEnd() {
        open(content.parts[1].start)
        last()
        // Now the end of the first part is on the screen as well.
        var start = SystemClock.uptimeMillis()
        val (x, y) = view.width / 2f to view.height / 2f
        send(start, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..8) {
            SystemClock.sleep(16)
            send(start, MotionEvent.ACTION_MOVE, x, y + view.height * 0.04f * i)
        }
        // The finger rests, so the text does not go on by itself.
        SystemClock.sleep(200)
        send(start, MotionEvent.ACTION_MOVE, x, y + view.height * 0.32f)
        send(start, MotionEvent.ACTION_UP, x, y + view.height * 0.32f)
        val page = last()
        assertTrue("$page", page.start < content.parts[1].start && page.end > content.parts[2].start)

        val selections = LinkedBlockingQueue<Selection>()
        main { view.onSelection = { if (it?.settled == true) selections += it } }
        start = SystemClock.uptimeMillis()
        send(start, MotionEvent.ACTION_DOWN, view.width / 2f, view.height * 0.08f)
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 250L)
        for (i in 1..6) send(start, MotionEvent.ACTION_MOVE, view.width / 2f, view.height * (0.08f + 0.13f * i))
        send(start, MotionEvent.ACTION_UP, view.width / 2f, view.height * 0.86f)
        val range = requireNotNull(selections.poll(10, TimeUnit.SECONDS)) { "Nothing was selected" }.range
        assertTrue("$range in $page", range.start in page.start until content.parts[1].start && range.end in content.parts[2].start..page.end)
        val visible = (0 until view.childCount).map { view.getChildAt(it) as WebView }.filter { it.translationZ > 0 }
        assertEquals("All three parts are on the screen", 3, visible.size)
    }
}
