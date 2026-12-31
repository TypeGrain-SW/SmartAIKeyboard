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
import com.github.dm17ryk.smartaikeyboard.ui.SpaceBarView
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

/**
 * A tablet's keys (#1124): in the phone's places, the same upright and sideways, wider sideways, with an arrow key
 * at each side of the space bar; a phone has no arrows.
 */
@RunWith(RobolectricTestRunner::class)
class TabletKeysTest {

    private fun on(device: Device, language: String = "en", mode: OneHandedMode = OneHandedMode.OFF, check: (KeyboardHarness) -> Unit) {
        applyScreen(device, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { it.start(language, mode); check(it) }
    }

    private fun rows(container: LinearLayout): List<ViewGroup> =
        (0 until container.childCount).mapNotNull { container.getChildAt(it) as? ViewGroup }

    /** The keys of each row, the bottom row last. */
    private fun counts(k: KeyboardHarness): List<Int> = rows(k.keysContainer).map { it.childCount }

    private fun arrows(k: KeyboardHarness): Int = listOf(R.string.key_name_cursor_left, R.string.key_name_cursor_right)
        .count { name -> descendants(k.keysContainer).any { it.contentDescription == k.service.getString(name) } }

    /** Every key's centre as a share of its row's width, row by row, and the width of a pixel as such a share. */
    private class Centres(val rows: List<List<Double>>, val pixel: Double)

    private fun centres(k: KeyboardHarness): Centres = rows(k.keysContainer).let { rows ->
        Centres(
            rows.map { row -> (0 until row.childCount).map { i -> row.getChildAt(i).let { (it.left + it.right) / 2.0 / row.width } } },
            1.0 / rows.minOf { it.width },
        )
    }

    /** The letters and both symbol pages. */
    private fun pages(k: KeyboardHarness): Map<String, Centres> = buildMap {
        put("letters", centres(k))
        k.showDigits(); idle(); put("123", centres(k))
        k.showSymbols(); idle(); put("{&=", centres(k))
    }

    private val tablets = listOf(Device.TABLET8, Device.TABLET8_LAND, Device.TABLET10, Device.TABLET10_LAND)

    /** The owner's principle: a key is where the eye is used to it. */
    @Test
    fun `every key stands at the same share of the width upright and sideways`() {
        for ((up, side) in listOf(Device.TABLET8 to Device.TABLET8_LAND, Device.TABLET10 to Device.TABLET10_LAND)) {
            for (language in listOf("en", "ru", "he")) {
                var upright = emptyMap<String, Centres>()
                on(up, language) { upright = pages(it) }
                on(side, language) { k ->
                    for ((page, now) in pages(k)) same("${up.id} $language $page", upright.getValue(page), now)
                }
            }
        }
    }

    /** With the arrow keys off a tablet's keys are the phone's, in the phone's places; with them only the space bar is shorter. */
    @Test
    fun `the keys stand where a phone has them`() {
        for (language in listOf("en", "ru", "he")) {
            var phone = emptyMap<String, Centres>()
            on(Device.PHONE, language) { phone = pages(it) }
            for (device in tablets) for (arrows in listOf(false, true)) {
                applyScreen(device, Look.LIGHT)
                StylePrefs.save(ApplicationProvider.getApplicationContext(), KeyboardStyle(tabletKeys = arrows))
                KeyboardHarness(Look.LIGHT).use { k ->
                    k.start(language)
                    for ((page, now) in pages(k)) {
                        val keys = if (!arrows) now else {
                            val bottom = now.rows.last()
                            // 123, emoji, comma, arrow, space, arrow, point, Enter
                            Centres(now.rows.dropLast(1) + listOf(bottom.filterIndexed { i, _ -> i != 3 && i != 5 }), now.pixel)
                        }
                        same("${device.id} $language $page arrows $arrows", phone.getValue(page), keys)
                    }
                }
            }
        }
    }

    private fun same(name: String, before: Centres, now: Centres) {
        assertEquals("$name: keys", before.rows.map { it.size }, now.rows.map { it.size })
        before.rows.forEachIndexed { r, row ->
            // LinearLayout cuts each key to whole pixels and gives the pixels left over to the last keys: in the
            // middle of a row of n that adds up to n/4 px, on each of the two screens.
            val slack = (row.size / 4.0 + 0.5) * (before.pixel + now.pixel)
            row.forEachIndexed { i, x -> assertEquals("$name row $r key $i", x, now.rows[r][i], slack) }
        }
    }

    @Test
    fun `a tablet has arrows and one Shift, a phone and the one-handed keyboard no arrows`() {
        for (device in tablets) for ((language, keys) in listOf("en" to listOf(10, 10, 9, 9, 8), "ru" to listOf(10, 11, 11, 11, 8), "he" to listOf(10, 10, 10, 10, 8))) {
            on(device, language) {
                assertEquals("${device.id} $language", keys, counts(it))
                assertEquals("${device.id} $language", 2, arrows(it))
            }
        }
        for (device in listOf(Device.PHONE, Device.PHONE_LAND)) on(device) {
            assertEquals(device.id, listOf(10, 10, 9, 9, 6), counts(it))
            assertEquals(device.id, 0, arrows(it))
            assertNull(it.keyboardView.tabletKeys(TestData.spec("en")))
        }
        for (device in tablets) on(device, mode = OneHandedMode.RIGHT) {
            assertEquals(device.id, listOf(10, 10, 9, 9, 6), counts(it))
            assertEquals(device.id, 0, arrows(it))
        }
    }

    @Test
    fun `the setting turns the arrows off`() {
        applyScreen(Device.TABLET8, Look.LIGHT)
        StylePrefs.save(ApplicationProvider.getApplicationContext(), KeyboardStyle(tabletKeys = false))
        KeyboardHarness(Look.LIGHT).use {
            it.start("en")
            assertEquals(listOf(10, 10, 9, 9, 6), counts(it))
            assertEquals(0, arrows(it))
        }
    }

    @Test
    fun `sideways the keys are wider and the keyboard is lower`() {
        on(Device.TABLET8_LAND) {
            val density = it.input.resources.displayMetrics.density
            assertEquals("85% of the window", 0.85 * 1007, it.keysContainer.width / density.toDouble(), 14.0)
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
        assertTrue("$wide of the width, $wideBefore before", wide > wideBefore)
        assertEquals(KeyboardSize.TABLET_WIDTH_SHARE, wide, 0.01f)
    }

    /** The corrector's places are the drawn keys' (#1124): every letter, in key widths across, and the space bar. */
    @Test
    fun `the corrector knows where the keys are drawn`() {
        for (device in listOf(Device.TABLET8, Device.TABLET8_LAND, Device.TABLET10, Device.TABLET10_LAND)) {
            for (language in listOf("en", "ru", "he")) on(device, language) { k ->
                val spec = TestData.spec(language)
                val tablet = k.keyboardView.tabletKeys(spec)!!
                val letters = spec.letterRows.map { row -> row.keys.map { it.label } }
                val places = KeyGeometry.tablet(letters, spec.cased, tablet)
                val drawn = rows(k.keysContainer).drop(1)
                val cell = drawn.first().width.toDouble() / letters.maxOf { it.size }
                letters.forEachIndexed { r, row ->
                    val before = if (r == letters.lastIndex && spec.cased) 1 else 0
                    row.forEachIndexed { i, label ->
                        val key = drawn[r].getChildAt(i + before)
                        assertTrue(label, descendants(key).any { it is TextView && it.text.toString().lowercase() == label })
                        val (x, _) = places.center(label.single())!!
                        assertEquals("${device.id} $language $label", (key.left + key.right) / 2.0, x * cell, ROUNDING_PX)
                    }
                }
                val space = drawn.last().getChildAt(4)
                assertTrue(descendants(space).any { it is SpaceBarView })
                assertEquals("${device.id} $language space", space.left.toDouble(), tablet.spaceStart * drawn.last().width, ROUNDING_PX)
                assertEquals("${device.id} $language space", space.right.toDouble(), tablet.spaceEnd * drawn.last().width, ROUNDING_PX)
            }
        }
    }

    @Test
    fun `an arrow moves once by a tap, on and on while held`() {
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
