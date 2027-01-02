package com.github.dm17ryk.smartaikeyboard.ui

import android.os.Build
import android.view.View
import android.view.ViewGroup

/**
 * The room the keyboard keeps for the navigation bar under its keys (#323), only where the system does not keep
 * it already (#1253).
 *
 * Android 7 ends the content of a keyboard's window above the bar by itself (a bottom margin on the window's
 * content view), and still tells the views inside of the bar's inset. Room for that inset would be a second one:
 * an empty band under the space bar. Android 8.0 and later tell only of a bar that the content does reach behind.
 */
object NavBarRoom {

    /** Whether the bar's inset may be told although the system already keeps the room for it. */
    val maybeKeptBySystem: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O

    /** The room [view], at the bottom of the keyboard's window, keeps for a bar whose inset is [navPx]. */
    fun under(view: View, navPx: Int): Int =
        if (maybeKeptBySystem) (navPx - keptBySystemPx(view)).coerceAtLeast(0) else navPx

    private fun keptBySystemPx(view: View): Int {
        val content = view.rootView.findViewById<View>(android.R.id.content)
        return (content?.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
    }
}
