package com.github.dm17ryk.smartaikeyboard.screenshots

import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase as CaseLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A device, a look of the screen, a look of the keys and the layout's language, for [PageHeightTest]. */
data class PageHeightCase(val device: Device, val look: Look, val styleId: String, val style: KeyboardStyle, val language: String = "en") {
    override fun toString() = "${device.id}_${look.id}_${styleId}_$language"
}

/**
 * Every page of keys is as tall as the letters page (#265): opening the digits, the symbols or a digit
 * pad, and going back to the letters, never changes the keyboard's height, so the app behind it does not
 * move. On every screenshot device, upright, turned and short (#263), with a large font, taller and
 * shorter keys, wider gaps and a case frame. The keys of the shorter pages stay well proportioned.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageHeightTest(private val case: PageHeightCase) {

    /** A page's height: the keys' area and the whole keyboard, and its tallest row of keys. */
    private data class Measure(val keysPx: Int, val keyboardPx: Int, val tallestRowPx: Int)

    @Test
    fun everyPageIsAsTallAsTheLetters() {
        applyScreen(case.device, case.look)
        StylePrefs.save(ApplicationProvider.getApplicationContext(), case.style)
        KeyboardHarness(case.look).use { keyboard ->
            keyboard.start(language = case.language)
            val letters = measure(keyboard)
            val fiveRows = case.style.largeKeysLayout && case.style.largeNumberRow && case.device == Device.PHONE
            assertEquals("$case: rows including the space bar", if (fiveRows) 6 else 5, keyboard.keysContainer.childCount)
            val pages = listOf(
                "digits" to keyboard::showDigits,
                "symbols" to keyboard::showSymbols,
                "pad" to keyboard::showPad,
                "letters again" to keyboard::showLetters,
            ).map { (name, show) -> show(); name to measure(keyboard) }
            val density = keyboard.input.resources.displayMetrics.density
            println(
                "page-heights $case: letters ${dp(letters.keysPx, density)}dp, " +
                    pages.joinToString { (name, m) -> "$name ${dp(m.keysPx, density)}dp (rows up to ${dp(m.tallestRowPx, density)}dp)" },
            )
            for ((name, m) in pages) {
                assertEquals("$case: the keys' area of $name against the letters'", letters.keysPx, m.keysPx)
                assertEquals("$case: the whole keyboard on $name against the letters'", letters.keyboardPx, m.keyboardPx)
                // Four rows share five rows' height, or six with large letters and digits.
                val maxRatio = if (fiveRows) 1.6f else 1.4f
                assertTrue(
                    "$case: $name has a row ${m.tallestRowPx} px tall, the letters' tallest ${letters.tallestRowPx}",
                    m.tallestRowPx <= letters.tallestRowPx * maxRatio,
                )
            }
        }
    }

    private fun measure(keyboard: KeyboardHarness): Measure {
        val keys = keyboard.keysContainer
        val rows = (0 until keys.childCount).map { keys.getChildAt(it) }.filterIsInstance<ViewGroup>()
        assertTrue("$case: no rows of keys", rows.isNotEmpty())
        return Measure(keys.height, keyboard.input.height, rows.maxOf(View::getHeight))
    }

    private fun dp(px: Int, density: Float) = (px / density).toInt()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<PageHeightCase> {
            val default = "default" to KeyboardStyle()
            val styles = listOf(
                default,
                "tall_wood" to KeyboardStyle(heightPct = 140, gapDp = 10, case = CaseLook.WOOD),
                "short_tight" to KeyboardStyle(heightPct = 70, gapDp = 0),
            )
            val everyDevice = Device.ALL.flatMap { d -> styles.map { (id, s) -> PageHeightCase(d, Look.LIGHT, id, s) } }
            // A large font and Hebrew (right to left, letters without capitals) on the phone, both ways.
            val looks = listOf(Device.PHONE, Device.PHONE_LAND).flatMap { d ->
                listOf(
                    PageHeightCase(d, Look.LARGE_FONT, default.first, default.second),
                    PageHeightCase(d, Look.RTL, default.first, default.second, language = "he"),
                )
            }
            val largeWithDigits = KeyboardStyle().withLargeKeys().withNumberRow(true)
            return everyDevice + looks + listOf(
                PageHeightCase(Device.PHONE, Look.LIGHT, "large_digits", largeWithDigits),
                PageHeightCase(Device.PHONE_LAND, Look.LIGHT, "large_digits", largeWithDigits),
            )
        }
    }
}
