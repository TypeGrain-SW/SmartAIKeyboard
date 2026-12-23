package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SpaceBarView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * Every page of keys a skin is seen on: the English, Russian and Hebrew letters, the digits and the symbols.
 * [letters] is the letters layout whose language the space bar names: the page's own, or on the digits and
 * symbols the one the keyboard was on before; Russian there, the longest name. The letters are seen on the Large
 * keys layout too ([large]: larger letters, lower on their keys), its small letters and, with Shift ([capital]:
 * one of the capitals then shown), its capitals, lower still: the English and Russian ones, and the Hebrew
 * letters, which have no capitals and no Shift.
 */
enum class LegendPage(
    val id: String,
    val xml: Int,
    val language: String? = null,
    val letters: Int = xml,
    val large: Boolean = false,
    val capital: String? = null,
    /** Whether the keys show their corner hints, as most people's do: the Large keys pages are seen both ways (#669). */
    val hints: Boolean = false,
) {
    EN("en", R.xml.layout_en_qwerty, "en"),
    RU("ru", R.xml.layout_ru_jcuken, "ru"),
    HE("he", R.xml.layout_he_hebrew, "he"),
    DIGITS("digits", R.xml.digits, letters = R.xml.layout_ru_jcuken),
    SYMBOLS("symbols", R.xml.symbols, letters = R.xml.layout_ru_jcuken),
    LARGE("large", R.xml.layout_en_qwerty, "en", large = true),
    LARGE_SHIFT("large_shift", R.xml.layout_en_qwerty, "en", large = true, capital = "Q"),
    RU_LARGE("ru_large", R.xml.layout_ru_jcuken, "ru", large = true),
    RU_LARGE_SHIFT("ru_large_shift", R.xml.layout_ru_jcuken, "ru", large = true, capital = "Й"),
    HE_LARGE("he_large", R.xml.layout_he_hebrew, "he", large = true),
    LARGE_HINTS("large_hints", R.xml.layout_en_qwerty, "en", large = true, hints = true),
    LARGE_SHIFT_HINTS("large_shift_hints", R.xml.layout_en_qwerty, "en", large = true, capital = "Q", hints = true),
    RU_LARGE_HINTS("ru_large_hints", R.xml.layout_ru_jcuken, "ru", large = true, hints = true),
    RU_LARGE_SHIFT_HINTS("ru_large_shift_hints", R.xml.layout_ru_jcuken, "ru", large = true, capital = "Й", hints = true),
    HE_LARGE_HINTS("he_large_hints", R.xml.layout_he_hebrew, "he", large = true, hints = true),
    ;

    /** Whether the page is shown with Shift on. */
    val shift: Boolean get() = capital != null
}

