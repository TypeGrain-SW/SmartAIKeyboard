package com.github.dm17ryk.smartaikeyboard.update

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.move.AppMove
import java.io.File
import java.io.IOException

/**
 * Updates for release builds (#335): the signed APKs release.yml publishes to this public
 * repository's Releases, each with its `.sha256sum` next to it ([ReleaseChoice.CHECKSUM]).
 *
 * - Asks GitHub without a token or an account (the API allows 60 such requests an hour), at most
 *   once a day when the keyboard hides ([UpdateThrottle]), and whenever About's Check for updates
 *   is tapped. It lists the releases rather than asking for `releases/latest`, which leaves out
 *   pre-releases and can be the model engine's `native-llm-N` release.
 * - [ReleaseChoice] picks the newest newer version; pre-releases only for a pre-release build or
 *   with Beta versions on. A new one is announced once by a notification ([UpdateNotice]), and
 *   shown on About.
 * - Download and install (one tap on About) downloads the APK and its checksum, installs it only
 *   when they match ([ApkChecksum]), through the same PackageInstaller path as Debug mode's
 *   updates ([ApkInstaller]). Same signing key, so it installs over the old version and keeps
 *   everything.
 * - Off in builds made with RELEASE_UPDATES false: every development build (they update through
 *   Debug mode, DebugSync), and a Play build (#180), where Play forbids updating oneself.
 * - Out of the way when Obtainium installed the keyboard ([route], #457): it updates from the same
 *   releases itself.
 *
 * Logged as `update_check` and `update_install`: app health, no typing (and Debug mode only).
 */
object ReleaseUpdates {
    private const val TAG = "ReleaseUpdates"

    /** owner/name of the public repository the releases come from. */
    const val REPO = "TypeGrain-SW/SmartAIKeyboard"
    private const val API = "https://api.github.com/repos/$REPO"
    /** The newest releases first; a page holds far more than the versions since an install that is still used. */
    private const val RELEASES = "$API/releases?per_page=30"
    private const val MAX_APK_BYTES = 512L * 1024 * 1024
    private const val MAX_CHECKSUM_BYTES = 4 * 1024
    private const val APK_FILE = "release-update.apk"

    /**
     * Whether this build updates itself from the releases: BuildConfig.RELEASE_UPDATES, and never the
     * bridge (#456), the old id's last release, which moves to the new app instead.
     */
    val enabled: Boolean get() = enabledForTests ?: (BuildConfig.RELEASE_UPDATES && !AppMove.isBridge)

    /** In place of the build's flag, for tests only (the screenshots show About as a release build has it). */
    @VisibleForTesting
    @Volatile
    var enabledForTests: Boolean? = null

    /**
     * Who updates this install ([UpdateRoute], #457): this updater, or Obtainium when it installed the
     * keyboard, which then gets no check, no notification and no Download and install from here.
     */
    fun route(context: Context): UpdateRoute = UpdateRoute.of(enabled, InstallSource.read(context))

    /** In place of this build's version, for tests only: test builds are 0.1.0-dev, a pre-release. */
    @VisibleForTesting
    @Volatile
    var installedForTests: Version? = null

    /** In place of GitHub's answer to the releases list (its code and body), for tests only: no network. */
    @VisibleForTesting
    @Volatile
    var releasesForTests: (() -> Pair<Int, String>)? = null

    /** This build's version, from its version name (release.yml: the tag without its "v"). */
    fun installedVersion(): Version? = installedForTests ?: Version.parse(BuildConfig.VERSION_NAME)

    /**
     * Called when the keyboard hides: asks GitHub when a day has passed since the last check. Through
     * [UpdateWork], so an About page on the screen shows it and its result. Never for an install by
     * Obtainium, which checks for itself (#457).
     */
    fun onKeyboardHidden(context: Context) {
        if (!enabled) return
        val app = context.applicationContext
        if (route(app) != UpdateRoute.SELF) return standDown(app)
        if (!UpdateThrottle.due(System.currentTimeMillis(), UpdatePrefs(app).lastCheckAt)) return
        UpdateWork.start(UpdateWork.Kind.CHECK) { check(app, manual = false) }
    }

