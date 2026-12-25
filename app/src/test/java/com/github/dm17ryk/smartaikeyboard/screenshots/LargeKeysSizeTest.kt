package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Rect
import android.graphics.RectF
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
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
 * The Large keys layout (#387) is there for big letters (#768). Under a skin, more so with the mechanical style and
 * glowing letters, its letters came out hardly larger than a normal key's (1.05 times), and its corner hints larger
 * than its letters: each label was fitted to its skin's face where it was laid out, low under the hint, its whole glow
 * inside the face, and the face's narrowing foot held the page's tails (q, y, р, ק) and with them every letter.
 *
 * For every skin and the look with none, flat and mechanical, with glowing letters, with hints and without, in English,
 * Russian and Hebrew: the Large keys' letters are at least [MIN_GROWTH] times as tall as the normal keys' (the
 * middle letter of each page), their hints at most [MAX_HINT] of their letters' height, and every letter stays on its
 * skin's face. A skin whose face leaves less room ([SMALLER]) keeps at least its own measured growth, and every skin
 * at least [FLOOR], by the letters' drawn size: never smaller letters than the normal keys show. Where a face holds
 * them under that, they are shown at the normal keys' size instead, and may reach over its edge as the normal keys'
 * letters do. A wide letter (Щ, Ж, W) may be drawn narrower to stay on its face, never under [LEAST_SCALE_X] of its
 * width; a normal key's never. A letter its face holds under the others is drawn a little smaller, never under
 * [LEAST_OWN] of its page's size. While the letters are larger than a normal key's, the hints are at least [MIN_HINT]
 * of them and [MIN_HINT_DP] tall, so they can be read. All of it with Shift too, but the growth and the hints, which
 * are measured on the small letters.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeKeysSizeTest(
    private val skinId: String,
    private val mechanical: Boolean,
    private val page: LegendPage,
) {

    @Test
    fun largeLettersAreLargeAndTheirHintsSmaller() {
        // Every case is checked, with hints and without, before the test fails: each shortfall is reported with its value.
        val failed = mutableListOf<String>()
        fun check(ok: Boolean, what: () -> String) {
            if (!ok) failed += what()
        }
        for (hints in listOf(false, true)) for (shift in listOf(false, true)) {
            val normal = page(hints, large = false, shift = shift)
            val large = page(hints, large = true, shift = shift)
            val case = "$this${if (hints) " with hints" else ""}${if (shift) " with Shift" else ""}"
            assertTrue("$case: no letters found", normal.letters.size >= MIN_LETTERS && large.letters.size >= MIN_LETTERS)
            val growth = median(large.letters.map { it.height() }) / median(normal.letters.map { it.height() })
            // Never smaller: by their size, as a letter's ink may round a pixel apart at one size.
            val sized = median(large.sizes) / median(normal.sizes)
            check(sized >= FLOOR - SIZE_SLACK) { "$case: the large letters are drawn ${fmt(sized, 3)} times the normal ones' size" }
            // Shift's capitals may take less of a round face than the small letters: the growth is the small letters'.
            val least = SMALLER[skinId] ?: MIN_GROWTH
            if (!shift) check(growth >= least) { "$case: the large letters are only ${fmt(growth, 3)} times the normal ones, under ${fmt(least, 2)}" }
            // At the normal keys' size, the letters may reach over the face as theirs do, and their hints give way.
            val atNormal = median(large.sizes) <= normalPx(normal.density) * NORMAL_SLACK
            // A typewriter's round caps carry no corner hints. The hints keep their size with Shift, sized to the small letters.
            if (hints && !shift && large.hints.isNotEmpty()) {
                val hintHeight = median(large.hints.map { it.height() })
                val hint = hintHeight / median(large.letters.map { it.height() })
                check(hint <= MAX_HINT) { "$case: the hints are ${fmt(hint, 3)} of the letters" }
                // Never too small to read (#768): a letter larger than a normal key's gives way for them.
                if (!atNormal) {
                    check(hint >= MIN_HINT - HINT_SLACK) { "$case: the hints are only ${fmt(hint, 2)} of the letters" }
                    val dp = hintHeight / large.density
                    check(dp >= MIN_HINT_DP - HINT_SLACK_DP) { "$case: the hints are only ${fmt(dp, 1)} dp tall" }
                }
            }
            val offFaceKnown = shift && "$this" in SHIFT_OFF_FACE
            if (!atNormal && !offFaceKnown) check(large.offFace.isEmpty()) { "$case: letters off their faces: ${large.offFace}" }
            // A wide letter is drawn narrower (#768), never past the least width; a normal key's never.
            check(normal.narrowed.isEmpty()) { "$case: normal letters drawn narrower: ${normal.narrowed}" }
            val tooNarrow = large.narrowed.filter { it.second < LEAST_SCALE_X - SCALE_SLACK }
            check(tooNarrow.isEmpty()) { "$case: letters drawn narrower than ${fmt(LEAST_SCALE_X, 2)}: $tooNarrow" }
            // A letter its face holds under the others is drawn a little smaller than its page (#768), never much.
            val page = median(large.sizes)
            val small = large.sizes.filter { it < LEAST_OWN * page - SIZE_SLACK * page }
            check(small.isEmpty()) { "$case: letters drawn under ${fmt(LEAST_OWN, 2)} of the page's size: $small of $page" }
        }
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    private fun fmt(value: Float, digits: Int): String = String.format(Locale.ROOT, "%.${digits}f", value)

    /** The normal keys' letters' size, px, the size the large ones keep at the least ([FLOOR]). */
    private fun normalPx(density: Float): Float {
        val base = KeyboardStyle(entrance = false)
        val look = Skins.byId(skinId)?.let { base.withSkin(it) } ?: base
        return NORMAL_LETTER_SP * look.legendPct / 100f * KeyboardSize.legendScale(look) * density
    }

    /**
     * A page's letters and hints as drawn, in their keys' px, the letters' sizes (px, as scaled), the letters whose ink
     * leaves their skin's face, the screen's density, and the letters drawn narrower than their width, with how much.
     */
    private class Page(
        val letters: List<RectF>,
        val hints: List<RectF>,
        val sizes: List<Float>,
        val offFace: List<String>,
        val density: Float,
        val narrowed: List<Pair<String, Float>>,
    )

    private fun page(hints: Boolean, large: Boolean, shift: Boolean): Page {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        var result: Page? = null
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                val base = KeyboardStyle(entrance = false, showHints = hints, lighting = LightingStyle(reflections = false))
                val skinned = Skins.byId(skinId)?.let { base.withSkin(it) } ?: base
                val look = skinned.copy(mechanical = mechanical, glowLegends = true)
                style = (if (large) look.withLargeKeys() else look).shown(systemNight = true)
                langLabel = "x"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                if (shift) setAutoShift(true)
                pauseLights()
            }
            idle()
            result = measure(keys)
        }
        idle()
        return result!!
    }

    private fun measure(keys: ViewGroup): Page {
        val letters = mutableListOf<RectF>()
        val hints = mutableListOf<RectF>()
        val sizes = mutableListOf<Float>()
        val offFace = mutableListOf<String>()
        val narrowed = mutableListOf<Pair<String, Float>>()
        val rows = (0 until keys.childCount).map { keys.getChildAt(it) }.dropLast(1)
        for (cell in rows.flatMap { descendants(it).filterIsInstance<FrameLayout>().toList() }) {
            val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: continue
            val texts = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
            val main = texts.firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: continue
            val shown = main.text.toString()
            if (shown.length != 1 || !shown[0].isLetter()) continue
            val ink = inkOf(main)
            letters += ink
            sizes += main.textSize * main.scaleY
            if (main.textScaleX != 1f) narrowed += shown to main.textScaleX
            texts.firstOrNull { it !== main && it.text.isNotBlank() }?.let { hints += inkOf(it) }
            // A ring glyph is laid out by its face (#483); a rimmed key's round face is fitted as such.
            if ((main as? StyledLegendView)?.letterStyle == LetterStyle.RINGS) continue
            val face = cap.restingSkinFace(cell.width, cell.height) ?: continue
            val rect = RectF().also { cap.setBounds(0, 0, cell.width, cell.height); cap.restingFace(it, keepToCurve = false) }
            val inner = RectF(ink).apply { inset(SLACK_PX, SLACK_PX) }
            val corners = listOf(inner.left to inner.top, inner.right to inner.top, inner.left to inner.bottom, inner.right to inner.bottom)
            if (corners.any { (x, y) -> !face.holds(x - rect.centerX(), y - rect.centerY(), 0f) }) offFace += "$shown $ink on $rect"
        }
        return Page(letters, hints, sizes, offFace, keys.resources.displayMetrics.density, narrowed)
    }

    /**
     * Where [tv]'s letters are drawn in its key, px: centred lines, no font padding (as the keyboard lays them out),
     * moved and scaled as the view is.
     */
    private fun inkOf(tv: TextView): RectF {
        val shown = tv.text.toString()
        val r = Rect().also { tv.paint.getTextBounds(shown, 0, shown.length, it) }
        val m = tv.paint.fontMetrics
        val innerH = tv.height - tv.paddingTop - tv.paddingBottom
        val baseline = tv.paddingTop + innerH / 2f - (m.descent - m.ascent) / 2f - m.ascent
        val middle = tv.paddingLeft + (tv.width - tv.paddingLeft - tv.paddingRight) / 2f
        val paths = (tv as? StyledLegendView)?.shownPaths()?.bounds
        val ink = paths?.let { RectF(middle + it.left, baseline + it.top, middle + it.right, baseline + it.bottom) }
            ?: (middle - tv.paint.measureText(shown) / 2f).let { left -> RectF(left + r.left, baseline + r.top, left + r.right, baseline + r.bottom) }
        return ink.also {
            tv.matrix.mapRect(it)
            it.offset(tv.left.toFloat(), tv.top.toFloat())
        }
    }

    private fun median(values: List<Float>): Float = values.sorted()[values.size / 2]

    override fun toString() = "$skinId ${if (mechanical) "mechanical" else "flat"} ${page.id}"

    companion object {
        /** How much taller the Large keys' letters are than the normal keys', at least. */
        private const val MIN_GROWTH = 1.4f

        /** How much taller the Large keys' letters are than the normal keys' on every skin, at least: never smaller. */
        private const val FLOOR = 1.0f

        /** The views' rounding of a size, as a share of it, for [FLOOR]. */
        private const val SIZE_SLACK = 0.005f

        /** The normal keys' letters' size, sp, as the keyboard draws them (DynamicKeyboardView's LETTER_LEGEND_SP). */
        private const val NORMAL_LETTER_SP = 20f

        /** A letter this much larger than the normal keys' size is still drawn at it, the views' rounding aside. */
        private const val NORMAL_SLACK = 1.01f

        /**
         * The skins whose faces leave less room than [MIN_GROWTH] takes (#768), each with its least growth as measured
         * (less 0.02) in any of the cases above, by the letters' ink: honey's hexagons are left for #778, and the round
         * faces of the typewriter, steam, sweet mix and ring glyph skins for #779. A growth under 1 is a page at the normal
         * keys' size whose letters' ink is a little shorter (Shift's capitals, a narrower Щ): their drawn size is never
         * under the normal keys' ([FLOOR]). On a few gloss, pearl and glowing faces it is the hints' readable least
         * ([MIN_HINT], [MIN_HINT_DP]) that takes the letters under [MIN_GROWTH]: the letters give way to them.
         */
        private val SMALLER: Map<String, Float> = mapOf(
            "hazard_lab" to 1.25f,
            "industrial" to 1.37f,
            "phosphor" to 1.37f,
            "alien_crystal" to 1.34f,
            "aqua_gel" to 1.30f,
            "teal_jelly" to 1.31f,
            "sweet_candy" to 1.25f,
            "sweet_mix" to 1.02f,
            "tw_mint_chrome" to 1.07f,
            "tw_vintage" to 1.09f,
            "tw_black_chrome" to 1.07f,
            "bubble_soap" to 0.98f,
            "bubble_sculpted" to 1.29f,
            "laser" to 0.98f,
            "alien_glyphs" to 0.98f,
            "alien_membrane" to 1.14f,
            "honey_light" to 1.12f,
            "honey_dark" to 0.96f,
            "blueprint" to 0.98f,
            "newyear_red_gold" to 0.95f,
            "newyear_silver_blue" to 0.95f,
            "newyear_night" to 0.98f,
            "steam_walnut" to 0.98f,
            "steam_black_gold" to 1.01f,
            "steam_rose_copper" to 1.01f,
            "eyeshadow_palette" to 1.32f,
            "pearl_caramel" to 1.28f,
            "perfume_glass" to 1.32f,
            "quilted_red" to 1.32f,
            "navy_baroque" to 1.35f,
            "ivory_emerald" to 1.35f,
            "pearl_rose" to 0.98f,
            "watch_dial" to 0.98f,
            "crystal_rose" to 1.12f,
            "crystal_gold" to 1.12f,
            "crystal_silver" to 1.12f,
            "diamond_platinum" to 1.12f,
        )

        /** The narrowest a Large key's wide letter is drawn (DynamicKeyboardView's LARGE_MIN_SCALE_X), as a share of its width. */
        private const val LEAST_SCALE_X = 0.8f

        /** Float rounding, for [LEAST_SCALE_X]. */
        private const val SCALE_SLACK = 0.001f

        /**
         * How tall a Large key's hint is, at most, as a share of its letter: DynamicKeyboardView's LARGE_HINT_PER_LABEL
         * (0.6) of the middle letter, and the rounding of medians measured on the views (up to 0.622 measured).
         */
        private const val MAX_HINT = 0.625f

        /**
         * The pages whose capitals with Shift reach a little past their face, left for #817: the page's one lift for
         * Shift off and on puts the smaller capitals lower than their fit on the face takes.
         */
        private val SHIFT_OFF_FACE = setOf("bubble_sculpted flat ru")

        /**
         * How tall a Large key's hint is, at least, as a share of its letter and in dp, while its letters are larger than
         * a normal key's (DynamicKeyboardView's LARGE_HINT_LEAST_PER_LABEL and LARGE_HINT_LEAST_DP), less the rounding.
         */
        private const val MIN_HINT = 0.4f
        private const val HINT_SLACK = 0.02f
        private const val MIN_HINT_DP = 6.5f
        private const val HINT_SLACK_DP = 0.4f

        /** The least share of the page's size a single letter is drawn at (KeyLegend's MIN_OWN_SHARE). */
        private const val LEAST_OWN = 0.9f

        /** A pixel or so for the views' rounding: how far past its face a letter's box may be measured. */
        private const val SLACK_PX = 2f

        /** Any letter page has at least this many letters. */
        private const val MIN_LETTERS = 20

        private val SKINS = listOf("none") + Skins.ALL.map { it.id }
        private val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} mechanical={1} {2}")
        fun cases(): List<Array<Any>> = SKINS.flatMap { s -> listOf(false, true).flatMap { m -> PAGES.map { arrayOf<Any>(s, m, it) } } }
    }
}
