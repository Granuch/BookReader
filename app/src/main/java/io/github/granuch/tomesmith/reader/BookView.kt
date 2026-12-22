package io.github.granuch.tomesmith.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.graphics.toColorInt
import io.github.granuch.tomesmith.book.SearchHit
import java.io.InputStream
import kotlin.math.hypot
import org.json.JSONArray

/** A quote of the user in the text. */
data class QuoteMark(val id: Long, val range: TextRange, val noted: Boolean)

/** [settled] is false while a finger is still changing it. [below] says that it lies in the lower part of the page. */
data class Selection(val range: TextRange, val settled: Boolean, val below: Boolean)

/**
 * What turning pages and scrolling have in common: the web pages with the parts of the book, the marks in
 * them, links, and selecting text.
 *
 * The web pages never receive touches and run no scripts of their own.
 */
abstract class BookView(context: Context) : FrameLayout(context), Pager {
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

    protected var book: OpenBook? = null
    protected var style: PageStyle? = null
    protected val density = context.resources.displayMetrics.density
    protected val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    /** The links on the current page, found in advance so that a tap never has to wait. */
    protected var links = emptyList<Pair<String, RectF>>()
    private val linkReach = 12 * context.resources.displayMetrics.density

    /** Whether the text is moving on the screen. */
    protected abstract val isMoving: Boolean

    /** The parts that are laid out. */
    protected abstract val readyParts: List<PartWeb>

    abstract fun open(book: OpenBook, style: PageStyle, offset: Int)

    /** Changes the look and stays at the same place in the text. */
    abstract fun restyle(style: PageStyle)

    /** Goes one screen forward (1) or back (-1). */
    abstract fun turn(step: Int)

    protected abstract fun canTurn(step: Int): Boolean

    /** Whether there is more text in this direction that is still being laid out. */
    protected abstract fun isComing(step: Int): Boolean

    /** Lays everything out again at the same place. */
    protected abstract fun rebuild()

    open fun release() {
        removeCallbacks(hold)
        removeCallbacks(turnWhileSelecting)
        book = null
    }

    /** Another piece of the text is on the screen. */
    protected fun screenChanged() {
        links = emptyList()
        letters = null
        // The selection goes on where the finger is.
        if (selecting) withLetters { drag() }
    }

    protected fun partWith(offset: Int): Int = book!!.content.parts.indexOfLast { it.start <= offset }.coerceAtLeast(0)

    private var hits = emptyList<SearchHit>()
    private var currentHit = -1
    protected var quotes = emptyList<QuoteMark>()

    /** Marks the quotes of the user in the text. */
    fun markQuotes(quotes: List<QuoteMark>) {
        if (quotes == this.quotes) return
        this.quotes = quotes
        readyParts.forEach(::mark)
    }

    /** Marks the found words on the pages; [current] is the index of the one that stands out. */
    fun mark(hits: List<SearchHit>, current: Int) {
        if (hits === this.hits && current == currentHit || hits.isEmpty() && this.hits.isEmpty()) return
        this.hits = hits
        currentHit = current
        readyParts.forEach(::mark)
    }

    /** A new part gets the marks that are already there. */
    protected fun markNew(part: PartWeb) {
        if (hits.isNotEmpty() || quotes.isNotEmpty()) mark(part)
    }

