package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key outlines (#494): every one stays in its key's cell, and a seeded one is the key's own and stable. */
class OutlineGeometryTest {
    /** A letter key, a tall narrow one, the space bar and a tiny one (a collapsing keyboard). */
    private val boxes = listOf(
        floatArrayOf(0f, 0f, 96f, 140f),
        floatArrayOf(10f, 20f, 50f, 160f),
        floatArrayOf(4f, 6f, 520f, 130f),
        floatArrayOf(0f, 0f, 3f, 2f),
    )

    @Test
    fun `every outline stays inside its cell`() {
        for (o in KeyOutline.entries) for (b in boxes) for (seed in listOf(0, 7, -91, "q".hashCode())) {
            val (l, t, r, bt) = b.toList()
            when (val s = OutlineGeometry.shape(o, l, t, r, bt, 0.2f, seed)) {
                is OutlineShape.RoundBox -> {
                    assertTrue("$o $seed: ${s.left}..${s.right} in $l..$r", s.left >= l - EPS && s.right <= r + EPS)
                    assertTrue("$o $seed: ${s.top}..${s.bottom} in $t..$bt", s.top >= t - EPS && s.bottom <= bt + EPS)
                    assertTrue("$o: corners fit", s.rx <= (s.right - s.left) / 2f + EPS && s.ry <= (s.bottom - s.top) / 2f + EPS)
                }
                is OutlineShape.Polygon -> s.points.toList().chunked(2).forEach { (x, y) ->
                    assertTrue("$o $seed: ($x, $y) in $l, $t, $r, $bt", x in l - EPS..r + EPS && y in t - EPS..bt + EPS)
                }
            }
        }
    }

    @Test
    fun `the box a legend may use lies inside the outline`() {
        val inner = FloatArray(4)
        // The rounded rectangle's box is the whole face: the keycap keeps its own rule for its corners.
        for (o in KeyOutline.entries - KeyOutline.ROUNDED) for (b in boxes.take(3)) for (seed in listOf(1, 2, 3, 99)) {
            val (l, t, r, bt) = b.toList()
            OutlineGeometry.innerBox(o, l, t, r, bt, inner, seed)
            assertTrue("$o: inner box is not empty", inner[2] > inner[0] && inner[3] > inner[1])
            val shape = OutlineGeometry.shape(o, l, t, r, bt, 0.2f, seed)
            // Its corners are on or inside the outline: tested half a pixel in, as a corner may lie on the edge.
            val (x0, y0, x1, y1) = listOf(inner[0] + HALF, inner[1] + HALF, inner[2] - HALF, inner[3] - HALF)
            for ((x, y) in listOf(x0 to y0, x1 to y0, x0 to y1, x1 to y1)) {
                assertTrue("$o seed $seed: ($x, $y) is outside", inside(shape, x, y))
            }
        }
    }

    @Test
    fun `a seeded outline is the same for the same key and differs between keys`() {
        for (o in KeyOutline.entries.filter { it.seeded }) {
            val a = OutlineGeometry.shape(o, 0f, 0f, 96f, 140f, 0.2f, "q".hashCode())
            assertEquals(o.name, a, OutlineGeometry.shape(o, 0f, 0f, 96f, 140f, 0.2f, "q".hashCode()))
            assertNotEquals(o.name, a, OutlineGeometry.shape(o, 0f, 0f, 96f, 140f, 0.2f, "w".hashCode()))
        }
    }

    @Test
    fun `the other outlines do not depend on the key`() {
        for (o in KeyOutline.entries.filterNot { it.seeded }) {
            assertEquals(o.name, OutlineGeometry.shape(o, 0f, 0f, 96f, 140f, 0.2f, 1), OutlineGeometry.shape(o, 0f, 0f, 96f, 140f, 0.2f, 2))
        }
    }

    @Test
    fun `the rounded outline is the keycap's own rounded rectangle`() {
        val s = OutlineGeometry.shape(KeyOutline.ROUNDED, 0f, 0f, 96f, 140f, 0.18f, 0) as OutlineShape.RoundBox
        assertEquals(96f * 0.18f, s.rx, EPS)
        assertEquals(s.rx, s.ry, EPS)
    }

    @Test
    fun `a circle key that is wide becomes a pill and keeps its width`() {
        val s = OutlineGeometry.shape(KeyOutline.CIRCLE, 0f, 0f, 520f, 120f, 0.2f, 0) as OutlineShape.RoundBox
        assertEquals(0f, s.left, EPS)
        assertEquals(520f, s.right, EPS)
        assertEquals(60f, s.rx, EPS)
    }

    @Test
    fun `a bauble letter stays a circle however wide its cell, its other keys are circle keys`() {
        // A phone turned sideways: letters about 1.7 times as wide as tall (#535).
        val s = OutlineGeometry.shape(KeyOutline.BAUBLE, 0f, 0f, 170f, 100f, 0.2f, 0) as OutlineShape.RoundBox
        assertEquals(100f, s.right - s.left, EPS)
        assertEquals(85f, (s.left + s.right) / 2f, EPS)
        assertEquals(50f, s.rx, EPS)
        for (role in listOf(KeyRole.LETTER, KeyRole.DIGIT, KeyRole.PUNCT)) assertEquals(KeyOutline.BAUBLE, KeyOutline.BAUBLE.forRole(role))
        for (role in listOf(KeyRole.SPACE, KeyRole.SHIFT, KeyRole.ENTER)) assertEquals(KeyOutline.CIRCLE, KeyOutline.BAUBLE.forRole(role))
        assertEquals(KeyOutline.ORB, KeyOutline.ORB.forRole(KeyRole.SPACE))
    }

    @Test
    fun `an outline saved by a newer version reads as the rounded one`() {
        assertEquals(KeyOutline.ROUNDED, KeyOutline.byName("STARBURST"))
        assertEquals(KeyOutline.ROUNDED, KeyOutline.byName(null))
        assertEquals(KeyOutline.HEX_FLAT, KeyOutline.byName("HEX_FLAT"))
    }

    @Test
    fun `the seeded numbers are stable from one version to the next`() {
        val r = SeededRandom(42)
        val first = List(3) { r.next() }
        assertEquals(first, SeededRandom(42).let { s -> List(3) { s.next() } })
        first.forEach { assertTrue(it in 0f..1f) }
    }

    /** Whether ([x], [y]) is inside [s], or within a pixel of its edge. */
    private fun inside(s: OutlineShape, x: Float, y: Float): Boolean = when (s) {
        is OutlineShape.RoundBox -> {
            val cx = x.coerceIn(s.left + s.rx, s.right - s.rx)
            val cy = y.coerceIn(s.top + s.ry, s.bottom - s.ry)
            val dx = (x - cx) / s.rx.coerceAtLeast(EPS)
            val dy = (y - cy) / s.ry.coerceAtLeast(EPS)
            x in s.left - 1f..s.right + 1f && y in s.top - 1f..s.bottom + 1f && (dx * dx + dy * dy <= 1.05f)
        }
        // The smooth curve of a blob lies inside its polygon; the box is tested against the polygon.
        is OutlineShape.Polygon -> OutlineGeometry.inPolygon(s.points, x, y)
    }

    private companion object {
        const val EPS = 0.01f
        const val HALF = 0.5f
    }
}
