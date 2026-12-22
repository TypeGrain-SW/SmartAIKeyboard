package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.SharedPreferences
import com.github.dm17ryk.smartaikeyboard.sound.BuiltInPacks
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks

/**
 * Key sound settings (#20, #529), shared by the settings screen and the keyboard. Stored in the "sound"
 * SharedPreferences file; the sound player follows changes as they are made ([listen]).
 */
class SoundPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val packs by lazy { UserPacks.root(context) }

    /**
     * The sound: [SoundChoice.FOLLOW_SKIN] or a pack id (#529). A profile picked before #529 (stored under
     * [KEY_PROFILE]) is its built-in pack; with neither stored, the default, Follow the skin. One of the
     * user's own packs (#542) that is no longer on the phone (deleted, or a backup restored on another phone:
     * the packs stay out of backups) follows the skin too.
     */
    var choice: String
        get() {
            prefs.getString(KEY_PACK, null)?.let { stored ->
                val c = SoundChoice.parse(stored)
                return if (SoundChoice.mine(c) != null && !UserPacks.exists(packs, c)) SoundChoice.DEFAULT else c
            }
            val legacy = prefs.getString(KEY_PROFILE, null) ?: return SoundChoice.DEFAULT
            return BuiltInPacks.id(SoundProfile.byName(legacy))
        }
        set(v) = prefs.edit().putString(KEY_PACK, SoundChoice.parse(v)).remove(KEY_PROFILE).apply()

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
    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    companion object {
        const val FILE = "sound"
        /** The sound profile chosen before #529 (a [SoundProfile] name): read when [KEY_PACK] is not stored. */
        const val KEY_PROFILE = "profile"
        /** The sound chosen (#529): [SoundChoice.FOLLOW_SKIN] or a pack id. */
        const val KEY_PACK = "pack"
        const val KEY_VOLUME = "volume_pct"
        const val KEY_MUTE_SILENT = "mute_when_silent"
        const val DEFAULT_VOLUME = 50
        val VOLUME_RANGE = 0..100
    }
}
