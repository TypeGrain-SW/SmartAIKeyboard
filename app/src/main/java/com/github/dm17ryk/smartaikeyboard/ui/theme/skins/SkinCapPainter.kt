package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow

/** [shape] as an Android path, into [into] (reset first). */
internal fun OutlineShape.toPath(into: Path) {
    into.reset()
    when (this) {
        is OutlineShape.RoundBox -> into.addRoundRect(left, top, right, bottom, rx, ry, Path.Direction.CW)
        is OutlineShape.Polygon -> {
            val p = points
            val n = p.size / 2
            if (n < 3) return
            if (!smooth) {
                into.moveTo(p[0], p[1])
                for (i in 1 until n) into.lineTo(p[2 * i], p[2 * i + 1])
            } else {
                // A curve through the edges' midpoints with the points as control points: it stays inside the polygon.
                into.moveTo((p[2 * n - 2] + p[0]) / 2f, (p[2 * n - 1] + p[1]) / 2f)
                for (i in 0 until n) {
                    val j = (i + 1) % n
                    into.quadTo(p[2 * i], p[2 * i + 1], (p[2 * i] + p[2 * j]) / 2f, (p[2 * i + 1] + p[2 * j + 1]) / 2f)
                }
            }
            into.close()
        }
    }
}

/**
 * The outline of a skin's keycap (#494) for each part of the cap ([SHADOW], [SIDE], [FACE]): built once for
 * the key's size, then moved and stretched onto the rectangle the part is drawn in (a press moves the face
 * and shortens the side), so drawing allocates nothing.
 */
internal class CapOutline(private val outline: KeyOutline, private val seed: Int) {
    private val base = Array(SLOTS) { Path() }
    private val baseW = FloatArray(SLOTS) { -1f }
    private val baseH = FloatArray(SLOTS)
    /**
     * Each part's outline laid on the last two rectangles asked for ([KEPT] per part): a skinned mechanical key
     * draws its face's outline on its top and on the flat face scaled onto it (#623) on every draw.
     */
    private val now = Array(SLOTS * KEPT) { Path() }
    private val last = Array(SLOTS * KEPT) { RectF() }
    private val lastValid = BooleanArray(SLOTS * KEPT)
    /** Which of a part's two kept outlines was laid last. */
    private val newest = IntArray(SLOTS)
    private val matrix = Matrix()

    /**
     * The form every part of the key takes ([OutlineGeometry.wide], #876), chosen from the key's face at rest
     * ([formFrom]); null till then, each part by its own box. A mechanical key's shadow, shorter than its body, took
     * the wide form under a narrow body and face: a long hexagon's dark corners stood out round Enter's orange one.
     */
    private var keyWide: Boolean? = null

    /** Chooses the form of every part from the key's face at rest, [w] x [h] px (#876); a new form builds them again. */
    fun formFrom(w: Float, h: Float) {
        val wide = OutlineGeometry.wide(outline, w, h)
        if (keyWide == wide) return
        keyWide = wide
        reset()
    }

    /** The form each part was built in ([OutlineGeometry.wide]), for a test (#876). */
    @VisibleForTesting
    internal val wideAt = BooleanArray(SLOTS)

    /** Whether part [slot] is built for the key's size, for a test (#876). */
    @VisibleForTesting
    internal fun built(slot: Int): Boolean = baseW[slot] >= 0f

    /** How many outlines were built (a test counts them: never per frame). */
    var builds = 0
        private set

    /** A new size or corner: built again on the next draw. */
    fun reset() {
        baseW.fill(-1f)
        lastValid.fill(false)
    }

    /** The outline of part [slot] laid on [r]; [cornerRatio] rounds a [KeyOutline.ROUNDED] one as the keycap does. */
    fun at(slot: Int, r: RectF, cornerRatio: Float): Path {
        if (baseW[slot] < 0f) {
            val wide = keyWide ?: OutlineGeometry.wide(outline, r.width(), r.height())
            wideAt[slot] = wide
            OutlineGeometry.shape(outline, 0f, 0f, r.width(), r.height(), cornerRatio, seed, wide).toPath(base[slot])
            baseW[slot] = r.width().coerceAtLeast(1f)
            baseH[slot] = r.height().coerceAtLeast(1f)
            for (k in 0 until KEPT) lastValid[slot * KEPT + k] = false
            builds++
        }
        for (k in 0 until KEPT) {
            val i = slot * KEPT + k
            if (lastValid[i] && last[i] == r) {
                newest[slot] = k
                return now[i]
            }
        }
        // The older of the two makes way.
        val k = (newest[slot] + 1) % KEPT
        val i = slot * KEPT + k
        matrix.setScale(r.width() / baseW[slot], r.height() / baseH[slot])
        matrix.postTranslate(r.left, r.top)
        base[slot].transform(matrix, now[i])
        last[i].set(r)
        lastValid[i] = true
        newest[slot] = k
        return now[i]
    }

