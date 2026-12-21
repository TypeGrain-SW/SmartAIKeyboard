package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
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
 * A worn skin draws its own keys (#623). Glowing spectrum letters and accent Shift and Delete change nothing on
 * it; realistic mechanical keycaps only put the skin's own cap, with all its effects, on a 3D body. The options
 * come back with no skin or a plain theme, and the saved choices stay.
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
    fun `every skin draws the same with glowing letters and accent keys on as off`() {
        for (skin in Skins.ALL) {
            val worn = plain.withSkin(skin)
            val options = worn.withAccents()
            assertTrue(skin.id, options.skinWorn)
            assertEquals("${skin.id}: the keys drawn", worn.keysDrawn(), options.keysDrawn())
            assertTrue("${skin.id}: the keyboard drawn", render(worn).sameAs(render(options)))
        }
    }

    @Test
    fun `every skin keeps its own cap on a mechanical keycap`() {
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
        assertFalse("drawn without the accents", keyboard.style.glowLegends || keyboard.style.accentKeys)
        // The keyboard need not be built again when only an accent option changes under the skin.
        assertTrue(saved.copy(glowLegends = false).drawnAs(keyboard.style))
        assertFalse("the mechanical switch still changes the keys", saved.copy(mechanical = false).drawnAs(keyboard.style))
        val unskinned = saved.withTheme(Themes.GRAPHITE)
        assertTrue("back with a plain theme", unskinned.keysDrawn().run { mechanical && glowLegends && accentKeys })
    }

    /**
     * [mech]'s face held [press] of the way down is [flat]'s, only moved onto the mechanical body: a flat key sized so its face is as
     * large as the mechanical one's is drawn, the two faces laid one on the other, and the middle of the face
     * (its edge is where the lit lip and outline meet the walls) compared pixel by pixel. Null when they match.
     */
    private fun faceMismatch(what: String, flat: KeycapDrawable, mech: KeycapDrawable, press: Float): String? {
        val mechFace = RectF().also { mech.holdPressed(press, KEY_W, KEY_H, it) }
        // A flat face keeps its size as it sinks, so the flat key is sized at rest to the mechanical face now.
        val (w, h) = flatSizeFor(flat, mechFace)
        val flatFace = RectF().also { flat.holdPressed(press, w, h, it) }
        assertEquals("$what: face width", mechFace.width(), flatFace.width(), 1f)
        assertEquals("$what: face height", mechFace.height(), flatFace.height(), 1f)
        // On a dark deck and a light one: what shows through a clear face (a shadow under it) shows on either.
        return CARDS.firstNotNullOfOrNull { (deck, card) ->
            compareFaces("$what on a $deck deck", drawFace(mech, KEY_W, KEY_H, mechFace, card), drawFace(flat, w, h, flatFace, card), mechFace)
        }
    }

    /** Compares the middle of the faces in [a] and [b] (see [faceMismatch]); null when they match. */
    private fun compareFaces(what: String, a: Bitmap, b: Bitmap, mechFace: RectF): String? {
        val x0 = MARGIN + (mechFace.width() * INNER).toInt()
        val y0 = MARGIN + (mechFace.height() * INNER).toInt()
        val x1 = MARGIN + (mechFace.width() * (1 - INNER)).toInt()
        val y1 = MARGIN + (mechFace.height() * (1 - INNER)).toInt()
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

    /** The bounds of [flat] whose face at rest has [target]'s size, to about a pixel. */
    private fun flatSizeFor(flat: KeycapDrawable, target: RectF): Pair<Int, Int> {
        var w = target.width().roundToInt() + 4
        var h = target.height().roundToInt() + 4
        val f = RectF()
        repeat(6) {
            flat.restingFaceIn(w, h, f)
            val fw = f.width(); val fh = f.height()
            flat.restingFaceIn(w + STEP, h + STEP, f)
            val sw = max((f.width() - fw) / STEP, 0.1f)
            val sh = max((f.height() - fh) / STEP, 0.1f)
            w += ((target.width() - fw) / sw).roundToInt()
            h += ((target.height() - fh) / sh).roundToInt()
        }
        return w to h
    }

    /** [cap] at rest in [w] x [h] px, its [face] moved to [MARGIN], [MARGIN] of a card in [card]. */
    private fun drawFace(cap: KeycapDrawable, w: Int, h: Int, face: RectF, card: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(face.width()).toInt() + 2 * MARGIN, ceil(face.height()).toInt() + 2 * MARGIN, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(card)
        canvas.translate(MARGIN - face.left, MARGIN - face.top)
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
        const val STEP = 20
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
