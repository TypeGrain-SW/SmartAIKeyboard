package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What a skin draws behind its keys (#494): a vertical blend from [top] to [bottom] (the same color for a
 * solid deck) with a [texture] in [ink] over it. [scaleDp] is the texture's size (line spacing, cell or
 * star spacing), [amount] (0..1) how strong it is, and [seed] picks a grain's or a starfield's own pattern.
 */
data class DeckLook(
    val top: Int,
    val bottom: Int = top,
    val texture: DeckTexture = DeckTexture.SOLID,
    val ink: Int = 0,
    val scaleDp: Float = 8f,
    val amount: Float = 0.5f,
    val seed: Int = 1,
) {
    /** The deck's middle color, for what is drawn on a plain deck color (the strip, the panels). */
    val middle: Int get() = DeckTextures.mix(top, bottom, 0.5f)
}

/**
 * The textures a deck can have, generated in code (no image files). Each paints over the blend in [paint].
 * A new texture (wood, parchment, stone, glitter...) is a new entry here with its own [paint]; stored by
 * name, so never rename one.
 */
enum class DeckTexture {
    SOLID { override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = Unit },
    GRADIENT { override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) = Unit },

    /** Thin horizontal lines, [DeckLook.scaleDp] apart: a CRT screen. */
    SCANLINES {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val period = max(2, scalePx.toInt())
            val line = max(1, period / 3)
            for (y in 0 until h) {
                if (y % period >= line) continue
                for (x in 0 until w) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount)
            }
        }
    },

    /** A square grid of thin lines, [DeckLook.scaleDp] apart: graph paper, a blueprint. */
    GRID {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val period = max(3, scalePx.toInt())
            for (y in 0 until h) for (x in 0 until w) {
                if (x % period == 0 || y % period == 0) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount)
            }
        }
    },

    /** The edges of hexagonal cells [DeckLook.scaleDp] across. */
    HONEYCOMB {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(3f, scalePx) // a cell's circumradius
            val dx = SQRT3 * s
            val dy = 1.5f * s
            for (y in 0 until h) {
                val row = (y / dy).toInt()
                for (x in 0 until w) {
                    // The nearest and second nearest cell centres: the pixel is on an edge where they are about as far.
                    var d1 = Float.MAX_VALUE
                    var d2 = Float.MAX_VALUE
                    for (r in row - 1..row + 1) {
                        val off = if (r and 1 == 1) dx / 2f else 0f
                        val col = ((x - off) / dx).toInt()
                        for (c in col - 1..col + 1) {
                            val ex = x - (c * dx + off)
                            val ey = y - r * dy
                            val d = sqrt(ex * ex + ey * ey)
                            if (d < d1) { d2 = d1; d1 = d } else if (d < d2) d2 = d
                        }
                    }
                    if (d2 - d1 < EDGE_PX) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * (1f - (d2 - d1) / EDGE_PX))
                }
            }
        }
    },

    /** Fine noise toward [DeckLook.ink], different in every pixel: brushed or cast metal, concrete. */
    GRAIN {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val rng = SeededRandom(look.seed)
            for (i in px.indices) DeckTextures.blendAt(px, i, look.ink, look.amount * rng.next())
        }
    },

    /** Small dots of [DeckLook.ink] scattered by the seed, about one per [DeckLook.scaleDp] square times 8: a starfield. */
    STARS {
        override fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
            val s = max(2f, scalePx)
            val count = (w * h / (s * s * STAR_SPACING)).toInt()
            val rng = SeededRandom(look.seed)
            repeat(count) {
                val cx = rng.next() * w
                val cy = rng.next() * h
                val r = s * (STAR_MIN + (STAR_MAX - STAR_MIN) * rng.next())
                val a = look.amount * (0.3f + 0.7f * rng.next())
                DeckTextures.disc(px, w, h, cx, cy, r, look.ink, a)
            }
        }
    };

    /** Paints the texture over [px] (a [w] x [h] ARGB image, already the blend), [scalePx] being [DeckLook.scaleDp] in pixels. */
    abstract fun paint(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float)

    companion object {
        fun byName(name: String?): DeckTexture = entries.firstOrNull { it.name == name } ?: SOLID
        private const val SQRT3 = 1.7320508f
        /** How wide a honeycomb edge is, in px of the difference between the two nearest centres. */
        private const val EDGE_PX = 1.6f
        private const val STAR_SPACING = 8f
        private const val STAR_MIN = 0.03f
        private const val STAR_MAX = 0.09f
    }
}

/** Renders a [DeckLook] to pixels. Pure Kotlin, so it is tested on the JVM; the drawable caches the result. */
object DeckTextures {
    /** [look] as a [w] x [h] ARGB image, at [density] px per dp. */
    fun render(look: DeckLook, w: Int, h: Int, density: Float): IntArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val c = mix(look.top, look.bottom, if (h > 1) y / (h - 1f) else 0f)
            px.fill(c, y * w, y * w + w)
        }
        look.texture.paint(px, w, h, look, look.scaleDp * density)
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

    /** Whether [look] is one flat color: drawn without an image. */
    fun isFlat(look: DeckLook): Boolean =
        look.top == look.bottom && (look.texture == DeckTexture.SOLID || look.texture == DeckTexture.GRADIENT || look.amount == 0f)
}
