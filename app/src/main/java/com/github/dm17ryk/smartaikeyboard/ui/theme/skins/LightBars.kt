package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader

/** Builds a [KeyDecor.LightBar] for a face of a given size (#494), once per size. */
internal object LightBars {
    /** How strong the glow is next to the bar, as a share of the ink's own alpha. */
    private const val GLOW_SHARE = 0.55f

    /**
     * The bar of [d] on a face [w] x [h] px into [bar], and its glow round it into [glow], whose [glowPaint]
     * takes a shader fading from the bar's middle out to nothing (the face's own coordinates).
     */
    fun build(d: KeyDecor.LightBar, w: Float, h: Float, density: Float, glow: Path, glowPaint: Paint, bar: Path) {
        val half = d.heightDp * density / 2f
        val g = d.glowDp * density
        val cy = h * d.y
        val l = w * d.inset
        val r = w - l
        if (r - l < 2 * half) return
        bar.addRoundRect(l, cy - half, r, cy + half, half, half, Path.Direction.CW)
        if (g <= 0f) return
        glow.addRoundRect(l - g, cy - half - g, r + g, cy + half + g, half + g, half + g, Path.Direction.CW)
        val a = ((d.ink ushr 24) * GLOW_SHARE).toInt()
        val soft = (a shl 24) or (d.ink and 0x00FFFFFF)
        val clear = d.ink and 0x00FFFFFF
        glowPaint.shader = LinearGradient(0f, cy - half - g, 0f, cy + half + g, intArrayOf(clear, soft, clear), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }
}
