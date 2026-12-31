package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightPress

/**
 * Two rows of tiny keys lit by one [effect], for the effect picker. Reactive effects get a pretend
 * press now and then so they show what they do. Animation stops by itself while scrolled off screen
 * (an off-screen view is not drawn, so it does not ask for the next frame).
 */
class LightPreviewView(context: Context, private val effect: LightEffect) : View(context) {

    var theme: KeyboardTheme? = null
        set(value) { field = value; invalidate() }

    var chosen = false
        set(value) { field = value; invalidate() }

    /** The effect's speed in percent (#51); the next frame shows it. */
    var speedPct = 100

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val presses = ArrayList<LightPress>()
    private var nextPressMs = 0L
    private var pressIndex = 0

    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat(); val h = height.toFloat()
        val corner = 10 * density
        paint.style = Paint.Style.FILL
        paint.color = t.deck
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, corner, corner, paint)

        if (effect.reactive && now >= nextPressMs) {
            val i = PRESS_ORDER[pressIndex++ % PRESS_ORDER.size]
            presses += LightPress((i % COLS + 0.5f) / COLS, (i / COLS + 0.5f) / ROWS, now)
            nextPressMs = now + PRESS_EVERY_MS
        }
        presses.removeAll { now - it.atMs > KeyLights.PRESS_LIFE_MS }

        val pad = 8 * density; val gap = 4 * density; val r = 3 * density
        val keyW = (w - 2 * pad - (COLS - 1) * gap) / COLS
        val keyH = (h - 2 * pad - (ROWS - 1) * gap) / ROWS
        for (row in 0 until ROWS) for (col in 0 until COLS) {
            val left = pad + col * (keyW + gap); val top = pad + row * (keyH + gap)
            val p = t.letterAt(row + 1, (col + 0.5f) / COLS)
            paint.style = Paint.Style.FILL
            paint.color = p.side
            rect.set(left, top + density, left + keyW, top + keyH)
            canvas.drawRoundRect(rect, r, r, paint)
            paint.color = p.top
            rect.set(left, top, left + keyW, top + keyH - density)
            canvas.drawRoundRect(rect, r, r, paint)
            val light = KeyLights.light(effect, (col + 0.5f) / COLS, (row + 0.5f) / ROWS, now, presses, speedPct)
            if (light != 0) {
                paint.color = (light and 0x00FFFFFF) or (((light ushr 24) * 0.45f).toInt() shl 24)
                canvas.drawRoundRect(rect, r, r, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f * density
                paint.color = light
                canvas.drawRoundRect(rect, r, r, paint)
            }
        }
        if (chosen) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * density
            paint.color = t.accent.top
            rect.set(1.5f * density, 1.5f * density, w - 1.5f * density, h - 1.5f * density)
            canvas.drawRoundRect(rect, corner, corner, paint)
        }
        if (effect.animated || effect.reactive) postInvalidateDelayed(FRAME_MS)
    }

    private companion object {
        const val ROWS = 2
        const val COLS = 5
        const val FRAME_MS = 40L
        const val PRESS_EVERY_MS = 1100L
        val PRESS_ORDER = intArrayOf(1, 7, 3, 5, 9, 0, 6)
    }
}
