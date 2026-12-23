package io.github.granuch.tomesmith.reader

import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import android.view.KeyEvent.KEYCODE_VOLUME_DOWN
import android.view.KeyEvent.KEYCODE_VOLUME_UP
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumeKeysTest {
    private val turns = ArrayList<Int>()
    private val keys = VolumeKeys()

    private fun send(action: Int, code: Int, repeat: Int = 0) = keys.handle(KeyEvent(0, 0, action, code, repeat))

    @Test fun everyPressTurnsOnePage() {
        keys.onTurn = { turns += it }
        assertEquals(listOf(true, true, true, true), listOf(send(ACTION_DOWN, KEYCODE_VOLUME_DOWN), send(ACTION_DOWN, KEYCODE_VOLUME_DOWN, 1), send(ACTION_DOWN, KEYCODE_VOLUME_DOWN, 2), send(ACTION_UP, KEYCODE_VOLUME_DOWN)))
        assertEquals("A key that stays pressed", listOf(1), turns)
        send(ACTION_DOWN, KEYCODE_VOLUME_UP)
        send(ACTION_UP, KEYCODE_VOLUME_UP)
        assertEquals(listOf(1, -1), turns)
        assertEquals("Other keys are not touched", false, send(ACTION_DOWN, KeyEvent.KEYCODE_A))
    }

    @Test fun withoutAPageTheyChangeTheVolume() {
        assertEquals(listOf(false, false, false), listOf(send(ACTION_DOWN, KEYCODE_VOLUME_UP), send(ACTION_DOWN, KEYCODE_VOLUME_UP, 1), send(ACTION_UP, KEYCODE_VOLUME_UP)))
        // The last page opens a panel, and the key is let go only after that.
        keys.onTurn = { keys.onTurn = null }
        assertEquals(listOf(true, true, true), listOf(send(ACTION_DOWN, KEYCODE_VOLUME_DOWN), send(ACTION_DOWN, KEYCODE_VOLUME_DOWN, 1), send(ACTION_UP, KEYCODE_VOLUME_DOWN)))
        assertEquals(listOf(false, false), listOf(send(ACTION_DOWN, KEYCODE_VOLUME_DOWN), send(ACTION_UP, KEYCODE_VOLUME_DOWN)))
    }
}
