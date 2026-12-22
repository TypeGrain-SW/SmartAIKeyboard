package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.PartEdit
import com.github.dm17ryk.smartaikeyboard.sound.PartPlayer
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.google.android.material.button.MaterialButton
import java.util.Locale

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

/** Times in a sound: "4:32" and "0:12.4", as the phone's language writes the point. */
internal object PartTime {
    fun short(seconds: Int): String = String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)

    fun tenths(samples: Int, rate: Int): String {
        val t = (samples * 10L + rate / 2) / rate
        return String.format(Locale.getDefault(), "%d:%04.1f", t / 600, (t % 600) / 10f)
    }

    fun seconds(samples: Int, rate: Int): String = String.format(Locale.getDefault(), "%.1f", samples.toFloat() / rate)
}

private class SoundPartScreen(private val host: SettingsHost, private val part: SoundPart) : PartView.Actions {
    private val ctx = host.activity
    private val main = Handler(Looper.getMainLooper())
    private val updater: () -> Unit = { update() }
    private val colors = TextView(ctx).currentTextColor.let { ink -> PartColors(ink, ctx.accent(), onAccent(), MARKER) }

    private val undo = icon(R.drawable.ic_tb_undo, R.string.part_undo) { step { part.history.undo() } }
    private val redo = icon(R.drawable.ic_tb_redo, R.string.part_redo) { step { part.history.redo() } }
    val actions: List<View> = listOf(undo, redo)

