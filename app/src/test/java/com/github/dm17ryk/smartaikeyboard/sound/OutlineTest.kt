package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The outline a long file is drawn from (#702): where it is loud, and never too large to keep. */
class OutlineTest {

    @Test
    fun `it tells where the sound is loud, against its loudest`() {
        val maker = OutlineMaker(rate = 1000)
        val x = FloatArray(1000)
        x[505] = -0.5f
        x[905] = 0.25f
        maker.add(x, 700)
        assertEquals("half read: what is read counts", 1f, maker.outline().level(500, 510), 1e-3f)
        maker.add(x.copyOfRange(700, 1000), 300)
        val o = maker.outline()
        assertEquals(1000, o.size)
        assertEquals(1f, o.level(500, 510), 1e-3f)
        assertEquals(0.5f, o.level(900, 1000), 1e-3f)
        assertEquals(0f, o.level(0, 500), 0f)
        assertEquals("not read yet", 0f, o.level(1000, 2000), 0f)
    }

    @Test
    fun `a file of hours keeps within its limit, its loud places where they were`() {
        val maker = OutlineMaker(rate = 1000)
        val piece = FloatArray(10_000)
        val pieces = 3 * 3600 / 10 // three hours
        val loud = 700 // the piece with a loud sample, 7000 s in
        for (i in 0 until pieces) {
            piece[5] = if (i == loud) 0.9f else 0.01f
            maker.add(piece, piece.size)
        }
        val o = maker.outline()
        assertEquals(pieces * 10_000, o.size)
        assertTrue("${o.size / o.block} blocks", o.size / o.block <= OutlineMaker.MAX_BLOCKS)
        assertEquals(1f, o.level(loud * 10_000, loud * 10_000 + 100), 1e-3f)
        assertTrue(o.level(loud * 10_000 + 1000, loud * 10_000 + 9000) < 0.02f)
        assertTrue(o.level((loud - 1) * 10_000, loud * 10_000 - 1000) < 0.02f)
    }
}
