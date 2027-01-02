package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.LogSendRefusal
import com.github.dm17ryk.smartaikeyboard.debug.LogShare
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

// Share logs (#231): the zip of the debug logs and kept crash reports, through the share sheet.

private const val TAG = "LogSharing"

/** Zips are made one at a time, off the main thread (it waits for the log's writer). */
private val shareWork = Executors.newSingleThreadExecutor { r -> Thread(r, "log-share").apply { isDaemon = true } }

/**
 * Makes the log zip and opens the share sheet with it, [subject] and [text]. [done] gets a short
 * status for the page ("Nothing to share yet", an error), or null once the share sheet opened.
 * Sharing deletes nothing.
 */
internal fun Activity.shareLogs(subject: String, text: String, done: (String?) -> Unit) {
    val app = applicationContext
    shareWork.execute {
        val result = try {
            LogShare.build(app)
        } catch (e: IOException) {
            Log.w(TAG, "log zip not made", e)
            runOnUiThread { done(getString(R.string.logs_share_zip_error, e.message)) }
            return@execute
        }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            when {
                // Turned off while the zip was made: it is deleted, never offered.
                !DebugPrefs(app).enabled -> {
                    LogShare.clear(app)
                    done(getString(R.string.logs_share_debug_off))
                }
                result == null || !result.isFile -> done(getString(R.string.logs_share_nothing))
                else -> done(openShareSheet(result, subject, text))
            }
        }
    }
}

/**
 * Send logs now (#368): the finished logs go through the crash relay at once, on any network
 * ([RelayLogs.uploadNow]). Without Debug mode's consent of this version it is asked for first, right here (#1304):
 * nothing is sent before the answer, nor after Not now. [line] says "Sending…", then the run's result, or why
 * nothing goes, with links to where it is allowed. The Debug page's button and the one under the home page's try
 * field (#85) are the same.
 */
internal fun SettingsHost.sendLogsNow(line: LinkLine) {
    val ctx = activity
    fun refused(refusal: LogSendRefusal) = line.show(ctx.getString(refusal.text), refusalLinks(refusal))
    fun send(agreed: Boolean) {
        line.show(ctx.getString(R.string.logs_send_sending))
        RelayLogs.uploadNow(ctx, agreed) { answer ->
            ctx.runOnUiThread { answer.refusal?.let(::refused) ?: line.show(answer.text) }
        }
    }
    // Not now, but the consent came from elsewhere meanwhile: nothing goes at this tap, and the line does not deny it.
    fun notNow() = if (RelayLogs.needsFullConsent(ctx)) refused(LogSendRefusal.NO_CONSENT) else line.show(ctx.getString(R.string.logs_send_agreed))
    val asked = Distribution.askLogConsent(ctx, line, agreed = { send(agreed = true) }, notNow = ::notNow)
    if (!asked) send(agreed = false)
}

/** Where [refusal] can be changed; the Debug page only in a build that has it. */
internal fun SettingsHost.refusalLinks(refusal: LogSendRefusal): List<PageLink> {
    val stats = linkTo(SettingsPage.HELP, R.string.logs_stats_switch)
    return when (refusal) {
        LogSendRefusal.NO_RELAY -> emptyList() // nothing the user can allow
        LogSendRefusal.OFF -> listOfNotNull(debugModeLink(), stats)
        LogSendRefusal.NO_CONSENT -> listOfNotNull(debugModeLink())
        LogSendRefusal.NO_STATS_CONSENT -> listOf(stats)
    }
}

/** To the Debug mode switch; the Debug page asks for a missing consent as it opens. Null in the Play build. */
internal fun SettingsHost.debugModeLink(): PageLink? = Distribution.debugModeSwitch?.let { linkTo(SettingsPage.DEBUG, it) }

/**
 * The short text that goes with a shared zip: [heading], the build, the phone and the install id
 * (the folder its uploads go to), so the engine-debugging script can tell one tester's logs from
 * another's (#336: the developer does not read the logs). Never typed text.
 */
internal fun Activity.logsText(heading: String): String {
    val id = InstallId.of(this).current() ?: "none"
    return "$heading\nBuild: ${CrashCatcher.version(this)}\nPhone: ${CrashCatcher.device()}\nInstall id: $id"
}

/** ACTION_SEND with the zip, readable only by the app picked; null when the sheet opened, else why not. */
private fun Activity.openShareSheet(zip: File, subject: String, text: String): String? {
    val uri = FileProvider.getUriForFile(this, packageName + LogShare.AUTHORITY_SUFFIX, zip)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/zip"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
        // The chooser passes the clip and the grant on to the app picked.
        clipData = ClipData.newRawUri(zip.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        startActivity(Intent.createChooser(send, getString(R.string.logs_share_chooser)))
        null
    } catch (e: ActivityNotFoundException) {
        getString(R.string.logs_share_no_app)
    }
}
