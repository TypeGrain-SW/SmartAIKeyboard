package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * The previews of tapped keys are drawn in the keys' own window (#1137): a window for every letter meant a new drawing
 * surface for every letter, which hung the emulator's graphics (#894), and one window for all of them a second frame
 * for every tick of the screen.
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

    init {
        // Frames come 16 ms apart, as on a phone; by default an animation is over at once.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        keys.forEachIndexed { i, key ->
            root.addView(key, FrameLayout.LayoutParams(keyW, keyH).apply { leftMargin = i * keyW; topMargin = 2 * keyH })
        }
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pass(100)
    }

    /** Presses key [i] and returns the bubble that shows [letter]. */
    private fun press(i: Int, letter: String): View {
        popup.showSingle(keys[i], letter)
        pass(32)
        return popup.previewForTests!!.also { assertEquals(listOf(letter), texts(it)) }
    }

    private fun bubbles() = popup.bubblesForTests

    private fun placeOf(key: View) = IntArray(2).also(key::getLocationInWindow)

    private fun texts(v: View) = descendants(v).filterIsInstance<TextView>().map { it.text.toString() }.toList()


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
    fun `a hundred keys open no window, each bubble whole and right above its key`() {
        repeat(100) { n ->
            val key = keys[n % keys.size]
            val letter = ('a' + n % 26).toString()
            val shown = press(n % keys.size, letter)
            pass(300)
            assertEquals("the letter alone", listOf(letter), texts(shown))
            assertEquals("a size a key has", (keyH * 1.3f).toInt(), shown.height)
            assertTrue("${shown.width}px wide", shown.width in keyW..2 * keyW)
            assertEquals("ends where the key begins", placeOf(key)[1].toFloat(), shown.y + shown.height, 0.5f)
            assertTrue("over its key, on the screen", shown.x >= 0f && shown.x <= key.left && shown.x + shown.width >= key.right && shown.x + shown.width <= root.rootView.width)
            assertTrue("full size", shown.alpha == 1f && shown.scaleX == 1f && shown.scaleY == 1f)
            popup.hideAll()
            pass(if (n % 3 == 0) 20 else 300)
        }
        assertNull("no window of its own", shadowOf(activity.application).latestPopupWindow)
        assertEquals("the bubbles are used again", 2, bubbles().size)
    }

    @Test
    fun `a bubble is drawn, over everything in the window, and leaves the views as they were`() {
        val decor = root.rootView as ViewGroup
        val children = descendants(decor).count()
        val shown = press(4, "a")
        pass(300)
        assertFalse("no layout for a tap", decor.isLayoutRequested)
        assertEquals("not among the views that take touches or are read aloud", children, descendants(decor).count())
        val picture = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(picture))
        val inside = (4 * density).toInt()
        assertEquals("its background", BUBBLE, picture.getPixel(shown.x.toInt() + shown.width / 2, shown.y.toInt() + inside))
    }

    private fun tileOf(bubble: View) = descendants(bubble).filterIsInstance<TextView>().single()

    @Test
    fun `a letter shown again is not made anew, until its look changes`() {
        fun shown(letter: String): TextView {
            val tile = tileOf(press(1, letter))
            popup.hideAll()
            pass(300)
            return tile
        }
        popup.setColors(BUBBLE, 0xFF112233.toInt())
        val first = shown("a") // the bubbles take turns: every second one is the same
        shown("b")
        val again = shown("a")
        assertSame("kept (#1143)", first, again)
        shown("b")

        popup.setColors(BUBBLE, 0xFF445566.toInt())
        val recolored = shown("a")
        assertEquals("in the color set now", 0xFF445566.toInt(), recolored.currentTextColor)
        shown("b")

        val size = recolored.textSize
        popup.textScale = 2f
        assertEquals("in the size set now", 2 * size, shown("a").textSize, 0.5f)
    }

    @Test
    fun `the bubble takes the background set now`() {
        press(1, "a"); popup.hideAll(); pass(300)
        press(1, "a"); popup.hideAll(); pass(300)
        popup.setColors(0xFF010203.toInt(), 0xFFFFFFFF.toInt())
        repeat(2) {
            val shown = press(1, "a")
            pass(300)
            val picture = Bitmap.createBitmap(shown.width, shown.height, Bitmap.Config.ARGB_8888)
            shown.draw(Canvas(picture))
            assertEquals(0xFF010203.toInt(), picture.getPixel(shown.width / 2, (4 * density).toInt()))
            popup.hideAll()
            pass(300)
        }
    }

    @Test
    fun `a wide bubble at either edge stays on the screen, over its key`() {
        popup.textScale = 3f
        val left = press(0, "W")
        assertTrue("wider than its key", left.width > keyW)
        assertEquals(0f, left.x, 0f)
        popup.hideAll()
        val right = press(9, "W")
        assertEquals(activity.resources.displayMetrics.widthPixels.toFloat(), right.x + right.width, 0f)
        popup.hideAll()
        val middle = press(5, "W")
        assertEquals("centred on its key", placeOf(keys[5])[0] + (keyW - middle.width) / 2f, middle.x, 1f)
    }

    @Test
    fun `the room a preview takes above its key is known before it shows`() {
        for (scale in listOf(1f, 1.4f, 3f)) {
            popup.textScale = scale
            val shown = press(3, "Ẫ")
            assertTrue("$scale: ${shown.height}px and its shadow in ${popup.previewReach(keyH, listOf("a", "Ẫ"))}px", popup.previewReach(keyH, listOf("a", "Ẫ")) >= shown.height + (8 * density).toInt())
            assertTrue("$scale: not much more", popup.previewReach(keyH, listOf("a", "Ẫ")) <= shown.height + (12 * density).toInt())
            popup.hideAll()
        }
    }

    @Test
    fun `the bubble goes when the key is let go`() {
        val shown = press(0, "a")
        popup.hideAll()
        pass(400)
        assertEquals(View.INVISIBLE, shown.visibility)
        assertEquals("the next key shows a bubble again", listOf("b"), texts(press(1, "b")))
    }

    @Test
    fun `the way in and out runs no longer than it is seen`() {
        popup.showSingle(keys[1], "a")
        val shown = popup.previewForTests!!
        pass(SEEN_AND_A_FRAME_MS)
        assertTrue("whole: ${shown.alpha}, ${shown.scaleX}", shown.alpha == 1f && shown.scaleX == 1f && shown.scaleY == 1f)
        popup.hideAll()
        pass(SEEN_AND_A_FRAME_MS / 2)
        assertTrue("still on its way out: ${shown.alpha}", shown.visibility == View.VISIBLE && shown.alpha in 0.01f..0.99f)
        pass(SEEN_AND_A_FRAME_MS / 2)
        assertEquals("gone, with no frame of it left", View.INVISIBLE, shown.visibility)
    }

    @Test
    fun `a key held for long keeps its bubble`() {
        press(0, "a"); popup.hideAll()
        val shown = press(1, "b")
        pass(6000)
        assertTrue(shown.visibility == View.VISIBLE && shown.alpha == 1f)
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
        assertTrue(bubbles().all { it.visibility == View.INVISIBLE && it.parent == null })
        assertEquals("the next key shows a bubble again", listOf("c"), texts(press(2, "c")))
    }

    private companion object {
        /** The bubble's color before the theme sets one. */
        const val BUBBLE = 0xFF333333.toInt()
        /** The 120 ms of a way in or out, the frame it starts with, and no more: the whole fade would take 150. */
        const val SEEN_AND_A_FRAME_MS = 144L
    }
}
