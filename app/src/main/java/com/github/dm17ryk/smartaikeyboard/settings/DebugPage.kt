package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.text.InputType
import android.util.TypedValue
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.DebugSync
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.debug.TokenStore
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.ui.KeyHaptics
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.concurrent.Executors

/**
 * Debug mode: typing logs are recorded on the phone after the user agrees (#231), shared by any app
 * with Share logs, and sent through the crash relay once a day on an unmetered network (#336): the
 * consent to Debug mode covers it. New development builds come from the crash relay while Debug mode
 * is on (#338); a GitHub token, read-only on the private debug repository, installs them from there
 * only when the relay has none.
 */
fun debugPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = DebugPrefs(ctx)
    // The field is never filled with the saved token: its hint shows only the last characters.
    fun tokenHint(saved: String) = if (saved.isEmpty()) "GitHub token" else "Saved ${TokenStore.masked(saved)}; type a new one to replace it"
    val token = EditText(ctx).typedText().apply {
        hint = tokenHint("")
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    // Keystore calls can take a noticeable time, so they run off the main thread, one at a time.
    tokenWork.execute {
        val saved = prefs.token
        // Saved but unreadable (damaged, or a passing Keystore error): say so instead of looking empty.
        val hint = if (saved.isEmpty() && prefs.hasToken) "The saved token cannot be read; type it again" else tokenHint(saved)
        ctx.runOnUiThread { token.hint = hint }
    }
    // The token's and Check for update's results, under Check for update.
    val status = statusLine(ctx, prefs.status)
    fun show(msg: String) = ctx.runOnUiThread { status.text = msg }
    // The logs' own line, right under Send logs now (#368): what it sent, and what the log buttons above it
    // did. Hidden until there is something to say.
    val logStatus = statusLine(ctx, prefs.logStatus).apply { isVisible = text.isNotEmpty() }
    fun showLog(msg: String) = ctx.runOnUiThread {
        logStatus.text = msg
        logStatus.isVisible = true
    }
    val installId = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextIsSelectable(true)
    }
    fun showInstallId() {
        val id = InstallId.of(ctx).current()
        installId.text = if (id == null) "Install id: none yet (made when logs are first turned on)" else "Install id: $id"
    }
    showInstallId()
    // What Debug mode records, what never, where it goes and who reads it, and how to stop (#307).
    val texts = TokenGuide()
    val root = ctx.column {
        addView(ctx.section("Debug"))
        addView(ctx.subheading("What it records"))
        addView(ctx.note(texts.records))
        addView(ctx.note(texts.never))
        addView(ctx.subheading("Where it goes"))
        addView(ctx.note(texts.where))
        addView(ctx.note(ctx.getString(R.string.logs_access)))
        if (!RelayLogs.available) addView(ctx.note("This build has no crash relay: its logs leave only with Share logs."))
        addView(ctx.subheading("How to stop"))
        addView(ctx.note(texts.stop))
        addView(debugSwitch(ctx, prefs) { on ->
            showInstallId()
            showLog(if (on) "Debug mode on: recording on this phone" else "Debug mode off: the logs on this phone were deleted")
        })
        addView(installId)
        addView(ctx.note("A new id starts a new folder of logs on the relay."))
        addView(ctx.row(
            ctx.button("Share logs") {
                if (!prefs.enabled) {
                    showLog("Turn on Debug mode first")
                } else {
                    showLog("Making the zip…")
                    ctx.shareLogs("Typegrain debug logs", ctx.logsText("Typegrain debug logs")) { problem ->
                        showLog(problem ?: "Shared logs stay on the phone until they are uploaded or Debug mode is turned off")
                    }
                }
            },
            ctx.button("New install id") {
                val renewed = InstallId.of(ctx).renew()
                showInstallId()
                showLog(if (renewed == null) "There is no install id yet: it is made when logs are turned on" else "New install id saved")
            },
        ))
        addView(ctx.button("Send logs now") {
            showLog(ctx.getString(R.string.logs_send_sending))
            RelayLogs.uploadNow(ctx) { showLog(it) }
        })
        addView(logStatus)
        addView(ctx.section("Dev builds"))
        addView(ctx.note(texts.devBuilds))
        addView(ctx.section("GitHub token"))
        addView(ctx.note(texts.tokenIntro))
        val guide = SettingsPage.TOKEN_GUIDE
        addView(ctx.navRow(guide.glyph, "How to get a token", guide.description) { host.open(guide) }, navRowParams(ctx))
        addView(token, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.row(
            ctx.button("Save token") {
                val typed = token.text.toString().trim()
                if (typed.isEmpty()) {
                    show("Type a token first")
                } else {
                    token.text.clear()
                    tokenWork.execute {
                        val saved = prefs.saveToken(typed)
                        ctx.runOnUiThread {
                            if (saved) token.hint = tokenHint(typed) else token.setText(typed)
                            status.text = if (saved) "Token saved" else "Could not save the token on this phone"
                        }
                    }
                }
            },
            ctx.button("Delete token") {
                token.text.clear()
                tokenWork.execute {
                    val deleted = prefs.saveToken("")
                    ctx.runOnUiThread {
                        if (deleted) token.hint = tokenHint("")
                        status.text = if (deleted) "Token deleted" else "Could not delete the token"
                    }
                }
            },
        ))
        addView(ctx.button("Check for update") { show("Checking…"); DebugSync.checkUpdateNow(ctx) { show(it) } })
        addView(status)

        // Debug builds only (#171): try the crash report end to end.
        if (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            addView(ctx.section("Crash test"))
            addView(ctx.note("Closes the app with an error. The next time Settings opens, it offers to report it."))
            addView(ctx.button("Test crash") { CrashCatcher.testCrash() })
        }

        addView(ctx.section("Vibration test"))
        addView(ctx.note("Each button plays one way to vibrate at full strength. Tell the developer by number which ones you feel and which feels like a good key press."))
        val haptics = KeyHaptics(ctx)
        addView(ctx.note(haptics.describe()))
        KeyHaptics.Sample.entries.chunked(2).forEach { samples ->
            addView(ctx.row(*samples.map { sample ->
                // The status line is on screen whenever a button can be tapped, so it plays the effect.
                ctx.button(sample.label) {
                    show(haptics.test(status, sample)?.let { "${sample.label}: $it" } ?: "Played: ${sample.label}")
                }
            }.toTypedArray()))
        }
    }
    // An install that had Debug mode on before it sent logs through the relay (#336) is asked for that
    // consent each time the page opens, until it agrees; until then its full log stays on the phone.
    fun askFullConsent() {
        if (ctx.isFinishing || ctx.isDestroyed || !RelayLogs.needsFullConsent(ctx)) return
        ctx.confirmFullConsent {
            RelayLogs.acceptFullConsent(ctx)
            showLog("Debug mode's logs are sent from now on; those recorded before stay on this phone")
        }
    }
    // Asked once the page shows, and again when the app comes back to it.
    root.post(::askFullConsent)
    return PageContent(root, onStart = ::askFullConsent)
}

