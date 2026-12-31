package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Light and rim textures where a paint's alpha does not weaken an alpha-only shader (#1139): their paint is
 * opaque there, and the picture is the one the paint's alpha gives elsewhere.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaintAlphaTest {
    private val face = RectF(10f, 10f, 110f, 90f)

    @Test
    @Config(sdk = [30])
    fun `on Android 11 the color's alpha is not left to the paint`() = assertEquals(false, PaintAlpha.HOLDS)

    @Test
    @Config(sdk = [35])
    fun `on Android 15 the light is drawn as ever`() = assertEquals(true, PaintAlpha.HOLDS)

    @Test
    fun `a wash and a glow look the same with an opaque paint, from every side and at every strength`() {
        for (side in 0..3) for (alpha in listOf(1, 0x20, 0x3C, 0x80, 0xFF)) for (glow in listOf(false, true)) {
            val color = (alpha shl 24) or 0xC2410C
            fun drawn(holds: Boolean) = picture { canvas ->
                val ramps = FaceRamps(holds)
                ramps.draw(canvas, if (glow) ramps.glow else ramps.wash, side, 70f, color, face) { c, paint ->
                    if (!holds) assertEquals("the paint is opaque", 255, paint.alpha)
                    c.drawRoundRect(face, 6f, 6f, paint)
                }
            }
            assertSame("side $side alpha $alpha glow $glow", drawn(true), drawn(false))
        }
    }

    @Test
    fun `the wash at the edge is the color mixed in by its alpha`() {
        val ramps = FaceRamps(false)
        val edge = picture { ramps.draw(it, ramps.wash, Reflections.LEFT, 70f, 0x3CC2410C, face) { c, p -> c.drawRect(face, p) } }
            .getPixel(10, 50)
        assertTrue("%08X".format(edge), diff(ThemeColors.mix(FACE, 0xFFC2410C.toInt(), 0x3C / 255f), edge) <= 3)
    }

    @Test
    fun `streaks and patina look the same with an opaque paint`() {
        for (finish in listOf(RimFinish.MATTE, RimFinish.WORN)) for (metal in listOf(Metal.COPPER, Metal.entries.first())) {
            var textures = 0
            fun drawn(holds: Boolean): Bitmap {
                val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
                val canvas = object : Canvas(bitmap) {
                    override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
                        if (!holds && paint.shader is BitmapShader) { textures++; assertEquals("$finish", 255, paint.alpha) }
                        super.drawRoundRect(rect, rx, ry, paint)
                    }
                }
                RimPainter(metal, finish, 2f, holds).apply { seed = 7 }.drawWall(canvas, face, 6f)
                return bitmap
            }
            assertSame("$finish $metal", drawn(true), drawn(false))
            assertEquals("$finish drew its texture", 1, textures)
        }
    }

    private fun picture(draw: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { it.eraseColor(FACE); draw(Canvas(it)) }

    private fun assertSame(what: String, a: Bitmap, b: Bitmap) {
        val off = IntArray(256)
        for (y in 0 until H) for (x in 0 until W) off[diff(a.getPixel(x, y), b.getPixel(x, y))]++
        val most = off.indexOfLast { it > 0 }
        assertTrue("$what: a channel is $most off; pixels by difference ${off.take(most + 1)}", most <= SLACK)
    }

    private fun diff(a: Int, b: Int) = (0..24 step 8).maxOf { abs((a ushr it and 0xFF) - (b ushr it and 0xFF)) }

    private companion object {
        const val W = 120
        const val H = 100
        const val FACE = 0xFF3A3A37.toInt()
        /** Rounding: the alpha is rounded once in the bitmap instead of once in the paint. */
        const val SLACK = 3
    }
}
