package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** A skin's outline, decorations and deck are built once per size, never per frame (#494). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinCacheTest {
    private val canvas = Canvas(Bitmap.createBitmap(600, 200, Bitmap.Config.ARGB_8888))

    @Test
    fun `a key builds its outline and decorations once per size`() {
        val style = KeyboardStyle(shape = KeyShape.CYLINDRICAL, outline = KeyOutline.BLOB, effects = KeyEffects(
            caps = listOf(CapEffect.Rim(-1, -0x333334, -0x777778)),
            decor = listOf(KeyDecor.Marks(setOf(KeyRole.LETTER), listOf(MarkKind.STAR), ink = -1, sizeDp = 8f, place = MarkPlace.CORNER)),
        ))
        val cap = style.keycap(style.theme.letter, 2f, KeyRole.LETTER, "q".hashCode())
        cap.setBounds(0, 0, 96, 140)
        cap.draw(canvas)
        val first = cap.skinBuilds
        // Shadow, side and face outlines, and the decorations.
        assertEquals(4, first)
        repeat(20) { cap.draw(canvas) }
        cap.setState(intArrayOf(android.R.attr.state_pressed))
        repeat(5) { cap.draw(canvas) }
        assertEquals("redraws and presses build nothing", first, cap.skinBuilds)
        cap.setBounds(0, 0, 120, 140)
        cap.draw(canvas)
        assertEquals("a new size builds again, once", first * 2, cap.skinBuilds)
    }

    @Test
    fun `a deck is rendered once for its size`() {
        val look = DeckLook(0xFF101010.toInt(), 0xFF202020.toInt(), DeckTexture.HONEYCOMB, ink = -1, seed = 1234)
        val before = DeckDrawable.renders
        val a = DeckDrawable(look, 2f).apply { setBounds(0, 0, 300, 120) }
        repeat(5) { a.draw(canvas) }
        // A rebuilt keyboard draws a new drawable of the same deck and size: the image is kept.
        DeckDrawable(look, 2f).apply { setBounds(0, 0, 300, 120) }.draw(canvas)
        assertEquals(before + 1, DeckDrawable.renders)
    }

    @Test
    fun `a deck rendered in the background shows only its newest size (#622)`() {
        val queued = ArrayList<Runnable>()
        val worker = DeckDrawable.worker
        DeckDrawable.worker = Executor { queued += it }
        try {
            val look = DeckLook(0xFF101010.toInt(), 0xFF303030.toInt(), DeckTexture.HONEYCOMB, ink = -1, seed = 622)
            val before = DeckDrawable.renders
            val deck = DeckDrawable(look, 2f, inBackground = true).apply { setBounds(0, 0, 301, 120) }
            repeat(3) { deck.draw(canvas) }
            assertEquals("nothing is rendered on the drawing thread", before, DeckDrawable.renders)
            assertEquals("one render is asked for, however many frames", 1, queued.size)
            assertNull("the colors stand in meanwhile", deck.shown)

            deck.setBounds(0, 0, 317, 120)
            deck.draw(canvas)
            assertEquals(2, queued.size)
            // The older size's image comes first: it is dropped, not shown.
            queued[0].run()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(deck.shown)
            queued[1].run()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(317, deck.shown!!.width)

            // A new drawable of the same deck and size (a rebuilt preview) takes the kept image at once.
            val again = DeckDrawable(look, 2f, inBackground = true).apply { setBounds(0, 0, 317, 120) }
            again.draw(canvas)
            assertSame(deck.shown, again.shown)
            assertEquals(2, queued.size)
        } finally {
            DeckDrawable.worker = worker
        }
    }

    @Test
    fun `the light under the keys is drawn again only when the keys move (#479)`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val style = KeyboardStyle(shape = KeyShape.CHICLET)
        val row = FrameLayout(context)
        val keys = List(3) { i ->
            View(context).apply { background = style.keycap(style.theme.letter, 2f, KeyRole.LETTER, i) }.also { row.addView(it) }
        }
        fun place(shift: Int) = keys.forEachIndexed { i, k -> k.layout(shift + i * 100, 10, shift + i * 100 + 90, 110) }
        row.layout(0, 0, 600, 200)
        place(0)
        val bed = KeyBedDrawable(DeckDrawable(DeckLook(0xFF101010.toInt()), 2f), KeyBed(light = 0xFFFF8C1E.toInt(),
            switchInk = 0x50FFFFFF), row, 2f, 0.15f).apply { setBounds(0, 0, 600, 200) }
        repeat(10) { bed.draw(canvas) }
        assertEquals("redraws keep the image", 1, bed.renders)
        place(40)
        bed.draw(canvas)
        assertEquals("keys that move draw it again, once", 2, bed.renders)
        keys[2].visibility = View.GONE
        bed.draw(canvas)
        bed.draw(canvas)
        assertEquals("a key gone draws it again, once", 3, bed.renders)
        keys[0].background = style.keycap(style.theme.accent, 2f, KeyRole.ENTER, 9)
        bed.draw(canvas)
        bed.draw(canvas)
        assertEquals("a new key in the same place draws it again, once", 4, bed.renders)
    }

    @Test
    fun `a halo under the keys glows past the key's cell and leaves the cap its full size (#478)`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val red = 0xFFFF2E24.toInt()
        val inCell = KeyboardStyle(shape = KeyShape.FLAT, effects = KeyEffects(caps = listOf(CapEffect.Halo(red, spreadDp = 6f))))
        val under = KeyboardStyle(shape = KeyShape.FLAT, effects = KeyEffects(caps = listOf(CapEffect.Halo(red, spreadDp = 6f, under = true))))
        val plain = KeyboardStyle(shape = KeyShape.FLAT)
        assertEquals("a halo in the key's cell needs no layer", null, haloBed(inCell.effects))
        val halos = haloBed(under.effects)
        assertNotNull(halos)
        val lit = DeckLook(0, bed = KeyBed(light = red))
        assertSame("a deck's own bed comes first", lit.bed, bedUnder(lit, under.effects))

        fun face(style: KeyboardStyle) = RectF().also { style.keycap(style.theme.letter, 2f, KeyRole.LETTER, 1).restingFaceIn(90, 100, it) }
        assertEquals("the cap keeps its full size", face(plain), face(under))
        assertTrue("a halo in the cell makes the cap smaller", face(inCell).width() < face(plain).width())

        val row = FrameLayout(context)
        val key = View(context).apply { background = under.keycap(under.theme.letter, 2f, KeyRole.LETTER, 1) }
        row.addView(key)
        row.layout(0, 0, 300, 200)
        key.layout(100, 50, 190, 150)
        val image = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        KeyBedDrawable(ColorDrawable(Color.BLACK), halos!!, row, 2f, 0.15f).apply { setBounds(0, 0, 300, 200) }.draw(Canvas(image))
        assertTrue("the halo shows in the gap past the key's cell", Color.red(image.getPixel(194, 100)) > 0)
        assertEquals("nothing far from the key", Color.BLACK, image.getPixel(10, 100))
    }

    @Test
    fun `a deck with no bed is the deck itself`() {
        val deck = DeckDrawable(DeckLook(0xFF101010.toInt()), 2f)
        val row = FrameLayout(ApplicationProvider.getApplicationContext<Context>())
        assertSame(deck, deck.withBed(null, row, 2f, 0.15f))
    }
}
