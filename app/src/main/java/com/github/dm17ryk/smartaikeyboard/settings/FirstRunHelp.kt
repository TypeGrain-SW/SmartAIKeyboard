package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

/**
 * The "Help make Typegrain better" step (#260): shown once, by itself, on a fresh install, the first
 * time Settings is on screen with Typegrain turned on and chosen as the keyboard. It asks nicely for
 * crash reports and shows how to send feedback, and offers the typing logs once ([LogsOffer], #455);
 * it never turns anything on by itself.
 *
 * - A fresh install starts [State.PENDING]; an update from a build without this step starts
 *   [State.DONE], so people who already use the keyboard are not interrupted.
 * - The first look is made at the first start of the app ([noteStart]); later starts and updates
 *   never change it.
 * - Opening the step, by itself or from Help & feedback, makes it [State.DONE] ([markShown]):
 *   Back, Skip and Done all leave it done.
 */
class HelpStep(private val store: Store) {

    enum class State { PENDING, DONE }

    /** Where the state is kept: SharedPreferences on the phone ([FirstRunPrefs]), a map in tests. */
    interface Store {
        var state: State?
    }

    /**
     * The first start of this install: [firstInstallTime] and [lastUpdateTime] of the package. They
     * are equal on a fresh install; an update moves only the last one. Only the very first look
     * decides; later calls change nothing.
     */
    fun noteStart(firstInstallTime: Long, lastUpdateTime: Long) {
        if (store.state != null) return
        store.state = if (lastUpdateTime <= firstInstallTime) State.PENDING else State.DONE
    }

    /** Whether to open the step by itself now: still pending, and the keyboard is turned on and chosen. */
    fun shouldOpen(keyboardEnabled: Boolean, keyboardChosen: Boolean): Boolean =
        store.state == State.PENDING && keyboardEnabled && keyboardChosen

    /** The step was opened: it never opens by itself again. */
    fun markShown() {
        store.state = State.DONE
    }
}

/**
 * The typing logs' card (#455), last on the first-run step: it offers "Anonymous typing stats" and, on
 * top of them, "Also send corrected words", with Turn on and Not now. It turns nothing on by itself:
 * Turn on asks the same consents as Settings' switches (askStatsConsent, askWordsConsent).
 *
 * - It waits ([State.PENDING]) exactly when the step does at the first look ([noteStart]): a fresh
 *   install, or one updated before its step was shown. Everyone else starts [State.DONE].
 * - It is shown once: answering it (the stats agreed to, or Not now) or leaving the step makes it
 *   [State.DONE] ([markDone]), and it never shows again. The step opened later from Help & feedback
 *   has no card; the switches stay in Settings.
 * - Only in a build that can send logs, and only while the stats are off ([shouldShow]).
 */
class LogsOffer(private val store: Store) {

    enum class State { PENDING, DONE }

    /** Where the state is kept: SharedPreferences on the phone ([FirstRunPrefs]), a field in tests. */
    interface Store {
        var logsOffer: State?
    }

    /** At every app start, after the step's own: the first look follows [step]'s state; later ones change nothing. */
    fun noteStart(step: HelpStep.State?) {
        if (store.logsOffer != null) return
        store.logsOffer = if (step == HelpStep.State.PENDING) State.PENDING else State.DONE
    }

    /** Whether the step shows the card now: still waiting, the build can send logs ([logsAvailable]) and the stats are off. */
    fun shouldShow(logsAvailable: Boolean, statsOn: Boolean): Boolean =
        store.logsOffer == State.PENDING && logsAvailable && !statsOn

    /** Answered, or the step was left: the card never shows again. */
    fun markDone() {
        store.logsOffer = State.DONE
    }
}

/** What the step shows, in order. */
enum class HelpSection {
    /** Why crash reports help, what is sent and never sent, and Turn it on. Only with a crash relay. */
    CRASH_REPORTS,

    /** Report a bug, request a feature, share an idea, ask a question (the Help & feedback links, #172). */
    FEEDBACK,

