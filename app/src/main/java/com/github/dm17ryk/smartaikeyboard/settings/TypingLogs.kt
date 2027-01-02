package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.view.View
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/** A consent text, what is built from the logs (#1179), then who sees them and for how long (#336): the same words everywhere. */
internal fun Activity.withLogAccess(text: Int): String =
    getString(text) + "\n\n" + getString(R.string.logs_model) + "\n\n" + getString(R.string.logs_access)

/**
 * "Typing logs" (#336), only in a build with a crash relay: "Anonymous typing stats" (no words) and,
 * on top of it, "Also send corrected words" (common dictionary words of corrections only). Both off
 * by default; each asks first, with what it sends and who sees it, and the words are suggested once
 * the stats are on. Turning either off deletes the logs not sent yet. Words turned on under an older
 * consent are asked for again once, when the page shows ([askWordsAgain], #437). Debug mode sends the full log
 * instead, with its own consent (not in the Play build, #180: there the note about it never shows).
 */
internal fun SettingsHost.typingLogsSettings(age: AgeCheckUi): View = activity.typingLogsSettings(age, debugModeLink())

private fun Activity.typingLogsSettings(age: AgeCheckUi, debugMode: PageLink?): View = column {
    val ctx = this@typingLogsSettings
    addView(section(getString(R.string.logs_section)))
    addView(note(getString(R.string.logs_intro)))
    if (DebugPrefs(ctx).enabled) {
        addView(note(getString(R.string.logs_debug_on)))
        debugMode?.let(::addLink)
    }
    val installId = note("")
    fun showInstallId() {
        val id = InstallId.of(ctx).current()
        installId.text = if (RelayLogs.statsOn(ctx) && id != null) getString(R.string.logs_install_id, id) else ""
        installId.visibility = if (installId.text.isEmpty()) View.GONE else View.VISIBLE
    }
    lateinit var words: MaterialSwitch
    lateinit var stats: MaterialSwitch
    var quiet = false // set while the code moves a switch, so that move is not a new request
    fun showSwitches() {
        quiet = true
        stats.isChecked = RelayLogs.statsOn(ctx)
        words.isChecked = RelayLogs.wordsOn(ctx)
        // Off until the age check allows them (#451); one already on can still be turned off.
        val allowed = AgeGate.allowsOptIn(ctx)
        stats.isEnabled = stats.isChecked || allowed
        words.isEnabled = stats.isChecked && (words.isChecked || allowed)
        quiet = false
        showInstallId()
    }
    fun askWords(suggested: Boolean) = askWordsConsent(suggested) { showSwitches() }
    stats = switch(getString(R.string.logs_stats_switch), false) { on ->
        if (quiet) return@switch
        if (!on) {
            RelayLogs.setStats(ctx, false)
            showSwitches()
            return@switch
        }
        if (!AgeGate.allowsOptIn(ctx)) {
            showSwitches()
            return@switch
        }
        askStatsConsent(
            agreed = {
                // Turned on here, the first-run offer of the logs is answered (#455): never offered later.
                FirstRunHelp.logsOffer(ctx).noteStatsOn()
                showSwitches()
                askWords(suggested = true)
            },
            declined = { showSwitches() },
        )
    }
    words = switch(getString(R.string.logs_words_switch), false) { on ->
        if (quiet) return@switch
        if (on) {
            if (AgeGate.allowsOptIn(ctx)) askWords(suggested = false) else showSwitches()
        } else {
            RelayLogs.setWords(ctx, false)
            showSwitches()
        }
    }
    addView(stats)
    addView(note(getString(R.string.logs_stats_note)))
    addView(words)
    addView(note(getString(R.string.logs_words_note)))
    addView(installId)
    addView(note(getString(R.string.logs_model)))
    addView(note(getString(R.string.logs_access)))
    age.onChange(::showSwitches)
    showSwitches()
    // An install that turned the words on before their consent named every case (#437) is asked once,
    // when the page shows; only Keep it on keeps them, anything else turns the switch off. Right after a
    // move the move's own round asks it, after the full log's (#474); the switches follow its answer.
    // An install with a switch on from before the age check (#451) is asked its age first, once:
    // "younger" turns the switches off, so the words are then not asked again.
    post {
        val afterMove = {
            showSwitches()
            askAgeIfPending(age::refresh)
            Unit
        }
        if (!Distribution.moveAsksConsents(ctx, after = afterMove)) {
            val asked = askAgeIfPending { age.refresh(); askLogsAgainIfPending(::showSwitches) }
            if (!asked) askLogsAgainIfPending(::showSwitches)
        }
    }
}

