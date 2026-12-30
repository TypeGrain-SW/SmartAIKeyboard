package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.TimeUnit

/**
 * Typing with the key preview on keeps its windows (#894): a window for every letter meant a new drawing surface for
 * every letter, which hung the emulator's graphics.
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
    private val windows: MutableSet<PopupWindow> = Collections.newSetFromMap(IdentityHashMap())

    init {
        val root = FrameLayout(activity)
        keys.forEachIndexed { i, key ->
            root.addView(key, FrameLayout.LayoutParams(keyW, keyH).apply { leftMargin = i * keyW; topMargin = 6 * keyH })
        }
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        idle()
    }

    private fun press(i: Int, letter: String): PopupWindow {
        popup.showSingle(keys[i], letter)
        idle()
        windows += shadowOf(activity.application).latestPopupWindow!!
        return windows.single { it.isShowing && it.contentView.visibility == View.VISIBLE && letter in texts(it) }
    }

    private fun texts(w: PopupWindow) = descendants(w.contentView).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    @Test
    fun `a hundred keys use two windows`() {
        repeat(100) { n ->
            val shown = press(n % keys.size, ('a' + n % 26).toString())
            assertEquals("the letter alone", listOf(('a' + n % 26).toString()), texts(shown))
            assertTrue("${shown.width} by ${shown.height}", shown.width in keyW..3 * keyW && shown.height in keyH..3 * keyH)
            pass(50)
            popup.hideAll()
            pass(if (n % 3 == 0) 20 else 300)
        }
        assertTrue("${windows.size} windows", windows.size <= 2)
    }

    @Test
    fun `the bubble goes when the key is let go, its window when typing stops`() {
        val shown = press(0, "a")
        popup.hideAll()
        pass(400)
        assertEquals(View.INVISIBLE, shown.contentView.visibility)
        assertTrue("the window waits for the next key", shown.isShowing)
        pass(KeyPopup.KEEP_PREVIEW_MS)
        assertFalse("the window is gone", shown.isShowing)
    }

    @Test
    fun `a key held for long keeps its bubble`() {
        press(0, "a"); popup.hideAll()
        val shown = press(1, "b")
        pass(2 * KeyPopup.KEEP_PREVIEW_MS)
        assertTrue(shown.isShowing && shown.contentView.visibility == View.VISIBLE && shown.contentView.alpha == 1f)
    }

    @Test
    fun `no window is left when the keyboard hides`() {
        press(0, "a"); press(1, "b")
        popup.release()
        assertTrue(windows.none { it.isShowing })
        assertTrue("the next key opens one again", press(2, "c").isShowing)
    }
}
