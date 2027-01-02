package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.graphics.Paint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.CrashInfo
import com.github.dm17ryk.smartaikeyboard.feedback.CrashKind
import com.github.dm17ryk.smartaikeyboard.feedback.CrashPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.CrashReport
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.feedback.RelayMark
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPayload
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.RelayQueue
import com.github.dm17ryk.smartaikeyboard.feedback.SavedCrash
import com.github.dm17ryk.smartaikeyboard.feedback.SendResult
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The card offering to report the newest kept crash (#171); hidden when there is none or crash
 * offers are off. Without a crash relay in the build, nothing is sent from the phone: Report opens
 * GitHub's form already filled in, and the user posts it from their own account. With one (#248),
 * Report sends it through the relay after a one-time consent, and Open on GitHub stays as the other
 * choice. Only Dismiss deletes the crash: after Report the card stays, because the page may not
 * have opened or the user may not post it, and a relay report then shows its issue.
 */
internal fun crashCard(host: SettingsHost): View {
    val ctx = host.activity
    val box = ctx.column().apply { visibility = View.GONE }
    fun render(pending: List<SavedCrash>, mark: RelayMark?) {
        box.removeAllViews()
        box.visibility = if (pending.isEmpty()) View.GONE else View.VISIBLE
        val crash = pending.firstOrNull() ?: return
        box.addView(ctx.crashCardBody(crash, pending.size, mark) { box.refreshCrashCard() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = ctx.dp(8)
            bottomMargin = ctx.dp(8)
        })
    }
    // Engine crashes and freezes are only known from the system's records: they and the kept files
    // are read off the main thread, then the card is drawn. At most one look per card waits in the
    // queue: more requests before it starts are folded into it, so nothing piles up holding the activity.
    val queued = AtomicBoolean(false)
    box.tag = Runnable {
        if (!queued.compareAndSet(false, true)) return@Runnable
        crashWork.execute {
            queued.set(false) // a request from now on needs a new look
            if (ctx.isDestroyed) return@execute
            CrashCatcher.collectExits(ctx)
            val store = CrashCatcher.store(ctx)
            val pending = if (CrashPrefs(ctx).offer) store.pending() else emptyList()
            // What the crash relay made of the newest one (#248): "Reported as #N" instead of Report.
            val mark = if (CrashRelay.available) pending.firstOrNull()?.let { store.relayMark(it.id) } else null
            ctx.runOnUiThread { if (!ctx.isDestroyed) render(pending, mark) }
        }
    }
    box.refreshCrashCard()
    return box
}

/**
 * Looks again for crashes and redraws a [crashCard]: after a report or the setting changed, and
 * each time Settings comes back to the screen (a crash may have happened meanwhile).
 */
internal fun View.refreshCrashCard() = (tag as? Runnable)?.run()

/**
 * The card for [crash], the newest of [count]. In a build with a crash relay (#248), a crash or an
 * engine crash gets Report (through the relay, after a one-time consent) and Open on GitHub; once
 * the relay took it ([mark]), the card says "Reported as #N" instead. Freezes, and every crash in a
 * build without a relay, get GitHub's form only, as before.
 */
private fun Activity.crashCardBody(crash: SavedCrash, count: Int, mark: RelayMark?, changed: () -> Unit): View = column {
    val info = crash.info
    val store = CrashCatcher.store(context)
    background = outline()
    setPadding(dp(16), dp(12), dp(16), dp(12))
    addView(TextView(context).apply {
        text = getString(R.string.crash_card_title, getString(R.string.app_name))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    })
    val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(info.time))
    addView(note(
        if (count > 1) {
            getString(R.string.crash_card_summary_newest, info.kind.label(context), info.title, time, count)
        } else {
            getString(R.string.crash_card_summary, info.kind.label(context), info.title, time)
        }
    ))
    addView(note(R.string.crash_card_holds))
    if (info.dump.isNotEmpty()) addView(note(if (info.kind == CrashKind.JAVA) R.string.crash_card_dump_note else R.string.crash_card_exit_dump_note))
    // The relay takes crashes and engine crashes only (RelayPayload.relayKind): a freeze stays on GitHub's form.
    if (CrashRelay.available && RelayPayload.relayKind(info.kind) != null) {
        relayActions(crash, mark, changed)
    } else {
        if (CrashRelay.available) addView(note(getString(R.string.crash_relay_anr_note)))
        githubActions(info)
    }
    addView(row(
        button(R.string.undo_menu_copy) { copyText("Crash report", CrashReport.text(info)) },
        // By id: the debug sync may have renamed the file since the card was drawn.
        button(R.string.crash_card_dismiss) { store.delete(crash.id); changed() },
    ))
}

