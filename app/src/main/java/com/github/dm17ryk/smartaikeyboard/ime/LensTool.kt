package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs

/**
 * The Lens tool (#401): it switches lens mode ([TypingPrefs.lensMode]) on and off, from its tile and from
 * its button pinned on the toolbar alike.
 */
object LensTool {
    /** Whether lens mode is on, as stored. */
    fun isOn(context: Context): Boolean = TypingPrefs(context).lensMode

    /** Turns lens mode on or off; returns whether it is on now. */
    fun toggle(context: Context): Boolean {
        val prefs = TypingPrefs(context)
        val on = !prefs.lensMode
        prefs.lensMode = on
        return on
    }
}