    /**
     * Obtainium took over an install this updater served before (#457): what an earlier check left
     * goes, as when Beta versions is turned off ([setBetas]): the kept offer, its "found" line, the tag
     * it was announced for, and its notification. Nothing to do, and no call to Android, when no offer
     * is kept.
     */
    private fun standDown(context: Context) {
        val prefs = UpdatePrefs(context)
        val kept = prefs.offer ?: return
        prefs.offer = null
        if (prefs.status?.let { it.kind == UpdateStatus.Kind.FOUND && it.detail == kept.version.toString() } == true) prefs.status = null
        prefs.notifiedTag = ""
        UpdateNotice.cancel(context)
    }

    /** About's Check for updates: asks at once. False when a check or download already runs, or Obtainium updates this install. */
    fun checkNow(context: Context): Boolean {
        val app = context.applicationContext
        if (route(app) != UpdateRoute.SELF) return false
        return UpdateWork.start(UpdateWork.Kind.CHECK) { check(app, manual = true) }
    }

    /**
     * About's Download and install, until the APK went to Android or failed. False when something
     * already runs, or Obtainium updates this install.
     */
    fun installNow(context: Context): Boolean {
        val app = context.applicationContext
        if (route(app) != UpdateRoute.SELF) return false
        return UpdateWork.start(UpdateWork.Kind.DOWNLOAD) { install(app) }
    }

    /**
     * The version found by an earlier check while it still stands ([ReleaseChoice.stillOffered]): newer
     * than this build, and a pre-release only while pre-releases are offered. Else null.
     */
    fun pendingOffer(context: Context): UpdateOffer? {
        val prefs = UpdatePrefs(context)
        val installed = installedVersion() ?: return null
        return ReleaseChoice.stillOffered(prefs.offer, installed, prefs.betas)
    }

    /**
     * The Beta versions switch. Turned off, a kept pre-release offer is dropped at once, with its
     * "found" line and its notification: a check that would replace it may fail (offline).
     */
    fun setBetas(context: Context, on: Boolean) {
        val prefs = UpdatePrefs(context)
        prefs.betas = on
        val kept = prefs.offer ?: return
        if (pendingOffer(context) != null) return
        prefs.offer = null
        if (prefs.status?.let { it.kind == UpdateStatus.Kind.FOUND && it.detail == kept.version.toString() } == true) prefs.status = null
        UpdateNotice.cancel(context)
    }

    /**
     * What the last check, download or install came to. An install that went through restarted the
     * app as the new version, which is then up to date.
     */
    fun status(context: Context): UpdateStatus? {
        val status = UpdatePrefs(context).status ?: return null
        val installed = installedVersion() ?: return status
        val installing = Version.parse(status.detail).takeIf { status.kind == UpdateStatus.Kind.INSTALLING }
        return if (installing != null && installing <= installed) status.copy(kind = UpdateStatus.Kind.UP_TO_DATE, detail = installed.toString())
        else status
    }

    /** Android's installer refused the APK (InstallResultReceiver). */
    internal fun installFailed(context: Context, message: String) {
        UpdatePrefs(context).status = UpdateStatus(UpdateStatus.Kind.INSTALL_FAILED, System.currentTimeMillis(), message)
        logInstall(context, "failed")
        // The download's work has ended by now: an About page on the screen hears it this way.
        UpdateWork.changed()
    }

