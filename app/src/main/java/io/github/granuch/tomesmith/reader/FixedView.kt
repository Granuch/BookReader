package io.github.granuch.tomesmith.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import io.github.granuch.tomesmith.book.Crop
import io.github.granuch.tomesmith.book.FixedPages
import io.github.granuch.tomesmith.book.PageLink
import io.github.granuch.tomesmith.book.UsualMargins
import io.github.granuch.tomesmith.book.ink
import io.github.granuch.tomesmith.book.linkAt
import io.github.granuch.tomesmith.book.usualMargins
import io.github.granuch.tomesmith.ui.quoteInk
import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What turning pages and scrolling have in common in a PDF or a comic: drawing the pages in the background, the
 * words on them with everything that can be marked, and what fingers do. The other half is where a page stands.
 */
abstract class FixedView(context: Context) : View(context), Pager {
    var onPage: (page: Page, turned: Boolean) -> Unit = { _, _ -> }
    var onCenterTap: () -> Unit = {}

    /** The same as in [BookView]. */
    var onTap: () -> Boolean = { false }
    var onEdgeSlide: (Float?) -> Unit = {}

    /** Called when somebody wants to go on after the last page. */
    var onEnd: () -> Unit = {}

    /** Called with the quote that was tapped. */
    var onQuote: (Long) -> Unit = {}

    /** Called with the link that was tapped. */
    var onLink: (PageLink) -> Unit = {}

    /** Called when a finger was held where nothing can be selected. */
    var onNoWords: () -> Unit = {}

    /** The same as in [BookView], with the page and the words. */
    var onSelection: (Selection?) -> Unit = {}

    /** Written on a page that cannot be drawn. */
    var brokenPage = ""

    /** The page with the selection. */
    private var selected = 0
    private val selection = SelectionTool(this).apply { onChange = { now -> onSelection(now?.copy(page = selected, words = texts[selected]?.words(now.range))) } }

    private val scope = MainScope()

    /** One after the other: the page that is needed first is also asked for first. */
    private val engine = Dispatchers.IO.limitedParallelism(1)
    protected var book: FixedPages? = null
        private set
    protected var look: PagesLook? = null
        private set

    /** Where the pages stand, in a form that also fits another page, a screen that was turned, and the next time. */
    protected var view = PagesView()
    private var memory = PagesMemory()

    /** Belongs to the [engine]. */
    private var margins: UsualMargins? = null

    /**
     * [size] is the size of the part of the page that is shown, which begins at [left] and [top]. Null instead of a
     * picture means that the page is broken. The picture is sharp up to the enlargement [zoom].
     */
    private class Drawn(val picture: Bitmap?, val size: SizeF, val zoom: Float = 1f, val left: Float = 0f, val top: Float = 0f, val links: List<PageLink> = emptyList())

    private val pages = HashMap<Int, Drawn>()
    private val jobs = HashMap<Int, Job>()

    /** The size of every page that was drawn, also when its picture is gone. */
    private val sizes = LinkedHashMap<Int, SizeF>()

    /** The part of an enlarged page that was visible at this [place], in full sharpness. */
    private class Detail(val picture: Bitmap, val place: PagePlace, val left: Float, val top: Float)

    private val details = HashMap<Int, Detail>()
    private var detailJob: Job? = null

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val message = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    /** The words that were searched for, and which of their places stands out: its page and its number there. */
    private var searched = ""
    private var current: Pair<Int, Int>? = null
    private val found = HashMap<Int, List<TextRange>>()

    /** Whether [current] still has to be brought into the screen. */
    private var revealing = false

    // What both ways of moving through a book do in their own way.

    /** The page that is being read. */
    protected abstract val reading: Int

    /** The pages that are needed now or soon, the most important one first. */
    protected abstract fun wanted(): List<Int>

    /** The pages on the screen and where they stand. Empty while they move from side to side. */
    protected abstract fun shown(): List<Pair<Int, PagePlace>>

    /** How far a page is enlarged when nobody has enlarged it. */
    protected abstract fun usualZoom(area: RectF): Float

    /** The page [i] was drawn, and it is not as large as it was believed to be when it lay in the area [before]. */
    protected abstract fun onResized(i: Int, before: RectF)

