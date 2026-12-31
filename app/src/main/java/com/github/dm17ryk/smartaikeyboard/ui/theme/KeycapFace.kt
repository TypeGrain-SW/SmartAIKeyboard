package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.max

/** Fills or strokes the keycap's face with a paint: its rounded rectangle, or a skin's outline (#494). */
internal fun interface FacePart {
    fun draw(canvas: Canvas, paint: Paint)
}

/**
 * The shading of a keycap's face from its [KeyShape.surface] (a dish, a dome, gloss), split out of
 * [KeycapDrawable]. The shader is built once per face size; a press only moves the face, so the shader
 * follows it by a translation instead of being rebuilt on every frame.
 */
internal class FaceShading(private val shape: KeyShape, private val palette: KeyPalette, private val density: Float) {
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var surface: Shader? = null
    private var surfaceLeft = Float.NaN
    private var surfaceW = 0f
    private var surfaceH = 0f
    private var surfaceTop = 0f
    private val surfaceBase = Matrix()
    private val surfaceMatrix = Matrix()

    /** A new size: the shader is built again on the next draw. */
    fun reset() { surfaceLeft = Float.NaN }

    /**
     * The shape's shading and gloss over [face] (corners [r]), drawn through [part]. None on a background's
     * glass keys (see [KeyPalette.glass]): their legends are made readable on the glass alone. [clip] is a
     * skin's outline, which the gloss keeps inside; null for the rounded rectangle. The gloss is drawn at
     * [alpha], the face's own (a clear face's gloss is as clear).
     */
    fun draw(canvas: Canvas, face: RectF, r: Float, part: FacePart, clip: Path?, alpha: Int) {
        if (palette.glass) return
        surfaceShader(face)?.let { shade.shader = it; part.draw(canvas, shade) }
        if (shape.surface == Surface.GLOSS) drawGloss(canvas, face, r, clip, alpha)
    }

    private fun surfaceShader(face: RectF): Shader? {
        if (moved(face.left, surfaceLeft) || moved(face.width(), surfaceW) || moved(face.height(), surfaceH)) {
            surfaceLeft = face.left
            surfaceW = face.width()
            surfaceH = face.height()
            surfaceTop = face.top
            surfaceBase.reset()
            surface = build(face)
        }
        val s = surface ?: return null
        surfaceMatrix.set(surfaceBase)
        surfaceMatrix.postTranslate(0f, face.top - surfaceTop)
        s.setLocalMatrix(surfaceMatrix)
        return s
    }

    /** True when a cached size no longer fits: more than half a pixel off (rounding during a press is not a change), or never set (NaN). */
    private fun moved(now: Float, cached: Float) = !(abs(now - cached) < 0.5f)

