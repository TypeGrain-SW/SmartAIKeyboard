package com.github.dm17ryk.smartaikeyboard.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.content.Context
import android.graphics.drawable.Drawable
import android.util.Property
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/** The preview above a tapped key: a view over the keyboard's window ([PreviewStage]). */
internal class PreviewBubble(context: Context) {

    /** The bubble itself: its background, with the letter in the middle. */
    val box = LinearLayout(context).apply { gravity = Gravity.CENTER; visibility = View.INVISIBLE }

    /** The way in and the way out, each made once (#1143). */
    private val wayIn by lazy(LazyThreadSafetyMode.NONE) { way(from = 0f, to = 1f) { box.scaleX = 1f; box.scaleY = 1f } }
    private val wayOut by lazy(LazyThreadSafetyMode.NONE) { way(from = 1f, to = 0f) { box.visibility = View.INVISIBLE } }

    /** The one of them that runs now. */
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

    /** Shows the bubble, [w] by [h] pixels, its top left corner at [x], [y] of the window. */
    fun show(x: Int, y: Int, w: Int, h: Int, elevation: Float) {
        // An overlay does not lay out what is in it.
        box.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        box.layout(0, 0, w, h)
        box.translationX = x.toFloat()
        box.translationY = y.toFloat()
        box.elevation = elevation
        box.pivotX = w / 2f
        box.pivotY = 0f
        box.visibility = View.VISIBLE
        shown = true
        move(wayIn)
    }

    /** The bubble fades out. */
    fun hide() {
        if (!shown) return
        shown = false
        move(wayOut)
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
     * but each of its frames draws the keyboard's window.
     */
    private fun way(from: Float, to: Float, atEnd: () -> Unit): AnimatorSet {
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
        return set
    }

    private fun move(way: AnimatorSet) {
        stopMotion()
        motion = way
        way.start()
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