    /** Puts the page of [view] where it belongs, after everything else has changed. */
    protected abstract fun arrange()

    /** Has to be called when the pages have come to rest. */
    protected abstract fun rest()

    /** Ends every movement at once and where it was going to end, so that quick taps never get lost. */
    protected abstract fun finishMoving()

    /** A finger is down, or the next turn is wanted, while something may still move. */
    protected open fun caught() = finishMoving()

    protected abstract fun moveBy(dx: Float, dy: Float)

    /** Whether the pages go on moving after a finger has pushed them. The next touch only stops them. */
    protected open val isRolling get() = false

    /** Enlarges the pages [factor] times around a point of the screen. */
    protected abstract fun zoomBy(factor: Float, x: Float, y: Float)

    /** Enlarges the pages around this point, or takes that back. */
    protected abstract fun toggleZoom(x: Float, y: Float)

    /** What a finger that has begun to move is going to do. */
    protected abstract fun dragFor(dx: Float, dy: Float): Drag

    protected abstract fun fling(speedX: Float, speedY: Float)

    /** A page is pulled to the side. */
    protected open fun pull(dx: Float) = Unit

    /** The finger let go of a page that was pulled. */
    protected open fun letGo(speed: Float, mayTurn: Boolean) = Unit

    fun open(book: FixedPages, look: PagesLook, offset: Int, memory: PagesMemory = PagesMemory()) {
        this.book = book
        this.memory = memory
        margins = memory.margins
        val page = offset.coerceIn(0, book.pageCount - 1)
        view = (memory.view ?: PagesView()).let { if (it.page == page) it else it.copy(page = page, top = 0f) }
        restyle(look)
        arrange()
        rebuild()
        report(turned = false)
    }

    fun restyle(look: PagesLook) {
        if (look == this.look) return
        // A page that is still sliding would end on the wrong side.
        if (look.rightToLeft != this.look?.rightToLeft) finishMoving()
        val cut = this.look?.let { it.crop != look.crop } == true
        this.look = look
        setBackgroundColor(look.paper)
        message.color = look.ink
        // A white page stays as it is, and so does a drawing: an artist has chosen its colors.
        paint.colorFilter = if (look.paper == Color.WHITE || book?.isArt == true) null else ColorMatrixColorFilter(pageColors(look.paper, look.ink))
        if (cut) {
            clearSelection()
            sizes.clear()
            rebuild()
        }
        invalidate()
    }

    override fun goTo(offset: Int) {
        val count = book?.pageCount ?: return
        clearSelection()
        finishMoving()
        view = view.copy(page = offset.coerceIn(0, count - 1), top = 0f)
        arrange()
        loadAround()
        report(turned = false)
    }

    protected fun report(turned: Boolean) = onPage(Page(reading, reading + 1), turned)

    /** The app may be closed any time after it is no longer visible. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE && book != null) memory.view = view
    }

    open fun release() {
        if (book != null) memory.view = view
        scope.cancel()
        pages.clear()
        texts.clear()
        details.clear()
        book = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = rebuild()

    private fun rebuild() {
        if (book == null || width == 0 || height == 0) return
        finishMoving()
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        pages.clear()
        dropDetails()
        arrange()
        loadAround()
    }

    // Loading.

    protected fun isDrawn(i: Int) = pages[i]?.picture != null

    /** The rectangle of a page that fits into the screen. Before it is known, it is most likely as large as the others. */
    protected fun area(i: Int): RectF = fitted(sizes[i] ?: sizes.values.firstOrNull() ?: SizeF(210f, 297f), width, height)

    protected fun loadAround() {
        val wanted = wanted()
        val kept = wanted.toSet()
        (jobs.keys - kept).forEach { jobs.remove(it)?.cancel() }
        (pages.keys - kept).forEach { pages.remove(it) }
        (textJobs.keys - kept).forEach { textJobs.remove(it)?.cancel() }
        if (selected !in kept) clearSelection()
        (texts.keys - kept).forEach { texts.remove(it); marked.remove(it); found.remove(it) }
        for (i in wanted) if (i !in pages && i !in jobs) load(i)
        loadTexts()
        rest()
        invalidate()
    }

