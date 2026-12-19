package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.content.SharedPreferences

/**
 * The tools pinned to the toolbar as saved (#24): the one list that the tools panel's touch and hold,
 * the keyboard and Settings' Toolbar buttons page all read and write, so they always agree.
 */
object PinnedTools {
    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(LlmKeyboardService.TOOL_PREFS, Context.MODE_PRIVATE)

    /**
     * The pinned tools as saved, or the defaults when nothing is. Once per install, a bar still saved as
     * the defaults before #289 is moved to the new defaults; a bar the user picked stays ([Tools.migrate]).
     */
    fun load(context: Context): List<Tool> {
        val prefs = prefs(context)
        if (prefs.getInt(LlmKeyboardService.KEY_PINS_VERSION, 0) < Tools.PINS_VERSION) {
            val migrated = Tools.migrate(prefs.getString(LlmKeyboardService.KEY_PINNED, null))
            prefs.edit()
                .putString(LlmKeyboardService.KEY_PINNED, migrated)
                .putInt(LlmKeyboardService.KEY_PINS_VERSION, Tools.PINS_VERSION)
                .apply()
        }
        return Tools.parse(prefs.getString(LlmKeyboardService.KEY_PINNED, null))
    }

    /** Saves [pinned] as the user's choice, in its order. */
    fun save(context: Context, pinned: List<Tool>) {
        prefs(context).edit().putString(LlmKeyboardService.KEY_PINNED, Tools.format(pinned)).apply()
    }

    /** Back to "nothing saved", which is [Tools.DEFAULT_PINNED]; the version of the format is kept. */
    fun reset(context: Context) {
        prefs(context).edit().remove(LlmKeyboardService.KEY_PINNED).apply()
    }
}