    companion object {
        const val SHADOW = 0
        const val SIDE = 1
        const val FACE = 2
        private const val SLOTS = 3
        private const val KEPT = 2
    }
}

/**
 * Draws a skin's cap effects (#494, [CapEffect]) round and over a keycap's face path: a light under the key,
 * a neon glow outline, a clear cap's gloss and the light under it, a metal or pearl rim, a gloss, a bevel, a
 * line inside the edge, a soap film and a shaded face. Its shaders and paths are made once per face size
 * and placed by a matrix or a translation, so drawing allocates nothing.
 */
internal class SkinCapPainter(look: CapLook, private val density: Float, faceColor: Int? = null) {
    val outline = CapOutline(look.outline, look.seed)
    /** Whether the face is a circle (the skin's own round outline, not a key shape chosen over it). */
    private val round = look.outline == KeyOutline.CIRCLE
    private val glow = look.cap<CapEffect.GlowOutline>()
    private val clear = look.cap<CapEffect.Translucent>()
    private val rim = look.cap<CapEffect.Rim>()
    private val gloss = look.cap<CapEffect.Gloss>()
    private val bevel = look.cap<CapEffect.Bevel>()
    private val halo = look.cap<CapEffect.Halo>()
    private val inner = look.cap<CapEffect.InnerLine>()
    private val film = look.cap<CapEffect.Iridescent>()
    private val shade = look.cap<CapEffect.FaceShade>()
    private val glintCap = look.cap<CapEffect.Glint>()
    private val glint = glintCap?.let { GlintPainter(it, density) }
    /** The film's hues turned for this key: the skin's turn, and its own by its seed when the film asks. */
    private val filmTurn = film?.let { it.turn + if (it.perKey) SeededRandom(look.seed).next() else 0f } ?: 0f
    /** The key's label as drawn, in px from the face's middle (y down); empty when not reported. */
    val legendInk = RectF()

    /** [legendInk] as the key's view reports it, on the face as drawn: a mechanical key's smaller top (#623, [scaleLabel]). */
    val reportedInk = RectF()

    /**
     * The box every form of the key's label takes, the letter and its capital together, in px from the face's middle
     * as the key's view reports it ([reportedExtent]); empty when not reported (#669). The glint's dot keeps clear of
     * it, so it stays out with Shift on and off alike, and does not come and go.
     */
    val reportedExtent = RectF()
    private val legendExtent = RectF()

    /**
     * The box a gem's table is built round (#663), in px from the face's middle: every form of a large key's label
     * ([reportedExtent]), so Shift does not move the facets, else the label as reported ([reportedInk]); on a
     * mechanical key, as on its top at rest ([scaleLabel]), so the stone stays as it is while the key goes down.
     */
    val tableInk = RectF()
    /** The sparks, facets, scanlines and pressed hatching of #478 and #483. */
    private val extras = CapExtras(look, density, legendInk, tableInk).takeUnless { it.isEmpty }

