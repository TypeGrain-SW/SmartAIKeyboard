package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

/**
 * One key plus the half-gaps around it ([left], [top], [right], [bottom]). A touch that lands on
 * the key goes to it as usual; one that lands in the gap goes to the key as if it touched the
 * nearest point of its edge. Without this a tap a few pixels off a key pressed nothing: no
 * vibration, no letter. Each frame is its own touch target, so a second finger works the same.
 */
@SuppressLint("ViewConstructor")
class GapFrame(
    context: Context,
    private val key: View,
    left: Int, top: Int, right: Int, bottom: Int,
    /** Called when a press in the gap was handed to the key (for the debug log). */
    private val onGapPress: (dxPx: Float, dyPx: Float) -> Unit = { _, _ -> },
) : FrameLayout(context) {

    private var forwarding = false
    private var shiftX = 0f
    private var shiftY = 0f

    /** Called when a finger goes down here, before the touch goes to the key (ends the entrance, #49). */
    var beforePress: (() -> Unit)? = null

    init {
        setPadding(left, top, right, bottom)
        clipChildren = false
        clipToPadding = false
    }

    /**
     * Sees every touch here first (lens mode, #401): true takes it from the key, which then sees none
     * of that finger's touch.
     */
    var interceptTouch: ((MotionEvent) -> Boolean)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) beforePress?.invoke()
        if (interceptTouch?.invoke(ev) == true) return true
        return super.dispatchTouchEvent(ev)
    }

    /** Reached only for touches the key did not take: those in the gap around it. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            forwarding = false
            if (key.width <= 0 || key.height <= 0) return false
            shiftX = shift(ev.x, key.left, key.right)
            shiftY = shift(ev.y, key.top, key.bottom)
            if (shiftX == 0f && shiftY == 0f) return false // on the key, which declined it
        } else if (!forwarding) {
            return false
        }
        val copy = MotionEvent.obtain(ev)
        copy.offsetLocation(shiftX - key.left, shiftY - key.top)
        val handled = key.dispatchTouchEvent(copy)
        copy.recycle()
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                forwarding = handled
                if (handled) onGapPress(shiftX, shiftY)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> forwarding = false
        }
        return handled || action != MotionEvent.ACTION_DOWN
    }

    /** A keyboard rebuilt mid-press: the next press starts clean. */
    override fun onDetachedFromWindow() {
        forwarding = false
        super.onDetachedFromWindow()
    }

    companion object {
        /** How far [pos] must move to land on the key spanning [start] until [end] (0 when it is on it). */
        fun shift(pos: Float, start: Int, end: Int): Float = when {
            pos < start -> start - pos
            pos > end - 1 -> (end - 1) - pos
            else -> 0f
        }
    }
}
