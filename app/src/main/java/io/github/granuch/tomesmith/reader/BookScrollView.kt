package io.github.granuch.tomesmith.reader

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.core.graphics.toColorInt
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Shows a book as one long strip. Every part is a web page as high as the screen that scrolls inside; at its
 * end it moves up, and the next part follows right below it.
 */
class BookScrollView(context: Context) : BookView(context) {
    /** Called when the text has come to rest, with what is on the screen. [moved] is false after opening and after a jump. */
    var onRest: (shown: Page, moved: Boolean) -> Unit = { _, _ -> }

    /** Called when the reading has reached another piece of the text; see [ReadingWindow]. */
    var onRead: (piece: Page, moved: Boolean) -> Unit = { _, _ -> }

    /** The character that has to stay at the top when the text is laid out again. */
    private var anchor = 0
    private val parts = TreeMap<Int, PartView>()

    /** What was on the screen before a change of the look; it stays until the new text is ready. */
    private var outgoing = emptyList<PartView>()

    /** The part at the top of the screen, and how much of it is above the screen. */
    private var index = 0
    private var hidden = 0f

    private val window = ReadingWindow()
    private var reports = 0

    /**
     * The text was moved, but the pages have not answered yet where it is now. When another part comes in this very
     * moment, its report takes the place of that one and has to tell about the movement too.
     */
    private var untold = false
    private val scroller = OverScroller(context)
    private var scrolled = 0
    private var tracker: VelocityTracker? = null
    private var lastY = 0f
    private var dragging = false
    private var sliding = false
    private var slideFrom = 0f

    /** The finger has only stopped the text. */
    private var stopped = false

    /**
     * The text moves by itself. The scroller cannot be asked: it is finished already while its last step is
     * being drawn, and then nobody would notice that the text has come to rest.
     */
    private var gliding = false

    override val isMoving get() = gliding
    override val isLoading get() = parts.values.any { it.height == 0 }
    override val readyParts: List<PartWeb> get() = parts.values.filter { it.height > 0 }

    override fun open(book: OpenBook, style: PageStyle, offset: Int) {
        this.book = book
        this.style = style
        anchor = offset
        setBackgroundColor(style.background.toColorInt())
        rebuild()
    }

    override fun restyle(style: PageStyle) {
        if (style == this.style) return
        val before = this.style
        this.style = style
        // The way of moving is not a part of the look.
        if (before != null && style.looksLike(before)) return
        setBackgroundColor(style.background.toColorInt())
        rebuild(keepShown = true)
    }

    override fun goTo(offset: Int) {
        stopGliding()
        clearSelection()
        anchor = offset
        reports++
        untold = false
        // Until the next parts are there, it could be seen below the text.
        stopCounter()
        val part = parts[partWith(offset)]?.takeIf { it.height > 0 } ?: return rebuild(keepShown = true)
        part.placeOf(offset) { y ->
            if (anchor != offset || parts[part.index] != part) return@placeOf
            index = part.index
            hidden = y
            arrange()
            rest(moved = false)
        }
    }

    override fun release() {
        stopGliding()
        clear()
        super.release()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The parts reach over the edges while they move.
        clipBounds = Rect(0, 0, w, h)
        // Views must not be added in the middle of a layout pass.
        post { rebuild() }
    }

    private fun clear() {
        parts.values.forEach { it.destroy() }
        parts.clear()
        outgoing.forEach { it.destroy() }
        outgoing = emptyList()
    }

    override fun rebuild() = rebuild(keepShown = false)

    private fun rebuild(keepShown: Boolean) {
        if (book == null) return
        stopGliding()
        clearSelection()
        reports++
        untold = false
        screenChanged()
        if (width == 0 || height == 0) return
        prepareCount()
        val shown = if (!keepShown) emptyList() else outgoing.ifEmpty { parts.values.filter { it.height > 0 } }
        parts.values.filter { it !in shown }.forEach { it.destroy() }
        parts.clear()
        outgoing.filter { it !in shown }.forEach { it.destroy() }
        outgoing = shown
        shown.forEach { it.web.translationZ += ON_TOP }
        index = partWith(anchor)
        hidden = 0f
        load(index)
    }

