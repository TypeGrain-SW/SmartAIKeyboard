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
import com.github.dm17ryk.smartaikeyboard.ui.OutlinedLegendView
import com.github.dm17ryk.smartaikeyboard.ui.RoundFace
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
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
 * skin's face, or its rimmed key's round face (#779), with its tail margin (DynamicKeyboardView's LARGE_TAIL_MARGIN, [TAIL_MARGIN_MECHANICAL] on a mechanical
 * face) above the face's lower edge, at any size, with hints and with Shift. A skin whose face leaves less room
 * ([SMALLER]) keeps at least its own measured growth, and every page at least [FLOOR] of the normal keys' size, by
 * the letters' drawn size, but the few in [UNDER_FLOOR]: where a face holds the letters under a normal key's size,
 * the hints give way first, then the letters, and the letters stay on their face. A wide letter (Щ, Ж, W) may be drawn
 * narrower to stay on its face, never under [LEAST_SCALE_X] of its width; a normal key's never. While the letters are
 * larger than a normal key's, the hints are at least [MIN_HINT] of them and [MIN_HINT_DP] tall, so they can be read; at
 * or under a normal key's size, they are no larger than a normal key's hint and the middle one at least [FLOOR_HINT] of
 * it. All of it with Shift too, but the growth and the hints, which are measured on the small letters. The normal
 * keys' letters are measured without hints, as drawn.
 *
 * Measured as drawn: a keycap gets its bounds, and moves its labels onto its face, only when it is drawn, so every
 * keycap is given its bounds first ([measure]). Measured before that, the labels sat up to a fifth of a key lower
 * than shown, and Shift's capitals seemed to reach past their faces (#817).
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
        for (shift in listOf(false, true)) {
            // The normal keys' letters as drawn without hints: with hints, a normal page measured here has not taken its
            // size yet (its letters a tenth to a half of it), so it is no measure for the large ones.
            val normal = page(hints = false, large = false, shift = shift)
            for (hints in listOf(false, true)) checkPage(normal, hints, shift, ::check)
        }
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    private fun checkPage(normal: Page, hints: Boolean, shift: Boolean, check: (Boolean, () -> String) -> Unit) {
        run {
            val large = page(hints, large = true, shift = shift)
            val case = "$this${if (hints) " with hints" else ""}${if (shift) " with Shift" else ""}"
            assertTrue("$case: no letters found", normal.letters.size >= MIN_LETTERS && large.letters.size >= MIN_LETTERS)
            val growth = median(large.letters.map { it.height() }) / median(normal.letters.map { it.height() })
            // Never smaller: by their size, as a letter's ink may round a pixel apart at one size.
            val normalSize = median(normal.sizes)
            val sized = median(large.sizes) / normalSize
            val underFloor = UNDER_FLOOR["$this${if (hints) " with hints" else ""}"]
            val floor = underFloor ?: FLOOR
            check(sized >= floor - SIZE_SLACK) { "$case: the large letters are drawn ${fmt(sized, 3)} times the normal ones' size" }
            // Shift's capitals may take less of a round face than the small letters: the growth is the small letters'.
            // A page under [FLOOR] is held by its own least size instead.
            val least = SMALLER[skinId] ?: MIN_GROWTH
            if (!shift && underFloor == null) {
                check(growth >= least) { "$case: the large letters are only ${fmt(growth, 3)} times the normal ones, under ${fmt(least, 2)}" }
            }
            // At or under the normal keys' size, the hints have given way to the letters, down to their least.
            val atNormal = median(large.sizes) <= normalSize * NORMAL_SLACK
            // A typewriter's round caps carry no corner hints. The hints keep their size with Shift, sized to the small letters.
            if (hints && !shift && large.hints.isNotEmpty()) {
                val hintHeight = median(large.hints.map { it.height() })
                val hint = hintHeight / median(large.letters.map { it.height() })
                if (atNormal) {
                    // No larger than a normal key's hint, and down to [FLOOR_HINT] of it.
                    val share = median(large.hintSizes) / normalHintPx(large.density)
                    check(share <= 1f + HINT_SLACK) { "$case: the hints are ${fmt(share, 2)} of a normal key's" }
                    check(share >= FLOOR_HINT - HINT_SLACK) { "$case: the hints are only ${fmt(share, 2)} of a normal key's" }
                } else {
                    check(hint <= MAX_HINT) { "$case: the hints are ${fmt(hint, 3)} of the letters" }
                    // Never too small to read (#768): a letter larger than a normal key's gives way for them.
                    check(hint >= MIN_HINT - HINT_SLACK) { "$case: the hints are only ${fmt(hint, 2)} of the letters" }
                    val dp = hintHeight / large.density
                    check(dp >= MIN_HINT_DP - HINT_SLACK_DP) { "$case: the hints are only ${fmt(dp, 1)} dp tall" }
                }
            }
            // A honeycomb's hint over its letter at the hexagon's top point keeps [HEX_TOP_GAP_DP] off its ink (#778), the tall
            // letters' (й, ф, б) and Shift's capitals' too: nearer, "1" over "й" read as one sign.
            if (hints && Skins.byId(skinId)?.outline == KeyOutline.HONEYCOMB) {
                val near = large.overGaps.filter { it.second < HEX_TOP_GAP_DP * large.density - GAP_SLACK_PX }
                check(near.isEmpty()) { "$case: hints nearer their letters than ${fmt(HEX_TOP_GAP_DP, 0)} dp: ${near.map { "${it.first} ${fmt(it.second / large.density, 2)} dp" }}" }
            }
            // On its face with its tail margin, at every size, with hints and Shift (#768): a honeycomb's hexagon as drawn (#778).
            check(large.offFace.isEmpty()) { "$case: letters off their faces or short of their tail margin: ${large.offFace}" }
            // A wide letter is drawn narrower (#768), never past the least width; a normal key's never.
            check(normal.narrowed.isEmpty()) { "$case: normal letters drawn narrower: ${normal.narrowed}" }
            val tooNarrow = large.narrowed.filter { it.second < LEAST_SCALE_X - SCALE_SLACK }
            check(tooNarrow.isEmpty()) { "$case: letters drawn narrower than ${fmt(LEAST_SCALE_X, 2)}: $tooNarrow" }
        }
    }

    private fun fmt(value: Float, digits: Int): String = String.format(Locale.ROOT, "%.${digits}f", value)

    /** A normal key's corner hint's size, px, as the keyboard draws it (DynamicKeyboardView's HINT_LEGEND_SP). */
    private fun normalHintPx(density: Float): Float {
        val base = KeyboardStyle(entrance = false)
        val look = (Skins.byId(skinId)?.let { base.withSkin(it) } ?: base).copy(mechanical = mechanical)
        return NORMAL_HINT_SP * look.legendPct / 100f * KeyboardSize.legendScale(look) * density
    }

    /**
     * A page's letters and hints as drawn, in their keys' px, the letters' sizes (px, as scaled), the letters whose ink
     * leaves their skin's face, the screen's density, and the letters drawn narrower than their width, with how much.
     */
    private class Page(
        val letters: List<RectF>,
        val hints: List<RectF>,
        val hintSizes: List<Float>,
        val sizes: List<Float>,
        val offFace: List<String>,
        val density: Float,
        val narrowed: List<Pair<String, Float>>,
        /** Each letter whose hint is over it, with the room between their inks, px. */
        val overGaps: List<Pair<String, Float>>,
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
            result = measure(keys, if (mechanical) TAIL_MARGIN_MECHANICAL else TAIL_MARGIN)
        }
        idle()
        return result!!
    }

    /** [keys]' letter page as drawn; [tailMargin] is the room, as a share of a letter's size, kept under its tail. */
    private fun measure(keys: ViewGroup, tailMargin: Float): Page {
        val letters = mutableListOf<RectF>()
        val hints = mutableListOf<RectF>()
        val hintSizes = mutableListOf<Float>()
        val sizes = mutableListOf<Float>()
        val offFace = mutableListOf<String>()
        val narrowed = mutableListOf<Pair<String, Float>>()
        val overGaps = mutableListOf<Pair<String, Float>>()
        val rows = (0 until keys.childCount).map { keys.getChildAt(it) }.dropLast(1)
        val cells = rows.flatMap { descendants(it).filterIsInstance<FrameLayout>().toList() }
        // As drawn: a keycap gets its bounds, and moves its labels onto its face, only when it is drawn.
        for (cell in cells) (cell.getChildAt(0)?.background as? KeycapDrawable)?.setBounds(0, 0, cell.width, cell.height)
        for (cell in cells) {
            val cap = cell.getChildAt(0)?.background as? KeycapDrawable ?: continue
            val texts = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
            val main = texts.firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: continue
            val shown = main.text.toString()
            if (shown.length != 1 || !shown[0].isLetter()) continue
            val ink = inkOf(main)
            letters += ink
            val size = main.textSize * main.scaleY
            sizes += size
            if (main.textScaleX != 1f) narrowed += shown to main.textScaleX
            texts.firstOrNull { it !== main && it.text.isNotBlank() }?.let {
                val hint = inkOf(it)
                hints += hint
                hintSizes += it.textSize * it.scaleY
                // Over its letter: the room between them.
                if (hint.right > ink.left && hint.left < ink.right && hint.bottom <= ink.centerY()) overGaps += "$shown under ${it.text}" to ink.top - hint.bottom
            }
            // A ring glyph is laid out by its face (#483).
            if ((main as? StyledLegendView)?.letterStyle == LetterStyle.RINGS) continue
            // A rimmed key's round face (#779) as a skin's: a label outlined for the rim may reach its inner edge,
            // [RoundFace.RIM_REACH_DP] past the face.
            val round = cap.restingRoundFace(cell.width, cell.height)
            val face = round ?: cap.restingSkinFace(cell.width, cell.height) ?: continue
            val reach = if (round != null && (main as? OutlinedLegendView)?.outlined == true) RoundFace.RIM_REACH_DP * keys.resources.displayMetrics.density else 0f
            val rect = RectF().also { cap.restingFace(it, keepToCurve = false) }
            // The ink with the room kept under its tail, less a pixel or so of the views' rounding.
            val inner = RectF(ink).apply {
                inset(SLACK_PX, SLACK_PX)
                bottom += tailMargin * size
            }
            val corners = listOf(inner.left to inner.top, inner.right to inner.top, inner.left to inner.bottom, inner.right to inner.bottom)
            if (corners.any { (x, y) -> !face.holds(x - rect.centerX(), y - rect.centerY(), -reach) }) offFace += "$shown $ink on $rect"
        }
        return Page(letters, hints, hintSizes, sizes, offFace, keys.resources.displayMetrics.density, narrowed, overGaps)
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

        /**
         * How large the Large keys' letters are drawn on every page, at least, as a share of the normal keys' size, but
         * the pages in [UNDER_FLOOR] (DynamicKeyboardView's LARGE_FLOOR_LEAST): a letter a little smaller that sits on
         * its face beats a full-size one on the face's rim.
         */
        private const val FLOOR = 0.92f

        /**
         * The only pages whose faces hold their letters under [FLOOR], each with its least size as measured with Shift
         * off or on (less 0.01), as a share of the normal keys' size; none smaller than on master (laser's flat Russian
         * page with hints as large, 0.79). Shown
         * larger, their letters would reach over the face's rim. Why:
         * - a round face under a hint (with hints): the hint, at [FLOOR_HINT] of a normal key's, takes the top of the
         *   circle, and the letters' tails (у, Щ, Ц, Д) keep their margin above its narrowing foot, so only a smaller
         *   letter fits between them;
         * - a round face and tall letters (New Year's Russian and Hebrew pages without hints): Й's breve and Щ's tail
         *   (ק's, ף's) reach the circle's narrowing top and foot;
         * - Shift's capitals on a round face (alien_glyphs' Russian page without hints): Й and Щ as capitals are taller.
         */
        private val UNDER_FLOOR: Map<String, Float> = mapOf(
            // A round face under a hint.
            "laser flat ru with hints" to 0.77f,
            "laser mechanical ru with hints" to 0.65f,
            "pearl_rose flat ru with hints" to 0.75f,
            "pearl_rose mechanical ru with hints" to 0.55f,
            "watch_dial flat ru with hints" to 0.75f,
            "watch_dial mechanical ru with hints" to 0.55f,
            "bubble_soap mechanical ru with hints" to 0.88f,
            "alien_glyphs mechanical en with hints" to 0.83f,
            "alien_glyphs mechanical ru with hints" to 0.86f,
            "alien_glyphs mechanical he with hints" to 0.83f,
            "newyear_red_gold flat ru with hints" to 0.70f,
            "newyear_red_gold mechanical ru with hints" to 0.60f,
            "newyear_red_gold mechanical he with hints" to 0.88f,
            "newyear_silver_blue flat ru with hints" to 0.70f,
            "newyear_silver_blue mechanical ru with hints" to 0.60f,
            "newyear_silver_blue mechanical he with hints" to 0.88f,
            "newyear_night flat ru with hints" to 0.70f,
            "newyear_night mechanical ru with hints" to 0.60f,
            "newyear_night mechanical he with hints" to 0.88f,
            // A round face and tall letters.
            "newyear_red_gold flat ru" to 0.85f,
            "newyear_red_gold mechanical ru" to 0.69f,
            "newyear_red_gold mechanical he" to 0.86f,
            "newyear_silver_blue flat ru" to 0.85f,
            "newyear_silver_blue mechanical ru" to 0.69f,
            "newyear_night mechanical ru" to 0.75f,
            // Shift's capitals on a round face.
            "alien_glyphs mechanical ru" to 0.86f,
        )

        /** DynamicKeyboardView's LARGE_TAIL_MARGIN and LARGE_TAIL_MARGIN_MECHANICAL: the room kept under a tail. */
        private const val TAIL_MARGIN = 0.10f
        private const val TAIL_MARGIN_MECHANICAL = 0.05f

        /** The views' rounding of a size, as a share of it, for [FLOOR]. */
        private const val SIZE_SLACK = 0.005f

        /** The normal keys' hints' size, sp, as the keyboard draws them (DynamicKeyboardView's HINT_LEGEND_SP). */
        private const val NORMAL_HINT_SP = 10f

        /**
         * How small a Large key's hint gets, at least, as a share of a normal key's, on a page whose letters are no larger
         * than a normal key's (DynamicKeyboardView's LARGE_FLOOR_HINT_LEAST): about 8 dp, still read.
         */
        private const val FLOOR_HINT = 0.8f

        /** A letter this much larger than the normal keys' size is still drawn at it, the views' rounding aside. */
        private const val NORMAL_SLACK = 1.01f

        /**
         * The skins whose faces leave less room than [MIN_GROWTH] takes (#768), each with its least growth as measured
         * (less 0.02) in any of the cases above, by the letters' ink: a lone hexagon's with hints (honey_light, blueprint:
         * their corner hint under the hexagon's slanted edge, the letters under it, the mechanical Russian pages at a normal
         * key's size; a honeycomb's hints at its top points leave honey_dark at least 1.37 on its mechanical Russian page,
         * #778: each row's hints stand at the top its widest takes, the "№" over х, and the letters under the narrower
         * ones fit that much lower), and the ring
         * glyph skin's round faces are laid out by their rings. The typewriter, steam and sweet mix skins' round faces
         * inside their rims hold the letters centred (#779), at least 1.2 times a normal key's: the circle's narrowing
         * top and foot hold the tall letters (Й, Щ, ק). A growth under 1 is a page at the normal
         * keys' size whose letters' ink is a little shorter (Shift's capitals, a narrower Щ): their drawn size is never
         * under the normal keys' ([FLOOR]). On a few gloss, pearl and glowing faces it is the hints' readable least
         * ([MIN_HINT], [MIN_HINT_DP]) that takes the letters under [MIN_GROWTH]: the letters give way to them. On a few
         * more (space_mission, bubble_pastel, crystal) the letters stay nearer their face's middle rather than a little
         * larger lower down. The pages of [UNDER_FLOOR] are not counted here.
         */
        private val SMALLER: Map<String, Float> = mapOf(
            "space_mission" to 1.35f,
            "hazard_lab" to 1.16f,
            "industrial" to 1.37f,
            "phosphor" to 1.37f,
            "alien_crystal" to 1.23f,
            "aqua_gel" to 1.23f,
            "teal_jelly" to 1.31f,
            "sweet_candy" to 1.19f,
            "sweet_mix" to 1.21f,
            "tw_mint_chrome" to 1.18f,
            "tw_vintage" to 1.21f,
            "tw_black_chrome" to 1.18f,
            "bubble_pastel" to 1.34f,
            "bubble_soap" to 0.91f,
            "bubble_sculpted" to 1.29f,
            "laser" to 0.92f,
            "alien_glyphs" to 0.98f,
            "alien_membrane" to 0.98f,
            "honey_light" to 0.98f,
            "honey_dark" to 1.35f,
            "blueprint" to 0.98f,
            "newyear_red_gold" to 0.95f,
            "newyear_silver_blue" to 0.90f,
            "newyear_night" to 0.95f,
            "steam_walnut" to 1.21f,
            "steam_black_gold" to 1.22f,
            "steam_rose_copper" to 1.23f,
            "eyeshadow_palette" to 1.26f,
            "pearl_caramel" to 1.21f,
            "perfume_glass" to 1.26f,
            "quilted_red" to 1.26f,
            "navy_baroque" to 1.35f,
            "ivory_emerald" to 1.35f,
            "pearl_rose" to 0.91f,
            "watch_dial" to 0.91f,
            "crystal_rose" to 1.09f,
            "crystal_gold" to 1.09f,
            "crystal_silver" to 1.09f,
            "diamond_platinum" to 1.09f,
        )

        /** The least room between a honeycomb's hint at the top point and its letter under it, dp (DynamicKeyboardView's HEX_TOP_GAP_DP, #778). */
        private const val HEX_TOP_GAP_DP = 2f

        /** The views' whole-pixel rounding, for [HEX_TOP_GAP_DP]. */
        private const val GAP_SLACK_PX = 0.5f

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
         * How tall a Large key's hint is, at least, as a share of its letter and in dp, while its letters are larger than
         * a normal key's (DynamicKeyboardView's LARGE_HINT_LEAST_PER_LABEL and LARGE_HINT_LEAST_DP), less the rounding.
         */
        private const val MIN_HINT = 0.4f
        private const val HINT_SLACK = 0.02f
        private const val MIN_HINT_DP = 6.5f
        private const val HINT_SLACK_DP = 0.4f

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