/**
 * "Anonymous typing stats"' consent (#336), the same wherever it is asked: Settings' switch (the
 * first start's wizard says it on its own page, #1180). Turn on turns the stats on ([RelayLogs.setStats]), then runs [agreed]; Cancel,
 * or the dialog closed, turns nothing on and runs [declined].
 */
internal fun Activity.askStatsConsent(agreed: () -> Unit, declined: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.logs_stats_consent_title)
        .setMessage(withLogAccess(R.string.logs_stats_consent_text))
        .setPositiveButton(R.string.logs_turn_on) { _, _ ->
            RelayLogs.setStats(this, true)
            agreed()
        }
        .setNegativeButton(R.string.common_cancel) { _, _ -> declined() }
        .setOnCancelListener { declined() }
        .show()
}

/**
 * "Also send corrected words"' consent (#336, #437), the same wherever it is asked. [suggested]: offered
 * right after the stats were turned on (Send them too, No thanks); otherwise asked for (Turn on, Cancel).
 * Agreeing turns the words on with this consent's version ([RelayLogs.setWords]); [done] runs after any answer.
 */
internal fun Activity.askWordsConsent(suggested: Boolean, done: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.logs_words_consent_title)
        .setMessage(withLogAccess(R.string.logs_words_consent_text))
        .setPositiveButton(if (suggested) R.string.logs_words_yes else R.string.logs_turn_on) { _, _ -> RelayLogs.setWords(this, true); done() }
        .setNegativeButton(if (suggested) R.string.logs_words_no else R.string.common_cancel) { _, _ -> done() }
        .setOnCancelListener { done() }
        .show()
}

/**
 * Asks the words' consent again ([askWordsAgain]) when it is waiting ([RelayLogs.needsWordsConsent]) and
 * this screen is still there; true when the dialog was shown, false when nothing is asked and [done]
 * does not run. Used by the Typing logs page and, once after a move to the new app id (#474).
 */
internal fun Activity.askWordsAgainIfPending(done: () -> Unit): Boolean {
    if (isFinishing || isDestroyed || !RelayLogs.needsWordsConsent(this)) return false
    askWordsAgain(done)
    return true
}

/**
 * Asks the stats' consent again ([askStatsAgain]) when it is waiting ([RelayLogs.needsStatsConsent]),
 * then the words' when that one is ([askWordsAgainIfPending]). Returns whether it showed a dialog;
 * [done] runs after the last answer.
 */
internal fun Activity.askLogsAgainIfPending(done: () -> Unit): Boolean {
    if (isFinishing || isDestroyed) return false
    if (!RelayLogs.needsStatsConsent(this)) return askWordsAgainIfPending(done)
    askStatsAgain { if (!askWordsAgainIfPending(done)) done() }
    return true
}

/**
 * The stats' consent asked again (#890): why it is asked, then what [askStatsConsent] says. "Keep it
 * on" stores this version; "Turn it off", Back or a tap outside turns the stats off, the corrected
 * words with them, and deletes their logs not sent yet.
 */
private fun Activity.askStatsAgain(done: () -> Unit) {
    val decline = { RelayLogs.setStats(this, false); done() }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.logs_stats_reask_title)
        .setMessage(getString(R.string.logs_stats_reask_intro) + "\n\n" + withLogAccess(R.string.logs_stats_consent_text))
        .setPositiveButton(R.string.logs_words_keep) { _, _ -> RelayLogs.setStats(this, true); done() }
        .setNegativeButton(R.string.logs_words_turn_off) { _, _ -> decline() }
        .setOnCancelListener { decline() }
        .show()
}

/**
 * The words' consent asked again (#437), with what changed first. Keep it on stores the new version, so
 * the words go again, those waiting since too; Turn it off, or the dialog closed, turns the switch off
 * and deletes its logs not sent yet. [done] runs after either.
 */
internal fun Activity.askWordsAgain(done: () -> Unit) {
    val decline = { RelayLogs.setWords(this, false); done() }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.logs_words_reask_title)
        .setMessage(getString(R.string.logs_words_reask_intro) + "\n\n" + withLogAccess(R.string.logs_words_consent_text))
        .setPositiveButton(R.string.logs_words_keep) { _, _ -> RelayLogs.setWords(this, true); done() }
        .setNegativeButton(R.string.logs_words_turn_off) { _, _ -> decline() }
        .setOnCancelListener { decline() }
        .show()
}
