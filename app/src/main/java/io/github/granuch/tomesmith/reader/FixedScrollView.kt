package io.github.granuch.tomesmith.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.OverScroller
import kotlin.math.abs

/**
 * Shows a PDF as one long strip, page below page, each as wide as the screen. Everything is counted from the page
 * at the upper edge of the screen; the others follow from it.
 */
class FixedScrollView(context: Context) : FixedView(context) {
    /** The page at the upper edge, and where it stands. */
    private var index = 0
    private var place = PagePlace(1f, 0f, 0f)

    /** The page that was reported last, and whether the user has moved the pages since. */
    private var reported = 0
    private var moved = false

    /** Whether [view] is where the pages have to go. It stays so until the user moves them, because their sizes are not known yet. */
    private var arriving = true

    private val scroller = OverScroller(context)

    /** How far the pages have followed the scroller, which begins at 0 every time. */
    private var scrolledX = 0
    private var scrolledY = 0

    /** Where the scroller is going to end when nobody may stop it on the way. */
    private var glide: Int? = null

    /** Whoever scrolls to the end has only arrived. Pulling once more means going on. */
    private var beganAtEnd = false
    private var pulled = 0f

    private val gap = GAP * density
    private val line = Paint()

    override val reading get() = reported

    override fun wanted(): List<Int> {
        val shown = shown().map { it.first }
        return (listOf(reported).filter { it in shown || arriving } + shown + (shown.last() + 1) + (shown.first() - 1)).distinct().filter { it in 0 until count }
    }

    private val count get() = book?.pageCount ?: 0

    override fun shown(): List<Pair<Int, PagePlace>> {
        val pages = arrayListOf(index to place)
        while (true) {
            val (i, last) = pages.last()
            if (i + 1 >= count || bottom(i, last) + gap >= height) return pages
            pages += i + 1 to below(i, last)
        }
    }

    private fun top(i: Int, place: PagePlace) = place.apply(area(i)).top

    private fun bottom(i: Int, place: PagePlace) = place.apply(area(i)).bottom

    /** As wide as the screen. */
    override fun usualZoom(area: RectF) = if (area.width() > 0) (width / area.width()).coerceAtLeast(1f) else 1f

    /** The place of the page [j], enlarged as much as the page [i] at [place] and moved as far to the side. Its height is still open. */
    private fun beside(i: Int, place: PagePlace, j: Int): PagePlace {
        val shown = place.apply(area(i))
        val area = area(j)
        val zoom = usualZoom(area) * place.zoom / usualZoom(area(i))
        val left = if (shown.width() > 0) -shown.left / shown.width() else 0f
        return PagePlace(zoom, -(area.left + left * area.width()) * zoom, 0f)
    }

    private fun below(i: Int, place: PagePlace): PagePlace = beside(i, place, i + 1).let { it.copy(y = bottom(i, place) + gap - area(i + 1).top * it.zoom) }

    private fun above(i: Int, place: PagePlace): PagePlace = beside(i, place, i - 1).let { it.copy(y = top(i, place) - gap - area(i - 1).bottom * it.zoom) }

    /** Makes the page at the upper edge the one to count from, and lets nothing but pages into the screen. */
    private fun settle() {
        if (width == 0 || height == 0) return
        recount()
        val (last, at) = shown().last()
        val missing = height - bottom(last, at)
        if (last == count - 1 && missing > 0) {
            place = place.copy(y = place.y + missing)
            recount()
        }
        // The beginning goes before the end, for a book that is shorter than the screen.
        val space = top(index, place)
        if (index == 0 && space > 0) place = place.copy(y = place.y - space)
        val shown = place.apply(area(index))
        // To the side, no edge comes further into the screen than it has to.
        place = place.copy(x = place.within(area(index), width, shown.height().toInt()).x)
        invalidate()
    }

    private fun recount() {
        while (index < count - 1 && bottom(index, place) + gap <= 0) place = below(index, place).also { index++ }
        while (index > 0 && top(index, place) > gap) place = above(index, place).also { index-- }
    }

    override fun arrange() {
        arriving = true
        index = view.page
        reported = view.page
        val area = area(index)
        val zoom = usualZoom(area) * view.factor.coerceIn(1f, MAX_ZOOM)
        place = PagePlace(zoom, -(area.left + view.left * area.width()) * zoom, -(area.top + view.top * area.height()) * zoom)
        settle()
    }

    override fun onResized(i: Int, before: RectF) {
        if (arriving) return arrange()
        if (i == index) {
            val old = place.apply(before)
            val area = area(i)
            val zoom = place.zoom * usualZoom(area) / usualZoom(before)
            // What the user looks at stays: the end of a page that comes from above, or else its beginning.
            val y = if (old.top < 0) old.bottom - area.bottom * zoom else old.top - area.top * zoom
            place = PagePlace(zoom, place.x, y)
        }
        settle()
    }

    override fun rest() {
        if (width == 0 || height == 0 || !scroller.isFinished) return
        val shown = shown()
        if (moved) {
            moved = false
            val page = middle(shown)
            if (page != reported) {
                reported = page
                report(turned = true)
            }
        }
        val at = shown.find { it.first == reported }
        if (at != null && isDrawn(reported) && !arriving) {
            val (page, place) = at
            val area = place.apply(area(page))
            view = PagesView(page, place.zoom / usualZoom(area(page)), -area.left / area.width(), -area.top / area.height())
        }
        sharpen()
    }

