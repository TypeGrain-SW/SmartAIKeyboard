package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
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
 * The bottom row's comma and full stop (#845): they took the page's one size, and on a Large keys page (whose letters
 * set it, at twice a normal key's) or a round skin's page (held by letters under their hints) they came out at a third of
 * a normal key's, with the stop's "!" at its full size beside the stop, on its line, and larger than it.
 *
 * For every skin and the look with none, flat and mechanical, and a real user's look ([RoundMechanicalLook]), with
 * hints, in English, Russian and Hebrew, with normal and Large keys: the comma and the stop are drawn at least as large
 * as a plain key's letter ([MarkKeysSizeTest.LEAST] of it, the views' rounding), but where their faces hold them smaller
 * ([UNDER]); the "!" at most [MAX_HINT] of the stop, and above the stop's line (a small letter's top on it).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkKeysSizeTest(
    private val skinId: String,
    private val mechanical: Boolean,
    private val page: LegendPage,
) {

    @Test
    fun commaAndStopAreLargeAndTheHintOffTheLine() {
        // Every case is checked before the test fails: each shortfall is reported with its value.
        val failed = mutableListOf<String>()
        fun check(ok: Boolean, what: () -> String) {
            if (!ok) failed += what()
        }
        for (large in listOf(false, true)) {
            val case = "$this${if (large) " large" else ""}"
            val marks = marks(large)
            val least = (UNDER[case] ?: LEAST) - SLACK
            check(marks.comma / marks.plain >= least) { "$case: the comma is ${fmt(marks.comma / marks.plain)} of a plain key's letter" }
            check(marks.stop / marks.plain >= least) { "$case: the full stop is ${fmt(marks.stop / marks.plain)} of a plain key's letter" }
            check(marks.hint / marks.stop <= MAX_HINT + SLACK) { "$case: its hint is ${fmt(marks.hint / marks.stop)} of the full stop" }
            check(marks.hintOverLine >= -LINE_SLACK_DP) { "$case: its hint reaches ${fmt(-marks.hintOverLine)} dp into the stop's line" }
        }
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    private fun fmt(value: Float): String = String.format(Locale.ROOT, "%.3f", value)

    private fun look(large: Boolean): KeyboardStyle {
        if (skinId == REAL_USER) return RoundMechanicalLook.style(large = large, hints = true)
        val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
        val look = (Skins.byId(skinId)?.let { base.withSkin(it) } ?: base).copy(mechanical = mechanical)
        return if (large) look.withLargeKeys() else look
    }

    /**
     * The comma's, the stop's and its hint's sizes, px, a plain key's letter in the look's own Letter size and key
     * height, px, and how far the hint's lowest ink is above the stop's line, dp.
     */
    private class Marks(val comma: Float, val stop: Float, val hint: Float, val plain: Float, val hintOverLine: Float)

    private fun marks(large: Boolean): Marks {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        var result: Marks? = null
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val look = look(large)
            DynamicKeyboardView(activity) { }.apply {
                style = look.shown(systemNight = true)
                langLabel = "Lang"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                pauseLights()
            }
            idle()
            // Drawn once: a label's text layout, which places its baseline, is made as it is drawn.
            keys.draw(Canvas(Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)))
            val density = keys.resources.displayMetrics.density
            val normal = look.withoutLargeKeys()
            val plain = LETTER_SP * normal.legendPct / 100f * KeyboardSize.legendScale(normal) * density
            var comma = 0f
            var stop = 0f
            var hint = 0f
            var overLine = Float.NaN
            val r = Rect()
            for (cell in descendants(keys).filterIsInstance<FrameLayout>()) {
                val texts = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
                val main = texts.firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: continue
                when (main.text.toString()) {
                    "," -> comma = main.textSize * main.scaleY
                    "." -> {
                        stop = main.textSize * main.scaleY
                        val corner = texts.firstOrNull { it !== main && it.layoutParams.width == WRAP_CONTENT && it.text.isNotBlank() } ?: continue
                        hint = corner.textSize * corner.scaleY
                        main.paint.getTextBounds("x", 0, 1, r)
                        val lineTop = main.top + main.translationY + main.baseline + r.top
                        val text = corner.text.toString()
                        corner.paint.getTextBounds(text, 0, text.length, r)
                        val hintBottom = corner.top + corner.translationY + corner.baseline + r.bottom
                        overLine = (lineTop - hintBottom) / density
                    }
                }
            }
            assertTrue("$this: no comma or full stop found", comma > 0f && stop > 0f)
            // A typewriter's round faces carry no hints: nothing over the stop's line.
            if (overLine.isNaN()) overLine = Float.MAX_VALUE
            result = Marks(comma, stop, hint, plain, overLine)
        }
        idle()
        return result!!
    }

    override fun toString() = "$skinId ${if (skinId == REAL_USER) "own" else if (mechanical) "mechanical" else "flat"} ${page.id}"

    companion object {
        /** A plain key's letter, sp (DynamicKeyboardView's LETTER_LEGEND_SP). */
        private const val LETTER_SP = 20f

        /** The least the comma and the stop are, as a share of a plain key's letter: as large, but for the views' rounding. */
        private const val LEAST = 1f

        /** The largest the stop's hint is, as a share of the stop (DynamicKeyboardView's MARK_HINT_PER_MARK). */
        private const val MAX_HINT = 0.7f

        /** The views' rounding of a size. */
        private const val SLACK = 0.005f

        /** The views' rounding of a place, dp. */
        private const val LINE_SLACK_DP = 0.5f

        /** A real user's look ([RoundMechanicalLook]), which is mechanical. */
        private const val REAL_USER = "real_user_look"

        /**
         * The only pages whose faces hold the comma or the stop under a plain key's letter, with the share they are at (less
         * 0.005):
         * - the small round face of a mechanical key on a Large keys page, whose "!" keeps a readable size (half of a Large
         *   key's hint) over the stop's line: 0.955. Before (#845) the stop there was 0.45 to 0.61 of it;
         * - a typewriter's round face inside its rim, which the comma's tail reaches at its foot: 0.974 to 0.986.
         */
        private val UNDER: Map<String, Float> =
            listOf("laser", "newyear_red_gold", "newyear_silver_blue", "newyear_night", "pearl_rose", "watch_dial")
                .flatMap { skin -> listOf("en", "ru", "he").map { "$skin mechanical $it large" to 0.95f } }.toMap() +
                listOf("steam_walnut", "steam_black_gold", "steam_rose_copper", "sweet_mix").flatMap { skin ->
                    listOf("flat", "mechanical").flatMap { mode ->
                        listOf("en", "ru", "he").flatMap { page -> listOf("", " large").map { "$skin $mode $page$it" to 0.97f } }
                    }
                }.toMap()

        private val SKINS = listOf("none") + Skins.ALL.map { it.id }
        private val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} mechanical={1} {2}")
        fun cases(): List<Array<Any>> =
            SKINS.flatMap { s -> listOf(false, true).flatMap { m -> PAGES.map { arrayOf<Any>(s, m, it) } } } +
                PAGES.map { arrayOf<Any>(REAL_USER, true, it) }
    }
}
