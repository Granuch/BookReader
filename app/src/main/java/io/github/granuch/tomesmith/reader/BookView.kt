package io.github.granuch.tomesmith.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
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
import io.github.granuch.tomesmith.book.isDrawable
import io.github.granuch.tomesmith.book.pictureOf
import java.io.InputStream
import kotlin.math.hypot
import org.json.JSONArray

/**
 * What turning pages and scrolling have in common: the web pages with the parts of the book, the marks in
 * them, links, and selecting text.
 *
 * The web pages never receive touches and run no scripts of their own.
 */
abstract class BookView(context: Context) : FrameLayout(context), Pager {
    var onCenterTap: () -> Unit = {}

    /** Called before a tap does anything else. True means that it has closed what lay over the page, and that was all. */
    var onTap: () -> Boolean = { false }

    /** Called with the target of a link that was tapped. */
    var onLink: (String) -> Unit = {}

    /** Called with the picture on which a finger was held. */
    var onPicture: (String) -> Unit = {}

    /** Called with the quote that was tapped. */
    var onQuote: (Long) -> Unit = {}

    private val selection = SelectionTool(this)

    /** Called when text was selected, when a finger begins to change the selection, and with null when it is gone. */
    var onSelection: (Selection?) -> Unit by selection::onChange

    /** Called when somebody wants to go on after the end of the book. */
    var onEnd: () -> Unit = {}

    /** Called when the text cannot be shown. No page is reported then, so the saved place stays. */
    var onFailure: () -> Unit = {}

    /**
     * Called while a finger slides up or down along the left edge, with the distance from where it
     * began: 1 is the whole height upwards. Null when the finger is lifted.
     */
    var onEdgeSlide: (Float?) -> Unit = {}

    /** Called when another page is on the screen, and when its number is known better. */
    var onNumber: (PageNumber) -> Unit = {}

    /** Gives the font file with this name. Called from a thread of the engine. */
    var fonts: (String) -> InputStream? = { null }

    protected var book: OpenBook? = null
    protected var style: PageStyle? = null
    protected val density = context.resources.displayMetrics.density
    protected val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    /** The links on the current page, found in advance so that a tap never has to wait. */
    private var links = emptyList<Pair<String, RectF>>()

    /** The pictures on the current page, in the same way. */
    private var pictures = emptyList<Pair<String, RectF>>()

    /** A picture was opened by the finger that is still there, so nothing else follows from it. */
    private var pictureHeld = false
    private val linkReach = 12 * context.resources.displayMetrics.density

    /** Whether the text is moving on the screen. */
    protected abstract val isMoving: Boolean

    /** Whether a part for reading is still being laid out. */
    protected abstract val isLoading: Boolean

    /** The parts that are laid out. */
    protected abstract val readyParts: List<PartWeb>

    abstract fun open(book: OpenBook, style: PageStyle, offset: Int)

    /** Changes the look and stays at the same place in the text. */
    abstract fun restyle(style: PageStyle)

    protected abstract fun canTurn(step: Int): Boolean

    /** Whether there is more text in this direction that is still being laid out. */
    protected abstract fun isComing(step: Int): Boolean

    /** Whether the end of the book is on the screen. */
    protected abstract val isAtEnd: Boolean

    /** Lays everything out again at the same place. */
    protected abstract fun rebuild()

    open fun release() {
        stopCounter()
        removeCallbacks(hold)
        removeCallbacks(turnWhileSelecting)
        book = null
    }

    /** Another piece of the text is on the screen. */
    protected fun screenChanged() {
        links = emptyList()
        pictures = emptyList()
        selection.letters = null
        // The selection goes on where the finger is.
        if (selecting) withLetters { drag() }
    }

    /** The sizes of the parts with the look they have now, and the name of that look. */
    private var sizes: PartSizes? = null
    private var look = ""
    private var number: PageNumber? = null

    /** The part that is laid out only to count its pages. It lies below everything else, where nobody sees it. */
    private var counter: PartWeb? = null
    private var mayCount = true
    private val count = Runnable { countNext() }

