package com.github.dm17ryk.smartaikeyboard.sticker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cut picture becomes a sticker: cropped to what was kept, with an optional die-cut edge and shadow (#541). */
class StickerRenderTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val white = 0xFFFFFFFF.toInt()

    /** A 20x20 red picture with only a 6x6 square at (7,7) kept. */
    private fun squareCut(): Pair<IntArray, CutSession> {
        val pixels = IntArray(400) { red }
        val s = CutSession(pixels, 20, 20)
        s.lasso(floatArrayOf(7f, 7f, 13f, 7f, 13f, 13f, 7f, 13f))
        return pixels to s
    }

    private fun alpha(c: Int) = c ushr 24
    private fun Sticker.at(x: Int, y: Int) = pixels[y * width + x]

    @Test
    fun `nothing kept makes no sticker`() {
        val pixels = IntArray(100) { red }
        val s = CutSession(pixels, 10, 10)
        s.brush(5f, 5f, 20f, keep = false)
        assertNull(StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.NONE, shadow = 0f)))
    }

    @Test
    fun `a plain cut is cropped to what was kept`() {
        val (pixels, s) = squareCut()
        val sticker = StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.NONE, shadow = 0f))!!
        assertEquals(6, sticker.width)
        assertEquals(6, sticker.height)
        assertTrue(sticker.pixels.all { it == red })
    }

    @Test
    fun `cut pixels inside the box are see-through`() {
        val pixels = IntArray(100) { red }
        val s = CutSession(pixels, 10, 10)
        s.lasso(floatArrayOf(2f, 2f, 8f, 2f, 2f, 8f)) // a triangle: its box has cut corners
        val sticker = StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.NONE, shadow = 0f))!!
        assertEquals(0, alpha(sticker.at(sticker.width - 1, sticker.height - 1)))
        assertEquals(red, sticker.at(0, 0))
    }

    @Test
    fun `a white edge goes around the cut and the corners far away stay see-through`() {
        val (pixels, s) = squareCut()
        val look = StickerLook(edge = Edge.WHITE, edgePx = 3, shadow = 0f)
        val sticker = StickerRender.render(pixels, s.mask, look)!!
        assertEquals(6 + 2 * 3, sticker.width)
        assertEquals(white, sticker.at(2, 6)) // right next to the kept square
        assertEquals(red, sticker.at(3, 3))   // the picture itself
        assertEquals(0, alpha(sticker.at(0, 0))) // the round edge leaves the far corner empty
    }

    @Test
    fun `a colour edge uses the chosen colour`() {
        val (pixels, s) = squareCut()
        val sticker = StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.COLOR, edgeColor = blue, edgePx = 3, shadow = 0f))!!
        assertEquals(blue, sticker.at(2, 6))
    }

    @Test
    fun `a shadow falls below the sticker, and none without it`() {
        val (pixels, s) = squareCut()
        val with = StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.WHITE, edgePx = 2, shadow = 1f))!!
        val without = StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.WHITE, edgePx = 2, shadow = 0f))!!
        assertTrue(with.width > without.width)
        // Just under the bottom edge, in the middle: shadow only.
        val x = with.width / 2
        val y = (0 until with.height).last { alpha(with.at(x, it)) > 0 }
        val below = with.at(x, y)
        assertTrue(alpha(below) in 1..254)
        assertTrue((below shr 16 and 0xFF) < 80) // dark
        assertTrue(without.pixels.none { alpha(it) in 1..254 && (it shr 16 and 0xFF) < 80 })
    }

    @Test
    fun `the picture's own colours are kept exactly`() {
        val pixels = IntArray(100) { i -> if (i % 2 == 0) red else blue }
        val s = CutSession(pixels, 10, 10)
        s.lasso(floatArrayOf(3f, 3f, 7f, 3f, 7f, 7f, 3f, 7f))
        val sticker = StickerRender.render(pixels, s.mask, StickerLook(edge = Edge.WHITE, edgePx = 2, shadow = 0.5f))!!
        // left/top: where the kept box's corner (3,3) landed in the sticker.
        assertEquals(2, sticker.left)
        assertEquals(2, sticker.top)
        for (y in 0 until 4) for (x in 0 until 4) {
            assertEquals(pixels[(y + 3) * 10 + x + 3], sticker.at(sticker.left + x, sticker.top + y))
        }
    }
}
