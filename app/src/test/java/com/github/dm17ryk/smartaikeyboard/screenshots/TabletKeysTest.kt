package com.github.dm17ryk.smartaikeyboard.screenshots

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/** A tablet's own keys (#1124): wider keys sideways, a second Shift and arrow keys; a phone has none of it. */
@RunWith(RobolectricTestRunner::class)
class TabletKeysTest {

    private fun on(device: Device, language: String = "en", mode: OneHandedMode = OneHandedMode.OFF, check: (KeyboardHarness) -> Unit) {
        applyScreen(device, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { it.start(language, mode); check(it) }
    }

    private fun rows(container: LinearLayout): List<ViewGroup> =
        (0 until container.childCount).mapNotNull { container.getChildAt(it) as? ViewGroup }

    /** The keys of the letters' last row, letters and others. */
    private fun lastRow(k: KeyboardHarness): Int = rows(k.keysContainer).let { it[it.size - 2].childCount }

    private fun arrows(k: KeyboardHarness): Int = listOf(R.string.key_name_cursor_left, R.string.key_name_cursor_right)
        .count { name -> descendants(k.keysContainer).any { it.contentDescription == k.service.getString(name) } }

    @Test
    fun `a tablet has a second Shift and arrows, both ways up`() {
        for (device in listOf(Device.TABLET8, Device.TABLET8_LAND, Device.TABLET10, Device.TABLET10_LAND)) {
            for ((language, letters, more) in listOf(Triple("en", 7, 3), Triple("ru", 9, 3), Triple("he", 9, 1))) {
                on(device, language) {
                    assertEquals("${device.id} $language", letters + more, lastRow(it))
                    assertEquals("${device.id} $language", 2, arrows(it))
                }
            }
        }
    }

    @Test
    fun `a phone and the one-handed keyboard have none`() {
        for (device in listOf(Device.PHONE, Device.PHONE_LAND)) on(device) {
            assertEquals(device.id, 9, lastRow(it))
            assertEquals(device.id, 0, arrows(it))
            assertNull(it.keyboardView.tabletKeys(TestData.spec("en")))
        }
        on(Device.TABLET8_LAND, mode = OneHandedMode.RIGHT) {
            assertEquals(9, lastRow(it))
            assertEquals(0, arrows(it))
        }
    }

    @Test
    fun `the setting turns the extra keys off`() {
        applyScreen(Device.TABLET8, Look.LIGHT)
        StylePrefs.save(ApplicationProvider.getApplicationContext(), KeyboardStyle(tabletKeys = false))
        KeyboardHarness(Look.LIGHT).use {
            it.start("en")
            assertEquals(9, lastRow(it))
            assertEquals(0, arrows(it))
        }
    }

    @Test
    fun `sideways the keys are wider and the keyboard is lower`() {
        on(Device.TABLET8_LAND) {
            val density = it.input.resources.displayMetrics.density
            assertTrue("${it.keysContainer.width / density} dp", it.keysContainer.width / density > 660)
        }
        val bar = KeyboardWindow.Area(1007, 553, navBottomPx = 48, tablet = true)
        assertEquals("the bar's room is in the keyboard's half", 505, bar.rowsPx)
        assertEquals(553, bar.copy(tablet = false).rowsPx)
        assertEquals("upright too", 959, KeyboardWindow.Area(601, 959, 48, tablet = true).rowsPx)
    }

    /** The 8.7-inch tablet with a navigation bar of 48 dp under the keys: the rows stop at a finger's height, 40 dp with their gaps. */
    @Test
    fun `sideways with a navigation bar the keyboard takes about half of the screen`() {
        val density = 1.33125f
        val tablet = KeyboardWindow.Area(1340, 736, navBottomPx = 64, tablet = true)
        val style = KeyboardStyle()
        fun shares(window: KeyboardWindow.Area): Pair<Float, Float> {
            val fit = KeyboardSize.windowFit(style, density, window.rowsPx)
            val high = KeyboardSize.aroundPagePx(style, density) + KeyboardSize.pageHeightPx(style, density, fit) + 64
            return high / 800f to KeyboardSize.backdropWidthPx(style, density, window) / 1340f
        }
        val (high, wide) = shares(tablet)
        val (highBefore, wideBefore) = shares(tablet.copy(tablet = false))
        println("8.7 sideways with a bar: high $highBefore -> $high, wide $wideBefore -> $wide")
        assertTrue("$high of the height, $highBefore before", high <= 0.53f && high < highBefore)
        assertTrue("$wide of the width, $wideBefore before", wide > wideBefore && wide <= KeyboardSize.TABLET_WIDTH_SHARE)
    }

    /** The corrector's places are the drawn keys' (#1124): every letter, in key widths across. */
    @Test
    fun `the corrector knows where the keys are drawn`() {
        for (device in listOf(Device.TABLET8, Device.TABLET8_LAND, Device.TABLET10, Device.TABLET10_LAND)) {
            for (language in listOf("en", "ru", "he")) on(device, language) { k ->
                val spec = TestData.spec(language)
                val tablet = k.keyboardView.tabletKeys(spec)!!
                val letters = spec.letterRows.map { row -> row.keys.map { it.label } }
                val places = KeyGeometry.tablet(letters, spec.cased, tablet)
                val drawn = rows(k.keysContainer).drop(1)
                val cell = drawn.first().width.toDouble() / maxOf(letters.maxOf { it.size }, tablet.cells)
                letters.forEachIndexed { r, row ->
                    val before = if (r == letters.lastIndex && spec.cased) 1 else 0
                    row.forEachIndexed { i, label ->
                        val key = drawn[r].getChildAt(i + before)
                        assertTrue(label, descendants(key).any { it is TextView && it.text.toString().lowercase() == label })
                        val (x, _) = places.center(label.single())!!
                        assertEquals("${device.id} $language $label", (key.left + key.right) / 2.0, x * cell, ROUNDING_PX)
                    }
                }
            }
        }
    }

    @Test
    fun `an arrow moves once by a tap, on and on while held, and both Shifts work as one`() {
        applyScreen(Device.TABLET8, Look.LIGHT)
        val events = mutableListOf<SpecialKey?>()
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(keys)
        val view = DynamicKeyboardView(activity) { events += it.special }.apply {
            style = KeyboardStyle(entrance = false)
            onTablet = true
            buildInto(keys, TestData.spec("en"))
        }
        idle()
        val left = descendants(keys).first { it.contentDescription == activity.getString(R.string.key_name_cursor_left) }
        press(left, MotionEvent.ACTION_DOWN)
        press(left, MotionEvent.ACTION_UP)
        assertEquals(listOf<SpecialKey?>(SpecialKey.CURSOR_LEFT), events)
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("a tap does not repeat", 1, events.size)
        press(left, MotionEvent.ACTION_DOWN)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        press(left, MotionEvent.ACTION_UP)
        val held = events.size
        assertTrue("held: $held", held > 5)
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals("the release stops it", held, events.size)
        left.performClick()
        assertEquals("a screen reader's click moves once", held + 1, events.size)

        fun shown(label: String) = descendants(keys).any { it is TextView && it.text.toString() == label }
        val row = rows(keys).let { it[it.size - 2] }
        val shifts = listOf(row.getChildAt(0), row.getChildAt(row.childCount - 1)).map { (it as ViewGroup).getChildAt(0) }
        for ((on, off) in listOf(shifts[0] to shifts[1], shifts[1] to shifts[0])) {
            press(on, MotionEvent.ACTION_DOWN); press(on, MotionEvent.ACTION_UP)
            assertTrue("one Shift turns capitals on", shown("Q"))
            press(off, MotionEvent.ACTION_DOWN); press(off, MotionEvent.ACTION_UP)
            assertTrue("the other turns them off", shown("q"))
        }
        assertEquals("the view is a tablet's", true, view.onTablet)
    }

    /** A tall keyboard on a sideways tablet may have room for the large keys layout (#387): its keys fill the row. */
    @Test
    fun `the large keys layout fills its rows on a tablet`() {
        applyScreen(Device.TABLET10_LAND, Look.LIGHT)
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(keys)
        val large = LargeKeysLayout.reflow(TestData.spec("ru"), LargeKeysLayout.Arrangement.EVEN_WIDTH)
        DynamicKeyboardView(activity) { }.apply {
            style = KeyboardStyle(entrance = false)
            onTablet = true
            evenKeys = true
            buildInto(keys, large)
            assertNull("the corrector has the large layout's own places", tabletKeys(large))
        }
        idle()
        rows(keys).dropLast(1).forEachIndexed { r, row ->
            assertTrue("row $r starts at the left edge", row.getChildAt(0).left <= 1)
            assertTrue("row $r ends at the right edge", row.getChildAt(row.childCount - 1).right >= row.width - ROUNDING_PX)
        }
    }

    private fun press(v: View, action: Int) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, v.width / 2f, v.height / 2f, 0).let { v.dispatchTouchEvent(it); it.recycle() }
    }

    private companion object {
        /** Each key of a row is cut to a whole px, so the last of twelve may be this far off its place. */
        const val ROUNDING_PX = 12.0
    }
}
