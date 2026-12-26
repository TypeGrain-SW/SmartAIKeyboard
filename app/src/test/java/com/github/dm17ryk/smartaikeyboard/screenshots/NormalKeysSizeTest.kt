package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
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
 * The normal keys' letters (#853): on a skin's round face, more so with the mechanical style, the Russian page's letters
 * came out far smaller than a plain key's (Laser's a fifth of it, New Year's a tenth), and their corner hints larger
 * than they were: each hint sat in the corner of the box inside the circle, near a narrow key's middle, and the one key
 * that held the page (ф under its @, й, щ) took every letter down with it. Nothing caught it: the skins' pictures are
 * taken without hints, and only the Large keys had a size test (LargeKeysSizeTest).
 *
 * For every skin and the look with none, flat and mechanical, and a real user's look ([RoundMechanicalLook]), with
 * hints, in English, Russian and Hebrew, with the number row and without: the page's middle letter is at least
 * [LEAST] of a plain key's letter (DynamicKeyboardView's NORMAL_LETTER_LEAST) and every letter at least [LEAST_ANY] of
 * it, a row's few holding letters drawn a little smaller (#825), but on the pages of [UNDER], whose faces hold them
 * smaller; every hint at most [MAX_HINT] of its letter (DynamicKeyboardView's HINT_PER_LETTER); the number row's digits,
 * which have no hints, by their own fit at least [LEAST] of a plain key's letter, but held to [DIGIT_PER_LETTER] times the
 * page's largest letter, not under [DIGIT_LEAST_DP]: larger, over small letters, they read as another font.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NormalKeysSizeTest(
    private val skinId: String,
    private val mechanical: Boolean,
    private val page: LegendPage,
) {

    @Test
    fun lettersAreLargeAndTheirHintsSmaller() {
        // Every case is checked before the test fails: each shortfall is reported with its value.
        val failed = mutableListOf<String>()
        fun check(ok: Boolean, what: () -> String) {
            if (!ok) failed += what()
        }
        for (numberRow in listOf(true, false)) {
            val case = "$this${if (numberRow) "" else " without number row"}"
            val keys = page(numberRow)
            assertTrue("$case: no letters found", keys.letters.size >= MIN_LETTERS)
            val plain = plainLetterPx(keys.density)
            val under = UNDER[case]
            val middle = median(keys.letters) / plain
            val least = keys.letters.min() / plain
            check(middle >= (under?.first ?: LEAST) - SLACK) { "$case: the middle letter is ${fmt(middle)} of a plain key's" }
            check(least >= (under?.second ?: LEAST_ANY) - SLACK) { "$case: the least letter is ${fmt(least)} of a plain key's" }
            val large = keys.hintPerLetter.filter { it.second > MAX_HINT + SLACK }
            check(large.isEmpty()) { "$case: hints larger than ${fmt(MAX_HINT)} of their letters: $large" }
            if (numberRow) {
                check(keys.digits.size == DIGITS) { "$case: ${keys.digits.size} digits found" }
                // Held to [DIGIT_PER_LETTER] times the largest letters, so they do not read as another font, not under
                // [DIGIT_LEAST_DP]; at least that or [LEAST] of a plain key's letter, the less.
                val held = maxOf(DIGIT_PER_LETTER * keys.letters.max(), DIGIT_LEAST_DP * keys.density)
                val least = (keys.digits.minOrNull() ?: 0f)
                val most = (keys.digits.maxOrNull() ?: 0f)
                check(least >= minOf(LEAST * plain, held) * (1f - SLACK)) { "$case: the least digit is ${fmt(least / plain)} of a plain key's letter" }
                check(most <= held * (1f + SLACK)) { "$case: the largest digit is ${fmt(most / keys.letters.max())} of the largest letter" }
            }
        }
        assertTrue(failed.joinToString("; "), failed.isEmpty())
    }

    private fun fmt(value: Float): String = String.format(Locale.ROOT, "%.3f", value)

    private fun look(): KeyboardStyle {
        if (skinId == REAL_USER) return RoundMechanicalLook.style(large = false, hints = true)
        val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
        return (Skins.byId(skinId)?.let { base.withSkin(it) } ?: base).copy(mechanical = mechanical)
    }

    /** A plain key's letter, px, in the look's own Letter size and key height (DynamicKeyboardView's LETTER_LEGEND_SP). */
    private fun plainLetterPx(density: Float): Float {
        val look = look()
        return LETTER_SP * look.legendPct / 100f * KeyboardSize.legendScale(look) * density
    }

    /**
     * A page's letters' and digits' sizes as drawn, px, each hint's size as a share of its letter's (with the letter),
     * and the screen's density.
     */
    private class Keys(val letters: List<Float>, val digits: List<Float>, val hintPerLetter: List<Pair<String, Float>>, val density: Float)

    private fun page(numberRow: Boolean): Keys {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        var result: Keys? = null
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = look().copy(numberRow = numberRow).shown(systemNight = true)
                // A space bar's label of more than one character: it is not a letter of the page.
                langLabel = "Lang"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, page.xml)))
                pauseLights()
            }
            idle()
            val letters = mutableListOf<Float>()
            val digits = mutableListOf<Float>()
            val hints = mutableListOf<Pair<String, Float>>()
            for (cell in descendants(keys).filterIsInstance<FrameLayout>()) {
                val texts = (0 until cell.childCount).map { cell.getChildAt(it) }.filterIsInstance<TextView>()
                val main = texts.firstOrNull { it.layoutParams.width == MATCH_PARENT } ?: continue
                val shown = main.text.toString()
                if (shown.length != 1) continue
                val size = main.textSize * main.scaleY
                if (shown[0].isDigit()) digits += size
                if (!shown[0].isLetter()) continue
                letters += size
                // The corner hint: a view as wide as its text.
                val hint = texts.firstOrNull { it !== main && it.layoutParams.width == WRAP_CONTENT && it.text.isNotBlank() } ?: continue
                hints += "$shown ${hint.text}" to hint.textSize * hint.scaleY / size
            }
            result = Keys(letters, digits, hints, keys.resources.displayMetrics.density)
        }
        idle()
        return result!!
    }

    private fun median(values: List<Float>): Float = values.sorted()[values.size / 2]

    override fun toString() = "$skinId ${if (skinId == REAL_USER) "own" else if (mechanical) "mechanical" else "flat"} ${page.id}"

    companion object {
        /** A plain key's letter, sp (DynamicKeyboardView's LETTER_LEGEND_SP). */
        private const val LETTER_SP = 20f

        /** The least a page's middle letter is, as a share of a plain key's (DynamicKeyboardView's NORMAL_LETTER_LEAST). */
        private const val LEAST = 0.85f

        /**
         * The least any letter is, as a share of a plain key's: [LEAST], the row that holds the page larger by its few
         * holding letters drawn up to 0.88 of it (LargeRows' HOLDER_SHARE) and the other rows up to 1.15 times it (its
         * ROW_CAP).
         */
        private const val LEAST_ANY = 0.74f

        /**
         * The largest a number row's digit is, per the page's largest letter, and the least that takes it to, dp
         * (DynamicKeyboardView's DIGIT_PER_LETTER and DIGIT_LEAST_DP).
         */
        private const val DIGIT_PER_LETTER = 1.35f
        private const val DIGIT_LEAST_DP = 15f

        /** The largest a hint is, as a share of its letter (DynamicKeyboardView's HINT_PER_LETTER). */
        private const val MAX_HINT = 0.6f

        /** The views' rounding of a size. */
        private const val SLACK = 0.005f

        /** Any letter page has at least this many letters. */
        private const val MIN_LETTERS = 20

        /** The number row's digits. */
        private const val DIGITS = 10

        /** A real user's look ([RoundMechanicalLook]), which is mechanical. */
        private const val REAL_USER = "real_user_look"

        /**
         * The only pages whose faces hold their letters under [LEAST] or [LEAST_ANY], each with its middle and least letter
         * as measured (less 0.005), as shares of a plain key's letter; none smaller than before (#853), most far larger
         * (New Year's mechanical Russian page was 0.11, Pearl rose's 0.16, Laser's 0.20). Why:
         * - a small round face under a hint: the hint, at least half its size and 3 dp off the letter so it never reads
         *   as the letter's accent, takes the top of the circle, and the letters with a breve or a tail (й, щ, ц, д; ק, ף)
         *   keep on the circle under it, where it narrows. A mechanical key's face is smaller still, and the number row
         *   makes every key shorter;
         * - a typewriter's round face inside its rim, with capitals and no hints: Й's breve and Щ's tail reach the
         *   circle's narrowing top and foot. Its rows keep one size, the measure its Large keys' letters grow from
         *   (LargeKeysSizeTest's SMALLER, #779);
         * - a real user's look in Hebrew: its rounded mechanical face under hints over the letters, and ק's and ף's tails.
         */
        private val UNDER: Map<String, Pair<Float, Float>> = mapOf(
            // A small round face under a hint.
            "laser mechanical ru" to (0.64f to 0.56f),
            "laser mechanical ru without number row" to (0.73f to 0.64f),
            "pearl_rose mechanical en without number row" to (0.84f to 0.72f),
            "pearl_rose mechanical ru" to (0.58f to 0.51f),
            "pearl_rose mechanical ru without number row" to (0.60f to 0.53f),
            "pearl_rose mechanical he without number row" to (0.84f to 0.72f),
            "watch_dial mechanical en without number row" to (0.84f to 0.72f),
            "watch_dial mechanical ru" to (0.58f to 0.51f),
            "watch_dial mechanical ru without number row" to (0.60f to 0.53f),
            "watch_dial mechanical he without number row" to (0.84f to 0.72f),
            "bubble_soap mechanical ru" to (0.76f to 0.67f),
            "alien_glyphs mechanical en" to (0.79f to 0.73f),
            "alien_glyphs mechanical ru" to (0.80f to 0.73f),
            "newyear_red_gold flat ru" to (0.81f to 0.69f),
            "newyear_red_gold mechanical en" to (0.84f to 0.72f),
            "newyear_red_gold mechanical ru" to (0.56f to 0.44f),
            "newyear_red_gold mechanical ru without number row" to (0.60f to 0.52f),
            "newyear_red_gold mechanical he" to (0.83f to 0.73f),
            "newyear_red_gold mechanical he without number row" to (0.78f to 0.69f),
            "newyear_silver_blue flat ru" to (0.81f to 0.69f),
            "newyear_silver_blue mechanical en" to (0.84f to 0.72f),
            "newyear_silver_blue mechanical ru" to (0.56f to 0.44f),
            "newyear_silver_blue mechanical ru without number row" to (0.60f to 0.52f),
            "newyear_silver_blue mechanical he" to (0.83f to 0.73f),
            "newyear_silver_blue mechanical he without number row" to (0.78f to 0.69f),
            "newyear_night flat ru" to (0.81f to 0.69f),
            "newyear_night mechanical en" to (0.84f to 0.72f),
            "newyear_night mechanical ru" to (0.56f to 0.44f),
            "newyear_night mechanical ru without number row" to (0.60f to 0.52f),
            "newyear_night mechanical he" to (0.83f to 0.73f),
            "newyear_night mechanical he without number row" to (0.78f to 0.69f),
            // A typewriter's round face with capitals.
            "steam_walnut flat ru" to (0.67f to 0.67f),
            "steam_walnut flat ru without number row" to (0.67f to 0.67f),
            "steam_walnut mechanical ru" to (0.67f to 0.67f),
            "steam_walnut mechanical ru without number row" to (0.67f to 0.67f),
            "steam_black_gold flat ru" to (0.66f to 0.66f),
            "steam_black_gold flat ru without number row" to (0.66f to 0.66f),
            "steam_black_gold mechanical ru" to (0.66f to 0.66f),
            "steam_black_gold mechanical ru without number row" to (0.66f to 0.66f),
            "steam_rose_copper flat ru" to (0.75f to 0.73f),
            "steam_rose_copper flat ru without number row" to (0.75f to 0.73f),
            "steam_rose_copper mechanical ru" to (0.75f to 0.73f),
            "steam_rose_copper mechanical ru without number row" to (0.75f to 0.73f),
            "sweet_mix flat ru" to (0.81f to 0.73f),
            "sweet_mix flat ru without number row" to (0.81f to 0.73f),
            "sweet_mix mechanical ru" to (0.81f to 0.73f),
            "sweet_mix mechanical ru without number row" to (0.81f to 0.73f),
            // A real user's look in Hebrew.
            "real_user_look own he" to (0.77f to 0.72f),
        )

        private val SKINS = listOf("none") + Skins.ALL.map { it.id }
        private val PAGES = listOf(LegendPage.EN, LegendPage.RU, LegendPage.HE)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} mechanical={1} {2}")
        fun cases(): List<Array<Any>> =
            SKINS.flatMap { s -> listOf(false, true).flatMap { m -> PAGES.map { arrayOf<Any>(s, m, it) } } } +
                PAGES.map { arrayOf<Any>(REAL_USER, true, it) }
    }
}