    /** Asks a part for its size, and what the answer is in the unit of [PartSizes]. */
    protected abstract val sizeScript: String
    protected abstract fun sizeOf(answer: Double): Int

    /** The number of the page on the screen, or null while there is no page. */
    protected abstract fun numberNow(sizes: PartSizes): PageNumber?

    /** Everything is about to be laid out. Pages that were counted stay valid as long as the look is the same. */
    protected fun prepareCount() {
        stopCounter()
        val content = book?.content ?: return
        val screen = "$width-$height-$density-${resources.configuration.fontScale}-${WebView.getCurrentWebViewPackage()?.versionName}"
        val now = lookOf(content, style!!, screen)
        if (now == look && sizes != null) return
        look = now
        sizes = PartSizes(content.parts.map { it.length }, book?.sizes?.get(now))
        number = null
    }

    /** The part [index] was laid out, for reading or for counting. */
    protected fun measured(index: Int, size: Int) {
        val sizes = sizes ?: return
        if (sizes.put(index, size) && sizes.missing == null) book?.sizes?.set(look, sizes.toList())
        if (sizes.missing == null || number == null) tellNumber()
        countSoon(COUNT_AFTER_MS)
    }

    /** Tells the number after [step] pages were turned. After a jump the last number does not matter. */
    protected fun tellNumber(step: Int = 0, jumped: Boolean = false) {
        countSoon(COUNT_AFTER_MS)
        val now = numberNow(sizes ?: return)
        val next = numberAfter(number.takeIf { !jumped }, step, now) ?: return
        if (next == number) return
        number = next
        onNumber(next)
    }

    private fun countSoon(delay: Long) {
        removeCallbacks(count)
        if (mayCount && counter == null && sizes?.missing != null) postDelayed(count, delay)
    }

    /** Lays out one part that nobody has seen yet, and after it the next one. Whoever turns a page goes first. */
    private fun countNext() {
        val content = book?.content ?: return
        val index = sizes?.missing ?: return
        // It goes on when the book is on the screen again.
        if (counter != null || windowVisibility != VISIBLE) return
        if (touching || isMoving || isLoading) return countSoon(COUNT_AFTER_MS)
        val part = CountedPart(index)
        part.load(pageHtml(content.parts[index], content.language, style!!))
        counter = part
    }

    /** The engine does one thing at a time, and the page that is about to come needs it. Counting goes on when the reader rests. */
    protected fun pauseCounter() {
        stopCounter()
        countSoon(COUNT_AFTER_MS)
    }