    private fun load(i: Int) {
        val book = book ?: return
        val (w, h) = width to height
        if (w == 0 || h == 0) return
        // The margins of a drawing belong to it.
        val cropping = look?.crop == true && !book.isArt
        jobs[i] = scope.launch {
            val drawn = withContext(engine) {
                try {
                    val whole = book.size(i)
                    val crop = if (cropping) cropOf(book, i, whole) else Crop.WHOLE
                    val size = SizeF(whole.width * (crop.right - crop.left), whole.height * (crop.bottom - crop.top))
                    val (left, top) = crop.left * whole.width to crop.top * whole.height
                    val area = fitted(size, w, h)
                    val zoom = usualZoom(area).coerceAtMost(sqrt(MAX_PIXELS / (area.width() * area.height()).coerceAtLeast(1f))).coerceAtLeast(1f)
                    val picture = Bitmap.createBitmap((area.width() * zoom).toInt().coerceAtLeast(1), (area.height() * zoom).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    book.draw(
                        i, picture,
                        Matrix().apply {
                            setTranslate(-left, -top)
                            postScale(picture.width / size.width, picture.height / size.height)
                        },
                    )
                    Drawn(picture, size, zoom, left, top, linksOn(book, i))
                } catch (e: IOException) {
                    Log.w(TAG, "A page cannot be drawn", e)
                    Drawn(null, SizeF(210f, 297f))
                }
            }
            jobs.remove(i)
            val before = area(i)
            pages[i] = drawn
            sizes[i] = drawn.size
            if (area(i) != before) {
                onResized(i, before)
                // Lower pages leave room for more of them on the screen.
                loadAround()
            } else {
                rest()
                invalidate()
            }
            reveal()
        }
    }

    /** Belongs to the [engine]. */
    private fun linksOn(book: FixedPages, i: Int): List<PageLink> = try {
        book.links(i)
    } catch (e: IOException) {
        Log.w(TAG, "The links of a page cannot be read", e)
        emptyList()
    }

    /** The part of a page without its margins. */
    private fun cropOf(book: FixedPages, i: Int, size: SizeF): Crop {
        val usual = margins ?: book.usualMargins().also {
            margins = it
            memory.margins = it
        }
        return usual.crop(i, size.width, size.height, book.ink(i, size))
    }

    private fun dropDetails() {
        detailJob?.cancel()
        details.clear()
    }

    /** Draws what is visible of the enlarged pages once more. */
    protected fun sharpen() {
        detailJob?.cancel()
        val book = book ?: return
        val shown = shown()
        (details.keys - shown.map { it.first }.toSet()).forEach { details.remove(it) }
        val blurred = shown.filter { (i, place) -> pages[i]?.let { it.picture != null && place.zoom > it.zoom * 1.01f } == true && details[i]?.place != place }
        if (blurred.isEmpty()) return
        detailJob = scope.launch {
            for ((i, place) in blurred) {
                val page = pages[i] ?: continue
                val target = place.apply(area(i))
                val left = floor(maxOf(target.left, 0f))
                val top = floor(maxOf(target.top, 0f))
                val right = ceil(minOf(target.right, width.toFloat()))
                val bottom = ceil(minOf(target.bottom, height.toFloat()))
                if (right <= left || bottom <= top) continue
                val picture = withContext(engine) {
                    try {
                        val picture = Bitmap.createBitmap((right - left).toInt(), (bottom - top).toInt(), Bitmap.Config.ARGB_8888)
                        val matrix = Matrix().apply {
                            setTranslate(-page.left, -page.top)
                            postScale(target.width() / page.size.width, target.height() / page.size.height)
                            postTranslate(target.left - left, target.top - top)
                        }
                        book.draw(i, picture, matrix)
                        picture
                    } catch (e: IOException) {
                        Log.w(TAG, "A page cannot be drawn sharply", e)
                        null
                    }
                } ?: continue
                details[i] = Detail(picture, place, left, top)
                invalidate()
            }
        }
    }

    // Words and marks.

    /** Finds the words of the pages with something to mark at once, and those of the page that is read a little later: a page that is only leafed through does not need them. */
    private fun loadTexts() {
        for (i in wanted()) {
            val marked = searched.isNotEmpty() || marks.any { it.page == i }
            if (marked || i == reading) loadText(i, if (marked) 0 else TEXT_AFTER_MS)
        }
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
            reveal()
            invalidate()
        }
    }

