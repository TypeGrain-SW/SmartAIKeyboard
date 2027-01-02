package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R

/**
 * A setting that Settings can be opened at and point out (#260): it opens [page], scrolls to the
 * switch labelled [label], highlights it and gives it the accessibility focus. Reached by
 * [SettingsActivity.EXTRA_HIGHLIGHT] = [key], or from inside Settings ([SettingsHost.openAt]).
 * Pointing at a switch never moves it: its own listener, with its consent dialog, still decides.
 */
enum class Highlight(val key: String, val page: SettingsPage, @StringRes val label: Int, val needsRelay: Boolean) {
    /** "Send crash reports automatically" on the crash card (#248), only in a build with a crash relay. */
    CRASH_AUTO_SEND("crash_auto_send", SettingsPage.HELP, R.string.crash_relay_auto_switch, needsRelay = true),

    /** The clipboard history, from the keyboard's panel while it is off (#1304). */
    CLIPBOARD_HISTORY("clipboard_history", SettingsPage.TYPING, R.string.typing_clipboard_history, needsRelay = false);

    // TODO(#103): TYPING_STATS, the anonymous typing statistics switch, once it exists.

    /** Opens Settings here from the keyboard: anew, as a screen left open elsewhere would come back on its own page. */
    fun intent(context: Context): Intent = Intent(context, SettingsActivity::class.java)
        .putExtra(SettingsActivity.EXTRA_HIGHLIGHT, key)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    /** Whether this build has the setting at all. */
    fun available(relayAvailable: Boolean): Boolean = !needsRelay || relayAvailable

    companion object {
        fun byKey(key: String?): Highlight? = entries.firstOrNull { it.key == key }
    }
}

/** Where Settings opens: a [page] (null for the home list), and the setting to point out on it, if any. */
data class Landing(val page: SettingsPage?, val highlight: Highlight?) {
    companion object {
        /**
         * From the intent's extras: [highlightKey] wins and brings its own page. A key this build
         * lacks (a switch that needs the crash relay, in a build without one) still opens its page,
         * without pointing at anything; an unknown key is ignored, and [pageName] decides.
         */
        fun of(pageName: String?, highlightKey: String?, relayAvailable: Boolean): Landing {
            val known = Highlight.byKey(highlightKey)
            if (known != null) return Landing(known.page, known.takeIf { it.available(relayAvailable) })
            return Landing(SettingsPage.byName(pageName)?.takeIf { it.linkable }, null)
        }
    }
}
