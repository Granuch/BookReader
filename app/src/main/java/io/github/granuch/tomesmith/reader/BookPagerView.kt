package io.github.granuch.tomesmith.reader

import android.content.Context
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import androidx.core.graphics.toColorInt
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Shows a book page by page. Every part of the book is a web page of its own whose columns are the
 * screens. The current part lies on top; its neighbors are prepared underneath, already drawn, so
 * that crossing into them looks the same as any other page turn.
 */
class BookPagerView(context: Context) : BookView(context) {
    /** Called when a page has come to rest. [turned] is false for the page shown after opening. */
    var onPage: (page: Page, turned: Boolean) -> Unit = { _, _ -> }

    /** The character that has to stay on the screen when the pages are laid out again. */
    private var anchor = 0

    private val parts = HashMap<Int, PartView>()

    /** The page with the old look, kept on top until the new one is ready, so that nothing flashes. */
    private var outgoing: PartView? = null
    private var index = 0

    /** How far the current page is moved to the side. */
    private var shift = 0f

    /** The turn that is complete when the page has arrived: forward (1), back (-1), or none when it only goes back to its place. */
    private var turning = 0
    private val motion = PageMotion(::show, ::rest)

    /** Turns that wait until the next part is ready: how many, and forward (above 0) or back. */
    private var pendingTurns = 0
    private var reports = 0

    private val flingSpeed = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var tracker: VelocityTracker? = null
    private var dragFrom = 0f

    /** Where the page was when the finger took it. It may have been on its way. */
    private var grabbed = 0f
    private var sliding = false
    private var slideFrom = 0f

    // Decided once for a drag: the page must not jump when the next part becomes ready in the middle of it.
    private var canGoBack = false
    private var canGoOn = false
    private var dragging = false

