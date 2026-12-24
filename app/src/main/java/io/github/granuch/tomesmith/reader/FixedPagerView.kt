package io.github.granuch.tomesmith.reader

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.RectF
import android.util.SizeF
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import io.github.granuch.tomesmith.book.UsualMargins
import kotlin.math.abs
import kotlin.math.roundToInt

/** The view that shows a book, whatever its format. */
interface Pager {
    /** Shows the page with the character [offset]. */
    fun goTo(offset: Int)

    /** Goes one page or screen forward (1) or back (-1). */
    fun turn(step: Int)

    /** Takes the selection away and leaves the text as it is. */
    fun clearSelection()
}

/** Colors of paper and ink, whether pages slide, whether the next page is on the left, and whether empty margins are cut off. */
data class PagesLook(val paper: Int, val ink: Int, val animation: Boolean, val rightToLeft: Boolean = false, val accent: Int = ink, val crop: Boolean = false)

/** A quote on a page. [letters] is where the [words] were when they were marked. */
data class PageMark(val id: Long, val page: Int, val letters: TextRange, val words: String, val noted: Boolean)

/**
 * White becomes [paper] and black [ink]. On dark paper light and dark change places, but a red picture
 * stays red: only the brightness is turned around.
 */
internal fun pageColors(paper: Int, ink: Int): ColorMatrix {
    val colors = ColorMatrix()
    val dark = Color.luminance(paper) < Color.luminance(ink)
    // The same amount is added to all three channels, so the difference between them stays.
    if (dark) colors.set(FloatArray(20) { i -> if (i >= 15) (if (i == 18) 1f else 0f) else if (i % 5 == 4) 255f else if (i % 5 == 3) 0f else (if (i / 5 == i % 5) 1f else 0f) - 2 * BRIGHTNESS[i % 5] })
    val black = if (dark) paper else ink
    val white = if (dark) ink else paper
    val range = ColorMatrix()
    listOf(Color::red, Color::green, Color::blue).forEachIndexed { i, channel ->
        range.array[i * 5 + i] = (channel(white) - channel(black)) / 255f
        range.array[i * 5 + 4] = channel(black).toFloat()
    }
    colors.postConcat(range)
    return colors
}

/** How much red, green and blue add to the brightness that the eye sees. */
private val BRIGHTNESS = floatArrayOf(0.213f, 0.715f, 0.072f)

/** Where a page is drawn: enlarged [zoom] times and moved. 1 shows the whole page. */
data class PagePlace(val zoom: Float, val x: Float, val y: Float)

/** The rectangle of a page of [size] that fits into the screen, in the middle. */
internal fun fitted(size: SizeF, width: Int, height: Int): RectF {
    val scale = minOf(width / size.width, height / size.height)
    val left = (width - size.width * scale) / 2
    val top = (height - size.height * scale) / 2
    return RectF(left, top, left + size.width * scale, top + size.height * scale)
}

internal fun PagePlace.apply(area: RectF) = RectF(area.left * zoom + x, area.top * zoom + y, area.right * zoom + x, area.bottom * zoom + y)

/** Moves the page so that no edge comes further into the screen than it has to. */
internal fun PagePlace.within(area: RectF, width: Int, height: Int): PagePlace {
    val now = apply(area)
    fun shift(from: Float, to: Float, screen: Int) = when {
        to - from <= screen -> (screen - (to - from)) / 2 - from
        from > 0 -> -from
        to < screen -> screen - to
        else -> 0f
    }
    return copy(x = x + shift(now.left, now.right, width), y = y + shift(now.top, now.bottom, height))
}

/**
 * How the user has arranged a book of finished pages: enlarged [factor] times, compared to how a page is shown at
 * first, with the point ([left], [top]) of the [page] in the corner of the screen, as parts of its width and height.
 */
data class PagesView(val page: Int = 0, val factor: Float = 1f, val left: Float = 0f, val top: Float = 0f) {
    fun toList() = listOf(page + 1, 1 + (factor * PARTS).roundToInt()) + listOf(left, top).map { 1 + ((it.coerceIn(-BELOW, BELOW) + BELOW) * PARTS).roundToInt() }

    companion object {
        private const val PARTS = 10_000f

        /** A page that is scrolled may begin below the corner of the screen, but only numbers above zero can be saved. */
        private const val BELOW = 10f

        /** The opposite of [toList]; null for anything else. */
        fun of(saved: List<Int>): PagesView? {
            if (saved.size != 4) return null
            val (factor, left, top) = saved.drop(1).map { (it - 1) / PARTS }
            return if (factor > 0) PagesView(saved[0] - 1, factor, left - BELOW, top - BELOW) else null
        }
    }
}

/** What does not have to be found out again when a book of finished pages is opened. It is kept with the sizes of other books. */
class PagesMemory(private val saved: SavedSizes = SavedSizes()) {
    var margins: UsualMargins?
        get() = saved[MARGINS]?.let(UsualMargins::of)
        set(value) = keep(MARGINS, value?.toList())