/** Report on GitHub: the form in the browser, filled in, as in builds without a relay (#171, #241). */
private fun LinearLayout.githubActions(info: CrashInfo) {
    val ctx = context as Activity
    // Opening the page already hands the report to GitHub (it is in the link); posting makes it public.
    addView(ctx.note(R.string.crash_card_github_note))
    // Opening the page does not delete the crash: the user may cancel, the page may not load, or
    // the user may want Copy for frames a shortened link left out. The report goes on the clipboard
    // too, without the dump (the form is public), in case the form still comes up empty (#241).
    addView(ctx.button(R.string.crash_card_report_github) { ctx.reportOnGithub(info) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
}

/** Opens GitHub's crash form filled in, and copies the report without the dump in case it opens empty. */
private fun Activity.reportOnGithub(info: CrashInfo) {
    copyText("Crash report", CrashReport.text(info, withDump = false), note = getString(R.string.crash_card_report_copied))
    openForm(CrashReport.issueUrl(info))
}

/**
 * Report through the crash relay and Open on GitHub (#248). After the relay took the crash
 * ([mark] SENT), only what became of it: "Reported as #N" (a link to the issue) or "Sent". A crash
 * it refused for good keeps Open on GitHub only.
 */
private fun LinearLayout.relayActions(crash: SavedCrash, mark: RelayMark?, changed: () -> Unit) {
    val ctx = context as Activity
    val full = { LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) }
    when (mark?.outcome) {
        RelayMark.Outcome.SENT -> {
            addView(ctx.relayStatus(mark.issue))
            return
        }
        RelayMark.Outcome.REJECTED -> addView(ctx.note(ctx.getString(R.string.crash_relay_rejected, mark.reason)))
        null -> {
            addView(ctx.note(ctx.getString(R.string.crash_relay_card_note)))
            val report = ctx.button(ctx.getString(R.string.crash_relay_report)) {}
            report.setOnClickListener { ctx.confirmRelay(R.string.crash_relay_consent_title, R.string.crash_relay_consent_send) { ctx.sendThroughRelay(crash, report, changed) } }
            addView(report, full())
        }
    }
    addView(ctx.button(ctx.getString(R.string.crash_relay_open_github)) { ctx.reportOnGithub(crash.info) }, full())
}

/** "Reported as #N", a link to the issue; or "Sent" when the relay did not know the issue yet. */
private fun Activity.relayStatus(issue: Int?): View {
    if (issue == null) return note(getString(R.string.crash_relay_sent))
    return TextView(this).apply {
        text = getString(R.string.crash_relay_reported_as, issue)
        contentDescription = getString(R.string.crash_relay_reported_as_desc, issue)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
        setPadding(0, dp(4), 0, dp(8))
        setOnClickListener { openInTab(GithubLinks.issue(issue)) }
    }
}

/**
 * Sends [crash] through the relay, with [button] showing it is under way, then redraws the card
 * ([changed]) or says why it did not go. A rate limit or a failure leaves Report for another try.
 */
private fun Activity.sendThroughRelay(crash: SavedCrash, button: MaterialButton, changed: () -> Unit) {
    button.isEnabled = false
    button.text = getString(R.string.crash_relay_sending)
    CrashRelay.send(this, crash) { result ->
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            button.isEnabled = true
            button.text = getString(R.string.crash_relay_report)
            // Dismissed meanwhile (another Settings window): nothing went; the redraw shows it gone.
            val gone = result is SendResult.Failed && result.reason == RelayQueue.GONE
            val problem = if (gone) null else when (result) {
                is SendResult.Sent -> null
                is SendResult.Rejected -> getString(R.string.crash_relay_rejected, result.reason)
                is SendResult.RateLimited -> getString(R.string.crash_relay_rate_limited)
                is SendResult.Failed -> getString(R.string.crash_relay_failed, result.reason)
            }
            if (problem != null) Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            changed()
        }
    }
}

/**
 * Runs [onYes] once the user agreed to what a relay report holds: at once when they already did,
 * else after the consent dialog ([title], [yes] for its button). [onNo] runs when they decline.
 */
