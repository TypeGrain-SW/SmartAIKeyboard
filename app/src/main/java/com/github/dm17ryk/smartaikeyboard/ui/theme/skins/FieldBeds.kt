package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Webbing straps behind the keys (#609), a [KeyBed]'s: a band [heightDp] tall across the whole deck on every
 * line between two rows of keys, over the first row and under the last. Plain woven nylon: fine ribs along it
 * [ribDp] apart between [dark] and [light], darker toward its edges, with a soft shadow under it, stitched down
 * with bar tacks of [thread] [tackDp] apart, [tackWidthDp] wide, staggered from strap to strap. No print, no
 * patches.
 */
data class Webbing(
    val light: Int,
    val dark: Int,
    val thread: Int,
    val heightDp: Float = 10f,
    val ribDp: Float = 0.9f,
    val tackDp: Float = 41f,
    val tackWidthDp: Float = 3f,
)

/** Draws a [Webbing]'s straps into a [KeyBedDrawable]'s image, once for where the keys are. */
internal object WebbingStraps {
    /**
     * The straps for the [count] keys whose boxes are in [where] (left, top, right, bottom of each), on a deck
     * [width] px wide, at [density] px per dp.
     */
    fun draw(c: Canvas, where: FloatArray, count: Int, width: Int, web: Webbing, density: Float) {
        val lines = rowLines(where, count, density)
        if (lines.isEmpty()) return
        val half = web.heightDp * density / 2f
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SHADOW
            maskFilter = BlurMaskFilter((half * SHADOW_BLUR).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        val band = Paint()
        val rib = max(1f, web.ribDp * density)
        val tack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = web.thread }
        val stitch = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = STITCH; strokeWidth = max(0.5f, STITCH_DP * density) }
        lines.forEachIndexed { n, y ->
            c.drawRect(0f, y - half + half * SHADOW_DROP, width.toFloat(), y + half + half * SHADOW_DROP, shadow)
            // The ribs, one line of pixels at a time: a weave's light and dark, darker toward the selvedges.
            var row = y - half
            while (row < y + half) {
                val k = (row - (y - half)) / (2f * half)
                val woven = WEAVE_BASE + (1f - WEAVE_BASE) * (0.5f + 0.5f * sin(TAU * (row - (y - half)) / rib))
                val edge = (min(k, 1f - k) / SELVEDGE).coerceIn(0f, 1f)
                band.color = DeckTextures.mix(web.dark, web.light, woven * (EDGE_BASE + (1f - EDGE_BASE) * edge))
                c.drawRect(0f, row, width.toFloat(), min(row + 1f, y + half), band)
                row += 1f
            }
            // Bar tacks, staggered from one strap to the next.
            val step = web.tackDp * density
            val tw = web.tackWidthDp * density / 2f
            var x = step * (if (n % 2 == 0) TACK_START else TACK_START + 0.5f)
            val inset = max(1f, TACK_INSET_DP * density)
            while (x < width - tw) {
                c.drawRect(x - tw, y - half + inset, x + tw, y + half - inset, tack)
                var sy = y - half + inset
                while (sy < y + half - inset) {
                    c.drawLine(x - tw, sy, x + tw, sy + stitch.strokeWidth * 1.5f, stitch)
                    sy += stitch.strokeWidth * STITCH_STEP
                }
                x += step
            }
        }
    }

    /**
     * The lines the straps run along: between every two rows of keys (half way from one row's bottom to the
     * next one's top), over the first row's top and under the last row's bottom. Keys whose tops are within a
     * dp are one row.
     */
    fun rowLines(where: FloatArray, count: Int, density: Float): List<Float> {
        val tops = ArrayList<Float>()
        val bottoms = ArrayList<Float>()
        for (i in 0 until count) {
            val top = where[4 * i + 1]
            val bottom = where[4 * i + 3]
            val at = tops.indexOfFirst { abs(it - top) < density }
            if (at < 0) { tops += top; bottoms += bottom } else bottoms[at] = max(bottoms[at], bottom)
        }
        if (tops.isEmpty()) return emptyList()
        val order = tops.indices.sortedBy { tops[it] }
        val lines = ArrayList<Float>(order.size + 1)
        lines += tops[order.first()]
        for (j in 1 until order.size) lines += (bottoms[order[j - 1]] + tops[order[j]]) / 2f
        lines += bottoms[order.last()]
        return lines
    }

    private const val TAU = (2 * PI).toFloat()
    private const val SHADOW = 0x96000000.toInt()
    /** The shadow's blur and how far down it falls, as shares of half the strap's height. */
    private const val SHADOW_BLUR = 0.35f
    private const val SHADOW_DROP = 0.25f
    /** How dark a rib's trough is (0 the strap's dark), and its selvedges: their reach and darkness. */
    private const val WEAVE_BASE = 0.45f
    private const val SELVEDGE = 0.22f
    private const val EDGE_BASE = 0.55f
    /** The first tack, in tack spacings from the left; how far in from the strap's edges the tacks stop. */
    private const val TACK_START = 0.6f
    private const val TACK_INSET_DP = 1f
    /** The tacks' stitches: light thread, this thin, this many widths apart. */
    private const val STITCH = 0x96969A6E.toInt()
    private const val STITCH_DP = 0.3f
    private const val STITCH_STEP = 2f
}
