package com.github.dm17ryk.smartaikeyboard.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.IBinder
import android.util.Property
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/**
 * One window for the tapped key's preview, used again for key after key (#894). A window of its own for every tap
 * made the system open and drop a drawing surface per letter typed, which hung the emulator's graphics and is
 * wasted work on a phone. Between two taps the window stays, empty and not touchable; [release] takes it away.
 */
internal class PreviewBubble(context: Context) {

    /** The bubble itself: its background, with the letter in the middle. */
    val box = LinearLayout(context).apply { gravity = Gravity.CENTER }

    private var window: PopupWindow? = null
    private var token: IBinder? = null
    private var motion: AnimatorSet? = null

    /** Whether the bubble is shown, or on its way out: the window may be there without it. */
    var shown = false
        private set

    /** Puts [tile] on [background] into the bubble and returns the size it wants. */
    fun fill(tile: TextView, background: Drawable, padding: Int): Pair<Int, Int> {
        box.removeAllViews()
        box.setPadding(padding, padding, padding, padding)
        box.background = background
        box.addView(tile)
        box.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        return box.measuredWidth to box.measuredHeight
    }

    /** Shows the bubble, [w] by [h] pixels, right above [anchor], moving the window there or opening it. */
    fun show(anchor: View, w: Int, h: Int, xOff: Int, elevation: Float) {
        val yOff = -(anchor.height + h)
        val open = window?.takeIf { it.isShowing && token === anchor.windowToken }
        if (open != null) {
            open.update(anchor, xOff, yOff, w, h)
        } else {
            release()
            window = PopupWindow(box, w, h, false).apply {
                isClippingEnabled = false
                isOutsideTouchable = false
                isTouchable = false
                this.elevation = elevation
                animationStyle = 0 // the window stays, so the bubble in it moves as the window did: see [move]
                showAsDropDown(anchor, xOff, yOff)
            }
            token = anchor.windowToken
        }
        shown = true
        box.visibility = View.VISIBLE
        box.pivotX = w / 2f
        box.pivotY = if (window?.isAboveAnchor == true) h.toFloat() else 0f
        move(from = 0f, to = 1f) {}
    }

    /** The bubble fades out; its window stays for the next key. */
    fun hide() {
        if (!shown) return
        shown = false
        move(from = 1f, to = 0f) { box.visibility = View.INVISIBLE }
    }

    /** Takes the window away. */
    fun release() {
        shown = false
        stopMotion()
        window?.dismiss()
        window = null
        token = null
    }

    /** The system's own way in and out of a drop-down window (grow_fade_in, shrink_fade_out). */
    private fun move(from: Float, to: Float, atEnd: () -> Unit) {
        stopMotion()
        fun part(what: Property<View, Float>, a: Float, b: Float, ms: Long, way: TimeInterpolator) =
            ObjectAnimator.ofFloat(box, what, a, b).apply { duration = ms; interpolator = way }
        val small = { t: Float -> SMALL + (1f - SMALL) * t }
        val set = AnimatorSet()
        set.playTogether(
            part(View.SCALE_X, small(from), small(to), SCALE_MS, DecelerateInterpolator(2.5f)),
            part(View.SCALE_Y, small(from), small(to), SCALE_MS, DecelerateInterpolator(2.5f)),
            part(View.ALPHA, from, to, FADE_MS, DecelerateInterpolator(1.5f)),
        )
        set.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { if (motion === set) { motion = null; atEnd() } }
        })
        motion = set
        set.start()
    }

    private fun stopMotion() { motion?.let { motion = null; it.cancel() } }

    private companion object {
        const val SMALL = 0.9f
        const val SCALE_MS = 220L
        const val FADE_MS = 150L
    }
}