    /** Marks the quotes of the user on the pages. */
    fun markQuotes(marks: List<PageMark>) {
        if (marks == this.marks) return
        this.marks = marks
        marked.clear()
        loadTexts()
        invalidate()
    }

    /** The marks of a page whose words are really there. A quote whose words are gone is only listed. */
    private fun marksOn(i: Int): List<Pair<PageMark, TextRange>> {
        val text = texts[i] ?: return emptyList()
        return marked.getOrPut(i) { marks.filter { it.page == i }.mapNotNull { mark -> text.locate(mark.words, mark.letters)?.let { mark to it } } }
    }

    /** Marks the words of [query] on the pages. [current] is the page and the number on it of the place that stands out. */
    fun markFound(query: String, current: Pair<Int, Int>?) {
        if (query == searched && current == this.current) return
        if (query != searched) found.clear()
        searched = query
        this.current = current
        revealing = current != null
        loadTexts()
        reveal()
        invalidate()
    }

    /** Moves the pages so that the place that stands out can be seen, as soon as it is known. */
    private fun reveal() {
        val (page, nth) = current?.takeIf { revealing } ?: return
        val text = texts[page] ?: return
        val place = shown().find { it.first == page }?.second ?: return
        if (!isDrawn(page)) return
        revealing = false
        val areas = foundOn(page).let { it.getOrNull(nth) ?: it.lastOrNull() }?.let(text.letters::areas).orEmpty().map(lettersOn(page, place)::toScreen)
        val area = areas.firstOrNull() ?: return
        val x = if (area.left < 0 || area.right > width) width / 2f - (area.left + area.right) / 2 else 0f
        val y = if (area.top < 0 || areas.last().bottom > height) height / 3f - area.top else 0f
        if (x == 0f && y == 0f) return
        reveal(x, y)
        rest()
    }

    /** Moves the pages to a found place, which is no reading. */
    protected open fun reveal(dx: Float, dy: Float) = moveBy(dx, dy)

    private fun foundOn(i: Int): List<TextRange> {
        val text = texts[i]?.takeIf { searched.isNotEmpty() } ?: return emptyList()
        return found.getOrPut(i) { text.find(searched) }
    }

    override fun clearSelection() = selection.clear()

    // Drawing.

    /** Draws a page that is moved [dx] to the side. */
    protected fun drawPage(canvas: Canvas, i: Int, place: PagePlace, dx: Float = 0f) {
        val page = pages[i] ?: return
        val shown = place.apply(area(i)).apply { offset(dx, 0f) }
        canvas.save()
        canvas.clipRect(dx, 0f, dx + width, height.toFloat())
        if (page.picture == null) {
            canvas.drawText(brokenPage, dx + width / 2f, shown.centerY(), message)
        } else {
            canvas.drawBitmap(page.picture, null, shown, paint)
            details[i]?.takeIf { dx == 0f }?.let {
                val factor = place.zoom / it.place.zoom
                val left = (it.left - it.place.x) * factor + place.x
                val top = (it.top - it.place.y) * factor + place.y
                canvas.clipRect(shown)
                canvas.drawBitmap(it.picture, null, RectF(left, top, left + it.picture.width * factor, top + it.picture.height * factor), paint)
            }
            drawMarks(canvas, i, lettersOn(i, place), dx)
        }
        canvas.restore()
    }

    protected fun drawSelection(canvas: Canvas) {
        if (selection.range == null) return
        selection.place = lettersOn(selected, shown().find { it.first == selected }?.second ?: return)
        selection.draw(canvas, look!!.accent)
    }

