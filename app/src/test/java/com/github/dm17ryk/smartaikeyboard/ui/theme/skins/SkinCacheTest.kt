package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
    }

    @Test
    fun `a deck with no bed is the deck itself`() {
        val deck = DeckDrawable(DeckLook(0xFF101010.toInt()), 2f)
        val row = FrameLayout(ApplicationProvider.getApplicationContext<Context>())
        assertSame(deck, deck.withBed(null, row, 2f, 0.15f))
    }
}
