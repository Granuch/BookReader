package io.github.granuch.tomesmith.reader

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.graphics.toColorInt
import io.github.granuch.tomesmith.book.SearchHit
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sign
import org.json.JSONArray

/** A quote of the user in the text. */
data class QuoteMark(val id: Long, val range: TextRange, val noted: Boolean)

/** [settled] is false while a finger is still changing it. [below] says that it lies in the lower part of the page. */
data class Selection(val range: TextRange, val settled: Boolean, val below: Boolean)

/**
 * Shows a book page by page. Every part of the book is a web page of its own whose columns are the
 * screens. The current part lies on top; its neighbors are prepared underneath, already drawn, so
 * that crossing into them looks the same as any other page turn.
 *
 * The web pages never receive touches and run no scripts of their own.
 */
class BookPagerView(context: Context) : FrameLayout(context), Pager {
    /** Called when a page has come to rest. [turned] is false for the page shown after opening. */
    var onPage: (page: Page, turned: Boolean) -> Unit = { _, _ -> }
    var onCenterTap: () -> Unit = {}

    /** Called with the target of a link that was tapped. */
    var onLink: (String) -> Unit = {}

    /** Called with the quote that was tapped. */
    var onQuote: (Long) -> Unit = {}

    /** Called when text was selected, when a finger begins to change the selection, and with null when it is gone. */
    var onSelection: (Selection?) -> Unit = {}

    /** Called when the text cannot be shown. No page is reported then, so the saved place stays. */
    var onFailure: () -> Unit = {}

    /**
     * Called while a finger slides up or down along the left edge, with the distance from where it
     * began: 1 is the whole height upwards. Null when the finger is lifted.
     */
    var onEdgeSlide: (Float?) -> Unit = {}

    /** Gives the font file with this name. Called from a thread of the engine. */
    var fonts: (String) -> InputStream? = { null }

    private var book: OpenBook? = null
    private var style: PageStyle? = null

    /** The character that has to stay on the screen when the pages are laid out again. */
    private var anchor = 0

    private val parts = HashMap<Int, PartView>()

    /** The page with the old look, kept on top until the new one is ready, so that nothing flashes. */
    private var outgoing: PartView? = null
    private var index = 0
    private var animator: ValueAnimator? = null

    /** Turns that wait until the next part is ready: how many, and forward (above 0) or back. */
    private var pendingTurns = 0
    private var reports = 0

    /** The links on the current page, found in advance so that a tap never has to wait. */
    private var links = emptyList<Pair<String, RectF>>()
    private val linkReach = 12 * context.resources.displayMetrics.density

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingSpeed = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var dragFrom = 0f
    private var sliding = false
    private var slideFrom = 0f

    // Decided once for a drag: the page must not jump when the next part becomes ready in the middle of it.
    private var canGoBack = false
    private var canGoOn = false
    private var touching = false

    private val selector = TextSelector()

    /** The letters of the current page; null until somebody needs them. */
    private var letters: PageLetters? = null

    /** Whether the finger is changing the selection, and what lies between it and the end it holds. */
    private var selecting = false
    private var gripX = 0f
    private var gripY = 0f
    private var fingerX = 0f
    private var fingerY = 0f
    private val density = context.resources.displayMetrics.density
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hold = Runnable { beginSelection() }

    /** The finger waits at the end of the page, so the selection goes on over the next one. */
    private val turnWhileSelecting = Runnable {
        val step = selector.wantedTurn
        if (selecting && step != 0) if (canTurn(step)) turn(step) else if (isComing(step)) waitForTurn()
    }

    private fun waitForTurn() {
        postDelayed(turnWhileSelecting, TURN_AFTER_MS)
    }
    private var moved = false

    /** A tap beside the selection only takes it away. */
    private var dismissing = false
    private var dragging = false

    fun open(book: OpenBook, style: PageStyle, offset: Int) {
        this.book = book
        this.style = style
        anchor = offset
        setBackgroundColor(style.background.toColorInt())
        rebuild()
    }

    /** Changes the look and stays at the same place in the text. */
    fun restyle(style: PageStyle) {
        if (style == this.style) return
        val before = this.style
        this.style = style
        // The way of turning pages is not a part of the page.
        if (before != null && before.copy(settings = before.settings.copy(animation = style.settings.animation)) == style) return
        setBackgroundColor(style.background.toColorInt())
        rebuild(keepShown = true)
    }