    private fun load(i: Int) {
        val content = book?.content ?: return
        if (i !in content.parts.indices || i in parts) return
        parts[i] = PartView(i).also {
            // Only the order of drawing is meant, not a shadow.
            it.web.outlineProvider = null
            it.load(pageHtml(content.parts[i], content.language, style!!))
        }
    }

    override val sizeScript get() = "$SCROLL_SCRIPT partHeight"

    override fun sizeOf(answer: Double) = ceil(answer * density).toInt()

    override fun numberNow(sizes: PartSizes) = parts[index]?.takeIf { it.height > 0 }?.let { sizes.screen(index, hidden, height, screenStep(), isAtEnd) }

    private fun onReady(part: PartView) {
        if (part.index == index) {
            hidden = part.anchorPlace
            outgoing.forEach { it.destroy() }
            outgoing = emptyList()
        }
        arrange()
        measured(part.index, part.height)
        // It is what was asked for, or it fills the empty space at the bottom.
        if (!isMoving && onScreen().any { it.first == part }) rest(moved = false)
    }

    /** How much text there is below the screen; negative when it ends above the lower edge. */
    private fun below(): Float {
        var end = -hidden - height
        var i = index
        while (true) {
            val part = parts[i]?.takeIf { it.height > 0 } ?: return end
            end += part.height
            if (end > height) return end
            i++
        }
    }

    private fun above(): Float {
        var start = hidden
        var i = index - 1
        while (start < height) start += parts[i--]?.height?.takeIf { it > 0 } ?: return start
        return start
    }

    /** Whether the last known part below is the end of the book, and not only of what is laid out. */
    private fun endIsKnown(): Boolean {
        var i = index
        while (parts[i]?.let { it.height > 0 } == true) i++
        return i > (book?.content?.parts?.lastIndex ?: -1)
    }

    override fun canTurn(step: Int) = if (step > 0) below() > 1 else above() > 1

    override fun isComing(step: Int) = if (step > 0) !endIsKnown() else index > 0 && parts[index - 1]?.height == 0

    override val canFlow get() = true

    override val flowHeight get() = height.toFloat()

    override fun flow(distance: Float): Boolean {
        if (touching || gliding || book == null) return true
        if (isAtEnd) return false
        pauseCounter()
        move(distance)
        return true
    }

    override fun tellPlace() {
        if (!touching && !gliding && book != null) rest(moved = true)
    }

    /** Moves the text up by [distance], as far as there is text. Returns how far it went. */
    private fun move(distance: Float): Float {
        val real = distance.coerceIn(-above(), below().coerceAtLeast(0f))
        hidden += real
        arrange()
        return real
    }

    private fun arrange() {
        // Never past the end, for example after a jump to the last line.
        if (endIsKnown()) below().let { if (it < 0) hidden = maxOf(hidden + it, -above() + hidden) }
        while (hidden < 0 && (parts[index - 1]?.height ?: 0) > 0) hidden += parts[--index]!!.height
        while (hidden >= (parts[index]?.height ?: return) && (parts[index + 1]?.height ?: 0) > 0) hidden -= parts[index++]!!.height
        hidden = hidden.coerceAtLeast(0f)
        var top = -hidden
        for (part in parts.tailMap(index).values) {
            if (part.height == 0) break
            part.put(top)
            top += part.height
        }
        parts.headMap(index).values.forEach { it.put(null) }
        // Enough for a quick finger, but not the whole book.
        var last = index
        var end = parts[index]!!.height - hidden
        while (end < 2 * height && (parts[last + 1]?.height ?: 0) > 0) end += parts[++last]!!.height
        parts.keys.filter { it < index - 1 || it > last + 1 }.forEach { parts.remove(it)?.destroy() }
        load(last + 1)
        load(index - 1)
        invalidate()
    }

    override val isAtEnd: Boolean get() = endIsKnown() && below() < 1

    override fun turn(step: Int) {
        if (style == null) return
        pauseCounter()
        if (step > 0 && !gliding && isAtEnd) return onEnd()
        glide(step * screenStep().toFloat())
    }

    /** How far a tap moves the text. Two lines stay, so that the eye finds the place again. A whole number, because the pages are counted by it. */
    private fun screenStep(): Int {
        val settings = style!!.settings
        val lines = 2 * settings.size * settings.lineHeight / 100f * density
        return (height - lines).coerceAtLeast(height / 2f).roundToInt()
    }