    /** Over the finished page, so that the marks have their own color on dark paper too. */
    private fun drawMarks(canvas: Canvas, i: Int, place: LetterPlace, dx: Float) {
        val text = texts[i] ?: return
        for ((mark, range) in marksOn(i)) for (area in text.letters.areas(range).map(place::toScreen)) {
            val ink = quoteInk(mark.color, look!!.accent, look!!.dark)
            markPaint.color = ink.line
            if (mark.noted) canvas.drawRect(area.left + dx, area.bottom - density, area.right + dx, area.bottom, markPaint)
            markPaint.color = ink.fill
            canvas.drawRect(area.left + dx, area.top, area.right + dx, area.bottom, markPaint)
        }
        val chosen = current?.takeIf { it.first == i }?.second
        val places = foundOn(i)
        places.forEachIndexed { k, range ->
            markPaint.color = look!!.accent
            // The page may count a place less than the search in the whole book.
            markPaint.alpha = if (chosen != null && k == chosen.coerceAtMost(places.lastIndex)) CHOSEN_ALPHA else FOUND_ALPHA
            for (area in text.letters.areas(range).map(place::toScreen)) canvas.drawRect(area.left + dx, area.top, area.right + dx, area.bottom, markPaint)
        }
    }

    /** From the unit of a page to the screen. */
    private fun lettersOn(i: Int, place: PagePlace): LetterPlace {
        val shown = place.apply(area(i))
        val page = pages[i] ?: return LetterPlace()
        val scale = shown.width() / page.size.width
        return LetterPlace(scale, shown.left - page.left * scale, shown.top - page.top * scale)
    }

    /** The page at this height of the screen, or the nearest one. */
    private fun pageAt(y: Float): Pair<Int, PagePlace>? = shown().minByOrNull { (i, place) -> place.apply(area(i)).let { maxOf(it.top - y, y - it.bottom, 0f) } }

    // Fingers.

    /** [TURN] pulls a page to the side, [MOVE] moves the pages under the finger, and [SLIDE] sets the brightness. */
    protected enum class Drag { NONE, TURN, MOVE, SLIDE }