    /** How many times a gem's stone was built ([GemCaps.builds]); 0 with none. */
    val gemBuilds: Int get() = extras?.gemBuilds ?: 0
    /** The dome, glass block, ridges and shimmer of #613. */
    private val beauty = BeautyCaps(look, density).takeUnless { it.isEmpty }
    private val spot = look.cap<CapEffect.Spot>()
    /** A spot's light as a circle of radius 1, laid on the face by the canvas (#479). */
    private val spotPaint = spot?.let { s ->
        val r = s.widthDp / 2f + s.softDp
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(s.color, s.color, s.color and 0x00FFFFFF),
                floatArrayOf(0f, ((s.widthDp / 2f - s.softDp) / r).coerceIn(0f, 0.99f), 1f), Shader.TileMode.CLAMP)
        }
    }
    private val material = look.cap<CapEffect.Material>()?.takeIf { it.face == faceColor }
        ?.let { MaterialPainter(it, look.seed, density) }
    private val texture = look.cap<CapEffect.Texture>()
    private val texturePaint: Paint? = texture?.let { t -> Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = FaceTextures.shader(t, density) } }
    /** Where this key's part of the texture starts: its own, from its seed. */
    private val textureAt: Pair<Float, Float> = SeededRandom(look.seed * 17 + 5).let { r -> r.next() to r.next() }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val flat = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val underPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val filmPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val filmEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val local = Matrix()
    private val turned = Matrix()
    private val shine = RectF()
    /** The bevel's light and dark bands and the inner line, at 0, 0 for the face's size. */
    private val lit = Path()
    private val dark = Path()
    private val line = Path()
    private val moved = Path()
    private var shaderW = -1f
    private var shaderH = -1f

    /**
     * A new corner (the slider, #434): the outline and every path built along it (the bevel, the inner line,
     * the sparks, the seam, knurling and stones) are built again on the next draw, though the size is the same.
     */
    fun reset() {
        outline.reset()
        shaderW = -1f
        extras?.reset()
    }

    /** Whether [hintAt] matters on this cap: only a gem skin's does (#611). */
    val takesHint: Boolean get() = extras?.takesHint == true

    /** Where the key's corner hint lies, from the resting face's top left (#611); whether that changes what is drawn. */
    fun hintAt(left: Float, top: Float, right: Float, bottom: Float): Boolean =
        extras?.hintAt(left, top, right, bottom) == true

    /** How far a gem's plate reaches past its corner hint's line, px (#611); 0 with no plate. */
    val hintPlatePad: Float get() = extras?.hintPlatePad ?: 0f

    /**
     * Takes from [face], the face a large key's label is fitted to, its box [box] (#768), where this skin's light
     * lies too bright under a light legend: the top of the gloss, whiter than [GLOSS_CLEAR], and the glint's arc with
     * the face's edge past it. Its large letters then go lower first, and get smaller only after. A dark legend
     * reads better on the light: nothing is taken. Both cuts are straight, so the face stays convex.
     */
    fun keepLabelOffLights(face: Region, box: RectF, lightLegend: Boolean) {
        if (!lightLegend || box.isEmpty) return
        gloss?.takeIf { it.alpha > GLOSS_CLEAR }?.let { g ->
            val bottom = box.top + box.height() * g.share * (1f - GLOSS_CLEAR / g.alpha)
            face.op(Rect(floor(box.left).toInt() - 1, floor(box.top).toInt() - 1, ceil(box.right).toInt() + 1, ceil(bottom).toInt()), Region.Op.DIFFERENCE)
        }
        glintCap?.takeIf { it.arc ushr 24 != 0 }?.let { g -> face.op(arcCut(g, box), Region.Op.DIFFERENCE) }
    }

    /** The face past the chord of the glint's arc [g] on a face of [box], the arc on it: what [keepLabelOffLights] takes. */
    private fun arcCut(g: CapEffect.Glint, box: RectF): Region {
        val half = g.arcDp * density / 2f
        val a = box.width() * (0.5f - g.arcInset) - half
        val b = box.height() * (0.5f - g.arcInset) - half
        val cx = box.centerX()
        val cy = box.centerY()
        fun at(deg: Float) = Math.toRadians(deg.toDouble()).let { t -> cx + a * kotlin.math.cos(t).toFloat() to cy + b * kotlin.math.sin(t).toFloat() }
        val (x1, y1) = at(g.arcFrom)
        val (x2, y2) = at(g.arcTo)
        val len = hypot(x2 - x1, y2 - y1).coerceAtLeast(1f)
        val dx = (x2 - x1) / len
        val dy = (y2 - y1) / len
        // The chord's normal away from the face's middle.
        var nx = -dy
        var ny = dx
        if (nx * ((x1 + x2) / 2f - cx) + ny * ((y1 + y2) / 2f - cy) < 0f) { nx = -nx; ny = -ny }
        val far = 2f * maxOf(box.width(), box.height())
        val cut = Path().apply {
            moveTo(x1 - dx * far, y1 - dy * far)
            lineTo(x2 + dx * far, y2 + dy * far)
            lineTo(x2 + dx * far + nx * far, y2 + dy * far + ny * far)
            lineTo(x1 - dx * far + nx * far, y1 - dy * far + ny * far)
            close()
        }
        val clip = Rect(floor(box.left - far).toInt(), floor(box.top - far).toInt(), ceil(box.right + far).toInt(), ceil(box.bottom + far).toInt())
        return Region().apply { setPath(cut, Region(clip)) }
    }

    /** How much of the face and side is drawn (a clear cap shows the deck through it). */
    val alpha: Float get() = clear?.alpha?.coerceIn(0.15f, 1f) ?: 1f

    /** Whether it draws its own edge, so the keycap's light lip would be in the way. */
    val ownEdge: Boolean get() = glow != null || rim != null || bevel != null || beauty?.ownEdge == true

    /** The room the halo glows in round the key, in px: the cap is drawn that much inside its bounds. */
    val haloPx: Int get() = halo?.takeUnless { it.under }?.let { ceil(it.spreadDp * density).toInt() } ?: 0

    /** Whether the deck draws this key's halo under all the keys ([CapEffect.Halo.under]). */
    val haloUnder: Boolean get() = halo?.under == true

    /** A halo drawn under the keys: a near, bright light and a wide, soft one, both only outside the outline. */
    private val underNear = halo?.takeIf { it.under }?.let { blurredOut(it.color, it.spreadDp * NEAR_SHARE) }
    private val underWide = halo?.takeIf { it.under }?.let { blurredOut(it.color, it.spreadDp) }

    private fun blurredOut(color: Int, dp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        maskFilter = BlurMaskFilter((dp * density).coerceAtLeast(1f), BlurMaskFilter.Blur.OUTER)
    }

    /** [color] at this cap's [alpha]. */
    fun faded(color: Int): Int = if (clear == null) color else ColorUtils.setAlphaComponent(color, ((color ushr 24) * alpha).toInt())

    /**
     * Under all the keys, drawn by the deck into its own image (a software canvas, which blurs): this key's
     * halo round [key], its side's outline at rest, spreading past the key's cell (#478).
     */
    fun drawHaloUnder(canvas: Canvas, key: Path) {
        val wide = underWide ?: return
        canvas.drawPath(key, wide)
        underNear?.let { canvas.drawPath(key, it) }
    }

    /** Behind the whole key ([key], its side's outline): a soft light round it, inside the key's cell. */
    fun drawBehind(canvas: Canvas, key: Path) {
        val h = halo?.takeUnless { it.under } ?: return
        val a = h.color ushr 24
        for (i in HALO_STEPS downTo 1) {
            stroke.strokeWidth = h.spreadDp * density * 2f * i / HALO_STEPS
            stroke.color = ColorUtils.setAlphaComponent(h.color, (a * HALO_ALPHA * (HALO_STEPS + 1 - i) / HALO_STEPS).toInt())
            canvas.drawPath(key, stroke)
        }
    }

    /** Under the face: the glow spreading out round the outline. */
    fun drawUnder(canvas: Canvas, face: Path) {
        val g = glow ?: return
        for (i in GLOW_STEPS downTo 1) {
            stroke.strokeWidth = (g.widthDp + g.glowDp * 2f * i / GLOW_STEPS) * density
            val a = (g.color ushr 24) * GLOW_ALPHA * g.strength * (GLOW_STEPS + 1 - i) / GLOW_STEPS
            stroke.color = ColorUtils.setAlphaComponent(g.color, a.toInt().coerceIn(0, 255))
            canvas.drawPath(face, stroke)
        }
    }

    /**
     * On the face, after its shading and before the decorations: the stone and metal material of #516, the
     * dome, glass block, ridges and shimmer of #613 (a press darkening them toward [side]), the texture, the
     * facets and a pressed key's hatching ([press] 0..1), the shaded face and the soap film.
     */
    fun drawFace(canvas: Canvas, face: Path, box: RectF, press: Float = 0f, side: Int = 0) {
        material?.draw(canvas, face, box, press)
        beauty?.drawFace(canvas, face, box, press, side)
        texturePaint?.let { p ->
            local.setTranslate(box.left - textureAt.first * FaceTextures.TILE, box.top - textureAt.second * FaceTextures.TILE)
            p.shader?.setLocalMatrix(local)
            canvas.drawPath(face, p)
        }
        extras?.drawFace(canvas, face, box, press)
        if (shade == null && film == null) return
        build(face, box)
        local.setTranslate(box.left, box.top)
        if (shade != null) { shadePaint.shader?.setLocalMatrix(local); canvas.drawPath(face, shadePaint) }
        film?.let { f ->
            // The hues turned round the face's middle, then moved with the face.
            turned.setRotate(filmTurn * 360f, box.width() / 2f, box.height() / 2f)
            turned.postTranslate(box.left, box.top)
            filmPaint.shader?.setLocalMatrix(turned)
            filmPaint.alpha = (f.midAlpha.coerceIn(0f, 1f) * 255).toInt()
            canvas.drawPath(face, filmPaint)
            filmEdge.shader?.setLocalMatrix(turned)
            val edge = f.edgeDp * density
            val a = f.edgeAlpha.coerceIn(0f, 1f)
            canvas.save()
            canvas.clipPath(face)
            if (f.fade) {
                // Bands from the whole depth down to the edge: the more of them over a spot, the brighter it
                // is, so the film is [edgeAlpha] at the edge and fades to nothing [edgeDp] in.
                filmEdge.alpha = ((1f - (1f - a).pow(1f / FILM_FADE_STEPS)) * 255).toInt()
                for (i in FILM_FADE_STEPS downTo 1) {
                    filmEdge.strokeWidth = edge * 2f * i / FILM_FADE_STEPS
                    canvas.drawPath(face, filmEdge)
                }
            } else {
                filmEdge.alpha = (a * 255).toInt()
                filmEdge.strokeWidth = edge * 2f
                canvas.drawPath(face, filmEdge)
            }
            canvas.restore()
        }
    }

    /** How what [drawFace] draws follows the press. */
    enum class Press {
        /** Not at all: only the cap's own color under it changes. */
        NONE,
        /** By a dark over all of it ([drawPressed]). */
        DARK,
        /** In its own way: a material, crystal facets, a hatching. */
        OWN,
    }

    val followsPress: Press = when {
        material != null || beauty?.followsPress == true || extras?.followsPress == true -> Press.OWN
        extras?.darkensOnly == true -> if (shade == null && film == null) Press.DARK else Press.OWN
        else -> Press.NONE
    }

    /** With [Press.DARK]: the dark of a key pressed [press] of the way, over [drawFace] at rest. */
    fun drawPressed(canvas: Canvas, face: Path, box: RectF, press: Float) { extras?.drawPressed(canvas, face, box, press) }

    /** Whether something lies under the cap's own color: the halo or the glow. */
    val drawsUnder: Boolean get() = glow != null || halo?.under == false

    /** Whether everything [drawFace] draws looks the same on a key pressed [a] and [b] of the way; the rest does not follow the press. */
    fun pressedAlike(a: Float, b: Float): Boolean = material?.pressedAlike(a, b) != false &&
        beauty?.pressedAlike(a, b) != false && extras?.pressedAlike(a, b) != false

    /** Over the face, after its shading: the gloss, the bevel, the inner line, the clear cap's light, the glowing line, the rim, the glints. */
    fun drawOver(canvas: Canvas, face: Path, box: RectF) {
        build(face, box)
        local.setTranslate(box.left, box.top)
        clear?.let { c ->
            if (c.gloss) { glossPaint.shader?.setLocalMatrix(local); canvas.drawPath(face, glossPaint) }
            if (c.underLight ushr 24 != 0) { underPaint.shader?.setLocalMatrix(local); canvas.drawPath(face, underPaint) }
        }
        gloss?.let { g -> drawGloss(canvas, face, box, g) }
        if (spot?.middle == true) drawSpot(canvas, face, box)
        val tail = tailBand(box)
        if (bevel != null || inner != null) {
            canvas.save()
            canvas.translate(box.left, box.top)
            bevel?.let { b ->
                flat.color = b.light; canvas.drawPath(lit, flat)
                flat.color = b.dark; canvas.drawPath(dark, flat)
            }
            inner?.let { l ->
                stroke.strokeWidth = l.widthDp * density
                stroke.color = l.color
                if (tail == null) canvas.drawPath(line, stroke) else drawAroundTail(canvas, line, stroke, tail, box)
            }
            canvas.restore()
        }
        glow?.let { g ->
            stroke.strokeWidth = g.widthDp * density
            stroke.color = g.color
            canvas.drawPath(face, stroke)
        }
        rim?.let { r ->
            rimPaint.shader?.setLocalMatrix(local)
            rimPaint.strokeWidth = r.widthDp * density
            canvas.drawPath(face, rimPaint)
            if (tail != null) drawRimUnderTail(canvas, face, box, r, tail)
        }
        if (spot?.middle == false) drawSpot(canvas, face, box)
        // On a large key only (#669) its dot keeps clear of the label: other keys keep their dot where it was.
        glint?.draw(canvas, box, if (!largeKey) null else if (legendExtent.isEmpty) legendInk else legendExtent)
        extras?.drawOver(canvas, face, box)
        beauty?.drawOver(canvas, face, box)
    }

    /**
     * The band under the key's label where it reaches the rim at the bottom ([CapEffect.Rim.underTail], #598): its
     * left and right, px from the face's middle, [TAIL_PAD_DP] past the letters. Null when the label's lowest corner
     * stays inside the rim's inner edge (a wide letter without a tail, as Ш, Ж or Ы, keeps the usual rim like its
     * row), when the label is not reported, when the rim keeps its color under every letter, and on a face that is
     * not round (a key shape chosen over the skin's): the arc follows a circle's rim only.
     */
    private fun tailBand(box: RectF): RectF? {
        if (rim == null || rim.underTail == 0 || !round) return null
        val ink = legendInk
        if (ink.isEmpty || ink.bottom <= 0f) return null
        // The rim is stroked on the outline: half of it lies inside the face.
        val inner = min(box.width(), box.height()) / 2f - rim.widthDp * density / 2f
        val far = hypot(maxOf(abs(ink.left), abs(ink.right)), ink.bottom)
        if (far < inner) return null
        val pad = TAIL_PAD_DP * density
        tailRect.set(ink.left - pad, 0f, ink.right + pad, 0f)
        return tailRect
    }

    /** [path] (at the face's top left) stroked with [paint] everywhere but in the lower band under the [tail]. */
    private fun drawAroundTail(canvas: Canvas, path: Path, paint: Paint, tail: RectF, box: RectF) {
        val cx = box.width() / 2f
        val cy = box.height() / 2f
        val big = box.width() + box.height()
        for (part in 0 until 3) {
            canvas.save()
            when (part) {
                0 -> canvas.clipRect(-big, -big, big, cy)
                1 -> canvas.clipRect(-big, cy, cx + tail.left, big)
                else -> canvas.clipRect(cx + tail.right, cy, big, big)
            }
            canvas.drawPath(path, paint)
            canvas.restore()
        }
    }

    /** The rim [r] in its [CapEffect.Rim.underTail] color along the arc under the [tail], fading out at its ends. */
    private fun drawRimUnderTail(canvas: Canvas, face: Path, box: RectF, r: CapEffect.Rim, tail: RectF) {
        val fade = TAIL_FADE_DP * density
        val from = box.centerX() + tail.left
        val to = box.centerX() + tail.right
        // Made again only when the arc moves (a new letter, a pressed key): drawing the same key allocates nothing.
        if (from != tailFrom || to != tailTo) {
            tailFrom = from
            tailTo = to
            val clear = r.underTail and 0x00FFFFFF
            val share = fade / (to - from + 2 * fade)
            tailPaint.shader = LinearGradient(
                from - fade, 0f, to + fade, 0f,
                intArrayOf(clear, r.underTail, r.underTail, clear), floatArrayOf(0f, share, 1f - share, 1f), Shader.TileMode.CLAMP,
            )
        }
        tailPaint.strokeWidth = r.widthDp * density
        canvas.save()
        canvas.clipRect(box.left - fade, box.centerY(), box.right + fade, box.bottom + r.widthDp * density)
        canvas.drawPath(face, tailPaint)
        canvas.restore()
    }

    private val tailRect = RectF()
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var tailFrom = Float.NaN
    private var tailTo = Float.NaN

    /**
     * Half the width of the label in the face's middle, in px (the space bar's language name, #598); 0 when not
     * known. A shade with [CapEffect.Spot.labelReach] grows with it.
     */
    var labelHalf = 0f

    /**
     * Whether the key is one of the Large keys layout's (#387): a shade under the legend reaches its larger letters
     * as far as [CapEffect.Spot.largeReach] says, and the face's light as far down as [CapEffect.FaceShade.largeSpan] (#669).
     */
    var largeKey = false
        set(value) {
            if (value == field) return
            field = value
            shaderW = -1f // the face's shade is built anew
        }

    /**
     * Whether the key is on a page of the Large keys layout (#387), large or not: a shade under the legend
     * ([CapEffect.Spot.legendReach]) is centred on the label as reported, not only moved when it does not reach it (#768).
     */
    var shadeOnLegend = false

    /**
     * Whether something on the face follows the key's label as drawn, so the key reports it ([legendInk], #598):
     * the shade under the legend ([CapEffect.Spot.legendReach]), the rim's color under a letter's tail
     * ([CapEffect.Rim.underTail]), a dial's hour mark under it, or a gem's table round it (#663).
     */
    val followsLegend: Boolean = spot?.let { it.middle && it.legendReach > 0f } == true ||
        (round && (rim?.underTail ?: 0) != 0) || extras?.followsLegend == true

    /**
     * Whether the face keeps clear under a letter's tail (the rim's [CapEffect.Rim.underTail] color, a dial's
     * missing hour mark): a letter with a tail sits a little higher on it, so the tail stays off the edge (#598).
     */
    val liftsTails: Boolean = (round && (rim?.underTail ?: 0) != 0) || extras?.liftsTails == true

    private var labelX = 1f

    /**
     * Tells the label ([reportedInk], [labelHalf]) on the face as it is laid out: [x] times as wide and [y] times as
     * tall as the top it is reported on (#623), and [restY] times as tall as the top at rest, which a mechanical key's
     * press squeezes: the gem's table ([tableInk]) keeps to that. A flat key's face is drawn as laid out: 1.
     */
    fun scaleLabel(x: Float = 1f, y: Float = 1f, restY: Float = y) {
        labelX = x
        legendInk.set(reportedInk.left * x, reportedInk.top * y, reportedInk.right * x, reportedInk.bottom * y)
        legendExtent.set(reportedExtent.left * x, reportedExtent.top * y, reportedExtent.right * x, reportedExtent.bottom * y)
        val held = if (reportedExtent.isEmpty) reportedInk else reportedExtent
        tableInk.set(held.left * x, held.top * restY, held.right * x, held.bottom * restY)
    }

    /** The spot: an oval as wide and tall as it and its soft edge, low on the face, or a shade on its middle. */
    private fun drawSpot(canvas: Canvas, face: Path, box: RectF) {
        val s = spot ?: return
        val p = spotPaint ?: return
        canvas.save()
        var half = (s.widthDp / 2f + s.softDp) * density
        var halfH = (s.heightDp / 2f + s.softDp) * density
        // A light on the face stays on it (#637): its oval low on the face reached below the key.
        canvas.clipPath(face)
        if (s.middle) {
            var cx = 0f
            var cy = 0f
            // A pixel past the label's ends, times its reach.
            if (s.labelReach > 0f && labelHalf > 0f) half = maxOf(half, (labelHalf + density) * labelX * s.labelReach)
            // A pixel round the label's letters, times its reach, when the shade as sized does not reach them all:
            // it moves to their middle and grows to them.
            val ink = legendInk
            val reach = if (largeKey && s.largeReach > 0f) s.largeReach else s.legendReach
            if (reach > 0f && !ink.isEmpty) {
                val needW = (ink.width() / 2f + density) * reach
                val needH = (ink.height() / 2f + density) * reach
                // On a Large keys page the label lies on the shade's middle, wherever it is (#768): the page's
                // letters sit on the face's middle or lower, and a small mark (a full stop) off the middle lay on
                // the shade's soft edge.
                if (shadeOnLegend || abs(ink.centerX()) + needW > half || abs(ink.centerY()) + needH > halfH) {
                    cx = ink.centerX()
                    cy = ink.centerY()
                    half = maxOf(half, needW)
                    halfH = maxOf(halfH, needH)
                }
            }
            canvas.translate(box.centerX() + cx, box.centerY() + cy)
        } else {
            canvas.translate(box.centerX(), box.bottom - s.liftDp * density)
        }
        canvas.scale(half, halfH)
        canvas.drawCircle(0f, 0f, 1f, p)
        canvas.restore()
    }

    private fun drawGloss(canvas: Canvas, face: Path, box: RectF, g: CapEffect.Gloss) {
        val inset = g.insetDp * density
        shine.set(box.left + inset, box.top + inset, box.right - inset, box.top + box.height() * g.share)
        if (shine.height() <= 0f || shine.width() <= 0f) return
        shinePaint.shader?.setLocalMatrix(local)
        val r = shine.height() / 2f
        canvas.save()
        canvas.clipPath(face)
        canvas.drawRoundRect(shine, r, r, shinePaint)
        canvas.restore()
    }

    /** The shaders and paths for a face of [box]'s size; nothing when the size is the same. */
    private fun build(face: Path, box: RectF) {
        val w = box.width()
        val h = box.height()
        if (abs(w - shaderW) < 0.5f && abs(h - shaderH) < 0.5f) return
        shaderW = w
        shaderH = h
        clear?.let { c ->
            glossPaint.shader = LinearGradient(0f, 0f, 0f, h * GLOSS_SHARE, GLOSS, 0x00FFFFFF, Shader.TileMode.CLAMP)
            val u = c.underLight
            underPaint.shader = LinearGradient(0f, h, 0f, h * (1f - UNDER_SHARE), u, u and 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        rim?.let { r ->
            rimPaint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(r.light, r.mid, r.dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        gloss?.let { g ->
            val a = (g.alpha.coerceIn(0f, 1f) * 255).toInt()
            shinePaint.shader = LinearGradient(0f, 0f, 0f, h * g.share, (a shl 24) or 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        shade?.let { s ->
            val span = if (largeKey) s.largeSpan else 1f
            shadePaint.shader = LinearGradient(0f, 0f, 0f, h * span, s.top, s.bottom, Shader.TileMode.CLAMP)
        }
        if (film != null) {
            filmPaint.shader = SweepGradient(w / 2f, h / 2f, FILM_HUES, null)
            filmEdge.shader = SweepGradient(w / 2f, h / 2f, FILM_HUES, null)
        }
        // The bevel's bands and the inner line, from the face's own outline moved to 0, 0.
        moved.set(face)
        moved.offset(-box.left, -box.top)
        bevel?.let { b ->
            val d = b.widthDp * density
            lit.set(moved); dark.set(moved)
            val other = Path(moved)
            other.offset(d, d); lit.op(other, Path.Op.DIFFERENCE)
            other.set(moved); other.offset(-d, -d); dark.op(other, Path.Op.DIFFERENCE)
        }
        inner?.let { l ->
            val i = l.insetDp * density
            val m = Matrix()
            m.setScale(((w - 2 * i) / w).coerceAtLeast(0f), ((h - 2 * i) / h).coerceAtLeast(0f), w / 2f, h / 2f)
            moved.transform(m, line)
        }
    }

    private companion object {
        /** How far past the letter, in dp, the rim's arc under a tail reaches before it fades. */
        const val TAIL_PAD_DP = 1f
        /** How long the arc's fade into the usual rim is, in dp. */
        const val TAIL_FADE_DP = 2f
        const val GLOW_STEPS = 3
        const val GLOW_ALPHA = 0.16f
        const val HALO_STEPS = 4
        const val HALO_ALPHA = 0.22f
        /** A halo under the keys: its near light's blur as a share of its spread. */
        const val NEAR_SHARE = 0.35f
        const val GLOSS = 0x5CFFFFFF
        const val GLOSS_SHARE = 0.5f
        /**
         * The whitest a [CapEffect.Gloss] may lie under a large key's light letters (#768), 0..1: past it, the gloss
         * fades a white or pale legend under 4.5:1 on the lighter jelly, candy and glass faces.
         */
        const val GLOSS_CLEAR = 0.1f
        const val UNDER_SHARE = 0.6f
        const val FILM_FADE_STEPS = 10
        /** A soap film's hues: every hue round the edge, pale (as the mockups' bubbles). */
        val FILM_HUES: IntArray = IntArray(7) { i -> Color.HSVToColor(floatArrayOf(i * 60f % 360f, 0.55f, 1f)) }
    }
}

/**
 * How far past a key's outline, in dp, [caps] draw as [SkinCapPainter] draws them (#624): a glowing line's
 * glow ([SkinCapPainter.drawUnder]: its widest stroke is the line and the glow on each side, half of it
 * outside), a rim's outer half, and a halo the deck draws under the keys ([SkinCapPainter.drawHaloUnder]),
 * whose blur has faded out by its spread. A halo of the key's own is drawn inside its cell (see
 * [SkinCapPainter.haloPx]): it needs no room. Glints and the extras and beauty effects of #478, #483 and #613
 * count as 0: they stay on the face, which BottomRowRoomTest checks for every skin in [Skins.ALL]. A spot light
 * ([CapEffect.Spot]) is left out on purpose: it should stay on the face, and Pearl and caramel's reaching
 * 19 dp below the key is a bug of its own (#637).
 */
internal fun capsReachDp(caps: List<CapEffect>): Float = caps.maxOfOrNull { c ->
    when (c) {
        is CapEffect.GlowOutline -> c.widthDp / 2f + c.glowDp
        is CapEffect.Rim -> c.widthDp / 2f
        is CapEffect.Halo -> if (c.under) c.spreadDp else 0f
        else -> 0f
    }
} ?: 0f
