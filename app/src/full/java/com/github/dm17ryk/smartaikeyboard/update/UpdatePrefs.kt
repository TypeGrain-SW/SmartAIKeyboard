package com.github.dm17ryk.smartaikeyboard.update

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset

/** What the last check, download or install of a release update came to (#335), for About. */
data class UpdateStatus(val kind: Kind, val at: Long, val detail: String = "") {
    enum class Kind {
        /** No newer version; [detail] is the installed one. */
        UP_TO_DATE,
        /** A newer version was found; [detail] is it. */
        FOUND,
        /** GitHub could not be asked or answered with an error; [detail] says what. */
        CHECK_FAILED,
        /** The APK or its checksum did not download; [detail] says why. */
        DOWNLOAD_FAILED,
        /** The APK did not match its published SHA-256 and was deleted unopened. */
        MISMATCH,
        /** The APK passed its check and went to Android's installer; [detail] is its version. */
        INSTALLING,
        /** Android did not install it; [detail] is Android's message. */
        INSTALL_FAILED,
    }
}

/**
 * The release updates' state (#335): when GitHub was last asked, the Beta versions switch, the
 * newer version found (kept, so About shows it without asking again), the last one a notification
 * was shown for, and the last [UpdateStatus]. No token or account: there is none to keep.
 */
class UpdatePrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var lastCheckAt: Long
        get() = prefs.getLong(KEY_LAST_CHECK, 0L)
        set(v) = prefs.edit().putLong(KEY_LAST_CHECK, v).apply()

    /** Offer pre-releases to a release build too. Off by default; a pre-release build gets them anyway. */
    var betas: Boolean
        get() = prefs.getBoolean(KEY_BETAS, false)
        set(v) = prefs.edit().putBoolean(KEY_BETAS, v).apply()

    /** The tag a notification was last shown for: each new version is announced once. */
    var notifiedTag: String
        get() = prefs.getString(KEY_NOTIFIED, "").orEmpty()
        set(v) = prefs.edit().putString(KEY_NOTIFIED, v).apply()

    var offer: UpdateOffer?
        get() {
            val tag = prefs.getString(KEY_TAG, null) ?: return null
            val version = Version.parse(tag) ?: return null
            return UpdateOffer(
                version = version,
                tag = tag,
                notes = prefs.getString(KEY_NOTES, "").orEmpty(),
                apk = ReleaseAsset(prefs.getLong(KEY_APK_ID, 0), prefs.getString(KEY_APK_NAME, "").orEmpty(), prefs.getLong(KEY_APK_SIZE, 0)),
                checksum = ReleaseAsset(prefs.getLong(KEY_SUM_ID, 0), prefs.getString(KEY_SUM_NAME, "").orEmpty(), prefs.getLong(KEY_SUM_SIZE, 0)),
                prerelease = prefs.getBoolean(KEY_PRERELEASE, version.isPrerelease),
            )
        }
        set(v) {
            val edit = prefs.edit()
            if (v == null) {
                listOf(KEY_TAG, KEY_NOTES, KEY_APK_ID, KEY_APK_NAME, KEY_APK_SIZE, KEY_SUM_ID, KEY_SUM_NAME, KEY_SUM_SIZE, KEY_PRERELEASE)
                    .forEach { edit.remove(it) }
            } else {
                edit.putString(KEY_TAG, v.tag).putString(KEY_NOTES, v.notes).putBoolean(KEY_PRERELEASE, v.prerelease)
                    .putLong(KEY_APK_ID, v.apk.id).putString(KEY_APK_NAME, v.apk.name).putLong(KEY_APK_SIZE, v.apk.size)
                    .putLong(KEY_SUM_ID, v.checksum.id).putString(KEY_SUM_NAME, v.checksum.name).putLong(KEY_SUM_SIZE, v.checksum.size)
            }
            edit.apply()
        }

    var status: UpdateStatus?
        get() {
            val kind = prefs.getString(KEY_STATUS_KIND, null)?.let { name -> UpdateStatus.Kind.entries.firstOrNull { it.name == name } } ?: return null
            return UpdateStatus(kind, prefs.getLong(KEY_STATUS_AT, 0L), prefs.getString(KEY_STATUS_DETAIL, "").orEmpty())
        }
        set(v) {
            prefs.edit().putString(KEY_STATUS_KIND, v?.kind?.name).putLong(KEY_STATUS_AT, v?.at ?: 0L)
                .putString(KEY_STATUS_DETAIL, v?.detail).apply()
        }

    companion object {
        /** Named in SettingsReset, which every build has (the Play build has no updater, #180). */
        const val FILE = SettingsReset.RELEASE_UPDATES_FILE
        private const val KEY_LAST_CHECK = "last_check"
        private const val KEY_BETAS = SettingsReset.RELEASE_UPDATES_BETAS
        private const val KEY_NOTIFIED = "notified_tag"
        private const val KEY_TAG = "offer_tag"
        private const val KEY_NOTES = "offer_notes"
        private const val KEY_APK_ID = "offer_apk_id"
        private const val KEY_APK_NAME = "offer_apk_name"
        private const val KEY_APK_SIZE = "offer_apk_size"
        private const val KEY_SUM_ID = "offer_sum_id"
        private const val KEY_SUM_NAME = "offer_sum_name"
        private const val KEY_SUM_SIZE = "offer_sum_size"
        private const val KEY_PRERELEASE = "offer_prerelease"
        private const val KEY_STATUS_KIND = "status_kind"
        private const val KEY_STATUS_AT = "status_at"
        private const val KEY_STATUS_DETAIL = "status_detail"
    }
}
