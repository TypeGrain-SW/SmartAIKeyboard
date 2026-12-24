package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.sound.Cut

/** What a waveform shows (#702) of a sound [total] samples long: the stretch [shown], never less than [closest] samples. */
internal class TrackWindow(total: Int, private val closest: Int, first: Int) {
    var total = total
        private set
    var shown = Cut(0, minOf(total, first))
        private set

    /** The sound turned out [newTotal] long. */
    fun resize(newTotal: Int) {
        total = newTotal
        show(shown.start, shown.length)
    }

    /** Shows [length] samples from [start], as far as the sound goes. */
    fun show(start: Int, length: Int) {
        val n = length.coerceIn(minOf(total, closest), total)
        val s = start.coerceIn(0, total - n)
        shown = Cut(s, s + n)
    }

    /** Zooms by [by] (over 1 is closer), the sample [around] staying where it is. */
    fun zoom(by: Float, around: Int) {
        val n = (shown.length / by).toInt().coerceIn(minOf(total, closest), total)
        val share = (around - shown.start).toFloat() / shown.length
        show((around - share * n).toInt(), n)
    }

    /** Shows all of [cut], with a little around it. */
    fun showAll(cut: Cut) = show(cut.start - cut.length / 12, cut.length + cut.length / 6)

    /** Moves the window, no further than needed, so that [at] is in it. */
    fun bringIntoView(at: Int) {
        val edge = shown.length / 12
        if (at < shown.start + edge) show(at - edge, shown.length) else if (at > shown.end - edge) show(at + edge - shown.length, shown.length)
    }
}
