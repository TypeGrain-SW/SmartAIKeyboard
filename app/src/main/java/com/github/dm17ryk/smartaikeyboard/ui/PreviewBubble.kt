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

/** The preview above a tapped key: a view in the previews' window ([PreviewStage]). */
internal class PreviewBubble(context: Context) {

    /** The bubble itself: its background, with the letter in the middle. */
    val box = LinearLayout(context).apply { gravity = Gravity.CENTER; visibility = View.INVISIBLE }

    private var motion: AnimatorSet? = null

    /** Whether the bubble is shown; false once it is on its way out. */
    var shown = false
        private set

    /** Puts [tile] on [background] into the bubble and returns the size it wants. */
    fun fill(tile: TextView, background: Drawable, padding: Int): Pair<Int, Int> {
        if (tile.parent !== box) {
            box.removeAllViews()
            box.addView(tile)
        }
        box.setPadding(padding, padding, padding, padding)
        box.background = background
        box.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        return box.measuredWidth to box.measuredHeight
    }

    /** Shows the bubble on [floor], [w] by [h] pixels, its top left corner at [x], [y]. */
    @SuppressLint("RtlHardcoded") // placed by its left edge in every script
    fun show(floor: ViewGroup, x: Int, y: Int, w: Int, h: Int, elevation: Float) {
        val place = FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.LEFT)
        if (box.parent == null) floor.addView(box, place) else box.layoutParams = place
        box.translationX = x.toFloat()
        box.translationY = y.toFloat()
        box.elevation = elevation
        box.pivotX = w / 2f
        box.pivotY = 0f
        box.visibility = View.VISIBLE
        shown = true
        move(from = 0f, to = 1f) { box.scaleX = 1f; box.scaleY = 1f }
    }
    /** The bubble fades out. */
    fun hide() {
        if (!shown) return
        shown = false
        move(from = 1f, to = 0f) { box.visibility = View.INVISIBLE }
    }

    /** The bubble is gone at once. */
    fun drop() {
        shown = false
        stopMotion()
        box.visibility = View.INVISIBLE
    }

    /**
     * The system's own way in and out of a popup below its anchor's top (grow_fade_in, shrink_fade_out), as the preview had.
     * It ends with the fade (#1120): the rest of the scale is under a tenth of a pixel on the way in and unseen on the way out,
     * but each of its frames draws a second window beside the keyboard's.
     */
    private fun move(from: Float, to: Float, atEnd: () -> Unit) {
        stopMotion()
        fun part(what: Property<View, Float>, a: Float, b: Float, ms: Long, way: TimeInterpolator) =
            ObjectAnimator.ofFloat(box, what, a, b).apply { duration = ms; interpolator = way }
        val small = { t: Float -> SMALL + (1f - SMALL) * t }
        val set = AnimatorSet()
        set.playTogether(
            part(View.SCALE_X, small(from), small(to), FADE_MS, SCALE_WAY),
            part(View.SCALE_Y, small(from), small(to), FADE_MS, SCALE_WAY),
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
        /** The scale's way over [SCALE_MS], as far as it gets in [FADE_MS]. */
        val SCALE_WAY = DecelerateInterpolator(2.5f).let { way -> TimeInterpolator { way.getInterpolation(it * FADE_MS / SCALE_MS) } }
    }
}
