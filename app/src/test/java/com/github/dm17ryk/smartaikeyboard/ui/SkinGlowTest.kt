package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinKeyOptions
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Glowing spectrum letters under every skin (#623), measured on the letter and digit keys as the keyboard draws them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinGlowTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false, showHints = false)
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val density get() = context.resources.displayMetrics.density

    @Test
    fun `letters, digits and corner symbols take the spectrum under every skin, and read in the glow`() {
        val bad = mutableListOf<String>()
        val report = StringBuilder()
        for (skin in Skins.ALL) {
            val worn = plain.withSkin(skin).copy(showHints = true)
            val own = measure(worn)
            var lowest = Double.MAX_VALUE
            var lowestHint = Double.MAX_VALUE
            val hues = mutableListOf<Int>()
            measure(worn.copy(glowLegends = true)).forEachIndexed { i, key ->
                val what = "${skin.id} ${key.label.text}"
                lowest = minOf(lowest, key.lit.contrast)
                if (i < DIGITS) hues += key.label.currentTextColor
                // 4.5:1, or nearly what the skin's own letter has on this very key where that is about as little.
                val least = minOf(ThemeColors.MIN_CONTRAST, own[i].lit.contrast * OWN_SHARE)
                if (key.lit.contrast < least) bad += "$what: %.2f, its own colour %.2f".format(key.lit.contrast, own[i].lit.contrast)
                // Never a dark halo: light of the hue round light letters, a light tint or nothing round dark ones.
                val shadow = key.label.shadowColor == skin.effects.legendGlow?.color
                val dark = ThemeColors.luminance(key.label.currentTextColor) < key.face
                val leastLight = if (dark) MIN_LIGHT else MIN_GLOW
                if (!shadow && key.lit.light < leastLight) bad += "$what: a dark halo, %.2f of its face".format(key.lit.light)
                // Its corner symbol reads too, or as well as the skin's own does there.
                val hint = key.hint ?: return@forEachIndexed Unit.also { if (own[i].hint != null) bad += "$what: its corner symbol does not show" }
                lowestHint = minOf(lowestHint, hint)
                val ownHint = own[i].hint ?: ThemeColors.MIN_CONTRAST
                if (hint < minOf(ThemeColors.MIN_CONTRAST, ownHint) * HINT_SHARE) bad += "$what: its corner symbol %.2f, the skin's own %.2f".format(hint, ownHint)
            }
            // From warm to violet across the row, not the skin's one colour.
            val spread = hues.zipWithNext { x, y -> SkinKeyOptions.distance(x, y) }.sum()
            val least = if (skin.id in PALE) PALE_SPREAD else SPREAD
            if (hues.size != DIGITS || spread < least) bad += "${skin.id}: no spectrum, dE $spread over ${hues.size} digits"
            report.append("${skin.id} lowest %.2f symbols %.2f spread %.0f\n".format(lowest, lowestHint.takeIf { it < 99 } ?: 0.0, spread))
        }
        println(report)
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `each letter glows in its own hue on a dark skin`() {
        for (id in listOf("space_mission", "watch_dial", "smoked_amber", "newyear_night", "crystal_rose", "blueprint")) {
            for (label in labels(plain.withSkin(Skins.byId(id)!!).copy(glowLegends = true))) {
                assertTrue("$id ${label.text}: a glow", label.shadowRadius >= SkinKeyOptions.SPECTRUM_GLOW_DP * density - 0.5f && Color.alpha(label.shadowColor) > 0x80)
                val letter = hue(label.currentTextColor)
                val glow = hue(label.shadowColor)
                val apart = abs(letter - glow).let { minOf(it, 360f - it) }
                assertTrue("$id ${label.text}: hue $glow round a letter of $letter", apart < SAME_HUE)
            }
        }
    }

    @Test
    fun `a skin's dark shadow never becomes a wide halo`() {
        // Alien crystal's white letters need theirs on the light facets: it stays as it is, not widened.
        val shadow = Skins.byId("alien_crystal")!!.effects.legendGlow!!
        for (label in labels(plain.withSkin(Skins.byId("alien_crystal")!!).copy(glowLegends = true))) {
            assertEquals(shadow.color, label.shadowColor)
            assertEquals(shadow.radiusDp * density, label.shadowRadius, 0.01f)
        }
        for (id in listOf("smoked_amber", "blueprint")) {
            val skin = Skins.byId(id)!!
            val face = ThemeColors.luminance(skin.theme.letter.top)
            for (label in labels(plain.withSkin(skin).copy(glowLegends = true))) {
                assertTrue("$id ${label.text}", ThemeColors.luminance(label.shadowColor) >= face)
            }
        }
    }

    @Test
    fun `only the letters and digits take the spectrum, and only with the switch on`() {
        for (id in listOf("space_mission", "newyear_red_gold", "sweet_mix")) {
            val worn = plain.withSkin(Skins.byId(id)!!).copy(showHints = true)
            fun others(style: KeyboardStyle) = all(style).filterNot { it.text.length == 1 && it.text[0].isLetterOrDigit() }
                .filter { it is Button || it.text.toString() in setOf(",", ".", "En") }.map { "${it.text} ${it.currentTextColor} ${it.shadowColor}" }
            assertTrue("$id: page keys and punctuation to compare", others(worn).size >= 3)
            assertEquals("$id: they keep the skin's colours", others(worn), others(worn.copy(glowLegends = true)))
            for (label in labels(worn)) {
                val theme = worn.theme
                val colors = theme.letters + theme.letter + theme.roles.values
                assertTrue("$id ${label.text}: the skin's colour with the switch off", colors.any { it.legend == label.currentTextColor })
            }
        }
    }

    @Test
    fun `the glow goes out with a backlight turned down, and the letter styles glow too`() {
        val worn = plain.withSkin(Skins.byId("space_mission")!!).copy(glowLegends = true)
        val dark = labels(worn.copy(lighting = worn.lighting.copy(backlightPct = 0)))
        assertTrue(dark.all { Color.alpha(it.shadowColor) == 0 })
        val block = labels(worn.copy(letterStyle = LetterStyle.BLOCK))
        assertTrue(block.all { it is StyledLegendView && Color.alpha(it.shadowColor) > 0 })
        assertEquals(labels(worn).map { it.currentTextColor }, block.map { it.currentTextColor })
    }

    private fun hue(color: Int): Float = FloatArray(3).also { Color.colorToHSV(color or 0xFF000000.toInt(), it) }[0]

    /**
     * A letter or digit key as the keyboard draws it, on the skin's own deck (a see-through cap shows it): the ground
     * round its [label]'s strokes, its bare [face]'s luminance, its corner symbol's contrast ([hint]; null for none).
     */
    private class Key(val label: TextView, val lit: Ring, val face: Double, val hint: Double?)

    private fun measure(style: KeyboardStyle): List<Key> {
        val labels = labels(style)
        val board = activity.findViewById<ViewGroup>(android.R.id.content).let { (it.getChildAt(0) as ViewGroup).getChildAt(0) }
        val hints = labels.map { l -> (l.parent as ViewGroup).let { cell -> (0 until cell.childCount).map(cell::getChildAt).firstOrNull { it is TextView && it !== l } } as TextView? }
        fun draw(letters: Boolean, symbols: Boolean): Bitmap {
            labels.forEach { it.alpha = if (letters) 1f else 0f }
            hints.forEach { it?.alpha = if (symbols) 1f else 0f }
            return Bitmap.createBitmap(board.width, board.height, Bitmap.Config.ARGB_8888).also { board.draw(Canvas(it)) }
        }
        val bare = draw(letters = false, symbols = false)
        val lit = draw(letters = true, symbols = false)
        val whole = draw(letters = true, symbols = true)
        val glows = labels.map { listOf(it.shadowRadius, it.shadowDy, it.shadowColor) }
        labels.forEach { it.setShadowLayer(0f, 0f, 0f, 0) }
        val off = draw(letters = true, symbols = false)
        labels.forEachIndexed { i, l -> l.setShadowLayer(glows[i][0] as Float, 0f, glows[i][1] as Float, glows[i][2] as Int) }
        draw(letters = true, symbols = true)
        val at = IntArray(2).also(board::getLocationInWindow)
        return labels.mapIndexed { i, label ->
            val cell = label.parent as View
            val on = IntArray(2).also(cell::getLocationInWindow)
            fun cut(b: Bitmap) = Bitmap.createBitmap(b, on[0] - at[0], on[1] - at[1], cell.width, cell.height)
            val ground = cut(bare)
            val face = ThemeColors.luminance(ground.getPixel(ground.width / 2, ground.height / 2))
            val hint = hints[i]?.takeIf { it.text.isNotBlank() }?.let { ring(cut(lit), cut(whole), cut(whole))?.contrast }
            Key(label, checkNotNull(ring(ground, cut(off), cut(lit))) { "${label.text} does not show" }, face, hint)
        }
    }

    /** The labels of the letter and digit keys of the English letters drawn in [style]. */
    private fun labels(style: KeyboardStyle): List<TextView> =
        all(style).filter { it !is Button && it.text.length == 1 && it.text[0].isLetterOrDigit() }

    /** Every text on the English letters drawn in [style]. */
    private fun all(style: KeyboardStyle): List<TextView> {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return descendants(container).filterIsInstance<TextView>().toList()
    }

    /**
     * Round the letter of [plain] (drawn with no glow over [bare]), within [NEAR_DP] of its strokes, in [shown]:
     * see [Ring]. Null when it does not show.
     */
    private fun ring(bare: Bitmap, plain: Bitmap, shown: Bitmap): Ring? {
        val w = bare.width; val h = bare.height
        // Two draws of one soft glow may differ by a rounding: that is no stroke.
        val diff = IntArray(w * h) { diff(bare.getPixel(it % w, it / w), plain.getPixel(it % w, it / w)).let { d -> if (d <= ROUNDING) 0 else d } }
        val most = diff.max()
        if (most == 0) return null
        val near = (NEAR_DP * density).roundToInt()
        val ink = DoubleArray(3); var inks = 0
        val lit = DoubleArray(3); val face = DoubleArray(3); var n = 0
        for (y in 0 until h) for (x in 0 until w) {
            val d = diff[y * w + x]
            if (d * 10 >= most * 9) { add(ink, shown.getPixel(x, y)); inks++; continue }
            if (d != 0 || !close(diff, w, h, x, y, near)) continue
            add(lit, shown.getPixel(x, y)); add(face, bare.getPixel(x, y)); n++
        }
        if (inks == 0 || n == 0) error("nothing to compare: most $most inks $inks n $n of $w x $h")
        val i = mean(ink, inks); val l = mean(lit, n); val f = mean(face, n)
        return Ring(ThemeColors.contrast(i, l), (ThemeColors.luminance(l) + 0.05) / (ThemeColors.luminance(f) + 0.05), SkinKeyOptions.distance(l, f))
    }

    /**
     * The ground right round a letter: the letter's [contrast] to it, how [light] it is against the bare face
     * (a contrast ratio, under 1 when darker) and its colour [distance] (CIE76 dE) from it.
     */
    private class Ring(val contrast: Double, val light: Double, val distance: Double)

    private fun add(sum: DoubleArray, c: Int) { sum[0] += Color.red(c).toDouble(); sum[1] += Color.green(c).toDouble(); sum[2] += Color.blue(c).toDouble() }
    private fun mean(sum: DoubleArray, n: Int) = Color.rgb((sum[0] / n).roundToInt(), (sum[1] / n).roundToInt(), (sum[2] / n).roundToInt())
    private fun diff(a: Int, b: Int) = max(max(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b))), abs(Color.blue(a) - Color.blue(b)))

    private fun close(diff: IntArray, w: Int, h: Int, x: Int, y: Int, near: Int): Boolean {
        for (yy in max(0, y - near)..min(h - 1, y + near)) for (xx in max(0, x - near)..min(w - 1, x + near)) {
            if (diff[yy * w + xx] != 0) return true
        }
        return false
    }

    private companion object {
        /** How far round a letter's strokes the ground it reads against is measured. */
        const val NEAR_DP = 1f
        const val ROUNDING = 3
        const val DIGITS = 10
        /** Skins whose mid-tone faces leave nearly white letters: the hue shows mostly in the glow. */
        val PALE = setOf("sweet_candy", "teal_jelly")
        /**
         * The share of its own contrast a letter keeps where the skin gives it about 4.5:1 or less: white on Candy pink
         * or on Alien crystal's light facets, ink on Red brick's dark patches.
         */
        const val OWN_SHARE = 0.84
        /** How much darker than its face a light tint may draw the ground round a letter. */
        const val MIN_LIGHT = 0.88
        /** The hue's light round light letters is no darker than the face, but for the gloss that lightens the face under it. */
        const val MIN_GLOW = 0.97
        /** A corner symbol in the spectrum may lose this much of the skin's own contrast where that is under 4.5:1. */
        const val HINT_SHARE = 0.9
        /** The colour differences (CIE76 dE) from digit to digit across the row, summed: one colour gives 0. */
        const val SPREAD = 95.0
        const val PALE_SPREAD = 25.0
        /** Degrees: the pale and the deep shade of one hue. */
        const val SAME_HUE = 12f
    }
}
