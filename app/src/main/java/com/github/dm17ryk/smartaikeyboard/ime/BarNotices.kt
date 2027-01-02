package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Handler
import android.os.SystemClock

/**
 * The bar has one place for a notice and two that write there: the one-tap tools (#289), and voice typing, which says
 * that words are missing (#1222). The tools' one goes first, as it may hold their Undo or Stop; the missing words are
 * said when it is gone, and when the keyboard is there to see: said while it goes out of sight, they wait for the next
 * time it opens, but not for long. A tap belongs to the notice that is shown.
 */
internal class BarNotices(private val main: Handler, private val show: (text: String?, description: String?) -> Unit) {
    private var isTools = false
    private var missing: String? = null
    private var saidAt = 0L
    private var isHidden = false
    private val over = Runnable { endMissing() }

    /** A one-tap tool's notice; null takes it away. */
    fun showTools(text: String?, description: String?) {
        isTools = text != null
        main.removeCallbacks(over)
        if (text == null && missing != null) showMissing() else show(text, description)
    }

    fun sayMissing(text: String) {
        missing = text
        saidAt = SystemClock.elapsedRealtime()
        if (!isTools) showMissing()
    }

    /** The bar was built anew. */
    fun barMade() {
        if (!isTools && missing != null) showMissing()
    }

    /** The keyboard went out of sight: what is said now was not seen to the end. */
    fun hidden() {
        isHidden = true
        main.removeCallbacks(over)
    }

    /** The keyboard is there to see, maybe as before. */
    fun shown() {
        if (!isHidden) return
        isHidden = false
        if (missing == null) return
        if (SystemClock.elapsedRealtime() - saidAt > KEPT_MS) endMissing() else if (!isTools) showMissing()
    }

    /** A tap on the notice; [onTools] does what the tools' one says. */
    fun tap(onTools: () -> Unit) {
        if (isTools) onTools() else endMissing()
    }

    fun destroy() = main.removeCallbacks(over)

    private fun showMissing() {
        show(missing, missing)
        main.removeCallbacks(over)
        if (!isHidden) main.postDelayed(over, MISSING_MS)
    }

    private fun endMissing() {
        main.removeCallbacks(over)
        if (missing == null) return
        missing = null
        if (!isTools) show(null, null)
    }

    private companion object {
        const val MISSING_MS = 4_000L

        /** Later it would be about words the user has forgotten. */
        const val KEPT_MS = 60_000L
    }
}
