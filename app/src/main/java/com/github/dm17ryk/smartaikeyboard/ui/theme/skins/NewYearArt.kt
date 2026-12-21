package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * What a New Year skin (#535) draws besides its keys' colors: the pictures' [colors], glass [ornaments] (round
 * keys hung on the garland by a metal cap) or snowy caps (snow lying on every key), [flakeCount] snowflakes on
 * the deck, the garland's bulbs [bulbDp] tall, and [seed], which scatters the snowflakes and grows the fir
 * branches. The deck draws its snowflakes and fir branches ([DeckLook.newYear]); each key its snow and, on the
 * special keys, its picture ([NewYearKeyPainter]); the garland of lights, the ornaments' caps and the special
 * keys' badges lie over all the keys ([NewYearOverlay]).
 */
data class NewYearDecor(
    val colors: NewYearColors,
    val ornaments: Boolean,
    val flakeCount: Int = 46,
    val bulbDp: Float = 7.5f,
    val seed: Int = 535,
) {
    companion object {
        /** The keys that show a picture, their function kept as a badge in the corner (see [NewYearKeyPainter]). */
        val PICTURED: Set<KeyRole> = setOf(KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI, KeyRole.ENTER)
    }
}

/**
 * The New Year skins' pictures (#535), all drawn in code: snowflakes, a fir branch, a garland of small lights,
 * the glass ornament's cap, snow on a key, and the special keys' pictures (a star, a snowman, a gift box, a bell
 * and a clock at midnight) with the key's own function as a small corner badge. Our own shapes; no image files.
 * Sizes are in px; [d] is the density.
 */
