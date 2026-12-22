package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.Outline
import kotlin.math.abs
import kotlin.math.max

/** The colors a waveform is drawn in, from the page's own. */
internal class PartColors(val ink: Int, val accent: Int, val onAccent: Int, val marker: Int) {
    val quiet = ColorUtils.setAlphaComponent(ink, 0x50)
    val faint = ColorUtils.setAlphaComponent(ink, 0x14)
    val chosen = ColorUtils.setAlphaComponent(accent, 0x30)
}

/**
 * A sound's waveform to work on (#702), the ground of [PartView] and [BandsView]: a ruler, the wave, two edges each with
 * a flag under it to drag, and the play marker. A drag elsewhere moves along the sound, two fingers zoom, a tap is the
 * view's own ([onTap]). The flags lie outside what is between the edges, so two close edges never hide each other.
 * Time runs left to right on every screen, as on a recorder.
 */
internal abstract class TrackView(context: Context, protected val track: TrackWindow, private val rate: Int, protected val colors: PartColors) : View(context) {
    private enum class Grip { START, END, WINDOW }

    protected val dp = context.resources.displayMetrics.density
    protected val sp = dp * context.resources.configuration.fontScale
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    protected val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 11 * sp }
    protected val path = Path()
    protected val box = RectF()

    protected val top = 16 * dp + 14 * sp
    protected val waveHeight = 142 * dp
    protected val bottom = top + waveHeight
    /** The middle line of the wave, a little low: what is written on it is at the top. */
    protected val middle = top + waveHeight / 2 + 4 * dp
    private val flagW = 28 * dp
    private val flagH = 32 * dp
    /** The window is drawn this far from the view's sides, so the flags of its edges are in view. */
    private val inset = 30 * dp

    private var grip: Grip? = null
    private var gripOff = 0f
    private var downX = 0f
    private var downWindow = track.shown
    private var moved = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    /** An edge is being dragged by a finger. */
    protected val dragging: Boolean get() = moved && (grip == Grip.START || grip == Grip.END)
    protected val draggingStart: Boolean get() = grip == Grip.START

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            moved = true
            track.zoom(d.scaleFactor, sampleAt(d.focusX))
            onWindow()
            return true
        }
    }).apply { isQuickScaleEnabled = false } // a tap, then soon an edge dragged, is not a zoom

    /** The edges to drag, or null for none. */
    protected abstract fun edges(): Cut?
    /** The edge at the start, or the one at the end, is dragged to the sample [at]. */
    protected abstract fun onEdge(atStart: Boolean, at: Int)
    protected abstract fun onEdgeEnd()
    protected abstract fun onTap(at: Int)
    /** Another stretch of the sound is shown. */
    protected abstract fun onWindow()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize((bottom + flagH + 2 * dp).toInt(), heightMeasureSpec))
    }

    protected val ready: Boolean get() = width > 2 * inset

    protected fun xOf(sample: Int): Float = inset + (sample - track.shown.start).toFloat() / track.shown.length * (width - 2 * inset)
    protected fun sampleAt(x: Float): Int = (track.shown.start + (x - inset).toDouble() / (width - 2 * inset) * track.shown.length).toInt()
    /** How many samples [px] of the wave stand for. */
    protected fun samplesIn(px: Float): Int = (px.toDouble() / (width - 2 * inset) * track.shown.length).toInt()
    protected val left: Float get() = max(0f, xOf(0))
    protected val right: Float get() = minOf(width.toFloat(), xOf(track.total))

    protected fun ruler(canvas: Canvas) {
        val perSecond = (width - 2 * inset) * rate / track.shown.length
        val step = STEPS.firstOrNull { it * perSecond >= 52 * dp } ?: STEPS.last()
        val small = step / 5
        words.color = colors.ink
        words.alpha = 0xB0
        fill.color = colors.quiet
        var i = (sampleAt(0f).coerceAtLeast(0) / rate / small).toInt()
        while (true) {
            val t = i * small
            val x = xOf((t * rate).toInt())
            if (x > width || t * rate > track.total) break
            val big = i % 5 == 0
            if (x >= 0) canvas.drawRect(x - dp / 2, 0f, x + dp / 2, (if (big) 7 else 4) * dp, fill)
            if (big) {
                val text = if (step < 1) PartTime.tenths((t * rate).toInt(), rate) else PartTime.short(Math.round(t))
                val half = words.measureText(text) / 2
                if (x - half >= 0 && x + half <= width) canvas.drawText(text, x, 9 * dp + 11 * sp, words)
            }
            i++
        }
    }

    /** The wave of [outline], each bar in the color [colorOf] gives its sample. */
    protected inline fun wave(canvas: Canvas, outline: Outline, reach: Float, colorOf: (Int) -> Int) {
        val pitch = 3 * dp
        val end = right
        var x = left
        while (x < end) {
            val from = sampleAt(x)
            val to = max(from + 1, sampleAt(x + pitch))
            val read = from < outline.size
            fill.color = if (read) colorOf(from) else colors.quiet
            val h = if (read) max(dp, outline.level(from, to) * reach) else dp / 2
            box.set(x, middle - h, x + 2 * dp, middle + h)
            canvas.drawRoundRect(box, dp, dp, fill)
            x += pitch
        }
    }

    /** The two edges [at], each with its flag under the wave, outside what is between them. */
    protected fun edges(canvas: Canvas, at: Cut, color: Int = colors.accent, onColor: Int = colors.onAccent) {
        edge(canvas, xOf(at.start), atStart = true, color, onColor)
        edge(canvas, xOf(at.end), atStart = false, color, onColor)
    }

    private fun edge(canvas: Canvas, x: Float, atStart: Boolean, color: Int, onColor: Int) {
        if (x < -flagW || x > width + flagW) return
        fill.color = color
        canvas.drawRect(x - dp, top, x + dp, bottom, fill)
        box.set(if (atStart) x - flagW + dp else x - dp, bottom, if (atStart) x + dp else x + flagW - dp, bottom + flagH)
        val r = 10 * dp
        path.rewind()
        // The corner at the edge is square: the flag hangs on it.
        path.addRoundRect(box, if (atStart) floatArrayOf(r, r, 0f, 0f, r, r, r, r) else floatArrayOf(0f, 0f, r, r, r, r, r, r), Path.Direction.CW)
        canvas.drawPath(path, fill)
        line.color = onColor
        line.strokeWidth = 2 * dp
        val y = box.centerY()
        for (d in intArrayOf(-1, 1)) {
            canvas.drawLine(box.centerX() + d * 4 * dp, y - 5 * dp, box.centerX() + d * 9 * dp, y, line)
            canvas.drawLine(box.centerX() + d * 9 * dp, y, box.centerX() + d * 4 * dp, y + 5 * dp, line)
        }
    }

    protected fun marker(canvas: Canvas, at: Int) {
        val x = xOf(at)
        if (x < 0 || x > width) return
        fill.color = colors.marker
        canvas.drawRect(x - dp, top, x + dp, bottom, fill)
        path.rewind()
        path.moveTo(x - 7 * dp, top - 7 * dp)
        path.lineTo(x + 7 * dp, top - 7 * dp)
        path.lineTo(x, top + 3 * dp)
        path.close()
        canvas.drawPath(path, fill)
    }

    /** Whether [y] is where the flags hang, not in the wave. */
    private fun onFlags(y: Float) = y > bottom - 6 * dp

    /** The edge under a finger at ([x], [y]): its flag, or its line in the wave; the nearer one of two. */
    private fun edgeAt(x: Float, y: Float): Grip? {
        val e = edges() ?: return null
        val a = xOf(e.start)
        val b = xOf(e.end)
        val low = onFlags(y)
        val reach = (if (low) 26 else 14) * dp
        val toStart = abs(x - if (low) a - flagW / 2 else a)
        val toEnd = abs(x - if (low) b + flagW / 2 else b)
        return when {
            minOf(toStart, toEnd) > reach -> null
            toStart <= toEnd -> Grip.START
            else -> Grip.END
        }
    }

    @SuppressLint("ClickableViewAccessibility") // a tap calls performClick; the edges have their own buttons under the waveform
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        scale.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                moved = false
                downX = event.x
                downWindow = track.shown
                grip = edgeAt(event.x, event.y) ?: Grip.WINDOW
                gripOff = when (grip) {
                    Grip.START -> event.x - xOf(edges()!!.start)
                    Grip.END -> event.x - xOf(edges()!!.end)
                    else -> 0f
                }
                if (grip != Grip.WINDOW) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (grip == Grip.START || grip == Grip.END) onEdgeEnd()
                grip = null // two fingers zoom
                moved = true
            }
            MotionEvent.ACTION_MOVE -> drag(event.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val edge = grip == Grip.START || grip == Grip.END
                // A flag only lies over the sound: a tap on it means no place in it.
                val tapped = event.actionMasked == MotionEvent.ACTION_UP && !moved && !(edge && onFlags(event.y))
                grip = null
                parent?.requestDisallowInterceptTouchEvent(false)
                if (edge) onEdgeEnd()
                if (tapped) {
                    onTap(sampleAt(event.x).coerceIn(0, track.total))
                    performClick()
                }
            }
        }
        return true
    }

    private fun drag(x: Float) {
        if (!moved && abs(x - downX) < slop) return
        if (!moved) parent?.requestDisallowInterceptTouchEvent(true)
        moved = true
        when (grip) {
            Grip.START -> onEdge(true, sampleAt(x - gripOff))
            Grip.END -> onEdge(false, sampleAt(x - gripOff))
            Grip.WINDOW -> {
                track.show(downWindow.start - ((x - downX).toDouble() / (width - 2 * inset) * downWindow.length).toInt(), downWindow.length)
                onWindow()
            }
            null -> Unit
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        /** The ruler's labelled steps, in seconds. */
        val STEPS = floatArrayOf(0.1f, 0.2f, 0.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f, 600f, 1800f, 3600f)
    }
}
