package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.FittedButton
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * With the Large keys the page keys of one page look alike in size (#985): the narrow "123" and "{&=" at the left of
 * the third row were drawn much smaller than the "ABC" below them. Their letters stay at least [LEAST] ([LEAST_ROUND] on mechanical keys) of ABC's height,
 * drawn narrower where the key needs it, no narrower than [NARROWEST]. ModeKeyLabelTest holds their margins.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageLabelSizeTest {

    @Test
    fun theNarrowPageKeyReadsAsLargeAsAbc() {
        val failed = mutableListOf<String>()
        val plain = KeyboardStyle(entrance = false, lighting = LightingStyle(reflections = false))
        // The tallest keyboard (#386) and the large keys layout (#387), flat and mechanical.
        for ((size, look) in listOf("tall" to plain.copy(heightPct = 140), "large" to plain.withLargeKeys())) {
            for (mechanical in listOf(false, true)) {
                val name = if (mechanical) "$size mechanical" else size
                failed += check(name, look.copy(mechanical = mechanical), R.xml.symbols, "123", SpecialKey.MODE_NUM)
                failed += check(name, look.copy(mechanical = mechanical), R.xml.digits, "{&=", SpecialKey.MODE_SYM)
            }
        }
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    private fun check(name: String, look: KeyboardStyle, xml: Int, label: String, toggle: SpecialKey): List<String> {
        applyScreen(Device.PHONE, Look.LIGHT)
        val failed = mutableListOf<String>()
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = look.shown(systemNight = false)
                bottomModeLabel = "ABC"
                bottomModeToggle = SpecialKey.MODE_ALPHA
                leftEdgeLabel = label
                leftEdgeToggle = toggle
                buildInto(keys, letterPage(KeyboardLoader.load(activity, xml)))
                pauseLights()
            }
            idle()
            val buttons = descendants(keys).filterIsInstance<FittedButton>().associateBy { it.text.toString() }
            val edge = buttons.getValue(label)
            val abc = buttons.getValue("ABC")
            val share = edge.textSize / abc.textSize
            if (share < (if (look.mechanical) LEAST_ROUND else LEAST) || edge.textScaleX < NARROWEST) {
                failed += String.format(
                    Locale.ROOT, "%s %s: %.2f of ABC's height, drawn %.2f wide, %d px key", label, name, share, edge.textScaleX, edge.width,
                )
            }
        }
        idle()
        return failed
    }

    private companion object {
        const val LEAST = 0.93f

        /** A mechanical key's rounded face leaves less for the letters' corners. */
        const val LEAST_ROUND = 0.9f

        /** As narrow as the Large keys draw a wide letter. */
        const val NARROWEST = 0.75f
    }
}
