package com.github.dm17ryk.smartaikeyboard.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.util.Property
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The preview above a tapped key, drawn inside the keyboard's own window (#894), which reaches over the app above it
 * and takes touches on the keys alone. A popup window for every tap made the system open and drop a drawing surface
 * per letter typed: that hung the emulator's graphics and is wasted work on a phone.
 */
internal class PreviewBubble(context: Context) {

    /** The bubble itself: its background, with the letter in the middle. */
    val box = LinearLayout(context).apply { gravity = Gravity.CENTER; visibility = View.INVISIBLE }

    private var motion: AnimatorSet? = null

    /** Whether the bubble is shown; false once it is on its way out. */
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

    /** Shows the bubble, [w] by [h] pixels, right above [anchor], in the anchor's window. */
    @SuppressLint("RtlHardcoded") // placed by its left edge in every script
    fun show(anchor: View, w: Int, h: Int, xOff: Int, elevation: Float) {
        val stage = anchor.rootView.findViewById<ViewGroup>(android.R.id.content) ?: return
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        val from = IntArray(2).also { stage.getLocationInWindow(it) }
        val place = FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.LEFT)
        if (box.parent !== stage) {
            (box.parent as? ViewGroup)?.removeView(box)
            stage.addView(box, place)
        } else {
            box.layoutParams = place
        }
        box.translationX = (at[0] + xOff - from[0]).toFloat()
        box.translationY = (at[1] - h - from[1]).toFloat()
        box.elevation = elevation
        box.pivotX = w / 2f
        box.pivotY = 0f
        box.visibility = View.VISIBLE
        shown = true
        move(from = 0f, to = 1f) {}
    }

    /** The bubble fades out. */
    fun hide() {
        if (!shown) return
        shown = false
        move(from = 1f, to = 0f) { box.visibility = View.INVISIBLE }
    }

    /** Takes the bubble away at once. */
    fun release() {
        shown = false
        stopMotion()
        box.visibility = View.INVISIBLE
        (box.parent as? ViewGroup)?.removeView(box)
    }
    /** The system's own way in and out of a popup below its anchor's top (grow_fade_in, shrink_fade_out), as the preview had. */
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
