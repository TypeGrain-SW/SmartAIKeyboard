package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.PartEdit
import kotlin.math.max

/**
 * The part being chosen (#702): the waveform with the part between its two edges and the places cut out. A tap puts the
 * play marker there, or puts a place cut out back.
 */
@SuppressLint("ViewConstructor") // built in code only, like the rest of Settings
internal class PartView(context: Context, private val part: SoundPart, colors: PartColors, private val on: Actions) :
    TrackView(context, part.track, part.rate, colors) {
    interface Actions {
        /** An edge is being dragged: the edit as it is now. */
        fun onDrag(edit: PartEdit)
        fun onDragEnd()
        fun onMarker(at: Int)
        fun onPutBack(cut: Cut)
        /** Another stretch of the sound is shown. */
        fun onWindow()
    }

    private val cutLabel = context.getString(R.string.part_cut_label)

    override fun onDraw(canvas: Canvas) {
        if (!ready) return
        val edit = part.edit
        val l = left
        val r = right
        ruler(canvas)
        fill.color = colors.faint
        canvas.drawRect(l, top, r, bottom, fill)
        fill.color = colors.chosen
        edit.parts.forEach { canvas.drawRect(xOf(it.start).coerceIn(l, r), top, xOf(it.end).coerceIn(l, r), bottom, fill) }
        edit.cuts.forEach { hatch(canvas, max(l, xOf(it.start)), minOf(r, xOf(it.end))) }
        wave(canvas, part.outline, waveHeight / 2 - 14 * dp) { if (it >= edit.start && it < edit.end && edit.cutAt(it) == null) colors.accent else colors.quiet }
        edit.cuts.forEach { label(canvas, xOf(it.start), xOf(it.end)) }
        edges(canvas, Cut(edit.start, edit.end))
        marker(canvas, part.marker)
    }

    private fun hatch(canvas: Canvas, l: Float, r: Float) {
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
        val y = middle
        val h = 9 * dp + 4 * sp
        box.set(x - w / 2, y - h, x + w / 2, y + h)
        fill.color = colors.accent
        canvas.drawRoundRect(box, h, h, fill)
        words.color = colors.onAccent
        canvas.drawText(cutLabel, x, y + 4 * sp, words)
    }

    override fun edges(): Cut = Cut(part.edit.start, part.edit.end)
    override fun onEdge(atStart: Boolean, at: Int) = on.onDrag(if (atStart) part.edit.withStart(at) else part.edit.withEnd(at))
    override fun onEdgeEnd() = on.onDragEnd()
    override fun onWindow() = on.onWindow()

    override fun onTap(at: Int) {
        val cut = part.edit.cutAt(at)
        if (cut != null) on.onPutBack(cut) else on.onMarker(at)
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
        part.track.show(at - part.window.length / 2, part.window.length)
        onWindow()
        return true
    }
}
