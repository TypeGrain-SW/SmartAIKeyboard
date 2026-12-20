package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The deck textures of #613: light through water, caramel silk, soft sheens, water drops and a vignette. */
internal object BeautyDecks {
    private const val TAU = (2 * PI).toFloat()

    /**
     * Light through rippling water ([DeckTexture.CAUSTICS]): thin bright lines of [DeckLook.ink] where two
     * fields of smooth noise, [scalePx] and a finer one, cross their middle.
     */
    fun caustics(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s1 = max(4f, scalePx)
        val s2 = s1 * FINE_SCALE
        for (y in 0 until h) for (x in 0 until w) {
            val a = ridge(smooth(x / s1, y / s1, look.seed)).pow(SHARP)
            val b = ridge(smooth(x / s2, y / s2, look.seed + 1)).pow(SHARP_FINE) * FINE_SHARE
            val c = (a + b).coerceAtMost(1f)
            if (c > MIN_SHARE) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * c)
        }
    }

    /**
     * Silk ([DeckTexture.SILK]): broad bands flowing down to the right, [scalePx] being about a third of a
     * band's width, with finer bands and strands along them. The deck runs from its own blend in the folds
     * to [DeckLook.ink] on the crests, its red rising first, then its green, then its blue: warm midtones,
     * as caramel or bronze silk shows.
     */
    fun silk(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val u = max(8f, scalePx)
        val ink = look.ink
        for (y in 0 until h) for (x in 0 until w) {
            val p = x / (u * SILK_X) + y / (u * SILK_Y) + SILK_WARP * smooth(x / (u * SILK_NOISE), y / (u * SILK_NOISE), look.seed)
            val broad = (0.5f + 0.5f * sin(TAU * p)).pow(4)
            val fine = (0.5f + 0.5f * sin(TAU * (p * FINE_BANDS + FINE_PHASE))).pow(10)
            val strands = sin(TAU * (p * STRANDS + STRAND_WARP * smooth(x / (u * STRAND_NOISE), y / (u * STRAND_NOISE), look.seed + 3)))
            val v = (BROAD_SHARE * broad + FINE_BAND_SHARE * fine + STRAND_SHARE * strands * (STRAND_BASE + broad)).coerceIn(0f, 1f)
            val i = y * w + x
            val base = px[i]
            val warm = (base and -0x1000000) or
                (channel(base, ink, 16, v.pow(RED_CURVE)) shl 16) or
                (channel(base, ink, 8, v.pow(GREEN_CURVE)) shl 8) or
                channel(base, ink, 0, v.pow(BLUE_CURVE))
            px[i] = DeckTextures.mix(base, warm, look.amount) or (base and -0x1000000)
        }
    }

    /**
     * Soft diagonal sheens ([DeckTexture.SHEEN]): a few bands of [DeckLook.ink] across the deck, leaning
     * left as they go down, their places and widths by the seed and their edges [scalePx] soft: light on a
     * lacquered or glass surface.
     */
    fun sheen(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val soft = max(1f, scalePx)
        val rng = SeededRandom(look.seed)
        val n = SHEEN_MIN + (rng.next() * (SHEEN_MAX - SHEEN_MIN + 1)).toInt().coerceAtMost(SHEEN_MAX - SHEEN_MIN)
        val from = FloatArray(n)
        val to = FloatArray(n)
        val strength = FloatArray(n)
        for (k in 0 until n) {
            from[k] = w * (SHEEN_START + SHEEN_SPAN * rng.next())
            to[k] = from[k] + w * (SHEEN_NARROW + (SHEEN_WIDE - SHEEN_NARROW) * rng.next())
            strength[k] = SHEEN_WEAK + (1f - SHEEN_WEAK) * rng.next()
        }
        for (y in 0 until h) {
            val lean = y * SHEEN_SLOPE
            for (x in 0 until w) {
                val at = x + lean
                var share = 0f
                for (k in 0 until n) {
                    val c = ((at - from[k]) / soft + 0.5f).coerceIn(0f, 1f) * ((to[k] - at) / soft + 0.5f).coerceIn(0f, 1f)
                    share += c * strength[k]
                }
                if (share > 0f) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * share.coerceAtMost(1f))
            }
        }
    }

    /**
     * Water drops on the deck ([DeckTexture.DROPS]): beads up to [scalePx] in radius scattered by the seed,
     * each a faint body of [DeckLook.ink] with a dark rim, a shadow below and to the right and a bright dot.
     */
    fun drops(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(1.5f, scalePx)
        val count = max(1, (w * h / (s * s * DROP_SPACING)).toInt())
        val rng = SeededRandom(look.seed)
        repeat(count) {
            val x = rng.next() * w
            val y = rng.next() * h
            val r = s * (DROP_MIN + (1f - DROP_MIN) * rng.next())
            DeckTextures.disc(px, w, h, x + r * 0.25f, y + r * 0.4f, r, DROP_SHADOW, look.amount)
            DeckTextures.disc(px, w, h, x, y, r, look.ink, look.amount * DROP_BODY)
            DeckExtras.ring(px, w, h, x, y, r - r * 0.08f, max(0.4f, r * 0.08f), DROP_RIM, look.amount)
            DeckTextures.disc(px, w, h, x - r * 0.36f, y - r * 0.38f, max(0.7f, r * 0.28f), look.ink, look.amount)
        }
    }

    /** A vignette ([DeckTexture.VIGNETTE]): the deck darkened toward [DeckLook.ink] round its edges, most in its corners. */
    fun vignette(px: IntArray, w: Int, h: Int, look: DeckLook) {
        val cx = w / 2f
        val cy = h / 2f
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - cx) / cx
            val dy = (y - cy) / cy
            val d = (sqrt(dx * dx + dy * dy) / VIGNETTE_REACH).coerceAtMost(1f)
            if (d > 0f) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * d * d)
        }
    }

    /** Two octaves of [DeckTextures.noise]: smooth, with some finer detail, 0..1. */
    private fun smooth(x: Float, y: Float, seed: Int): Float =
        (DeckTextures.noise(x, y, seed) + 0.5f * DeckTextures.noise(x * 2.2f, y * 2.2f, seed + 101)) / 1.5f

    /** 1 where [n] is in its middle, 0 at its ends: lines along a noise field's middle. */
    private fun ridge(n: Float) = 1f - abs(n - 0.5f) * 2f

    /** Channel [shift] of [a] blended toward [b]'s by [t]. */
    private fun channel(a: Int, b: Int, shift: Int, t: Float): Int {
        val x = a ushr shift and 0xFF
        val y = b ushr shift and 0xFF
        return (x + (y - x) * t).toInt().coerceIn(0, 0xFF)
    }

    private const val FINE_SCALE = 0.62f
    private const val SHARP = 12f
    private const val SHARP_FINE = 14f
    private const val FINE_SHARE = 0.6f
    private const val MIN_SHARE = 0.004f

    /** Silk's bands: how far across and down one runs, and how much the noise bends them, in [scalePx]. */
    private const val SILK_X = 3f
    private const val SILK_Y = 1.73f
    private const val SILK_NOISE = 1.27f
    private const val SILK_WARP = 1.1f
    private const val FINE_BANDS = 2.3f
    private const val FINE_PHASE = 0.3f
    private const val STRANDS = 130f
    private const val STRAND_WARP = 6f
    private const val STRAND_NOISE = 0.2f
    private const val BROAD_SHARE = 0.8f
    private const val FINE_BAND_SHARE = 0.3f
    private const val STRAND_SHARE = 0.025f
    private const val STRAND_BASE = 0.3f
    /** How late each channel rises toward the ink: red first, blue last. */
    private const val RED_CURVE = 1.3f
    private const val GREEN_CURVE = 2.1f
    private const val BLUE_CURVE = 3.2f

    private const val SHEEN_MIN = 2
    private const val SHEEN_MAX = 4
    private const val SHEEN_START = 0.35f
    private const val SHEEN_SPAN = 0.8f
    private const val SHEEN_NARROW = 0.05f
    private const val SHEEN_WIDE = 0.2f
    private const val SHEEN_WEAK = 0.6f
    /** How far a sheen leans left for each pixel down. */
    private const val SHEEN_SLOPE = 0.6f

    private const val DROP_SPACING = 440f
    private const val DROP_MIN = 0.4f
    private const val DROP_BODY = 0.25f
    private const val DROP_SHADOW = 0x30000000
    private const val DROP_RIM = 0x50000000

    /** How far out the vignette is full, as a share of the way from the middle to an edge's middle. */
    private const val VIGNETTE_REACH = 1.35f
}
