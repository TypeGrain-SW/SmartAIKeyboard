package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Rect
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.FittedButton
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * A label of several letters on a page key ("123", "ABC", "{&=") keeps [MARGIN_DP] of its key's face on each side
 * (#874): on a round mechanical face of the Large keys "123" reached the face's edge. For every skin and the look
 * with none, flat and mechanical, and a real user's look ([RoundMechanicalLook]), normal and Large keys, on the
 * English, Russian and Hebrew pages. A New Year skin's page keys show a picture, their label a badge of its own.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModeKeyLabelTest(
    private val skinId: String,
    private val mechanical: Boolean,
    private val page: LegendPage,
) {

    @Test
    fun severalLettersKeepAMarginOfTheFace() {
        val failed = mutableListOf<String>()
        for (large in listOf(false, true)) {
            // The letters page's "123"; then the labels the 123 page has in the same places.
            for (numbers in listOf(false, true)) failed += gaps(large, numbers)
        }
        assertTrue("$this: ${failed.joinToString("; ")}", failed.isEmpty())
    }

    private fun look(large: Boolean): KeyboardStyle {
        if (skinId == REAL_USER) return RoundMechanicalLook.style(large = large)
        val base = KeyboardStyle(entrance = false, lighting = LightingStyle(reflections = false))
        val look = (Skins.byId(skinId)?.let { base.withSkin(it) } ?: base).copy(mechanical = mechanical)
        return if (large) look.withLargeKeys() else look
    }

    /** Each label with less than [MARGIN_DP] of face on a side. */
    private fun gaps(large: Boolean, numbers: Boolean): List<String> {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        val failed = mutableListOf<String>()
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = look(large).shown(systemNight = true)
                if (numbers) {
                    bottomModeLabel = "ABC"
                    bottomModeToggle = SpecialKey.MODE_ALPHA
                    leftEdgeLabel = "{&="
                    leftEdgeToggle = SpecialKey.MODE_SYM
                }
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                pauseLights()
            }
            idle()
            val density = keys.resources.displayMetrics.density
            val buttons = descendants(keys).filterIsInstance<FittedButton>().filter { it.text.length > 1 }.toList()
            assertTrue("$this: ${buttons.size} labelled keys", buttons.size >= if (numbers) 2 else 1)
            for (button in buttons) {
                val cap = button.background as KeycapDrawable
                if (cap.showsPicture) continue
                cap.setBounds(0, 0, button.width, button.height)
                val (left, right) = gap(button, cap)
                if (minOf(left, right) < (MARGIN_DP - SLACK_DP) * density) {
                    failed += String.format(
                        Locale.ROOT, "%s%s: %.2f dp left, %.2f dp right", button.text, if (large) " large" else "",
                        left / density, right / density,
                    )
                }
            }
        }
        idle()
        return failed
    }

    /** The face left of the label's letters and right of them, px, at their top or foot, whichever is less. */
    private fun gap(button: FittedButton, cap: KeycapDrawable): Pair<Float, Float> {
        val face = cap.restingLabelFace(button.width, button.height)!!
        val shown = button.text.toString()
        val paint = button.paint
        val ink = Rect().also { paint.getTextBounds(shown, 0, shown.length, it) }
        // The line is centred in what the padding leaves (a key measured again keeps no layout to ask).
        val metrics = paint.fontMetrics
        val baseline = if (button.includeFontPadding) -(metrics.top + metrics.bottom) / 2f else -(metrics.ascent + metrics.descent) / 2f
        // From the face's centre.
        val x = (button.compoundPaddingLeft - button.compoundPaddingRight) / 2f - paint.measureText(shown) / 2f + button.acrossFace - face.centerDx
        val y = (button.compoundPaddingTop - button.compoundPaddingBottom) / 2f + baseline + button.onFace - face.centerDy
        fun room(from: Float, step: Float): Float {
            var n = 0
            while (n < MOST_STEPS && listOf(ink.top, ink.bottom).all { face.area.holds(from + (n + 1) * step, y + it, 0f) }) n++
            return n * STEP_PX
        }
        return room(x + ink.left, -STEP_PX) to room(x + ink.right, STEP_PX)
    }

    override fun toString() = "$skinId ${if (skinId == REAL_USER) "own" else if (mechanical) "mechanical" else "flat"} ${page.id}"

    companion object {
        private const val MARGIN_DP = 2f

        /** The views' and the faces' rounding. */
        private const val SLACK_DP = 0.3f
        private const val STEP_PX = 0.25f
        private const val MOST_STEPS = 2000
        private const val REAL_USER = "real_user_look"

        private val SKINS = listOf("none") + Skins.ALL.map { it.id }
        private val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} mechanical={1} {2}")
        fun cases(): List<Array<Any>> =
            SKINS.flatMap { s -> listOf(false, true).flatMap { m -> PAGES.map { arrayOf<Any>(s, m, it) } } } +
                PAGES.map { arrayOf<Any>(REAL_USER, true, it) }
    }
}
