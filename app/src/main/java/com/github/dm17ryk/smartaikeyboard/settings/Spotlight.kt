package com.github.dm17ryk.smartaikeyboard.settings

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.R

// Pointing out one setting on a page (#260): scroll to it, ring it, focus it.

/** The switch (or check box) under this view whose label is [label]; null when there is none. */
internal fun View.findLabelled(label: CharSequence): CompoundButton? {
    if (this is CompoundButton && text?.toString() == label.toString()) return this
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findLabelled(label)?.let { return it }
    return null
}

/**
 * The setting under this view labelled [label] (#181): its switch or check box ([findLabelled]); else its
 * section heading (shown in capitals) or subheading; else the slider captioned "[label]: ...", with its
 * caption. Null when there is none.
 */
internal fun View.findSetting(label: CharSequence): View? = findLabelled(label) ?: findCaptioned(label.toString())

private fun View.findCaptioned(label: String): View? {
    if (this is TextView && this !is Button && this !is EditText) {
        val shown = text?.toString()
        if (shown == label || shown == label.uppercase()) return this
        // A slider's caption reads "Label: value" (SettingsUi.slider): the caption and its slider together.
        if (shown != null && shown.startsWith("$label: ")) return parent as? View ?: this
    }
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findCaptioned(label)?.let { return it }
    return null
}

/**
 * Whether the system plays animations: off when the animator duration scale is 0 (Developer options,
 * or Accessibility > Remove animations). Then the spotlight stands still.
 */
internal fun animationsOn(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

/**
 * Points out [target] in [scroll]: scrolls it to the upper third of the screen, puts a ring in the
 * accent colour around it that pulses softly a few times (a steady ring when animations are off),
 * and moves the accessibility focus to it, so TalkBack reads it next. The ring stays while the page
 * is shown, or fades after a few seconds when [brief] (a result of the settings search, #60). Nothing is changed
 * in the setting itself.
 */
internal fun spotlight(scroll: ScrollView, target: View, brief: Boolean = false) {
    val ctx = scroll.context
    val motion = animationsOn(ctx)
    val y = (topIn(target, scroll) - scroll.height / 3).coerceAtLeast(0)
    if (motion) scroll.smoothScrollTo(0, y) else scroll.scrollTo(0, y)

    val accent = ContextCompat.getColor(ctx, R.color.spotlight)
    val ring = GradientDrawable().apply {
        cornerRadius = ctx.dp(12).toFloat()
        setStroke(ctx.dp(3), accent)
        setColor(ColorUtils.setAlphaComponent(accent, FILL_ALPHA))
    }
    // Room between the ring and the label.
    val pad = ctx.dp(12)
    target.setPaddingRelative(
        maxOf(target.paddingStart, pad), target.paddingTop, maxOf(target.paddingEnd, pad), target.paddingBottom,
    )
    val before = target.foreground
    target.foreground = ring
    if (motion) {
        ObjectAnimator.ofInt(ring, "alpha", 255, PULSE_LOW_ALPHA).apply {
            duration = PULSE_MS
            repeatCount = PULSE_REPEATS // an odd count: it ends fully drawn
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }
    if (brief) {
        target.setTag(R.id.spotlight, true)
        target.postDelayed({
            fun gone() {
                target.foreground = before
            }
            if (!motion) gone() else ObjectAnimator.ofInt(ring, "alpha", 255, 0).apply {
                duration = FADE_MS
                doOnEnd { gone() }
                start()
            }
        }, BRIEF_MS)
    }
    // After the page change settled, so its own accessibility events do not take the focus back.
    target.postDelayed({
        if (!target.isAttachedToWindow) return@postDelayed
        target.requestFocus() // keyboard and switch access users
        target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }, FOCUS_DELAY_MS)
}

/** [view]'s top inside the content of [scroll]. */
private fun topIn(view: View, scroll: ScrollView): Int {
    var top = 0
    var v: View? = view
    while (v != null && v !== scroll) {
        top += v.top
        v = v.parent as? View
    }
    return top
}

private const val FILL_ALPHA = 0x22
private const val PULSE_LOW_ALPHA = 70
private const val PULSE_MS = 650L
private const val PULSE_REPEATS = 5
private const val FOCUS_DELAY_MS = 400L

/** How long a search result's ring stays before it fades: its pulses are over by then. */
private const val BRIEF_MS = (PULSE_REPEATS + 1) * PULSE_MS
private const val FADE_MS = 400L
