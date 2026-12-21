package com.github.dm17ryk.smartaikeyboard.ui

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
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.functionLegend
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinKeyOptions
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A worn skin keeps the user's key options in its own colours (#623): glowing letters glow in its colours and
 * accent Shift and Delete take its accent, never the app's; realistic mechanical keycaps scale the skin's whole
 * cap onto their smaller top. The options stay saved and draw as before with no skin or a plain theme.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinOwnKeysTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false, showHints = false)
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val density get() = context.resources.displayMetrics.density

    /** [this] with the accent options of #623 on, as on the owner's phone. */
    private fun KeyboardStyle.withAccents() = copy(glowLegends = true, accentKeys = true)

    /** [this] with every key option of #623 on. */
    private fun KeyboardStyle.withKeyOptions() = withAccents().copy(mechanical = true)

    @Test
    fun `glowing letters and accent keys draw under a skin`() {
        for (id in listOf("space_mission", "laser", "navy_baroque")) {
            val worn = plain.withSkin(Skins.byId(id)!!)
            val options = worn.withAccents()
            assertTrue(id, options.skinWorn)
            assertTrue("$id: the options are drawn", options.keysDrawn().run { glowLegends && accentKeys })
            assertFalse("$id: the keyboard changes", render(worn).sameAs(render(options)))
        }
    }

    @Test
    fun `accent Shift and Delete take the skin's own accent`() {
        for (skin in Skins.ALL) {
            val style = plain.withSkin(skin).withAccents()
            val accent = style.accentKeyPalette
            val enter = skin.theme.paletteFor(KeyRole.ENTER, skin.theme.accent)
            val letter = skin.theme.letter
            if (SkinKeyOptions.distance(enter.top, letter.top) >= SkinKeyOptions.MIN_ACCENT_DE) {
                assertEquals("${skin.id}: its Enter's colours", enter, accent)
            } else {
                // No accent of its own: the letters' two colours swapped.
                assertEquals("${skin.id}: the letters' legend as the face", letter.legend, accent.top)
                assertEquals("${skin.id}: the letters' face as the legend", letter.top, accent.legend)
            }
        }
        // A skin's accent, not the app's: Laser's Enter is its letters' dark red, so Shift is its legends' red.
        val laser = Skins.byId("laser")!!
        assertEquals(laser.theme.letter.legend, plain.withSkin(laser).accentKeyPalette.top)
        assertSame("no skin: the theme's accent", plain.theme.accent, plain.copy(accentKeys = true).accentKeyPalette)
    }

    @Test
    fun `every skin's accent keys keep their legends readable`() {
        val low = mutableListOf<String>()
        for (skin in Skins.ALL) {
            val style = plain.withSkin(skin).withAccents()
            val accent = style.accentKeyPalette
            val ratio = ThemeColors.contrast(style.functionLegend(accent), accent.top)
            if (ratio < MIN_CONTRAST) low += "${skin.id}: %.2f".format(ratio)
        }
        assertTrue(low.joinToString("\n"), low.isEmpty())
    }

    @Test
    fun `glowing letters under a skin glow in its own colours`() {
        val red = 0xFFFF7869.toInt()
        val plainGlow = SkinKeyOptions.legendGlow(null, red)
        assertEquals("a skin without a glow: its legend's colour", red and 0xFFFFFF, plainGlow.color and 0xFFFFFF)
        val own = Skins.byId("laser")!!.effects.legendGlow!!
        val laserGlow = SkinKeyOptions.legendGlow(own, red)
        assertEquals("its own glow's colour", own.color, laserGlow.color)
        assertTrue("at least as wide as the option's", laserGlow.radiusDp >= SkinKeyOptions.GLOW_DP)
    }

    @Test
    fun `every skin's whole face is scaled onto a mechanical keycap's top`() {
        val failures = mutableListOf<String>()
        for (skin in Skins.ALL) {
            val flatStyle = plain.withSkin(skin)
            val mechStyle = flatStyle.copy(mechanical = true)
            val drawn = mechStyle.keysDrawn()
            assertTrue("${skin.id}: the mechanical body stays", drawn.mechanical)
            // Rimmed and soft keys draw their own body: realistic keycaps only make a rim's wall taller there.
            if (drawn.shape.rimmed || drawn.theme.morph) continue
            // At rest and held all the way down: the pressed face is the flat key's pressed face too.
            for (role in listOf(KeyRole.LETTER, KeyRole.ENTER)) for (press in listOf(0f, 1f)) {
                val palette = if (role == KeyRole.ENTER) drawn.theme.accent else drawn.theme.letter
                val flat = flatStyle.keycap(palette, density, role, SEED)
                val mech = mechStyle.keycap(palette, density, role, SEED)
                val what = "${skin.id} $role" + if (press > 0f) " pressed" else ""
                assertEquals("$what: the skin's cap painter", flat.drawsSkinCap, mech.drawsSkinCap)
                assertEquals("$what: the New Year picture", flat.newYearRole, mech.newYearRole)
                assertEquals("$what: the New Year outline", flat.newYearOutline, mech.newYearOutline)
                faceMismatch(what, flat, mech, press)?.let { failures += it }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `a skin's rim and picture reach the mechanical top's edge, nothing cut off`() {
        // Navy baroque's gold rim, Watch dial's bezel round its circle, a honeycomb's hexagon and Space mission's
        // frame lie along the face's outline: scaled, every pixel of the flat face is on the mechanical top, up to
        // its edge. (A clear face, a crystal's, shows what is under it, so it has no pixels of its own to compare.)
        val failures = mutableListOf<String>()
        for (id in listOf("navy_baroque", "watch_dial", "honey_dark", "space_mission")) {
            val flatStyle = plain.withSkin(Skins.byId(id)!!)
            val mechStyle = flatStyle.copy(mechanical = true)
            val palette = mechStyle.keysDrawn().theme.letter
            val flat = flatStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            val mech = mechStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            val mechFace = RectF().also { mech.holdPressed(0f, KEY_W, KEY_H, it) }
            val flatFace = RectF().also { flat.holdPressed(0f, KEY_W, KEY_H, it) }
            val (dark, light) = CARDS.map { (_, card) -> drawFace(flat, KEY_W, KEY_H, flatFace, card, onto = mechFace) }
            // The face's own pixels: the same on either card (outside its outline the deck shows).
            val top = drawFace(mech, KEY_W, KEY_H, mechFace, CARDS[0].second)
            var face = 0
            var off = 0
            // Inside the top's box, less its outermost pixel, where the outline's edge blends into the walls.
            val x1 = MARGIN + mechFace.width().toInt() - 1
            val y1 = MARGIN + mechFace.height().toInt() - 1
            for (y in MARGIN + 1 until y1) for (x in MARGIN + 1 until x1) {
                if (channelDiff(dark.getPixel(x, y), light.getPixel(x, y)) > 0) continue
                face++
                if (channelDiff(dark.getPixel(x, y), top.getPixel(x, y)) > FAR) off++
            }
            if (face == 0 || off > face * FAR_SHARE) failures += "$id: $off of $face face pixels not on the top"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `the corner slider rounds a skinned mechanical top as the flat key`() {
        val tops = listOf(10, 90).map { pct ->
            val flatStyle = plain.withSkin(Skins.byId("space_mission")!!).copy(cornerPct = pct)
            val mechStyle = flatStyle.copy(mechanical = true)
            val palette = mechStyle.keysDrawn().theme.letter
            val flat = flatStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            val mech = mechStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            assertEquals("corner $pct%", null, faceMismatch("corner $pct%", flat, mech, 0f, inner = EDGE))
            whole(mech)
        }
        assertFalse("the slider changes the mechanical top", tops[0].sameAs(tops[1]))
    }

    @Test
    fun `a skinned mechanical keycap draws as a new one after a new corner and a press`() {
        val style = plain.withSkin(Skins.byId("space_mission")!!).copy(mechanical = true)
        val rounder = style.copy(cornerPct = 40)
        val drawn = rounder.keysDrawn()
        assertTrue("the corner changes", drawn.cornerRatio != style.keysDrawn().cornerRatio)
        val palette = drawn.theme.letter
        val reused = style.keycap(palette, density, KeyRole.LETTER, SEED)
        whole(reused) // its clips made for the first corner
        // The slider moves (#434): the same drawable, in the same place, takes the new corner.
        reused.setShapeSize(drawn.cornerRatio, drawn.depthDp)
        val fresh = whole(rounder.keycap(palette, density, KeyRole.LETTER, SEED))
        assertTrue("drawn as a new keycap with that corner", whole(reused).sameAs(fresh))
        // Pressed and let go, it is the same again.
        reused.holdPressed(1f, KEY_W, KEY_H, RectF())
        whole(reused)
        reused.holdPressed(0f, KEY_W, KEY_H, RectF())
        assertTrue("and after a press", whole(reused).sameAs(fresh))
    }

    /** [cap] drawn whole in a letter key's [KEY_W] x [KEY_H] px. */
    private fun whole(cap: KeycapDrawable): Bitmap {
        val bitmap = Bitmap.createBitmap(KEY_W, KEY_H, Bitmap.Config.ARGB_8888)
        cap.setBounds(0, 0, KEY_W, KEY_H)
        cap.draw(Canvas(bitmap))
        return bitmap
    }

    @Test
    fun `with no skin or a plain theme the key options still draw`() {
        val options = plain.withKeyOptions()
        assertSame("no skin: the keys are the user's", options, options.keysDrawn())
        assertFalse("no skin: no skin cap on a mechanical key", options.keycap(options.theme.letter, density).drawsSkinCap)
        assertFalse("no skin: mechanical, glow and accent keys change the keyboard", render(plain).sameAs(render(options)))
        // A theme picked after a skin takes the skin off: the options are back, the skin's parts stay saved.
        val skinThenTheme = plain.withSkin(Skins.byId("space_mission")!!).withTheme(Themes.GRAPHITE).withKeyOptions()
        assertFalse(skinThenTheme.skinWorn)
        assertSame(skinThenTheme, skinThenTheme.keysDrawn())
        assertFalse(render(skinThenTheme.copy(mechanical = false, glowLegends = false, accentKeys = false)).sameAs(render(skinThenTheme)))
    }

    @Test
    fun `the saved key options stay under a skin and come back without one`() {
        val worn = plain.withSkin(Skins.byId("space_mission")!!).withKeyOptions()
        StylePrefs.save(context, worn)
        val saved = StylePrefs.load(context)
        assertTrue("saved as chosen", saved.mechanical && saved.glowLegends && saved.accentKeys)
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = saved
        assertTrue("drawn on a mechanical body", keyboard.style.mechanical)
        assertTrue("drawn with the accents, in the skin's colours", keyboard.style.glowLegends && keyboard.style.accentKeys)
        assertFalse("the glow switch changes the keys", saved.copy(glowLegends = false).drawnAs(keyboard.style))
        assertFalse("the mechanical switch changes the keys", saved.copy(mechanical = false).drawnAs(keyboard.style))
        val unskinned = saved.withTheme(Themes.GRAPHITE)
        assertTrue("back with a plain theme", unskinned.keysDrawn().run { mechanical && glowLegends && accentKeys })
    }

    /**
     * [mech]'s face held [press] of the way down is [flat]'s whole face, scaled onto the smaller mechanical top: the
     * flat key of the same size is drawn with its face (held as far down) mapped onto the mechanical face, and the
     * two compared pixel by pixel, all but [inner] of the face's size round its edge (where the lit lip and the
     * outline meet the walls). Null when they match.
     */
    private fun faceMismatch(what: String, flat: KeycapDrawable, mech: KeycapDrawable, press: Float, inner: Float = INNER): String? {
        val mechFace = RectF().also { mech.holdPressed(press, KEY_W, KEY_H, it) }
        val flatFace = RectF().also { flat.holdPressed(press, KEY_W, KEY_H, it) }
        // On a dark deck and a light one: what shows through a clear face (a shadow under it) shows on either.
        return CARDS.firstNotNullOfOrNull { (deck, card) ->
            val scaled = drawFace(flat, KEY_W, KEY_H, flatFace, card, onto = mechFace)
            compareFaces("$what on a $deck deck", drawFace(mech, KEY_W, KEY_H, mechFace, card), scaled, mechFace, inner)
        }
    }

    /** Compares the faces in [a] and [b] but [inner] of their size round the edge (see [faceMismatch]); null when they match. */
    private fun compareFaces(what: String, a: Bitmap, b: Bitmap, mechFace: RectF, inner: Float): String? {
        val x0 = MARGIN + (mechFace.width() * inner).toInt()
        val y0 = MARGIN + (mechFace.height() * inner).toInt()
        val x1 = MARGIN + (mechFace.width() * (1 - inner)).toInt()
        val y1 = MARGIN + (mechFace.height() * (1 - inner)).toInt()
        var off = 0
        var total = 0L
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val d = channelDiff(a.getPixel(x, y), b.getPixel(x, y))
            total += d
            if (d > FAR) off++
            n++
        }
        val mean = total.toFloat() / max(n, 1)
        val bad = mean > MEAN_DIFF || off > n * FAR_SHARE
        return if (bad) "$what: mean difference $mean, $off of $n pixels far off" else null
    }

    /**
     * [cap] in [w] x [h] px, its [face] moved to [MARGIN], [MARGIN] of a card in [card]; scaled [onto] another face's
     * size first when given (the flat key's face as a mechanical top shows it).
     */
    private fun drawFace(cap: KeycapDrawable, w: Int, h: Int, face: RectF, card: Int, onto: RectF = face): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(onto.width()).toInt() + 2 * MARGIN, ceil(onto.height()).toInt() + 2 * MARGIN, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(card)
        val at = RectF(onto).apply { offsetTo(MARGIN.toFloat(), MARGIN.toFloat()) }
        canvas.concat(Matrix().apply { setRectToRect(face, at, Matrix.ScaleToFit.FILL) })
        cap.setBounds(0, 0, w, h)
        cap.draw(canvas)
        return bitmap
    }

    /** The largest difference of one colour channel between [a] and [b]. */
    private fun channelDiff(a: Int, b: Int): Int = maxOf(
        abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)),
    )

    /** The English letters drawn in [style], as a bitmap. */
    private fun render(style: KeyboardStyle): Bitmap {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return Bitmap.createBitmap(container.width, container.height, Bitmap.Config.ARGB_8888).also { (container as View).draw(Canvas(it)) }
    }

    private companion object {
        /** A letter key on a phone, in px at xxhdpi. */
        const val KEY_W = 108
        const val KEY_H = 150
        const val SEED = 7
        const val MARGIN = 4
        /** The share of the face's size left out round its edge when the rim along it is compared too: about 2 px. */
        const val EDGE = 0.03f
        /** The contrast every legend keeps on its key (WCAG AA). */
        const val MIN_CONTRAST = 4.5
        /** The decks the faces are compared on: a dark one and a light one (Aqua gel's clear faces on its pale water). */
        val CARDS = listOf("dark" to Color.rgb(0x20, 0x20, 0x20), "light" to Color.rgb(0xD8, 0xEE, 0xF2))
        /** The share of the face's size left out round its edge. */
        const val INNER = 0.2f
        /** A channel this far off is a different colour, not a shade's rounding. */
        const val FAR = 48
        const val FAR_SHARE = 0.03f
        /**
         * A skin's light under the key is laid round the whole key, the body's outline on a mechanical one: through
         * a clear face (the Laser skin's) it shows a shade darker there, about 6 of 255 on average.
         */
        const val MEAN_DIFF = 8f
    }
}