private fun Activity.confirmRelay(title: Int, yes: Int, onNo: () -> Unit = {}, onYes: () -> Unit) {
    val prefs = RelayPrefs(this)
    if (prefs.consent) {
        onYes()
        return
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(R.string.crash_relay_consent_text)
        .setPositiveButton(yes) { _, _ ->
            prefs.consent = true
            onYes()
        }
        .setNegativeButton(R.string.crash_relay_consent_cancel) { _, _ -> onNo() }
        .setOnCancelListener { onNo() }
        .show()
}

/**
 * "Send crash reports automatically" (#248), only in a build with a crash relay. Off by default;
 * turning it on asks for the relay consent first, when it was not given yet. Only crashes from the
 * moment it is turned on are sent by themselves ([RelayPrefs.autoSendSince]).
 */
private fun Activity.autoSendSwitch(age: AgeCheckUi): View = column {
    val prefs = RelayPrefs(context)
    val switch = switch(getString(R.string.crash_relay_auto_switch), prefs.autoSend && prefs.consent) {}
    var quiet = false // set while the code moves the switch, so that move is not a new request
    // Off until the age check allows it (#451); one already on can still be turned off.
    fun show() {
        quiet = true
        switch.isChecked = prefs.autoSend && prefs.consent
        quiet = false
        switch.isEnabled = switch.isChecked || AgeGate.allowsOptIn(this@autoSendSwitch)
    }
    age.onChange(::show)
    show()
    switch.setOnCheckedChangeListener { _, on ->
        if (quiet) return@setOnCheckedChangeListener
        if (on && !AgeGate.allowsOptIn(this@autoSendSwitch)) {
            show()
            return@setOnCheckedChangeListener
        }
        if (!on) {
            turnOffCrashReports(this@autoSendSwitch)
            show()
            return@setOnCheckedChangeListener
        }
        if (prefs.autoSend && prefs.consent) return@setOnCheckedChangeListener
        confirmRelay(R.string.crash_relay_auto_consent_title, R.string.crash_relay_consent_turn_on, onNo = { show() }) {
            turnOnCrashReports(this@autoSendSwitch)
        }
    }
    addView(switch)
    addView(note(getString(R.string.crash_relay_auto_note)))
}

/** The crash report setting, with what a report holds. [changed] runs after the switch moves. */
internal fun crashSettings(host: SettingsHost, changed: () -> Unit = {}): View {
    val ctx = host.activity
    val prefs = CrashPrefs(ctx)
    return ctx.column {
        addView(ctx.section(R.string.help_us_crash_section))
        val explanation = ctx.getString(R.string.crash_settings_note, ctx.getString(R.string.app_name))
        addView(ctx.note(if (CrashRelay.available) explanation + " " + ctx.getString(R.string.crash_settings_note_relay) else explanation))
        addView(ctx.switch(R.string.crash_settings_offer, prefs.offer) { on ->
            // When the switch moved, not when the job below runs: an earlier look may still be
            // running, and an exit in between belongs to the new choice.
            val changedAt = System.currentTimeMillis()
            // Exits from while offers were off are never offered later; Debug mode still keeps
            // them. Saved before the choice, so a look that sees the new choice sees this too.
            CrashCatcher.stopOffersUntil(ctx, changedAt)
            prefs.offer = on
            crashWork.execute {
                // Off: forget the kept crashes, except those a tester's debug log or automatic
                // reporting (#248) still has to take. Only those up to the moment the switch moved:
                // if offers were turned on again before this job ran, a crash saved since then
                // belongs to the new choice.
                if (!on) CrashCatcher.forgetUnneeded(ctx, upTo = changedAt)
                ctx.runOnUiThread { if (!ctx.isDestroyed) changed() }
            }
        })
        // Debug mode is age-checked too, also in a build without a relay: the answer is changed here,
        // as the age question says, wherever it was given (#451).
        if (CrashRelay.available || RelayLogs.available || Distribution.DEBUG_MODE) {
            // The age check comes before every switch that sends data by itself (#451). Google Play
            // saying the user is too young turns them off before they are drawn.
            AgeGate.enforce(ctx)
            val age = AgeCheckUi(ctx)
            addView(age.view)
            if (CrashRelay.available) addView(ctx.autoSendSwitch(age))
            // Typing logs go through the same relay (#336).
            if (RelayLogs.available) addView(host.typingLogsSettings(age))
            // An install with a switch on from before the age check is asked once, as the page shows.
            if (!RelayLogs.available) post { ctx.askAgeIfPending(age::refresh) }
        }
    }
}

// The notes under a crash are strings: crash_card_dump_note (what the dump kept with a crash holds, #241),
// crash_card_exit_dump_note (the dump of an engine crash or a freeze, read from Android's record at a later
// start) and crash_card_report_copied (said when Report also copies the report).

/** Reads the system's exit records and the kept crashes, one job at a time, off the main thread. */
private val crashWork = Executors.newSingleThreadExecutor { r -> Thread(r, "crash-exits").apply { isDaemon = true } }

/** "Send crash reports automatically" goes off, by its switch or by the wizard's page (#1180). */
internal fun turnOffCrashReports(context: Context) {
    RelayPrefs(context).autoSend = false
    // With offers off, crashes kept only to be sent automatically are not wanted any more.
    val app = context.applicationContext
    crashWork.execute { CrashCatcher.forgetUnoffered(app) }
}
