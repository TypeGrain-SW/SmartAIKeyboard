package com.github.dm17ryk.smartaikeyboard.debug

import android.content.Context
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.update.ApkInstaller
import com.github.dm17ryk.smartaikeyboard.update.GithubHttp
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Installs newer development builds, in development builds only. Debug mode on is the dev channel on
 * (#338): the crash relay's GET /v1/dev/latest names the newest build, which is downloaded from the
 * relay with no token, checked against its size and SHA-256, and installed ([DevCheck]). Only when the
 * relay has no dev build, or the channel is off, a saved GitHub token reads the private debug
 * repository's release tagged `dev-<versionCode>` instead (#307). The requests ([GithubHttp]), the
 * checksum ([com.github.dm17ryk.smartaikeyboard.update.ApkChecksum]) and the install ([ApkInstaller])
 * are shared with the release updates (#335).
 */
object DebugSync {
    private const val TAG = "DebugSync"
    private const val API = DebugRepo.API
    private const val CHECK_EVERY_MS = 15 * 60 * 1000L
    private const val APK_FILE = "update.apk"

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "debug-sync") }

    /** Why the relay's dev channel is off on this phone, or null when it is on. */
    private fun offReason(prefs: DebugPrefs): String? =
        DevChannel.offReason(debugMode = prefs.enabled, devBuild = BuildConfig.DEBUG, relay = CrashRelay.available)

    /** Called when the keyboard hides: looks for an update, at most every few minutes, with the channel on or a token saved. */
    fun onKeyboardHidden(context: Context) {
        val app = context.applicationContext
        val prefs = DebugPrefs(app)
        if (offReason(prefs) != null && !prefs.hasToken) return
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheckAt > CHECK_EVERY_MS) {
            prefs.lastUpdateCheckAt = now
            worker.execute { checkUpdate(app) }
        }
    }

    fun checkUpdateNow(context: Context, done: (String) -> Unit) {
        val app = context.applicationContext
        worker.execute { done(checkUpdate(app)) }
    }

    /** Why there is no token to use: none saved, or a saved one that cannot be decrypted. */
    private fun noToken(prefs: DebugPrefs) =
        if (prefs.hasToken) "The saved token cannot be read; type it again in Settings" else "No GitHub token"

    /** The relay's newest dev build first; the token path when the relay has none (#338). */
    private fun checkUpdate(context: Context): String {
        val prefs = DebugPrefs(context)
        val http = GithubHttp(token = null)
        val check = DevCheck(
            fetch = { url -> http.request("GET", url) },
            download = { url, to, maxBytes -> http.download(url, to, maxBytes) },
            install = { apk -> ApkInstaller.install(context, apk, ApkInstaller.Channel.DEV) },
            githubCheck = { githubCheck(context, prefs) },
        )
        return try {
            val status = check.run(
                // This app's id's own newest build (#456): never another id's, which could not install.
                latestUrl = DevChannel.latestUrl(CrashRelay.url, context.packageName, BuildConfig.OLD_APP_ID),
                offReason = offReason(prefs),
                installed = installedCode(context),
                hasToken = prefs.hasToken,
                apk = File(context.cacheDir, APK_FILE),
                packageName = context.packageName,
            )
            report(prefs, status)
        } catch (e: IOException) {
            Log.w(TAG, "update check failed", e)
            report(prefs, "Update check failed: ${e.message}")
        } catch (e: SecurityException) {
            report(prefs, "Update not installed: ${e.message}")
        }
    }

    private fun installedCode(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    /** The token path (#307): installs the newest `dev-N` release of the debug repository when N is above the installed version. */
    private fun githubCheck(context: Context, prefs: DebugPrefs): String {
        val token = prefs.token.ifEmpty { return noToken(prefs) }
        return try {
            val http = GithubHttp(token)
            val (code, text) = http.request("GET", "$API/releases/latest")
            if (code != 200) return "Update check: GitHub answered $code"
            val release = JSONObject(text)
            val latest = release.optString("tag_name").removePrefix("dev-").toLongOrNull()
                ?: return "Update check: no dev build published"
            val installed = installedCode(context)
            if (latest <= installed) return "Up to date (build $installed)"
            val assets = release.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }
                ?: return "Build $latest has no APK"
            val file = File(context.cacheDir, APK_FILE)
            // Release assets redirect to storage, which gets the request without the token (GithubRedirect.sendsToken).
            http.download("$API/releases/assets/${apk.getLong("id")}", file)
            ApkInstaller.install(context, file, ApkInstaller.Channel.DEV)
            "Installing build $latest"
        } catch (e: IOException) {
            Log.w(TAG, "update check failed", e)
            "Update check failed: ${e.message}"
        } catch (e: org.json.JSONException) {
            "Update check failed: ${e.message}"
        }
    }

    private fun report(prefs: DebugPrefs, status: String): String {
        val stamp = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        prefs.status = "$stamp $status"
        Log.i(TAG, status)
        return status
    }
}
