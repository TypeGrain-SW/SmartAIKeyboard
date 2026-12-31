package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.PopupWindow

/**
 * The one window the previews of tapped keys are drawn in (#894). It lies still over the keys, and over the app as far
 * as the top row's bubbles reach, takes no touches, and stays open while typing goes on. A window for every tap made
 * the system open and drop a drawing surface per letter typed: that hung the emulator's graphics and is wasted work
 * on a phone.
 */
internal class PreviewStage(private val context: Context) {

    /** Where the bubbles are put; its left edge is the keyboard window's. */
    val floor = FrameLayout(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    /** The window's top edge, in the coordinates of the keyboard's window; negative over the app. */
    var top = 0
        private set

    private var window: PopupWindow? = null
    private var token: IBinder? = null
    private var width = 0
    private var height = 0
    /** How far above the keys the window reaches. It only grows, so that its size settles at once. */
    private var roof = 0
    private val main = Handler(Looper.getMainLooper())
    private val closing = Runnable { close() }

    /** Opens the window over [keys], if it is not there yet, so that it reaches up to [upTo] in the keyboard's window. */
    @SuppressLint("RtlHardcoded") // placed by its left edge in every script
    fun open(keys: View, upTo: Int) {
        main.removeCallbacks(closing)
        val at = IntArray(2).also { keys.getLocationInWindow(it) }
        roof = maxOf(roof, at[1] - upTo)
        val newTop = at[1] - roof
        val newWidth = keys.rootView.width
        val newHeight = keys.height + roof
        val same = newTop == top && newWidth == width && newHeight == height
        top = newTop; width = newWidth; height = newHeight
        val open = window?.takeIf { it.isShowing && token === keys.windowToken }
        if (open != null) {
            if (!same) open.update(0, top, width, height)
            return
        }
        window?.dismiss()
        window = PopupWindow(floor, width, height, false).apply {
            isClippingEnabled = false
            isOutsideTouchable = false
            isTouchable = false
            animationStyle = 0 // the bubbles move, not the window
            showAtLocation(keys, Gravity.TOP or Gravity.LEFT, 0, top)
        }
        token = keys.windowToken
    }

    /** No bubble is shown now: the window goes too, unless a key comes soon. */
    fun rest() {
        main.removeCallbacks(closing)
        if (window != null) main.postDelayed(closing, KEEP_MS)
    }

    fun close() {
        main.removeCallbacks(closing)
        window?.dismiss()
        window = null
        token = null
    }

    companion object {
        /** How long after the last key the window waits for the next one. */
        const val KEEP_MS = 3000L
    }
}
