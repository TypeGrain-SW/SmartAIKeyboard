package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.DraftPiece
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import kotlin.math.abs
import kotlin.math.max

/**
 * The sounds on their recording's waveform (#702): each a band in the color of its keys, with its number and the sign of
 * those keys. The sound picked has the two edges to drag; without one, the stretch that would be added has them. A tap
 * picks a sound, or the free place touched. While an edge is dragged its time is shown, and it goes to a quiet spot near it.
 */
@SuppressLint("ViewConstructor") // built in code only, like the rest of Settings
internal class BandsView(context: Context, private val cuts: SoundCuts, colors: PartColors, private val on: Actions) :
    TrackView(context, cuts.track, cuts.rate, colors) {
    interface Actions {
        fun onDrag(start: Int?, end: Int?)
        fun onDragEnd()
        fun onTouched(at: Int)
        /** The left out sound [click] was touched: it is heard. */
        fun onLeftOut(click: DraftPiece)
        /** Another stretch of the recording is shown. */
        fun onWindow()
    }

    private val dark = GroupLook.dark(colors.ink)
    private val signs = GroupLook.entries.associateWith { it.icon(context).apply { setTint(GroupLook.on(dark)) } }
    private val quietLabel = context.getString(R.string.cut_quiet_spot)
    private val dashes = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dp
        color = colors.ink
        pathEffect = DashPathEffect(floatArrayOf(3 * dp, 4 * dp), 0f)
    }
    /** Where the edge dragged was drawn to, or null. */
    private var quiet: Int? = null

    override fun onDraw(canvas: Canvas) {
        if (!ready) return
        val d = cuts.draft
        val l = left
        val r = right
        ruler(canvas)
        fill.color = colors.faint
        canvas.drawRect(l, top, r, bottom, fill)
        cuts.range?.let {
            fill.color = colors.chosen
            canvas.drawRect(xOf(it.start).coerceIn(l, r), top, xOf(it.end).coerceIn(l, r), bottom, fill)
        }
        d.pieces.forEachIndexed { i, p -> p.extent?.let { band(canvas, it, GroupLook.of(p.group).color(dark), i == cuts.picked, l, r) } }
        d.leftOut.forEach { leftOut(canvas, it.extent!!) }
        // A bar that reaches into a sound has its color: the first one may begin a little before it.
        val bar = samplesIn(3 * dp)
        // Below the badges.
        wave(canvas, cuts.outline, waveHeight / 2 - 30 * dp) { from ->
            val at = from + bar
            val i = d.indexAt(at).takeIf { it >= 0 } ?: d.indexAt(from)
            val range = cuts.range
            when {
                i >= 0 -> GroupLook.of(d.pieces[i].group).color(dark)
                range != null && at >= range.start && at < range.end -> colors.accent
                else -> colors.quiet
            }
        }
        d.pieces.forEachIndexed { i, p -> p.extent?.let { badge(canvas, i, it, GroupLook.of(p.group)) } }
        d.leftOut.forEach { crossed(canvas, it.extent!!) }
        val picked = cuts.picked
        cuts.edges?.let { if (picked >= 0) edges(canvas, it, GroupLook.of(d.pieces[picked].group).color(dark), GroupLook.on(dark)) else edges(canvas, it) }
        if (dragging) dragged(canvas) else marker(canvas, cuts.marker)
    }

    private fun band(canvas: Canvas, at: Cut, color: Int, picked: Boolean, l: Float, r: Float) {
        val a = xOf(at.start)
        val b = xOf(at.end)
        if (b < l || a > r) return
        fill.color = ColorUtils.setAlphaComponent(color, if (picked) 0x50 else 0x26)
        canvas.drawRect(max(a, l), top, minOf(b, r), bottom, fill)
        if (picked) return
        fill.color = ColorUtils.setAlphaComponent(color, 0xC0)
        canvas.drawRect(a, top, a + 1.5f * dp, bottom, fill)
        canvas.drawRect(b - 1.5f * dp, top, b, bottom, fill)
    }

    /** The band of a sound left out (#696): grey, and never too narrow to be seen. */
    private fun leftOut(canvas: Canvas, at: Cut) {
        val (a, b) = leftOutAt(at)
        fill.color = colors.quiet
        canvas.drawRect(a, top, b, bottom, fill)
    }

    private fun leftOutAt(at: Cut): Pair<Float, Float> {
        val middle = xOf((at.start + at.end) / 2)
        val half = max((xOf(at.end) - xOf(at.start)) / 2, LEFT_OUT_DP * dp / 2)
        return middle - half to middle + half
    }

    /** Its badge, a cross on grey, under the row of the sounds' badges so that it covers none. */
    private fun crossed(canvas: Canvas, at: Cut) {
        val x = leftOutAt(at).let { (a, b) -> (a + b) / 2 }
        if (x < 0 || x > width) return
        val r = 9 * dp
        val y = top + 38 * dp
        fill.color = colors.ink
        canvas.drawCircle(x, y, r, fill)
        line.color = if (dark) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()
        line.strokeWidth = 2 * dp
        val d = 3.5f * dp
        canvas.drawLine(x - d, y - d, x + d, y + d, line)
        canvas.drawLine(x - d, y + d, x + d, y - d, line)
    }

    /** The number of sound [i] and the sign of its keys, at the top of its band; the sign alone where bands are narrow. */
    private fun badge(canvas: Canvas, i: Int, at: Cut, look: GroupLook) {
        val a = xOf(at.start)
        val b = xOf(at.end)
        if (b < 0 || a > width) return
        val sign = checkNotNull(signs[look])
        val size = 14 * dp
        words.color = GroupLook.on(dark)
        val number = (i + 1).toString()
        val numberW = words.measureText(number)
        // Two sounds close together: their badges must not lie over each other.
        val room = (cuts.draft.pieces.getOrNull(i + 1)?.extent?.let { xOf(it.start) } ?: Float.MAX_VALUE) - a
        val full = size + numberW + 13 * dp
        val w = if (room >= full + 2 * dp) full else size + 6 * dp
        val x = if (b - a >= w) (a + b - w) / 2 else a
        val h = 20 * dp
        val y = top + 5 * dp
        box.set(x, y, x + w, y + h)
        fill.color = look.color(dark)
        canvas.drawRoundRect(box, h / 2, h / 2, fill)
        if (w == full) canvas.drawText(number, x + 6 * dp + numberW / 2, y + h / 2 + 4 * sp, words)
        val s = if (w == full) x + 8 * dp + numberW else x + 3 * dp
        sign.setBounds(s.toInt(), (y + (h - size) / 2).toInt(), (s + size).toInt(), (y + (h + size) / 2).toInt())
        sign.draw(canvas)
    }

    /** The time of the edge under the finger, and that it lies at a quiet spot. */
    private fun dragged(canvas: Canvas) {
        val e = cuts.edges ?: return
        val at = if (draggingStart) e.start else e.end
        val x = xOf(at)
        val still = quiet == at
        if (still) canvas.drawLine(x, top, x, bottom, dashes)
        val time = PartTime.hundredths(at, cuts.rate)
        words.textSize = 15 * sp
        val w = max(words.measureText(time), if (still) quietWidth() else 0f) + 22 * dp
        val h = (if (still) 42 else 26) * sp / 1f
        val y = top + 32 * dp
        val c = x.coerceIn(w / 2, max(w / 2, width - w / 2))
        box.set(c - w / 2, y, c + w / 2, y + h)
        fill.color = colors.ink
        canvas.drawRoundRect(box, 10 * dp, 10 * dp, fill)
        words.color = if (dark) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawText(time, c, y + 18 * sp, words)
        words.textSize = 11 * sp
        if (still) canvas.drawText(quietLabel, c, y + 34 * sp, words)
    }

    private fun quietWidth(): Float {
        words.textSize = 11 * sp
        return words.measureText(quietLabel).also { words.textSize = 15 * sp }
    }

    override fun edges(): Cut? = cuts.edges

    override fun onEdge(atStart: Boolean, at: Int) {
        quiet = cuts.quietSpot(at, samplesIn(10 * dp))
        val to = quiet ?: at
        if (atStart) on.onDrag(to, null) else on.onDrag(null, to)
    }

    override fun onEdgeEnd() {
        quiet = null
        on.onDragEnd()
    }

    override fun onTap(at: Int) {
        // A click's band is narrower than a finger: near it is on it, but where a sound is, or far from it in time.
        val reach = minOf(samplesIn(NEAR_DP * dp), RecordingCleanup.ms(NEAR_MS, cuts.rate))
        val near = cuts.draft.leftOut.indices.minByOrNull { abs(middleOf(it) - at) }?.takeIf { abs(middleOf(it) - at) <= reach }
        if (near != null && cuts.draft.indexAt(at) < 0) on.onLeftOut(cuts.draft.leftOut[near]) else on.onTouched(at)
    }

    private fun middleOf(i: Int): Int = cuts.draft.leftOut[i].extent!!.let { (it.start + it.end) / 2 }

    override fun onWindow() = on.onWindow()

    private companion object {
        /** The narrowest band a sound left out is drawn as. */
        const val LEFT_OUT_DP = 4
        /** A tap this near to one is on it. */
        const val NEAR_DP = 16
        /** But no further than this: with a whole minute shown, a finger's width is seconds. */
        const val NEAR_MS = 300
    }
}
