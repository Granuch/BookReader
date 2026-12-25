package io.github.granuch.tomesmith.reader

import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.View
import io.github.granuch.tomesmith.data.QuoteColor
import kotlin.math.hypot

/** A quote of the user in the text. */
data class QuoteMark(val id: Long, val range: TextRange, val noted: Boolean, val color: QuoteColor = QuoteColor.BLUE)

/**
 * [settled] is false while a finger is still changing it. [below] says that it lies in the lower part of the
 * screen. In a PDF [range] counts the letters of one [page], and [words] is what they say.
 */
data class Selection(val range: TextRange, val settled: Boolean, val below: Boolean, val page: Int? = null, val words: String? = null)

/** How letters get to the screen: enlarged [scale] times and moved. */
data class LetterPlace(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun toScreen(area: Area) = Area(area.left * scale + x, area.top * scale + y, area.right * scale + x, area.bottom * scale + y)
}

/** The selected text of a [view]: what a finger does with it, and how it looks. The view decides when that happens. */
class SelectionTool(private val view: View) {
    /** The letters on the screen; null until somebody needs them. */
    var letters: PageLetters? = null

    /** Where they are at the moment. */
    var place = LetterPlace()

    /** Called with every change that others have to know, and with null when the selection is gone. */
    var onChange: (Selection?) -> Unit = {}

    private val selector = TextSelector()
    private val density = view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** What lies between the finger and the end it holds. */
    private var gripX = 0f
    private var gripY = 0f
    private var fingerX = 0f
    private var fingerY = 0f

    /** Whether the finger is changing the selection. */
    var selecting = false
        private set

    val range: TextRange? get() = selector.range

    /** Which page the finger asks for; see [TextSelector.wantedTurn]. */
    val wantedTurn: Int get() = selector.wantedTurn

    private fun toLetters(x: Float, y: Float) = (x - place.x) / place.scale to (y - place.y) / place.scale

    /** A finger was held on the text. */
    fun begin(x: Float, y: Float) {
        val letters = letters ?: return
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        selecting = true
        gripX = 0f
        gripY = 0f
        val (at, line) = toLetters(x, y)
        selector.begin(letters, at, line)
        changed(settled = false)
    }

    /** Takes hold of an end of the selection that is close enough to the finger. */
    fun grab(x: Float, y: Float): Boolean {
        val (end, area) = handles().minByOrNull { (end, area) -> handleCenter(end, area).let { (left, top) -> hypot(left - x, top - y) } } ?: return false
        val (left, top) = handleCenter(end, area)
        if (hypot(left - x, top - y) > GRIP * density) return false
        selector.grab(end)
        selecting = true
        gripX = (if (end) area.right else area.left) - x
        gripY = (area.top + area.bottom) / 2 - y
        fingerX = x
        fingerY = y
        changed(settled = false)
        return true
    }

    fun follow(x: Float, y: Float) {
        fingerX = x
        fingerY = y
    }

    /** Pulls the end to the finger. */
    fun drag() {
        val letters = letters ?: return
        val before = selector.range
        val (x, y) = toLetters(fingerX + gripX, fingerY + gripY)
        selector.drag(letters, x, y)
        if (selector.range != before) view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
        view.invalidate()
    }

    fun end() {
        selecting = false
        changed(settled = true)
    }

    fun clear() {
        selecting = false
        if (selector.range == null) return
        selector.clear()
        view.invalidate()
        onChange(null)
    }

    private fun changed(settled: Boolean) {
        view.invalidate()
        val range = selector.range ?: return onChange(null)
        val areas = areas(range)
        onChange(Selection(range, settled, below = areas.isNotEmpty() && areas.first().top > view.height - areas.last().bottom))
    }

    /** On the screen. */
    private fun areas(range: TextRange): List<Area> = letters?.areas(range).orEmpty().map(place::toScreen)

    /** The ends of the selection that lie on this page: whether it is the last one, and its line. */
    private fun handles(): List<Pair<Boolean, Area>> {
        val letters = letters?.takeIf { !it.isEmpty } ?: return emptyList()
        val range = selector.range ?: return emptyList()
        val areas = areas(range)
        if (areas.isEmpty()) return emptyList()
        return listOfNotNull((false to areas.first()).takeIf { range.start >= letters.start }, (true to areas.last()).takeIf { range.end <= letters.end })
    }

    /** Below the line, or above it when there is no room. */
    private fun handleCenter(end: Boolean, area: Area): Pair<Float, Float> {
        val radius = HANDLE * density
        return (if (end) area.right else area.left) to if (area.bottom + 2 * radius <= view.height) area.bottom + radius else area.top - radius
    }

    fun draw(canvas: Canvas, color: Int) {
        val range = selector.range ?: return
        paint.color = color
        paint.alpha = 70
        for (area in areas(range)) canvas.drawRect(area.left, area.top, area.right, area.bottom, paint)
        paint.alpha = 255
        for ((end, area) in handles()) {
            val (x, y) = handleCenter(end, area)
            canvas.drawRect(x - density, minOf(area.top, y), x + density, maxOf(area.bottom, y), paint)
            canvas.drawCircle(x, y, HANDLE * density, paint)
        }
    }

    private companion object {
        /** The size of the round ends of a selection, and how far from them a finger still takes hold, in dp. */
        const val HANDLE = 9f
        const val GRIP = 32f
    }
}
