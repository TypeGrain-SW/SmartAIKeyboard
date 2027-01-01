package com.github.dm17ryk.smartaikeyboard.settings

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityEvent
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
 * in the setting itself. While the rest of the page still arrives, the setting keeps its place ([holdPlace]);
 * [again] finds it when the page builds it anew.
 */
internal fun spotlight(scroll: ScrollView, target: View, brief: Boolean = false, again: () -> View? = { null }) {
    val ctx = scroll.context
    val motion = animationsOn(ctx)
    val y = placeFor(target, scroll)
    // At once, not smoothly: a scroll still under way would undo what [holdPlace] corrects.
    scroll.scrollTo(0, y)

    val accent = ContextCompat.getColor(ctx, R.color.spotlight)
    val ring = GradientDrawable().apply {
        cornerRadius = ctx.dp(12).toFloat()
        setStroke(ctx.dp(3), accent)
        setColor(ColorUtils.setAlphaComponent(accent, FILL_ALPHA))
    }
    var ringed = target
    var before: Drawable? = null
    fun putRing(view: View) {
        // Room between the ring and the label.
        val pad = ctx.dp(12)
        view.setPaddingRelative(maxOf(view.paddingStart, pad), view.paddingTop, maxOf(view.paddingEnd, pad), view.paddingBottom)
        ringed = view
        before = view.foreground
        view.foreground = ring
        if (brief) view.setTag(R.id.spotlight, true)
    }
    var faded = false
    putRing(target)
    fun takeFocus() {
        ringed.requestFocus() // keyboard and switch access users
        ringed.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }
    var watch: FocusWatch? = null
    holdPlace(scroll, target, again) { rebuilt ->
        if (faded) return@holdPlace
        putRing(rebuilt)
        // Built anew while it had the focus: it gets it again, once.
        if (watch?.idle == true) {
            watch?.end()
            takeFocus()
        }
    }
    if (motion) {
        ObjectAnimator.ofInt(ring, "alpha", 255, PULSE_LOW_ALPHA).apply {
            duration = PULSE_MS
            repeatCount = PULSE_REPEATS // an odd count: it ends fully drawn
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }
    if (brief) {
        scroll.postDelayed({
            faded = true
            fun gone() {
                ringed.foreground = before
            }
            if (!motion) gone() else ObjectAnimator.ofInt(ring, "alpha", 255, 0).apply {
                duration = FADE_MS
                doOnEnd { gone() }
                start()
            }
        }, BRIEF_MS)
    }
    // After the page change settled, so its own accessibility events do not take the focus back.
    scroll.postDelayed({
        if (!scroll.isAttachedToWindow) return@postDelayed
        // The setting that has the ring now: it may be built anew already, or be about to be.
        if (ringed.isAttachedToWindow) takeFocus()
        watch = FocusWatch(scroll, ringed)
    }, FOCUS_DELAY_MS)
}

/**
 * Watches, from the moment [held] was given the focus, whether the user does anything (#1195): the keyboard's or the
 * screen reader's focus goes to another control (a part of a view that draws its own too), a touch or a key. Then
 * [idle] is false for good. It goes by the events: after a page is drawn anew nothing tells who had the focus.
 */
private class FocusWatch(private val scroll: ScrollView, held: View) {
    var idle = true
        private set

    /** Holds the page and the header. */
    private val screen = scroll.parent as? View

    // Android itself moves the keyboard's focus on when it takes [held] away: that is not the user.
    private val keyboard = ViewTreeObserver.OnGlobalFocusChangeListener { _, now ->
        if (now != null && now !== held && held.isAttachedToWindow) end()
    }

    init {
        (scroll as? PageScrollView)?.run {
            onUserInput?.invoke() // ends the watch of a setting pointed out before
            onUserInput = ::end
        }
        scroll.viewTreeObserver.addOnGlobalFocusChangeListener(keyboard)
        screen?.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onRequestSendAccessibilityEvent(host: ViewGroup, child: View, event: AccessibilityEvent): Boolean {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) end()
                return super.onRequestSendAccessibilityEvent(host, child, event)
            }
        }
    }

    fun end() {
        idle = false
        scroll.viewTreeObserver.removeOnGlobalFocusChangeListener(keyboard)
        screen?.accessibilityDelegate = null
    }
}

/** How far [scroll] scrolls to show [target] in the upper third of the screen. */
private fun placeFor(target: View, scroll: ScrollView) = (topIn(target, scroll) - scroll.height / 3).coerceAtLeast(0)

/**
 * Keeps [target] where the user sees it while the rest of its page still arrives (#1183): the model catalogue and the
 * learned words come late, and what they add above it would push it off the screen. The page scrolls by as much
 * as [target] moved. It ends when the user touches the page, or with the page, not after a time: a slow connection
 * takes any time. A setting scrolled out of sight by other means (a screen reader, keys) is left alone: no scroll, no
 * ring. A page may also build the setting anew: then [again] finds the new one, and [rebuilt] gets it.
 */
private fun holdPlace(scroll: ScrollView, target: View, again: () -> View?, rebuilt: (View) -> Unit) {
    val page = scroll.getChildAt(0) ?: return
    var held = target
    var top = topIn(target, scroll)
    val hold = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        val seen = top - scroll.scrollY < scroll.height && top + held.height > scroll.scrollY
        if (!held.isAttachedToWindow) {
            held = again() ?: return@OnLayoutChangeListener
            // Its room for the ring asks for a layout, which must not happen inside this one.
            val new = held
            if (seen) scroll.post { if (new.isAttachedToWindow) rebuilt(new) }
        }
        val moved = topIn(held, scroll) - top
        top += moved
        if (moved != 0 && seen) scroll.scrollBy(0, moved)
    }
    page.addOnLayoutChangeListener(hold)
    (scroll as? PageScrollView)?.onUserTouch = { page.removeOnLayoutChangeListener(hold) }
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
