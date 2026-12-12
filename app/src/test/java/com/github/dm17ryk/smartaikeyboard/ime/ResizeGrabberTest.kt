package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * The grabber at the left of the toolbar (#25): a drag up or down resizes the keyboard as the finger
 * moves, and the height is saved on release as the Keyboard height setting, within its range. A tap,
 * or a drag the system takes back, changes nothing.
 */
@RunWith(RobolectricTestRunner::class)
class ResizeGrabberTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aDragUpMakesTheKeyboardTallerAsTheFingerMovesAndSavesTheHeightOnRelease() = keyboard { keyboard ->
        val grabber = grabber(keyboard)
        val before = keyboard.keysContainer.height
        val dp = app.resources.displayMetrics.density

        val drag = Drag(grabber)
        drag.down()
        drag.move(-60 * dp)
        assertTrue("the keys did not grow while dragging: $before px", keyboard.keysContainer.height > before)
        assertFalse("the height was saved before the release", saved())

        drag.up(-60 * dp)
        val pct = StylePrefs.load(app).heightPct
        assertTrue("saved $pct%", pct > 100 && pct in KeyboardStyle.HEIGHT_RANGE)
        assertTrue("the keys went back after the release", keyboard.keysContainer.height > before)
    }

    @Test
    fun aDragDownPastTheEndStopsAtTheLowestHeight() = keyboard { keyboard ->
        val drag = Drag(grabber(keyboard))
        drag.down()
        drag.move(2_000f)
        drag.up(2_000f)
        assertEquals(KeyboardStyle.HEIGHT_RANGE.first, StylePrefs.load(app).heightPct)
    }

    @Test
    fun aTapChangesNothing() = keyboard { keyboard ->
        val grabber = grabber(keyboard)
        val before = keyboard.keysContainer.height
        val drag = Drag(grabber)
        drag.down()
        drag.up(0f)
        grabber.performClick()
        settle()
        assertEquals(before, keyboard.keysContainer.height)
        assertFalse("a tap saved a height", saved())
    }

    @Test
    fun aDragTheSystemTakesBackLeavesTheHeightAsItWas() = keyboard { keyboard ->
        val before = keyboard.keysContainer.height
        val drag = Drag(grabber(keyboard))
        drag.down()
        drag.move(-80 * app.resources.displayMetrics.density)
        drag.cancel()
        assertEquals(before, keyboard.keysContainer.height)
        assertFalse("a cancelled drag saved a height", saved())
    }

    @Test
    fun theGrabberSaysWhatItDoesAndWhereTheSliderIs() = keyboard { keyboard ->
        val grabber = grabber(keyboard)
        assertTrue(grabber.isImportantForAccessibility)
        assertTrue(grabber.contentDescription.contains(app.getString(R.string.resize_height_slider)))
    }

    @Test
    fun withoutResponsiveKeysTheKeyboardIsAsTallButItsKeysKeepTheirSize() {
        val tall = KeyboardStyle(heightPct = 130)
        val (onArea, onRow) = keysAt(tall)
        val (offArea, offRow) = keysAt(tall.copy(responsiveKeys = false))
        val (_, ownRow) = keysAt(KeyboardStyle())
        assertEquals("the keyboard's height", onArea, offArea)
        assertEquals("the keys' height", ownRow, offRow)
        assertTrue("$offRow px rows, $onRow px responsive", offRow < onRow)
    }

    /** The height of the area under the toolbar and of its first row of keys, for [style]. */
    private fun keysAt(style: KeyboardStyle): Pair<Int, Int> {
        StylePrefs.save(app, style)
        var result = 0 to 0
        keyboard { keyboard ->
            val area = keyboard.keysContainer
            result = area.height to (area.getChildAt(0) as ViewGroup).height
        }
        return result
    }

    private fun keyboard(test: (KeyboardHarness) -> Unit) {
        applyScreen(Device.PHONE, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            test(keyboard)
        }
    }

    private companion object {
        /** Runs the main thread a frame or two on, so a rebuilt keyboard is laid out again. */
        fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
    }

    private fun saved(): Boolean =
        app.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE).contains(KeyboardStyle.HEIGHT)

    private fun grabber(keyboard: KeyboardHarness): View {
        val description = app.getString(R.string.resize_grabber_desc, app.getString(R.string.resize_height_slider))
        return descendants(keyboard.toolbar).singleOrNull { it.contentDescription == description }
            ?: error("no grabber (\"$description\") on the toolbar")
    }

    /** A finger on [view], at its middle; moves are from where it went down, in px, up negative. */
    private class Drag(private val view: View) {
        private val start = SystemClock.uptimeMillis()
        private val x = view.width / 2f
        private val y = view.height / 2f

        fun down() = send(MotionEvent.ACTION_DOWN, 0f)
        fun move(dy: Float) {
            // In small steps, as a finger moves: past the touch slop first.
            val steps = 8
            for (i in 1..steps) send(MotionEvent.ACTION_MOVE, dy * i / steps)
        }
        fun up(dy: Float) = send(MotionEvent.ACTION_UP, dy)
        fun cancel() = send(MotionEvent.ACTION_CANCEL, 0f)

        private fun send(action: Int, dy: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y + dy, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
            settle()
        }
    }
}
