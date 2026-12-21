package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.content.Context
import android.content.res.Configuration

/** Stores the [KeyboardStyle] in SharedPreferences, shared by the settings screen and the keyboard service. */
object StylePrefs {
    /** The SharedPreferences file of the style; Restore defaults clears it (see SettingsReset). */
    const val FILE = "keyboard_style"

    /** The style as chosen and stored: the chosen theme, before the [ThemeMode] (see [shown]). */
    fun load(context: Context): KeyboardStyle {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        // The lens key's setting (#401) gave way to lens mode: dropped, whatever it held.
        if (prefs.contains(KeyboardStyle.LEGACY_LENS_KEY)) prefs.edit().remove(KeyboardStyle.LEGACY_LENS_KEY).apply()
        val map = prefs.all.mapValues { it.value?.toString() }
        val style = KeyboardStyle.fromMap(map)
        // Material You is built from the system colors, so only a Context can resolve it.
        val dynamic = if (map[KeyboardStyle.THEME] == DynamicTheme.ID) DynamicTheme.build(context) else null
        return if (dynamic != null) style.copy(theme = dynamic) else style
    }

    /** The stored style as the keyboard shows it now (see [shown]). */
    fun loadShown(context: Context): KeyboardStyle = shown(context, load(context))

    /**
     * [style] as it is drawn under the phone's current dark mode (#46): Material You is built light or
     * dark for the [ThemeMode], then [KeyboardStyle.shown] picks the theme's side and AMOLED black.
     */
    fun shown(context: Context, style: KeyboardStyle): KeyboardStyle {
        val systemNight = systemNight(context)
        val theme = if (style.theme.id == DynamicTheme.ID) {
            DynamicTheme.build(context, style.themeMode.night(systemNight)) ?: style.theme
        } else style.theme
        return style.copy(theme = theme).shown(systemNight)
    }

    /** Whether the phone is in dark mode now. */
    fun systemNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    fun save(context: Context, style: KeyboardStyle) {
        val editor = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        style.toMap().forEach { (k, v) -> editor.putString(k, v) }
        editor.apply()
    }
}
