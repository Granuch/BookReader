package io.github.granuch.tomesmith.reader

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * How a page glides to its place from [distance] pixels away, on a screen of this [width]. It begins with the
 * [speed] it already has, in pixels per second and with the same sign as the distance, and becomes slower and
 * slower until it stands: neither the beginning nor the end is a jerk for the eye.
 *
 * The way is `(1 - t)³ · (distance + a · t)`, where `t` goes from 0 to 1. The number `a` follows from the speed.
 */
internal class PageGlide(private val distance: Float, speed: Float, width: Float) {
    val seconds: Float
    private val first: Float

    init {
        // Shorter ways take less time, but not as much less as they are shorter, or they would snap.
        val calm = TURN_MS / 1000f * sqrt((abs(distance) / width).coerceAtMost(1f))
        val closer = -speed * distance.sign
        // With this time a page that was pushed only gets slower. A longer one would lead past the place and back.
        val pushed = if (closer > 0) SLOWING * abs(distance) / closer else calm
        seconds = pushed.coerceIn(calm / 2, calm)
        first = if (closer > 0) -distance.sign * minOf(closer * seconds, SLOWING * abs(distance)) else speed * seconds
    }

    /** How far away the page is after this time. */
    fun at(time: Float): Float {
        val t = part(time)
        val rest = 1 - t
        return rest * rest * rest * (distance + (SLOWING * distance + first) * t)
    }

    /** In pixels per second. */
    fun speedAt(time: Float): Float {
        val t = part(time)
        val rest = 1 - t
        return if (t >= 1f) 0f else rest * rest * (first - (SLOWING + 1) * (SLOWING * distance + first) * t) / seconds
    }

    private fun part(time: Float) = if (seconds > 0) (time / seconds).coerceIn(0f, 1f) else 1f

    companion object {
        /** How long a page needs for the whole width. The eye can follow it, and a held finger selects only later. */
        const val TURN_MS = 360L

        /** The exponent of the way. */
        private const val SLOWING = 3f

        /** The same way as a part of the whole, for a movement that begins at rest. */
        fun ease(t: Float): Float = 1 - (1 - t) * (1 - t) * (1 - t) * (1 + SLOWING * t)
    }
}

/**
 * Moves a page with every new picture of the screen, however many of them it shows in a second. [onMove] gets the
 * new place, and [onRest] is called once when the page has arrived.
 *
 * An animator would do nearly the same, but it counts in whole milliseconds, which is uneven with 120 pictures in a
 * second, and the battery saver may turn it off.
 */
internal class PageMotion(private val onMove: (Float) -> Unit, private val onRest: () -> Unit) {
    private var glide: PageGlide? = null
    private var goal = 0f
    private var width = 0f
    private var time = 0f
    private var last = 0L
    private val step = Choreographer.FrameCallback(::draw)

    val isRunning get() = glide != null

    /** In pixels per second. */
    val speed get() = glide?.speedAt(time) ?: 0f

    /** Begins at [from], or changes the direction of a page that is already on its way. */
    fun start(from: Float, goal: Float, speed: Float, width: Int) {
        this.width = width.coerceAtLeast(1).toFloat()
        val next = PageGlide(from - goal, speed, this.width)
        if (glide == null) {
            last = SystemClock.uptimeMillis() * 1_000_000
            Choreographer.getInstance().postFrameCallback(step)
        }
        glide = next
        this.goal = goal
        time = 0f
    }

    /** The page stays where it is now. */
    fun stop() {
        glide = null
        Choreographer.getInstance().removeFrameCallback(step)
    }

    private fun draw(now: Long) {
        val glide = glide ?: return
        // When the phone was busy, the page goes on from where it was seen last instead of jumping ahead.
        time += (now - last).coerceIn(0, LONGEST_STEP) / 1e9f
        last = maxOf(last, now)
        if (time >= glide.seconds) {
            this.glide = null
            return onRest()
        }
        Choreographer.getInstance().postFrameCallback(step)
        // A page that moves the other way when it is called back may not leave the screen, where nothing is drawn.
        onMove((goal + glide.at(time)).coerceIn(-width, width))
    }

    companion object {
        /** Two pictures on a screen that shows 60 in a second. */
        private const val LONGEST_STEP = 34_000_000L

        /**
         * Whether the user has turned off all animations of the phone, in the accessibility settings or in the
         * developer options. The battery saver may do that too, but then nobody has asked for pages that jump.
         */
        fun isUnwanted(context: Context) = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
