package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle

/**
 * A styled letter ready to draw at one size (#487): [fill] is filled, [lines] stroked [lineWidth] wide,
 * both in pixels around the middle of the letter's baseline. Never changed once made, so views share it.
 */
class LetterPaths(val fill: Path, val lines: Path?, val lineWidth: Float) {
    /** The bounds of [fill] and of [lines]' centre lines, for [boundsAt]. */
    private val fillBounds = RectF().also { fill.computeBounds(it, true) }
    private val lineBounds: RectF? = lines?.let { p -> RectF().also { p.computeBounds(it, true) } }

    /**
     * Where the letter's ink is, in the same pixels: what the key's legend fitting measures (#487), as
     * the font's own bounds are for a label drawn as text. The lines' width is in it; the glow is not,
     * as it is not for text.
     */
    val bounds: RectF = boundsAt(1f)

    /**
     * Where the letter's ink would be drawn [scaleX] times as wide about its middle ([of] with that scale, #768),
     * worked out from these paths: its points go [scaleX] times as far from the middle and its strokes keep their
     * width. A large page measures its letters at some widths each, and only draws one of them.
     */
    fun boundsAt(scaleX: Float): RectF {
        val b = RectF(fillBounds.left * scaleX, fillBounds.top, fillBounds.right * scaleX, fillBounds.bottom)
        val line = lineBounds ?: return b
        val half = lineWidth / 2
        val l = RectF(line.left * scaleX - half, line.top - half, line.right * scaleX + half, line.bottom + half)
        if (fill.isEmpty) b.set(l) else b.union(l)
        return b
    }

    /** The letter [scaleX] times as wide about its middle (#768), its strokes as wide as they were. */
    private fun squeezed(scaleX: Float): LetterPaths {
        val m = Matrix().apply { setScale(scaleX, 1f) }
        return LetterPaths(Path(fill).apply { transform(m) }, lines?.let { Path(it).apply { transform(m) } }, lineWidth)
    }

    companion object {
        /**
         * Letters in a style at a size, built once each: a keyboard page shows each a few times. A large keys page
         * (#768) draws a wide letter narrower too, one more each; it measures the other widths from the full one
         * ([boundsAt]), so they take no room here.
         */
        private val cache = object : LruCache<String, LetterPaths>(CACHE_SIZE) {}
        /** The letters a style draws, per style: a letter's shape does not change with the size. */
        private val shapes = object : LruCache<String, GlyphShape>(CACHE_SIZE) {}
        private const val CACHE_SIZE = 400

        /**
         * [letter] in [style] for a font of [textPx] pixels, or null when [style] is the font itself or
         * the letter has no centre line (it is then drawn in the font). Main thread.
         * [scaleX] draws it narrower, as a font's text scale does (#768): a large key's wide letter fits its face so.
         * Its strokes keep their width.
         */
        fun of(context: Context, letter: String, style: LetterStyle, textPx: Float, scaleX: Float = 1f): LetterPaths? {
            if (style == LetterStyle.NORMAL || letter.isEmpty()) return null
            if (scaleX != 1f) {
                val key = "${style.name}|$letter|$textPx|$scaleX"
                cache.get(key)?.let { return it }
                return of(context, letter, style, textPx)?.squeezed(scaleX)?.also { cache.put(key, it) }
            }
            val key = "${style.name}|$letter|$textPx"
            cache.get(key)?.let { return it }
            val shapeKey = "${style.name}|$letter"
            val shape = shapes.get(shapeKey) ?: run {
                // The ring glyphs are made up, not drawn from the letter's centre line.
                if (style == LetterStyle.RINGS) return@run RingGlyphs.shape(letter)?.also { shapes.put(shapeKey, it) } ?: return null
                val skeleton = GlyphSkeletons.of(context, letter) ?: return null
                LetterShapes.of(skeleton, style, letter)?.also { shapes.put(shapeKey, it) } ?: return null
            }
            return build(shape, textPx / GlyphSkeletons.PX_PER_EM).also { cache.put(key, it) }
        }

        /** [shape] scaled by [k] (pixels per glyph pixel). */
        fun build(shape: GlyphShape, k: Float): LetterPaths {
            val fill = Path().apply { fillType = Path.FillType.WINDING }
            for (poly in shape.fills) {
                fill.moveTo(poly[0] * k, poly[1] * k)
                for (i in 1 until poly.size / 2) fill.lineTo(poly[2 * i] * k, poly[2 * i + 1] * k)
                fill.close()
            }
            for (i in 0 until shape.discs.size / 3) {
                fill.addCircle(shape.discs[3 * i] * k, shape.discs[3 * i + 1] * k, shape.discs[3 * i + 2] * k, Path.Direction.CW)
            }
            // A ring is a disc with a hole: the inner circle turns the other way, so it cancels out.
            for (i in 0 until shape.rings.size / 3) {
                val x = shape.rings[3 * i] * k
                val y = shape.rings[3 * i + 1] * k
                val r = shape.rings[3 * i + 2] * k
                fill.addCircle(x, y, r, Path.Direction.CW)
                fill.addCircle(x, y, (r - shape.ringWidth * k).coerceAtLeast(0f), Path.Direction.CCW)
            }
            val lines = shape.lines.takeIf { it.isNotEmpty() }?.let { all ->
                Path().apply {
                    for (line in all) {
                        moveTo(line.pts[0] * k, line.pts[1] * k)
                        for (i in 1 until line.pts.size / 2) lineTo(line.pts[2 * i] * k, line.pts[2 * i + 1] * k)
                        if (line.closed) close()
                    }
                }
            }
            return LetterPaths(fill, lines, shape.lineWidth * k)
        }
    }
}