/**
 * Every key legend of every skin keeps 4.5:1 on every page (#598; the pages of [KNOWN_LOW] wait for their issue),
 * measured on the keyboard as it is drawn:
 * the gloss, facets, rainbow film, textures and marks under the legend, and its glow or shadow, all count.
 * The page is built as the skin screenshots build it ([SkinsScreenshotTest], [SkinPagesScreenshotTest]), its
 * space bar naming the language as the keyboard service does ("Русский", not "En"): a long name reaches further
 * across the key than a short one, and it must be measured.
 *
 * A legend's strokes are found by drawing its view twice, its text black and then white with no glow: what
 * changes is the text, and how much it changes is how much of a pixel the text covers. Its legend color is the
 * drawn color inside the strokes. The ground a reader sees the letter against is the keyboard as drawn, in a
 * band [RING_DP] wide round the letter, the text's own edge pixels left out; every pixel of it is judged as
 * drawn, glows and all. What a glow does decides where the letter ends:
 * - A halo (a neon skin's light round its letters) brings the pixels it lies on, within its glow's radius of the
 *   strokes, nearer the legend's color: it is the letter's own light, part of the letter, and the band starts
 *   outside it.
 * - A shadow sets the letter off: it is ground, judged as drawn.
 * - A typewriter skin's outline round its letters ([com.github.dm17ryk.smartaikeyboard.ui.OutlinedLegendView])
 *   keeps its own color in both drawings of the text, so it is ground: what the letters are read against
 *   where they reach onto the rim.
 *
 * A legend passes when all but the [SPARE] share of that band keeps 4.5:1 with it: a stray pixel of a sparkle
 * may come that close, a gloss or a facet under the strokes may not. A legend that cannot be measured fails.
 * Only the space bar's swipe arrows are left out: they are its hints. So are the keys' corner hints on the pages
 * that show them (#669): those pages measure the labels with the hints round them.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinLegendContrastTest(private val skinId: String, private val page: LegendPage) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun legendsReadOnTheirKeys() {
        applyScreen(Device.PHONE, Look.DARK)
        page.language?.let { RuntimeEnvironment.setQualifiers("+${if (it == "he") "iw" else it}") }
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val language = languageName(activity)
            build(activity, keys, language)
            idle()
            val density = activity.resources.displayMetrics.density
            val legends = descendants(keys).filterIsInstance<TextView>().filter { isLegend(it) }.toList()
            assertTrue("$skinId ${page.id}: no legends found", legends.size >= MIN_LEGENDS)
            // With Shift the capitals are shown (a skin with capital legends shows them anyway).
            page.capital?.let { c -> assertTrue("$skinId ${page.id}: no capital $c shown", legends.any { it.text.toString() == c }) }
            val seen = Drawn(drawn(keys), withoutGlows(legends) { drawn(keys) })
            val all = legends.map { tv ->
                measure(tv, keys, seen, density)
                    ?: throw AssertionError("$skinId ${page.id}: the legend '${tv.text}' could not be measured: no strokes, or no ground round them")
            }
            assertTrue("$skinId ${page.id}: the space bar's '$language' was not measured", all.any { it.label == language })
            val low = all.filter { it.contrast < ThemeColors.MIN_CONTRAST }
            KNOWN_LOW[skinId to page]?.let { known ->
                // A known page keeps its known labels no lower than its floor, and no other label under 4.5:1, until
                // its issue is fixed; once it passes, it comes off the list.
                val worse = low.filter { m -> m.label !in known.labels || m.contrast < known.floor }
                assertTrue("$skinId ${page.id}: legends lower than KNOWN_LOW allows (${known.issue}): ${worse.joinToString()}", worse.isEmpty())
                assertTrue("$skinId ${page.id} reads at 4.5:1 now: take it off KNOWN_LOW (${known.issue})", low.isNotEmpty())
                return@use
            }
            assertTrue("$skinId ${page.id}: legends under 4.5:1: ${low.joinToString()}", low.isEmpty())
        }
        idle()
    }

    /** The language name the keyboard service puts on the space bar for the page's [LegendPage.letters]. */
    private fun languageName(context: Context): String {
        val spec = KeyboardLoader.load(context, page.letters)
        return spec.name.ifBlank { spec.label.ifBlank { ".." } }
    }

    private fun build(activity: Activity, keys: LinearLayout, language: String) {
        DynamicKeyboardView(activity) { }.apply {
            val look = KeyboardStyle(entrance = false, showHints = page.hints, lighting = LightingStyle(reflections = false)).withSkin(skin)
            style = (if (page.large) look.withLargeKeys() else look).shown(systemNight = true)
            langLabel = language
            if (page.language == null) {
                // As the keyboard service sets these pages up.
                bottomModeLabel = "ABC"
                bottomModeToggle = SpecialKey.MODE_ALPHA
                leftEdgeLabel = if (page == LegendPage.DIGITS) "{&=" else "123"
                leftEdgeToggle = if (page == LegendPage.DIGITS) SpecialKey.MODE_SYM else SpecialKey.MODE_NUM
                symbolPage = true
            }
            val spec = KeyboardLoader.load(activity, page.xml)
            buildInto(keys, when {
                page == LegendPage.DIGITS -> CurrencyKey.applyTo(spec, "$")
                // As the keyboard service builds the letters: the Large keys layout when it is on.
                page.large -> letterPage(spec)
                else -> spec
            })
            if (page.shift) setAutoShift(true)
            pauseLights()
        }
    }

    /**
     * A key's legend: shown text, not the space bar's swipe arrows (its hints, in the hint color), nor a label
     * drawn clear: a New Year skin's picture takes a page key's place and its label is the picture's badge, drawn
     * over the keys (#535, NewYearOverlay), not by the view.
     */
    private fun isLegend(tv: TextView): Boolean =
        tv.isShown && tv.width > 0 && tv.height > 0 && tv.text.isNotBlank() && Color.alpha(tv.currentTextColor) > 0 &&
            !(tv.parent is SpaceBarView && tv.text.toString() in SWIPE_ARROWS) && !isCornerHint(tv)

    /**
     * A key's corner hint, on a page with hints ([LegendPage.hints], #669): not measured, as no page measured hints
     * before; it is what the page's labels are read against where they come near it, a gem's plate under it too.
     * The hint is the view beside its key's label, which fills the key.
     */
    private fun isCornerHint(tv: TextView): Boolean {
        val cell = tv.parent as? FrameLayout ?: return false
        if (cell is SpaceBarView || tv.layoutParams.width == MATCH_PARENT) return false
        return (0 until cell.childCount).map { cell.getChildAt(it) }.any { it !== tv && it is TextView && it.layoutParams.width == MATCH_PARENT }
    }

    /** One legend's contrast: [contrast] with all but the [SPARE] share of the ground round its strokes. */
    private data class Measured(val label: String, val contrast: Double, val worst: Double) {
        override fun toString() = String.format(Locale.ROOT, "'%s' %.2f (lowest pixel %.2f)", label, contrast, worst)
    }

    /** The page as drawn, and drawn again with no legend's glow. */
    private class Drawn(val shown: Bitmap, val bare: Bitmap)

    private fun measure(tv: TextView, root: View, page: Drawn, density: Float): Measured? {
        val place = placed(tv, root)
        val bounds = RectF(0f, 0f, tv.width.toFloat(), tv.height.toFloat()).also { place.mapRect(it) }
        val dx = max(0, floor(bounds.left).toInt() - 1)
        val dy = max(0, floor(bounds.top).toInt() - 1)
        val w = minOf(page.shown.width, ceil(bounds.right).toInt() + 1) - dx
        val h = minOf(page.shown.height, ceil(bounds.bottom).toInt() + 1) - dy
        if (w <= 0 || h <= 0) return null
        val cover = coverage(tv, place, dx, dy, w, h)
        fun pixel(b: Bitmap, i: Int) = b.getPixel(i % w + dx, i / w + dy) or OPAQUE
        // The strokes: what the text covers at least half of; a hairline that covers no pixel half, its most.
        val most = cover.maxOrNull() ?: 0f
        if (most < 2 * NONE) return null
        val stroke = minOf(HALF, most / 2)
        // The legend's color: as drawn inside its strokes, where the text covers the pixel whole.
        val inside = (0 until w * h).filter { cover[it] >= FULL }.map { pixel(page.shown, it) }
        val legend = if (inside.size >= MIN_INSIDE) inside.sortedBy { ThemeColors.luminance(it) }[inside.size / 2] else tv.currentTextColor or OPAQUE
        // A halo is the legend's own light, part of the letter as it is read: a pixel its glow brings nearer the
        // legend's color than the key is, within the glow's reach of the strokes (a key's own sparkle, drawn anew
        // each time, is not). A shadow, which sets the letter off, is ground.
        val strokes = BooleanArray(w * h) { cover[it] >= stroke }
        val glowReach = if (tv.shadowRadius > 0f) ceil(tv.shadowRadius + abs(tv.shadowDy) + density).toInt() else 0
        val lit = dilate(strokes, w, h, glowReach)
        val glyph = BooleanArray(w * h) { i ->
            strokes[i] || lit[i] && cover[i] <= NONE && halo(legend, pixel(page.shown, i), pixel(page.bare, i))
        }
        // The ground round the letter: pixels the text does not touch, up to RING_DP from it, as drawn.
        val near = dilate(glyph, w, h, max(1, ceil(RING_DP * density).toInt()))
        val ground = (0 until w * h).filter { near[it] && !glyph[it] && cover[it] <= NONE }
        if (ground.isEmpty()) return null
        val ratios = ground.map { i -> ThemeColors.contrast(legend, pixel(page.shown, i)) }.sorted()
        return Measured(tv.text.toString(), ratios[(ratios.size * SPARE).toInt()], ratios.first())
    }

    /** The pixels of a [w] x [h] [mask] and those up to [reach] px from them (a square round each). */
    private fun dilate(mask: BooleanArray, w: Int, h: Int, reach: Int): BooleanArray {
        if (reach <= 0) return mask.copyOf()
        val out = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            if (!mask[y * w + x]) continue
            for (yy in max(0, y - reach)..minOf(h - 1, y + reach)) for (xx in max(0, x - reach)..minOf(w - 1, x + reach)) out[yy * w + xx] = true
        }
        return out
    }

    /**
     * Whether a pixel drawn [shown] with the legends' glows and [bare] without them is a halo round a legend
     * [legend] in color: the glow changes it visibly ([HALO]), and brings it nearer the legend. A fainter tail of
     * the glow is ground, judged as drawn.
     */
    private fun halo(legend: Int, shown: Int, bare: Int): Boolean {
        val change = max(abs((shown shr 16 and 0xFF) - (bare shr 16 and 0xFF)), max(abs((shown shr 8 and 0xFF) - (bare shr 8 and 0xFF)), abs((shown and 0xFF) - (bare and 0xFF))))
        return change > HALO * 255 && ThemeColors.contrast(legend, shown) < ThemeColors.contrast(legend, bare)
    }

    /** Runs [draw] with the glow of every one of [legends] off, then puts them back. */
    private fun <T> withoutGlows(legends: List<TextView>, draw: () -> T): T {
        val glows = legends.map { floatArrayOf(it.shadowRadius, it.shadowDx, it.shadowDy) to it.shadowColor }
        legends.forEach { it.setShadowLayer(0f, 0f, 0f, 0) }
        try {
            return draw()
        } finally {
            legends.zip(glows).forEach { (tv, g) -> tv.setShadowLayer(g.first[0], g.first[1], g.first[2], g.second) }
        }
    }

    /**
     * How [tv] is laid on the page [root] draws: its parent's place, its own place in the parent, and its
     * matrix (a legend fitted to its key is scaled, and it moves with the key's face).
     */
    private fun placed(tv: TextView, root: View): Matrix {
        val parent = tv.parent as View
        val at = IntArray(2).also { parent.getLocationInWindow(it) }
        val origin = IntArray(2).also { root.getLocationInWindow(it) }
        return Matrix(tv.matrix).apply {
            postTranslate((at[0] - origin[0] + tv.left - parent.scrollX).toFloat(), (at[1] - origin[1] + tv.top - parent.scrollY).toFloat())
        }
    }

    /**
     * How much of each pixel of the page's [w] x [h] part at [left], [top] the text of [tv] covers (0..1): the
     * view drawn there as the page lays it ([place]), its text black and then white, without its glow.
     */
    private fun coverage(tv: TextView, place: Matrix, left: Int, top: Int, w: Int, h: Int): FloatArray {
        val color = tv.textColors
        val radius = tv.shadowRadius
        val sdx = tv.shadowDx
        val sdy = tv.shadowDy
        val shadow = tv.shadowColor
        fun draw(text: Int): Bitmap {
            tv.setTextColor(text)
            return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                // On an opaque ground, so a pixel the text covers in part is a mix of the two, not the text's
                // color at a lower alpha.
                canvas.drawColor(GREY)
                canvas.translate(-left.toFloat(), -top.toFloat())
                canvas.concat(place)
                // As its parent draws it: scrolled, as a one-line label (the space bar's language name) may be.
                canvas.translate(-tv.scrollX.toFloat(), -tv.scrollY.toFloat())
                tv.draw(canvas)
            }
        }
        tv.setShadowLayer(0f, 0f, 0f, 0)
        val dark = draw(BLACK)
        val light = draw(WHITE)
        tv.setTextColor(color)
        tv.setShadowLayer(radius, sdx, sdy, shadow)
        return FloatArray(w * h) { i ->
            val a = dark.getPixel(i % w, i / w)
            val b = light.getPixel(i % w, i / w)
            val d = max(abs((b shr 16 and 0xFF) - (a shr 16 and 0xFF)), max(abs((b shr 8 and 0xFF) - (a shr 8 and 0xFF)), abs((b and 0xFF) - (a and 0xFF))))
            d / 255f
        }
    }

    private fun drawn(view: View): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    /** No other test may draw with the font put on the phone here. */
    @After
    fun forgetFont() = LegendTypefaces.forget()

    /** The skin's downloadable font, where a download would have put it, when the test resources have a copy. */
    private fun putFontOnPhone(context: Context) {
        val font = skin.font.font
        if (!font.downloadable) return
        val copy = javaClass.classLoader?.getResourceAsStream("skin_fonts/${font.name.lowercase(Locale.ROOT)}.ttf") ?: return
        val target: File = LegendTypefaces.file(context, font, font.nearest(skin.font.weight))
        target.parentFile?.mkdirs()
        copy.use { input -> target.outputStream().use { input.copyTo(it) } }
        LegendTypefaces.forget()
    }

    companion object {
        /** How far round a legend's strokes its ground is read: a hair's width, where the eye tells them apart. */
        const val RING_DP = 1f

        /** The share of the ground round a legend that may come under 4.5:1: a stray pixel of a mark. */
        const val SPARE = 0.02

        /** A pixel the text covers whole, half or not at all (anti-aliasing passes under a few levels). */
        private const val FULL = 0.98f
        private const val HALF = 0.5f
        private const val NONE = 0.02f

        /** How much a glow changes a pixel (a share of full scale) for it to be part of the letter's halo. */
        private const val HALO = 0.1f

        /** Fewer pixels inside the strokes than this: a hairline, judged in its own text color. */
        private const val MIN_INSIDE = 3

        /** Any page has at least this many keys with a legend. */
        private const val MIN_LEGENDS = 20

        /** The issue that fixes the gem skins' pages of [KNOWN_LOW]. */
        private const val KNOWN_LOW_ISSUE = "#663"

        /** The issue that fixes the neon skins' Large keys pages with hints in [KNOWN_LOW]. */
        private const val HINT_GLOW_ISSUE = "#728"

        /** The issue that fixes Clear diamond's Hebrew Large keys pages in [KNOWN_LOW]. */
        private const val DIAMOND_HE_ISSUE = "#739"

        /** A known page's labels under 4.5:1, the lowest contrast any of them may come to ([floor]), and the [issue] that fixes them. */
        private class Known(val floor: Double, vararg labels: String, val issue: String = KNOWN_LOW_ISSUE) {
            val labels: Set<String> = labels.toSet()
        }

        /** Every letter of the English page, and its 123 key: all low on a gem's Large keys. */
        private val ALL_EN = (('A'..'Z').map { it.toString() } + "123").toTypedArray()

        /** The Russian Large keys labels low on a gem. */
        private val GEM_RU = arrayOf("Ц", "Н", "Ш", "Щ", "Ы", "В", "А", "Д", "Ж", "С", "М", "И", "Ю", "123")

        /** The Hebrew Large keys labels low on a gem. */
        private val GEM_HE = arrayOf("ק", "ן", "ע", "ך", "ץ", "123")

        /** The Hebrew Large keys labels low on a gem with hints on. */
        private val GEM_HE_HINTS = arrayOf("ק", "ן", "ך", "ץ", "123")

        /**
         * Pages known to have legends under 4.5:1, each with its low labels, the lowest contrast they may come to (a
         * little under the lowest measured) and the issue that fixes them. The gem skins of #611 (on master before
         * this test, [KNOWN_LOW_ISSUE]): wide letters and long labels reach past the stone's table onto its lit
         * facets, and with hints on, the top row's letters touch the hint's plate. Clear diamond's Hebrew Large
         * keys ([DIAMOND_HE_ISSUE], pages measured first by #669): the tails of ק, ן and ץ reach its lit facets.
         * Laser and Alien membrane with hints on ([HINT_GLOW_ISSUE]): a few letters lie in a hint's light. A label
         * not listed under 4.5:1, or a listed one under the floor, fails the test; so does a listed page that
         * passes, so the list never keeps a page that is fixed.
         */
        private val KNOWN_LOW: Map<Pair<String, LegendPage>, Known> = mapOf(
            ("crystal_rose" to LegendPage.RU) to Known(1.78, "Ш", "Щ", "Ж", "Ю"),
            ("crystal_rose" to LegendPage.DIGITS) to Known(3.90, "{&="),
            ("crystal_rose" to LegendPage.SYMBOLS) to Known(1.89, "123", "™"),
            ("crystal_rose" to LegendPage.LARGE) to Known(1.09, *ALL_EN),
            ("crystal_rose" to LegendPage.LARGE_SHIFT) to Known(1.09, *ALL_EN),
            ("crystal_rose" to LegendPage.RU_LARGE) to Known(1.53, *GEM_RU),
            ("crystal_rose" to LegendPage.RU_LARGE_SHIFT) to Known(1.53, *GEM_RU),
            ("crystal_rose" to LegendPage.HE_LARGE) to Known(1.95, *GEM_HE),
            ("crystal_rose" to LegendPage.LARGE_HINTS) to Known(1.30, *ALL_EN),
            ("crystal_rose" to LegendPage.LARGE_SHIFT_HINTS) to Known(1.30, *ALL_EN),
            ("crystal_rose" to LegendPage.RU_LARGE_HINTS) to Known(1.55, *GEM_RU),
            ("crystal_rose" to LegendPage.RU_LARGE_SHIFT_HINTS) to Known(1.55, *GEM_RU),
            ("crystal_rose" to LegendPage.HE_LARGE_HINTS) to Known(2.00, *GEM_HE_HINTS),
            ("crystal_gold" to LegendPage.RU) to Known(1.62, "Ш", "Щ", "Ж", "Ю"),
            ("crystal_gold" to LegendPage.DIGITS) to Known(3.57, "{&="),
            ("crystal_gold" to LegendPage.SYMBOLS) to Known(1.86, "123", "™"),
            ("crystal_gold" to LegendPage.LARGE) to Known(1.22, *ALL_EN),
            ("crystal_gold" to LegendPage.LARGE_SHIFT) to Known(1.22, *ALL_EN),
            ("crystal_gold" to LegendPage.RU_LARGE) to Known(1.45, *GEM_RU),
            ("crystal_gold" to LegendPage.RU_LARGE_SHIFT) to Known(1.45, *GEM_RU),
            ("crystal_gold" to LegendPage.HE_LARGE) to Known(1.73, *GEM_HE),
            ("crystal_gold" to LegendPage.LARGE_HINTS) to Known(1.29, *ALL_EN),
            ("crystal_gold" to LegendPage.LARGE_SHIFT_HINTS) to Known(1.29, *ALL_EN),
            ("crystal_gold" to LegendPage.RU_LARGE_HINTS) to Known(1.47, *GEM_RU),
            ("crystal_gold" to LegendPage.RU_LARGE_SHIFT_HINTS) to Known(1.47, *GEM_RU),
            ("crystal_gold" to LegendPage.HE_LARGE_HINTS) to Known(1.87, *GEM_HE_HINTS),
            ("crystal_silver" to LegendPage.RU) to Known(1.75, "Ш", "Щ", "Ж", "Ю"),
            ("crystal_silver" to LegendPage.DIGITS) to Known(3.80, "{&="),
            ("crystal_silver" to LegendPage.SYMBOLS) to Known(2.10, "123", "™"),
            ("crystal_silver" to LegendPage.LARGE) to Known(1.11, *ALL_EN),
            ("crystal_silver" to LegendPage.LARGE_SHIFT) to Known(1.11, *ALL_EN),
            ("crystal_silver" to LegendPage.RU_LARGE) to Known(1.53, *GEM_RU),
            ("crystal_silver" to LegendPage.RU_LARGE_SHIFT) to Known(1.53, *GEM_RU),
            ("crystal_silver" to LegendPage.HE_LARGE) to Known(1.82, *GEM_HE),
            ("crystal_silver" to LegendPage.LARGE_HINTS) to Known(1.46, *ALL_EN),
            ("crystal_silver" to LegendPage.LARGE_SHIFT_HINTS) to Known(1.46, *ALL_EN),
            ("crystal_silver" to LegendPage.RU_LARGE_HINTS) to Known(1.55, *GEM_RU),
            ("crystal_silver" to LegendPage.RU_LARGE_SHIFT_HINTS) to Known(1.55, *GEM_RU),
            ("crystal_silver" to LegendPage.HE_LARGE_HINTS) to Known(1.95, *GEM_HE_HINTS),
            ("diamond_platinum" to LegendPage.LARGE) to Known(2.17, "Q", "J"),
            ("diamond_platinum" to LegendPage.LARGE_SHIFT) to Known(2.17, "Q", "J"),
            ("diamond_platinum" to LegendPage.LARGE_HINTS) to Known(3.40, "J"),
            ("diamond_platinum" to LegendPage.LARGE_SHIFT_HINTS) to Known(3.40, "J"),
            ("diamond_platinum" to LegendPage.HE_LARGE) to Known(3.35, "ק", "ן", "ץ", issue = DIAMOND_HE_ISSUE),
            ("diamond_platinum" to LegendPage.HE_LARGE_HINTS) to Known(3.22, "ק", "ן", "ץ", issue = DIAMOND_HE_ISSUE),
            ("laser" to LegendPage.LARGE_HINTS) to Known(1.21, "d", issue = HINT_GLOW_ISSUE),
            ("laser" to LegendPage.HE_LARGE_HINTS) to Known(1.21, "ר", "־", issue = HINT_GLOW_ISSUE),
            ("alien_membrane" to LegendPage.HE_LARGE_HINTS) to Known(2.03, "׳", issue = HINT_GLOW_ISSUE),
        )

        private val SWIPE_ARROWS = setOf("‹", "›")
        private const val BLACK = 0xFF000000.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GREY = 0xFF808080.toInt()
        private const val OPAQUE = 0xFF000000.toInt()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { s -> LegendPage.entries.map { arrayOf<Any>(s.id, it) } }
    }
}
