package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.SharedPreferences
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins

/**
 * Key sound settings (#20), shared by the settings screen and the keyboard. Stored in the "sound"
 * SharedPreferences file; the sound player follows changes as they are made ([listen]).
 */
class SoundPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val style = context.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE)

    /** An absent key follows the skin. Existing names, including an explicit NONE, keep their meaning. */
    var profile: SoundProfile?
        get() = prefs.getString(KEY_PROFILE, null)?.let { SoundProfile.byName(it) }
        set(v) = prefs.edit().putString(KEY_PROFILE, v?.name).apply()

    /** A theme picked over a skin leaves its decorations stored, but the skin is no longer worn. */
    fun effectiveProfile(): SoundProfile {
        profile?.let { return it }
        val skin = Skins.byId(style.getString(KeyboardStyle.SKIN, null))
        return skin?.takeIf { it.theme.id == style.getString(KeyboardStyle.THEME, null) }?.defaultSound
            ?: SoundProfile.DEFAULT
    }

    /** 0 is silent, 100 the loudest. */
    var volumePct: Int
        get() = prefs.getInt(KEY_VOLUME, DEFAULT_VOLUME).coerceIn(VOLUME_RANGE)
        set(v) = prefs.edit().putInt(KEY_VOLUME, v.coerceIn(VOLUME_RANGE)).apply()

    /** No key sounds while the phone is on silent or vibrate. */
    var muteWhenSilent: Boolean
        get() = prefs.getBoolean(KEY_MUTE_SILENT, true)
        set(v) = prefs.edit().putBoolean(KEY_MUTE_SILENT, v).apply()

    /**
     * Calls [listener] after each change. Android keeps the registered listeners in a WeakHashMap
     * (SharedPreferencesImpl.mListeners), so the caller must keep its own strong reference to [listener]
     * (KeySoundPlayer keeps it in a field), or it may be collected and stop being called.
     */
    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        style.registerOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val FILE = "sound"
        const val KEY_PROFILE = "profile"
        const val KEY_VOLUME = "volume_pct"
        const val KEY_MUTE_SILENT = "mute_when_silent"
        const val DEFAULT_VOLUME = 50
        val VOLUME_RANGE = 0..100
    }
}
