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
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.PartEdit
import kotlin.math.abs
import kotlin.math.max

/** The colors a [SoundPart] is drawn in, from the page's own. */
internal class PartColors(val ink: Int, val accent: Int, val onAccent: Int, val marker: Int) {
    val quiet = ColorUtils.setAlphaComponent(ink, 0x50)
    val faint = ColorUtils.setAlphaComponent(ink, 0x14)
    val chosen = ColorUtils.setAlphaComponent(accent, 0x30)
}

/**
 * The part being chosen (#702): a ruler, the waveform with the part between two edges, each with a flag under it to drag,
 * the places cut out, and the play marker. A drag elsewhere moves along the sound, two fingers zoom, a tap puts the
 * marker there or puts a place cut out back. The flags lie outside the part, so two close edges never hide each other.
 * Time runs left to right on every screen, as on a recorder.
 */
@SuppressLint("ViewConstructor") // built in code only, like the rest of Settings
internal class PartView(context: Context, private val part: SoundPart, private val colors: PartColors, private val on: Actions) : View(context) {
    interface Actions {
        /** An edge is being dragged: the edit as it is now. */
        fun onDrag(edit: PartEdit)
        fun onDragEnd()
        fun onMarker(at: Int)
        fun onPutBack(cut: Cut)
        /** Another stretch of the sound is shown. */
        fun onWindow()
    }

    private enum class Grip { START, END, WINDOW }

