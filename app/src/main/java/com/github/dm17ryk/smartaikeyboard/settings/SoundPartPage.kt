package com.github.dm17ryk.smartaikeyboard.settings

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.PartEdit
import com.github.dm17ryk.smartaikeyboard.sound.PartPlayer
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// Choosing the part of a file or a recording the user's own key sounds are cut from (#702), opened from My sounds. No
// live keyboard: the waveform has the room.

fun soundPartPage(host: SettingsHost): PageContent {
    val part = MySounds.part
    if (part == null) {
        // The app was stopped meanwhile, and the sound with it: it is held in memory only.
        val empty = host.activity.column()
        empty.post { host.open(SettingsPage.MY_SOUNDS) }
        return PageContent(empty)
    }
    val screen = SoundPartScreen(host, part)
    return PageContent(screen.root, onStart = screen::update, actions = screen.actions)
}

private class SoundPartScreen(private val host: SettingsHost, private val part: SoundPart) : PartView.Actions {
    private val ctx = host.activity
    private val main = Handler(Looper.getMainLooper())
    private val updater: () -> Unit = { update() }
    private val tools = PartTools(ctx)
    private val colors = tools.colors

    private val undo = tools.icon(R.drawable.ic_tb_undo, R.string.part_undo) { step { part.history.undo() } }
    private val redo = tools.icon(R.drawable.ic_tb_redo, R.string.part_redo) { step { part.history.redo() } }
    val actions: List<View> = listOf(undo, redo)

    /** The file's name and length, and what is wrong with it. */
    private val about = ctx.note("")
    /** An edge is on its way: its time is said once it is there. */
    private var dragging = false
    /** Why playing failed, or 0. */
    @StringRes private var trouble = 0
    private val strip = PartStrip(ctx, part, colors) { redraw() }
    private val wave = PartView(ctx, part, colors, this)
    /** Shown where the edges' flags are when they are out of view: a long file's part is moved to what is shown. */
    private val here = ctx.button(R.string.part_here) {
        val w = part.window
        change(part.edit.movedTo(w.start + w.length / 2, w.length * 3 / 4))
    }.apply { insetTop = 0; insetBottom = 0; minHeight = 0; minimumHeight = ctx.dp(HERE_DP) }
    private val play = tools.play(::playOrPause)
    private val start = tools.edge(R.string.part_start, part.rate / 10, R.string.part_earlier, R.string.part_later, { by -> nudge(part.edit.withStart(part.edit.start + by)) { it.start } }, ::onDragEnd)
    private val end = tools.edge(R.string.part_end, part.rate / 10, R.string.part_earlier, R.string.part_later, { by -> nudge(part.edit.withEnd(part.edit.end + by)) { it.end } }, ::onDragEnd)
    private val keep = tools.soft(R.string.part_keep) {
        change(part.edit.keep())
        part.track.showAll(Cut(part.edit.start, part.edit.end))
        update()
    }
    private val cutOut = tools.soft(R.string.part_cut_out) {
        val next = part.edit.cutOut() ?: return@soft
        change(next)
        part.track.showAll(next.frame)
        update()
    }
    private val taken = TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
    private val auto = ctx.button(R.string.part_auto) { cut(byHand = false) }
    private val byHand = ctx.outlinedButton(R.string.part_by_hand) { cut(byHand = true) }

