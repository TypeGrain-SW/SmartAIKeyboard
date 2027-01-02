package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * A step-cut stone in a metal setting (#611), for a key with the [KeyOutline.NOTCHED] outline: the face is the
 * setting, shaded down through [metal] (four colors, top to bottom); the stone lies [rimDp] inside it, its
 * outline in [outline]. Two rings of eight facets ([ringOuter] and [ringInner] of the stone's shorter side in)
 * run from [light] where they face the light (the top left) to [dark], bent by [gamma]; now and then one
 * flashes ([flash], the chance), and a stone with [fire] colors tints that share ([fireShare]) of its facets.
 * The flat table in the middle runs from [tableTop] to [tableBottom], with a [gloss] (alpha 0..255) on its top
 * left and a faint line of [inner] (ARGB, 0 for none) inside it. It grows round a label too wide or too low for it
 * (#663: Щ, Ж, a large key's letters), as far as the stone's outline, so no letter lies on a lit facet. [edge] draws the lines between the facets and
 * [glint] lights the inner edge of a facet facing the light. Four claws of [clawLight] to [clawDark],
 * [clawDp] in radius, hold the stone at its cut corners; every fourth key ([sparkle] not 0) sparkles, in the
 * top corner away from the key's corner hint. Each key's own seed varies its facets, as no two stones are cut
 * alike. The facets run from near [dark] to [light], which no one hint color reads on, so a key's corner hint
 * lies on a small plate of [plate] (opaque; 0 for none) set in the stone, outlined in [outline].
 */
data class GemCut(
    val metal: List<Int>,
    val dark: Int,
    val light: Int,
    val tableTop: Int,
    val tableBottom: Int,
    val edge: Int,
    val outline: Int,
    val clawLight: Int,
    val clawDark: Int,
    val gamma: Float = 1f,
    val flash: Float = 0f,
    val fire: List<Int> = emptyList(),
    val fireShare: Float = 0f,
    val gloss: Int = 0,
    val inner: Int = 0,
    val glint: Int = 0xFFFFFFFF.toInt(),
    val sparkle: Int = 0,
    val plate: Int = 0,
    val rimDp: Float = 2f,
    val clawDp: Float = 1.6f,
    val ringOuter: Float = 0.08f,
    val ringInner: Float = 0.16f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws [GemCut] for [CapExtras]: the setting, facets and table on the face, the claws and the sparkle over
 * it. Its paths and shaders are made once per face size, so drawing allocates nothing.
 */
internal class GemCaps(look: CapLook, private val density: Float, private val legendInk: RectF? = null) {
    private val gem = look.cap<GemCut>()
    private val outline = look.outline
    private val seed = look.seed

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() = gem == null

    /**
     * Whether the key reports its label as drawn ([legendInk], from the face's middle, #663): the stone's table grows
     * round a wide or low label, so its letters never lie on the lit facets, which are nearly their own color.
     */
    val followsLegend: Boolean get() = gem != null && legendInk != null

    /**
     * The stones built last, the newest first. Shift (a letter and its capital) and the lens over blank keys (a letter and
     * none) go to and fro between two labels: each keeps its stone (#1203).
     */
    private val stones = arrayOfNulls<Stone>(KEPT)

    /** How many times it built its paths and shaders (a test counts them: once per size and label, never per frame). */
    var builds = 0
        private set

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER }

    /** One stone, built for a face [w] x [h] and the label at [ink] (empty for none). */
    private class Stone(val w: Float, val h: Float, val ink: RectF) {
        val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val tablePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val setting = Path()
        val table = Path()
        val stone = Path()
        val edges = Path()
        val innerLine = Path()
        val claws = Array(CORNERS.size) { Path() }
        val clawPaints = Array(CORNERS.size) { Paint(Paint.ANTI_ALIAS_FLAG) }
        val star = Path()
        val facets = Array(FACETS) { Path() }
        val facetPaints = Array(FACETS) { Paint(Paint.ANTI_ALIAS_FLAG) }
        val glints = Array(FACETS) { Path() }
        val glintAlpha = IntArray(FACETS)
        var sparkles = false
        val plate = Path()

        fun fits(box: RectF, label: RectF) = abs(box.width() - w) < 0.5f && abs(box.height() - h) < 0.5f && label == ink
    }

    /** Where the key's corner hint lies, from the face's top left; empty when the key has none (yet). */
    private val hint = RectF()

    /**
     * How far the plate reaches past the hint's line on every side, px; 0 with no plate. A large key's letter keeps
     * clear of the plate, not only of the hint's letters (#768).
     */
    val platePad: Float get() = if (gem != null && gem.plate ushr 24 != 0) PLATE_PAD_DP * density else 0f

    /** Takes where the key's corner hint lies, from the face's top left; whether that changes the drawing. */
    fun hintAt(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        if (gem == null || (hint.left == left && hint.top == top && hint.right == right && hint.bottom == bottom)) return false
        hint.set(left, top, right, bottom)
        stones.fill(null) // the plate and the sparkle move with it
        return true
    }

    /** On the face (clipped to it): the setting, the stone's facets and table, darkened as the key is pressed. */
    fun drawFace(canvas: Canvas, face: Path, box: RectF, press: Float) {
        val g = gem ?: return
        with(stoneFor(g, box)) {
            canvas.save()
            canvas.clipPath(face)
            canvas.translate(box.left, box.top)
            canvas.drawPath(setting, metalPaint)
            line.strokeWidth = SETTING_LINE * density
            line.color = SETTING_SHADOW
            canvas.drawPath(setting, line)
            for (i in 0 until FACETS) canvas.drawPath(facets[i], facetPaints[i])
            canvas.drawPath(table, tablePaint)
            if (g.gloss > 0) canvas.drawPath(table, glossPaint)
            line.strokeWidth = EDGE_DP * density
            if (g.inner ushr 24 != 0) { line.color = g.inner; canvas.drawPath(innerLine, line) }
            line.color = g.edge
            canvas.drawPath(edges, line)
            line.strokeWidth = GLINT_DP * density
            for (i in 0 until FACETS) {
                if (glintAlpha[i] == 0) continue
                line.color = ColorUtils.setAlphaComponent(g.glint, glintAlpha[i])
                canvas.drawPath(glints[i], line)
            }
            line.strokeWidth = OUTLINE_DP * density
            line.color = g.outline
            canvas.drawPath(stone, line)
            if (!plate.isEmpty) {
                fill.color = g.plate
                canvas.drawPath(plate, fill)
                line.strokeWidth = EDGE_DP * density
                canvas.drawPath(plate, line)
            }
            drawDark(canvas, press)
            canvas.restore()
        }
    }

    /** The dark of a key pressed [press] of the way alone, as [drawFace] lays it over the stone. */
    fun drawPressed(canvas: Canvas, face: Path, box: RectF, press: Float) {
        val g = gem ?: return
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        stoneFor(g, box).drawDark(canvas, press)
        canvas.restore()
    }

    private fun Stone.drawDark(canvas: Canvas, press: Float) {
        if (press <= 0f) return
        fill.color = ColorUtils.setAlphaComponent(BLACK, pressAlpha(press))
        canvas.drawPath(setting, fill)
    }

    /** Whether a key pressed [a] and [b] of the way looks the same. */
    fun pressedAlike(a: Float, b: Float): Boolean = gem == null || pressAlpha(a) == pressAlpha(b)

    /** How strong the dark over a key pressed [press] of the way is, 0..255. */
    private fun pressAlpha(press: Float): Int = (OPAQUE * KeyLights.PRESS_DARKEN * press.coerceIn(0f, 1f)).toInt()

    /** Over the face: the claws at the stone's cut corners and, on some keys, a sparkle. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        val g = gem ?: return
        with(stoneFor(g, box)) {
            canvas.save()
            canvas.translate(box.left, box.top)
            for (i in claws.indices) canvas.drawPath(claws[i], clawPaints[i])
            if (sparkles) {
                canvas.drawPath(star, glowPaint)
                fill.color = g.sparkle
                canvas.drawPath(star, fill)
            }
            canvas.restore()
        }
    }

    /** The stone for a face of [box]'s size and the label on it: a kept one, or else built in place of the oldest. */
    private fun stoneFor(g: GemCut, box: RectF): Stone {
        val label = legendInk?.takeUnless { it.isEmpty } ?: EMPTY
        var at = stones.indexOfFirst { it?.fits(box, label) == true }
        val stone = if (at >= 0) checkNotNull(stones[at]) else {
            at = stones.lastIndex
            Stone(box.width(), box.height(), RectF(label)).also { it.build(g, label.takeUnless { l -> l.isEmpty }) }
        }
        for (i in at downTo 1) stones[i] = stones[i - 1]
        stones[0] = stone
        return stone
    }

    /** Makes the paths and shaders of this stone. */
    private fun Stone.build(g: GemCut, ink: RectF?) {
        builds++
        val c0 = settingCut(w, h)
        poly(setting, octagon(0f, 0f, w, h, c0))
        metalPaint.shader = LinearGradient(0f, 0f, 0f, h, g.metal.toIntArray(), METAL_STOPS, Shader.TileMode.CLAMP)
        val rings = stoneRings(g, w, h, c0, ink)
        poly(stone, rings[0])
        poly(table, rings[2])
        val rng = SeededRandom(seed * 29 + SALT)
        for (k in 0 until FACETS) {
            val ri = k / SIDES
            val j = k % SIDES
            val o = rings[ri]
            val n = rings[ri + 1]
            val j2 = (j + 1) % SIDES
            facets[k].apply {
                reset()
                moveTo(o[2 * j], o[2 * j + 1]); lineTo(o[2 * j2], o[2 * j2 + 1])
                lineTo(n[2 * j2], n[2 * j2 + 1]); lineTo(n[2 * j], n[2 * j + 1]); close()
            }
            var t = NORMAL_X[j] * LIGHT_X + NORMAL_Y[j] * LIGHT_Y
            if (ri == 1) t = -INNER_THROW * t + INNER_LIFT // the inner step throws the light back
            t = (t + (rng.next() * 2f - 1f) * JITTER).coerceIn(-1f, 1f)
            val v = ((t + 1f) / 2f).pow(g.gamma)
            var col = ColorUtils.blendARGB(g.dark, g.light, v)
            if (rng.next() < g.flash) col = ColorUtils.blendARGB(col, g.light, FLASH)
            if (g.fire.isNotEmpty() && rng.next() < g.fireShare) {
                col = ColorUtils.blendARGB(col, g.fire[(rng.next() * g.fire.size).toInt().coerceAtMost(g.fire.size - 1)], FIRE)
            }
            // Light at its outer edge, deeper toward the table.
            val ox = (o[2 * j] + o[2 * j2]) / 2f; val oy = (o[2 * j + 1] + o[2 * j2 + 1]) / 2f
            val ix = (n[2 * j] + n[2 * j2]) / 2f; val iy = (n[2 * j + 1] + n[2 * j2 + 1]) / 2f
            facetPaints[k].shader = LinearGradient(ox, oy, ix, iy,
                ColorUtils.blendARGB(col, g.light, OUTER_LIFT), ColorUtils.blendARGB(col, g.dark, INNER_DROP), Shader.TileMode.CLAMP)
            glints[k].apply { reset(); moveTo(n[2 * j], n[2 * j + 1]); lineTo(n[2 * j2], n[2 * j2 + 1]) }
            glintAlpha[k] = if (t > GLINT_FROM) (GLINT_MIN + GLINT_SPAN * (t - GLINT_FROM) / (1f - GLINT_FROM)).toInt() else 0
        }
        val tb = rings[2]
        val tTop = tb[1]; val tBottom = tb[9]; val tLeft = tb[12]; val tRight = tb[4]
        tablePaint.shader = LinearGradient(0f, tTop, 0f, tBottom, g.tableTop, g.tableBottom, Shader.TileMode.CLAMP)
        glossPaint.shader = LinearGradient(tLeft, tTop, tLeft + (tBottom - tTop) * GLOSS_RUN, tBottom,
            ColorUtils.setAlphaComponent(WHITE, g.gloss), 0, Shader.TileMode.CLAMP)
        val tm = min(tRight - tLeft, tBottom - tTop) * INNER_SHARE
        val tc = max(density, (tb[0] - tLeft) - tm * PARALLEL)
        poly(innerLine, octagon(tLeft + tm, tTop + tm, tRight - tm, tBottom - tm, tc))
        edges.reset()
        for (r in 1..2) addPoly(edges, rings[r])
        for (j in 0 until SIDES) {
            edges.moveTo(rings[0][2 * j], rings[0][2 * j + 1])
            edges.lineTo(rings[1][2 * j], rings[1][2 * j + 1])
            edges.lineTo(rings[2][2 * j], rings[2][2 * j + 1])
        }
        // Four claws on the cut corners, each a small ball lit from the top left.
        val cr = g.clawDp * density
        for ((i, corner) in CORNERS.withIndex()) {
            val (a, b) = corner
            val x = (rings[0][2 * a] + rings[0][2 * b]) / 2f
            val y = (rings[0][2 * a + 1] + rings[0][2 * b + 1]) / 2f
            claws[i].apply { reset(); addCircle(x, y, cr, Path.Direction.CW) }
            clawPaints[i].shader = RadialGradient(x - cr * CLAW_LIGHT_X, y - cr * CLAW_LIGHT_Y, cr * CLAW_SPREAD,
                g.clawLight, g.clawDark, Shader.TileMode.CLAMP)
        }
        // The hint's plate, a little wider than the hint, its corners rounded.
        plate.reset()
        if (g.plate ushr 24 != 0 && !hint.isEmpty) {
            val pad = PLATE_PAD_DP * density
            val r = PLATE_RADIUS_DP * density
            plate.addRoundRect(hint.left - pad, hint.top - pad, hint.right + pad, hint.bottom + pad, r, r, Path.Direction.CW)
        }
        sparkles = g.sparkle ushr 24 != 0 && Math.floorMod(seed, SPARKLE_EVERY) == 0
        if (sparkles) {
            // At the top left cut corner, away from the hint, which keeps to the top right as the keys are laid
            // out left to right in every locale; should a hint ever lie on the left, the sparkle takes the right.
            val right = !hint.isEmpty && hint.centerX() < w / 2f
            val a = if (right) TOP_RIGHT else TOP_LEFT
            val sx = (rings[0][2 * a.first] + rings[0][2 * a.second]) / 2f + (if (right) -SPARKLE_OFFSET else SPARKLE_OFFSET) * density
            val sy = (rings[0][2 * a.first + 1] + rings[0][2 * a.second + 1]) / 2f + SPARKLE_OFFSET * density
            val s = SPARKLE_DP * density
            val wst = s * SPARKLE_WAIST
            star.reset()
            star.moveTo(sx, sy - s); star.lineTo(sx + wst, sy - wst); star.lineTo(sx + s, sy); star.lineTo(sx + wst, sy + wst)
            star.lineTo(sx, sy + s); star.lineTo(sx - wst, sy + wst); star.lineTo(sx - s, sy); star.lineTo(sx - wst, sy - wst); star.close()
            glowPaint.shader = RadialGradient(sx, sy, s, ColorUtils.setAlphaComponent(g.sparkle, GLOW_ALPHA), 0, Shader.TileMode.CLAMP)
        }
    }

    /** How deep the setting's corners are cut on a face [w] x [h]: the setting is the key's own outline. */
    private fun settingCut(w: Float, h: Float): Float {
        val shape = OutlineGeometry.shape(outline, 0f, 0f, w, h, 0f, seed)
        return if (shape is OutlineShape.Polygon && shape.points.size == SIDES * 2) shape.points[0] else min(w, h) * CUT
    }

    /**
     * The stone's three octagons on a face [w] x [h] whose setting is cut [c0] deep: its outline a rim inside the
     * setting, its corners cut parallel; the step; and the table, grown round [ink] when there is one ([holdLabel]).
     */
    private fun stoneRings(g: GemCut, w: Float, h: Float, c0: Float, ink: RectF?): Array<FloatArray> {
        val rim = g.rimDp * density
        val sl = rim; val st = rim; val sr = w - rim; val sb = h - rim
        val cs = max(MIN_CUT * density, c0 - rim * PARALLEL)
        val m = min(sr - sl, sb - st)
        val rings = arrayOf(
            octagon(sl, st, sr, sb, cs),
            ring(sl, st, sr, sb, cs, m * g.ringOuter),
            ring(sl, st, sr, sb, cs, m * g.ringInner),
        )
        if (ink != null) holdLabel(rings, ink, w, h, cs, m * g.ringInner, g.ringOuter / g.ringInner)
        return rings
    }

    /**
     * The stone, its step and its table (as [stoneRings]) on a face [w] x [h] with the label at [ink] (px from the
     * face's middle; null or empty for none), for a test of the table's geometry (#663); null with no stone.
     */
    @VisibleForTesting
    internal fun ringsFor(w: Float, h: Float, ink: RectF?): Array<FloatArray>? =
        gem?.let { stoneRings(it, w, h, settingCut(w, h), ink?.takeUnless { r -> r.isEmpty }) }

    /**
     * Grows the table ([rings] 2) round the label drawn at [ink] (px from the face's middle) on a face [w] x [h], so
     * its letters and [TABLE_PAD_DP] round them lie on its flat ground (#663): each side moves out only as far as the
     * label needs, at most to the stone's outline ([rings] 0), left and right alike, and each corner's cut shrinks as
     * little as lets the label's corner in, alike at the top and at the bottom. The step ([rings] 1) keeps its share ([step]) of the way, so the facets narrow but stay.
     * A label that fits the table as cut ([d], [cs]) leaves the stone as it was.
     */
    private fun holdLabel(rings: Array<FloatArray>, ink: RectF, w: Float, h: Float, cs: Float, d: Float, step: Float) {
        val stone = rings[0]
        val sl = stone[12]; val st = stone[1]; val sr = stone[4]; val sb = stone[9]
        val pad = TABLE_PAD_DP * density
        val l = w / 2f + ink.left - pad
        val t = h / 2f + ink.top - pad
        val r = w / 2f + ink.right + pad
        val b = h / 2f + ink.bottom + pad
        // Each side's inset from the stone's outline: the table's, or less where the label needs it. Left and right
        // move alike, so the table stays in the middle of the stone: a letter's ink is rarely centred on its key.
        val dl = min(d, min(l - sl, sr - r)).coerceAtLeast(0f)
        val dt = min(d, t - st).coerceAtLeast(0f)
        val dr = dl
        val db = min(d, sb - b).coerceAtLeast(0f)
        if (dl == d && dt == d && dr == d && db == d) {
            // The sides stay; only a corner of the label may reach past a cut.
            if (cutsHold(rings[2], l, t, r, b)) return
        }
        val cuts = FloatArray(CORNERS.size)
        val stepCuts = FloatArray(CORNERS.size)
        val insets = floatArrayOf(dt, dr, db, dl) // top, right, bottom, left
        val stepInsets = FloatArray(4) { insets[it] * step }
        // The corners from the top left clockwise: the sides they join, and the label's corner there.
        for (k in 0 until 4) {
            val a = insets[(k + 3) % 4]
            val c = insets[k]
            val reach = when (k) {
                0 -> (l - sl - dl) + (t - st - dt)
                1 -> (sr - dr - r) + (t - st - dt)
                2 -> (sr - dr - r) + (sb - db - b)
                else -> (l - sl - dl) + (sb - db - b)
            }
            // A cut parallel to the stone's, shortened to let the label's corner in, never past the stone's own cut.
            val parallel = cs - HALF_PARALLEL * (a + c)
            cuts[k] = max(max(cs - a - c, MIN_CUT * density), min(parallel, reach))
        }
        // The corners at the top alike, and those at the bottom, as the sides.
        cuts[0] = min(cuts[0], cuts[1]); cuts[1] = cuts[0]
        cuts[3] = min(cuts[3], cuts[2]); cuts[2] = cuts[3]
        for (k in 0 until 4) {
            val a = insets[(k + 3) % 4]
            val c = insets[k]
            val sa = stepInsets[(k + 3) % 4]
            val sc = stepInsets[k]
            // The step's cut line between the stone's and the table's.
            stepCuts[k] = max(max(cs - sa - sc, 0f), min(cs - HALF_PARALLEL * (sa + sc), a + c + cuts[k] - sa - sc))
        }
        octagonInto(rings[2], sl + dl, st + dt, sr - dr, sb - db, cuts)
        octagonInto(rings[1], sl + stepInsets[3], st + stepInsets[0], sr - stepInsets[1], sb - stepInsets[2], stepCuts)
    }

    /** Whether the label's box [l], [t], [r], [b] lies inside the [table] octagon's four cut corners. */
    private fun cutsHold(table: FloatArray, l: Float, t: Float, r: Float, b: Float): Boolean {
        val tl = table[12]; val tt = table[1]; val tr = table[4]; val tb = table[9]
        val c0 = table[0] - tl
        val c1 = tr - table[2]
        val c2 = tr - table[8]
        val c3 = table[10] - tl
        return (l - tl) + (t - tt) >= c0 && (tr - r) + (t - tt) >= c1 && (tr - r) + (tb - b) >= c2 && (l - tl) + (tb - b) >= c3
    }

    private fun poly(path: Path, pts: FloatArray) { path.reset(); addPoly(path, pts) }

    private fun addPoly(path: Path, pts: FloatArray) {
        path.moveTo(pts[0], pts[1])
        for (i in 1 until pts.size / 2) path.lineTo(pts[2 * i], pts[2 * i + 1])
        path.close()
    }

    /** A ring [d] in from the stone's outline: the box shrunk by [d], its corners cut parallel to the stone's. */
    private fun ring(l: Float, t: Float, r: Float, b: Float, c: Float, d: Float): FloatArray =
        octagon(l + d, t + d, r - d, b - d, max(MIN_CUT * density, c - d * PARALLEL))

    private companion object {
        /** How many stones a key keeps: a letter's and its capital's, or a letter's and a blank key's (#1203). */
        const val KEPT = 2
        const val SIDES = 8
        const val FACETS = 16
        /** How deep the corners are cut when the outline is not an octagon, as the notched outline does. */
        const val CUT = 0.22f
        const val MIN_CUT = 1f
        /** Insetting a 45-degree cut by d shortens its legs by this times d, so the rings stay parallel. */
        const val PARALLEL = 0.586f
        val METAL_STOPS = floatArrayOf(0f, 0.3f, 0.62f, 1f)
        /** Outward normals of the octagon's sides, from the top side clockwise. */
        val NORMAL_X = floatArrayOf(0f, 0.7071f, 1f, 0.7071f, 0f, -0.7071f, -1f, -0.7071f)
        val NORMAL_Y = floatArrayOf(-1f, -0.7071f, 0f, 0.7071f, 1f, 0.7071f, 0f, -0.7071f)
        /** The light from the top left. */
        const val LIGHT_X = -0.5f
        const val LIGHT_Y = -0.86f
        const val INNER_THROW = 0.75f
        const val INNER_LIFT = 0.1f
        const val JITTER = 0.2f
        const val FLASH = 0.7f
        const val FIRE = 0.45f
        const val OUTER_LIFT = 0.12f
        const val INNER_DROP = 0.3f
        const val GLINT_FROM = 0.35f
        const val GLINT_MIN = 60
        const val GLINT_SPAN = 150
        const val GLOSS_RUN = 0.84f
        const val INNER_SHARE = 0.15f
        const val SALT = 611
        const val SETTING_LINE = 0.6f
        const val SETTING_SHADOW = 0x96000000.toInt()
        const val EDGE_DP = 0.5f
        const val GLINT_DP = 0.65f
        const val OUTLINE_DP = 0.7f
        const val CLAW_LIGHT_X = 0.3f
        const val CLAW_LIGHT_Y = 0.4f
        const val CLAW_SPREAD = 1.6f
        /** The claws on the cut corners: the corners' point pairs on the octagon. */
        val CORNERS = listOf(1 to 2, 3 to 4, 5 to 6, 7 to 0)
        /** The top cut corners' point pairs on the octagon: the sparkle's places. */
        val TOP_LEFT = 7 to 0
        val TOP_RIGHT = 1 to 2
        const val PLATE_PAD_DP = 1.5f
        const val PLATE_RADIUS_DP = 2f
        const val SPARKLE_EVERY = 4
        const val SPARKLE_OFFSET = 1.8f
        const val SPARKLE_DP = 5f
        const val SPARKLE_WAIST = 0.12f
        const val GLOW_ALPHA = 0x70
        const val OPAQUE = 255f
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()

        /** An octagon: the box with its corners cut [c] deep, from the top side's left end clockwise. */
        fun octagon(l: Float, t: Float, r: Float, b: Float, c: Float): FloatArray =
            floatArrayOf(l + c, t, r - c, t, r, t + c, r, b - c, r - c, b, l + c, b, l, b - c, l, t + c)

        /** [octagon] into [out], each corner cut its own depth ([cuts]: top left, top right, bottom right, bottom left). */
        fun octagonInto(out: FloatArray, l: Float, t: Float, r: Float, b: Float, cuts: FloatArray) {
            out[0] = l + cuts[0]; out[1] = t; out[2] = r - cuts[1]; out[3] = t
            out[4] = r; out[5] = t + cuts[1]; out[6] = r; out[7] = b - cuts[2]
            out[8] = r - cuts[2]; out[9] = b; out[10] = l + cuts[3]; out[11] = b
            out[12] = l; out[13] = b - cuts[3]; out[14] = l; out[15] = t + cuts[0]
        }

        /** Half of [PARALLEL]: a corner whose two sides move in by a and c keeps its cut parallel when it shortens by this times a + c. */
        const val HALF_PARALLEL = PARALLEL / 2f

        /** How far round its letters a label keeps the table's flat ground: the ring a reader sees it against, and the facets' glints. */
        const val TABLE_PAD_DP = 2f

        /** No label: the table as cut. */
        val EMPTY = RectF()
    }
}
