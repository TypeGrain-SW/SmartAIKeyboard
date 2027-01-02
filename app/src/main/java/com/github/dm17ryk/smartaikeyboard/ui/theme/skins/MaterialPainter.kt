package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import kotlin.math.min
import kotlin.math.roundToInt

/** A small set of surface samples shared by all keys. Size is quantised in reference pixels,
 * independent of screen density. The shader, matrix and fastener paints belong to the key. */
internal class MaterialPainter(
    private val material: CapEffect.Material,
    seed: Int,
    private val density: Float,
) {
    private val variant = (seed xor (seed ushr 16)) and 15
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var width = -1
    private var height = -1
    private val screw = material.finish == Finish.BRASS
    private val fastener = if (screw || material.finish == Finish.STEEL) Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val colors = if (screw) intArrayOf(0xFFFFFFE2.toInt(), 0xFFFFCF52.toInt(), 0xFF784310.toInt(), 0xFF361904.toInt())
            else intArrayOf(0xFFFFFFFF.toInt(), 0xFFB5C8DB.toInt(), 0xFF374656.toInt(), 0xFF070D17.toInt())
        shader = RadialGradient(-0.32f, -0.35f, 1.35f, colors, null, Shader.TileMode.CLAMP)
    } else null
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (screw) 0xFF4C2906.toInt() else 0xFF0B1017.toInt() }

    /** Whether a key pressed [a] and [b] of the way looks the same. */
    fun pressedAlike(a: Float, b: Float): Boolean = pressAlpha(a) == pressAlpha(b)

    /** How strong the texture is on a key pressed [press] of the way, 0..255. */
    private fun pressAlpha(press: Float): Int = 255 - (press.coerceIn(0f, 1f) * 85).toInt()

    fun draw(canvas: Canvas, face: Path, box: RectF, press: Float) {
        if (box.isEmpty) return
        val w = sampleSize(box.width(), 480)
        val h = sampleSize(box.height(), 192)
        if (w != width || h != height) {
            width = w
            height = h
            val key = Sample(material, w, h, variant)
            val tile = tiles.get(key) ?: key.render().also { tiles.put(key, it) }
            paint.shader = BitmapShader(tile, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        matrix.setScale(box.width() / w, box.height() / h)
        matrix.postTranslate(box.left, box.top)
        paint.shader?.setLocalMatrix(matrix)
        // Let the moving, pressed face show through the texture.
        paint.alpha = pressAlpha(press)
        canvas.drawPath(face, paint)
        val dome = fastener ?: return
        if (screw && box.width() < box.height() * 0.92f) return
        val radius = min(1.9f * density, min(box.width(), box.height()) * 0.07f)
        val inset = radius * 2.15f
        for (i in 0..3) {
            canvas.save()
            canvas.translate(if (i and 1 == 0) box.left + inset else box.right - inset,
                if (i < 2) box.top + inset else box.bottom - inset)
            canvas.scale(radius, radius)
            canvas.drawCircle(0f, 0.08f, 1.18f, shadow)
            canvas.drawCircle(0f, 0f, 1f, dome)
            if (screw) {
                canvas.rotate((variant * 41 + i * 67).toFloat())
                canvas.drawRect(-0.95f, -0.14f, 0.95f, 0.14f, shadow)
            }
            canvas.restore()
        }
    }

    private fun sampleSize(px: Float, limit: Int) = (px * 3f / density / 8f).roundToInt().coerceIn(1, limit / 8) * 8

    private data class Sample(val material: CapEffect.Material, val w: Int, val h: Int, val variant: Int) {
        fun render(): Bitmap {
            val pixels = MaterialTextures.render(material, w, h, 516 + variant * 1777)
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }
    }

    private companion object {
        val tiles = object : LruCache<Sample, Bitmap>(4 * 1024 * 1024) {
            override fun sizeOf(key: Sample, value: Bitmap) = value.byteCount
        }
    }
}
