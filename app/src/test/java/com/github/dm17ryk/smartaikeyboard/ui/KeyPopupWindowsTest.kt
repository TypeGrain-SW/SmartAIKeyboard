package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.TimeUnit

/**
 * The previews of tapped keys share one window (#894): a window for every letter meant a new drawing surface for every
 * letter, which hung the emulator's graphics.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyPopupWindowsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val density = activity.resources.displayMetrics.density
    private val keyW = activity.resources.displayMetrics.widthPixels / 10
    private val keyH = (50 * density).toInt()
    private val keys = List(10) { View(activity) }
    private val popup = KeyPopup(activity)
    private val root = FrameLayout(activity)
    private val windows: MutableSet<PopupWindow> = Collections.newSetFromMap(IdentityHashMap())

    init {
        // Frames come 16 ms apart, as on a phone; by default an animation is over at once.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        keys.forEachIndexed { i, key ->
            root.addView(key, FrameLayout.LayoutParams(keyW, keyH).apply { leftMargin = i * keyW; topMargin = 0 })
        }
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pass(100)
    }

    /** Presses key [i] and returns the bubble that shows [letter]. */
    private fun press(i: Int, letter: String): View {
        popup.showSingle(keys[i], letter)
        pass(32)
        windows += window()
        return bubbles().single { it.visibility == View.VISIBLE && letter in texts(it) }
    }

    private fun window(): PopupWindow = shadowOf(activity.application).latestPopupWindow!!

    private fun floor() = window().contentView as ViewGroup

    private fun bubbles() = (0 until floor().childCount).map(floor()::getChildAt)

    private fun texts(v: View) = descendants(v).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    /** Where [bubble] ends, in the coordinates of the keys' window. */
    private fun bottom(bubble: View) =
        (window().contentView.rootView.layoutParams as WindowManager.LayoutParams).y + bubble.y + bubble.height

    /** Lets [ms] go by frame by frame: a single jump of the clock would give an animation one frame only. */
    private fun pass(ms: Long) {
        val main = shadowOf(Looper.getMainLooper())
        var left = ms
        while (left > 0) {
            val step = minOf(left, 16L)
            main.idleFor(step, TimeUnit.MILLISECONDS)
            left -= step
        }
    }

    @Test
    fun `a hundred keys open one window, each bubble whole and right above its key`() {
        var sizes = setOf<Pair<Int, Int>>()
        repeat(100) { n ->
            val key = keys[n % keys.size]
            val letter = ('a' + n % 26).toString()
            val shown = press(n % keys.size, letter)
            pass(300)
            assertEquals("the letter alone", listOf(letter), texts(shown))
            assertEquals("a size a key has", (keyH * 1.3f).toInt(), shown.height)
            assertTrue("${shown.width}px wide", shown.width in keyW..2 * keyW)
            assertEquals("ends where the key begins", IntArray(2).also(key::getLocationInWindow)[1].toFloat(), bottom(shown), 0.5f)
            // The bubble of a top-row key reaches over the app: its window must reach there too, or it is cut off.
            assertTrue("whole: ${shown.y} to ${shown.y + shown.height} of ${window().height}", shown.y >= 0f && shown.y + shown.height <= window().height)
            assertTrue("over its key, on the screen", shown.x >= 0f && shown.x <= key.left && shown.x + shown.width >= key.right && shown.x + shown.width <= window().width)
            assertTrue("full size", shown.alpha == 1f && shown.scaleX == 1f && shown.scaleY == 1f)
            sizes = sizes + (window().width to window().height)
            popup.hideAll()
            pass(if (n % 3 == 0) 20 else 300)
        }
        assertEquals(1, windows.size)
        assertEquals("the window keeps its size: $sizes", 1, sizes.size)
        assertTrue("${bubbles().size} bubbles", bubbles().size <= 2)
        assertFalse("taps go to the keys and the app", window().isTouchable || window().isFocusable)
    }

    @Test
    fun `the bubble goes when the key is let go, the window when typing stops`() {
        val shown = press(0, "a")
        popup.hideAll()
        pass(400)
        assertEquals(View.INVISIBLE, shown.visibility)
        assertTrue("the window waits for the next key", window().isShowing)
        pass(PreviewStage.KEEP_MS)
        assertFalse("the window is gone", window().isShowing)
        assertEquals("the next key shows a bubble again", listOf("b"), texts(press(1, "b")))
    }

    @Test
    fun `a key held for long keeps its bubble`() {
        press(0, "a"); popup.hideAll()
        val shown = press(1, "b")
        pass(2 * PreviewStage.KEEP_MS)
        assertTrue(window().isShowing && shown.visibility == View.VISIBLE && shown.alpha == 1f)
    }

    @Test
    fun `the last key's bubble fades out while the next one's shows`() {
        val first = press(0, "a")
        pass(300)
        popup.showSingle(keys[1], "b")
        pass(50)
        assertEquals(2, bubbles().count { it.visibility == View.VISIBLE })
        pass(300)
        assertEquals(View.INVISIBLE, first.visibility)
        assertEquals(listOf("b"), bubbles().filter { it.visibility == View.VISIBLE }.flatMap(::texts))
    }

    @Test
    fun `nothing is left when the keyboard hides`() {
        press(0, "a"); press(1, "b")
        popup.release()
        assertTrue(windows.none { it.isShowing })
        assertEquals("the next key shows a bubble again", listOf("c"), texts(press(2, "c")))
    }
}