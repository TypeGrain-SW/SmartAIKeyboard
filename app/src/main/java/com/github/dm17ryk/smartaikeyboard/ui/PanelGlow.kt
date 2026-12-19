package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.LegendGlow
import kotlin.math.ceil

/**
 * Text on a panel's deck that can take the panel's glow ([DeckPanelColors.glow], #593): a band of the glow's
 * color [HALO_DP] wide right round each letter, then the glow's soft fade, so a light line of the deck that
 * runs under the text stops short of its strokes.
 */
@SuppressLint("AppCompatCustomView")
internal open class PanelText(context: Context) : TextView(context) {

    /** The glow round the letters; null for none. */
    var glow: LegendGlow? = null
        set(value) {
            if (field == value) return
            field = value
            val d = resources.displayMetrics.density
            if (value == null) setShadowLayer(0f, 0f, 0f, 0) else setShadowLayer(value.radiusDp * d, 0f, value.dyDp * d, value.color)
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val g = glow ?: return super.onDraw(canvas)
        // The letters' outline in the glow's color first (TextView sets only the paint's color as it draws),
        // then the letters over it.
        val p = paint
        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = 2 * HALO_DP * resources.displayMetrics.density
        p.colorFilter = PorterDuffColorFilter(g.color, PorterDuff.Mode.SRC_IN)
        super.onDraw(canvas)
        p.style = Paint.Style.FILL
        p.strokeWidth = 0f
        p.colorFilter = null
        super.onDraw(canvas)
    }

    companion object {
        /** How far the glow's solid band reaches out from a stroke. */
        const val HALO_DP = 1f
    }
}

/** Gives this text a panel's [glow] ([PanelText.glow]); nothing on other text, which never has one. */
internal fun TextView.panelGlow(glow: LegendGlow?) {
    if (this is PanelText) this.glow = glow
}

/**
 * [inner] with a [glow] round its shape, as [PanelText] has round its letters: for a panel's icons on the
 * deck (#593). Tint, alpha and state go to [inner]; the glow follows only its shape.
 */
internal class GlowDrawable(private val inner: Drawable, private val glow: LegendGlow, private val density: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = glow.color }
    private val offset = IntArray(2)
    private var halo: Bitmap? = null
    private var pad = 0

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val h = halo ?: makeHalo(b).also { halo = it }
        canvas.drawBitmap(h, (b.left - pad + offset[0]).toFloat(), b.top - pad + offset[1] + glow.dyDp * density, paint)
        inner.draw(canvas)
    }

    /** [inner]'s shape grown by [PanelText.HALO_DP] all round, then blurred: drawn in the glow's color it is the glow. */
    private fun makeHalo(b: Rect): Bitmap {
        val grow = PanelText.HALO_DP * density
        pad = ceil(grow).toInt()
        val shape = Bitmap.createBitmap(b.width() + 2 * pad, b.height() + 2 * pad, Bitmap.Config.ARGB_8888)
        val c = Canvas(shape)
        for (dx in -1..1) for (dy in -1..1) {
            val n = if (dx != 0 && dy != 0) DIAGONAL else 1f
            c.save()
            c.translate(pad - b.left + dx * grow * n, pad - b.top + dy * grow * n)
            inner.draw(c)
            c.restore()
        }
        // Half the glow's reach: a softer edge on the grown shape keeps the band next to the strokes solid.
        val blur = Paint().apply { maskFilter = BlurMaskFilter(glow.radiusDp * density / 2, BlurMaskFilter.Blur.NORMAL) }
        return shape.extractAlpha(blur, offset).also { shape.recycle() }
    }

    override fun onBoundsChange(bounds: Rect) {
        inner.bounds = bounds
        halo = null
    }

    override fun getIntrinsicWidth() = inner.intrinsicWidth
    override fun getIntrinsicHeight() = inner.intrinsicHeight
    override fun isStateful() = inner.isStateful
    override fun onStateChange(state: IntArray) = inner.setState(state)

    override fun setTintList(tint: ColorStateList?) = inner.setTintList(tint)

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
        paint.alpha = (glow.color ushr 24) * alpha / 255
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        /** A diagonal step's share on each axis, so the shape grows as far that way too. */
        const val DIAGONAL = 0.7071f
    }
}
