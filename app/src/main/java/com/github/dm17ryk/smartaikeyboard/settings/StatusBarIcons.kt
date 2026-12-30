package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.graphics.Color
import androidx.core.view.WindowCompat
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.google.android.material.color.MaterialColors

/** The clock and icons of the status bar over a settings page (#1085). */
object StatusBarIcons {

    /**
     * Makes them dark on a light page and light on a dark one. Android 15+ draws the page behind the bar and
     * leaves the icons white unless the app says otherwise. A change of the phone's mode builds the activity
     * again, and with it this choice.
     */
    fun fit(activity: Activity) {
        val window = activity.window
        val page = MaterialColors.getColor(activity, android.R.attr.colorBackground, Color.BLACK)
        @Suppress("DEPRECATION") // Transparent where the page is drawn behind the bar; older versions paint this color.
        val bar = window.statusBarColor
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = darkIcons(bar, page)
    }

    /** Whether dark icons are due on the status bar's own color [bar], as far as it covers the [page] behind it. */
    fun darkIcons(bar: Int, page: Int): Boolean = ThemeColors.isLight(ThemeColors.mix(page, bar, Color.alpha(bar) / 255f))
}
