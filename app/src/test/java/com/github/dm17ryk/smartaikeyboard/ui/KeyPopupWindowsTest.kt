package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

/**
 * The tapped key's preview is drawn in the keyboard's own window (#894): a window for every letter meant a new drawing
 * surface for every letter, which hung the emulator's graphics.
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
    private val stage get() = activity.findViewById<ViewGroup>(android.R.id.content)

    init {
        keys.forEachIndexed { i, key ->
            root.addView(key, FrameLayout.LayoutParams(keyW, keyH).apply { leftMargin = i * keyW; topMargin = 6 * keyH })
        }
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        idle()
    }

    /** Presses key [i] and returns the bubble that shows [letter]. */
    private fun press(i: Int, letter: String): View {
        popup.showSingle(keys[i], letter)
        idle()
        assertNull("no window of its own", shadowOf(activity.application).latestPopupWindow)
        return bubbles().single { it.visibility == View.VISIBLE && letter in texts(it) }
    }

    private fun bubbles() = (0 until stage.childCount).map(stage::getChildAt).filter { it !== root }

    private fun texts(v: View) = descendants(v).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    @Test
    fun `a hundred keys open no window, each bubble right above its key`() {
        repeat(100) { n ->
            val key = keys[n % keys.size]
            val letter = ('a' + n % 26).toString()
            val shown = press(n % keys.size, letter)
            pass(300)
            assertEquals("the letter alone", listOf(letter), texts(shown))
            assertEquals("a size a key has", (keyH * 1.3f).toInt(), shown.height)
            assertTrue("${shown.width}px wide", shown.width in keyW..2 * keyW)
            assertEquals("ends where the key begins", key.top.toFloat(), shown.y + shown.height, 0.5f)
            assertTrue("over its key, on the screen", shown.x >= 0f && shown.x <= key.left && shown.x + shown.width in key.right.toFloat()..10f * keyW + 9)
            assertTrue("whole and still", shown.alpha == 1f && shown.scaleX == 1f && shown.scaleY == 1f)
            popup.hideAll()
            pass(if (n % 3 == 0) 20 else 300)
        }
        assertTrue("${bubbles().size} bubbles", bubbles().size <= 2)
    }

    @Test
    fun `the bubble fades out when the key is let go`() {
        val shown = press(0, "a")
        popup.hideAll()
        pass(400)
        assertEquals(View.INVISIBLE, shown.visibility)
    }

    @Test
    fun `the last key's bubble fades out while the next one's shows`() {
        val first = press(0, "a")
        pass(300)
        popup.showSingle(keys[1], "b")
        pass(50)
        val both = bubbles().filter { it.visibility == View.VISIBLE }
        assertEquals(2, both.size)
        pass(300)
        assertEquals(View.INVISIBLE, first.visibility)
        assertEquals(listOf("b"), bubbles().filter { it.visibility == View.VISIBLE }.flatMap(::texts))
    }

    @Test
    fun `no bubble is left when the keyboard hides`() {
        press(0, "a"); press(1, "b")
        popup.release()
        assertEquals(emptyList<View>(), bubbles())
        assertEquals("the next key shows one again", listOf("c"), texts(press(2, "c")))
    }
}