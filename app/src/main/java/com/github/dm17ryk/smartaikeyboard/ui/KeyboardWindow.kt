package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/**
 * The area the keyboard's window spans (#263): the display it is on, less its navigation bar and
 * cutout. The keyboard fits its rows to this height ([KeyboardSize.windowFit]), and the photo frame
 * in the settings measures the keys with it, so the two agree.
 *
 * Not a context's own display metrics: those of an activity in split screen are its half of the
 * screen, while the input method's window still spans the whole display (the system attaches the
 * keyboard to the app's window only for a full-screen app). Both sides ask here with their own
 * context, and get the display's area either way.
 */
object KeyboardWindow {

    /**
     * A width and a height in px, and the navigation bar's height at the display's bottom edge, where the
     * keyboard keeps room for it under its keys; null where the display is not known: a caller then
     * takes its own window's. [tablet]: the display's shorter side is [TABLET_MIN_DP] or more (#1124).
     * [barUnderKeys]: the keyboard's background may go on behind the bar; never on Android 7 ([NavBarRoom]).
     */
    data class Area(
        val widthPx: Int, val heightPx: Int, val navBottomPx: Int? = null, val tablet: Boolean = false, val barUnderKeys: Boolean = true,
    ) {
        /** A tablet turned sideways (#1124): wider keys, and the whole keyboard in half of the screen. */
        val wideTablet: Boolean get() = tablet && widthPx > heightPx

        /**
         * The height the rows are fitted to ([KeyboardSize.windowFit]). On a tablet turned sideways the room
         * for the navigation bar under the keys counts too: half of this height and the bar are half of the screen.
         */
        val rowsPx: Int get() = if (wideTablet) heightPx - (navBottomPx ?: 0) else heightPx
    }

    private fun isTablet(widthPx: Int, heightPx: Int, context: Context): Boolean =
        (minOf(widthPx, heightPx) / context.resources.displayMetrics.density).roundToInt() >= TABLET_MIN_DP

    /** The smallest width in dp from which a window is a tablet's: Android's own line (sw600dp). */
    const val TABLET_MIN_DP = 600

    /** Whether [config] is a tablet's, whichever way it is turned (#1118). */
    fun isTablet(config: Configuration): Boolean = config.smallestScreenWidthDp >= TABLET_MIN_DP

    /** The area for [context]: an activity, or the input method service. */
    fun area(context: Context): Area =
        largestWindow(context) ?: displayArea(context).copy(barUnderKeys = !NavBarRoom.maybeKeptBySystem)

    /**
     * Android 11 and later: the largest window on the display (the whole display area, also in split
     * screen), less the navigation bar and cutout it would have.
     */
    private fun largestWindow(context: Context): Area? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        // A context that is not tied to a display (the input method service on Android 11) throws here.
        val metrics = runCatching { context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics }
            .getOrNull() ?: return null
        if (metrics.bounds.isEmpty) return null
        return fromLargestWindow(metrics.bounds, metrics.windowInsets)
            .copy(tablet = isTablet(metrics.bounds.width(), metrics.bounds.height(), context))
    }

    /**
     * The area of a largest window with [bounds] and [insets]: less its navigation bar and cutout, and
     * the navigation bar's height at its bottom edge. Not a page's own insets: a page in the top half of
     * a split screen has no navigation bar under it, while the keyboard at the bottom does.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    internal fun fromLargestWindow(bounds: Rect, insets: WindowInsets): Area {
        val bars = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
        val nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
        return Area(bounds.width() - bars.left - bars.right, bounds.height() - bars.top - bars.bottom, nav.bottom)
    }

    /**
     * Before Android 11, or where the largest window is not known: the apps' area of the display (its
     * size less the navigation bar and, from Android 9, the cutout), and the navigation bar under it.
     *
     * The display as the application sees it, not as an activity does: from Android 9 an activity's
     * display reports the activity's own window, its half in split screen.
     */
    @Suppress("DEPRECATION")
    private fun displayArea(context: Context): Area {
        val display = context.applicationContext.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display == null) {
            val own = context.resources.displayMetrics
            return Area(own.widthPixels, own.heightPixels, tablet = isTablet(own.widthPixels, own.heightPixels, context))
        }
        val apps = DisplayMetrics().also { display.getMetrics(it) }
        val real = DisplayMetrics().also { display.getRealMetrics(it) }
        val nav = when (val cutout = cutoutPx(context, display)) {
            null -> navBottomUnknownCutout(real.heightPixels, apps.heightPixels, systemNavBarPx())
            else -> navBottomFrom(real.heightPixels, apps.heightPixels, cutout)
        }
        return Area(apps.widthPixels, apps.heightPixels, nav, isTablet(real.widthPixels, real.heightPixels, context))
    }

    /**
     * The navigation bar under the apps' area, before Android 11: what the display's real height has
     * beyond the apps' area, less the cutout's (which that area leaves out too, from Android 9). The
     * status bar is part of the apps' area, so it does not count; a bar at the side (a turned phone)
     * takes no height, so it gives 0.
     */
    internal fun navBottomFrom(realHeightPx: Int, appHeightPx: Int, cutoutPx: Int): Int =
        (realHeightPx - appHeightPx - cutoutPx).coerceAtLeast(0)

    /**
     * The navigation bar on Android 9 when the cutout is not known (a page not yet attached, or in the
     * lower half of a split screen, whose insets do not reach the cutout): the apps' area may leave out
     * a notch too, so what lies beyond it is at most the system's bar height [systemBarPx]. Null when
     * that is not known either: the caller then takes its own window's.
     */
    internal fun navBottomUnknownCutout(realHeightPx: Int, appHeightPx: Int, systemBarPx: Int): Int? =
        if (systemBarPx > 0) navBottomFrom(realHeightPx, appHeightPx, 0).coerceAtMost(systemBarPx) else null

    /**
     * The height the display's cutout takes from the apps' area, at its top and bottom: 0 without one,
     * null where it is not known (Android 9, from a page's insets that do not have it).
     */
    private fun cutoutPx(context: Context, display: Display): Int? {
        val cutout = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> display.cutout ?: return 0
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                (context as? Activity)?.window?.decorView?.rootWindowInsets?.displayCutout ?: return null
            else -> return 0
        }
        return cutout.safeInsetTop + cutout.safeInsetBottom
    }

    /** The system's navigation bar height (the framework's own size for it), or 0 where it has none. */
    @android.annotation.SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun systemNavBarPx(): Int {
        val res = Resources.getSystem()
        val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) res.getDimensionPixelSize(id) else 0
    }
}