    private val dp = context.resources.displayMetrics.density
    private val sp = dp * context.resources.configuration.fontScale
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 11 * sp }
    private val path = Path()
    private val box = RectF()
    private val cutLabel = context.getString(R.string.part_cut_label)

    private val top = 16 * dp + 14 * sp
    private val waveHeight = 142 * dp
    private val flagW = 28 * dp
    private val flagH = 32 * dp
    /** The window is drawn this far from the view's sides, so the flags of its edges are in view. */
    private val inset = 30 * dp

    private var grip: Grip? = null
    private var gripOff = 0f
    private var downX = 0f
    private var downWindow = part.window
    private var moved = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            moved = true
            part.zoom(d.scaleFactor, sampleAt(d.focusX))
            on.onWindow()
            return true
        }
    })

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize((top + waveHeight + flagH + 2 * dp).toInt(), heightMeasureSpec))
    }

    private fun xOf(sample: Int): Float = inset + (sample - part.window.start).toFloat() / part.window.length * (width - 2 * inset)
    private fun sampleAt(x: Float): Int = (part.window.start + (x - inset).toDouble() / (width - 2 * inset) * part.window.length).toInt()

    override fun onDraw(canvas: Canvas) {
        if (width <= 2 * inset) return
        val edit = part.edit
        val bottom = top + waveHeight
        ruler(canvas)
        val left = max(0f, xOf(0))
        val right = minOf(width.toFloat(), xOf(edit.total))
        fill.color = colors.faint
        canvas.drawRect(left, top, right, bottom, fill)
        fill.color = colors.chosen
        val a = xOf(edit.start)
        val b = xOf(edit.end)
        edit.parts.forEach { canvas.drawRect(xOf(it.start).coerceIn(left, right), top, xOf(it.end).coerceIn(left, right), bottom, fill) }
        edit.cuts.forEach { hatch(canvas, max(left, xOf(it.start)), minOf(right, xOf(it.end)), bottom) }
        wave(canvas, edit, left, right)
        edit.cuts.forEach { label(canvas, xOf(it.start), xOf(it.end)) }
        edge(canvas, a, bottom, atStart = true)
        edge(canvas, b, bottom, atStart = false)
        marker(canvas, xOf(part.marker), bottom)
    }

    private fun ruler(canvas: Canvas) {
        val perSecond = (width - 2 * inset) * part.rate / part.window.length
        val step = STEPS.firstOrNull { it * perSecond >= 52 * dp } ?: STEPS.last()
        val small = step / 5f
        words.color = colors.ink
        words.alpha = 0xB0
        fill.color = colors.quiet
        val first = (sampleAt(0f).coerceAtLeast(0) / part.rate / small).toInt()
        var i = first
        while (true) {
            val t = i * small
            val x = xOf((t * part.rate).toInt())
            if (x > width || t * part.rate > part.edit.total) break
            val big = i % 5 == 0
            if (x >= 0) canvas.drawRect(x - dp / 2, 0f, x + dp / 2, (if (big) 7 else 4) * dp, fill)
            if (big) {
                val text = PartTime.short(t.toInt())
                val half = words.measureText(text) / 2
                if (x - half >= 0 && x + half <= width) canvas.drawText(text, x, 9 * dp + 11 * sp, words)
            }
            i++
        }
    }

    private fun wave(canvas: Canvas, edit: PartEdit, left: Float, right: Float) {
        val mid = top + waveHeight / 2 + 4 * dp
        val reach = waveHeight / 2 - 14 * dp
        val pitch = 3 * dp
        var x = left
        while (x < right) {
            val from = sampleAt(x)
            val to = max(from + 1, sampleAt(x + pitch))
            val used = from >= edit.start && from < edit.end && edit.cutAt(from) == null
            val read = from < part.outline.size
            fill.color = if (used && read) colors.accent else colors.quiet
            val h = if (read) max(dp, part.outline.level(from, to) * reach) else dp / 2
            box.set(x, mid - h, x + 2 * dp, mid + h)
            canvas.drawRoundRect(box, dp, dp, fill)
            x += pitch
        }
    }

    private fun hatch(canvas: Canvas, l: Float, r: Float, bottom: Float) {
        if (r <= l) return
        canvas.save()
        canvas.clipRect(l, top, r, bottom)
        line.color = colors.quiet
        line.strokeWidth = 1.2f * dp
        var x = l - waveHeight
        while (x < r) {
            canvas.drawLine(x, bottom, x + waveHeight, top, line)
            x += 7 * dp
        }
        canvas.restore()
    }

    private fun label(canvas: Canvas, l: Float, r: Float) {
        val w = words.measureText(cutLabel) + 16 * dp
        if (r - l < 20 * dp) return
        val x = (l + r) / 2
        val y = top + waveHeight / 2 + 4 * dp
        val h = 9 * dp + 4 * sp
        box.set(x - w / 2, y - h, x + w / 2, y + h)
        fill.color = colors.accent
        canvas.drawRoundRect(box, h, h, fill)
        words.color = colors.onAccent
        canvas.drawText(cutLabel, x, y + 4 * sp, words)
    }

    /** An edge at [x] with its flag under the wave, outside the part. */
    private fun edge(canvas: Canvas, x: Float, bottom: Float, atStart: Boolean) {
        if (x < -flagW || x > width + flagW) return
        fill.color = colors.accent
        canvas.drawRect(x - dp, top, x + dp, bottom, fill)
        box.set(if (atStart) x - flagW + dp else x - dp, bottom, if (atStart) x + dp else x + flagW - dp, bottom + flagH)
        val r = 10 * dp
        path.rewind()
        // The corner at the edge is square: the flag hangs on it.
        path.addRoundRect(box, if (atStart) floatArrayOf(r, r, 0f, 0f, r, r, r, r) else floatArrayOf(0f, 0f, r, r, r, r, r, r), Path.Direction.CW)
        canvas.drawPath(path, fill)
        line.color = colors.onAccent
        line.strokeWidth = 2 * dp
        val y = box.centerY()
        for (d in intArrayOf(-1, 1)) {
            canvas.drawLine(box.centerX() + d * 4 * dp, y - 5 * dp, box.centerX() + d * 9 * dp, y, line)
            canvas.drawLine(box.centerX() + d * 9 * dp, y, box.centerX() + d * 4 * dp, y + 5 * dp, line)
        }
    }

    private fun marker(canvas: Canvas, x: Float, bottom: Float) {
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

    /** The edge under a finger at ([x], [y]): its flag, or its line in the wave; the nearer one of two. */
    private fun edgeAt(x: Float, y: Float): Grip? {
        val a = xOf(part.edit.start)
        val b = xOf(part.edit.end)
        val low = y > top + waveHeight - 6 * dp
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
        scale.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                moved = false
                downX = event.x
                downWindow = part.window
                grip = edgeAt(event.x, event.y) ?: Grip.WINDOW
                gripOff = when (grip) {
                    Grip.START -> event.x - xOf(part.edit.start)
                    Grip.END -> event.x - xOf(part.edit.end)
                    else -> 0f
                }
                if (grip != Grip.WINDOW) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (grip != Grip.WINDOW) on.onDragEnd()
                grip = null // two fingers zoom
                moved = true
            }
            MotionEvent.ACTION_MOVE -> drag(event.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (grip == Grip.START || grip == Grip.END) on.onDragEnd()
                val tapped = event.actionMasked == MotionEvent.ACTION_UP && !moved
                grip = null
                parent?.requestDisallowInterceptTouchEvent(false)
                if (tapped) {
                    tap(event.x)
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
            Grip.START -> on.onDrag(part.edit.withStart(sampleAt(x - gripOff)))
            Grip.END -> on.onDrag(part.edit.withEnd(sampleAt(x - gripOff)))
            Grip.WINDOW -> {
                part.show(downWindow.start - ((x - downX).toDouble() / (width - 2 * inset) * downWindow.length).toInt(), downWindow.length)
                on.onWindow()
            }
            null -> Unit
        }
    }

    private fun tap(x: Float) {
        val at = sampleAt(x).coerceIn(0, part.edit.total)
        val cut = part.edit.cutAt(at)
        if (cut != null) on.onPutBack(cut) else on.onMarker(at)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        /** The ruler's labelled steps, in seconds. */
        val STEPS = intArrayOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 1800, 3600)
    }
}

