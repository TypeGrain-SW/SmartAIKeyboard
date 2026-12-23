package com.github.dm17ryk.smartaikeyboard.move

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset

/** Where the bridge's move stands, for its card (#456). */
data class MoveStatus(val kind: Kind, val detail: String = "") {
    enum class Kind {
        /** No new app found to install (no release, or the relay has no dev build). */
        NOT_FOUND,
        /** The download failed; [detail] says why. */
        DOWNLOAD_FAILED,
        /** The download did not match its checksum, or is not the new app signed with a pinned key. */
        CHECK_FAILED,
        /** This build pins no certificate of the new app: it cannot move. */
        NO_PINS,
        /** The new app went to Android's installer. */
        INSTALLING,
        /** Android did not install it; [detail] is its message. */
        INSTALL_FAILED,
        /**
         * The new app is installed but not signed with a pinned certificate: someone else's build. On
         * Android 7 to 8.1 the downloaded file's signer cannot be read before the install, so only the
         * installed app's is checked; nothing is ever handed to it.
         */
        WRONG_SIGNER,
        /** The backup could not be made or handed to the new app; [detail] says why, for the log only (it is not translated). */
        HAND_OVER_FAILED,
        /** The backup could not be made: the learned words could not be read (#751). */
        WORDS_UNREADABLE,
        /** The new app's screen is open with the backup; its answer is awaited. */
        HANDING_OVER,
        /** The new app did not take the backup (it failed, or was left before it answered). */
        NOT_TAKEN,
        /** The new app refused: it already took the words and settings of an earlier move. */
        ALREADY_MOVED,
        /** The new app refused: it has words of its own, which a move would replace. */
        NEW_APP_IN_USE,
        /** The new app took the backup (it answered RESULT_OK). */
        HANDED_OVER,
    }
}

/**
 * The move's state (#456). In the bridge: whether Move now was tapped (the backup goes to the new app
 * once that is installed), its [status], and when the keyboard last reminded of it. In the new app:
 * which app handed it a backup, and when; the old app is then asked to be removed.
 */
class MovePrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var requested: Boolean
        get() = prefs.getBoolean(KEY_REQUESTED, false)
        set(v) = prefs.edit().putBoolean(KEY_REQUESTED, v).apply()

    var status: MoveStatus?
        get() {
            val name = prefs.getString(KEY_STATUS, null) ?: return null
            val kind = MoveStatus.Kind.entries.firstOrNull { it.name == name } ?: return null
            return MoveStatus(kind, prefs.getString(KEY_STATUS_DETAIL, "").orEmpty())
        }
        set(v) = prefs.edit().putString(KEY_STATUS, v?.kind?.name).putString(KEY_STATUS_DETAIL, v?.detail).apply()

    /** When the backup last went to the new app's screen (the bridge), 0 when never. */
    var handOverAt: Long
        get() = prefs.getLong(KEY_HAND_OVER_AT, 0L)
        set(v) = prefs.edit().putLong(KEY_HAND_OVER_AT, v).apply()

    var lastNoticeAt: Long
        get() = prefs.getLong(KEY_NOTICE_AT, 0L)
        set(v) = prefs.edit().putLong(KEY_NOTICE_AT, v).apply()

    /** The package that handed this app its words and settings, or null when none did. */
    val movedFrom: String? get() = prefs.getString(KEY_MOVED_FROM, null)

    /**
     * Whether the new app already asked, once after the move, for the log consents the move does not
     * carry (#474). Set once the round ends, each dialog answered (a Not now too: it stays unanswered,
     * and the Debug and Typing logs pages ask again); a round cut short is asked again.
     */
    var consentsAsked: Boolean
        get() = prefs.getBoolean(KEY_CONSENTS_ASKED, false)
        set(v) = prefs.edit().putBoolean(KEY_CONSENTS_ASKED, v).apply()

    /** Written at once: the new app opens its screens right after. */
    fun markMoved(from: String, at: Long) {
        prefs.edit().putString(KEY_MOVED_FROM, from).putLong(KEY_MOVED_AT, at)
            .putBoolean(KEY_CONSENTS_ASKED, false).commit()
    }

    companion object {
        /** Named in SettingsReset, which every build has (the Play build has no move, #180). */
        const val FILE = SettingsReset.APP_MOVE_FILE
        private const val KEY_REQUESTED = "requested"
        private const val KEY_STATUS = "status"
        private const val KEY_STATUS_DETAIL = "status_detail"
        private const val KEY_NOTICE_AT = "notice_at"
        private const val KEY_HAND_OVER_AT = "hand_over_at"
        private const val KEY_MOVED_FROM = "moved_from"
        private const val KEY_MOVED_AT = "moved_at"
        private const val KEY_CONSENTS_ASKED = "consents_asked"
    }
}