    /** Goes one page forward (1) or back (-1). */
    fun turn(step: Int) {
        finishAnimation()
        when {
            pendingTurns * step < 0 -> pendingTurns += step
            canTurn(step) -> animate(-step * width.toFloat(), step)
            isComing(step) -> pendingTurns += step
        }
    }

    /** Whether the neighboring part exists, but is still being laid out. */
    private fun isComing(step: Int) = (parts[index]?.pages ?: 0) > 0 && parts[index + step]?.pages == 0

    /** Makes up for the turns that had to wait. Under a finger the page stays where it is. */
    private fun turnPending() {
        if (touching) return
        while (pendingTurns != 0) {
            val step = pendingTurns.sign
            finishAnimation()
            if (!canTurn(step)) {
                if (!isComing(step)) pendingTurns = 0
                return
            }
            pendingTurns -= step
            animate(-step * width.toFloat(), step)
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
            report(turned = false)
        }
    }

    private fun partWith(offset: Int): Int = book!!.content.parts.indexOfLast { it.start <= offset }.coerceAtLeast(0)

    private var hits = emptyList<SearchHit>()
    private var currentHit = -1
    private var quotes = emptyList<QuoteMark>()

    /** Marks the quotes of the user in the text. */
    fun markQuotes(quotes: List<QuoteMark>) {
        if (quotes == this.quotes) return
        this.quotes = quotes
        parts.values.forEach { if (it.pages > 0) mark(it) }
    }

    /** Marks the found words on the pages; [current] is the index of the one that stands out. */
    fun mark(hits: List<SearchHit>, current: Int) {
        if (hits === this.hits && current == currentHit || hits.isEmpty() && this.hits.isEmpty()) return
        this.hits = hits
        currentHit = current
        parts.values.forEach { if (it.pages > 0) mark(it) }
    }

    private fun mark(part: PartView) {
        val (start, length) = book!!.content.parts[part.index].let { it.start to it.length }
        // A quote may go on in the next part.
        fun list(ranges: List<TextRange>) = ranges.filter { it.start < start + length && it.end > start && it.end > it.start }
            .joinToString(",", "[", "]") { "[${maxOf(it.start, start)},${minOf(it.end, start + length)}]" }
        fun SearchHit.range() = TextRange(this.start, end)
        val (noted, plain) = quotes.partition { it.noted }
        // The later ones lie on top.
        val sets = listOf(
            "quote" to plain.map { it.range },
            "noted" to noted.map { it.range },
            "found" to hits.map { it.range() },
            "current" to listOfNotNull(hits.getOrNull(currentHit)?.range()),
        )
        part.web.evaluateJavascript("mark({${sets.joinToString(",") { (name, ranges) -> "$name:${list(ranges)}" }}})") {
            // Everything still works, only without a color.
            if (it != "true") Log.w(TAG, "The places cannot be marked: $it")
        }
    }

    fun release() {
        removeCallbacks(hold)
        removeCallbacks(turnWhileSelecting)
        animator?.removeAllListeners()
        animator?.cancel()
        clear()
        book = null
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

    private fun rebuild(keepShown: Boolean = false) {
        if (book == null) return
        clearSelection()
        letters = null
        links = emptyList()
        if (width == 0 || height == 0) return
        finishAnimation()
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
        parts[i] = PartView(i).also { it.load(pageHtml(content.parts[i], content.language, style!!)) }
    }

    private fun onReady(part: PartView) {
        if (part.index == index) {
            outgoing?.destroy()
            outgoing = null
            show(0f)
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

    private fun canTurn(step: Int): Boolean {
        val part = parts[index] ?: return false
        return part.pages > 0 && (isInside(part, step) || (parts[index + step]?.pages ?: 0) > 0)
    }

    /** Draws the current page moved sideways by [dx], with the neighboring page next to it. */
    private fun show(dx: Float) {
        val part = parts[index] ?: return
        val step = if (dx < 0) 1 else -1
        val inside = dx == 0f || isInside(part, step)
        part.web.translationX = if (inside) 0f else dx
        val from = part.left(part.page)
        part.web.scrollTo(if (inside && dx != 0f) from + ((part.left(part.page + step) - from) * abs(dx) / width).roundToInt() else from, 0)
        for ((i, other) in parts) {
            if (i != index) other.web.translationX = if (!inside && i == index + step) dx + step * width else 0f
        }
    }

    private fun animate(target: Float, step: Int) {
        val from = if (dragging) currentDrag else 0f
        val animation = ValueAnimator.ofFloat(from, target)
        animation.duration = if (style?.settings?.animation == false) 0 else (TURN_MS * abs(target - from) / width).toLong().coerceIn(60, TURN_MS)
        animation.interpolator = DecelerateInterpolator()
        animation.addUpdateListener { show(it.animatedValue as Float) }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                animator = null
                if (step != 0) commit(step) else show(0f)
                if (pendingTurns != 0) post { if (animator == null) turnPending() }
            }
        })
        animator = animation
        animation.start()
    }