    /** The page in the middle of the screen is the one that is being read, and at the end of the book the last one. */
    private fun middle(shown: List<Pair<Int, PagePlace>>): Int {
        val (last, at) = shown.last()
        if (last == count - 1 && bottom(last, at) <= height + 1) return last
        return shown.last { (i, place) -> i == index || top(i, place) <= height / 2f }.first
    }

    private val isAtStart get() = index == 0 && top(0, place) >= -1
    private val isAtEnd get() = shown().last().let { (i, place) -> i == count - 1 && bottom(i, place) <= height + 1 }

    override fun moveBy(dx: Float, dy: Float) {
        moved = true
        shift(dx, dy)
    }

    private fun shift(dx: Float, dy: Float) {
        arriving = false
        pulled += dy
        val before = shown().map { it.first }
        place = place.copy(x = place.x + dx, y = place.y + dy)
        settle()
        // New pages come into the screen while it moves.
        if (shown().map { it.first } != before) loadAround()
    }

    override fun reveal(dx: Float, dy: Float) = shift(dx, dy)

    override val isRolling get() = !scroller.isFinished && glide == null

    override fun zoomBy(factor: Float, x: Float, y: Float) {
        arriving = false
        val usual = usualZoom(area(index))
        place = place.zoomed((place.zoom * factor).coerceIn(usual, usual * MAX_ZOOM), x, y)
        settle()
        loadAround()
    }

    override fun toggleZoom(x: Float, y: Float) {
        val now = place.zoom / usualZoom(area(index))
        zoomBy(if (now > 1.05f) 1 / now else 2.2f, x, y)
    }

    /** Goes one screen forward (1) or back (-1). A little of what was read stays visible. */
    override fun turn(step: Int) {
        finishMoving()
        clearSelection()
        if (step > 0 && isAtEnd) return onEnd()
        if (step < 0 && isAtStart) return
        val way = (-step * height * 0.9f).toInt()
        if (look?.animation == false) {
            moveBy(0f, way.toFloat())
            return rest()
        }
        startScroller()
        glide = way
        scroller.startScroll(0, 0, 0, way, TURN_MS)
        postInvalidateOnAnimation()
    }

    override val canFlow get() = true

    override val flowHeight get() = bottom(reported, placeOf(reported)) - top(reported, placeOf(reported))

    private fun placeOf(page: Int) = shown().find { it.first == page }?.second ?: place

    override fun flow(distance: Float): Boolean {
        if (touching || !scroller.isFinished || book == null || width == 0) return true
        if (isAtEnd) return false
        moveBy(0f, -distance)
        return true
    }

    override fun tellPlace() {
        if (!touching) rest()
    }

    private fun startScroller() {
        scrolledX = 0
        scrolledY = 0
    }

    override fun finishMoving() {
        val moving = !scroller.isFinished
        scroller.forceFinished(true)
        glide?.let {
            glide = null
            moveBy(0f, (it - scrolledY).toFloat())
        }
        if (moving) rest()
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        val (dx, dy) = scroller.currX - scrolledX to scroller.currY - scrolledY
        scrolledX = scroller.currX
        scrolledY = scroller.currY
        moveBy(dx.toFloat(), dy.toFloat())
        // Behind the first and the last page there is nowhere to go.
        if (glide == null && (dy > 0 && isAtStart || dy < 0 && isAtEnd)) scroller.forceFinished(true)
        if (!scroller.isFinished) return postInvalidateOnAnimation()
        glide = null
        rest()
    }

    override fun canMove() = true

    override fun dragFor(dx: Float, dy: Float): Drag {
        beganAtEnd = isAtEnd
        pulled = 0f
        return when {
            abs(dy) >= abs(dx) && isAtBrightness -> Drag.SLIDE
            abs(dy) >= abs(dx) || place.apply(area(index)).width() > width + 1 -> Drag.MOVE
            else -> Drag.NONE
        }
    }

    override fun fling(speedX: Float, speedY: Float) {
        if (beganAtEnd && pulled < -height * PULL) onEnd()
        beganAtEnd = false
        startScroller()
        // How far there is to go is only known on the way.
        scroller.fling(0, 0, if (place.apply(area(index)).width() > width + 1) speedX.toInt() else 0, speedY.toInt(), -FAR, FAR, -FAR, FAR)
        if (scroller.isFinished) rest() else postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val shown = shown()
        line.color = look?.ink ?: return
        line.alpha = LINE_ALPHA
        for ((i, place) in shown) {
            drawPage(canvas, i, place)
            // White paper on white paper would not show where a page ends.
            if (i < count - 1) (bottom(i, place) + gap / 2).let { canvas.drawRect(0f, it, width.toFloat(), it + density, line) }
        }
        drawSelection(canvas)
    }

    private companion object {
        /** Between two pages, in dp. */
        const val GAP = 10f
        /** How far a finger has to pull at the end of the book, as a part of the height. */
        const val PULL = 0.12f
        const val TURN_MS = 220
        const val LINE_ALPHA = 0x30
        const val FAR = 1_000_000
    }
}