/** The whole sound in a strip (#702), what the waveform shows framed: a touch goes there. */
@SuppressLint("ViewConstructor") // built in code only
internal class PartStrip(context: Context, private val part: SoundPart, private val colors: PartColors, private val onWindow: () -> Unit) : View(context) {
    private val dp = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = colors.ink }
    private val box = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize((48 * dp).toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val edit = part.edit
        val y0 = 5 * dp
        val y1 = height - 5 * dp
        box.set(0f, y0, width.toFloat(), y1)
        fill.color = colors.faint
        canvas.drawRoundRect(box, 8 * dp, 8 * dp, fill)
        val mid = (y0 + y1) / 2
        val pitch = 3 * dp
        var x = dp
        while (x < width - dp) {
            val from = (x / width * edit.total.toLong()).toInt()
            val to = max(from + 1, ((x + pitch) / width * edit.total.toLong()).toInt())
            val read = from < part.outline.size
            fill.color = if (read && from >= edit.start && from < edit.end && edit.cutAt(from) == null) colors.accent else colors.quiet
            val h = if (read) max(dp, part.outline.level(from, to) * (y1 - y0) * 0.42f) else dp / 2
            box.set(x, mid - h, x + 2 * dp, mid + h)
            canvas.drawRoundRect(box, dp, dp, fill)
            x += pitch
        }
        val w = part.window
        // Never too narrow to see, in a sound of an hour.
        val l = w.start.toFloat() / edit.total * width
        val r = max(l + 10 * dp, w.end.toFloat() / edit.total * width)
        val over = max(0f, r - (width - dp))
        box.set(max(dp, l - over), y0, r - over, y1)
        canvas.drawRoundRect(box, 5 * dp, 5 * dp, frame)
    }

    @SuppressLint("ClickableViewAccessibility") // a shortcut of the waveform's own scrolling; nothing to click
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN && event.actionMasked != MotionEvent.ACTION_MOVE) return true
        parent?.requestDisallowInterceptTouchEvent(true)
        val at = (event.x / width * part.edit.total.toLong()).toInt()
        part.show(at - part.window.length / 2, part.window.length)
        onWindow()
        return true
    }
}
