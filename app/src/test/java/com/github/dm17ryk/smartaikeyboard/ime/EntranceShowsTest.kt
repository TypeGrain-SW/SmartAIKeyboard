package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Looper
import android.view.View
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.EntranceAnimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * The entrance (#49) plays when the keyboard opens, and ends by itself (#331). Android calls
 * onWindowShown on every show request, also while the keyboard is shown: an app restarting its field
 * (Instagram, Telegram) or a tap in the field. Each used to play the entrance again on keys already
 * drawn, where it waited for some other redraw to start, or never started: the #286 safety net then
 * ended it and logged `entrance_stall` (`noEnd`, `noFrame`).
 */
@RunWith(RobolectricTestRunner::class)
class EntranceShowsTest {

    @Test
    fun `a field restart during the entrance lets it end by itself, once`() = withKeyboard { keyboard, entrance, stalls ->
        idleFor(FIRST_FRAMES_MS)
        assertTrue("the entrance did not start on the first show", entrance.playing)

        keyboard.restartField()
        idleFor(RESTART_GAP_MS)
        keyboard.restartField()
        idleFor(SETTLE_MS)

        assertFalse("the entrance is still under way", entrance.playing)
        assertEquals("entrances ended", 1, entrance.ends)
        assertTrue("stall logged: $stalls", stalls.isEmpty())
        assertKeysWhole(keyboard)
    }

    @Test
    fun `a show request while shown plays no entrance`() = withKeyboard { keyboard, entrance, stalls ->
        idleFor(SETTLE_MS)
        assertEquals(1, entrance.ends)

        keyboard.restartField()
        assertFalse("the entrance played again on a keyboard already shown", entrance.playing)
        idleFor(SETTLE_MS)
        assertEquals(1, entrance.ends)
        assertTrue("stall logged: $stalls", stalls.isEmpty())
        assertKeysWhole(keyboard)
    }

    @Test
    fun `the keyboard opened again plays its entrance again`() = withKeyboard { keyboard, entrance, stalls ->
        idleFor(SETTLE_MS)

        keyboard.hideAndShow()
        assertTrue("no entrance when the keyboard opened again", entrance.playing)
        idleFor(SETTLE_MS)
        assertEquals(2, entrance.ends)
        assertTrue("stall logged: $stalls", stalls.isEmpty())
        assertKeysWhole(keyboard)
    }

    /** Starts the keyboard cold (#286), with its stall log caught, and hands it to [check]. */
    private fun withKeyboard(check: (KeyboardHarness, EntranceAnimator, List<EntranceAnimator.Stall>) -> Unit) {
        applyScreen(Device.PHONE, Look.DARK)
        // Frames come only as the test moves the clock, so the entrance plays at its own pace.
        ShadowChoreographer.setPaused(true)
        KeyboardHarness(Look.DARK).use { keyboard ->
            keyboard.startCold("en")
            val stalls = mutableListOf<EntranceAnimator.Stall>()
            keyboard.keyboardView.onEntranceStalled = { stalls += it }
            check(keyboard, entranceOf(keyboard.keyboardView), stalls)
        }
    }

    private fun entranceOf(view: DynamicKeyboardView): EntranceAnimator =
        DynamicKeyboardView::class.java.getDeclaredField("entrance").apply { isAccessible = true }.get(view) as EntranceAnimator

    private fun assertKeysWhole(keyboard: KeyboardHarness) {
        val keys = EntranceAnimator.keyRows(keyboard.keysContainer).flatten()
        assertTrue("no keys", keys.isNotEmpty())
        val notWhole = keys.filter { it.alpha < 1f || it.scaleX != 1f || it.translationY != 0f || it.visibility != View.VISIBLE }
        assertEquals("keys not whole (of ${keys.size})", 0, notWhole.size)
    }

    /** Moves the clock [ms] on, a frame at a time: with the frames paused, each step brings the frame then due. */
    private fun idleFor(ms: Long) {
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        var left = ms
        while (left > 0) {
            val step = minOf(FRAME_MS, left)
            looper.idleFor(Duration.ofMillis(step))
            left -= step
        }
    }

    private companion object {
        /** About one frame at 60 Hz. */
        const val FRAME_MS = 16L
        /** Enough for the entrance's first frames, well before its end. */
        const val FIRST_FRAMES_MS = 50L
        /** Instagram's field restarted twice within 0.6 s (#331). */
        const val RESTART_GAP_MS = 300L
        /** Past any entrance's limit. */
        const val SETTLE_MS = 5_000L
    }
}