    private fun glide(distance: Float) {
        if (style?.settings?.animation == false) {
            move(distance)
            return rest(moved = true)
        }
        scrolled = 0
        scroller.startScroll(0, 0, 0, distance.roundToInt(), GLIDE_MS)
        startGliding()
    }

    private fun startGliding() {
        gliding = true
        postInvalidateOnAnimation()
    }

    private fun stopGliding() {
        gliding = false
        scroller.forceFinished(true)
    }

    override fun computeScroll() {
        if (!gliding) return
        val going = scroller.computeScrollOffset()
        val wanted = scroller.currY - scrolled
        scrolled = scroller.currY
        val went = move(wanted.toFloat())
        if (going && abs(went - wanted) < 1) return postInvalidateOnAnimation()
        stopGliding()
        rest(moved = true)
    }

    /** What the pieces of the parts on the screen are called: the part, and which part of it is shown, in CSS pixels. */
    private fun onScreen(): List<Triple<PartView, Float, Float>> {
        val shown = ArrayList<Triple<PartView, Float, Float>>()
        var top = -hidden
        for (part in parts.tailMap(index).values) {
            if (part.height == 0 || top >= height) break
            shown += Triple(part, maxOf(0f, -top) / density, minOf(part.height.toFloat(), height - top) / density)
            top += part.height
        }
        return shown
    }

    /** Where a part begins on the screen. One that has answered late may be above it by now. */
    private fun topOf(part: PartView): Float =
        if (part.index >= index) parts.subMap(index, part.index).values.sumOf { it.height } - hidden
        else -parts.subMap(part.index, index).values.sumOf { it.height } - hidden

    /** Asks every part on the screen, and answers once with everything, unless the text has moved on meanwhile. */
    private fun ask(script: (PartView, Float, Float) -> String, answer: (List<Pair<PartView, String>>) -> Unit) {
        val shown = onScreen()
        val number = reports
        val results = arrayOfNulls<String>(shown.size)
        shown.forEachIndexed { i, (part, from, to) ->
            part.web.evaluateJavascript(script(part, from, to)) { result ->
                if (number != reports || book == null) return@evaluateJavascript
                results[i] = result
                if (results.all { it != null }) answer(shown.mapIndexed { k, (asked, _, _) -> asked to results[k]!! })
            }
        }
    }

    private fun rest(moved: Boolean) {
        reports++
        if (moved) untold = true
        val moves = untold
        screenChanged()
        tellNumber(jumped = true)
        ask({ part, from, to -> "shown($from,$to,${(height / 2f - topOf(part)) / density})" }) { answers ->
            val numbers = answers.map { (part, result) -> numbers(result, 3) ?: return@ask fail("Part ${part.index} did not report its text: $result") }
            untold = false
            val length = book!!.content.length
            val page = Page(numbers.first()[0].toInt(), if (endIsKnown() && below() < 1) length else numbers.last()[1].toInt())
            // A picture higher than the screen has neither a beginning nor an end on it.
            val shown = if (page.end > page.start) page else Page(page.start, minOf(page.start + 1, length))
            val middle = numbers.lastOrNull { it[2] >= 0 }?.get(2)?.toInt() ?: shown.start
            if (moves) anchor = shown.start
            if (quotes.any { it.range.start < shown.end && it.range.end > shown.start }) withLetters { }
            onRest(shown, moves)
            window.shown(shown, middle, length, jumped = !moves)?.let { onRead(it, moves) }
        }
        ask({ _, from, to -> "linksBetween($from,$to)" }) { answers -> placeLinks(answers.map { (part, result) -> result to topOf(part) }) }
    }

