package com.github.dm17ryk.smartaikeyboard.screenshots

import android.view.View
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

data class OneHandedCase(val device: Device, val look: Look, val side: OneHandedMode) {
    override fun toString() = "${device.id}_${look.id}_${side.name.lowercase()}"
}

/**
 * One-handed mode on every device, both sides, left to right and right to left (#268): the keys sit at
 * the chosen edge of the screen, where the hand holding it is, the side strip right next to them, its
 * buttons within a thumb's reach of the keys ([LayoutChecks.sideButtons]), and nothing sticks out.
 * No images: the one-handed images are drawn by [KeyboardScreenshotTest] on fewer devices.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text widths for the keys' checks
class OneHandedPlacementTest(private val case: OneHandedCase) {

    @Test
    fun sideButtonsSitNextToTheKeys() {
        applyScreen(case.device, case.look)
        KeyboardHarness(case.look).use { keyboard ->
            keyboard.start(language = if (case.look.rtl) "he" else "en", oneHanded = case.side)
            val row = keyboard.input as LinearLayout
            val density = row.resources.displayMetrics.density
            val body = row.findViewById<View>(R.id.keyboard_body)
            val strip = descendants(row).filterIsInstance<OneHandedStrip>().single()
            val problems = mutableListOf<String>()
            if (strip.visibility != View.VISIBLE) problems += "no one-handed strip"
            // The keys at the chosen edge of the screen (inside the keyboard's padding), the strip on their inner side.
            val right = case.side == OneHandedMode.RIGHT
            val fromEdge = if (right) row.width - row.paddingRight - body.right else body.left - row.paddingLeft
            if (fromEdge > SLACK_PX) problems += "the keys are ${(fromEdge / density).toInt()}dp from the ${case.side} edge"
            if (if (right) strip.right > body.left + SLACK_PX else strip.left < body.right - SLACK_PX) {
                problems += "the strip at ${strip.left}-${strip.right}px is not on the inner side of the keys at ${body.left}-${body.right}px"
            }
            problems += LayoutChecks.sideButtons(row, density)
            problems += LayoutChecks.fitsWindow(row)
            problems += LayoutChecks.clipped(strip)
            problems += LayoutChecks.keys(keyboard.keysContainer, density)
            assertEquals("one-handed layout problems in $case", emptyList<String>(), problems)
        }
    }

    companion object {
        private const val SLACK_PX = 1

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<OneHandedCase> = Device.ALL.flatMap { d ->
            listOf(Look.LIGHT, Look.RTL).flatMap { look ->
                listOf(OneHandedMode.LEFT, OneHandedMode.RIGHT).map { OneHandedCase(d, look, it) }
            }
        }
    }
}
