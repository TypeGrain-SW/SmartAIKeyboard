package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deck textures (#494): generated in code, stable for a seed, and opaque. */
class DeckTexturesTest {
    private val top = 0xFF20304A.toInt()
    private val bottom = 0xFF101826.toInt()
    private val ink = 0xFFB4C8F0.toInt()

    @Test
    fun `every texture fills the deck, opaque, and draws something of its own`() {
        val blend = DeckTextures.render(DeckLook(top, bottom, DeckTexture.GRADIENT), 120, 80, 2f)
        for (t in DeckTexture.entries) {
            val px = DeckTextures.render(DeckLook(top, bottom, t, ink, scaleDp = 6f, amount = 0.6f), 120, 80, 2f)
            assertEquals(t.name, 120 * 80, px.size)
            assertTrue("${t.name} is opaque", px.all { it ushr 24 == 0xFF })
            val own = t != DeckTexture.SOLID && t != DeckTexture.GRADIENT
            assertEquals("${t.name} draws over the blend", own, !px.contentEquals(blend))
        }
    }

    @Test
    fun `the blend runs from the top color to the bottom one`() {
        val px = DeckTextures.render(DeckLook(top, bottom, DeckTexture.GRADIENT), 4, 10, 1f)
        assertEquals(top, px[0])
        assertEquals(bottom, px[px.size - 1])
    }

    @Test
    fun `a texture is the same for its seed and differs for another`() {
        for (t in listOf(DeckTexture.GRAIN, DeckTexture.STARS, DeckTexture.NOISE, DeckTexture.HEARTS, DeckTexture.GLITTER)) {
            val a = DeckTextures.render(DeckLook(top, bottom, t, ink, seed = 3), 90, 60, 2f)
            assertArrayEquals(t.name, a, DeckTextures.render(DeckLook(top, bottom, t, ink, seed = 3), 90, 60, 2f))
            assertFalse(t.name, a.contentEquals(DeckTextures.render(DeckLook(top, bottom, t, ink, seed = 4), 90, 60, 2f)))
        }
    }

    @Test
    fun `a plain deck needs no image`() {
        assertTrue(DeckTextures.isFlat(DeckLook(top)))
        assertFalse(DeckTextures.isFlat(DeckLook(top, bottom)))
        assertFalse(DeckTextures.isFlat(DeckLook(top, top, DeckTexture.GRAIN, ink)))
        assertFalse(DeckTextures.isFlat(DeckLook(top, layers = listOf(DeckLayer(DeckTexture.STARS, ink)))))
        assertFalse(DeckTextures.isFlat(DeckLook(top, glow = DeckGlow(ink))))
        assertFalse(DeckTextures.isFlat(DeckLook(top, frame = DeckFrame(FrameStyle.LINE, ink))))
    }

    @Test
    fun `layers and a glow draw over the first texture`() {
        val one = DeckLook(top, bottom, DeckTexture.NOISE, ink, scaleDp = 6f, amount = 0.6f)
        val base = DeckTextures.render(one, 120, 80, 2f)
        val layered = DeckTextures.render(one.copy(layers = listOf(DeckLayer(DeckTexture.STARS, 0xFFFFFFFF.toInt(), amount = 0.9f))), 120, 80, 2f)
        assertFalse(base.contentEquals(layered))
        val glow = DeckTextures.render(one.copy(glow = DeckGlow(0xFFFF00FF.toInt(), x = 0.2f, y = 0.3f)), 120, 80, 2f)
        assertFalse(base.contentEquals(glow))
        assertTrue(glow.all { it ushr 24 == 0xFF })
        // The glow is brightest at its spot, and the far corner keeps the deck as it was.
        assertEquals(base[base.size - 1], glow[glow.size - 1])
    }

    @Test
    fun `a texture saved by a newer version reads as solid`() {
        assertEquals(DeckTexture.SOLID, DeckTexture.byName("WOOD_NEXT"))
        assertEquals(DeckTexture.HONEYCOMB, DeckTexture.byName("HONEYCOMB"))
    }
}
