package io.github.granuch.tomesmith.reader

import android.view.KeyEvent

/** Lets the volume keys turn pages. Everywhere else they do what they always do. */
class VolumeKeys {
    /** Goes one page forward (1) or back (-1). Null while no page is there to be turned. */
    var onTurn: ((step: Int) -> Unit)? = null

    /** Whether the key that is down has turned a page. The rest of this press is then kept from the phone as well. */
    private var held = false

    /** Returns true when the event was meant for the page. */
    fun handle(event: KeyEvent): Boolean {
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return held.also { held = false }
        // A key that stays pressed would rush through the book. It must not begin to change the volume either.
        if (event.repeatCount > 0 && held) return true
        val turn = onTurn ?: return false
        held = true
        turn(step)
        return true
    }
}