    override val isMoving get() = motion.isRunning
    override val isLoading get() = parts.values.any { it.pages == 0 }
    override val readyParts: List<PartWeb> get() = parts.values.filter { it.pages > 0 }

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
        if (before != null && style.looksLike(before)) return
        setBackgroundColor(style.background.toColorInt())
        rebuild(keepShown = true)
    }

    override fun turn(step: Int) {
        pauseCounter()
        arrive()
        when {
            pendingTurns * step < 0 -> pendingTurns += step
            canTurn(step) -> slideTo(step)
            isComing(step) -> pendingTurns += step
            step > 0 && isAtEnd -> onEnd()
        }
    }

    override val isAtEnd: Boolean
        get() = index == book?.content?.parts?.lastIndex && parts[index]?.let { it.pages > 0 && it.page == it.pages - 1 } == true

    override fun isComing(step: Int) = (parts[index]?.pages ?: 0) > 0 && parts[index + step]?.pages == 0

    /** Makes up for the turns that had to wait. Under a finger the page stays where it is. */
    private fun turnPending() {
        if (touching) return
        while (pendingTurns != 0) {
            val step = pendingTurns.sign
            arrive()
            if (!canTurn(step)) {
                if (!isComing(step)) pendingTurns = 0
                return
            }
            pendingTurns -= step
            slideTo(step)
        }
    }

    /** Shows the page with the character [offset]. The page that was there stays until the new one is ready. */
    override fun goTo(offset: Int) {
        finishAnimation()
        clearSelection()
        pendingTurns = 0
        anchor = offset
        // What is still on its way belongs to the page that is being left.
        reports++
        val part = parts[index]?.takeIf { it.pages > 0 && partWith(offset) == index } ?: return rebuild(keepShown = true)
        part.web.evaluateJavascript("pageOf($offset)") { result ->
            if (anchor != offset || parts[index] != part) return@evaluateJavascript
            val page = numbers(result, 1) ?: return@evaluateJavascript fail("The page of $offset was not found: $result")
            finishAnimation()
            part.page = page[0].toInt().coerceIn(0, part.pages - 1)
            show(0f)
            tellNumber(jumped = true)
            report(turned = false)
        }
    }

    override fun release() {
        motion.stop()
        clear()
        super.release()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Views must not be added in the middle of a layout pass.
        post { rebuild() }
    }

    private fun clear() {
        parts.values.forEach { it.destroy() }
        parts.clear()
        outgoing?.destroy()
        outgoing = null
    }

    override fun rebuild() = rebuild(keepShown = false)

    private fun rebuild(keepShown: Boolean) {
        if (book == null) return
        clearSelection()
        screenChanged()
        if (width == 0 || height == 0) return
        finishAnimation()
        prepareCount()
        // While one change is still being prepared, the page from before it stays.
        val shown = if (keepShown) outgoing ?: parts[index]?.takeIf { it.pages > 0 } else null
        if (shown != null) {
            if (shown == outgoing) outgoing = null else parts.remove(index)
        }
        clear()
        outgoing = shown
        pendingTurns = 0
        index = partWith(anchor)
        load(index)
    }

    private fun load(i: Int) {
        val content = book?.content ?: return
        if (i !in content.parts.indices || i in parts) return
        parts[i] = PartView(i).also {
            // Only the order of drawing is meant, not a shadow; see [show].
            it.web.outlineProvider = null
            it.load(pageHtml(content.parts[i], content.language, style!!))
        }
    }

    override val sizeScript get() = "$PAGE_SCRIPT pageWidth&&pages"

    override fun sizeOf(answer: Double) = answer.toInt()

    override fun numberNow(sizes: PartSizes) = parts[index]?.takeIf { it.pages > 0 }?.let { sizes.page(index, it.page, isAtEnd) }

    private fun onReady(part: PartView) {
        measured(part.index, part.pages)
        if (part.index == index) {
            outgoing?.destroy()
            outgoing = null
            show(0f)
            tellNumber(jumped = true)
            report(turned = false)
            loadNeighbors()
        } else {
            turnPending()
        }
    }

    private fun loadNeighbors() {
        (parts.keys - setOf(index - 1, index, index + 1)).forEach { parts.remove(it)?.destroy() }
        load(index + 1)
        load(index - 1)
    }

    private fun isInside(part: PartView, step: Int) = part.page + step in 0 until part.pages

    override fun canTurn(step: Int): Boolean {
        val part = parts[index] ?: return false
        return part.pages > 0 && (isInside(part, step) || (parts[index + step]?.pages ?: 0) > 0)
    }

    /** Draws the current page moved sideways by [dx], with the neighboring page next to it. */
    private fun show(dx: Float) {
        shift = dx
        val part = parts[index] ?: return
        val step = if (dx < 0) 1 else -1
        val inside = dx == 0f || isInside(part, step)
        part.web.translationX = if (inside) 0f else dx
        val from = part.left(part.page)
        part.web.scrollTo(if (inside && dx != 0f) from + ((part.left(part.page + step) - from) * abs(dx) / width).roundToInt() else from, 0)
        // Scrolling alone asks to be drawn with the next picture of the screen, so half of the steps of [motion] were never seen.
        part.web.invalidate()
        part.web.translationZ = 0f
        for ((i, other) in parts) if (i != index) {
            val comes = !inside && i == index + step
            other.web.translationX = if (comes) dx + step * width else 0f
            // The part on the other side is a neighbor as well, and nobody knows which of them lies higher.
            other.web.translationZ = if (comes) 1f else 0f
        }
    }

    /**
     * Lets the page slide from where it is, and as fast as it moves already, to the next one (1), the one before (-1)
     * or back to its place (0).
     */
    private fun slideTo(step: Int, speed: Float = motion.speed) {
        turning = step
        if (style?.settings?.animation == false || PageMotion.isUnwanted(context)) rest() else motion.start(shift, -step * width.toFloat(), speed, width)
    }

    /** The page has come to its place, or has to be there at once. */
    private fun rest() {
        motion.stop()
        shift = -turning * width.toFloat()
        arrive()
        show(0f)
        if (pendingTurns != 0) post { if (!isMoving) turnPending() }
    }

    /**
     * The page that is coming becomes the current one, although it may still be on its way. So the next turn begins
     * where the eye is, and quick taps never get lost.
     */
    private fun arrive() {
        val step = turning
        if (step == 0) return
        turning = 0
        commit(step)
        if (isMoving) slideTo(0)
    }

    override fun askLetters(answer: (PageLetters) -> Unit) {
        val part = parts[index]?.takeIf { it.pages > 0 } ?: return
        val number = reports
        part.web.evaluateJavascript("lettersOn(${part.page})") { result ->
            if (number == reports && book != null && parts[index] == part && result != "null") answer(PageLetters(PageLetters.runs(result)))
        }
    }

    /** Jumps to the end of a movement, because something else is going to be shown. */
    private fun finishAnimation() {
        if (isMoving) rest()
    }

    private fun commit(step: Int) {
        val part = parts[index] ?: return
        // Nothing moves on the screen. Whoever turns faster than the pages can follow misses a piece of the way.
        val moved = (shift + step * width).coerceIn(-width.toFloat(), width.toFloat())
        if (isInside(part, step)) {
            part.page += step
            show(moved)
        } else {
            index += step
            parts[index]?.web?.bringToFront()
            show(moved)
            loadNeighbors()
        }
        tellNumber(step)
        report(turned = true)
    }

    private fun report(turned: Boolean) {
        val part = parts[index] ?: return
        val number = ++reports
        screenChanged()
        val partEnd = book!!.content.parts[index].let { it.start + it.length }
        val last = part.page == part.pages - 1
        part.web.evaluateJavascript("firstOn(${part.page})+','+${if (last) "-1" else "firstOn(${part.page + 1})"}") { result ->
            if (number != reports || book == null) return@evaluateJavascript
            val numbers = numbers(result, 2) ?: return@evaluateJavascript fail("The page did not report its text: $result")
            val page = Page(numbers[0].toInt(), if (last) partEnd else numbers[1].toInt())
            if (turned) anchor = page.start
            // A tap on a quote should not have to wait.
            if (quotes.any { it.range.start < page.end && it.range.end > page.start }) withLetters { }
            onPage(page, turned)
        }
        part.web.evaluateJavascript("linksOn(${part.page})") { result ->
            if (number != reports || book == null) return@evaluateJavascript
            placeLinks(listOf(result to 0f))
        }
    }

    /** How far the finger went. The page follows it only a little when there is nothing to turn to yet. */
    private var fingerDrag = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The page glides on until the finger turns out to do something else with it.
                arrive()
                tracker = VelocityTracker.obtain()
                touchBegins(event)
            }
            MotionEvent.ACTION_MOVE -> if (!touchSelects(event)) {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    touchMoves()
                    dragging = abs(dx) > abs(dy)
                    dragFrom = event.x
                    sliding = !dragging && downX < width * EDGE
                    slideFrom = event.y
                    canGoBack = canTurn(-1)
                    canGoOn = canTurn(1)
                    grabbed = shift
                    if (dragging) motion.stop()
                }
                if (sliding) onEdgeSlide((slideFrom - event.y) / height)
                if (dragging) {
                    fingerDrag = event.x - dragFrom
                    val drag = (grabbed + fingerDrag).coerceIn(-width.toFloat(), width.toFloat())
                    show(if (follows(drag)) drag else drag / GIVE)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> touchIsNotHeld()
            // The other finger takes over from where it is.
            MotionEvent.ACTION_POINTER_UP -> if (event.actionIndex == 0 && !selecting) {
                val shift = event.getX(1) - event.x
                downX += shift
                dragFrom += shift
                downY += event.getY(1) - event.y
                slideFrom += event.getY(1) - event.y
            }
            MotionEvent.ACTION_UP -> {
                tracker?.addMovement(event)
                if (!touchEnds()) {
                    if (dragging) release(fingerDrag, tracker?.run { computeCurrentVelocity(1000); xVelocity } ?: 0f) else if (!moved) tap(event)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                touchEnds()
                if (dragging) release(0f, 0f)
            }
        }
        tracker?.addMovement(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (sliding) onEdgeSlide(null)
            sliding = false
            tracker?.recycle()
            tracker = null
            // The part may have become ready while the finger was down.
            if (pendingTurns != 0 && !isMoving) turnPending()
        }
        return true
    }

    /** Whether the page goes with the finger. The first and the last one only give way a little. */
    private fun follows(drag: Float) = if (drag < 0) canGoOn else canGoBack

    /** Turns the page after a quick movement or when it was pulled far enough, else puts it back. */
    private fun release(drag: Float, speed: Float) {
        val step = when {
            drag < 0 && (speed < -flingSpeed || drag < -width * 0.35f && speed < flingSpeed) -> 1
            drag > 0 && (speed > flingSpeed || drag > width * 0.35f && speed > -flingSpeed) -> -1
            else -> 0
        }
        val turns = step != 0 && pendingTurns * step >= 0 && canTurn(step)
        // The page goes back first, and turns as soon as the next part is there.
        if (step != 0 && !turns && (pendingTurns != 0 || isComing(step))) pendingTurns += step
        dragging = false
        fingerDrag = 0f
        slideTo(if (turns) step else 0, if (follows(shift)) speed else speed / GIVE)
        if (step > 0 && !turns && isAtEnd) onEnd()
    }

    private inner class PartView(index: Int) : PartWeb(index) {
        /** 0 until the part is laid out. */
        var pages = 0
        var page = 0

        /** In pixels of the screen, but not a whole number; see [PAGE_SCRIPT]. */
        private var pageWidth = 0.0

        /** Where [page] begins. Rounded once for every page, so the error never adds up. */
        fun left(page: Int): Int = (page * pageWidth).roundToInt()

        override fun measure() {
            web.evaluateJavascript("$PAGE_SCRIPT pageWidth+','+pages+','+pageOf($anchor)+','+devicePixelRatio") { result ->
                if (destroyed) return@evaluateJavascript
                val numbers = numbers(result, 4) ?: return@evaluateJavascript fail("Part $index was not laid out: $result")
                pageWidth = numbers[0] * numbers[3]
                val count = numbers[1].toInt()
                page = when {
                    index < this@BookPagerView.index -> count - 1
                    index > this@BookPagerView.index -> 0
                    else -> numbers[2].toInt().coerceIn(0, count - 1)
                }
                markNew(this)
                place(count, attempts = 10)
            }
        }

        /** Scrolls to the first shown page. The engine may need a moment before it can go that far. */
        private fun place(count: Int, attempts: Int) {
            web.scrollTo(left(page), 0)
            whenDrawn {
                web.evaluateJavascript("scrollX*devicePixelRatio") { result ->
                    if (destroyed) return@evaluateJavascript
                    val reached = abs((result.toDoubleOrNull() ?: 0.0) - left(page)) < 1.5
                    if (!reached && attempts > 0) return@evaluateJavascript place(count, attempts - 1)
                    if (!reached) Log.e(TAG, "Page $page of part $index is shifted: $result instead of ${left(page)}")
                    pages = count
                    onReady(this)
                }
            }
        }
    }

    private companion object {
        const val TAG = "BookPagerView"

        /** The part of the width on the left where sliding up and down has a meaning of its own. */
        const val EDGE = 0.15f

        /** How much less than the finger a page moves when there is no other one behind it. */
        const val GIVE = 6
    }
}