    var view: PagesView?
        get() = saved[VIEW]?.let(PagesView::of)
        set(value) = keep(VIEW, value?.toList())

    private fun keep(name: String, values: List<Int>?) {
        if (values != null && values != saved[name]) saved[name] = values
    }

    private companion object {
        const val MARGINS = "margins"
        const val VIEW = "view"
    }
}

/**
 * How far a page has to move up (1) or down (-1) to show what has not been read of it yet, or 0 when that is
 * nothing. [from] and [to] are its edges on a screen of this [height]. A little of what was read stays visible.
 */
internal fun restOfPage(step: Int, from: Float, to: Float, height: Int): Float {
    val hidden = if (step > 0) to - height else -from
    return when {
        // Only the paper around the text.
        hidden <= height * 0.02f -> 0f
        hidden <= height * 0.95f -> hidden
        else -> height * 0.9f
    }
}

/** Enlarges around the point under the fingers. */
internal fun PagePlace.zoomed(to: Float, focusX: Float, focusY: Float): PagePlace {
    val factor = to / zoom
    return PagePlace(to, focusX - (focusX - x) * factor, focusY - (focusY - y) * factor)
}

/**
 * Shows a PDF or a comic page by page, with the same gestures as [BookPagerView] and two more: two fingers
 * or a double tap in the middle enlarge the page, and then a finger moves it.
 */
class FixedPagerView(context: Context) : FixedView(context) {
    private var index = 0
    private var place = PagePlace(1f, 0f, 0f)
    private var shift = 0f
    private var animator: ValueAnimator? = null
    private val scroller = OverScroller(context)

    /** Where the page is going to stand when the next piece of it comes into the screen. */
    private var glide: PagePlace? = null

    override val reading get() = index

    override fun wanted() = listOf(index, index + 1, index - 1).filter { it in 0 until (book?.pageCount ?: 0) }

    override fun shown() = if (animator != null || shift != 0f) emptyList() else listOf(index to place)

    /** The pictures are drawn for the whole page. What is enlarged is drawn once more. */
    override fun usualZoom(area: RectF) = 1f

    override fun arrange() {
        index = view.page
        place = placed(index)
    }

    override fun onResized(i: Int, before: RectF) {
        if (i == index) place = placed(i)
    }

    override fun rest() {
        if (animator != null || !isDrawn(index)) return
        view = arranged()
        sharpen()
    }

    /**
     * Goes on (1) or back (-1): first to the part of the page that does not fit into the screen, then to the next
     * page. One that is not drawn yet appears empty for a moment.
     */
    override fun turn(step: Int) {
        finishMoving()
        clearSelection()
        val shown = place.apply(area(index))
        val rest = if (isDrawn(index)) restOfPage(step, shown.top, shown.bottom, height) else 0f
        if (rest > 0) glideTo(place.copy(y = place.y - step * rest)) else if (canTurn(step)) animate(0f, step) else if (step > 0 && isAtEnd) onEnd()
    }

    private fun glideTo(target: PagePlace) {
        if (look?.animation == false) {
            move(target)
            return rest()
        }
        glide = target
        scroller.startScroll(place.x.toInt(), place.y.toInt(), 0, (target.y - place.y).toInt(), TURN_MS.toInt())
        postInvalidateOnAnimation()
    }

    private val isAtEnd get() = book?.let { index == it.pageCount - 1 } == true

    override fun release() {
        animator?.removeAllListeners()
        animator?.cancel()
        super.release()
    }

    private fun canTurn(step: Int) = index + step in 0 until (book?.pageCount ?: 0)

    /**
     * A phone held sideways shows the width of a page with text, because the whole page would be too small to
     * read. The page of a comic is one picture and is shown whole.
     */
    private fun start(i: Int): PagePlace {
        val area = area(i)
        val zoom = if (width > height && book?.isArt == false) (width / area.width()).coerceIn(1f, MAX_ZOOM) else 1f
        return PagePlace(zoom, 0f, 0f).zoomed(zoom, 0f, 0f).copy(y = -area.top * zoom).within(area, width, height)
    }

    /** The place of a page as the user has arranged it. */
    private fun placed(i: Int, view: PagesView = this.view): PagePlace {
        val area = area(i)
        val zoom = (start(i).zoom * view.factor).coerceIn(1f, MAX_ZOOM)
        return PagePlace(zoom, -(area.left + view.left * area.width()) * zoom, -(area.top + view.top * area.height()) * zoom).within(area, width, height)
    }

    /** The opposite of [placed]. */
    private fun arranged(): PagesView {
        val shown = place.apply(area(index))
        return PagesView(index, place.zoom / start(index).zoom, (-shown.left / shown.width()).coerceAtLeast(0f), (-shown.top / shown.height()).coerceAtLeast(0f))
    }

