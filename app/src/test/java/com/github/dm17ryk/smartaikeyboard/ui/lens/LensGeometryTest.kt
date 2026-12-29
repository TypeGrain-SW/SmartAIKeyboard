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
        assertEquals(1.2f * 110f * 2f, h, 0.01f)
    }

    @Test
    fun `the lens is never wider or taller than most of the keys`() {
        val (w, h) = LensGeometry.size(LensSize(zoom = 4f), keyPitch = 200f, rowPitch = 200f, area = area)
        assertEquals(1000f * LensGeometry.MAX_SHARE, w, 0.01f)
        assertEquals(600f * LensGeometry.MAX_SHARE, h, 0.01f)
    }

    /** [LensGeometry.place] with a 20 px side gap. */
    private fun place(finger: LensPoint, w: Float = 400f, h: Float = 200f, offset: Float = 50f) =
        LensGeometry.place(finger, w, h, offset, sideGap = 20f, area = area)

    @Test
    fun `the lens is above the finger, its bottom the offset above it, centred on it`() {
        assertEquals(LensRect(300f, 250f, 700f, 450f), place(LensPoint(500f, 500f)))
    }

    @Test
    fun `a larger offset raises the lens by as much`() {
        val low = place(LensPoint(500f, 500f), offset = 20f)
        val high = place(LensPoint(500f, 500f), offset = 80f)
        assertEquals(60f, low.bottom - high.bottom, 0.01f)
        assertEquals(low.left, high.left, 0.01f)
    }

    @Test
    fun `at the sides the lens moves in so all of it is seen`() {
        assertEquals(LensRect(0f, 250f, 400f, 450f), place(LensPoint(10f, 500f)))
        assertEquals(LensRect(600f, 250f, 1000f, 450f), place(LensPoint(990f, 500f)))
    }

    @Test
    fun `where it does not fit above, the lens goes to the side with more room, at the top`() {
        // Room on the right: the lens starts the side gap right of the finger.
        assertEquals(LensRect(220f, 0f, 620f, 200f), place(LensPoint(200f, 100f)))
        // Room on the left: it ends the side gap left of the finger.
        assertEquals(LensRect(380f, 0f, 780f, 200f), place(LensPoint(800f, 100f)))
    }

    @Test
    fun `at the side the lens is narrower where the room is less, never over the finger`() {
        // The finger in the middle: 480 px each side, less than the 600 px lens.
        val narrow = place(LensPoint(500f, 100f), w = 600f)
        assertEquals(480f, narrow.width, 0.01f)
        assertTrue("clear of the finger", narrow.right <= 480f + 0.01f || narrow.left >= 520f - 0.01f)
    }

    @Test
    fun `on the number pad's top row the lens beside the finger takes only the room there`() {
        // Four keys of 100 px, the finger on "2": 134 px of room at the left and 234 at the right, a 360 px lens.
        val pad = LensRect(0f, 0f, 400f, 400f)
        val finger = LensPoint(150f, 50f)
        val lens = LensGeometry.place(finger, 360f, 200f, 50f, sideGap = 16f, area = pad)
        assertEquals(234f, lens.width, 0.01f)
        assertTrue("right of the finger and its gap: $lens", lens.left >= finger.x + 16f - 0.01f)
        assertTrue("inside the pad: $lens", lens.right <= pad.right + 0.01f)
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
        val frame = place(LensPoint(10f, 300f))
        val drawnX = frame.centre.x + 2f * (10f - 100f)
        assertTrue("drawn at $drawnX", drawnX in frame.left..frame.right)
    }

    @Test
    fun `with the finger at the selected key's edge, a narrow lens still shows the key's middle`() {
        val area = LensRect(0f, 0f, 400f, 300f)
        val key = LensRect(100f, 100f, 200f, 160f)
        // 80 x 120 px at twice the size: 40 x 60 px of the keys, 20 and 30 px each side of the point.
        val finger = LensPoint(198f, 130f)
        assertEquals("only the finger: no key", 198f, LensGeometry.source(finger, 80f, 120f, 2f, area).x, 0.01f)
        val framed = LensGeometry.source(finger, 80f, 120f, 2f, area, key)
        assertEquals("moved just enough to hold 140..160, the key's middle", 160f, framed.x, 0.01f)
        assertEquals("the finger's height already holds it", 130f, framed.y, 0.01f)
        assertEquals("at the key's middle, nothing moves", 150f, LensGeometry.source(LensPoint(150f, 130f), 80f, 120f, 2f, area, key).x, 0.01f)
    }

    @Test
    fun `keys smaller than the lens's view are centred`() {
        assertEquals(LensPoint(500f, 300f), LensGeometry.source(LensPoint(10f, 5f), 4000f, 2000f, 2f, area))
    }

    @Test
    fun `the extra characters sit above the key, the first over it, up to five a row`() {
        val key = LensRect(400f, 300f, 500f, 400f)
        val grid = LensExtrasGrid.layout(7, key, 80f, 90f, 10f, area)
        assertEquals(7, grid.cells.size)
        assertEquals("above the key", key.top, grid.box.bottom, 0.01f)
        assertEquals("two rows", 2f * 90f + 20f, grid.box.height, 0.01f)
        assertTrue("the first over the key", grid.cells[0].centre.x in key.left..key.right)
        assertEquals("the first row nearest the key", grid.box.bottom - 10f, grid.cells[0].bottom, 0.01f)
        assertTrue("five in the first row", grid.cells.take(5).all { it.top == grid.cells[0].top })
        assertEquals(0, grid.at(grid.cells[0].centre))
        assertEquals(6, grid.at(grid.cells[6].centre))
        assertEquals("between and outside the cells: none", -1, grid.at(LensPoint(5f, 5f)))
    }

    @Test
    fun `on the top row the extra characters go below the key`() {
        val key = LensRect(400f, 0f, 500f, 100f)
        val grid = LensExtrasGrid.layout(3, key, 80f, 90f, 10f, area)
        assertEquals(key.bottom, grid.box.top, 0.01f)
        assertTrue(grid.cells.all { it.top >= key.bottom })
    }

    @Test
    fun `the extra characters stay inside the keys, narrower when the keys are narrow`() {
        val narrow = LensRect(0f, 0f, 300f, 600f)
        val grid = LensExtrasGrid.layout(5, LensRect(250f, 300f, 300f, 400f), 80f, 90f, 10f, narrow)
        assertTrue(grid.box.left >= 0f && grid.box.right <= 300f + 0.01f)
        assertEquals(56f, grid.cells[0].width, 0.01f)
    }

    @Test
    fun `the letters of many languages stay inside the keys of a 360dp phone`() {
        val keys = LensRect(0f, 0f, 360f, 260f)
        // Each letter row's first and last key, of ten across and of the large keys' seven.
        for (across in listOf(10, 7)) for (top in listOf(52f, 104f, 156f)) for (at in listOf(0, across - 1)) {
            val w = 360f / across
            val grid = LensExtrasGrid.layout(40, LensRect(at * w, top, (at + 1) * w, top + 48f), w, 48f, 4f, keys)
            assertTrue("$across $top $at: ${grid.box}", grid.box.left >= 0f && grid.box.right <= 360.01f && grid.box.top >= 0f && grid.box.bottom <= 260.01f)
            assertTrue("a finger's width: ${grid.cells[0].width}", grid.cells[0].width >= 32f)
            assertEquals((0 until 40).toList(), grid.cells.map { grid.at(it.centre) })
        }
    }

    @Test
    fun `no extra characters, no cells`() {
        assertEquals(emptyList<LensRect>(), LensExtrasGrid.layout(0, LensRect(0f, 0f, 1f, 1f), 80f, 90f, 10f, area).cells)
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
