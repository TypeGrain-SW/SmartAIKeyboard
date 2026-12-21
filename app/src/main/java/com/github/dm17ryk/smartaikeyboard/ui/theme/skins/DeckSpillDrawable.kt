package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import kotlin.math.max

/**
 * A [DeckSpill] over the keys (#609), as the keys' container's foreground: one radial gradient, made again
 * only when the size changes, so a frame draws one rectangle and renders nothing.
 */
class DeckSpillDrawable(private val spill: DeckSpill) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) { paint.shader = null; return }
        val radius = spill.radius * max(bounds.width(), bounds.height())
        val stops = FloatArray(STOPS) { it / (STOPS - 1f) }
        val alpha = spill.color ushr 24
        val colors = IntArray(STOPS) { ColorUtils.setAlphaComponent(spill.color, (alpha * spill.share(stops[it])).toInt()) }
        paint.shader = RadialGradient(
            bounds.left + spill.x * bounds.width(), bounds.top + spill.y * bounds.height(),
            radius.coerceAtLeast(1f), colors, stops, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        if (paint.shader == null) return
        canvas.drawRect(bounds, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        /** Stops along the gradient: enough for the hole's edge and the fade to look smooth. */
        const val STOPS = 33
    }
}