    val root: LinearLayout = ctx.column {
        addView(about)
        addView(strip)
        addView(FrameLayout(ctx).apply {
            addView(wave, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(here, FrameLayout.LayoutParams(WRAP_CONTENT, ctx.dp(HERE_DP), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        addView(tools.controls(::zoom, R.string.part_to_start, { onMarker(part.edit.start) }, play, R.string.part_to_end, { onMarker(part.edit.end) }))
        addView(tools.sideBySide(start.view, end.view))
        addView(tools.sideBySide(keep, cutOut, leftToRight = false), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(6) })
        addView(ctx.note(R.string.part_keep_note))
        addView(taken, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        addView(auto, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        addView(byHand)
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                part.onChange = updater
                update()
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (part.onChange === updater) part.onChange = null
                main.removeCallbacks(follow)
                PartPlayer.stop()
            }
        })
    }

    private val follow = object : Runnable {
        override fun run() {
            val at = PartPlayer.position()
            if (at == null) {
                update()
                return
            }
            part.marker = at
            part.track.bringIntoView(at)
            redraw()
            main.postDelayed(this, FOLLOW_MS)
        }
    }

    init {
        update()
    }

    // The waveform's gestures.

    override fun onDrag(edit: PartEdit) {
        stop()
        dragging = true
        part.history.during(edit)
        update()
    }

    override fun onDragEnd() {
        dragging = false
        part.history.done()
        update()
    }

    override fun onMarker(at: Int) {
        stop()
        part.marker = at
        part.track.bringIntoView(at)
        update()
    }

    override fun onPutBack(cut: Cut) = change(part.edit.putBack(cut))

    override fun onWindow() = redraw()

    // The buttons.

    private fun nudge(next: PartEdit, edge: (PartEdit) -> Int) {
        onDrag(next)
        part.track.bringIntoView(edge(part.edit))
        redraw()
    }

    /** On to the sounds, found or to be cut [byHand]; sounds already changed by hand are not lost without a word. */
    private fun cut(byHand: Boolean) {
        PartPlayer.stop()
        fun go() {
            if (MySounds.cutPart(byHand)) host.open(SettingsPage.SOUND_CUT)
        }
        if (MySounds.cuts?.edited != true) {
            go()
            return
        }
        MaterialAlertDialogBuilder(ctx)
            .setMessage(R.string.cut_replace)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.cut_replace_yes) { _, _ -> go() }
            .show()
    }

    private fun change(next: PartEdit) = step { part.history.step(next) }

    private fun step(change: () -> Unit) {
        stop()
        change()
        update()
    }

    private fun zoom(by: Float) {
        val w = part.window
        part.track.zoom(by, if (part.marker in w.start..w.end) part.marker else w.start + w.length / 2)
        redraw()
    }

    private fun stop() {
        // The marker stays where the sound stops, not where it was drawn last.
        if (!PartPlayer.playing) return
        PartPlayer.position()?.let { part.marker = it }
        PartPlayer.stop()
        main.removeCallbacks(follow)
    }

    private fun playOrPause() {
        if (PartPlayer.playing) {
            stop()
            update()
            return
        }
        val e = part.edit
        // From the marker, or from the part's start when the marker is outside it or at its end.
        val last = e.parts.lastOrNull() ?: return // both edges in a place cut out: nothing to play
        val from = part.marker.takeIf { it >= e.start && it < last.end } ?: e.start
        trouble = 0
        PartPlayer.play(ctx, part.source, part.rate, e.withStart(from).parts) { end ->
            trouble = when (end) {
                PartPlayer.End.PLAYED -> 0
                PartPlayer.End.UNREADABLE -> R.string.part_unreadable
                PartPlayer.End.BUSY -> R.string.part_busy
            }
            part.marker = e.start
            update()
        }
        update()
        main.post(follow)
    }

    fun update() {
        val e = part.edit
        val length = PartTime.short(((e.total + part.rate / 2) / part.rate))
        val state = when {
            trouble != 0 -> ctx.getString(trouble)
            part.reading -> ctx.getString(R.string.part_reading)
            else -> part.brokenAt?.let { ctx.getString(R.string.part_broken, PartTime.short(it / part.rate)) }
        }
        val text = listOfNotNull(part.name, length, state).joinToString(" · ")
        if (about.text.toString() != text) about.text = text
        // TalkBack says what is wrong as it turns up, not each length on the way.
        about.accessibilityLiveRegion = if (part.reading && trouble == 0) View.ACCESSIBILITY_LIVE_REGION_NONE else View.ACCESSIBILITY_LIVE_REGION_POLITE
        tools.enable(undo, part.history.canUndo)
        tools.enable(redo, part.history.canRedo)
        start.show(PartTime.tenths(e.start, part.rate), speak = !dragging)
        end.show(PartTime.tenths(e.end, part.rate), speak = !dragging)
        cutOut.isEnabled = e.cutOut() != null
        val seconds = PartTime.seconds(e.length, part.rate)
        val fits = e.fits
        taken.text = when {
            fits -> ctx.getString(R.string.part_taken, seconds, RecordingCleanup.MAX_SECONDS)
            e.length == 0 -> ctx.getString(R.string.part_nothing)
            else -> ctx.getString(R.string.part_too_long, seconds, RecordingCleanup.MAX_SECONDS)
        }
        auto.isEnabled = fits
        byHand.isEnabled = fits
        tools.enable(play, e.length > 0)
        val playing = PartPlayer.playing
        play.setImageResource(if (playing) R.drawable.ic_part_pause else R.drawable.ic_part_play)
        play.contentDescription = ctx.getString(if (playing) R.string.part_pause else R.string.part_play)
        wave.contentDescription = ctx.getString(R.string.part_wave_desc, PartTime.tenths(e.start, part.rate), PartTime.tenths(e.end, part.rate), e.cuts.size)
        strip.contentDescription = null
        redraw()
    }

    private fun redraw() {
        val e = part.edit
        here.visibility = if (e.end <= part.window.start || e.start >= part.window.end) View.VISIBLE else View.GONE
        wave.invalidate()
        strip.invalidate()
    }

    init {
        // For TalkBack: a place cut out is put back from the waveform's actions, each named by its times.
        wave.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                part.edit.cuts.take(CUT_ACTIONS.size).forEachIndexed { i, c ->
                    val text = ctx.getString(R.string.part_put_back, PartTime.tenths(c.start, part.rate), PartTime.tenths(c.end, part.rate))
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(CUT_ACTIONS[i], text))
                }
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val cut = CUT_ACTIONS.indexOf(action).takeIf { it >= 0 }?.let(part.edit.cuts::getOrNull) ?: return super.performAccessibilityAction(host, action, args)
                onPutBack(cut)
                return true
            }
        }
    }

    private companion object {
        /** The height of the button that moves the part here: a flag's, and a little of the waveform. */
        const val HERE_DP = 40
        const val FOLLOW_MS = 40L
        val CUT_ACTIONS = intArrayOf(
            R.id.part_cut_1, R.id.part_cut_2, R.id.part_cut_3, R.id.part_cut_4, R.id.part_cut_5, R.id.part_cut_6, R.id.part_cut_7, R.id.part_cut_8,
        )
    }
}