    /** The typing logs' card ([LogsOffer], #455): last, at the end of the first-run setup. */
    TYPING_LOGS;

    companion object {
        /**
         * The sections of the step. Without a crash relay in the build ([relayAvailable] false) there
         * is no switch to turn on, so the step shows only the feedback part. The typing logs' card
         * shows only while it is offered ([logsOffered], [LogsOffer.shouldShow]).
         */
        fun of(relayAvailable: Boolean, logsOffered: Boolean = false): List<HelpSection> = entries.filter {
            when (it) {
                CRASH_REPORTS -> relayAvailable
                FEEDBACK -> true
                TYPING_LOGS -> relayAvailable && logsOffered
            }
        }
    }
}

/** Whether [defaultIme] (Settings.Secure.DEFAULT_INPUT_METHOD, "package/class") is a keyboard of [packageName]. */
internal fun isOurKeyboard(defaultIme: String?, packageName: String): Boolean =
    defaultIme != null && defaultIme.substringBefore('/') == packageName

/**
 * The step's state, and the typing logs' card's (#455), in SharedPreferences. Not private data: kept
 * in backups like the settings. The card's state only says whether it was answered; what was turned on
 * is in the relay's own prefs (RelayPrefs), written by the consents.
 */
class FirstRunPrefs(context: Context) : HelpStep.Store, LogsOffer.Store {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var state: HelpStep.State?
        get() = prefs.getString(KEY_HELP_STEP, null)?.let { saved -> HelpStep.State.entries.firstOrNull { it.name == saved } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_HELP_STEP) else putString(KEY_HELP_STEP, v.name) }.apply()

    override var logsOffer: LogsOffer.State?
        get() = prefs.getString(KEY_LOGS_OFFER, null)?.let { saved -> LogsOffer.State.entries.firstOrNull { it.name == saved } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_LOGS_OFFER) else putString(KEY_LOGS_OFFER, v.name) }.apply()

    companion object {
        /** Shared-preferences file (classified in [SettingsReset]: kept). */
        const val FILE = "first_run"
        private const val KEY_HELP_STEP = "help_step"
        private const val KEY_LOGS_OFFER = "logs_offer"
    }
}

/** The step on the phone: its state, and whether Typegrain is turned on and chosen. */
object FirstRunHelp {
    fun step(context: Context) = HelpStep(FirstRunPrefs(context))

    /** The typing logs' card at the end of the step (#455). */
    fun logsOffer(context: Context) = LogsOffer(FirstRunPrefs(context))

    /** At every app start ([com.github.dm17ryk.smartaikeyboard.TypegrainApp]): the first one decides, for the step and its card. */
    fun noteStart(context: Context) {
        val prefs = FirstRunPrefs(context)
        val step = HelpStep(prefs)
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            step.noteStart(info.firstInstallTime, info.lastUpdateTime)
        } catch (e: Exception) {
            // Unknown: treat it as an update, the quiet choice. The step stays in Help & feedback.
            step.noteStart(firstInstallTime = 0L, lastUpdateTime = 1L)
        }
        LogsOffer(prefs).noteStart(prefs.state)
    }

    /** Opens the step by itself now? Pending, with the keyboard turned on and chosen. */
    fun shouldOpen(context: Context): Boolean {
        val step = step(context)
        // Read the cheap preference first: the system calls run only while the step is still pending.
        if (!step.shouldOpen(keyboardEnabled = true, keyboardChosen = true)) return false
        return step.shouldOpen(keyboardEnabled(context), keyboardChosen(context))
    }

    private fun keyboardEnabled(context: Context): Boolean = try {
        context.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList.orEmpty().any { it.packageName == context.packageName }
    } catch (e: RuntimeException) {
        false
    }

    private fun keyboardChosen(context: Context): Boolean = try {
        isOurKeyboard(Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD), context.packageName)
    } catch (e: RuntimeException) {
        false
    }
}
