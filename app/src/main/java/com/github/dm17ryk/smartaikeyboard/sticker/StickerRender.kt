package com.github.dm17ryk.smartaikeyboard.sticker

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The border around a sticker. */
enum class Edge { NONE, WHITE, COLOR }

/**
 * How a cut becomes a sticker (#541): a die-cut [edge] of [edgePx] pixels in white or [edgeColor],
 * and a soft [shadow] from 0 (none) to 1 (the darkest) falling down and to the right.
 */
data class StickerLook(
    val edge: Edge = Edge.WHITE,
    val edgeColor: Int = WHITE,
    val edgePx: Int = 6,
    val shadow: Float = 0.3f,
) {
    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}

/**
 * A finished sticker: ARGB [pixels] of [width] x [height], see-through around the object. [left] and
 * [top] tell where the kept box's top-left corner landed, past the edge and shadow room.
 */
class Sticker(val pixels: IntArray, val width: Int, val height: Int, val left: Int, val top: Int)

/** Turns a picture and its [CutMask] into a [Sticker]. Pure Kotlin on pixel arrays. */
object StickerRender {
    /** The darkest a shadow gets, at [StickerLook.shadow] 1. */
    private const val SHADOW_ALPHA = 0.5f
    private const val SHADOW_BLUR_MIN = 3
    private const val DIAGONAL = 1.4142135f

    /** The sticker, or null when nothing is kept. */
    fun render(pixels: IntArray, mask: CutMask, look: StickerLook): Sticker? {
        val box = mask.bounds() ?: return null
        val edgePx = if (look.edge == Edge.NONE) 0 else max(0, look.edgePx)
        val hasShadow = look.shadow > 0f
        val offset = if (hasShadow) max(SHADOW_BLUR_MIN, edgePx / 2 + 2) else 0
        val blur = if (hasShadow) max(SHADOW_BLUR_MIN, edgePx / 2) else 0
        val left = edgePx + max(0, blur - offset)
        val top = left
        val right = edgePx + offset + blur
        val boxW = box[2] - box[0] + 1
        val boxH = box[3] - box[1] + 1
        val w = left + boxW + right
        val h = top + boxH + right

        // The picture's kept pixels, placed in the sticker.
        val picture = IntArray(w * h)
        for (y in 0 until boxH) for (x in 0 until boxW) {
            val sx = box[0] + x
            val sy = box[1] + y
            if (mask.at(sx, sy) != 0) picture[(top + y) * w + left + x] = pixels[sy * mask.width + sx]
        }

        // The edge: every pixel within edgePx of a kept one, softened on its last pixel.
        val edgeAlpha = FloatArray(w * h)
        if (edgePx > 0) {
            val dist = distances(picture, w, h)
            for (i in edgeAlpha.indices) edgeAlpha[i] = (edgePx + 0.5f - dist[i]).coerceIn(0f, 1f)
        }
        val edgeColor = (if (look.edge == Edge.COLOR) look.edgeColor else StickerLook.WHITE) or OPAQUE

        val shadow = if (hasShadow) shadowAlpha(picture, edgeAlpha, w, h, offset, blur, look.shadow) else null

        val out = IntArray(w * h)
        for (i in out.indices) {
            var under = 0
            if (shadow != null) under = withAlpha(0, shadow[i])
            if (edgeAlpha[i] > 0f) under = over(withAlpha(edgeColor, edgeAlpha[i]), under)
            out[i] = over(picture[i], under)
        }
        return Sticker(out, w, h, left, top)
    }

    /** For each pixel, about how far the nearest kept pixel is (two-pass chamfer distance). */
    private fun distances(picture: IntArray, w: Int, h: Int): FloatArray {
        val far = (w + h).toFloat()
        val d = FloatArray(w * h) { if (picture[it] ushr 24 != 0) 0f else far }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            var v = d[i]
            if (x > 0) v = min(v, d[i - 1] + 1f)
            if (y > 0) {
                v = min(v, d[i - w] + 1f)
                if (x > 0) v = min(v, d[i - w - 1] + DIAGONAL)
                if (x < w - 1) v = min(v, d[i - w + 1] + DIAGONAL)
            }
            d[i] = v
        }
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
            val i = y * w + x
            var v = d[i]
            if (x < w - 1) v = min(v, d[i + 1] + 1f)
            if (y < h - 1) {
                v = min(v, d[i + w] + 1f)
                if (x < w - 1) v = min(v, d[i + w + 1] + DIAGONAL)
                if (x > 0) v = min(v, d[i + w - 1] + DIAGONAL)
            }
            d[i] = v
        }
        return d
    }

    /** The sticker's outline moved down and right by [offset] and blurred by [blur]: 0..1 per pixel. */
    private fun shadowAlpha(picture: IntArray, edgeAlpha: FloatArray, w: Int, h: Int, offset: Int, blur: Int, strength: Float): FloatArray {
        val shape = FloatArray(w * h)
        for (y in 0 until h - offset) for (x in 0 until w - offset) {
            val i = y * w + x
            val a = max(edgeAlpha[i], (picture[i] ushr 24) / 255f)
            if (a > 0f) shape[(y + offset) * w + x + offset] = a
        }
        val blurred = boxBlur(shape, w, h, blur)
        val peak = strength.coerceIn(0f, 1f) * SHADOW_ALPHA
        for (i in blurred.indices) blurred[i] *= peak
        return blurred
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val span = 2f * r + 1f
        val across = FloatArray(w * h)
        for (y in 0 until h) {
            var sum = 0f
            for (x in -r..r) sum += src.getOrZero(x, y, w, h)
            for (x in 0 until w) {
                across[y * w + x] = sum / span
                sum += src.getOrZero(x + r + 1, y, w, h) - src.getOrZero(x - r, y, w, h)
            }
        }
        val out = FloatArray(w * h)
        for (x in 0 until w) {
            var sum = 0f
            for (y in -r..r) sum += across.getOrZero(x, y, w, h)
            for (y in 0 until h) {
                out[y * w + x] = sum / span
                sum += across.getOrZero(x, y + r + 1, w, h) - across.getOrZero(x, y - r, w, h)
            }
        }
        return out
    }

    private fun FloatArray.getOrZero(x: Int, y: Int, w: Int, h: Int): Float =
        if (x in 0 until w && y in 0 until h) this[y * w + x] else 0f

    private const val OPAQUE = 0xFF shl 24

    private fun withAlpha(color: Int, alpha: Float): Int =
        ((alpha.coerceIn(0f, 1f) * 255f).roundToInt() shl 24) or (color and 0xFFFFFF)

    /** [top] drawn over [bottom], both with straight (not premultiplied) alpha. */
    private fun over(top: Int, bottom: Int): Int {
        val ta = top ushr 24
        if (ta == 255) return top
        val ba = bottom ushr 24
        if (ta == 0) return bottom
        if (ba == 0) return top
        val t = ta / 255f
        val b = ba / 255f * (1f - t)
        val a = t + b
        fun mix(shift: Int): Int =
            (((top shr shift and 0xFF) * t + (bottom shr shift and 0xFF) * b) / a).roundToInt().coerceIn(0, 255) shl shift
        return ((a * 255f).roundToInt() shl 24) or mix(16) or mix(8) or mix(0)
    }
}
