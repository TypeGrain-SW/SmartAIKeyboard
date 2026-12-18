package com.github.dm17ryk.smartaikeyboard.ui.letters

import android.content.Context
import android.util.Log

/** How a stroke ends: free, at a joint with other strokes, or not at all (a closed [LOOP]). */
enum class StrokeEnd { FREE, JOINT, LOOP }

/**
 * One stroke of a letter's centre line: [pts] is x, y pairs in glyph pixels (see [GlyphSkeletons.PX]),
 * x from the middle of the letter, y down from the baseline. A [closed] stroke ends where it starts.
 */
class SkeletonStroke(val pts: FloatArray, val start: StrokeEnd, val end: StrokeEnd) {
    val closed: Boolean get() = start == StrokeEnd.LOOP
}

/**
 * A letter's centre line (#487): its [strokes], [dots] (x, y pairs: the dots of i, j, ё), [joints] where
 * three or more strokes meet, the font's stroke width [sw] and the radius of its smallest closed
 * counter [counter] (0 without one: a, e and o have one, c has none). All in glyph pixels.
 */
class Skeleton(
    val sw: Float,
    val counter: Float,
    val strokes: List<SkeletonStroke>,
    val dots: FloatArray,
    val joints: FloatArray,
)

/**
 * The letters' centre lines, made from Noto Sans and Noto Sans Hebrew by tools/glyphs/make_skeletons.py
 * and kept in assets/glyphs/skeletons.txt. Each line is a letter:
 * `char TAB sw TAB counter TAB strokes TAB dots TAB joints`, in 1/1000 em of the Latin font. Strokes
 * are `;`-separated, each two end kinds (F free, J joint, L loop) and its points `x,y x,y ...`.
 */
object GlyphSkeletons {
    /**
     * Glyph pixels per em: the drawing maths is tuned in the pixels of the prototype the styles were
     * designed in, where the Latin font was 140 px (its capitals 100 px tall).
     */
    const val PX_PER_EM = 140f
    /** The file's units (1/1000 em) in glyph pixels. */
    private const val PX = PX_PER_EM / 1000f
    private const val ASSET = "glyphs/skeletons.txt"
    private const val TAG = "GlyphSkeletons"

    @Volatile
    private var loaded: Map<String, Skeleton>? = null

    /** Every letter's centre line, read from the asset once; empty if it cannot be read. */
    fun all(context: Context): Map<String, Skeleton> = loaded ?: synchronized(this) {
        loaded ?: read(context).also { loaded = it }
    }

    /** [letter]'s centre line, or null: such a letter keeps the font. */
    fun of(context: Context, letter: String): Skeleton? = all(context)[letter]

    private fun read(context: Context): Map<String, Skeleton> = try {
        context.applicationContext.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
    } catch (e: java.io.IOException) {
        Log.w(TAG, "no letter skeletons: letters keep the font", e)
        emptyMap()
    }

    /** The letters in [text] (the asset's format); a broken line is skipped, not fatal. */
    fun parse(text: String): Map<String, Skeleton> {
        val out = HashMap<String, Skeleton>()
        for (line in text.lineSequence()) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val f = line.split('\t')
            if (f.size < 6) continue
            parseLine(f)?.let { out[f[0]] = it }
        }
        return out
    }

    private fun parseLine(f: List<String>): Skeleton? {
        val sw = f[1].toFloatOrNull() ?: return null
        val counter = f[2].toFloatOrNull() ?: return null
        val strokes = if (f[3].isEmpty()) emptyList() else f[3].split(';').map { parseStroke(it) ?: return null }
        val dots = parsePoints(f[4]) ?: return null
        val joints = parsePoints(f[5]) ?: return null
        if (sw <= 0f || (strokes.isEmpty() && dots.isEmpty())) return null
        return Skeleton(sw * PX, counter * PX, strokes, dots, joints)
    }

    private fun parseStroke(s: String): SkeletonStroke? {
        val space = s.indexOf(' ')
        if (space != 2) return null
        val start = end(s[0]) ?: return null
        val end = end(s[1]) ?: return null
        if ((start == StrokeEnd.LOOP) != (end == StrokeEnd.LOOP)) return null
        val pts = parsePoints(s.substring(space + 1)) ?: return null
        return if (pts.size >= 4) SkeletonStroke(pts, start, end) else null
    }

    private fun end(c: Char): StrokeEnd? = when (c) {
        'F' -> StrokeEnd.FREE
        'J' -> StrokeEnd.JOINT
        'L' -> StrokeEnd.LOOP
        else -> null
    }

    /** `x,y x,y ...` as glyph pixels; an empty field is no points. */
    private fun parsePoints(s: String): FloatArray? {
        if (s.isBlank()) return FloatArray(0)
        val pairs = s.trim().split(' ')
        val out = FloatArray(pairs.size * 2)
        pairs.forEachIndexed { i, p ->
            val comma = p.indexOf(',')
            if (comma < 0) return null
            out[2 * i] = (p.substring(0, comma).toFloatOrNull() ?: return null) * PX
            out[2 * i + 1] = (p.substring(comma + 1).toFloatOrNull() ?: return null) * PX
        }
        return out
    }
}