    /** Jumps to the end of a running animation, so that quick taps never get lost. */
    private fun finishAnimation() {
        animator?.end()
    }

    private fun commit(step: Int) {
        val part = parts[index] ?: return
        if (isInside(part, step)) {
            part.page += step
            show(0f)
        } else {
            index += step
            parts[index]?.web?.bringToFront()
            show(0f)
            loadNeighbors()
        }
        report(turned = true)
    }

    private fun report(turned: Boolean) {
        val part = parts[index] ?: return
        val number = ++reports
        links = emptyList()
        letters = null
        // The selection goes on where the finger is.
        if (selecting) withLetters { drag() }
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
            // Without text there is no script either, and the failure was reported above.
            val found = if (result == "null") JSONArray() else JSONArray(result)
            links = List(found.length()) { i ->
                val link = found.getJSONArray(i)
                fun side(n: Int) = link.getDouble(n).toFloat()
                link.getString(0) to RectF(side(1), side(2), side(3), side(4))
            }
        }
    }

    private fun withLetters(action: (PageLetters) -> Unit) {
        letters?.let { return action(it) }
        val part = parts[index]?.takeIf { it.pages > 0 } ?: return
        val number = reports
        part.web.evaluateJavascript("lettersOn(${part.page})") { result ->
            if (number != reports || book == null || parts[index] != part || result == "null") return@evaluateJavascript
            val found = letters ?: PageLetters.parse(result)
            letters = found
            // A page may consist of a picture.
            if (!found.isEmpty) action(found)
            invalidate()
        }
    }

    private fun beginSelection() {
        if (animator != null) return
        val number = reports
        withLetters {
            // The finger may be gone or moving by now.
            if (!touching || moved || number != reports) return@withLetters
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            selecting = true
            gripX = 0f
            gripY = 0f
            selector.begin(it, downX, downY)
            changed(settled = false)
        }
    }

    /** Takes hold of an end of the selection that is close enough to the finger. */
    private fun grab(x: Float, y: Float): Boolean {
        val (end, spot) = handles().map { (end, area) -> end to handleCenter(end, area) }
            .minByOrNull { (_, spot) -> hypot(spot.first - x, spot.second - y) } ?: return false
        if (hypot(spot.first - x, spot.second - y) > GRIP * density) return false
        val area = handles().first { it.first == end }.second
        selector.grab(end)
        selecting = true
        gripX = (if (end) area.right else area.left) - x
        gripY = (area.top + area.bottom) / 2 - y
        fingerX = x
        fingerY = y
        changed(settled = false)
        return true
    }

    private fun drag() {
        val letters = letters ?: return
        val before = selector.range
        val turn = selector.wantedTurn
        selector.drag(letters, fingerX + gripX, fingerY + gripY)
        if (selector.range != before) performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
        if (selector.wantedTurn != turn) {
            removeCallbacks(turnWhileSelecting)
            if (selector.wantedTurn != 0) waitForTurn()
        }
        invalidate()
    }

    private fun endSelecting() {
        selecting = false
        removeCallbacks(turnWhileSelecting)
        changed(settled = true)
    }

    private fun changed(settled: Boolean) {
        invalidate()
        val range = selector.range ?: return onSelection(null)
        val areas = letters?.areas(range).orEmpty()
        onSelection(Selection(range, settled, below = areas.isNotEmpty() && areas.first().top > height - areas.last().bottom))
    }

    fun clearSelection() {
        removeCallbacks(hold)
        removeCallbacks(turnWhileSelecting)
        selecting = false
        if (selector.range == null) return
        selector.clear()
        invalidate()
        onSelection(null)
    }

    /** The ends of the selection that lie on this page: whether it is the last one, and its line. */
    private fun handles(): List<Pair<Boolean, Area>> {
        val letters = letters?.takeIf { !it.isEmpty } ?: return emptyList()
        val range = selector.range ?: return emptyList()
        val areas = letters.areas(range)
        if (areas.isEmpty()) return emptyList()
        return listOfNotNull((false to areas.first()).takeIf { range.start >= letters.start }, (true to areas.last()).takeIf { range.end <= letters.end })
    }

    /** Below the line, or above it when there is no room. */
    private fun handleCenter(end: Boolean, area: Area): Pair<Float, Float> {
        val radius = HANDLE * density
        return (if (end) area.right else area.left) to if (area.bottom + 2 * radius <= height) area.bottom + radius else area.top - radius
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val range = selector.range ?: return
        val letters = letters?.takeIf { !it.isEmpty && animator == null } ?: return
        selectionPaint.color = style!!.accent.toColorInt()
        selectionPaint.alpha = 70
        for (area in letters.areas(range)) canvas.drawRect(area.left, area.top, area.right, area.bottom, selectionPaint)
        selectionPaint.alpha = 255
        for ((end, area) in handles()) {
            val (x, y) = handleCenter(end, area)
            canvas.drawRect(x - density, minOf(area.top, y), x + density, maxOf(area.bottom, y), selectionPaint)
            canvas.drawCircle(x, y, HANDLE * density, selectionPaint)
        }
    }

    /** The target of the link at this place or close to it: the mark of a footnote is tiny. */
    private fun linkAt(x: Float, y: Float): String? = links
        .map { (target, area) -> target to hypot(maxOf(area.left - x, x - area.right, 0f), maxOf(area.top - y, y - area.bottom, 0f)) }
        .filter { it.second <= linkReach }.minByOrNull { it.second }?.first

    /** Every part has text, so a page without any is an error page, and the script answers with null. */
    private fun numbers(result: String, count: Int): List<Double>? =
        result.trim('"').split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == count }

    private fun fail(message: String) {
        Log.e(TAG, message)
        onFailure()
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    /** How far the page is moved. */
    private var currentDrag = 0f

    /** How far the finger went. The page follows it only a little when there is nothing to turn to yet. */
    private var fingerDrag = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finishAnimation()
                touching = true
                downX = event.x
                downY = event.y
                moved = false
                tracker = VelocityTracker.obtain()
                dismissing = selector.range != null && !grab(event.x, event.y)
                if (!selecting) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (selecting) {
                fingerX = event.x
                fingerY = event.y
                // A trembling finger must not move the end of the word.
                if (hypot(event.x - downX, event.y - downY) > touchSlop) moved = true
                if (moved) drag()
            } else {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    moved = true
                    removeCallbacks(hold)
                    clearSelection()
                    dragging = abs(dx) > abs(dy)
                    dragFrom = event.x
                    sliding = !dragging && downX < width * EDGE
                    slideFrom = event.y
                    canGoBack = canTurn(-1)
                    canGoOn = canTurn(1)
                }
                if (sliding) onEdgeSlide((slideFrom - event.y) / height)
                if (dragging) {
                    val drag = (event.x - dragFrom).coerceIn(-width.toFloat(), width.toFloat())
                    // The first and the last page only give way a little.
                    fingerDrag = drag
                    currentDrag = if (if (drag < 0) canGoOn else canGoBack) drag else drag / 6
                    show(currentDrag)
                }
            }
            // The other finger takes over from where it is.
            MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(hold)
            MotionEvent.ACTION_POINTER_UP -> if (event.actionIndex == 0 && !selecting) {
                val shift = event.getX(1) - event.x
                downX += shift
                dragFrom += shift
                downY += event.getY(1) - event.y
                slideFrom += event.getY(1) - event.y
            }
            MotionEvent.ACTION_UP -> {
                touching = false
                tracker?.addMovement(event)
                removeCallbacks(hold)
                if (selecting) {
                    endSelecting()
                } else if (dismissing && !moved) {
                    clearSelection()
                } else if (dragging) {
                    release(fingerDrag, tracker?.run { computeCurrentVelocity(1000); xVelocity } ?: 0f)
                } else if (!moved && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                    downX = event.x
                    downY = event.y
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                removeCallbacks(hold)
                if (selecting) endSelecting()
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
            if (pendingTurns != 0 && animator == null) turnPending()
        }
        return true
    }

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
        animate(if (turns) -step * width.toFloat() else 0f, if (turns) step else 0)
        dragging = false
        currentDrag = 0f
        fingerDrag = 0f
    }

    override fun performClick(): Boolean {
        super.performClick()
        val link = linkAt(downX, downY)
        when {
            link != null -> onLink(link)
            downX < width * 0.3f -> turn(-1)
            downX > width * 0.7f -> turn(1)
            else -> tapInTheMiddle(downX, downY)
        }
        return true
    }

    private fun tapInTheMiddle(x: Float, y: Float) {
        val letter = if (quotes.isEmpty()) null else letters?.letterUnder(x, y)
        // Of several quotes that share a word, the shortest one could not be reached otherwise.
        val quote = quotes.filter { letter != null && letter >= it.range.start && letter < it.range.end }.minByOrNull { it.range.end - it.range.start }
        if (quote != null) onQuote(quote.id) else onCenterTap()
    }

    private inner class PartView(val index: Int) {
        val web = WebView(context)

        /** 0 until the part is laid out. */
        var pages = 0
        var page = 0

        /** In pixels of the screen, but not a whole number; see [PAGE_SCRIPT]. */
        private var pageWidth = 0.0
        private var destroyed = false
        private var measuring = false

        @SuppressLint("SetJavaScriptEnabled")
        fun load(html: String) {
            // Needed only for our own calls from outside: the page's policy forbids scripts inside it.
            web.settings.javaScriptEnabled = true
            web.settings.blockNetworkLoads = true
            web.settings.allowFileAccess = false
            web.settings.allowContentAccess = false
            web.isHorizontalScrollBarEnabled = false
            web.isVerticalScrollBarEnabled = false
            web.setBackgroundColor(style!!.background.toColorInt())
            web.webViewClient = Client()
            addView(web, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            web.loadDataWithBaseURL(PAGE_ADDRESS, html, "text/html", "utf-8", null)
        }

        /** Where [page] begins. Rounded once for every page, so the error never adds up. */
        fun left(page: Int): Int = (page * pageWidth).roundToInt()

        fun destroy() {
            destroyed = true
            removeView(web)
            web.destroy()
        }

        /**
         * The width of the letters decides about the pages, so the font has to be there first. Today
         * the engine finishes loading only after the fonts, but nothing promises that.
         */
        private fun awaitFonts(attempts: Int) {
            web.evaluateJavascript("document.fonts.status") { status ->
                when {
                    destroyed -> Unit
                    status == "\"loading\"" && attempts > 0 -> postDelayed({ if (!destroyed) awaitFonts(attempts - 1) }, 16)
                    else -> whenDrawn { measure() }
                }
            }
        }

        private fun measure() {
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
                if (hits.isNotEmpty() || quotes.isNotEmpty()) mark(this)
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

        private fun whenDrawn(action: () -> Unit) {
            web.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (!destroyed) action()
                }
            })
        }

        private inner class Client : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                whenDrawn {
                    if (!measuring) {
                        measuring = true
                        awaitFonts(attempts = 200)
                    }
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            /** Pictures come from the book; anything else inside the page gets an empty answer. */
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // The text itself, given to `loadDataWithBaseURL`, comes through here as well.
                if (request.isForMainFrame) return null
                val font = request.url.path?.takeIf { it.startsWith(FONT_PATH) }?.let { fonts(it.removePrefix(FONT_PATH)) }
                if (font != null) return WebResourceResponse("font/ttf", null, font)
                val id = request.url.takeIf { it.path == "/image" }?.getQueryParameter("id")
                val data = id?.let { book?.image(it) }
                    ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArray(0).inputStream())
                val type = if (id.endsWith(".svg", ignoreCase = true)) "image/svg+xml" else "image/jpeg"
                return WebResourceResponse(type, null, data.inputStream())
            }

            /** Android may stop the engine to free memory. Without this it would close the whole app. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.w(TAG, "The page engine was stopped, crash: ${detail.didCrash()}")
                // All parts share one engine, so each of them gets here; the first one rebuilds everything.
                post { if (!destroyed) rebuild() }
                return true
            }
        }
    }

    private companion object {
        const val TAG = "BookPagerView"
        const val TURN_MS = 220L

        /** The part of the width on the left where sliding up and down has a meaning of its own. */
        const val EDGE = 0.15f

        /** The size of the round ends of a selection, and how far from them a finger still takes hold, in dp. */
        const val HANDLE = 9f
        const val GRIP = 32f

        /** How long a finger waits at the end of the page before the selection goes on over the next one. */
        const val TURN_AFTER_MS = 700L
    }
}
