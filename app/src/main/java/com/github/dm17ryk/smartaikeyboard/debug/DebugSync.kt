package com.github.dm17ryk.smartaikeyboard.debug

import android.content.Context
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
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
 * Talks to the private debug repository on GitHub over the internet, in development builds only:
 * installs a newer development build when one is published as a release tagged `dev-<versionCode>`.
 * The token only reads the repository; debug logs no longer go there, they go through the crash relay
 * ([RelayLogs], #336). The requests ([GithubHttp]) and the install ([ApkInstaller]) are shared with the
 * release updates (#335).
 */
object DebugSync {
    private const val TAG = "DebugSync"
    private const val API = DebugRepo.API
    private const val CHECK_EVERY_MS = 15 * 60 * 1000L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "debug-sync") }

    /** Called when the keyboard hides: looks for an update, at most every few minutes, with a token saved. */
    fun onKeyboardHidden(context: Context) {
        val app = context.applicationContext
        val prefs = DebugPrefs(app)
        if (!prefs.hasToken) return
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

    /** Installs the newest `dev-N` release when N is above the installed version. */
    private fun checkUpdate(context: Context): String {
        val prefs = DebugPrefs(context)
        val token = prefs.token.ifEmpty { return report(prefs, noToken(prefs)) }
        return try {
            val http = GithubHttp(token)
            val (code, text) = http.request("GET", "$API/releases/latest")
            if (code != 200) return report(prefs, "Update check: GitHub answered $code")
            val release = JSONObject(text)
            val latest = release.optString("tag_name").removePrefix("dev-").toLongOrNull()
                ?: return report(prefs, "Update check: no dev build published")
            val installed = PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
            if (latest <= installed) return report(prefs, "Up to date (build $installed)")
            val assets = release.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }
                ?: return report(prefs, "Build $latest has no APK")
            val file = File(context.cacheDir, "update.apk")
            // Release assets redirect to storage, which gets the request without the token (GithubRedirect.sendsToken).
            http.download("$API/releases/assets/${apk.getLong("id")}", file)
            ApkInstaller.install(context, file, ApkInstaller.Channel.DEV)
            report(prefs, "Installing build $latest")
        } catch (e: IOException) {
            Log.w(TAG, "update check failed", e)
            report(prefs, "Update check failed: ${e.message}")
        } catch (e: org.json.JSONException) {
            report(prefs, "Update check failed: ${e.message}")
        }
    }

    private fun report(prefs: DebugPrefs, status: String): String {
        val stamp = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        prefs.status = "$stamp $status"
        Log.i(TAG, status)
        return status
    }
}
