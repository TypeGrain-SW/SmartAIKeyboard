package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs

/**
 * The Lens tool (#401): it switches the lens key in the stored style, the setting Keys & look > Size >
 * "Lens key for low vision" shows, so the tool and the switch always agree.
 */
object LensTool {
    /** Whether the lens key is on, as stored. */
    fun isOn(context: Context): Boolean = StylePrefs.load(context).lensKey

    /** Turns the stored lens key on or off; returns whether it is on now. */
    fun toggle(context: Context): Boolean {
        val stored = StylePrefs.load(context)
        val on = !stored.lensKey
        StylePrefs.save(context, stored.copy(lensKey = on))
        return on
    }
}
