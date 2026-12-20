package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/** The deck textures of #607: burl wood and a teak deck of planks. */
internal object CockpitDecks {
    private const val TAU = (2 * PI).toFloat()

    /**
     * Burl wood ([DeckTexture.BURL]): a swirling figure, its blotches about [scalePx] across, light in
     * [DeckLook.ink] on the crests of wavy rings round them and deep in the blend between, with dark knots
     * here and there.
     */
    fun burl(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(4f, scalePx)
        for (y in 0 until h) for (x in 0 until w) {
            val qx = x / s
            val qy = y / s
            // The figure swirls: its field is read at places pushed about by two slower fields.
            val wx = qx + BURL_WARP * (DeckTextures.noise(qx * BURL_SLOW, qy * BURL_SLOW, look.seed + 1) - 0.5f)
            val wy = qy + BURL_WARP * (DeckTextures.noise(qx * BURL_SLOW, qy * BURL_SLOW, look.seed + 2) - 0.5f)
            val v = DeckTextures.cloud(wx, wy, look.seed)
            val ring = 0.5f + 0.5f * sin(TAU * v * BURL_RINGS)
            val knot = ((DeckTextures.noise(qx * BURL_KNOTS, qy * BURL_KNOTS, look.seed + 3) - KNOT_FROM) / (1f - KNOT_FROM)).coerceIn(0f, 1f)
            val share = (BURL_BASE + (1f - BURL_BASE) * ring * ring * (BURL_FLAT + (1f - BURL_FLAT) * v)) * (1f - knot)
            DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * share)
        }
    }

    /**
     * A teak deck ([DeckTexture.TEAK]): planks [scalePx] wide running down the deck, each its own shade, with
     * fine grain along it, laid end to end in staggered lengths, and dark caulking of [DeckLook.ink] between
     * them. The blend is the lightest plank; every plank, its grain and the caulking darken toward the ink.
     */
    fun teak(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val p = max(6f, scalePx)
        val caulk = max(1f, p * CAULK)
        val length = p * PLANK_LENGTH
        val planks = (w / p).toInt() + 2
        val rng = SeededRandom(look.seed)
        val tone = FloatArray(planks) { PLANK_DARK * rng.next() }
        val shift = FloatArray(planks) { length * rng.next() }
        for (y in 0 until h) for (x in 0 until w) {
            val k = floor(x / p).toInt().coerceIn(0, planks - 1)
            val fx = x - k * p
            // Where along its plank the pixel is, and the next plank's piece past a butt joint.
            val along = (y + shift[k]) % length
            val piece = floor((y + shift[k]) / length).toInt()
            val seam = fx < caulk || along < caulk
            val share = if (seam) {
                1f
            } else {
                val shade = tone[k] + PIECE_DARK * ((piece * PIECE_STEP + k) % PIECE_KINDS) / PIECE_KINDS
                val warp = GRAIN_WARP * DeckTextures.noise(x / (p * GRAIN_X), y / (p * GRAIN_Y), look.seed + k)
                val g = 0.5f + 0.5f * sin(TAU * (fx / (p * GRAIN) + warp))
                // A little darker along both sides of a seam, as a plank's worn edge.
                val edge = ((caulk * EDGE_REACH - minOf(fx - caulk, p - fx, along - caulk)) / (caulk * EDGE_REACH)).coerceIn(0f, 1f)
                shade + GRAIN_DARK * g * g * g + EDGE_DARK * edge
            }
            DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * share.coerceAtMost(1f))
        }
    }

    /** Burl: how far the slow fields push the figure, in blotches, and how slow they are. */
    private const val BURL_WARP = 2.4f
    private const val BURL_SLOW = 0.45f
    /** How many rings a blotch of the figure has from its darkest to its lightest. */
    private const val BURL_RINGS = 6f
    /** How dense the knots are, and from how high in their field one shows. */
    private const val BURL_KNOTS = 1.9f
    private const val KNOT_FROM = 0.8f
    /** The ink's share between the rings, and how much of a ring's light does not follow the figure. */
    private const val BURL_BASE = 0.12f
    private const val BURL_FLAT = 0.35f

    /** Teak: the caulking's width and a plank's length, as shares of a plank's width. */
    private const val CAULK = 0.09f
    private const val PLANK_LENGTH = 6.5f
    /** How much darker a plank may be than the lightest, and its pieces' own steps of shade. */
    private const val PLANK_DARK = 0.3f
    private const val PIECE_DARK = 0.12f
    private const val PIECE_STEP = 3
    private const val PIECE_KINDS = 5
    /** The grain: lines about this share of a plank's width apart, bent by noise this many lines over this length. */
    private const val GRAIN = 0.11f
    private const val GRAIN_WARP = 1.6f
    private const val GRAIN_X = 0.6f
    private const val GRAIN_Y = 4f
    private const val GRAIN_DARK = 0.14f
    /** How far a plank's worn edge reaches, in caulking widths, and how much darker it is at the seam. */
    private const val EDGE_REACH = 1.5f
    private const val EDGE_DARK = 0.18f
}
