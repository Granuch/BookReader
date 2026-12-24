package io.github.granuch.tomesmith.reader

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import io.github.granuch.tomesmith.book.FixedPages
import java.io.IOException
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The view that shows a book, whatever its format. */
interface Pager {
    /** Shows the page with the character [offset]. */
    fun goTo(offset: Int)

    /** Goes one page or screen forward (1) or back (-1). */
    fun turn(step: Int)

    /** Takes the selection away and leaves the text as it is. */
    fun clearSelection()
}

/** Colors of paper and ink, whether pages slide, and whether the next page is on the left. */
data class PagesLook(val paper: Int, val ink: Int, val animation: Boolean, val rightToLeft: Boolean = false, val accent: Int = ink)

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
internal data class PagePlace(val zoom: Float, val x: Float, val y: Float)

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

/** Enlarges around the point under the fingers. */
internal fun PagePlace.zoomed(to: Float, focusX: Float, focusY: Float): PagePlace {
    val factor = to / zoom
    return PagePlace(to, focusX - (focusX - x) * factor, focusY - (focusY - y) * factor)
}

/**
 * Shows a PDF or a comic page by page, with the same gestures as [BookPagerView] and two more: two fingers
 * or a double tap in the middle enlarge the page, and then a finger moves it.
 */
class FixedPagerView(context: Context) : View(context), Pager {
    var onPage: (page: Page, turned: Boolean) -> Unit = { _, _ -> }
    var onCenterTap: () -> Unit = {}

    /** The same as in [BookView]. */
    var onTap: () -> Boolean = { false }
    var onEdgeSlide: (Float?) -> Unit = {}

    /** Called when somebody wants to go on after the last page. */
    var onEnd: () -> Unit = {}

    /** Called with the quote that was tapped. */
    var onQuote: (Long) -> Unit = {}

    /** Called when a finger was held where nothing can be selected. */
    var onNoWords: () -> Unit = {}

    private val selection = SelectionTool(this).apply { onChange = { now -> onSelection(now?.copy(page = index, words = texts[index]?.words(now.range))) } }

    /** The same as in [BookView], with the page and the words. */
    var onSelection: (Selection?) -> Unit = {}

    /** Written on a page that cannot be drawn. */
    var brokenPage = ""

    private val scope = MainScope()

    /** One after the other: the page that is needed first is also asked for first. */
    private val engine = Dispatchers.IO.limitedParallelism(1)
    private var book: FixedPages? = null
    private var look: PagesLook? = null
    private var index = 0
    private var place = PagePlace(1f, 0f, 0f)

    /** Null instead of a picture means that the page is broken. */
    private class Drawn(val picture: Bitmap?, val size: SizeF)

    private val pages = HashMap<Int, Drawn>()
    private val jobs = HashMap<Int, Job>()

    /** The visible part of an enlarged page in full sharpness. */
    private class Detail(val picture: Bitmap, val index: Int, val place: PagePlace)

