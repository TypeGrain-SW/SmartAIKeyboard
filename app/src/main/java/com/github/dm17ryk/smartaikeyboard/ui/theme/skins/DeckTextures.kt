package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Renders a [DeckLook] to pixels. Pure Kotlin, so it is tested on the JVM; the drawable caches the result. */
object DeckTextures {
    /** [look] as a [w] x [h] ARGB image, at [density] px per dp. Its [DeckLook.frame] is drawn by the drawable. */
    fun render(look: DeckLook, w: Int, h: Int, density: Float): IntArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val c = mix(look.top, look.bottom, if (h > 1) y / (h - 1f) else 0f)
            px.fill(c, y * w, y * w + w)
        }
        look.texture.paint(px, w, h, look, look.scaleDp * density)
        for (l in look.layers) {
            val layer = look.copy(texture = l.texture, ink = l.ink, scaleDp = l.scaleDp, amount = l.amount, seed = l.seed, layers = emptyList())
            l.texture.paint(px, w, h, layer, l.scaleDp * density)
        }
        look.glow?.let { glow(px, w, h, it) }
        return px
    }

    /** [a] blended toward [b] by [t] (0..1), every channel. */
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(shift: Int) = ((a ushr shift and 0xFF) + ((b ushr shift and 0xFF) - (a ushr shift and 0xFF)) * k).toInt() and 0xFF
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Pixel [i] blended toward [ink]'s color by [share] of its alpha; the pixel keeps its own alpha. */
    fun blendAt(px: IntArray, i: Int, ink: Int, share: Float) {
        val t = (ink ushr 24) / 255f * share.coerceIn(0f, 1f)
        if (t <= 0f) return
        val p = px[i]
        px[i] = (p and -0x1000000) or (mix(p, ink, t) and 0x00FFFFFF)
    }

    /** A soft-edged disc of [ink] at [share] of its alpha, centred at [cx], [cy] with radius [r]. */
    fun disc(px: IntArray, w: Int, h: Int, cx: Float, cy: Float, r: Float, ink: Int, share: Float) {
        val reach = r + 1f
        val x0 = max(0, (cx - reach).toInt()); val x1 = min(w - 1, (cx + reach).toInt())
        val y0 = max(0, (cy - reach).toInt()); val y1 = min(h - 1, (cy + reach).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val d = sqrt((x + 0.5f - cx) * (x + 0.5f - cx) + (y + 0.5f - cy) * (y + 0.5f - cy))
            val cover = (r + 0.5f - d).coerceIn(0f, 1f)
            if (cover > 0f) blendAt(px, y * w + x, ink, share * cover)
        }
    }

    /** A soft-edged line of [ink] from [x0], [y0] to [x1], [y1], [half] px either side of its middle. */
    fun segment(px: IntArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, half: Float, ink: Int, share: Float) {
        val reach = half + 1f
        val left = max(0, (min(x0, x1) - reach).toInt()); val right = min(w - 1, (max(x0, x1) + reach).toInt())
        val top = max(0, (min(y0, y1) - reach).toInt()); val bottom = min(h - 1, (max(y0, y1) + reach).toInt())
        val dx = x1 - x0
        val dy = y1 - y0
        val len2 = (dx * dx + dy * dy).coerceAtLeast(1e-3f)
        for (y in top..bottom) for (x in left..right) {
            val qx = x + 0.5f - x0
            val qy = y + 0.5f - y0
            val t = ((qx * dx + qy * dy) / len2).coerceIn(0f, 1f)
            val ex = qx - t * dx
            val ey = qy - t * dy
            val cover = (half + 0.5f - sqrt(ex * ex + ey * ey)).coerceIn(0f, 1f)
            if (cover > 0f) blendAt(px, y * w + x, ink, share * cover)
        }
    }

    /** A heart of [ink] [size] px across, centred at [cx], [cy] (the curve (x² + y² - 1)³ = x²y³). */
    fun heart(px: IntArray, w: Int, h: Int, cx: Float, cy: Float, size: Float, ink: Int, share: Float) {
        val r = size / 2f
        val x0 = max(0, (cx - r * 1.3f).toInt()); val x1 = min(w - 1, (cx + r * 1.3f).toInt())
        val y0 = max(0, (cy - r * 1.3f).toInt()); val y1 = min(h - 1, (cy + r * 1.3f).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val u = (x + 0.5f - cx) / r * 1.15f
            val v = -(y + 0.5f - cy) / r * 1.15f + 0.15f
            val a = u * u + v * v - 1f
            if (a * a * a - u * u * v * v * v <= 0f) blendAt(px, y * w + x, ink, share)
        }
    }

    /** Lattice value noise at [x], [y] (cells of 1), smooth between the cells: 0..1, the same for a [seed]. */
    fun noise(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val top = lerp(hash(ix, iy, seed), hash(ix + 1, iy, seed), sx)
        val bottom = lerp(hash(ix, iy + 1, seed), hash(ix + 1, iy + 1, seed), sx)
        return lerp(top, bottom, sy)
    }

    /** [noise] in [CLOUD_OCTAVES] octaves, each finer and weaker: cloudy blotches with smaller ones in them, 0..1. */
    fun cloud(x: Float, y: Float, seed: Int): Float {
        var sum = 0f
        var amp = 1f
        var total = 0f
        var k = 1f
        for (o in 0 until CLOUD_OCTAVES) {
            sum += amp * noise(x * k, y * k, seed + o * OCTAVE_SEED)
            total += amp
            amp *= 0.5f
            k *= OCTAVE_STEP
        }
        return sum / total
    }

    /** Whether [look] is one flat color: drawn without an image. */
    fun isFlat(look: DeckLook): Boolean =
        look.top == look.bottom && look.layers.isEmpty() && look.glow == null && look.frame == null && look.newYear == null &&
            (look.texture == DeckTexture.SOLID || look.texture == DeckTexture.GRADIENT || look.amount == 0f)

    private fun glow(px: IntArray, w: Int, h: Int, g: DeckGlow) {
        val cx = g.x * w
        val cy = g.y * h
        val reach = (g.radius * max(w, h)).coerceAtLeast(1f)
        for (y in 0 until h) for (x in 0 until w) {
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / reach
            if (d >= 1f) continue
            val a = (1f - d) * (1f - d)
            blendAt(px, y * w + x, g.color, a)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** A number 0..1 for the lattice point [x], [y] and [seed]: the same every time. */
    private fun hash(x: Int, y: Int, seed: Int): Float {
        var v = x * 374761393 + y * 668265263 + seed * 1442695041
        v = (v xor (v ushr 13)) * 1274126177
        v = v xor (v ushr 16)
        return (v and 0xFFFFFF) / 16777216f
    }

    private const val CLOUD_OCTAVES = 3
    private const val OCTAVE_STEP = 2.2f
    private const val OCTAVE_SEED = 101
}
