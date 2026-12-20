package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import kotlin.math.abs

/**
 * Lines along the gaps between the rows of keys, drawn on the deck under them (#608), in a [KeyBed]:
 * a rail of [color] [widthDp] wide in every gap (above the first row and under the last too), with
 * [line] (ARGB, 0 for none) lit along it and glowing [glowDp] round it; with [posts], a post in every gap
 * between two keys of a row, from the rail above to the rail below, riveted at both ends: a lattice the keys
 * sit in. With [stitch] (ARGB, 0 for none) the rail is a soft groove instead, sewn along both its sides: the
 * seams of a leather panel.
 */
data class KeyRails(
    val color: Int,
    val widthDp: Float = 1.4f,
    val line: Int = 0,
    val glowDp: Float = 2.5f,
    val posts: Boolean = false,
    val stitch: Int = 0,
)

/**
 * Draws a [KeyRails] for [KeyBedDrawable] into its image of the bed, once for where the keys are: the rows are
 * found from the keys' faces, so the rails follow the gaps whatever the layout.
 */
internal class KeyRailsPainter(private val rails: KeyRails, private val density: Float) {
    private val metal = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    /** On [c] ([w] px wide): the rails and posts round the keys whose resting faces are [faces]. */
    fun draw(c: Canvas, faces: List<RectF>, w: Int) {
        if (faces.isEmpty()) return
        val rows = rowsOf(faces)
        val gaps = gapsOf(rows)
        if (rails.stitch ushr 24 != 0) {
            gaps.forEach { seam(c, it, w) }
            return
        }
        if (rails.posts) rows.forEachIndexed { i, row -> posts(c, row, gaps[i], gaps[i + 1]) }
        gaps.forEach { rail(c, it, w) }
        if (rails.posts) rows.forEachIndexed { i, row -> rivets(c, row, gaps[i], gaps[i + 1]) }
    }

    /** The keys in rows, top to bottom, each row left to right: keys whose faces' middles are level. */
    private fun rowsOf(faces: List<RectF>): List<List<RectF>> {
        val rows = ArrayList<MutableList<RectF>>()
        for (f in faces.sortedBy { it.centerY() }) {
            val row = rows.lastOrNull()
            if (row != null && abs(row[0].centerY() - f.centerY()) < row[0].height() * SAME_ROW) row += f else rows += mutableListOf(f)
        }
        return rows.map { r -> r.sortedBy { it.left } }
    }

    /** Where the rails run: the middle of every gap between two rows, and as far above the first and under the last. */
    private fun gapsOf(rows: List<List<RectF>>): FloatArray {
        val tops = FloatArray(rows.size) { i -> rows[i].minOf { it.top } }
        val bottoms = FloatArray(rows.size) { i -> rows[i].maxOf { it.bottom } }
        val half = if (rows.size > 1) (tops[1] - bottoms[0]) / 2f else EDGE_GAP_DP * density
        return FloatArray(rows.size + 1) { i ->
            when (i) {
                0 -> tops[0] - half
                rows.size -> bottoms[rows.size - 1] + half
                else -> (bottoms[i - 1] + tops[i]) / 2f
            }
        }
    }

    private fun rail(c: Canvas, y: Float, w: Int) {
        val width = rails.widthDp * density
        shade.color = RAIL_SHADOW
        shade.strokeWidth = width
        c.drawLine(0f, y + width * SHADOW_DROP, w.toFloat(), y + width * SHADOW_DROP, shade)
        metal.color = rails.color
        metal.strokeWidth = width
        c.drawLine(0f, y, w.toFloat(), y, metal)
        metal.color = ColorUtils.blendARGB(rails.color, WHITE, RAIL_LIT)
        metal.strokeWidth = width * RAIL_HIGHLIGHT
        c.drawLine(0f, y - width * RAIL_HIGHLIGHT, w.toFloat(), y - width * RAIL_HIGHLIGHT, metal)
        if (rails.line ushr 24 == 0) return
        glow.color = ColorUtils.setAlphaComponent(rails.line, GLOW_ALPHA)
        glow.strokeWidth = width
        glow.maskFilter = blur(rails.glowDp)
        c.drawLine(0f, y, w.toFloat(), y, glow)
        metal.color = rails.line
        metal.strokeWidth = width * LINE_SHARE
        c.drawLine(0f, y, w.toFloat(), y, metal)
    }