/**
 * The Debug mode switch (#231). Turning it on asks for consent first and makes the install id;
 * turning it off asks first and deletes the logs waiting on the phone. The switch moves only once
 * the dialog is answered: Cancel, or closing the dialog, leaves it as it was. [changed] runs after.
 */
private fun debugSwitch(ctx: Activity, prefs: DebugPrefs, changed: (Boolean) -> Unit): MaterialSwitch {
    var quiet = false // set while the code moves the switch, so that move is not a new request
    lateinit var switch: MaterialSwitch
    fun moveTo(on: Boolean) {
        quiet = true
        switch.isChecked = on
        quiet = false
    }
    switch = ctx.switch("Debug mode", prefs.enabled) { on ->
        if (quiet) return@switch
        moveTo(!on)
        val apply = {
            if (on) {
                InstallId.of(ctx).getOrCreate()
                // The dialog just agreed to was the relay consent (#336); before the switch, so the
                // first events go to a file made after it.
                RelayLogs.acceptFullConsent(ctx)
            }
            DebugLog.setEnabled(ctx, on)
            moveTo(on)
            changed(on)
        }
        if (on) ctx.confirmDebugOn(apply) else ctx.confirmDebugOff(apply)
    }
    return switch
}

/** A small line under a button saying what it did, starting with [text] (the last result kept). */
private fun statusLine(ctx: Activity, text: String) = TextView(ctx).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    setPadding(0, ctx.dp(6), 0, 0)
}

/** Reads and saves of the debug token (Keystore work), in order and off the main thread. */
private val tokenWork = Executors.newSingleThreadExecutor { r -> Thread(r, "debug-token").apply { isDaemon = true } }

/**
 * The code license, and ML Kit's terms with the translation disclaimer Google requires in the app (#149).
 * Every data set and library, with its author and license, is on the Open source page (#115).
 */
private const val LICENSES_TEXT =
    "Typegrain's source code is public under the PolyForm Noncommercial License 1.0.0: it is free for " +
        "noncommercial use, such as personal study, research and hobby projects, or by charities, schools and " +
        "public institutions. Commercial use needs a separate license from the author. Earlier versions " +
        "published under the Apache License 2.0 stay under it. The name and logo are not covered by the " +
        "code license. The data and libraries it is built with keep their own licenses: see Open source below.\n\n" +
        "Translation and language detection: Google ML Kit, under the ML Kit Terms of Service (developers.google.com/ml-kit/terms). " +
        "THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, " +
        "EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, " +
        "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.\n\n" +
        "Source code, the full notices and how to ask for a commercial license: github.com/TypeGrain-SW/SmartAIKeyboard\n\n" +
        "License text: polyformproject.org/licenses/noncommercial/1.0.0\n" +
        "Required Notice: Copyright dm17ryk (https://github.com/dm17ryk)"

fun aboutPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    // Release builds update themselves from the published releases (#335); development builds through Debug mode.
    val updates = if (ReleaseUpdates.enabled) UpdatesSection(ctx) else null
    val root = ctx.column {
        addView(ctx.section(ctx.getString(R.string.app_name)))
        addView(buildInfo(host))
        addView(ctx.note("A keyboard that corrects and learns on the phone. English, Russian and Hebrew come first; more languages are on the way."))
        updates?.let { addView(it.view) }

        addView(ctx.section("Licenses"))
        addView(ctx.note(LICENSES_TEXT))

        addView(legalLinks(host))
    }
    return PageContent(root, onStart = { updates?.refresh() })
}
