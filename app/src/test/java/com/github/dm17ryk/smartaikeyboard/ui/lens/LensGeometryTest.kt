package com.github.dm17ryk.smartaikeyboard.ui.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lens's size and place over the keys, and the key under its centre (#401). */
class LensGeometryTest {

    private val area = LensRect(0f, 0f, 1000f, 600f)

    @Test
    fun `by default the lens shows three keys across at twice their size`() {
        val (w, h) = LensGeometry.size(LensSize(), keyPitch = 100f, rowPitch = 110f, area = area)
        assertEquals(600f, w, 0.01f)
        assertEquals(1.6f * 110f * 2f, h, 0.01f)
    }

    @Test
    fun `the lens is never wider or taller than most of the keys`() {
        val (w, h) = LensGeometry.size(LensSize(zoom = 4f), keyPitch = 200f, rowPitch = 200f, area = area)
        assertEquals(1000f * LensGeometry.MAX_SHARE, w, 0.01f)
        assertEquals(600f * LensGeometry.MAX_SHARE, h, 0.01f)
    }

    @Test
    fun `the lens is centred on its focus where it fits`() {
        val f = LensGeometry.frame(LensPoint(500f, 300f), 400f, 200f, area)
        assertEquals(LensRect(300f, 200f, 700f, 400f), f)
    }

    @Test
    fun `at the edges the lens moves in so all of it is seen`() {
        assertEquals(LensRect(0f, 0f, 400f, 200f), LensGeometry.frame(LensPoint(10f, 5f), 400f, 200f, area))
        assertEquals(LensRect(600f, 400f, 1000f, 600f), LensGeometry.frame(LensPoint(990f, 595f), 400f, 200f, area))
    }

    @Test
    fun `the lens enlarges the keys around its focus`() {
        assertEquals(LensPoint(500f, 300f), LensGeometry.source(LensPoint(500f, 300f), 400f, 200f, 2f, area))
    }

    @Test
    fun `at the edges the enlarged keys reach the lens's edge, with no empty space past the last key`() {
        // A 400 x 200 lens at twice the size shows 200 x 100 px of the keys: their centre at least 100 x 50 in.
        assertEquals(LensPoint(100f, 50f), LensGeometry.source(LensPoint(10f, 5f), 400f, 200f, 2f, area))
        assertEquals(LensPoint(900f, 550f), LensGeometry.source(LensPoint(990f, 595f), 400f, 200f, 2f, area))
        // The focus key stays in the lens: drawn at the lens's centre plus twice its distance from the source.
        val frame = LensGeometry.frame(LensPoint(10f, 5f), 400f, 200f, area)
        val drawnX = frame.centre.x + 2f * (10f - 100f)
        assertTrue("drawn at $drawnX", drawnX in frame.left..frame.right)
    }

    @Test
    fun `keys smaller than the lens's view are centred`() {
        assertEquals(LensPoint(500f, 300f), LensGeometry.source(LensPoint(10f, 5f), 4000f, 2000f, 2f, area))
    }

    @Test
    fun `a lens larger than the area keeps to its top left`() {
        assertEquals(LensRect(0f, 0f, 1200f, 700f), LensGeometry.frame(LensPoint(500f, 300f), 1200f, 700f, area))
    }

    @Test
    fun `the median is the middle value, the lower of two`() {
        assertEquals(3f, LensGeometry.median(listOf(5f, 1f, 3f), 0f))
        assertEquals(2f, LensGeometry.median(listOf(4f, 2f), 0f))
        assertEquals(7f, LensGeometry.median(emptyList(), 7f))
    }

    // Three keys in a row, 100 px each, and a wide one below: as the frames around the keys tile a row.
    private val cells = listOf(
        LensRect(0f, 0f, 100f, 100f),
        LensRect(100f, 0f, 200f, 100f),
        LensRect(200f, 0f, 300f, 100f),
        LensRect(0f, 100f, 300f, 200f),
    )

    @Test
    fun `the key whose cell holds the lens centre is picked`() {
        assertEquals(0, LensPick.at(cells, LensPoint(50f, 50f)))
        assertEquals(1, LensPick.at(cells, LensPoint(100f, 0f)))
        assertEquals(2, LensPick.at(cells, LensPoint(299f, 99f)))
        assertEquals(3, LensPick.at(cells, LensPoint(150f, 150f)))
    }

    @Test
    fun `off every cell, the nearest is picked`() {
        assertEquals(2, LensPick.at(cells, LensPoint(320f, 40f)))
        assertEquals(3, LensPick.at(cells, LensPoint(150f, 260f)))
        assertEquals(0, LensPick.at(cells, LensPoint(-5f, -5f)))
    }

    @Test
    fun `no keys, no pick`() {
        assertEquals(-1, LensPick.at(emptyList(), LensPoint(0f, 0f)))
    }

    @Test
    fun `a rectangle's distance, clamp and union`() {
        val r = LensRect(10f, 10f, 20f, 20f)
        assertEquals(0f, r.distanceTo(LensPoint(15f, 15f)))
        assertEquals(5f, r.distanceTo(LensPoint(25f, 20f)))
        assertEquals(10f, r.distanceTo(LensPoint(17f, 30f)))
        assertEquals(LensPoint(20f, 10f), r.clamp(LensPoint(40f, -3f)))
        assertEquals(LensRect(0f, 10f, 20f, 30f), r.union(LensRect(0f, 25f, 5f, 30f)))
    }
}
