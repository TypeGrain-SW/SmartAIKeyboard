package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The deck pieces of #478 and #483: thin rings (bubbles in a membrane) and a screen's HUD frame. */
internal object DeckExtras {
    /** How many bubbles: one per this many [DeckLook.scaleDp] squares. */
    private const val BUBBLE_SPACING = 4.5f
    private const val BUBBLE_MIN = 0.2f
    /** A bubble's ring, half its width, as a share of [DeckLook.scaleDp]. */
    private const val BUBBLE_LINE = 0.02f

    /** Thin rings of [DeckLook.ink] of sizes up to [scalePx] across, scattered by the seed: bubbles. */
    fun bubbles(px: IntArray, w: Int, h: Int, look: DeckLook, scalePx: Float) {
        val s = max(2f, scalePx)
        val count = max(1, (w * h / (s * s * BUBBLE_SPACING)).toInt())
        val rng = SeededRandom(look.seed)
        val half = max(0.6f, s * BUBBLE_LINE)
        repeat(count) {
            val cx = rng.next() * w
            val cy = rng.next() * h
            val r = s * (BUBBLE_MIN + (1f - BUBBLE_MIN) * rng.next())
            ring(px, w, h, cx, cy, r, half, look.ink, look.amount)
        }
    }

    /** A soft-edged ring of [ink] round [cx], [cy] of radius [r], [half] px either side of it. */
    fun ring(px: IntArray, w: Int, h: Int, cx: Float, cy: Float, r: Float, half: Float, ink: Int, share: Float) {
        val reach = r + half + 1f
        val x0 = max(0, (cx - reach).toInt()); val x1 = min(w - 1, (cx + reach).toInt())
        val y0 = max(0, (cy - reach).toInt()); val y1 = min(h - 1, (cy + reach).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val d = sqrt((x + 0.5f - cx) * (x + 0.5f - cx) + (y + 0.5f - cy) * (y + 0.5f - cy))
            val cover = (half + 0.5f - kotlin.math.abs(d - r)).coerceIn(0f, 1f)
            if (cover > 0f) DeckTextures.blendAt(px, y * w + x, ink, share * cover)
        }
    }

    /** The HUD frame's corner, ticks and brackets, in dp. */
    private const val HUD_CORNER_DP = 5.3f
    private const val HUD_TICK_START_DP = 11f
    private const val HUD_TICK_STEP_DP = 9.5f
    private const val HUD_TICK_LONG_DP = 3.8f
    private const val HUD_TICK_SHORT_DP = 1.9f
    private const val HUD_TICK_MAJOR = 5
    private const val HUD_BRACKET_DP = 5.3f
    private const val HUD_BRACKET_IN_DP = 1.5f
    /** The chamfered line and the ticks are fainter than the brackets. */
    private const val HUD_LINE_ALPHA = 0.5f
    private const val HUD_TICK_ALPHA = 0.45f
    private const val HUD_BRACKET_WIDTH = 1.5f
    private const val GLOW_STEPS = 3
    private const val GLOW_ALPHA = 0.18f

    /**
     * A screen's HUD frame ([FrameStyle.HUD]) round [w] x [h]: a faint chamfered line, ruler ticks along its
     * bottom edge and bright brackets in its corners, all glowing [DeckFrame.glowDp] out.
     */
    fun drawHud(canvas: Canvas, f: DeckFrame, w: Float, h: Float, density: Float) {
        val i = f.insetDp * density + f.widthDp * density / 2f
        val l = i; val t = i; val r = w - i; val b = h - i
        val c = min(HUD_CORNER_DP * density, min(r - l, b - t) / 4f)
        val line = Path().apply {
            moveTo(l + c, t); lineTo(r - c, t); lineTo(r, t + c); lineTo(r, b - c)
            lineTo(r - c, b); lineTo(l + c, b); lineTo(l, b - c); lineTo(l, t + c); close()
        }
        val ticks = Path()
        var k = 0
        var x = l + HUD_TICK_START_DP * density
        while (x < r - HUD_TICK_START_DP * density) {
            val len = (if (k % HUD_TICK_MAJOR == 0) HUD_TICK_LONG_DP else HUD_TICK_SHORT_DP) * density
            ticks.moveTo(x, b); ticks.lineTo(x, b - len)
            x += HUD_TICK_STEP_DP * density
            k++
        }
        val inBy = HUD_BRACKET_IN_DP * density
        val a = HUD_BRACKET_DP * density
        val bl = l + inBy; val bt = t + inBy; val br = r - inBy; val bb = b - inBy
        val brackets = Path().apply {
            moveTo(bl, bt + a); lineTo(bl, bt); lineTo(bl + a, bt)
            moveTo(br - a, bt); lineTo(br, bt); lineTo(br, bt + a)
            moveTo(br, bb - a); lineTo(br, bb); lineTo(br - a, bb)
            moveTo(bl + a, bb); lineTo(bl, bb); lineTo(bl, bb - a)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        val alpha = f.color ushr 24
        fun pass(path: Path, width: Float, share: Float) {
            if (f.glowDp > 0f) for (s in GLOW_STEPS downTo 1) {
                stroke.strokeWidth = (width + f.glowDp * 2f * s / GLOW_STEPS) * density
                stroke.color = ColorUtils.setAlphaComponent(f.color, (alpha * share * GLOW_ALPHA * (GLOW_STEPS + 1 - s) / GLOW_STEPS).toInt())
                canvas.drawPath(path, stroke)
            }
            stroke.strokeWidth = width * density
            stroke.color = ColorUtils.setAlphaComponent(f.color, (alpha * share).toInt())
            canvas.drawPath(path, stroke)
        }
        pass(line, f.widthDp, HUD_LINE_ALPHA)
        pass(ticks, f.widthDp * 0.8f, HUD_TICK_ALPHA)
        pass(brackets, f.widthDp * HUD_BRACKET_WIDTH, 1f)
    }
}

/**
 * The suggestion strip's background in a skin with [DeckLook.stripFrame] (#478): [deck] with the frame drawn
 * round it, rendered once per size.
 */
class StripFrameDrawable(private val deck: Int, private val frame: DeckFrame, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var image: Bitmap? = null

    override fun onBoundsChange(bounds: Rect) {
        image = null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val bmp = image ?: Bitmap.createBitmap(b.width(), b.height(), Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            c.drawColor(deck)
            DeckFrames.draw(c, frame, b.width().toFloat(), b.height().toFloat(), density)
            image = bmp
        }
        canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
