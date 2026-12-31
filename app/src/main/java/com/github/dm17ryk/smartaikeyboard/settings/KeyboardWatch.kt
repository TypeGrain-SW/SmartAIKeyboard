package com.github.dm17ryk.smartaikeyboard.settings

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Looks every short while whether the keyboard was turned on in Android's settings, which lead nowhere themselves,
 * and calls [cameOn] once when it was (#1180). It ends then, with [stop], or after [LIMIT_MS].
 */
internal class KeyboardWatch(private val isOn: () -> Boolean, private val cameOn: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var until = 0L
    private val look = Runnable { check() }

    fun start() {
        stop()
        until = SystemClock.elapsedRealtime() + LIMIT_MS
        handler.postDelayed(look, EVERY_MS)
    }

    fun stop() = handler.removeCallbacks(look)

    private fun check() {
        if (SystemClock.elapsedRealtime() >= until) return
        if (isOn()) cameOn() else handler.postDelayed(look, EVERY_MS)
    }

    companion object {
        const val EVERY_MS = 500L
        /** Long enough to find the keyboard in the list and read Android's warnings. */
        const val LIMIT_MS = 5 * 60_000L
    }
}
