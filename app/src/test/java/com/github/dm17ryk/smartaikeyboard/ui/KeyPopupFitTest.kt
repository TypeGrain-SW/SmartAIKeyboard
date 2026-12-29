package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The bubbles above a key at 140% height (#386), on the narrowest phones: the long-press options grow with
 * the keys, but each still fits its cell, and the tapped key's preview stays on the screen at its edges.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyPopupFitTest {

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun `long-press options fit their cells on a 320dp phone at 140 percent`() = assertOptionsFit()

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi")
    fun `long-press options fit their cells on a 360dp phone at 140 percent`() = assertOptionsFit()

    @Test
    @Config(qualifiers = "w740dp-h360dp-land-xxhdpi")
    fun `three rows of options fit above a top-row key on a 360dp phone turned sideways`() = assertRowsFitAbove()

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun `three rows of options fit above a top-row key on a 320dp phone turned sideways`() = assertRowsFitAbove()

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi")
    fun `the letters of many languages fit above the top row of a 360dp phone`() = assertManyFit()

    @Test
    @Config(qualifiers = "w740dp-h360dp-land-xxhdpi")
    fun `the letters of many languages fit above the top row of a phone turned sideways`() = assertManyFit()

    @Test
    fun `up to fifteen options keep five in a row`() {
        assertEquals(listOf(1, 4, 5, 5, 5, 6, 8, 10, 10), listOf(1, 4, 5, 6, 15, 16, 24, 30, 40).map(::popupColumns))
    }

    /** Forty options (#981), more than any key has with every Latin language on, on the top row's first and last keys. */
    private fun assertManyFit() {
        for (last in listOf(false, true)) {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            val metrics = activity.resources.displayMetrics
            val keyH = (metrics.density * if (metrics.widthPixels > metrics.heightPixels) 36 else 50).toInt()
            val key = View(activity)
            val root = FrameLayout(activity).apply {
                addView(key, FrameLayout.LayoutParams(metrics.widthPixels / 10, keyH).apply {
                    topMargin = metrics.heightPixels - 5 * keyH
                    leftMargin = if (last) metrics.widthPixels / 10 * 9 else 0
                })
            }
            activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            idle()
            KeyPopup(activity).showMulti(key, List(40) { "ẵ" })
            idle()
            val window = shadowOf(activity.application).latestPopupWindow!!
            assertTrue("${window.width}px wide on ${metrics.widthPixels}px", window.width <= metrics.widthPixels)
            assertTrue("${window.height}px tall", window.height <= IntArray(2).also { key.getLocationOnScreen(it) }[1])
            val cells = descendants(window.contentView).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.toList()
            assertEquals(40, cells.size)
            for (cell in cells) assertTrue("a cell is ${cell.layoutParams.width}px", cell.paint.measureText("ẵ") <= cell.layoutParams.width && cell.layoutParams.width >= 30 * metrics.density)
        }
    }

    @Test
    fun `a preview bubble wider than its key is centred on it`() {
        assertEquals(90, bubbleLeft(keyLeft = 100, keyWidth = 80, width = 100, screenLeft = 0, screenRight = 1000))
    }

    @Test
    fun `a preview bubble at the screen's left edge stays on the screen`() {
        assertEquals(0, bubbleLeft(keyLeft = 4, keyWidth = 80, width = 120, screenLeft = 0, screenRight = 1000))
    }

    @Test
    fun `a preview bubble at the screen's right edge stays on the screen`() {
        assertEquals(880, bubbleLeft(keyLeft = 916, keyWidth = 80, width = 120, screenLeft = 0, screenRight = 1000))
    }

    @Test
    fun `a preview bubble no wider than its key sits right over it`() {
        assertEquals(4, bubbleLeft(keyLeft = 4, keyWidth = 80, width = 80, screenLeft = 0, screenRight = 1000))
    }

    /**
     * A key of the top letter row of a keyboard at 140% on a phone turned sideways, with fifteen options in
     * three rows: the grid grows up from the key and does not scroll, so it must fit in the room above it.
     */
    private fun assertRowsFitAbove() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val metrics = activity.resources.displayMetrics
        val keyH = (metrics.density * 50).toInt()
        val key = View(activity)
        val root = FrameLayout(activity).apply {
            addView(key, FrameLayout.LayoutParams(metrics.widthPixels / 10, keyH).apply { topMargin = metrics.heightPixels - 5 * keyH })
        }
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        idle()
        val popup = KeyPopup(activity).apply { textScale = 1.4f }
        popup.showMulti(key, ('a'..'o').map { it.toString() })
        idle()
        val window = shadowOf(activity.application).latestPopupWindow
        assertTrue("no options popup", window != null && window.isShowing)
        val keyTop = IntArray(2).also { key.getLocationOnScreen(it) }[1]
        assertTrue("the options are ${window!!.height}px tall with ${keyTop}px above the key", window.height <= keyTop)
        for (option in descendants(window.contentView).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }) {
            val line = option.paint.fontMetrics.let { it.descent - it.ascent }
            assertTrue("\"${option.text}\" is ${line}px tall in a ${option.layoutParams.height}px cell", line <= option.layoutParams.height)
        }
    }

    private fun assertOptionsFit() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val density = activity.resources.displayMetrics.density
        val screen = activity.resources.displayMetrics.widthPixels
        // A letter key of a ten-key row at the screen's left edge, as tall as at 140%.
        val key = View(activity)
        val root = FrameLayout(activity).apply {
            addView(key, FrameLayout.LayoutParams(screen / 10, (density * 67).toInt()).apply { topMargin = screen })
        }
        activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        idle()
        val popup = KeyPopup(activity).apply { textScale = 1.4f }
        popup.showMulti(key, listOf("é", ".com", "½", "ŵ", "ẞ", "...", "%"))
        idle()
        val window = shadowOf(activity.application).latestPopupWindow
        assertTrue("no options popup", window != null && window.isShowing)
        val grid = window!!.contentView
        assertTrue("the options are ${window.width}px wide on a ${screen}px screen", window.width <= screen)
        val options = descendants(grid).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.toList()
        assertEquals(7, options.size)
        for (option in options) {
            val text = option.text.toString()
            val width = option.paint.measureText(text)
            assertTrue("\"$text\" is ${width}px wide in a ${option.layoutParams.width}px cell", width <= option.layoutParams.width)
        }
        // A single letter keeps its full 140% size: only what does not fit shrinks.
        val letter = options.first { it.text == "é" }
        val full = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f * 1.4f, activity.resources.displayMetrics)
        assertEquals(full, letter.textSize, 1f)
    }
}
