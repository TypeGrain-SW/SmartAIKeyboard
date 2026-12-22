package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import kotlin.math.abs
import kotlin.math.max

/**
 * A recording's waveform with the sounds cut from it marked (#542): each cut a tinted band in [accent],
 * the sound in [ink]. Time runs left to right on every screen, as on a recorder.
 */
@SuppressLint("ViewConstructor") // built in code only, like the rest of Settings
internal class WaveformView(context: Context, private val ink: Int, private val accent: Int) : View(context) {
    private var samples = FloatArray(0)
    private var cuts: List<Cut> = emptyList()
    private val wave = Paint().apply { color = ink; strokeWidth = 1f; isAntiAlias = false }
    private val band = Paint().apply { color = Color.argb(BAND_ALPHA, Color.red(accent), Color.green(accent), Color.blue(accent)) }
    private val edge = Paint().apply { color = accent; strokeWidth = context.dp(1).toFloat() }

    /** Shows [samples] with [cuts] marked. */
    fun show(samples: FloatArray, cuts: List<Cut>) {
        this.samples = samples
        this.cuts = cuts
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(context.dp(HEIGHT_DP), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val n = samples.size
        if (w <= 0 || n == 0) return
        val h = height.toFloat()
        val mid = h / 2
        for (c in cuts) {
            val x0 = c.start.toFloat() * w / n
            val x1 = c.end.toFloat() * w / n
            canvas.drawRect(x0, 0f, max(x1, x0 + 1), h, band)
            canvas.drawLine(x0, 0f, x0, h, edge)
        }
        // Each column shows the loudest sample under it, against the loudest of all.
        val top = samples.maxOf { abs(it) }.takeIf { it > 0f } ?: 1f
        for (x in 0 until w) {
            val from = (x.toLong() * n / w).toInt()
            val to = max(from + 1, ((x + 1).toLong() * n / w).toInt()).coerceAtMost(n)
            var p = 0f
            for (i in from until to) p = max(p, abs(samples[i]))
            val half = max(0.5f, p / top * (mid - 1))
            canvas.drawLine(x + 0.5f, mid - half, x + 0.5f, mid + half, wave)
        }
    }

    private companion object {
        const val HEIGHT_DP = 72
        const val BAND_ALPHA = 0x40
    }
}