    /** A post in every gap between two keys of [row], from the rail at [above] to the one at [below]. */
    private fun posts(c: Canvas, row: List<RectF>, above: Float, below: Float) {
        val width = rails.widthDp * density * POST_SHARE
        for (i in 1 until row.size) {
            val x = (row[i - 1].right + row[i].left) / 2f
            metal.color = ColorUtils.blendARGB(rails.color, BLACK, POST_DARK)
            metal.strokeWidth = width
            c.drawLine(x, above, x, below, metal)
            metal.color = ColorUtils.blendARGB(rails.color, WHITE, RAIL_LIT)
            metal.strokeWidth = width * RAIL_HIGHLIGHT
            c.drawLine(x - width * RAIL_HIGHLIGHT, above, x - width * RAIL_HIGHLIGHT, below, metal)
        }
    }

    private fun rivets(c: Canvas, row: List<RectF>, above: Float, below: Float) {
        val r = rails.widthDp * density * RIVET
        for (i in 1 until row.size) {
            val x = (row[i - 1].right + row[i].left) / 2f
            for (y in floatArrayOf(above, below)) {
                dot.color = ColorUtils.blendARGB(rails.color, BLACK, POST_DARK)
                c.drawCircle(x, y, r, dot)
                dot.color = ColorUtils.blendARGB(rails.color, WHITE, RIVET_LIT)
                c.drawCircle(x - r * RIVET_SHINE, y - r * RIVET_SHINE, r * RIVET_SHINE, dot)
            }
        }
    }

    /** A soft groove pressed into the leather at [y], a row of stitches along each side of it. */
    private fun seam(c: Canvas, y: Float, w: Int) {
        val width = rails.widthDp * density
        glow.color = rails.color
        glow.strokeWidth = width
        glow.maskFilter = blur(rails.glowDp)
        c.drawLine(0f, y, w.toFloat(), y, glow)
        val dash = STITCH_DP * density
        metal.pathEffect = DashPathEffect(floatArrayOf(dash, dash * STITCH_GAP), 0f)
        metal.strokeWidth = STITCH_WIDTH_DP * density
        val off = width * STITCH_OFF
        for (sy in floatArrayOf(y - off, y + off)) {
            metal.color = STITCH_SHADOW
            c.drawLine(0f, sy + STITCH_SHADOW_DP * density, w.toFloat(), sy + STITCH_SHADOW_DP * density, metal)
            metal.color = rails.stitch
            c.drawLine(0f, sy, w.toFloat(), sy, metal)
        }
        metal.pathEffect = null
    }

    /** A blur spreading [dp]; none for 0. */
    private fun blur(dp: Float): BlurMaskFilter? = (dp * density).takeIf { it >= 1f }?.let { BlurMaskFilter(it, BlurMaskFilter.Blur.NORMAL) }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        /** Keys in one row: their middles closer than this share of a key's height. */
        const val SAME_ROW = 0.5f
        /** The rail's distance above or below a single row, when there is no gap to measure. */
        const val EDGE_GAP_DP = 3f
        const val RAIL_SHADOW = 0x8C000000.toInt()
        const val SHADOW_DROP = 0.8f
        const val RAIL_LIT = 0.45f
        const val RAIL_HIGHLIGHT = 0.3f
        const val GLOW_ALPHA = 0xB4
        /** The lit line's share of the rail's width. */
        const val LINE_SHARE = 0.4f
        const val POST_SHARE = 0.75f
        const val POST_DARK = 0.2f
        const val RIVET = 0.75f
        const val RIVET_LIT = 0.6f
        const val RIVET_SHINE = 0.45f
        /** The stitches: each this long, the gap this share of it, this wide, this far out from the groove's middle in its width. */
        const val STITCH_DP = 2.6f
        const val STITCH_GAP = 0.7f
        const val STITCH_WIDTH_DP = 0.7f
        const val STITCH_OFF = 1.1f
        const val STITCH_SHADOW = 0x78000000
        const val STITCH_SHADOW_DP = 0.4f
    }
}
