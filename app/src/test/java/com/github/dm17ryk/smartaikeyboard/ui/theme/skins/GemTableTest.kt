package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * A gem's table grows round the label (#663): whatever box the key reports, the table stays a whole octagon inside
 * the step and the stone; and a mechanical gem key builds its stone once, not on every frame of a press, and again
 * when its label changes (#768).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GemTableTest {

    @Test
    fun `the table stays inside the stone whatever the label`() {
        for (skin in Skins611.ALL) {
            val look = CapLook.of(skin.outline, skin.effects, KeyRole.LETTER, SEED, plainCap = true, outlines = skin.outlines)
                ?: error("${skin.id}: no look")
            val gems = GemCaps(look, DENSITY)
            for ((size, w, h) in SIZES) {
                for ((name, box) in boxes(w, h)) {
                    val rings = gems.ringsFor(w, h, box)
                    assertNotNull("${skin.id} $size $name", rings)
                    checkRings("${skin.id} $size $name", rings!!)
                }
            }
        }
    }

    @Test
    fun `a press on a mechanical gem key builds the stone once`() {
        val canvas = Canvas(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888))
        for (skin in Skins611.ALL) {
            val style = KeyboardStyle().withSkin(skin).copy(mechanical = true)
            val cap = style.keycap(style.theme.letter, DENSITY, KeyRole.LETTER, "q".hashCode())
            cap.setBounds(0, 0, W, H)
            // A wide, tall label (as Щ on Large keys) and the box of its two forms (#669).
            cap.setLegendInk(-40f, -50f, 44f, 52f)
            cap.setLegendExtent(-42f, -56f, 46f, 52f)
            cap.draw(canvas)
            assertEquals("${skin.id}: the first draw builds the stone", 1, cap.gemBuilds)
            val face = RectF()
            for (step in (0..STEPS) + (STEPS downTo 0)) {
                cap.holdPressed(step / STEPS.toFloat(), W, H, face)
                cap.draw(canvas)
            }
            assertEquals("${skin.id}: a press and its release build nothing", 1, cap.gemBuilds)
            // Another label (a smaller letter, Shift off): its table grows round the new box, so the stone is built again.
            cap.setLegendInk(-20f, -24f, 22f, 26f)
            cap.setLegendExtent(-22f, -28f, 24f, 26f)
            cap.draw(canvas)
            assertEquals("${skin.id}: a new label builds the stone once more", 2, cap.gemBuilds)
            // Shift on and off again: both stones are kept (#1203).
            repeat(2) {
                cap.setLegendInk(-40f, -50f, 44f, 52f); cap.setLegendExtent(-42f, -56f, 46f, 52f); cap.draw(canvas)
                cap.setLegendInk(-20f, -24f, 22f, 26f); cap.setLegendExtent(-22f, -28f, 24f, 26f); cap.draw(canvas)
            }
            assertEquals("${skin.id}: the labels it had before build nothing", 2, cap.gemBuilds)
        }
    }

    /** Every ring a whole octagon, nothing NaN, the table inside the step and the step inside the stone. */
    private fun checkRings(what: String, rings: Array<FloatArray>) {
        assertEquals(what, 3, rings.size)
        for ((i, ring) in rings.withIndex()) {
            assertTrue("$what ring $i: ${ring.toList()}", ring.all { it.isFinite() })
            assertTrue("$what ring $i turned inside out: ${ring.toList()}", convex(ring))
        }
        assertTrue("$what: the step leaves the stone", inside(rings[1], rings[0]))
        assertTrue("$what: the table leaves the step", inside(rings[2], rings[1]))
        assertTrue("$what: the table leaves the stone", inside(rings[2], rings[0]))
    }

    /** Whether the octagon turns the same way (clockwise, y down) at every corner, with some area. */
    private fun convex(p: FloatArray): Boolean {
        val n = p.size / 2
        var area = 0f
        for (i in 0 until n) {
            val j = (i + 1) % n
            val k = (i + 2) % n
            val turn = (p[2 * j] - p[2 * i]) * (p[2 * k + 1] - p[2 * j + 1]) - (p[2 * j + 1] - p[2 * i + 1]) * (p[2 * k] - p[2 * j])
            if (turn < -EPS) return false
            area += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1]
        }
        return area > 0f
    }

    /** Whether every corner of [inner] lies inside (or on) the convex, clockwise [outer]. */
    private fun inside(inner: FloatArray, outer: FloatArray): Boolean {
        val n = outer.size / 2
        for (v in 0 until inner.size / 2) {
            val x = inner[2 * v]; val y = inner[2 * v + 1]
            for (i in 0 until n) {
                val j = (i + 1) % n
                val ex = outer[2 * j] - outer[2 * i]; val ey = outer[2 * j + 1] - outer[2 * i + 1]
                if (ex == 0f && ey == 0f) continue
                if (ex * (y - outer[2 * i + 1]) - ey * (x - outer[2 * i]) < -EPS * (abs(ex) + abs(ey))) return false
            }
        }
        return true
    }

    private fun abs(f: Float) = kotlin.math.abs(f)

    /** Label boxes, px from the face's middle, on a face [w] x [h]. */
    private fun boxes(w: Float, h: Float) = listOf(
        "no label" to RectF(),
        "a dot" to RectF(-1f, -1f, 1f, 1f),
        "off centre" to RectF(w * 0.1f, -h * 0.1f, w * 0.35f, h * 0.3f),
        "off centre past the stone" to RectF(w * 0.4f, h * 0.4f, w * 0.9f, h * 0.9f),
        "wider than the stone" to RectF(-w * 0.7f, -h * 0.1f, w * 0.7f, h * 0.1f),
        "taller than the stone" to RectF(-w * 0.1f, -h * 0.7f, w * 0.1f, h * 0.7f),
        "larger than the face" to RectF(-w, -h, w, h),
        "low and wide" to RectF(-w * 0.45f, h * 0.05f, w * 0.45f, h * 0.45f),
    )

    private companion object {
        const val DENSITY = 3f
        const val SEED = 7
        const val W = 105
        const val H = 150
        const val STEPS = 8
        const val EPS = 1e-3f
        /** A letter key, a wide one, and a very small one (a narrow key in a short row). */
        val SIZES = listOf(
            Triple("letter", W.toFloat(), H.toFloat()),
            Triple("wide", 360f, 150f),
            Triple("very small", 42f, 54f),
        )
    }
}