    override fun onDraw(canvas: Canvas) {
        drawPage(canvas, index, place, shift)
        val coming = comingStep()
        if (coming != 0 && canTurn(coming)) drawPage(canvas, index + coming, placed(index + coming, neighbor(coming)), if (shift < 0) shift + width else shift - width)
        drawSelection(canvas)
    }

    /** Which page comes into the screen: 1 for the next one, -1 for the one before, 0 while nothing moves. */
    private fun comingStep(): Int = when {
        shift < 0 -> nextSide
        shift > 0 -> -nextSide
        else -> 0
    }

    /** The next page keeps the enlargement and begins at its top, the previous one at its bottom. */
    private fun neighbor(step: Int): PagesView = arranged().copy(page = index + step, top = if (step > 0) 0f else 1f)

    private fun animate(from: Float, step: Int) {
        val target = -step * nextSide * width.toFloat()
        val animation = ValueAnimator.ofFloat(from, target)
        animation.duration = if (look?.animation == false) 0 else (TURN_MS * abs(target - from) / width.coerceAtLeast(1)).toLong().coerceIn(60, TURN_MS)
        animation.interpolator = DecelerateInterpolator()
        animation.addUpdateListener {
            shift = it.animatedValue as Float
            invalidate()
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                animator = null
                if (step != 0) {
                    view = neighbor(step)
                    arrange()
                }
                shift = 0f
                if (step != 0) {
                    loadAround()
                    report(turned = true)
                }
                invalidate()
            }
        })
        animator = animation
        animation.start()
    }

    override fun finishMoving() {
        scroller.forceFinished(true)
        glide?.let {
            glide = null
            move(it)
            rest()
        }
        animator?.end()
    }

    private fun move(to: PagePlace) {
        place = to.within(area(index), width, height)
        invalidate()
    }

    override fun moveBy(dx: Float, dy: Float) = move(place.copy(x = place.x + dx, y = place.y + dy))

    override fun zoomBy(factor: Float, x: Float, y: Float) = move(place.zoomed((place.zoom * factor).coerceIn(1f, MAX_ZOOM), x, y))

    override fun toggleZoom(x: Float, y: Float) {
        val whole = start(index)
        if (place.zoom > whole.zoom * 1.05f) place = whole else zoomBy(2.2f, x, y)
        invalidate()
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        move(place.copy(x = scroller.currX.toFloat(), y = scroller.currY.toFloat()))
        if (!scroller.isFinished) return postInvalidateOnAnimation()
        glide = null
        rest()
    }

    override fun canMove() = place.apply(area(index)).let { it.width() > width + 1 || it.height() > height + 1 }

    override fun dragFor(dx: Float, dy: Float): Drag {
        val shown = place.apply(area(index))
        // At the edge of an enlarged page there is nothing left to move, so the next page comes.
        val atEdge = if (dx < 0) shown.right <= width + 1 else shown.left >= -1
        return when {
            abs(dx) > abs(dy) && atEdge -> Drag.TURN
            canMove() -> Drag.MOVE
            abs(dy) >= abs(dx) && isAtBrightness -> Drag.SLIDE
            else -> Drag.NONE
        }
    }

    override fun pull(dx: Float) {
        val far = dx.coerceIn(-width.toFloat(), width.toFloat())
        // The first and the last page only give way a little.
        shift = if (canTurn(if (far < 0) nextSide else -nextSide)) far else far / 6
        invalidate()
    }

    /** Turns the page after a quick movement or when it was pulled far enough, else puts it back. */
    override fun letGo(speed: Float, mayTurn: Boolean) {
        // The last page gives way less than the finger went.
        val pulled = if (canTurn(if (shift < 0) nextSide else -nextSide)) shift else shift * 6
        val step = when {
            !mayTurn -> 0
            pulled < 0 && (speed < -flingSpeed || pulled < -width * 0.35f && speed < flingSpeed) -> nextSide
            pulled > 0 && (speed > flingSpeed || pulled > width * 0.35f && speed > -flingSpeed) -> -nextSide
            else -> 0
        }
        if (step > 0 && isAtEnd) onEnd()
        animate(shift, if (canTurn(step)) step else 0)
    }

    override fun fling(speedX: Float, speedY: Float) {
        val area = area(index)
        val shown = place.apply(area)
        // How far the page can still go, in the coordinates of the place.
        fun range(at: Float, from: Float, to: Float, screen: Int) = if (to - from <= screen) at.toInt() to at.toInt() else (at - (to - screen)).toInt() to (at - from).toInt()
        val (minX, maxX) = range(place.x, shown.left, shown.right, width)
        val (minY, maxY) = range(place.y, shown.top, shown.bottom, height)
        scroller.fling(place.x.toInt(), place.y.toInt(), speedX.toInt(), speedY.toInt(), minX, maxX, minY, maxY)
        postInvalidateOnAnimation()
    }
}
