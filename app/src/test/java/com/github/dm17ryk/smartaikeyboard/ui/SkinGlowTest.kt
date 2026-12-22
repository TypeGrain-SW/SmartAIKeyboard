package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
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
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.LegendGlow
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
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

/** Glowing letters under every skin (#623), measured on the letter and digit keys as the keyboard draws them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinGlowTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false, showHints = false)
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val density get() = context.resources.displayMetrics.density

    @Test
    fun `every skin's letters and digits glow in light and still read`() {
        val bad = mutableListOf<String>()
        for (skin in Skins.ALL) {
            val style = plain.withSkin(skin).copy(glowLegends = true)
            for (label in labels(style)) {
                val what = "${skin.id} ${label.text}"
                val cell = label.parent as View
                val color = label.shadowColor; val radius = label.shadowRadius; val dy = label.shadowDy
                val lit = draw(cell, label, style.theme.deck, letters = true)
                val bare = draw(cell, label, style.theme.deck, letters = false)
                label.setShadowLayer(0f, 0f, 0f, 0)
                val off = draw(cell, label, style.theme.deck, letters = true)
                label.setShadowLayer(radius, 0f, dy, color)
                val unlit = ring(bare, off, off).contrast
                val glow = ring(bare, off, lit)
                if (skin.id == KEEPS_SHADOW) {
                    if (glow.contrast < ThemeColors.MIN_CONTRAST) bad += "$what: %.2f in its shadow".format(glow.contrast)
                    continue
                }
                // Light, never a dark halo, and seen: a tint on a near-white face is a little darker than it.
                if (glow.light < MIN_LIGHT) bad += "$what: a dark halo, %.2f of its face".format(glow.light)
                if (glow.distance < MIN_SEEN_DE) bad += "$what: not seen, dE %.1f".format(glow.distance)
                // 4.5:1 beside the strokes; a skin whose letters have little more than that unlit loses a little of it.
                val reads = glow.contrast >= ThemeColors.MIN_CONTRAST ||
                    (unlit < LITTLE_TO_SPARE && glow.contrast >= MIN_LARGE_TEXT && glow.contrast >= unlit * MAX_LOSS)
                if (!reads) bad += "$what: %.2f, unlit %.2f".format(glow.contrast, unlit)
            }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `a skin's dark shadow is not its glow`() {
        // Its own glow stays, at least as wide as the option's.
        val laser = Skins.byId("laser")!!
        val laserGlow = glowOf(laser, laser.theme.letter)
        assertEquals(laser.effects.legendGlow!!.color, laserGlow.color)
        assertTrue(laserGlow.radiusDp >= SkinKeyOptions.GLOW_DP)
        for (id in listOf("smoked_amber", "blueprint")) {
            val skin = Skins.byId(id)!!
            val glow = glowOf(skin, skin.theme.letter)
            assertEquals("$id: light round its light letters", skin.theme.letter.legend and 0xFFFFFF, glow.color and 0xFFFFFF)
        }
        // Alien crystal's white letters need theirs on the light facets: it stays, and is not widened.
        val crystal = Skins.byId(KEEPS_SHADOW)!!
        assertEquals(crystal.effects.legendGlow, glowOf(crystal, crystal.theme.letter))
    }

    @Test
    fun `a glow is lighter than the face of the key it is on, not of another key`() {
        // New Year night: its theme's letter palette is the punctuation's; its wine Enter is no light on any jewel.
        for (id in listOf("newyear_night", "newyear_night_snow")) {
            val skin = Skins.byId(id)!!
            assertTrue(skin.theme.letters.size > 1)
            for (key in skin.theme.letters) {
                assertEquals("$id on #%08X".format(key.top), key.legend and 0xFFFFFF, glowOf(skin, key).color and 0xFFFFFF)
            }
        }
    }

    private fun glowOf(skin: Skin, key: KeyPalette): LegendGlow {
        val face = SkinKeyOptions.faceAsDrawn(key, skin.theme, skin.effects, KeyRole.LETTER, skin.shape)
        val lightest = SkinKeyOptions.lightestFace(face, skin.effects, KeyRole.LETTER, skin.shape)
        return SkinKeyOptions.legendGlow(skin.effects.legendGlow, skin.theme, face, key.legend, lightest)
    }

    /** The labels of the letter and digit keys of the English letters drawn in [style]. */
    private fun labels(style: KeyboardStyle): List<TextView> {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return descendants(container).filterIsInstance<TextView>()
            .filter { it !is Button && it.text.length == 1 && it.text[0].isLetterOrDigit() }.toList()
    }

    private fun draw(cell: View, label: TextView, deck: Int, letters: Boolean): Bitmap {
        label.alpha = if (letters) 1f else 0f
        val bitmap = Bitmap.createBitmap(cell.width, cell.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(deck or 0xFF000000.toInt())
        cell.draw(canvas)
        label.alpha = 1f
        return bitmap
    }

    /**
     * Round the letter of [plain] (drawn with no glow over [bare]), within [NEAR_DP] of its strokes, in [shown]:
     * see [Ring].
     */
    private fun ring(bare: Bitmap, plain: Bitmap, shown: Bitmap): Ring {
        val w = bare.width; val h = bare.height
        val diff = IntArray(w * h) { diff(bare.getPixel(it % w, it / w), plain.getPixel(it % w, it / w)) }
        val most = diff.max()
        val near = (NEAR_DP * density).roundToInt()
        val ink = DoubleArray(3); var inks = 0
        val lit = DoubleArray(3); val face = DoubleArray(3); var n = 0
        for (y in 0 until h) for (x in 0 until w) {
            val d = diff[y * w + x]
            if (d * 10 >= most * 9) { add(ink, shown.getPixel(x, y)); inks++; continue }
            if (d != 0 || !close(diff, w, h, x, y, near)) continue
            add(lit, shown.getPixel(x, y)); add(face, bare.getPixel(x, y)); n++
        }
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
        /** The skin whose letters keep their dark shadow with Glowing letters on. */
        const val KEEPS_SHADOW = "alien_crystal"
        /** How much darker than its face a light tint may draw the ground round a letter. */
        const val MIN_LIGHT = 0.88
        /** About the smallest colour difference seen side by side is 2.3 (CIE76). */
        const val MIN_SEEN_DE = 2.3
        /** Letters under this contrast unlit (Hazard lab, Candy pink) have too little to keep 4.5:1 with a glow seen. */
        const val LITTLE_TO_SPARE = 5.2
        /** WCAG AA for large text: the letters are 22sp, bold in both of those skins. */
        const val MIN_LARGE_TEXT = 3.0
        const val MAX_LOSS = 0.8
    }
}