    private val zoomGesture = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) = rest()
        },
    ).apply { isQuickScaleEnabled = false }

    private fun isCenter(x: Float) = x in width * 0.3f..width * 0.7f

    /** On which side of the screen the next page is: 1 is the right one. */
    protected val nextSide get() = if (look?.rightToLeft == true) -1 else 1

    private val taps = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            // At the edges a tap turns at once. Only in the middle it may become a double tap.
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (dismissing) return true.also { clearSelection() }
                if (stopped) return true
                if (!isCenter(e.x) && !onTap()) linkAt(e.x, e.y)?.let(onLink) ?: turn(if (e.x < width / 2) -nextSide else nextSide)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!dismissing && !stopped && isCenter(e.x) && !onTap()) linkAt(e.x, e.y)?.let(onLink) ?: quoteAt(e.x, e.y)?.let(onQuote) ?: performClick()
                return true
            }

            override fun onLongPress(e: MotionEvent) = beginSelection()

            // Android calls it a double tap as soon as the finger is down again, but it may be a swipe
            // right after a tap. Only a finger that is lifted without having moved has tapped.
            override fun onDoubleTapEvent(e: MotionEvent): Boolean {
                if (e.actionMasked != MotionEvent.ACTION_UP || decided) return true
                if (!isCenter(e.x)) return onSingleTapUp(e)
                toggleZoom(e.x, e.y)
                rest()
                return true
            }
        },
    )

    override fun performClick(): Boolean {
        super.performClick()
        onCenterTap()
        return true
    }

    private fun linkAt(x: Float, y: Float): PageLink? {
        if (passing) return null
        val (page, place) = pageAt(y) ?: return null
        val links = pages[page]?.links?.takeIf { it.isNotEmpty() } ?: return null
        val at = lettersOn(page, place)
        return links.linkAt((x - at.x) / at.scale, (y - at.y) / at.scale, LINK_REACH * density / at.scale)
    }

    /** The shortest quote at this place, because of several that share a word it could not be reached otherwise. */
    private fun quoteAt(x: Float, y: Float): Long? {
        if (passing) return null
        val (page, place) = pageAt(y) ?: return null
        val at = lettersOn(page, place)
        val letter = texts[page]?.letters?.letterUnder((x - at.x) / at.scale, (y - at.y) / at.scale) ?: return null
        return marksOn(page).filter { (_, range) -> letter >= range.start && letter < range.end }.minByOrNull { (_, range) -> range.end - range.start }?.first?.id
    }

    /** A finger was held on the page. */
    private fun beginSelection() {
        val page = pageAt(downY)?.first ?: return
        val held = ++touches
        // The words may still be on their way.
        textJobs.remove(page)?.cancel()
        loadText(page, wait = 0)
        val loading = textJobs[page]
        scope.launch {
            loading?.join()
            // The finger may be gone or moving by now.
            if (held != touches || decided) return@launch
            val text = texts[page]
            val at = lettersOn(page, shown().find { it.first == page }?.second ?: return@launch)
            if (text == null || text.letters.isEmpty || text.letters.distance((downX - at.x) / at.scale, (downY - at.y) / at.scale) * at.scale > REACH * density) return@launch onNoWords()
            selected = page
            selection.letters = text.letters
            selection.place = at
            selection.begin(downX, downY)
        }
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    protected val flingSpeed = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    protected val density = context.resources.displayMetrics.density
    private var tracker: VelocityTracker? = null

    /** Whether a finger is on the page. */
    protected val touching get() = tracker != null

    /** A tap beside the selection only takes it away. */
    private var dismissing = false

    /** The finger has only stopped the pages. */
    private var stopped = false

    /** The page was moving to the side when the finger came, so the finger was not meant for a link or a quote. */
    private var passing = false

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
            stopped = isRolling
            caught()
            passing = shown().isEmpty()
            decided = false
            downX = event.x
            downY = event.y
            shown().find { it.first == selected }?.let { (page, place) -> selection.place = lettersOn(page, place) }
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
                if (drag == Drag.TURN) letGo(0f, mayTurn = false)
                if (drag == Drag.SLIDE) onEdgeSlide(null)
                decided = true
                drag = Drag.NONE
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val rest = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(rest)
                lastY = event.getY(rest)
                if (event.pointerCount == 2 && canMove()) drag = Drag.MOVE
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) drag(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val lifted = event.actionMasked == MotionEvent.ACTION_UP
                val speed = tracker?.apply { computeCurrentVelocity(1000) }
                when (drag) {
                    Drag.NONE -> Unit
                    Drag.TURN -> letGo(if (lifted) speed?.xVelocity ?: 0f else 0f, lifted)
                    Drag.SLIDE -> onEdgeSlide(null)
                    Drag.MOVE -> if (lifted) fling(speed?.xVelocity ?: 0f, speed?.yVelocity ?: 0f) else rest()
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

    /** Whether some of the pages is outside of the screen, so that a finger can move them. */
    protected abstract fun canMove(): Boolean

    /** Whether the finger went down where it sets the brightness. */
    protected val isAtBrightness get() = downX < width * EDGE

    private fun drag(event: MotionEvent) {
        if (!decided) {
            val dx = event.x - downX
            val dy = event.y - downY
            if (abs(dx) <= touchSlop && abs(dy) <= touchSlop) return
            decided = true
            drag = dragFor(dx, dy)
            if (drag == Drag.TURN) clearSelection()
            lastX = event.x
            lastY = event.y
            downX = event.x
            downY = event.y
        }
        when (drag) {
            Drag.NONE -> Unit
            Drag.TURN -> pull(event.x - downX)
            Drag.MOVE -> moveBy(event.x - lastX, event.y - lastY)
            Drag.SLIDE -> onEdgeSlide((downY - event.y) / height)
        }
        lastX = event.x
        lastY = event.y
    }

    protected companion object {
        private const val TAG = "FixedView"
        const val MAX_ZOOM = 6f

        /** The largest picture of a page, which takes four bytes for each. More detail is drawn only for the visible part. */
        private const val MAX_PIXELS = 8_000_000f

        /** How long a page has to be on the screen before its words are found, and how far from them a finger may be, in dp. */
        private const val TEXT_AFTER_MS = 400L
        private const val REACH = 40f

        /** How far beside a link a finger may be, in dp. */
        private const val LINK_REACH = 6f

        private const val FOUND_ALPHA = 0x40
        private const val CHOSEN_ALPHA = 0x90

        /** The part of the width at the left where a finger sets the brightness. */
        private const val EDGE = 0.15f
    }
}