    override fun askLetters(answer: (PageLetters) -> Unit) = ask({ _, from, to -> "lettersBetween($from,$to)" }) { answers ->
        answer(PageLetters(answers.flatMap { (part, result) -> if (result == "null") emptyList() else PageLetters.runs(result, part.index * BLOCKS, topOf(part)) }))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopped = isMoving
                if (stopped) {
                    stopGliding()
                    rest(moved = true)
                }
                tracker = VelocityTracker.obtain()
                dragging = false
                // Whoever scrolls to the end has only arrived. Pulling once more means going on.
                beganAtEnd = isAtEnd
                touchBegins(event)
            }
            MotionEvent.ACTION_MOVE -> if (!touchSelects(event)) {
                if (!moved && abs(event.y - downY) + abs(event.x - downX) > touchSlop) {
                    touchMoves()
                    sliding = downX < width * EDGE
                    dragging = !sliding
                    lastY = event.y
                    slideFrom = event.y
                }
                if (sliding) onEdgeSlide((slideFrom - event.y) / height)
                if (dragging) move(lastY - event.y)
                lastY = event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> touchIsNotHeld()
            // The other finger takes over from where it is.
            MotionEvent.ACTION_POINTER_UP -> if (event.actionIndex == 0 && !selecting) {
                slideFrom += event.getY(1) - event.y
                lastY = event.getY(1)
            }
            MotionEvent.ACTION_UP -> {
                tracker?.addMovement(event)
                if (!touchEnds()) {
                    if (dragging && beganAtEnd && downY - event.y > height * PULL) onEnd()
                    if (dragging) letGo(tracker?.run { computeCurrentVelocity(1000, maximumSpeed); yVelocity } ?: 0f) else if (!moved && !stopped) tap(event)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                touchEnds()
                if (dragging) rest(moved = true)
            }
        }
        tracker?.addMovement(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (sliding) onEdgeSlide(null)
            sliding = false
            dragging = false
            tracker?.recycle()
            tracker = null
        }
        return true
    }

    private var beganAtEnd = false
    private val minimumSpeed = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maximumSpeed = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()

    private fun letGo(speed: Float) {
        if (abs(speed) < minimumSpeed) return rest(moved = true)
        scrolled = 0
        scroller.fling(0, 0, 0, -speed.roundToInt(), 0, 0, Int.MIN_VALUE, Int.MAX_VALUE)
        startGliding()
    }

    private inner class PartView(index: Int) : PartWeb(index) {
        /** In pixels of the screen; 0 until the part is laid out. */
        var height = 0

        /** How far below the beginning of the part the anchor is. */
        var anchorPlace = 0f

        override fun measure() {
            web.evaluateJavascript("$SCROLL_SCRIPT partHeight+','+placeOf($anchor)") { result ->
                if (destroyed) return@evaluateJavascript
                val numbers = numbers(result, 2) ?: return@evaluateJavascript fail("Part $index was not laid out: $result")
                height = sizeOf(numbers[0])
                anchorPlace = (numbers[1] * density).toFloat()
                // A short part must not hide the next one with its empty rest.
                web.clipBounds = Rect(0, 0, web.width, minOf(height, web.height))
                markNew(this)
                if (index == this@BookScrollView.index) web.scrollTo(0, anchorPlace.roundToInt())
                whenDrawn { onReady(this) }
            }
        }

        fun placeOf(offset: Int, answer: (Float) -> Unit) = web.evaluateJavascript("placeOf($offset)") { result ->
            if (!destroyed) numbers(result, 1)?.let { answer((it[0] * density).toFloat()) } ?: fail("The place of $offset was not found: $result")
        }

        /** Moves the part so that it begins at [top] on the screen. Null hides it below the others, where it stays drawn. */
        fun put(top: Float?) {
            val screen = this@BookScrollView.height
            val visible = top != null && top < screen && top + height > 0
            web.translationZ = if (visible) 1f else 0f
            if (top == null || !visible) {
                // Ready for the direction from which it will come.
                web.scrollTo(0, if (top == null) (height - screen).coerceAtLeast(0) else 0)
                web.translationY = 0f
                return
            }
            val inside = (-top).coerceIn(0f, (height - screen).coerceAtLeast(0).toFloat()).roundToInt()
            web.scrollTo(0, inside)
            web.translationY = top + inside
        }
    }

    private companion object {
        const val GLIDE_MS = 260
        const val EDGE = 0.15f

        /** How far the end of the book has to be pulled, as a part of the height. */
        const val PULL = 0.12f
        const val ON_TOP = 10f

        /** More paragraphs than any part has. */
        const val BLOCKS = 1_000_000
    }
}