    private fun check(context: Context, manual: Boolean) {
        val prefs = UpdatePrefs(context)
        val now = System.currentTimeMillis()
        prefs.lastCheckAt = now
        val installed = installedVersion() ?: run {
            prefs.status = UpdateStatus(UpdateStatus.Kind.CHECK_FAILED, now, "version ${BuildConfig.VERSION_NAME} is not a release version")
            logCheck(context, "error")
            return
        }
        try {
            val (code, text) = releasesForTests?.invoke() ?: GithubHttp(token = null).request("GET", RELEASES)
            if (code != 200) {
                prefs.status = UpdateStatus(UpdateStatus.Kind.CHECK_FAILED, now, "GitHub answered $code")
                logCheck(context, "error", "code" to code, "manual" to manual)
                return
            }
            val offer = ReleaseChoice.choose(ReleaseFeed.parse(text), installed, prefs.betas)
            prefs.offer = offer
            prefs.status = if (offer == null) UpdateStatus(UpdateStatus.Kind.UP_TO_DATE, now, installed.toString())
            else UpdateStatus(UpdateStatus.Kind.FOUND, now, offer.version.toString())
            // Nothing newer (installed meanwhile, or a beta no longer wanted): an old notification goes.
            if (offer == null) UpdateNotice.cancel(context)
            if (offer != null && prefs.notifiedTag != offer.tag) {
                // Announced once; a check from About shows it on the page instead.
                if (!manual) UpdateNotice.show(context, offer)
                prefs.notifiedTag = offer.tag
            }
            logCheck(context, if (offer == null) "up_to_date" else "found", "version" to offer?.version?.toString(), "manual" to manual)
        } catch (e: IOException) {
            Log.w(TAG, "check failed", e)
            prefs.status = UpdateStatus(UpdateStatus.Kind.CHECK_FAILED, now, e.message.orEmpty())
            logCheck(context, "error", "manual" to manual)
        } catch (e: org.json.JSONException) {
            prefs.status = UpdateStatus(UpdateStatus.Kind.CHECK_FAILED, now, e.message.orEmpty())
            logCheck(context, "error", "manual" to manual)
        }
    }

    private fun install(context: Context) {
        val prefs = UpdatePrefs(context)
        val offer = pendingOffer(context) ?: return
        val apk = File(context.cacheDir, APK_FILE)
        val http = GithubHttp(token = null)
        try {
            http.download("$API/releases/assets/${offer.apk.id}", apk, MAX_APK_BYTES)
            val sums = http.downloadText("$API/releases/assets/${offer.checksum.id}", MAX_CHECKSUM_BYTES)
            val verdict = ApkChecksum.verify(apk, sums, offer.apk.name)
            if (verdict != ApkChecksum.Verdict.OK) {
                apk.delete()
                prefs.status = UpdateStatus(UpdateStatus.Kind.MISMATCH, System.currentTimeMillis(), offer.version.toString())
                logInstall(context, verdict.name.lowercase(), "version" to offer.version.toString())
                return
            }
            prefs.status = UpdateStatus(UpdateStatus.Kind.INSTALLING, System.currentTimeMillis(), offer.version.toString())
            logInstall(context, "started", "version" to offer.version.toString())
            ApkInstaller.install(context, apk, ApkInstaller.Channel.RELEASE)
        } catch (e: IOException) {
            Log.w(TAG, "download failed", e)
            apk.delete()
            prefs.status = UpdateStatus(UpdateStatus.Kind.DOWNLOAD_FAILED, System.currentTimeMillis(), e.message.orEmpty())
            logInstall(context, "error", "version" to offer.version.toString())
        } catch (e: SecurityException) {
            prefs.status = UpdateStatus(UpdateStatus.Kind.INSTALL_FAILED, System.currentTimeMillis(), e.message.orEmpty())
            logInstall(context, "failed", "version" to offer.version.toString())
        }
    }

    /** An `update_check` event: what a check found ("up_to_date", "found", "error"). */
    private fun logCheck(context: Context, result: String, vararg fields: Pair<String, Any?>) {
        DebugLog.ensureInit(context)
        DebugLog.event("update_check", "result" to result, *fields)
    }

    /** An `update_install` event: "started", "mismatch", "no_hash", "error" or "failed". */
    private fun logInstall(context: Context, result: String, vararg fields: Pair<String, Any?>) {
        DebugLog.ensureInit(context)
        DebugLog.event("update_install", "result" to result, *fields)
    }
}