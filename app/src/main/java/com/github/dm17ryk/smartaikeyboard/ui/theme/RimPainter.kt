package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import java.util.Random
import kotlin.math.abs

/**
 * Paints the metal wall and rim of a round key ([KeyShape.rimmed]) in [metal] with [finish] (#435).
 * Every shader is built once per key size and follows a press by a matrix, so typing allocates nothing.
 * [RimFinish.THEME] draws exactly what the round keys always drew. Without [alphaHolds] (see [PaintAlpha]) the
 * alpha of the streaks' and the patina's color is in their bitmaps and their paint is opaque.
 */
internal class RimPainter(
    private val metal: Metal,
    private val finish: RimFinish,
    private val density: Float,
    private val alphaHolds: Boolean = PaintAlpha.HOLDS,
) {

    private val tones = shades(metal, finish)

    /** The metal's highlight, body and shadow after the finish (see [shades]). */
    val light: Int = tones[0]
    val mid: Int = tones[1]
    val dark: Int = tones[2]

    /**
     * Which key this is (its key code or label): picks the patina of a [RimFinish.WORN] key, so each
     * key keeps its own spots on every redraw.
     */
    var seed: Int = 0
        set(value) {
            if (field != value) { field = value; wallTexture.drop(); capTexture.drop() }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlay = Paint(Paint.ANTI_ALIAS_FLAG)
    private val texture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val edgeRect = RectF()

    private var wallShader: Shader? = null
    private var wallBand: Shader? = null
    private var wallLeft = Float.NaN
    private var wallW = 0f

    private var rimShader: Shader? = null
    private var rimBand: Shader? = null
    private var edgeShader: Shader? = null
    private var rimLeft = Float.NaN
    private var rimW = 0f
    private var rimH = 0f
    /** Where the cap's top was when the rim's shaders were built: they follow the press by [rimMatrix]. */
    private var rimTop = 0f
    private val rimMatrix = Matrix()
    /** How far the rim's shaders are moved now; NaN until they have a matrix. */
    private var rimDy = Float.NaN

    /** Brushed streaks or patina: one shader for the wall and one for the cap, each with its own matrix. */
    private val wallTexture = Texture()
    private val capTexture = Texture()

    /** Sizes changed (new bounds): the shaders are built again on the next draw. */
    fun reset() {
        wallLeft = Float.NaN
        rimLeft = Float.NaN
    }

    /** The wall: a cylinder lit from the upper left, so the shine runs down its left third. */
    fun drawWall(canvas: Canvas, wall: RectF, r: Float) {
        if (moved(wall.left, wallLeft) || moved(wall.width(), wallW)) {
            wallLeft = wall.left
            wallW = wall.width()
            // Three stops at most: gradients with more stops crashed the Android emulator's renderer
            // when the keyboard started (cold) with these keys.
            val (colors, peak) = when (finish) {
                RimFinish.GLOSSY -> intArrayOf(dark, mid, dark) to 0.34f
                RimFinish.MATTE -> intArrayOf(dark, light, dark) to 0.4f
                else -> intArrayOf(dark, light, dark) to 0.34f
            }
            wallShader = LinearGradient(wall.left, 0f, wall.right, 0f, colors, floatArrayOf(0f, peak, 1f), Shader.TileMode.CLAMP)
            wallBand = if (finish != RimFinish.GLOSSY) null else
                LinearGradient(wall.left + wall.width() * 0.2f, 0f, wall.left + wall.width() * 0.36f, 0f,
                    intArrayOf(clear(light), ColorUtils.setAlphaComponent(light, 0xF2), clear(light)), floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP)
        }
        paint.shader = wallShader
        canvas.drawRoundRect(wall, r, r, paint)
        wallBand?.let { overlay.shader = it; canvas.drawRoundRect(wall, r, r, overlay) }
        wallTexture.draw(canvas, wall, r)
    }

    /** The rim: the metal catching the light on its upper-left edge, [half] being half the cap's height. */
    fun drawRim(canvas: Canvas, cap: RectF, r: Float, half: Float) {
        if (moved(cap.left, rimLeft) || moved(cap.width(), rimW) || moved(cap.height(), rimH)) {
            rimLeft = cap.left
            rimW = cap.width()
            rimH = cap.height()
            rimTop = cap.top
            buildRim(cap, half)
            rimDy = Float.NaN
        }
        // The shaders follow the press; their matrix is set only when the cap has moved since.
        val dy = cap.top - rimTop
        if (dy != rimDy) {
            rimDy = dy
            rimMatrix.setTranslate(0f, dy)
            rimShader?.setLocalMatrix(rimMatrix)
            rimBand?.setLocalMatrix(rimMatrix)
            edgeShader?.setLocalMatrix(rimMatrix)
        }
        paint.shader = rimShader
        canvas.drawRoundRect(cap, r, r, paint)
        rimBand?.let {
            overlay.shader = it
            canvas.drawRoundRect(cap, r, r, overlay)
        }
        capTexture.draw(canvas, cap, r)
        edgeShader?.let {
            // A thin line along the outer edge: a mirror's bright rim, or old metal rubbed bright.
            edge.shader = it
            edge.strokeWidth = density
            edgeRect.set(cap)
            edgeRect.inset(density / 2f, density / 2f)
            val er = (r - density / 2f).coerceAtLeast(0f)
            canvas.drawRoundRect(edgeRect, er, er, edge)
        }
    }

    private fun buildRim(cap: RectF, half: Float) {
        val x0 = cap.left
        val y0 = cap.top
        val x1 = cap.left + half
        val y1 = cap.bottom
        val peak = if (finish == RimFinish.GLOSSY) 0.4f else 0.5f
        rimShader = LinearGradient(x0, y0, x1, y1, intArrayOf(light, mid, dark), floatArrayOf(0f, peak, 1f), Shader.TileMode.CLAMP)
        fun at(t: Float, a: Float, b: Float) = a + (b - a) * t
        rimBand = if (finish != RimFinish.GLOSSY) null else
            LinearGradient(at(0.1f, x0, x1), at(0.1f, y0, y1), at(0.28f, x0, x1), at(0.28f, y0, y1),
                intArrayOf(clear(WHITE), ColorUtils.setAlphaComponent(WHITE, 0xE6), clear(WHITE)), floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP)
        edgeShader = when (finish) {
            RimFinish.GLOSSY -> LinearGradient(0f, cap.top, 0f, cap.centerY(),
                ColorUtils.setAlphaComponent(WHITE, 0xB3), clear(WHITE), Shader.TileMode.CLAMP)
            // Rubbed where fingers and cloths touch most: the top, and a little the bottom.
            RimFinish.WORN -> LinearGradient(0f, cap.top, 0f, cap.bottom,
                intArrayOf(ColorUtils.setAlphaComponent(metal.light, 0xB0), clear(metal.light), ColorUtils.setAlphaComponent(metal.light, 0x60)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            else -> null
        }
    }

    /**
     * Brushed streaks (matte) or patina spots (worn) over one area, the wall or the cap; nothing for the
     * other finishes. Each area has its own shader, so the two never share a matrix within a frame, and
     * the matrix is set again only when the area has moved or changed size.
     */
    private inner class Texture {
        private var shader: Shader? = null
        private val matrix = Matrix()
        private var left = Float.NaN
        private var top = Float.NaN
        private var width = Float.NaN
        private var height = Float.NaN

        /** Forgets the shader (another key's patina): made again on the next draw. */
        fun drop() {
            shader = null
        }

        fun draw(canvas: Canvas, area: RectF, r: Float) {
            if (finish != RimFinish.MATTE && finish != RimFinish.WORN) return
            val s = shader ?: newShader().also { shader = it; left = Float.NaN }
            if (area.left != left || area.top != top || area.width() != width || area.height() != height) {
                left = area.left
                top = area.top
                width = area.width()
                height = area.height()
                if (finish == RimFinish.MATTE) {
                    matrix.setScale(1f, BRUSH_ROW_DP * density)
                    matrix.postTranslate(0f, top)
                } else {
                    matrix.setScale(width / PATINA_PX, height / PATINA_PX)
                    matrix.postTranslate(left, top)
                }
                s.setLocalMatrix(matrix)
            }
            texture.shader = s
            val color = if (finish == RimFinish.MATTE) BRUSH_COLOR else patinaColor(metal)
            texture.color = if (alphaHolds) color else PaintAlpha.opaque(color)
            canvas.drawRoundRect(area, r, r, texture)
        }

        private fun newShader(): Shader =
            if (finish == RimFinish.MATTE) BitmapShader(if (alphaHolds) BRUSHED else BRUSHED_FAINT, Shader.TileMode.CLAMP, Shader.TileMode.REPEAT)
            else BitmapShader(patinaOf(seed, faint = !alphaHolds), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    /** True when a cached size no longer fits: more than half a pixel off, or never set (NaN). */
    private fun moved(now: Float, cached: Float) = !(abs(now - cached) < 0.5f)

    companion object {
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val BLACK = 0xFF000000.toInt()
        /** What old metal goes toward: a dull grey-brown. */
        private const val TARNISH = 0xFF4A4334.toInt()
        /** Copper, brass and bronze turn green-blue (verdigris); the rest go dark. */
        private const val PATINA_ALPHA = 0xA0
        private const val VERDIGRIS = (PATINA_ALPHA shl 24) or 0x4F8C74
        private const val DARK_PATINA = (PATINA_ALPHA shl 24) or 0x2A251F
        private const val BRUSH_ALPHA = 0x38
        private const val BRUSH_COLOR = (BRUSH_ALPHA shl 24) or 0xFFFFFF
        private const val BRUSH_ROW_DP = 0.6f
        private const val BRUSH_ROWS = 64
        const val PATINA_PX = 16
        /** Patterns of patina: each key takes one by its [seed], the same on every draw. */
        const val PATINA_KINDS = 64

        /** The highlight, body and shadow [metal] is drawn in with [finish]; [RimFinish.THEME] keeps the metal's own. */
        fun shades(metal: Metal, finish: RimFinish): IntArray = when (finish) {
            RimFinish.THEME -> intArrayOf(metal.light, metal.mid, metal.dark)
            // A mirror: the shadow side deeper, so the bright band stands out sharply.
            RimFinish.GLOSSY -> intArrayOf(metal.light, metal.mid, ThemeColors.mix(metal.dark, BLACK, 0.25f))
            // Brushed: everything closer to the body colour.
            RimFinish.MATTE -> intArrayOf(ThemeColors.mix(metal.mid, metal.light, 0.5f), metal.mid, ThemeColors.mix(metal.mid, metal.dark, 0.6f))
            // Tarnished: a dull highlight, a body gone toward grey-brown, a darker shadow side.
            RimFinish.WORN -> intArrayOf(
                ThemeColors.mix(metal.mid, metal.light, 0.35f),
                ThemeColors.mix(metal.mid, TARNISH, 0.4f),
                ThemeColors.mix(metal.dark, BLACK, 0.35f),
            )
        }

        fun patinaColor(metal: Metal): Int =
            if (metal == Metal.COPPER || metal == Metal.BRASS || metal == Metal.BRONZE) VERDIGRIS else DARK_PATINA

        private fun clear(color: Int) = ColorUtils.setAlphaComponent(color, 0)

        /** A column of streaks of random strength; stretched across, it reads as brushed metal. */
        private val BRUSHED: Bitmap by lazy { brushed(255) }
        /** [BRUSHED] with the alpha of [BRUSH_COLOR] in it, for an opaque paint. */
        private val BRUSHED_FAINT: Bitmap by lazy { brushed(BRUSH_ALPHA) }

        private fun brushed(strength: Int): Bitmap {
            val random = Random(435)
            return alphaBitmap(1, BRUSH_ROWS, strength) { _, _ -> random.nextFloat().let { it * it } }
        }

        private val patterns = arrayOfNulls<Bitmap>(PATINA_KINDS)
        private val faintPatterns = arrayOfNulls<Bitmap>(PATINA_KINDS)

        /**
         * The patina pattern for [seed]: made once per pattern and kept, the same for the same seed. [faint]
         * has the alpha of [patinaColor] in it, for an opaque paint.
         */
        @Synchronized
        fun patinaOf(seed: Int, faint: Boolean = false): Bitmap {
            val kind = Math.floorMod(seed, PATINA_KINDS)
            val kept = if (faint) faintPatterns else patterns
            return kept[kind] ?: patinaPattern(kind, if (faint) PATINA_ALPHA else 255).also { kept[kind] = it }
        }

        /**
         * Soft blotches: random values on a coarse grid, blended across the [PATINA_PX] square and kept
         * where they are high, as spots of tarnish are on old metal.
         */
        fun patinaPattern(kind: Int, strength: Int = 255): Bitmap {
            val random = Random(kind * 7919L + 435L)
            val grid = 5
            val lattice = FloatArray(grid * grid) { random.nextFloat() }
            return alphaBitmap(PATINA_PX, PATINA_PX, strength) { x, y ->
                val gx = x / (PATINA_PX - 1f) * (grid - 1)
                val gy = y / (PATINA_PX - 1f) * (grid - 1)
                val ix = gx.toInt().coerceAtMost(grid - 2)
                val iy = gy.toInt().coerceAtMost(grid - 2)
                val fx = gx - ix
                val fy = gy - iy
                val top = lattice[iy * grid + ix] * (1 - fx) + lattice[iy * grid + ix + 1] * fx
                val bottom = lattice[(iy + 1) * grid + ix] * (1 - fx) + lattice[(iy + 1) * grid + ix + 1] * fx
                smoothstep(0.45f, 0.85f, top * (1 - fy) + bottom * fy)
            }
        }

        private fun smoothstep(from: Float, to: Float, v: Float): Float {
            val t = ((v - from) / (to - from)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }

        /** An alpha-only [w] x [h] bitmap of [alpha] (0..1) weakened to [strength] (0..255); drawn, it takes the paint's colour. */
        private fun alphaBitmap(w: Int, h: Int, strength: Int, alpha: (Int, Int) -> Float): Bitmap {
            val px = IntArray(w * h) { i ->
                val a = (alpha(i % w, i / w).coerceIn(0f, 1f) * 255).toInt()
                (PaintAlpha.times(a, strength) shl 24) or 0x00FFFFFF
            }
            val argb = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            return argb.extractAlpha().also { argb.recycle() }
        }
    }
}