    private fun build(face: RectF): Shader? {
        val dark = ColorUtils.setAlphaComponent(palette.side, 0x50)
        val clear = ColorUtils.setAlphaComponent(palette.top, 0)
        val light = 0x33FFFFFF
        return when (shape.surface) {
            Surface.FLAT, Surface.GLOSS -> null
            Surface.GLASS -> {
                // An ellipse fitted to the face, so a pill-shaped dome darkens all round its edge.
                surfaceBase.setScale(1f, face.height() / face.width(), face.centerX(), face.centerY())
                RadialGradient(face.centerX(), face.centerY(), face.width() * 0.55f,
                    intArrayOf(clear, clear, dark), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
            }
            Surface.CYLINDRICAL ->
                LinearGradient(0f, face.top, 0f, face.bottom, intArrayOf(dark, clear, clear), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            Surface.SPHERICAL ->
                RadialGradient(face.centerX(), face.centerY(), max(face.width(), face.height()) * 0.6f,
                    intArrayOf(dark, clear), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            Surface.CONVEX ->
                LinearGradient(0f, face.top, 0f, face.bottom, intArrayOf(light, clear, dark), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
    }

    private fun drawGloss(canvas: Canvas, face: RectF, r: Float, clip: Path?, alpha: Int) {
        rect.set(face.left + density, face.top + density, face.right - density, face.top + face.height() * 0.5f)
        gloss.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0x73FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        gloss.alpha = alpha
        if (clip == null) canvas.drawRoundRect(rect, r, r, gloss) else {
            // A skin's outline (#494): the gloss is the upper half of the face, inside it.
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(rect, gloss)
            canvas.restore()
        }
        gloss.shader = null
    }
}

/**
 * Light washed over a keycap's face from one of its edges (#48, #161): the neighbours' reflections and
 * the key light, through an alpha-only ramp so the paint gives the color. Nothing is allocated while
 * drawing: the shader is placed by a matrix.
 *
 * Without [alphaHolds] (see [PaintAlpha]) the paint stays opaque and the color's alpha is in the bitmap: its
 * row N is the ramp at alpha N, and the matrix lays the row of the color's alpha over the whole face.
 */
internal class FaceRamps(private val alphaHolds: Boolean = PaintAlpha.HOLDS) {
    private val ramp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var washShader: Shader? = null
    private var glowShader: Shader? = null
    private val rampMatrix = Matrix()
    private val rampValues = FloatArray(9)

    /** The reflection ramp ([Reflections.wash]). */
    val wash: Shader get() = washShader ?: BitmapShader(if (alphaHolds) WASH_RAMP else WASH_LEVELS, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { washShader = it }

    /** The key light ramp ([KeyLights.glow]). */
    val glow: Shader get() = glowShader ?: BitmapShader(if (alphaHolds) GLOW_RAMP else GLOW_LEVELS, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { glowShader = it }

    /** Fills [face] with [color] through [shader], running from the [side] edge inwards over [reach] px. */
    fun draw(canvas: Canvas, shader: Shader, side: Int, reach: Float, color: Int, face: RectF, part: FacePart) {
        val k = reach / RAMP_PX
        val v = rampValues
        v.fill(0f)
        v[Matrix.MPERSP_2] = 1f
        // The ramp runs along the bitmap's x; its single row, or a sliver of the row at the color's alpha, is
        // stretched across the face.
        val span = if (alphaHolds) 1f else ROW_SPAN
        val row = if (alphaHolds) 0f else (color ushr 24) + 0.5f - ROW_SPAN / 2
        val w = face.width() / span
        val h = face.height() / span
        when (side) {
            Reflections.LEFT -> { v[Matrix.MSCALE_X] = k; v[Matrix.MTRANS_X] = face.left; v[Matrix.MSCALE_Y] = h; v[Matrix.MTRANS_Y] = face.top - row * h }
            Reflections.RIGHT -> { v[Matrix.MSCALE_X] = -k; v[Matrix.MTRANS_X] = face.right; v[Matrix.MSCALE_Y] = h; v[Matrix.MTRANS_Y] = face.top - row * h }
            Reflections.TOP -> { v[Matrix.MSKEW_X] = w; v[Matrix.MTRANS_X] = face.left - row * w; v[Matrix.MSKEW_Y] = k; v[Matrix.MTRANS_Y] = face.top }
            else -> { v[Matrix.MSKEW_X] = w; v[Matrix.MTRANS_X] = face.left - row * w; v[Matrix.MSKEW_Y] = -k; v[Matrix.MTRANS_Y] = face.bottom }
        }
        rampMatrix.setValues(v)
        shader.setLocalMatrix(rampMatrix)
        ramp.shader = shader
        ramp.color = if (alphaHolds) color else PaintAlpha.opaque(color)
        part.draw(canvas, ramp)
    }

    companion object {
        const val RAMP_PX = 64

        /** How much of its row the face takes from a bitmap of levels: little, so the rows next to it stay out. */
        private const val ROW_SPAN = 0.25f

        /** Reflection profile ([Reflections.wash]), which the corner symbols' colors count on. */
        val WASH_RAMP: Bitmap by lazy { ramp(Reflections::wash) }
        /** Key light profile ([KeyLights.glow]), which the legend colors count on. */
        val GLOW_RAMP: Bitmap by lazy { ramp(KeyLights::glow) }

        /** The two ramps at every alpha, 16 KB each: made only where the paint's alpha does not hold. */
        private val WASH_LEVELS: Bitmap by lazy { levels(Reflections::wash) }
        private val GLOW_LEVELS: Bitmap by lazy { levels(KeyLights::glow) }

        /** A [RAMP_PX] x 1 alpha-only bitmap of [profile] (0..1 along it); drawn, it takes the paint's color. */
        private fun ramp(profile: (Float) -> Float): Bitmap = bitmap(1) { i, _ -> step(profile, i) }

        /** A [RAMP_PX] x 256 one: row N is [ramp] at alpha N. */
        private fun levels(profile: (Float) -> Float): Bitmap =
            bitmap(256) { i, alpha -> PaintAlpha.times(step(profile, i), alpha) }

        private fun step(profile: (Float) -> Float, i: Int) = (profile(i / (RAMP_PX - 1f)).coerceIn(0f, 1f) * 255).toInt()

        private fun bitmap(rows: Int, alpha: (Int, Int) -> Int): Bitmap {
            val px = IntArray(RAMP_PX * rows) { i -> (alpha(i % RAMP_PX, i / RAMP_PX) shl 24) or 0x00FFFFFF }
            val argb = Bitmap.createBitmap(px, RAMP_PX, rows, Bitmap.Config.ARGB_8888)
            return argb.extractAlpha().also { argb.recycle() }
        }
    }
}
