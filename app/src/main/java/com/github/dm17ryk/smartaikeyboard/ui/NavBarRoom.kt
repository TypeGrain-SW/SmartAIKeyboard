package com.github.dm17ryk.smartaikeyboard.ui

import android.os.Build
import android.view.View
import android.view.ViewGroup

/**
 * The room the keyboard keeps for the navigation bar under its keys (#323), only where its window reaches
 * behind the bar.
 *
 * Before Android 8.0 the system ends the content of an input method's window above the bar by itself (a bottom
 * margin on the window's content view), and still tells the views inside of the bar's inset. Room for
 * that inset would be a second one: an empty band under the space bar.
 */
object NavBarRoom {

    /** Whether the area behind the keys goes on behind the navigation bar. */
    val reachesBehindBar: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    /** The room [view], at the bottom of the keyboard's window, keeps for a bar whose inset is [navPx]. */
    fun under(view: View, navPx: Int): Int =
        if (reachesBehindBar) navPx else (navPx - keptBySystemPx(view)).coerceAtLeast(0)

    private fun keptBySystemPx(view: View): Int {
        val content = view.rootView.findViewById<View>(android.R.id.content)
        return (content?.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
    }
}
