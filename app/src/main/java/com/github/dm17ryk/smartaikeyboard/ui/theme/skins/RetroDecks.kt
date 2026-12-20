package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The deck textures of #610: a pop-art halftone sunburst, crushed velvet, satin folds and frost ferns. Each
 * paints over the deck's blend ([DeckLook.top] to [DeckLook.bottom]) once, when the deck is drawn.
 */
internal object RetroDecks {

    /**
     * Halftone dots of [DeckLook.ink] on a 45-degree grid [scalePx] apart, only in every other ray of a
     * sunburst round a point below the middle, growing toward the edges: a comic page's printed burst.
     */
    fun halftone(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val c = max(4f, scalePx)
        val cx = w * BURST_X
        val cy = h * BURST_Y
        val far = max(w, h).toFloat()
        val ray = (2 * PI / BURST_RAYS).toFloat()
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x + y) / SQRT2
            val v = (x - y) / SQRT2
            val gu = (floor(u / c) + 0.5f) * c
            val gv = (floor(v / c) + 0.5f) * c
            val dx = (gu + gv) / SQRT2
            val dy = (gu - gv) / SQRT2
            var a = atan2(dy - cy, dx - cx) + BURST_TURN
            if (a < 0f) a += (2 * PI).toFloat()
            if (floor(a / ray).toInt() % 2 != 0) continue
            val reach = (hypot(dx - cx, dy - cy) / far * BURST_GROW).coerceIn(0f, 1f)
            val radius = c * (DOT_MIN + DOT_SPAN * reach)
            val d = hypot(u - gu, v - gv)
            val cover = (radius - d + 0.5f).coerceIn(0f, 1f)
            if (cover > 0f) DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * cover)
        }
    }

    /**
     * Crushed velvet: broad soft pile, [scalePx] across, lit where it turns, over a fine fibre grain, running
     * from the blend's dark ([DeckLook.top]) through [DeckLook.bottom] to [DeckLook.ink] and a little lighter.
     */
    fun velvet(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val big = max(8f, scalePx)
        val lit = DeckTextures.mix(look.ink, WHITE, VELVET_LIFT)
        for (y in 0 until h) for (x in 0 until w) {
            val broad = DeckTextures.cloud(x / big, y / big, look.seed)
            val middle = DeckTextures.cloud(x / (big * VELVET_MID), y / (big * VELVET_MID), look.seed + 1)
            val fibre = DeckTextures.noise(x / VELVET_FIBRE, y / VELVET_FIBRE, look.seed + 2)
            val v0 = VELVET_BROAD * broad + (1f - VELVET_BROAD) * middle
            val sheen = (1f - abs(v0 - SHEEN_AT) / SHEEN_WIDTH).coerceIn(0f, 1f).pow(SHEEN_POWER)
            val v = (VELVET_BASE * v0 + (1f - VELVET_BASE) * sheen + FIBRE_SHARE * (fibre - 0.5f)).coerceIn(0f, 1f)
            val col = ramp(v, look.top, look.bottom, look.ink, lit)
            val i = y * w + x
            px[i] = DeckTextures.mix(px[i], col, look.amount) or OPAQUE
        }
        shadeEdges(px, w, h, EDGE_SHARE)
    }

    /**
     * Satin in soft folds: long diagonal swells [scalePx] apart, bent by a slow noise, lit sharply on their
     * crests, from [DeckLook.top] in the folds through [DeckLook.bottom] to [DeckLook.ink] on the crests.
     */
    fun satin(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val u = max(8f, scalePx)
        val lit = DeckTextures.mix(look.ink, WHITE, SATIN_LIFT)
        for (y in 0 until h) for (x in 0 until w) {
            val n = DeckTextures.cloud(x / (u * SATIN_NOISE), y / (u * SATIN_NOISE), look.seed)
            val one = (0.5f + 0.5f * sin(TAU * (x / u + y / (u * SATIN_SLANT) + SATIN_WARP * n))).pow(SATIN_POWER)
            val two = (0.5f + 0.5f * sin(TAU * (x / (u * SATIN_SECOND) - y / (u * SATIN_SLANT2) + SATIN_WARP2 * n))).pow(SATIN_POWER2)
            val v = (SATIN_ONE * one + SATIN_TWO * two).coerceIn(0f, 1f)
            val col = ramp(v, look.top, look.bottom, look.ink, lit)
            val i = y * w + x
            px[i] = DeckTextures.mix(px[i], col, look.amount) or OPAQUE
        }
        shadeEdges(px, w, h, EDGE_SHARE)
    }

    /**
     * Frost ferns of [DeckLook.ink] growing in from the corners and the middle of the bottom edge, each
     * stem about [scalePx] long with two ranks of side shoots, fixed by the seed.
     */
    fun frost(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val rng = SeededRandom(look.seed)
        val roots = arrayOf(
            floatArrayOf(0f, 0f, FERN_TILT), floatArrayOf(w.toFloat(), 0f, (PI - FERN_TILT).toFloat()),
            floatArrayOf(0f, h.toFloat(), -FERN_TILT), floatArrayOf(w.toFloat(), h.toFloat(), (PI + FERN_TILT).toFloat()),
            floatArrayOf(w / 2f, h.toFloat(), FERN_UP),
        )
        for (root in roots) repeat(FERNS_PER_ROOT) {
            val a = root[2] + (rng.next() * 2f - 1f) * FERN_SPREAD
            val len = scalePx * (FERN_MIN + (1f - FERN_MIN) * rng.next())
            fern(px, w, h, root[0], root[1], a, len, FERN_DEPTH, rng, look)
        }
    }

    private fun fern(px: IntArray, w: Int, h: Int, x: Float, y: Float, a: Float, len: Float, depth: Int, rng: SeededRandom, look: DeckLook) {
        val ex = x + cos(a) * len
        val ey = y + sin(a) * len
        DeckTextures.segment(px, w, h, x, y, ex, ey, FERN_LINE + depth * FERN_LINE_STEP, look.ink, look.amount)
        if (depth <= 0) return
        for (k in 1 until FERN_SHOOTS) {
            val t = k / FERN_SHOOTS.toFloat()
            val sx = x + (ex - x) * t
            val sy = y + (ey - y) * t
            for (side in SIDES) {
                val turn = (FERN_ANGLE_MIN + (FERN_ANGLE_MAX - FERN_ANGLE_MIN) * rng.next()) * side
                fern(px, w, h, sx, sy, a + turn, len * FERN_SHRINK * (1.1f - t * 0.5f), depth - 1, rng, look)
            }
        }
    }

    /** The image darkened toward black round its edges, by up to [share] in the corners: cloth under a lamp. */
    private fun shadeEdges(px: IntArray, w: Int, h: Int, share: Float) {
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x + 0.5f) / w * 2f - 1f
            val dy = (y + 0.5f) / h * 2f - 1f
            val d = ((dx * dx + dy * dy) / 2f - EDGE_FREE).coerceAtLeast(0f) / (1f - EDGE_FREE)
            if (d > 0f) DeckTextures.blendAt(px, y * w + x, BLACK, share * d)
        }
    }

    /** [v] (0..1) along four colors: [a] at 0, [b] at [RAMP_B], [c] at [RAMP_C], [d] at 1. */
    private fun ramp(v: Float, a: Int, b: Int, c: Int, d: Int): Int = when {
        v < RAMP_B -> DeckTextures.mix(a, b, v / RAMP_B)
        v < RAMP_C -> DeckTextures.mix(b, c, (v - RAMP_B) / (RAMP_C - RAMP_B))
        else -> DeckTextures.mix(c, d, (v - RAMP_C) / (1f - RAMP_C))
    }

    private val SQRT2 = sqrt(2f)
    private const val TAU = (2 * PI).toFloat()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val OPAQUE = -0x1000000
    private const val BLACK = -0x1000000
    private const val EDGE_FREE = 0.15f
    private const val EDGE_SHARE = 0.55f
    private const val RAMP_B = 0.45f
    private const val RAMP_C = 0.8f

    private const val BURST_X = 0.5f
    private const val BURST_Y = 0.56f
    private const val BURST_RAYS = 16
    private const val BURST_TURN = 0.1f
    private const val BURST_GROW = 1.7f
    private const val DOT_MIN = 0.2f
    private const val DOT_SPAN = 0.42f

    private const val VELVET_LIFT = 0.3f
    private const val VELVET_MID = 0.27f
    private const val VELVET_FIBRE = 1.2f
    private const val VELVET_BROAD = 0.75f
    private const val VELVET_BASE = 0.6f
    private const val SHEEN_AT = 0.6f
    private const val SHEEN_WIDTH = 0.3f
    private const val SHEEN_POWER = 1.5f
    private const val FIBRE_SHARE = 0.12f

    private const val SATIN_LIFT = 0.35f
    private const val SATIN_NOISE = 0.62f
    private const val SATIN_SLANT = 2.6f
    private const val SATIN_WARP = 1.4f
    private const val SATIN_POWER = 5f
    private const val SATIN_SECOND = 0.45f
    private const val SATIN_SLANT2 = 1.67f
    private const val SATIN_WARP2 = 2.2f
    private const val SATIN_POWER2 = 8f
    private const val SATIN_ONE = 0.8f
    private const val SATIN_TWO = 0.35f

    private const val FERN_TILT = 0.6f
    private const val FERN_UP = -1.6f
    private const val FERNS_PER_ROOT = 3
    private const val FERN_SPREAD = 0.5f
    private const val FERN_MIN = 0.6f
    private const val FERN_DEPTH = 2
    private const val FERN_SHOOTS = 5
    private const val FERN_LINE = 0.3f
    private const val FERN_LINE_STEP = 0.25f
    private const val FERN_ANGLE_MIN = 0.84f
    private const val FERN_ANGLE_MAX = 1.12f
    private const val FERN_SHRINK = 0.34f
    private val SIDES = floatArrayOf(-1f, 1f)
}
