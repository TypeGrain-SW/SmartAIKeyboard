package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.google.android.material.button.MaterialButton
import java.util.Locale

/** Times in a sound: "4:32", "0:12.4" and "0:02.60", as the phone's language writes the point. */
internal object PartTime {
    fun short(seconds: Int): String = String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)

    fun tenths(samples: Int, rate: Int): String {
        val t = (samples * 10L + rate / 2) / rate
        return String.format(Locale.getDefault(), "%d:%04.1f", t / 600, (t % 600) / 10f)
    }

    fun hundredths(samples: Int, rate: Int): String {
        val t = (samples * 100L + rate / 2) / rate
        return String.format(Locale.getDefault(), "%d:%05.2f", t / 6000, (t % 6000) / 100f)
    }

    fun seconds(samples: Int, rate: Int): String = String.format(Locale.getDefault(), "%.1f", samples.toFloat() / rate)
}

/** A line TalkBack reads out as it changes; what changes under a moving finger, once the finger lifts. */
internal class LiveLine(private val line: TextView, private val description: ((String) -> String)? = null) {
    /** Changed while silent: to be said. */
    private var waits = false

    init {
        line.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    /** [speak]: say it now, if it changed; else with the next one that is said. */
    fun show(text: String, speak: Boolean = true) {
        if (line.text.toString() != text) {
            if (!speak && !waits) {
                waits = true
                line.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
            }
            line.text = text
            if (description != null) line.contentDescription = description.invoke(text)
        }
        if (speak && waits) {
            waits = false
            // A line is said as it becomes live.
            line.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    }
}

/** The time of an edge with its two buttons. */
internal class EdgeTime(val view: View, time: TextView, label: String) {
    private val line = LiveLine(time) { "$label $it" }

    fun show(text: String, speak: Boolean) = line.show(text, speak)
}

/** What the two pages that work on a waveform (#702) are built from. */
internal class PartTools(private val ctx: Context) {
    val colors = PartColors(TextView(ctx).currentTextColor, ctx.accent(), onAccent(), MARKER)
    private val narrow = ctx.resources.configuration.run { screenWidthDp / fontScale } < SIDE_BY_SIDE_DP

    /** The theme's color for what is drawn on its accent: white by day, dark on the night's pale accent. */
    private fun onAccent(): Int = TypedValue().let {
        ctx.theme.resolveAttribute(com.google.android.material.R.attr.colorOnPrimary, it, true)
        it.data
    }

    fun enable(v: View, on: Boolean) {
        v.isEnabled = on
        v.alpha = if (on) 1f else 0.3f
    }

    fun icon(@DrawableRes image: Int, @StringRes desc: Int, onClick: () -> Unit) = ImageView(ctx).apply {
        setImageResource(image)
        scaleType = ImageView.ScaleType.CENTER
        setColorFilter(colors.ink)
        contentDescription = ctx.getString(desc)
        setBackgroundResource(ripple())
        minimumWidth = ctx.dp(48)
        minimumHeight = ctx.dp(48)
        setOnClickListener { onClick() }
    }

    fun play(onClick: () -> Unit) = icon(R.drawable.ic_part_play, R.string.part_play, onClick).apply {
        background = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(colors.accent)
        }
        setColorFilter(colors.onAccent)
    }

    private fun ripple(): Int = TypedValue().also { ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId

    /** A button of less weight than the page's main one. */
    fun soft(@StringRes text: Int, onClick: () -> Unit) =
        MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(text)
            isAllCaps = false
            setPaddingRelative(ctx.dp(8), paddingTop, ctx.dp(8), paddingBottom)
            setOnClickListener { onClick() }
        }

    /** Zoom, back, play, on, zoom: in the order time runs in the waveform, on a right-to-left screen too. */
    fun controls(zoom: (Float) -> Unit, @StringRes back: Int, onBack: () -> Unit, play: View, @StringRes on: Int, onOn: () -> Unit): View =
        LinearLayout(ctx).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ctx.dp(8))
            listOf(
                icon(R.drawable.ic_part_zoom_out, R.string.part_zoom_out) { zoom(1 / ZOOM) },
                icon(R.drawable.ic_part_to_start, back, onBack),
                play,
                icon(R.drawable.ic_part_to_end, on, onOn),
                icon(R.drawable.ic_part_zoom_in, R.string.part_zoom_in) { zoom(ZOOM) },
            ).forEachIndexed { i, v ->
                if (i > 0) addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
                val size = ctx.dp(if (v === play) 56 else 48)
                addView(v, LinearLayout.LayoutParams(size, size))
            }
        }

    /** [a] beside [b], or above it on a narrow screen or with large letters. [leftToRight]: as time runs, on every screen. */
    fun sideBySide(a: View, b: View, leftToRight: Boolean = true): View = LinearLayout(ctx).apply {
        orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (leftToRight) layoutDirection = View.LAYOUT_DIRECTION_LTR
        val button = a is MaterialButton
        listOf(a, b).forEachIndexed { i, v ->
            val gap = if (i == 0) 0 else ctx.dp(8)
            addView(
                v,
                if (narrow) LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = if (button) 0 else gap }
                else LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = gap },
            )
        }
    }

    /** A [line] of text with its [button] after it, or under it on a narrow screen or with large letters. */
    fun lineWithButton(line: View, button: View): View = LinearLayout(ctx).apply {
        orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(line, if (narrow) LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) else LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(button, if (narrow) LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) else LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = ctx.dp(8) })
    }

    fun pairs(a: View, b: View, c: View, d: View): View = ctx.column {
        addView(sideBySide(a, b, leftToRight = false))
        addView(sideBySide(c, d, leftToRight = false))
    }

    /**
     * An edge's time with a button to each side of it, [step] samples a tap; held, it goes on. [onStep] moves it, [onEnd]
     * ends the step. TalkBack says the new time, and what the buttons do ([earlier], [later]).
     */
    fun edge(@StringRes label: Int, step: Int, @StringRes earlier: Int, @StringRes later: Int, onStep: (Int) -> Unit, onEnd: () -> Unit): EdgeTime {
        val time = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        }
        val view = LinearLayout(ctx).apply {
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
            val name = ctx.getString(label)
            addView(stepper("\u2212", ctx.getString(earlier, name), -step, onStep, onEnd), LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(48)))
            addView(stepper("+", ctx.getString(later, name), step, onStep, onEnd), LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(48)))
        }
        return EdgeTime(view, time, ctx.getString(label))
    }

    @SuppressLint("ClickableViewAccessibility") // the touch only repeats what a click does; TalkBack clicks
    private fun stepper(glyph: String, desc: String, by: Int, onStep: (Int) -> Unit, onEnd: () -> Unit) = TextView(ctx).apply {
        text = glyph
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setTextColor(colors.accent)
        contentDescription = desc
        setBackgroundResource(ripple())
        setOnClickListener {
            onStep(by)
            onEnd()
        }
        var held = false
        val repeat = object : Runnable {
            override fun run() {
                held = true
                onStep(by)
                postDelayed(this, REPEAT_MS)
            }
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    held = false
                    if (v.isEnabled) postDelayed(repeat, HOLD_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(repeat)
                    if (held) {
                        onEnd()
                        isPressed = false
                    }
                }
            }
            // A hold was its own step: its lift is not a tap too.
            held && e.actionMasked == MotionEvent.ACTION_UP
        }
    }

    private companion object {
        /** The play marker: apart from the page's accent and the colors of the keys, on light and on dark. */
        val MARKER = 0xFFD9480F.toInt()
        const val ZOOM = 1.6f
        const val HOLD_MS = 400L
        const val REPEAT_MS = 70L
        /** Narrower than this, what stands side by side goes under each other. */
        const val SIDE_BY_SIDE_DP = 380
    }
}