    private fun mark(part: PartWeb) {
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

    protected var downX = 0f
    protected var downY = 0f
    protected var touching = false

    /** Whether the finger went further than a finger trembles. */
    protected var moved = false

    /** A tap beside the selection only takes it away. */
    private var dismissing = false

    private val selector = TextSelector()

    /** The letters of the current page; null until somebody needs them. */
    private var letters: PageLetters? = null

    /** Whether the finger is changing the selection, and what lies between it and the end it holds. */
    protected var selecting = false
        private set
    private var gripX = 0f
    private var gripY = 0f
    private var fingerX = 0f
    private var fingerY = 0f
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

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    /** The first finger is down. It may take hold of the selection. */
    protected fun touchBegins(event: MotionEvent) {
        touching = true
        moved = false
        downX = event.x
        downY = event.y
        dismissing = selector.range != null && !grab(event.x, event.y)
        if (!selecting) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
    }

    /** Whether the movement changes the selection and nothing else. */
    protected fun touchSelects(event: MotionEvent): Boolean {
        if (!selecting) return false
        fingerX = event.x
        fingerY = event.y
        // A trembling finger must not move the end of the word.
        if (hypot(event.x - downX, event.y - downY) > touchSlop) moved = true
        if (moved) drag()
        return true
    }

    /** The finger moves the text, so it is not going to select anything. */
    protected fun touchMoves() {
        moved = true
        removeCallbacks(hold)
        clearSelection()
    }

    /** Another finger came. */
    protected fun touchIsNotHeld() {
        removeCallbacks(hold)
    }

    /** Whether the finger was only there for the selection. */
    protected fun touchEnds(): Boolean {
        touching = false
        removeCallbacks(hold)
        when {
            selecting -> endSelecting()
            dismissing && !moved -> clearSelection()
            else -> return false
        }
        return true
    }

    protected fun tap(event: MotionEvent) {
        if (event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()) return
        downX = event.x
        downY = event.y
        performClick()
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

    /** The target of the link at this place or close to it: the mark of a footnote is tiny. */
    private fun linkAt(x: Float, y: Float): String? = links
        .map { (target, area) -> target to hypot(maxOf(area.left - x, x - area.right, 0f), maxOf(area.top - y, y - area.bottom, 0f)) }
        .filter { it.second <= linkReach }.minByOrNull { it.second }?.first

    /** Asks the page for the letters that are on the screen. There is no answer when the screen has changed meanwhile. */
    protected abstract fun askLetters(answer: (PageLetters) -> Unit)

    protected fun withLetters(action: (PageLetters) -> Unit) {
        letters?.let { return action(it) }
        askLetters { found ->
            val kept = letters ?: found
            letters = kept
            // A page may consist of a picture.
            if (!kept.isEmpty) action(kept)
            invalidate()
        }
    }

    private fun beginSelection() {
        if (isMoving) return
        withLetters {
            // The finger may be gone or moving by now.
            if (!touching || moved) return@withLetters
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
        val letters = letters?.takeIf { !it.isEmpty && !isMoving } ?: return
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

    /** Every part has text, so a page without any is an error page, and the script answers with null. */
    protected fun numbers(result: String, count: Int): List<Double>? =
        result.trim('"').split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == count }

    protected fun fail(message: String) {
        Log.e(TAG, message)
        onFailure()
    }

    /** The links in the answer of `linksOn` or `linksBetween`, moved down by [shift]. */
    protected fun parseLinks(result: String, shift: Float = 0f): List<Pair<String, RectF>> {
        // Without text there is no script either, and that failure is reported elsewhere.
        val found = if (result == "null") JSONArray() else JSONArray(result)
        return List(found.length()) { i ->
            val link = found.getJSONArray(i)
            fun side(n: Int) = link.getDouble(n).toFloat()
            link.getString(0) to RectF(side(1), side(2) + shift, side(3), side(4) + shift)
        }
    }

    /** A web page with one part of the book. */
    protected abstract inner class PartWeb(val index: Int) {
        val web = WebView(context)
        protected var destroyed = false
            private set
        private var measuring = false

        /** Everything is drawn and the fonts are there: now places can be measured. */
        protected abstract fun measure()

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

        protected fun whenDrawn(action: () -> Unit) {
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
        const val TAG = "BookView"

        /** The size of the round ends of a selection, and how far from them a finger still takes hold, in dp. */
        const val HANDLE = 9f
        const val GRIP = 32f

        /** How long a finger waits at the end of the page before the selection goes on over the next one. */
        const val TURN_AFTER_MS = 700L
    }
}
