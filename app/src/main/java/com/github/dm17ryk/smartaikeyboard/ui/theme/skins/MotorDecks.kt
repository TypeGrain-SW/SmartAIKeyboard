package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The deck textures of #608: carbon fibre and pebbled leather. Each paints over the deck's blend
 * ([DeckLook.top] to [DeckLook.bottom]) once, when the deck is drawn.
 */
internal object MotorDecks {

    /**
     * Carbon fibre in a two-by-two twill: tows [scalePx] wide, each lit along its middle toward
     * [DeckLook.ink] and dark where it dips under its neighbour; the tows running across catch more light
     * than the ones running down, so the weave shows.
     */
    fun carbon(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(MIN_TOW, scalePx)
        for (y in 0 until h) {
            val cy = y / s
            val j = floor(cy).toInt()
            val fy = cy - j
            for (x in 0 until w) {
                val cx = x / s
                val i = floor(cx).toInt()
                val fx = cx - i
                val across = ((i + j) and TWILL_MASK) < TWILL_OVER
                val side = if (across) fy else fx
                val along = if (across) fx else fy
                val lit = sin(side * PI.toFloat()).pow(TOW_SHARP) * (DIP + (1f - DIP) * sin(along * PI.toFloat()))
                val t = lit * if (across) 1f else DOWN_LIGHT
                DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * t)
            }
        }
    }

    /**
     * Pebbled leather: grains about [scalePx] across, creased toward [DeckLook.ink] where they meet and a
     * little toward it round their edges, mottled over wider patches.
     */
    fun leather(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(MIN_GRAIN, scalePx)
        for (y in 0 until h) for (x in 0 until w) {
            val gx = x / s
            val gy = y / s
            val ix = floor(gx).toInt()
            val iy = floor(gy).toInt()
            // The nearest and second nearest grain centres: a crease runs where they are about as far.
            var d1 = Float.MAX_VALUE
            var d2 = Float.MAX_VALUE
            for (j in iy - 1..iy + 1) for (i in ix - 1..ix + 1) {
                val ex = gx - (i + jitter(i, j, look.seed))
                val ey = gy - (j + jitter(j, i, look.seed + 1))
                val d = sqrt(ex * ex + ey * ey)
                if (d < d1) { d2 = d1; d1 = d } else if (d < d2) d2 = d
            }
            val crease = (1f - (d2 - d1) / CREASE).coerceIn(0f, 1f)
            val mottle = DeckTextures.cloud(x / (s * MOTTLE), y / (s * MOTTLE), look.seed)
            val t = CREASE_SHARE * crease * crease + EDGE_SHARE * d1.coerceAtMost(1f) + MOTTLE_SHARE * mottle
            DeckTextures.blendAt(px, y * w + x, look.ink, look.amount * t.coerceIn(0f, 1f))
        }
    }

    /** Where in its cell the grain [i], [j] sits, 0.1..0.9 of the way, the same every time for [seed]. */
    private fun jitter(i: Int, j: Int, seed: Int): Float {
        var n = i * HASH_X + j * HASH_Y + seed * HASH_SEED
        n = (n shl HASH_SHIFT) xor n
        val r = (n * (n * n * HASH_A + HASH_B) + HASH_C) and Int.MAX_VALUE
        return JITTER_MIN + (1f - 2f * JITTER_MIN) * (r % HASH_RANGE) / HASH_RANGE.toFloat()
    }

    /** The narrowest tow and grain, in px. */
    private const val MIN_TOW = 3f
    private const val MIN_GRAIN = 3f
    /** A two-by-two twill: of every four cells along a row, two run across, shifted by one each row. */
    private const val TWILL_MASK = 3
    private const val TWILL_OVER = 2
    /** How sharply a tow's light falls off toward its edges, and how lit it stays where it dips under. */
    private const val TOW_SHARP = 0.7f
    private const val DIP = 0.55f
    /** How much light the tows running down catch, against the ones running across. */
    private const val DOWN_LIGHT = 0.5f
    /** How wide a crease is, in a grain's size; how strong the crease, the grain's edge and the mottling are. */
    private const val CREASE = 0.22f
    private const val CREASE_SHARE = 0.6f
    private const val EDGE_SHARE = 0.18f
    private const val MOTTLE_SHARE = 0.32f
    /** How much wider the mottled patches are than a grain. */
    private const val MOTTLE = 14f
    private const val JITTER_MIN = 0.1f
    private const val HASH_X = 374761393
    private const val HASH_Y = 668265263
    private const val HASH_SEED = 1274126177
    private const val HASH_SHIFT = 13
    private const val HASH_A = 15731
    private const val HASH_B = 789221
    private const val HASH_C = 1376312589
    private const val HASH_RANGE = 1024
}