    /** The file's name and length, and what is wrong with it. */
    private val about = ctx.note("")
    /** Why playing failed, or 0. */
    @StringRes private var trouble = 0
    private val strip = PartStrip(ctx, part, colors) { redraw() }
    private val wave = PartView(ctx, part, colors, this)
    /** Shown where the edges' flags are when they are out of view: a long file's part is moved to what is shown. */
    private val here = ctx.button(R.string.part_here) {
        val w = part.window
        change(part.edit.movedTo(w.start + w.length / 2, w.length * 3 / 4))
    }.apply { insetTop = 0; insetBottom = 0; minHeight = 0; minimumHeight = ctx.dp(HERE_DP) }
    private val play = icon(R.drawable.ic_part_play, R.string.part_play, ::playOrPause).apply {
        background = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(colors.accent)
        }
        setColorFilter(colors.onAccent)
    }
    private val start = Edge(R.string.part_start) { e, by -> e.withStart(e.start + by) }
    private val end = Edge(R.string.part_end) { e, by -> e.withEnd(e.end + by) }
    private val keep = soft(R.string.part_keep) {
        change(part.edit.keep())
        part.showAll(Cut(part.edit.start, part.edit.end))
        update()
    }
    private val cutOut = soft(R.string.part_cut_out) {
        val next = part.edit.cutOut() ?: return@soft
        change(next)
        part.showAll(next.frame)
        update()
    }
    private val taken = TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
    private val auto = ctx.button(R.string.part_auto) {
        PartPlayer.stop()
        if (MySounds.cutPart()) host.open(SettingsPage.MY_SOUNDS)
    }

    val root: LinearLayout = ctx.column {
        addView(about)
        addView(strip)
        addView(FrameLayout(ctx).apply {
            addView(wave, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(here, FrameLayout.LayoutParams(WRAP_CONTENT, ctx.dp(HERE_DP), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        addView(LinearLayout(ctx).apply {
            // As time runs in the waveform, on a right-to-left screen too.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            listOf(
                icon(R.drawable.ic_part_zoom_out, R.string.part_zoom_out) { zoom(1 / ZOOM) },
                icon(R.drawable.ic_part_to_start, R.string.part_to_start) { onMarker(part.edit.start) },
                play,
                icon(R.drawable.ic_part_to_end, R.string.part_to_end) { onMarker(part.edit.end) },
                icon(R.drawable.ic_part_zoom_in, R.string.part_zoom_in) { zoom(ZOOM) },
            ).forEachIndexed { i, v ->
                if (i > 0) addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
                val size = ctx.dp(if (v === play) 56 else 48)
                addView(v, LinearLayout.LayoutParams(size, size))
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) })
        val narrow = resources.configuration.run { screenWidthDp / fontScale } < SIDE_BY_SIDE_DP
        addView(LinearLayout(ctx).apply {
            orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            listOf(start.view, end.view).forEachIndexed { i, v ->
                val gap = if (i == 0) 0 else ctx.dp(8)
                addView(v, if (narrow) LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = gap }
                else LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = gap })
            }
        })
        addView(LinearLayout(ctx).apply {
            orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            listOf(keep, cutOut).forEachIndexed { i, v ->
                addView(v, if (narrow) LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                else LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = ctx.dp(8) })
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(6) })
        addView(ctx.note(R.string.part_keep_note))
        addView(taken, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        addView(auto, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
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
            part.bringIntoView(at)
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
        part.history.during(edit)
        update()
    }

    override fun onDragEnd() {
        part.history.done()
        update()
    }

    override fun onMarker(at: Int) {
        stop()
        part.marker = at
        part.bringIntoView(at)
        update()
    }

    override fun onPutBack(cut: Cut) = change(part.edit.putBack(cut))

    override fun onWindow() = redraw()

    // The buttons.

    private fun change(next: PartEdit) = step { part.history.step(next) }

    private fun step(change: () -> Unit) {
        stop()
        change()
        update()
    }

    private fun zoom(by: Float) {
        val w = part.window
        part.zoom(by, if (part.marker in w.start..w.end) part.marker else w.start + w.length / 2)
        redraw()
    }

    private fun stop() {
        // The marker stays where the sound stops, not where it was drawn last.
        part.marker = PartPlayer.position() ?: return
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
        enable(undo, part.history.canUndo)
        enable(redo, part.history.canRedo)
        start.show(e.start)
        end.show(e.end)
        cutOut.isEnabled = e.cutOut() != null
        val seconds = PartTime.seconds(e.length, part.rate)
        val fits = e.fits
        taken.text = when {
            fits -> ctx.getString(R.string.part_taken, seconds, RecordingCleanup.MAX_SECONDS)
            e.length == 0 -> ctx.getString(R.string.part_nothing)
            else -> ctx.getString(R.string.part_too_long, seconds, RecordingCleanup.MAX_SECONDS)
        }
        auto.isEnabled = fits
        enable(play, e.length > 0)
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

    private fun enable(v: View, on: Boolean) {
        v.isEnabled = on
        v.alpha = if (on) 1f else 0.3f
    }

    /** An edge's time with its two buttons, a tenth of a second each way; held, they go on. */
    private inner class Edge(@StringRes private val label: Int, private val moved: (PartEdit, Int) -> PartEdit) {
        private val time = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            // TalkBack says the new time after each step.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val view: View = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.outline()
            setPadding(ctx.dp(12), ctx.dp(4), ctx.dp(2), ctx.dp(4))
            addView(ctx.column {
                addView(TextView(context).apply {
                    setText(label)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    alpha = 0.75f
                })
                addView(time)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(stepper("\u2212", R.string.part_earlier, -1), LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(48)))
            addView(stepper("+", R.string.part_later, 1), LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(48)))
        }

        fun show(at: Int) {
            val text = PartTime.tenths(at, part.rate)
            if (time.text.toString() != text) time.text = text
            time.contentDescription = ctx.getString(label) + " " + text
        }

        @SuppressLint("ClickableViewAccessibility") // the touch only repeats what a click does; TalkBack clicks
        private fun stepper(glyph: String, @StringRes desc: Int, way: Int) = TextView(ctx).apply {
            text = glyph
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(colors.accent)
            contentDescription = ctx.getString(desc, ctx.getString(label))
            val ripple = TypedValue().also { ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
            setBackgroundResource(ripple.resourceId)
            fun next() = moved(part.edit, way * part.rate / 10)
            fun follow() = part.bringIntoView(if (label == R.string.part_start) part.edit.start else part.edit.end)
            setOnClickListener {
                change(next())
                follow()
                update()
            }
            var held = false
            val repeat = object : Runnable {
                override fun run() {
                    held = true
                    onDrag(next())
                    follow()
                    redraw()
                    postDelayed(this, REPEAT_MS)
                }
            }
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        held = false
                        postDelayed(repeat, HOLD_MS)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        removeCallbacks(repeat)
                        if (held) {
                            onDragEnd()
                            isPressed = false
                        }
                    }
                }
                // A hold was its own step: its lift is not a tap too.
                held && e.actionMasked == MotionEvent.ACTION_UP
            }
        }
    }

    /** The theme's color for what is drawn on its accent: white by day, dark on the night's pale accent. */
    private fun onAccent(): Int = TypedValue().let {
        ctx.theme.resolveAttribute(com.google.android.material.R.attr.colorOnPrimary, it, true)
        it.data
    }

    private fun icon(@DrawableRes image: Int, @StringRes desc: Int, onClick: () -> Unit) = ImageView(ctx).apply {
        setImageResource(image)
        scaleType = ImageView.ScaleType.CENTER
        setColorFilter(TextView(ctx).currentTextColor)
        contentDescription = ctx.getString(desc)
        val ripple = TypedValue().also { ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
        setBackgroundResource(ripple.resourceId)
        minimumWidth = ctx.dp(48)
        minimumHeight = ctx.dp(48)
        setOnClickListener { onClick() }
    }

    /** A button of less weight than the page's main one. */
    private fun soft(@StringRes text: Int, onClick: () -> Unit) =
        MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(text)
            isAllCaps = false
            setPaddingRelative(ctx.dp(8), paddingTop, ctx.dp(8), paddingBottom)
            setOnClickListener { onClick() }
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
        /** The play marker: apart from the page's accent, on light and on dark. */
        val MARKER = 0xFFD9480F.toInt()
        const val ZOOM = 1.6f
        /** The height of the button that moves the part here: a flag's, and a little of the waveform. */
        const val HERE_DP = 40
        const val FOLLOW_MS = 40L
        const val HOLD_MS = 400L
        const val REPEAT_MS = 70L
        /** Narrower than this, the two times and the two buttons go under each other. */
        const val SIDE_BY_SIDE_DP = 380
        val CUT_ACTIONS = intArrayOf(
            R.id.part_cut_1, R.id.part_cut_2, R.id.part_cut_3, R.id.part_cut_4, R.id.part_cut_5, R.id.part_cut_6, R.id.part_cut_7, R.id.part_cut_8,
        )
    }
}
