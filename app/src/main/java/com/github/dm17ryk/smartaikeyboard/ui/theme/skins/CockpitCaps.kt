package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Brushed metal on the face (#607): fine streaks running across it, [streakDp] tall give or take, lighter in
 * [light] and darker in [dark] (both ARGB; their alpha is the strongest a streak gets), a part of the pattern of
 * its own for every key.
 */
data class BrushedFace(
    val light: Int,
    val dark: Int,
    val streakDp: Float = 0.5f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * A compass rose under the legend (#607): four long points up to [radius] of the face's shorter side from its
 * middle and four short ones between them, each point lit on one half ([light]) and shaded on the other
 * ([dark]), round a thin ring of [ring] (all ARGB, see-through over the face).
 */
data class CompassRose(
    val light: Int,
    val dark: Int,
    val ring: Int,
    val radius: Float = 0.46f,
    override val roles: Set<KeyRole> = KeyRole.ALL,
) : CapEffect

/**
 * Draws the cap effects of #607 ([BrushedFace], [CompassRose]) on the face, under the decorations and the
 * legend, for [CapExtras]. The brushed tile is made once and shared by every key ([BrushedTiles]); the rose's
 * paths once per face size. Drawing allocates nothing.
 */
internal class CockpitCaps(look: CapLook, private val density: Float) {
    private val brushed = look.cap<BrushedFace>()
    private val rose = look.cap<CompassRose>()

    /** Whether it has nothing to draw. */
    val isEmpty: Boolean get() = brushed == null && rose == null

    /** Where this key's part of the brushed tile starts: its own, by its seed. */
    private val brushAt: Pair<Float, Float> = SeededRandom(look.seed * 23 + SALT).let { r -> r.next() to r.next() }
    private val brushPaint: Paint? = brushed?.let { b -> Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BrushedTiles.shader(b, density) } }
    private val local = Matrix()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val roseLight = Path()
    private val roseDark = Path()
    private val roseRing = Path()
    private var builtW = -1f
    private var builtH = -1f

    /** A new corner (#434): nothing here follows the outline, but the rose is built again on the next draw all the same. */
    fun reset() {
        builtW = -1f
    }

    /** On the face: the brushed streaks over its color and the rose, both under the legend. */
    fun drawFace(canvas: Canvas, face: Path, box: RectF) {
        brushPaint?.let { p ->
            local.setTranslate(box.left - brushAt.first * BrushedTiles.TILE, box.top - brushAt.second * BrushedTiles.TILE)
            p.shader?.setLocalMatrix(local)
            canvas.drawPath(face, p)
        }
        val r = rose ?: return
        build(r, box)
        canvas.save()
        canvas.clipPath(face)
        canvas.translate(box.left, box.top)
        line.strokeWidth = RING_DP * density
        line.color = r.ring
        canvas.drawPath(roseRing, line)
        fill.color = r.light
        canvas.drawPath(roseLight, fill)
        fill.color = r.dark
        canvas.drawPath(roseDark, fill)
        canvas.restore()
    }

    /** The rose's paths for a face of [box]'s size; nothing when the size is the same. */
    private fun build(r: CompassRose, box: RectF) {
        val w = box.width()
        val h = box.height()
        if (abs(w - builtW) < 0.5f && abs(h - builtH) < 0.5f) return
        builtW = w
        builtH = h
        roseLight.reset()
        roseDark.reset()
        roseRing.reset()
        val cx = w / 2f
        val cy = h / 2f
        val big = r.radius * min(w, h)
        roseRing.addCircle(cx, cy, big * RING_AT, Path.Direction.CW)
        // The short points first, so the long ones lie over them.
        for (k in 0 until POINTS) point(cx, cy, (k * 2 + 1) * EIGHTH, big * SHORT, big * SHORT_WAIST)
        for (k in 0 until POINTS) point(cx, cy, k * 2 * EIGHTH, big, big * LONG_WAIST)
    }

    /** One point toward angle [a] (radians, 0 up, clockwise), [length] long and [waist] wide at its root. */
    private fun point(cx: Float, cy: Float, a: Float, length: Float, waist: Float) {
        val tx = cx + sin(a) * length
        val ty = cy - cos(a) * length
        // Its two halves: the root's sides a quarter turn either way of the point.
        val lx = cx + sin(a - QUARTER) * waist
        val ly = cy - cos(a - QUARTER) * waist
        val rx = cx + sin(a + QUARTER) * waist
        val ry = cy - cos(a + QUARTER) * waist
        roseLight.moveTo(cx, cy); roseLight.lineTo(lx, ly); roseLight.lineTo(tx, ty); roseLight.close()
        roseDark.moveTo(cx, cy); roseDark.lineTo(rx, ry); roseDark.lineTo(tx, ty); roseDark.close()
    }

    private companion object {
        const val SALT = 607
        const val POINTS = 4
        const val EIGHTH = (PI / 4).toFloat()
        const val QUARTER = (PI / 2).toFloat()
        /** The short points' length and both kinds' width at the root, as shares of the long points' length. */
        const val SHORT = 0.55f
        const val LONG_WAIST = 0.16f
        const val SHORT_WAIST = 0.1f
        /** The ring's radius as a share of the long points', and its line. */
        const val RING_AT = 0.62f
        const val RING_DP = 0.6f
    }
}

/**
 * The tile of [BrushedFace]'s streaks, made once per look and density and shared by every key, mirrored past its
 * edges so a wide key shows no seam.
 */
internal object BrushedTiles {
    /** The tile's side, in px. */
    const val TILE = 256

    private data class Key(val light: Int, val dark: Int, val streakPx: Float)

    private val tiles = HashMap<Key, Bitmap>()

    /** A shader of [b]'s tile at [density]. */
    @Synchronized
    fun shader(b: BrushedFace, density: Float): Shader {
        val key = Key(b.light, b.dark, max(MIN_STREAK, b.streakDp * density))
        val tile = tiles.getOrPut(key) { Bitmap.createBitmap(pixels(key.light, key.dark, key.streakPx), TILE, TILE, Bitmap.Config.ARGB_8888) }
        return BitmapShader(tile, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
    }

    /**
     * The tile's pixels: two fields of streaks, a long one and a finer, shorter one, each [streakPx] tall give or
     * take, above their middle toward [light] and below it toward [dark].
     */
    fun pixels(light: Int, dark: Int, streakPx: Float): IntArray {
        val px = IntArray(TILE * TILE)
        val lightAlpha = light ushr 24
        val darkAlpha = dark ushr 24
        for (y in 0 until TILE) for (x in 0 until TILE) {
            val long = DeckTextures.noise(x / (streakPx * LONG_RUN), y / streakPx, SEED)
            val fine = DeckTextures.noise(x / (streakPx * FINE_RUN), y / (streakPx * FINE_TALL), SEED + 1)
            val d = ((LONG_SHARE * long + (1f - LONG_SHARE) * fine) - 0.5f) * 2f * CONTRAST
            px[y * TILE + x] = if (d >= 0f) {
                ((lightAlpha * d.coerceAtMost(1f)).toInt() shl 24) or (light and 0x00FFFFFF)
            } else {
                ((darkAlpha * (-d).coerceAtMost(1f)).toInt() shl 24) or (dark and 0x00FFFFFF)
            }
        }
        return px
    }

    private const val SEED = 607
    private const val MIN_STREAK = 1f
    /** How much longer a streak runs than it is tall: the long field's and the fine one's. */
    private const val LONG_RUN = 60f
    private const val FINE_RUN = 18f
    private const val FINE_TALL = 0.45f
    private const val LONG_SHARE = 0.6f
    /** Value noise sits mostly near its middle: stretched, the streaks reach their full light and dark. */
    private const val CONTRAST = 2.2f
}
