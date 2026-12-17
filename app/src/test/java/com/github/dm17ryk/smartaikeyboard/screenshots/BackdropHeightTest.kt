package com.github.dm17ryk.smartaikeyboard.screenshots

import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase as CaseLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A device and a look of the keys, for [BackdropHeightTest]. */
data class BackdropCase(val device: Device, val styleId: String, val style: KeyboardStyle) {
    override fun toString() = "${device.id}_$styleId"
}

/**
 * The photo frame in the settings (#163) is as high as the area the real keyboard draws behind its
 * keys, also where a short screen fits the rows (#263): a phone turned sideways, a small tablet turned
 * sideways and a short split screen, and where it does not (a phone held upright, a large tablet). It
 * is as wide as the keys, also where a turned screen keeps them narrower than its width (#264).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackdropHeightTest(private val case: BackdropCase) {

    @Test
    fun frameMatchesTheKeys() {
        applyScreen(case.device, Look.LIGHT)
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        StylePrefs.save(app, case.style)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start(language = "en")
            val keys = keyboard.keysContainer
            val metrics = keys.resources.displayMetrics
            val frame = KeyboardSize.caseFramePx(case.style, metrics.density)
            assertEquals("case frame above the keys", frame, keys.paddingTop)
            // The navigation bar's room the keyboard keeps under its keys, which the settings read from their own window.
            val inset = keys.paddingBottom - frame
            // The window is the keyboard's, as the settings page (an activity) gets it.
            val window = KeyboardWindow.area(keyboard.window)
            val expected = KeyboardSize.backdropHeightPx(case.style, metrics.density, window.copy(navBottomPx = inset), inset)
            assertEquals("$case: the frame's height against the keys'", expected, keys.height)
            // On a turned screen the keys are narrower than the row and in its middle (#264): so is the frame.
            assertEquals("$case: the frame's width against the keys'", KeyboardSize.backdropWidthPx(case.style, metrics.density, window), keys.width)
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<BackdropCase> {
            val styles = listOf(
                "default" to KeyboardStyle(),
                "tall_wood" to KeyboardStyle(heightPct = 130, gapDp = 8, case = CaseLook.WOOD),
            )
            val devices = listOf(Device.PHONE, Device.PHONE_LAND, Device.TABLET7_LAND, Device.TABLET10, Device.TABLET10_LAND, Device.SPLIT)
            val largeWithDigits = KeyboardStyle().withLargeKeys().withNumberRow(true)
            return devices.flatMap { d -> styles.map { (id, s) -> BackdropCase(d, id, s) } } + listOf(
                BackdropCase(Device.PHONE, "large_digits", largeWithDigits),
                BackdropCase(Device.PHONE_LAND, "large_digits", largeWithDigits),
            )
        }
    }
}
