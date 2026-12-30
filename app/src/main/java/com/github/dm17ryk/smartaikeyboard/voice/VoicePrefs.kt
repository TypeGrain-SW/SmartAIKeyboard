package com.github.dm17ryk.smartaikeyboard.voice

import android.content.Context

/**
 * The user's choices for voice typing (#53), in a file of its own that is left out of every backup: on a new
 * phone the microphone and going online are asked for again.
 */
class VoicePrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * The user read what voice typing does with the microphone and agreed. Asked for apart from Android's
     * permission, which may have been given for My sounds (#542) and says nothing about the keyboard.
     */
    var disclosureAccepted: Boolean
        get() = prefs.getBoolean(KEY_DISCLOSURE, false)
        set(value) = prefs.edit().putBoolean(KEY_DISCLOSURE, value).apply()

    /** "Only on this phone": on until the user agrees, after a warning, that the audio may go online. */
    var onlyOnPhone: Boolean
        get() = prefs.getBoolean(KEY_ONLY_ON_PHONE, true)
        set(value) = prefs.edit().putBoolean(KEY_ONLY_ON_PHONE, value).apply()

    /** Typegrain's own recognition, for the languages whose model is on the phone (#999); the phone's own one until the user chooses. */
    var ownEngine: Boolean
        get() = prefs.getBoolean(KEY_OWN_ENGINE, false)
        set(value) = prefs.edit().putBoolean(KEY_OWN_ENGINE, value).apply()

    companion object {
        const val FILE = "voice_typing"
        const val KEY_DISCLOSURE = "disclosure_accepted"
        const val KEY_ONLY_ON_PHONE = "only_on_phone"
        const val KEY_OWN_ENGINE = "own_engine"
    }
}