    private var detail: Detail? = null
    private var detailJob: Job? = null

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, context.resources.displayMetrics)
    }

    /** The words of the pages that are near, as far as somebody needs them. */
    private val texts = HashMap<Int, PageText>()
    private val textJobs = HashMap<Int, Job>()
    private var marks = emptyList<PageMark>()

    /** Where the words of the marks are now, by the page; see [PageMark.letters]. */
    private val marked = HashMap<Int, List<Pair<PageMark, TextRange>>>()
    private val markPaint = Paint()

    private var shift = 0f
    private var animator: ValueAnimator? = null
    private val scroller = OverScroller(context)

    fun open(book: FixedPages, look: PagesLook, offset: Int) {
        this.book = book
        index = offset.coerceIn(0, book.pageCount - 1)
        restyle(look)
        rebuild()
        report(turned = false)
    }

    fun restyle(look: PagesLook) {
        if (look == this.look) return
        // A page that is still sliding would end on the wrong side.
        if (look.rightToLeft != this.look?.rightToLeft) finishAnimation()
        this.look = look
        setBackgroundColor(look.paper)
        words.color = look.ink
        // A white page stays as it is, and so does a drawing: an artist has chosen its colors.
        paint.colorFilter = if (look.paper == Color.WHITE || book?.isArt == true) null else ColorMatrixColorFilter(pageColors(look.paper, look.ink))
        invalidate()
    }

    /** Marks the quotes of the user on the pages. */
    fun markQuotes(marks: List<PageMark>) {
        if (marks == this.marks) return
        this.marks = marks
        marked.clear()
        loadTexts()
        invalidate()
    }

    override fun clearSelection() = selection.clear()

    override fun goTo(offset: Int) {
        val count = book?.pageCount ?: return
        clearSelection()
        finishAnimation()
        index = offset.coerceIn(0, count - 1)
        place = start(index)
        loadAround()
        report(turned = false)
    }

    /** On which side of the screen the next page is: 1 is the right one. */
    private val nextSide get() = if (look?.rightToLeft == true) -1 else 1

    /** Goes one page forward (1) or back (-1). A page that is not drawn yet appears empty for a moment. */
    override fun turn(step: Int) {
        finishAnimation()
        clearSelection()
        if (canTurn(step)) animate(0f, step) else if (step > 0 && isAtEnd) onEnd()
    }

    private val isAtEnd get() = book?.let { index == it.pageCount - 1 } == true

    fun release() {
        animator?.removeAllListeners()
        animator?.cancel()
        scope.cancel()
        pages.clear()
        texts.clear()
        detail = null
        book = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = rebuild()

    private fun canTurn(step: Int) = index + step in 0 until (book?.pageCount ?: 0)

    private fun rebuild() {
        if (book == null || width == 0 || height == 0) return
        finishAnimation()
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        pages.clear()
        place = start(index)
        loadAround()
    }

    /** Before a page is known, it is most likely as large as its neighbor. */
    private fun area(i: Int): RectF = fitted((pages[i] ?: pages[index] ?: pages.values.firstOrNull())?.size ?: SizeF(210f, 297f), width, height)

    /**
     * A phone held sideways shows the width of a page with text, because the whole page would be too small to
     * read. The page of a comic is one picture and is shown whole.
     */
    private fun start(i: Int): PagePlace {
        val area = area(i)
        val zoom = if (width > height && book?.isArt == false) (width / area.width()).coerceIn(1f, MAX_ZOOM) else 1f
        return PagePlace(zoom, 0f, 0f).zoomed(zoom, 0f, 0f).copy(y = -area.top * zoom).within(area, width, height)
    }

    private fun loadAround() {
        dropDetail()
        val wanted = listOf(index, index + 1, index - 1).filter { it in 0 until (book?.pageCount ?: 0) }
        (jobs.keys - wanted.toSet()).forEach { jobs.remove(it)?.cancel() }
        (pages.keys - wanted.toSet()).forEach { pages.remove(it) }
        (textJobs.keys - wanted.toSet()).forEach { textJobs.remove(it)?.cancel() }
        (texts.keys - wanted.toSet()).forEach { texts.remove(it); marked.remove(it) }
        for (i in wanted) if (i !in pages && i !in jobs) load(i)
        loadTexts()
        sharpen()
        invalidate()
    }

    /** Finds the words of the pages with a quote at once, and those of the page that is read a little later: a page that is only leafed through does not need them. */
    private fun loadTexts() {
        for (i in listOf(index, index + 1, index - 1)) if (i == index || marks.any { it.page == i }) loadText(i, if (marks.any { it.page == i }) 0 else TEXT_AFTER_MS)
    }

    private fun loadText(i: Int, wait: Long) {
        val book = book?.takeIf { it.hasLetters && i in 0 until it.pageCount } ?: return
        if (i in texts || i in textJobs) return
        textJobs[i] = scope.launch {
            delay(wait)
            val text = withContext(engine) {
                try {
                    PageText(book.letters(i))
                } catch (e: IOException) {
                    // The page itself says that it is damaged.
                    Log.w(TAG, "The words of a page cannot be read", e)
                    PageText(emptyList())
                }
            }
            textJobs.remove(i)
            texts[i] = text
            invalidate()
        }
    }

    /** The marks of a page whose words are really there. A quote whose words are gone is only listed. */
    private fun marksOn(i: Int): List<Pair<PageMark, TextRange>> {
        val text = texts[i] ?: return emptyList()
        return marked.getOrPut(i) { marks.filter { it.page == i }.mapNotNull { mark -> text.locate(mark.words, mark.letters)?.let { mark to it } } }
    }

    private fun load(i: Int) {
        val book = book ?: return
        val (w, h) = width to height
        if (w == 0 || h == 0) return
        jobs[i] = scope.launch {
            val drawn = withContext(engine) {
                try {
                    val size = book.size(i)
                    val area = fitted(size, w, h)
                    val picture = Bitmap.createBitmap(area.width().toInt().coerceAtLeast(1), area.height().toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    book.draw(i, picture, Matrix().apply { setScale(picture.width / size.width, picture.height / size.height) })
                    Drawn(picture, size)
                } catch (e: IOException) {
                    Log.w(TAG, "A page cannot be drawn", e)
                    Drawn(null, SizeF(210f, 297f))
                }
            }
            jobs.remove(i)
            val guessed = area(i)
            pages[i] = drawn
            // The guess was wrong, so the page begins somewhere else.
            if (i == index && area(i) != guessed) place = start(i)
            if (i == index) sharpen()
            invalidate()
        }
    }

    private fun dropDetail() {
        detailJob?.cancel()
        detail = null
    }

    /** Draws what is visible of an enlarged page once more, as soon as it rests. */
    private fun sharpen() {
        detailJob?.cancel()
        val book = book ?: return
        val size = pages[index]?.takeIf { it.picture != null }?.size ?: return
        val (i, target) = index to place
        if (target.zoom <= 1.01f || detail?.let { it.index == i && it.place == target } == true) return
        val shown = target.apply(area(i))
        val (w, h) = width to height
        detailJob = scope.launch {
            val picture = withContext(engine) {
                try {
                    val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val matrix = Matrix().apply {
                        setScale(shown.width() / size.width, shown.height() / size.height)
                        postTranslate(shown.left, shown.top)
                    }
                    book.draw(i, picture, matrix)
                    picture
                } catch (e: IOException) {
                    Log.w(TAG, "A page cannot be drawn sharply", e)
                    null
                }
            } ?: return@launch
            detail = Detail(picture, i, target)
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        drawPage(canvas, index, place, shift)
        val coming = comingStep()
        if (coming != 0 && canTurn(coming)) drawPage(canvas, index + coming, neighbor(coming), if (shift < 0) shift + width else shift - width)
        if (shift == 0f && selection.range != null) {
            selection.place = lettersOn(index, place)
            selection.draw(canvas, look!!.accent)
        }
    }

    /** Which page comes into the screen: 1 for the next one, -1 for the one before, 0 while nothing moves. */
    private fun comingStep(): Int = when {
        shift < 0 -> nextSide
        shift > 0 -> -nextSide
        else -> 0
    }

    private fun drawPage(canvas: Canvas, i: Int, place: PagePlace, dx: Float) {
        val page = pages[i] ?: return
        val shown = place.apply(area(i)).apply { offset(dx, 0f) }
        canvas.save()
        canvas.clipRect(dx, 0f, dx + width, height.toFloat())
        if (page.picture == null) {
            canvas.drawText(brokenPage, dx + width / 2f, height / 2f, words)
        } else {
            canvas.drawBitmap(page.picture, null, shown, paint)
            detail?.takeIf { it.index == i && dx == 0f }?.let {
                val factor = place.zoom / it.place.zoom
                val left = place.x - it.place.x * factor
                val top = place.y - it.place.y * factor
                canvas.clipRect(shown)
                canvas.drawBitmap(it.picture, null, RectF(left, top, left + width * factor, top + height * factor), paint)
            }
            drawMarks(canvas, i, lettersOn(i, place), dx)
        }
        canvas.restore()
    }

    /** Over the finished page, so that the marks have their own color on dark paper too. */
    private fun drawMarks(canvas: Canvas, i: Int, place: LetterPlace, dx: Float) {
        val text = texts[i] ?: return
        for ((mark, range) in marksOn(i)) for (area in text.letters.areas(range).map(place::toScreen)) {
            markPaint.color = look!!.accent
            if (mark.noted) canvas.drawRect(area.left + dx, area.bottom - density, area.right + dx, area.bottom, markPaint)
            markPaint.alpha = MARK_ALPHA
            canvas.drawRect(area.left + dx, area.top, area.right + dx, area.bottom, markPaint)
        }
    }

    /** From the unit of a page to the screen. */
    private fun lettersOn(i: Int, place: PagePlace): LetterPlace {
        val shown = place.apply(area(i))
        return LetterPlace(shown.width() / (pages[i]?.size ?: return LetterPlace()).width, shown.left, shown.top)
    }

    /** The next page keeps the enlargement and begins at its top, the previous one at its bottom. */
    private fun neighbor(step: Int): PagePlace {
        val area = area(index + step)
        return place.copy(y = if (step > 0) -area.top * place.zoom else height - area.bottom * place.zoom).within(area, width, height)
    }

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
                    place = neighbor(step)
                    index += step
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

    /** Jumps to the end of a running animation, so that quick taps never get lost. */
    private fun finishAnimation() {
        scroller.forceFinished(true)
        animator?.end()
    }

    private fun report(turned: Boolean) = onPage(Page(index, index + 1), turned)

    private fun move(to: PagePlace) {
        place = to.within(area(index), width, height)
        invalidate()
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        move(place.copy(x = scroller.currX.toFloat(), y = scroller.currY.toFloat()))
        if (scroller.isFinished) sharpen() else postInvalidateOnAnimation()
    }

    private val zoomGesture = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                move(place.zoomed((place.zoom * detector.scaleFactor).coerceIn(1f, MAX_ZOOM), detector.focusX, detector.focusY))
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) = sharpen()
        },
    ).apply { isQuickScaleEnabled = false }

    private fun isCenter(x: Float) = x in width * 0.3f..width * 0.7f

    private val taps = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            // At the edges a tap turns at once. Only in the middle it may become a double tap.
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (dismissing) return true.also { clearSelection() }
                if (!isCenter(e.x) && !onTap()) turn(if (e.x < width / 2) -nextSide else nextSide)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!dismissing && isCenter(e.x) && !onTap()) quoteAt(e.x, e.y)?.let(onQuote) ?: performClick()
                return true
            }

            override fun onLongPress(e: MotionEvent) = beginSelection()

            // Android calls it a double tap as soon as the finger is down again, but it may be a swipe
            // right after a tap. Only a finger that is lifted without having moved has tapped.
            override fun onDoubleTapEvent(e: MotionEvent): Boolean {
                if (e.actionMasked != MotionEvent.ACTION_UP || decided) return true
                if (!isCenter(e.x)) return onSingleTapUp(e)
                val whole = start(index)
                if (place.zoom > whole.zoom * 1.05f) place = whole else move(place.zoomed((place.zoom * 2.2f).coerceAtMost(MAX_ZOOM), e.x, e.y))
                invalidate()
                sharpen()
                return true
            }
        },
    )

    override fun performClick(): Boolean {
        super.performClick()
        onCenterTap()
        return true
    }

    /** The shortest quote at this place, because of several that share a word it could not be reached otherwise. */
    private fun quoteAt(x: Float, y: Float): Long? {
        val at = lettersOn(index, place)
        val letter = texts[index]?.letters?.letterUnder((x - at.x) / at.scale, (y - at.y) / at.scale) ?: return null
        return marksOn(index).filter { (_, range) -> letter >= range.start && letter < range.end }.minByOrNull { (_, range) -> range.end - range.start }?.first?.id
    }

    /** A finger was held on the page. */
    private fun beginSelection() {
        if (animator != null || shift != 0f) return
        val held = ++touches
        // The words may still be on their way.
        textJobs.remove(index)?.cancel()
        loadText(index, wait = 0)
        val loading = textJobs[index]
        scope.launch {
            loading?.join()
            // The finger may be gone or moving by now.
            if (held != touches || decided) return@launch
            val text = texts[index]
            val at = lettersOn(index, place)
            if (text == null || text.letters.isEmpty || text.letters.distance((downX - at.x) / at.scale, (downY - at.y) / at.scale) * at.scale > REACH * density) return@launch onNoWords()
            selection.letters = text.letters
            selection.place = at
            selection.begin(downX, downY)
        }
    }

    private enum class Drag { NONE, TURN, MOVE, SLIDE }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingSpeed = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private val density = context.resources.displayMetrics.density
    private var tracker: VelocityTracker? = null

    /** A tap beside the selection only takes it away. */
    private var dismissing = false

    /** Changes whenever a finger comes or goes. */
    private var touches = 0
    private var drag = Drag.NONE
    private var decided = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (selection.selecting) return true.also { select(event) }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            finishAnimation()
            decided = false
            downX = event.x
            downY = event.y
            selection.place = lettersOn(index, place)
            if (selection.grab(event.x, event.y)) return true
            dismissing = selection.range != null
            tracker?.recycle()
            tracker = VelocityTracker.obtain()
            drag = Drag.NONE
        }
        if (event.actionMasked != MotionEvent.ACTION_MOVE) touches++
        tracker?.addMovement(event)
        if (drag != Drag.TURN && drag != Drag.SLIDE) zoomGesture.onTouchEvent(event)
        taps.onTouchEvent(event)
        when (event.actionMasked) {
            // Two fingers enlarge the page. The one that stays may go on moving it.
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (drag == Drag.TURN) settle(0f)
                if (drag == Drag.SLIDE) onEdgeSlide(null)
                decided = true
                drag = Drag.NONE
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val rest = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(rest)
                lastY = event.getY(rest)
                if (event.pointerCount == 2 && isEnlarged()) drag = Drag.MOVE
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) drag(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val lifted = event.actionMasked == MotionEvent.ACTION_UP
                val speed = tracker?.apply { computeCurrentVelocity(1000) }
                when (drag) {
                    Drag.NONE -> Unit
                    Drag.TURN -> settle(if (lifted) speed?.xVelocity ?: 0f else 0f, lifted)
                    Drag.SLIDE -> onEdgeSlide(null)
                    Drag.MOVE -> if (lifted) fling(speed?.xVelocity ?: 0f, speed?.yVelocity ?: 0f) else sharpen()
                }
                drag = Drag.NONE
                tracker?.recycle()
                tracker = null
            }
        }
        return true
    }

    /** The finger changes the selection and nothing else. */
    private fun select(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                // A trembling finger must not move the end of the word.
                if (!decided && hypot(event.x - downX, event.y - downY) <= touchSlop) return
                decided = true
                selection.follow(event.x, event.y)
                selection.drag()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                selection.end()
                tracker?.recycle()
                tracker = null
            }
        }
    }

    /** Whether some of the page is outside of the screen. */
    private fun isEnlarged() = place.apply(area(index)).let { it.width() > width + 1 || it.height() > height + 1 }

    private fun drag(event: MotionEvent) {
        if (!decided) {
            val dx = event.x - downX
            val dy = event.y - downY
            if (abs(dx) <= touchSlop && abs(dy) <= touchSlop) return
            decided = true
            val shown = place.apply(area(index))
            // At the edge of an enlarged page there is nothing left to move, so the next page comes.
            val atEdge = if (dx < 0) shown.right <= width + 1 else shown.left >= -1
            drag = when {
                abs(dx) > abs(dy) && atEdge -> Drag.TURN
                isEnlarged() -> Drag.MOVE
                abs(dy) >= abs(dx) && downX < width * EDGE -> Drag.SLIDE
                else -> Drag.NONE
            }
            if (drag == Drag.TURN) clearSelection()
            lastX = event.x
            lastY = event.y
            downX = event.x
            downY = event.y
        }
        when (drag) {
            Drag.NONE -> Unit
            Drag.TURN -> {
                val dx = (event.x - downX).coerceIn(-width.toFloat(), width.toFloat())
                // The first and the last page only give way a little.
                shift = if (canTurn(if (dx < 0) nextSide else -nextSide)) dx else dx / 6
                invalidate()
            }
            Drag.MOVE -> move(place.copy(x = place.x + event.x - lastX, y = place.y + event.y - lastY))
            Drag.SLIDE -> onEdgeSlide((downY - event.y) / height)
        }
        lastX = event.x
        lastY = event.y
    }

    /** Turns the page after a quick movement or when it was pulled far enough, else puts it back. */
    private fun settle(speed: Float, mayTurn: Boolean = false) {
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

    private fun fling(speedX: Float, speedY: Float) {
        val area = area(index)
        val shown = place.apply(area)
        // How far the page can still go, in the coordinates of the place.
        fun range(at: Float, from: Float, to: Float, screen: Int) = if (to - from <= screen) at.toInt() to at.toInt() else (at - (to - screen)).toInt() to (at - from).toInt()
        val (minX, maxX) = range(place.x, shown.left, shown.right, width)
        val (minY, maxY) = range(place.y, shown.top, shown.bottom, height)
        scroller.fling(place.x.toInt(), place.y.toInt(), speedX.toInt(), speedY.toInt(), minX, maxX, minY, maxY)
        postInvalidateOnAnimation()
    }

    private companion object {
        const val TAG = "FixedPagerView"
        const val TURN_MS = 220L
        const val MAX_ZOOM = 6f

        /** How long a page has to be on the screen before its words are found, and how far from them a finger may be, in dp. */
        const val TEXT_AFTER_MS = 400L
        const val REACH = 40f

        /** As light as the marks in a text. */
        const val MARK_ALPHA = 0x26

        /** The part of the width at the left where a finger sets the brightness. */
        const val EDGE = 0.15f
    }
}