internal class NewYearArt(private val colors: NewYearColors, private val d: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    // ---------- the deck ----------

    /** Snowflakes over [w] x [h], [count] of them, [minDp] to [maxDp] across, scattered by [seed]. */
    fun snowflakes(c: Canvas, w: Float, h: Float, count: Int, minDp: Float, maxDp: Float, seed: Int) {
        val rng = SeededRandom(seed)
        repeat(count) {
            val x = rng.next() * w
            val y = rng.next() * h
            val size = (minDp + (maxDp - minDp) * rng.next() * rng.next()) * d
            val ink = colors.flakes[(rng.next() * colors.flakes.size).toInt().coerceAtMost(colors.flakes.size - 1)]
            val alpha = 0.35f + 0.65f * rng.next()
            snowflake(c, x, y, size, ColorUtils.setAlphaComponent(ink, ((ink ushr 24) * alpha).toInt()), rng.next() * 60f)
        }
    }

    /** One six-armed snowflake [size] across round [x], [y], turned [turn] degrees: arms with two pairs of twigs. */
    fun snowflake(c: Canvas, x: Float, y: Float, size: Float, ink: Int, turn: Float) {
        val r = size / 2f
        stroke.color = ink
        stroke.strokeWidth = max(0.6f * d, size * 0.07f)
        val p = Path()
        for (k in 0 until 6) {
            val a = ((turn + k * 60f) * PI / 180.0).toFloat()
            val ux = cos(a); val uy = sin(a)
            p.moveTo(x, y); p.lineTo(x + ux * r, y + uy * r)
            for ((at, len) in listOf(0.45f to 0.32f, 0.72f to 0.22f)) {
                val bx = x + ux * r * at; val by = y + uy * r * at
                for (side in listOf(-1f, 1f)) {
                    val b = a + side * (PI / 3.2).toFloat()
                    p.moveTo(bx, by); p.lineTo(bx + cos(b) * r * len, by + sin(b) * r * len)
                }
            }
        }
        c.drawPath(p, stroke)
        if (size > 6f * d) { fill.color = ink; c.drawCircle(x, y, stroke.strokeWidth * 0.9f, fill) }
    }

    /**
     * A fir branch from [x0], [y0] to [x1], [y1], its needles [needleDp] long, bending by [bend] of its
     * length: a brown twig under rows of needles in two greens, their tips lighter (frosted when the colors
     * say so), and side twigs every so often.
     */
    fun firBranch(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, needleDp: Float, bend: Float, seed: Int) {
        val rng = SeededRandom(seed)
        val dx = x1 - x0; val dy = y1 - y0
        val len = kotlin.math.hypot(dx, dy)
        val nx = -dy / len; val ny = dx / len
        fun at(t: Float): FloatArray {
            val b = 4f * t * (1f - t) * bend * len
            return floatArrayOf(x0 + dx * t + nx * b, y0 + dy * t + ny * b)
        }
        // Side twigs first, so the main branch lies over them.
        var t = 0.12f
        while (t < 0.85f) {
            val p = at(t)
            val side = if (rng.next() < 0.5f) -1f else 1f
            val a = kotlin.math.atan2(dy, dx) + side * (0.55f + 0.3f * rng.next())
            val l = len * (0.18f + 0.12f * rng.next()) * (1f - t * 0.5f)
            twig(c, p[0], p[1], p[0] + cos(a) * l, p[1] + sin(a) * l, needleDp * 0.8f, rng)
            t += 0.16f + 0.1f * rng.next()
        }
        val steps = 40
        val pts = (0..steps).map { at(it / steps.toFloat()) }
        stroke.color = colors.twig
        stroke.strokeWidth = needleDp * d * 0.18f
        val path = Path().apply { moveTo(pts[0][0], pts[0][1]); pts.drop(1).forEach { lineTo(it[0], it[1]) } }
        c.drawPath(path, stroke)
        needles(c, pts, needleDp, rng, taper = true)
    }

    private fun twig(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, needleDp: Float, rng: SeededRandom) {
        val steps = 14
        val pts = (0..steps).map { val t = it / steps.toFloat(); floatArrayOf(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t) }
        stroke.color = colors.twig
        stroke.strokeWidth = needleDp * d * 0.14f
        c.drawLine(x0, y0, x1, y1, stroke)
        needles(c, pts, needleDp, rng, taper = true)
    }

    /** Needles along the polyline [pts], each side, swept forward, shorter toward the tip. */
    private fun needles(c: Canvas, pts: List<FloatArray>, needleDp: Float, rng: SeededRandom, taper: Boolean) {
        val step = needleDp * d * 0.22f
        var acc = 0f
        stroke.strokeWidth = max(0.8f * d, needleDp * d * 0.12f)
        for (i in 1 until pts.size) {
            val ax = pts[i - 1][0]; val ay = pts[i - 1][1]; val bx = pts[i][0]; val by = pts[i][1]
            val seg = kotlin.math.hypot(bx - ax, by - ay)
            val dir = kotlin.math.atan2(by - ay, bx - ax)
            var s = acc
            while (s < seg) {
                val t = i / pts.size.toFloat()
                val px = ax + (bx - ax) * s / seg; val py = ay + (by - ay) * s / seg
                val l = needleDp * d * (if (taper) 1f - 0.45f * t else 1f) * (0.8f + 0.4f * rng.next())
                for (side in listOf(-1f, 1f)) {
                    val a = dir + side * (0.75f + 0.25f * rng.next())
                    val dark = rng.next() < 0.5f
                    stroke.color = if (dark) colors.needleDark else colors.needleLight
                    val ex = px + cos(a) * l; val ey = py + sin(a) * l
                    c.drawLine(px, py, ex, ey, stroke)
                    if (rng.next() < colors.tipShare) {
                        stroke.color = colors.needleTip
                        c.drawLine(px + cos(a) * l * 0.65f, py + sin(a) * l * 0.65f, ex, ey, stroke)
                    }
                }
                s += step
            }
            acc = s - seg
        }
    }

    // ---------- the garland ----------

    /**
     * A garland along a row: a wire through [hooks] (x, y pairs), sagging [sag] (of the x between them) px, and a small
     * bulb hanging at the lowest point of every sag, in the colors' bulb colors in turn from [first]. The
     * wire is drawn now; the bulbs are returned, to be lit after everything else ([bulbs]).
     */
    fun wire(c: Canvas, hooks: List<FloatArray>, sag: (Float) -> Float, first: Int, bulbAt: MutableList<Bulb>) {
        if (hooks.size < 2) return
        val p = Path().apply { moveTo(hooks[0][0], hooks[0][1]) }
        for (i in 1 until hooks.size) {
            val a = hooks[i - 1]; val b = hooks[i]
            val mx = (a[0] + b[0]) / 2f
            val my = (a[1] + b[1]) / 2f + sag(mx)
            // A quadratic through the midpoint at its lowest: control point twice as deep.
            p.quadTo(mx, 2f * my - (a[1] + b[1]) / 2f, b[0], b[1])
            bulbAt.add(Bulb(mx, my, colors.bulbs[(first + i) % colors.bulbs.size]))
        }
        stroke.color = colors.wireShade
        stroke.strokeWidth = 2.2f * d
        c.drawPath(p, stroke)
        stroke.color = colors.wire
        stroke.strokeWidth = 1.1f * d
        c.drawPath(p, stroke)
    }

    /** A bulb of a garland: where it hangs from the wire and its color. */
    class Bulb(val x: Float, val y: Float, val color: Int)

    /** The bulbs: a soft glow round each, then its socket and the glass, lit from the top left. */
    fun bulbs(c: Canvas, bulbs: List<Bulb>, sizeDp: Float) {
        val w = sizeDp * d * 0.62f
        val h = sizeDp * d
        for (b in bulbs) {
            val cy = b.y + h * 0.62f
            val glowR = h * colors.glowReach
            fill.color = Color.BLACK; fill.shader = RadialGradient(b.x, cy, glowR,
                intArrayOf(ColorUtils.setAlphaComponent(b.color, colors.glowAlpha), ColorUtils.setAlphaComponent(b.color, colors.glowAlpha / 3), 0),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(b.x, cy, glowR, fill)
            fill.shader = null
        }
        for (b in bulbs) {
            // The socket on the wire.
            fill.color = colors.socket
            c.drawRoundRect(RectF(b.x - w * 0.36f, b.y - h * 0.05f, b.x + w * 0.36f, b.y + h * 0.3f), w * 0.12f, w * 0.12f, fill)
            val glass = RectF(b.x - w / 2f, b.y + h * 0.22f, b.x + w / 2f, b.y + h * 1.02f)
            fill.color = Color.BLACK; fill.shader = RadialGradient(glass.centerX() - w * 0.15f, glass.top + h * 0.3f, h * 0.75f,
                intArrayOf(ColorUtils.blendARGB(b.color, Color.WHITE, 0.65f), b.color, ColorUtils.blendARGB(b.color, Color.BLACK, 0.25f)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawOval(glass, fill)
            fill.shader = null
            if (colors.bulbOutline != 0) {
                stroke.color = colors.bulbOutline
                stroke.strokeWidth = 0.6f * d
                c.drawOval(glass, stroke)
            }
            fill.color = 0xCCFFFFFF.toInt()
            c.drawOval(RectF(glass.left + w * 0.2f, glass.top + h * 0.12f, glass.left + w * 0.42f, glass.top + h * 0.34f), fill)
        }
    }

    // ---------- on the keys ----------

    /**
     * A glass ornament's metal cap on top of the round key [orb], and the ring it hangs by from the garland's
     * wire at [wireY] (a thread up to it when the ring is lower).
     */
    fun ornamentCap(c: Canvas, orb: RectF, wireY: Float) {
        val r = orb.width() / 2f
        val cw = r * 0.42f
        val ch = r * 0.2f
        val cx = orb.centerX()
        val bottom = orb.top + r * 0.07f
        val cap = RectF(cx - cw / 2f, bottom - ch, cx + cw / 2f, bottom)
        val ringR = r * 0.1f
        val ringTop = cap.top - ringR * 1.8f
        if (ringTop > wireY + ringR * 0.6f) {
            stroke.color = colors.wire
            stroke.strokeWidth = 0.8f * d
            c.drawLine(cx, wireY, cx, ringTop + ringR * 0.4f, stroke)
        }
        stroke.color = colors.capDark
        stroke.strokeWidth = max(1f * d, r * 0.045f)
        c.drawCircle(cx, cap.top - ringR * 0.8f, ringR, stroke)
        fill.color = Color.BLACK; fill.shader = LinearGradient(cap.left, 0f, cap.right, 0f,
            intArrayOf(colors.capDark, colors.capLight, colors.capMid, colors.capDark), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(cap, ch * 0.25f, ch * 0.25f, fill)
        fill.shader = null
        // Ridges on the cap.
        stroke.strokeWidth = max(0.5f * d, r * 0.018f)
        stroke.color = ColorUtils.setAlphaComponent(colors.capDark, 0xB0)
        for (k in 1..3) { val x = cap.left + cap.width() * k / 4f; c.drawLine(x, cap.top + ch * 0.2f, x, cap.bottom - ch * 0.15f, stroke) }
    }

    /**
     * Snow lying on a key, laid out once ([snowCap]) and drawn where the key is ([drawSnow]): its [path] and
     * [shader] from the top left of the key's box, and its glints ([glints]: x, y pairs).
     */
    class Snow(val path: Path, val shader: Shader, val glints: FloatArray)

    /**
     * Snow lying on a key's box [w] x [h] from 0, 0 (a rounded rectangle of corner [corner]): a drift over its
     * top edge with a wavy lower edge, no deeper than [depth], a drip or two down the sides away from the legend,
     * a blue shadow under it and a few glints. [seed] makes every key's drift its own. No drip runs below
     * [reach] (the room above the key's label). Where [keepOut] (a corner hint's box, from its left to its right
     * and from its top down) lies, the lower edge keeps above its top and no drip runs down.
     */
    fun snowCap(w: Float, h: Float, corner: Float, depth: Float, seed: Int, keepOut: RectF? = null, reach: Float = Float.MAX_VALUE): Snow {
        val rng = SeededRandom(seed * 7 + 535)
        val l = 0f; val t = 0f; val r = w
        // The lowest the snow may come between x0 and x1: above the hint where it lies there.
        fun floor(x0: Float, x1: Float, y: Float): Float =
            if (keepOut != null && x1 >= keepOut.left && x0 <= keepOut.right) min(y, max(keepOut.top, t)) else y
        val lift = min(h * 0.1f, 3.5f * d)
        val bump = w / (3f + (rng.next() * 2f).toInt())
        val p = Path()
        p.moveTo(l - 0.5f * d, floor(l - 0.5f * d, l + corner, t + corner * 0.9f))
        p.quadTo(l - 0.5f * d, t - lift * 0.5f, l + corner * 0.8f, t - lift * 0.55f)
        var x = l + corner * 0.8f
        while (x < r - corner * 0.8f - 1f) {
            val nx = min(x + bump * (0.8f + 0.4f * rng.next()), r - corner * 0.8f)
            p.quadTo((x + nx) / 2f, t - lift * (1.1f + 0.8f * rng.next()), nx, t - lift * 0.55f)
            x = nx
        }
        p.quadTo(r + 0.5f * d, t - lift * 0.5f, r + 0.5f * d, floor(r - corner, r + 0.5f * d, t + corner * 0.9f))
        p.lineTo(r + 0.5f * d, floor(r, r + 0.5f * d, t + depth * (0.7f + 0.25f * rng.next())))
        // The lower edge back to the left, in waves, with a drip near each side now and then.
        val drips = listOf(0.12f + 0.12f * rng.next(), 0.78f + 0.1f * rng.next()).filter { rng.next() < 0.6f }
        var px = r
        while (px > l + 1f) {
            val nx = max(px - bump * (0.5f + 0.3f * rng.next()), l)
            val y = floor(nx, px, t + depth * (0.6f + 0.4f * rng.next()))
            val drip = drips.firstOrNull { val dx = l + it * w; dx in nx..px }
            var dripped = false
            if (drip != null) {
                val dx = l + drip * w
                val dw = min(w * 0.045f, 2.2f * d)
                val dl = min(depth * (0.45f + 0.35f * rng.next()), reach - y)
                // No drip down over the hint, nor a stub where the label leaves no room for one.
                if (dl >= MIN_DRIP_DP * d && floor(dx - dw, dx + dw, Float.MAX_VALUE) == Float.MAX_VALUE) {
                    p.quadTo((px + dx + dw) / 2f, y, dx + dw, y)
                    p.quadTo(dx + dw, y + dl, dx, y + dl)
                    p.quadTo(dx - dw, y + dl, dx - dw, y)
                    p.quadTo((dx - dw + nx) / 2f, y, nx, y)
                    dripped = true
                }
            }
            if (!dripped) p.quadTo((px + nx) / 2f, floor(nx, px, y + depth * 0.25f), nx, y)
            px = nx
        }
        p.lineTo(l - 0.5f * d, floor(l - 0.5f * d, l, t + corner * 0.9f))
        p.close()
        val shader = LinearGradient(0f, t - lift * 2f, 0f, t + depth * 1.4f, colors.snowTop, colors.snowBottom, Shader.TileMode.CLAMP)
        val glints = FloatArray(6)
        for (i in 0 until 3) {
            val gx = l + w * (0.15f + 0.7f * rng.next())
            glints[2 * i] = gx
            glints[2 * i + 1] = floor(gx, gx, t + depth * 0.35f * rng.next())
        }
        return Snow(p, shader, glints)
    }

    /** [snow] at the top left of the canvas: its shadow on the key, then the snow and its glints. */
    fun drawSnow(c: Canvas, snow: Snow) {
        c.save(); c.translate(0f, 1.6f * d)
        fill.color = colors.snowShadow
        c.drawPath(snow.path, fill)
        c.restore()
        fill.color = Color.BLACK; fill.shader = snow.shader
        c.drawPath(snow.path, fill)
        fill.shader = null
        fill.color = 0xFFFFFFFF.toInt()
        for (i in 0 until 3) c.drawCircle(snow.glints[2 * i], snow.glints[2 * i + 1], 0.7f * d, fill)
    }

    // ---------- the special keys' pictures ----------

    /** A five-pointed star [s] across round [x], [y], in gold with a sparkle: Shift. */
    fun star(c: Canvas, x: Float, y: Float, s: Float) {
        val p = Path()
        for (k in 0 until 10) {
            val a = (-PI / 2 + k * PI / 5).toFloat()
            val rr = if (k % 2 == 0) s / 2f else s * 0.21f
            val px = x + cos(a) * rr; val py = y + 0.04f * s + sin(a) * rr
            if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        p.close()
        fill.color = Color.BLACK; fill.shader = LinearGradient(x - s / 2f, y - s / 2f, x + s / 2f, y + s / 2f, colors.goldLight, colors.goldDark, Shader.TileMode.CLAMP)
        c.drawPath(p, fill)
        fill.shader = null
        stroke.color = colors.goldEdge; stroke.strokeWidth = max(1f * d, s * 0.035f)
        c.drawPath(p, stroke)
        sparkle(c, x - s * 0.12f, y - s * 0.05f, s * 0.16f)
    }

    /** A snowman [s] tall round [x], [y]: two snowballs, a hat, coal eyes, a carrot and a scarf: Delete. */
    fun snowman(c: Canvas, x: Float, y: Float, s: Float) {
        val body = s * 0.27f
        val head = s * 0.18f
        val by = y + s * 0.5f - body
        val hy = by - body - head * 0.75f
        fill.color = Color.BLACK; fill.shader = RadialGradient(x - body * 0.3f, by - body * 0.3f, body * 1.4f, 0xFFFFFFFF.toInt(), 0xFFD6E4F2.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(x, by, body, fill)
        fill.color = Color.BLACK; fill.shader = RadialGradient(x - head * 0.3f, hy - head * 0.3f, head * 1.4f, 0xFFFFFFFF.toInt(), 0xFFD6E4F2.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(x, hy, head, fill)
        fill.shader = null
        stroke.color = 0xFF8FA6BF.toInt(); stroke.strokeWidth = max(0.8f * d, s * 0.018f)
        c.drawCircle(x, by, body, stroke); c.drawCircle(x, hy, head, stroke)
        // Buttons, eyes, a carrot nose.
        fill.color = 0xFF2A2A33.toInt()
        c.drawCircle(x, by - body * 0.35f, s * 0.025f, fill); c.drawCircle(x, by + body * 0.1f, s * 0.025f, fill)
        c.drawCircle(x - head * 0.38f, hy - head * 0.15f, s * 0.022f, fill); c.drawCircle(x + head * 0.38f, hy - head * 0.15f, s * 0.022f, fill)
        fill.color = 0xFFF08A24.toInt()
        c.drawPath(Path().apply { moveTo(x, hy + head * 0.05f); lineTo(x + head * 0.85f, hy + head * 0.25f); lineTo(x, hy + head * 0.35f); close() }, fill)
        // The scarf.
        fill.color = colors.scarf
        c.drawRoundRect(RectF(x - head * 0.95f, hy + head * 0.7f, x + head * 0.95f, hy + head * 1.05f), head * 0.15f, head * 0.15f, fill)
        c.drawRoundRect(RectF(x + head * 0.3f, hy + head * 0.8f, x + head * 0.65f, hy + head * 1.7f), head * 0.12f, head * 0.12f, fill)
        // The hat.
        fill.color = 0xFF23232B.toInt()
        c.drawRoundRect(RectF(x - head * 0.95f, hy - head * 0.85f, x + head * 0.95f, hy - head * 0.65f), head * 0.08f, head * 0.08f, fill)
        c.drawRect(RectF(x - head * 0.6f, hy - head * 1.75f, x + head * 0.6f, hy - head * 0.8f), fill)
        fill.color = colors.scarf
        c.drawRect(RectF(x - head * 0.6f, hy - head * 1.05f, x + head * 0.6f, hy - head * 0.85f), fill)
    }

    /** A gift box [s] across round [x], [y], a ribbon crossing it and a bow on top: Enter. */
    fun gift(c: Canvas, x: Float, y: Float, s: Float) {
        val body = RectF(x - s * 0.36f, y - s * 0.06f, x + s * 0.36f, y + s * 0.4f)
        val lid = RectF(x - s * 0.41f, y - s * 0.2f, x + s * 0.41f, y - s * 0.04f)
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, body.top, 0f, body.bottom, colors.giftLight, colors.giftDark, Shader.TileMode.CLAMP)
        c.drawRect(body, fill)
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, lid.top, 0f, lid.bottom, ColorUtils.blendARGB(colors.giftLight, Color.WHITE, 0.15f), colors.giftLight, Shader.TileMode.CLAMP)
        c.drawRoundRect(lid, s * 0.03f, s * 0.03f, fill)
        fill.shader = null
        val rw = s * 0.1f
        fill.color = colors.ribbon
        c.drawRect(x - rw / 2f, lid.top, x + rw / 2f, body.bottom, fill)
        c.drawRect(body.left, y + s * 0.13f - rw / 2f, body.right, y + s * 0.13f + rw / 2f, fill)
        // The bow: two loops and a knot.
        val loop = Path().apply {
            moveTo(x, lid.top)
            cubicTo(x - s * 0.34f, lid.top - s * 0.3f, x - s * 0.36f, lid.top + s * 0.02f, x, lid.top)
            moveTo(x, lid.top)
            cubicTo(x + s * 0.34f, lid.top - s * 0.3f, x + s * 0.36f, lid.top + s * 0.02f, x, lid.top)
        }
        c.drawPath(loop, fill)
        stroke.color = colors.ribbonEdge; stroke.strokeWidth = max(0.8f * d, s * 0.02f)
        c.drawPath(loop, stroke)
        fill.color = colors.ribbonEdge
        c.drawCircle(x, lid.top, s * 0.055f, fill)
    }

    /** A bell [s] tall round [x], [y], in gold, its clapper below and a small bow on top: the 123 key. */
    fun bell(c: Canvas, x: Float, y: Float, s: Float) {
        val top = y - s * 0.38f
        val lip = y + s * 0.3f
        val p = Path().apply {
            moveTo(x - s * 0.42f, lip)
            cubicTo(x - s * 0.28f, lip - s * 0.08f, x - s * 0.3f, top + s * 0.15f, x - s * 0.18f, top + s * 0.05f)
            quadTo(x, top - s * 0.06f, x + s * 0.18f, top + s * 0.05f)
            cubicTo(x + s * 0.3f, top + s * 0.15f, x + s * 0.28f, lip - s * 0.08f, x + s * 0.42f, lip)
            quadTo(x, lip + s * 0.09f, x - s * 0.42f, lip)
            close()
        }
        fill.color = colors.goldEdge
        c.drawCircle(x, lip + s * 0.07f, s * 0.08f, fill)
        fill.color = Color.BLACK; fill.shader = LinearGradient(x - s * 0.4f, 0f, x + s * 0.4f, 0f,
            intArrayOf(colors.goldDark, colors.goldLight, colors.goldDark), floatArrayOf(0f, 0.38f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(p, fill)
        fill.shader = null
        stroke.color = colors.goldEdge; stroke.strokeWidth = max(0.9f * d, s * 0.028f)
        c.drawPath(p, stroke)
        // A band near the lip.
        stroke.strokeWidth = max(0.7f * d, s * 0.02f)
        c.drawLine(x - s * 0.33f, lip - s * 0.07f, x + s * 0.33f, lip - s * 0.07f, stroke)
        // The bow.
        fill.color = colors.scarf
        c.drawPath(Path().apply {
            moveTo(x, top); lineTo(x - s * 0.2f, top - s * 0.12f); lineTo(x - s * 0.2f, top + s * 0.08f); close()
            moveTo(x, top); lineTo(x + s * 0.2f, top - s * 0.12f); lineTo(x + s * 0.2f, top + s * 0.08f); close()
        }, fill)
        c.drawCircle(x, top, s * 0.05f, fill)
        sparkle(c, x - s * 0.14f, y - s * 0.08f, s * 0.12f)
    }

    /** A round clock [s] across round [x], [y], both hands on twelve: midnight. The emoji key. */
    fun clock(c: Canvas, x: Float, y: Float, s: Float) {
        val r = s * 0.42f
        // Two little bells on top, an alarm clock's.
        fill.color = colors.goldDark
        c.drawCircle(x - r * 0.68f, y - r * 0.78f, r * 0.3f, fill)
        c.drawCircle(x + r * 0.68f, y - r * 0.78f, r * 0.3f, fill)
        fill.color = Color.BLACK; fill.shader = RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.4f, colors.goldLight, colors.goldDark, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill)
        fill.shader = null
        fill.color = 0xFFFFFBF0.toInt()
        c.drawCircle(x, y, r * 0.8f, fill)
        stroke.color = 0xFF3A2A1A.toInt()
        for (k in 0 until 12) {
            val a = (k * PI / 6).toFloat()
            stroke.strokeWidth = max(0.6f * d, r * if (k % 3 == 0) 0.07f else 0.035f)
            val r0 = r * if (k % 3 == 0) 0.58f else 0.64f
            c.drawLine(x + sin(a) * r0, y - cos(a) * r0, x + sin(a) * r * 0.72f, y - cos(a) * r * 0.72f, stroke)
        }
        // Both hands up: midnight.
        stroke.strokeWidth = max(1.2f * d, r * 0.1f)
        c.drawLine(x, y, x, y - r * 0.38f, stroke)
        stroke.strokeWidth = max(0.9f * d, r * 0.06f)
        c.drawLine(x, y, x, y - r * 0.6f, stroke)
        fill.color = colors.scarf
        c.drawCircle(x, y, r * 0.08f, fill)
    }

    /** A four-pointed glint [s] across. */
    fun sparkle(c: Canvas, x: Float, y: Float, s: Float) {
        fill.color = 0xF2FFFFFF.toInt()
        val h = s / 2f; val k = s * 0.12f
        c.drawPath(Path().apply {
            moveTo(x, y - h); quadTo(x + k, y - k, x + h, y); quadTo(x + k, y + k, x, y + h)
            quadTo(x - k, y + k, x - h, y); quadTo(x - k, y - k, x, y - h); close()
        }, fill)
    }

    /**
     * The key's function as a small round badge at [x], [y], [r] in radius: [icon] (the badge's own copy of the
     * key's icon, see [NewYearOverlay]) drawn in the badge ink, or the key's [text] (the 123 key) in [typeface].
     */
    fun badge(c: Canvas, x: Float, y: Float, r: Float, icon: Drawable?, text: String?, typeface: Typeface) {
        fill.color = 0x40000000
        c.drawCircle(x, y + r * 0.1f, r * 1.04f, fill)
        fill.color = colors.badgeGround
        c.drawCircle(x, y, r, fill)
        stroke.color = colors.badgeRing; stroke.strokeWidth = max(1f * d, r * 0.1f)
        c.drawCircle(x, y, r - stroke.strokeWidth / 2f, stroke)
        if (icon != null) {
            val half = r * 0.62f
            icon.alpha = 255
            icon.setTint(colors.badgeInk)
            icon.setBounds((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
            icon.draw(c)
        } else if (text != null) {
            val bold = Typeface.create(typeface, Typeface.BOLD)
            if (badgeText.typeface != bold) badgeText.typeface = bold
            badgeText.color = colors.badgeInk
            badgeText.textSize = r * 0.9f
            while (badgeText.measureText(text) > r * 1.6f && badgeText.textSize > 4f) badgeText.textSize *= 0.92f
            val fm = badgeText.fontMetrics
            c.drawText(text, x, y - (fm.ascent + fm.descent) / 2f, badgeText)
        }
    }

    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private companion object {
        /** A drip shorter than this is left out. */
        const val MIN_DRIP_DP = 1f
    }
}

/** The colors of one New Year look's pictures (see [NewYearArt]). */
data class NewYearColors(
    val flakes: List<Int>,
    val twig: Int,
    val needleDark: Int,
    val needleLight: Int,
    val needleTip: Int,
    /** How many needles get a light (or frosted) tip, 0..1. */
    val tipShare: Float,
    val wire: Int,
    val wireShade: Int,
    val socket: Int,
    val bulbs: List<Int>,
    val bulbOutline: Int = 0,
    /** How far a bulb's glow reaches, in bulb heights, and how strong it is at its middle (0..255). */
    val glowReach: Float = 1.6f,
    val glowAlpha: Int = 0x70,
    val capLight: Int,
    val capMid: Int,
    val capDark: Int,
    val snowTop: Int = 0xFFFFFFFF.toInt(),
    val snowBottom: Int = 0xFFE3EEF8.toInt(),
    val snowShadow: Int = 0x4A3C5A80,
    val goldLight: Int = 0xFFFFE590.toInt(),
    val goldDark: Int = 0xFFD99A1E.toInt(),
    val goldEdge: Int = 0xFF8A5A0C.toInt(),
    val scarf: Int = 0xFFD2232A.toInt(),
    val giftLight: Int = 0xFFE8384A.toInt(),
    val giftDark: Int = 0xFFA81828.toInt(),
    val ribbon: Int = 0xFFFFD45A.toInt(),
    val ribbonEdge: Int = 0xFFB07A10.toInt(),
    val badgeGround: Int,
    val badgeRing: Int,
    val badgeInk: Int,
)
