package com.github.dm17ryk.smartaikeyboard.ui.theme

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Light reflected between keys (#48), like light on plastic: a colored or lit key casts a soft wash of
 * its color onto the keys next to it, strongest on the side facing it and fading with distance.
 *
 * Pure math on flat arrays: [map] is built once per layout; [shine] runs once per lighting frame
 * and allocates nothing.
 */
object Reflections {
    /** Sides of a key, as indices into a key's four reflection colors. */
    const val LEFT = 0
    const val TOP = 1
    const val RIGHT = 2
    const val BOTTOM = 3

    /** How far a reflection reaches, edge to edge, in key heights. */
    const val REACH_KEYS = 1.5f
    /** Strongest wash at the edge of a key at 100% strength, as alpha 0..1. */
    const val MAX_ALPHA = 0.8f
    /** How much a colored (not lit) key such as Enter casts, at full color. */
    private const val SURFACE_GLOW = 0.75f

    /** Which keys light which, with how much per side; see [map]. */
    class Map(
        val count: Int,
        /** Key j's neighbours are entries start[j] until start[j + 1]. */
        val start: IntArray,
        /** The neighbour casting light. */
        val from: IntArray,
        /** Per entry, four weights (one per side): falloff times the side's share. */
        val weight: FloatArray,
    )

    /** 1 for touching keys, falling smoothly to 0 at [reach]; [gap] is the edge-to-edge distance. */
    fun falloff(gap: Float, reach: Float): Float {
        if (reach <= 0f || gap >= reach) return 0f
        val t = 1f - max(0f, gap) / reach
        return t * t
    }

    /**
     * Shares of light on each side of a key whose lit neighbour lies in direction ([dx], [dy]) from it
     * (screen axes: +x right, +y down), written to [out] at [offset]; they add up to 1.
     */
    fun sides(dx: Float, dy: Float, out: FloatArray, offset: Int) {
        val len2 = dx * dx + dy * dy
        for (s in 0..3) out[offset + s] = 0f
        if (len2 <= 0f) return
        val x2 = dx * dx / len2
        val y2 = dy * dy / len2
        if (dx < 0f) out[offset + LEFT] = x2 else if (dx > 0f) out[offset + RIGHT] = x2
        if (dy < 0f) out[offset + TOP] = y2 else if (dy > 0f) out[offset + BOTTOM] = y2
    }

    /**
     * The neighbour table for [n] keys with centers ([cx], [cy]) and sizes ([w], [h]) in px. Keys without
     * a size are left out. Light reaches [REACH_KEYS] times [unit] (a key height) edge to edge.
     */
    fun map(cx: FloatArray, cy: FloatArray, w: FloatArray, h: FloatArray, n: Int, unit: Float): Map {
        val reach = REACH_KEYS * unit
        val start = IntArray(n + 1)
        val from = ArrayList<Int>()
        val weights = ArrayList<Float>()
        val side = FloatArray(4)
        for (j in 0 until n) {
            start[j] = from.size
            if (w[j] <= 0f || h[j] <= 0f) continue
            for (i in 0 until n) {
                if (i == j || w[i] <= 0f || h[i] <= 0f) continue
                // From key j towards the lit key i: the gap between their nearest edges, or the centers when they overlap.
                val dx = cx[i] - cx[j]
                val dy = cy[i] - cy[j]
                val gx = max(0f, abs(dx) - (w[i] + w[j]) / 2f)
                val gy = max(0f, abs(dy) - (h[i] + h[j]) / 2f)
                val f = falloff(hypot(gx, gy), reach)
                if (f <= 0f) continue
                // Light from i comes in on the side of j that faces i.
                if (gx == 0f && gy == 0f) sides(dx, dy, side, 0) else sides(gx * sign(dx), gy * sign(dy), side, 0)
                from += i
                for (s in 0..3) weights += f * side[s]
            }
        }
        start[n] = from.size
        return Map(n, start, from.toIntArray(), weights.toFloatArray())
    }

    /** Whether any neighbour of [key] casts light. */
    private fun anyLit(map: Map, emit: IntArray, key: Int): Boolean {
        for (k in map.start[key] until map.start[key + 1]) if (emit[map.from[k]] ushr 24 != 0) return true
        return false
    }

    /**
     * Lights every key from its neighbours' [emit] (ARGB, alpha = intensity) at [strength] 0..1, writing
     * four ARGB colors per key (left, top, right, bottom; alpha = how strong the wash is) to [out].
     * [scratch] holds at least 16 floats.
     */
    fun shine(map: Map, emit: IntArray, strength: Float, out: IntArray, scratch: FloatArray) {
        for (j in 0 until map.count) {
            // Most keys have no lit neighbour while one key's light fades: nothing to add up for them (#1120).
            if (!anyLit(map, emit, j)) {
                for (s in 0..3) out[4 * j + s] = 0
                continue
            }
            for (q in 0 until 16) scratch[q] = 0f
            for (k in map.start[j] until map.start[j + 1]) {
                val e = emit[map.from[k]]
                val a = (e ushr 24) / 255f
                if (a <= 0f) continue
                val r = ((e shr 16) and 0xFF).toFloat()
                val g = ((e shr 8) and 0xFF).toFloat()
                val b = (e and 0xFF).toFloat()
                for (s in 0..3) {
                    val wgt = map.weight[4 * k + s] * a
                    if (wgt <= 0f) continue
                    scratch[4 * s] += r * wgt
                    scratch[4 * s + 1] += g * wgt
                    scratch[4 * s + 2] += b * wgt
                    scratch[4 * s + 3] += wgt
                }
            }
            for (s in 0..3) {
                val sum = scratch[4 * s + 3]
                val alpha = (min(1f, sum) * strength.coerceIn(0f, 1f) * MAX_ALPHA * 255f).roundToInt()
                out[4 * j + s] = if (alpha <= 0) 0 else (alpha shl 24) or
                    (channel(scratch[4 * s] / sum) shl 16) or (channel(scratch[4 * s + 1] / sum) shl 8) or channel(scratch[4 * s + 2] / sum)
            }
        }
    }

    /** How far a wash reaches into a key's face, as a share of the face across it. */
    const val WASH_REACH = 0.6f
    /** On a wide key, how far a side wash reaches, in face heights. */
    const val WASH_ACROSS = 0.9f

    /** How far the wash from [side] reaches into a face [faceW] x [faceH] px, as the keycap draws it. */
    fun washReach(side: Int, faceW: Float, faceH: Float): Float =
        if (side == LEFT || side == RIGHT) min(faceW * WASH_REACH, faceH * WASH_ACROSS) else faceH * WASH_REACH

    /** The wash profile: its share of the edge's strength at [t] (0 at the edge, 1 at its reach); strong at the edge, gone well before the middle. */
    fun wash(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return u * u
    }

    /**
     * How much of each side's wash reaches a symbol in the box [l], [t], [r], [b] on a face [fl], [ft], [fr],
     * [fb] (px), as a share of the wash at that edge: [wash] at the box's centre, the middle of the symbol the
     * eye reads. Written to [out] (left, top, right, bottom).
     */
    fun shares(fl: Float, ft: Float, fr: Float, fb: Float, l: Float, t: Float, r: Float, b: Float, out: FloatArray) {
        val fw = fr - fl
        val fh = fb - ft
        if (fw <= 0f || fh <= 0f) { out.fill(0f, 0, 4); return }
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        out[LEFT] = wash((cx - fl) / washReach(LEFT, fw, fh))
        out[TOP] = wash((cy - ft) / washReach(TOP, fw, fh))
        out[RIGHT] = wash((fr - cx) / washReach(RIGHT, fw, fh))
        out[BOTTOM] = wash((fb - cy) / washReach(BOTTOM, fw, fh))
    }

    /**
     * [face] with the four washes from [shine] at [offset] laid over it, each at [share] of its strength at the
     * edge (see [wash]), in the order the keycap draws them: the face where a symbol sits. [face] itself when
     * nothing reaches it.
     */
    fun under(face: Int, shine: IntArray, offset: Int, share: FloatArray): Int {
        var c = face
        for (s in 0..3) {
            val wash = shine[offset + s]
            val a = (wash ushr 24) / 255f * share[s]
            if (a > 0f) c = ThemeColors.mix(c, wash, a)
        }
        return c
    }

    /**
     * What a colored key such as Enter casts without any light on it: its own color, the more the more
     * colorful it is (a grey key casts nothing).
     */
    fun surfaceGlow(top: Int): Int {
        val r = (top shr 16) and 0xFF; val g = (top shr 8) and 0xFF; val b = top and 0xFF
        val chroma = (max(r, max(g, b)) - min(r, min(g, b))) / 255f
        val a = (min(1f, chroma * 1.4f) * SURFACE_GLOW * 255).roundToInt()
        return if (a <= 0) 0 else (top and 0x00FFFFFF) or (a shl 24)
    }

    private fun sign(v: Float) = if (v < 0f) -1f else if (v > 0f) 1f else 0f
    private fun channel(v: Float) = v.roundToInt().coerceIn(0, 255)
}