    protected fun stopCounter() {
        removeCallbacks(count)
        counter?.destroy()
        counter = null
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) countSoon(COUNT_AFTER_MS)
    }

    private inner class CountedPart(index: Int) : PartWeb(index) {
        override fun measure() = web.evaluateJavascript(sizeScript) { result ->
            // Not from inside of the call: the engine that has just answered is closed here.
            post {
                if (destroyed) return@post
                stopCounter()
                val size = numbers(result, 1)?.first()
                if (size == null) {
                    // The guess stays, and reading does not suffer.
                    mayCount = false
                    Log.w(TAG, "The pages of part $index were not counted: $result")
                    return@post
                }
                measured(index, sizeOf(size))
                // The reader has done nothing, so there is no need to wait longer.
                countSoon(COUNT_NEXT_MS)
            }
        }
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

    /** The text was moving when the finger came, so the finger was not meant for a link or a quote. */
    private var passing = false

    /** Whether the finger is changing the selection. */
    protected val selecting: Boolean get() = selection.selecting
    private val hold = Runnable { beginSelection() }

    /** The finger waits at the end of the page, so the selection goes on over the next one. */
    private val turnWhileSelecting = Runnable {
        val step = selection.wantedTurn
        if (selecting && step != 0) if (canTurn(step)) turn(step) else if (isComing(step)) waitForTurn()
    }

    private fun waitForTurn() {
        postDelayed(turnWhileSelecting, TURN_AFTER_MS)
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    /** The first finger is down. It may take hold of the selection. */
    protected fun touchBegins(event: MotionEvent) {
        touching = true
        pauseCounter()
        moved = false
        pictureHeld = false
        passing = isMoving
        downX = event.x
        downY = event.y
        dismissing = selection.range != null && !selection.grab(event.x, event.y)
        if (!selecting) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
    }

    /** Whether the movement changes the selection and nothing else. */
    protected fun touchSelects(event: MotionEvent): Boolean {
        if (pictureHeld) return true
        if (!selecting) return false
        selection.follow(event.x, event.y)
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
            pictureHeld -> pictureHeld = false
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
        if (onTap()) return true
        val link = if (passing) null else linkAt(downX, downY)
        when {
            link != null -> onLink(link)
            downX < width * 0.3f -> turn(-1)
            downX > width * 0.7f -> turn(1)
            else -> tapInTheMiddle(downX, downY)
        }
        return true
    }

    private fun tapInTheMiddle(x: Float, y: Float) {
        val letter = if (passing || quotes.isEmpty()) null else selection.letters?.letterUnder(x, y)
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
        selection.letters?.let { return action(it) }
        askLetters { found ->
            val kept = selection.letters ?: found
            selection.letters = kept
            // A page may consist of a picture.
            if (!kept.isEmpty) action(kept)
            invalidate()
        }
    }

    private fun beginSelection() {
        if (isMoving) return
        pictures.find { (_, area) -> area.contains(downX, downY) }?.let { (picture, _) ->
            pictureHeld = true
            clearSelection()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            return onPicture(picture)
        }
        withLetters {
            // The finger may be gone or moving by now.
            if (!touching || moved) return@withLetters
            selection.begin(downX, downY)
        }
    }

    private fun drag() {
        val turn = selection.wantedTurn
        selection.drag()
        if (selection.wantedTurn != turn) {
            removeCallbacks(turnWhileSelecting)
            if (selection.wantedTurn != 0) waitForTurn()
        }
    }

    private fun endSelecting() {
        removeCallbacks(turnWhileSelecting)
        selection.end()
    }

    override fun clearSelection() {
        removeCallbacks(hold)
        removeCallbacks(turnWhileSelecting)
        selection.clear()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        style?.takeIf { !isMoving }?.let { selection.draw(canvas, it.accent.toColorInt()) }
    }

    /** Every part has text, so a page without any is an error page, and the script answers with null. */
    protected fun numbers(result: String, count: Int): List<Double>? =
        result.trim('"').split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == count }

    protected fun fail(message: String) {
        Log.e(TAG, message)
        onFailure()
    }

    /** Takes the links and pictures from the answers of `linksOn` or `linksBetween`, each moved down by its own distance. */
    protected fun placeLinks(answers: List<Pair<String, Float>>) {
        val links = ArrayList<Pair<String, RectF>>()
        val pictures = ArrayList<Pair<String, RectF>>()
        for ((result, shift) in answers) {
            // Without text there is no script either, and that failure is reported elsewhere.
            val found = if (result == "null") JSONArray() else JSONArray(result)
            for (i in 0 until found.length()) {
                val link = found.getJSONArray(i)
                fun side(n: Int) = link.getDouble(n).toFloat()
                val area = RectF(side(1), side(2) + shift, side(3), side(4) + shift)
                if (link.getString(5) == "IMG") pictureOf(link.getString(0))?.takeIf(::isDrawable)?.let { pictures += it to area } else links += link.getString(0) to area
            }
        }
        this.links = links
        this.pictures = pictures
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
            // The part that is only counted stays below the others.
            addView(web, if (counter == null) 0 else 1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
                post {
                    if (destroyed) return@post
                    // Perhaps one page more was too much for the memory.
                    if (counter != null) mayCount = false
                    rebuild()
                }
                return true
            }
        }
    }

    private companion object {
        const val TAG = "BookView"

        /** How long a finger waits at the end of the page before the selection goes on over the next one. */
        const val TURN_AFTER_MS = 700L

        /** How long the reading rests before pages are counted, and the pause between two parts. */
        const val COUNT_AFTER_MS = 1_000L
        const val COUNT_NEXT_MS = 50L
    }
}
