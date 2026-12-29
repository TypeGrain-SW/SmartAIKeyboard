package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs

/**
 * The "Help make Typegrain better" step (#260): shown once, by itself, on a fresh install, the first
 * time Settings is on screen with Typegrain turned on and chosen as the keyboard. It asks nicely for
 * crash reports and shows how to send feedback; it never turns anything on by itself. The typing logs'
 * step ([LogsOffer], #455) follows it.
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
 * The typing logs' step (#455), a first-run step of its own, right after [HelpStep]: one short screen
 * ([SettingsPage.LOGS_STEP]) that offers "Anonymous typing stats" and, on top of them, "Also send
 * corrected words". Its only ways out are Turn on, which asks the same consents as Settings' switches
 * (askStatsConsent, askWordsConsent), and Not now; Back is Not now. It turns nothing on by itself.
 *
 * - It waits ([State.PENDING]) exactly when the help step does at the first look ([noteStart]): a
 *   fresh install, or one updated before its help step was shown. Everyone else starts [State.DONE].
 * - It opens only by itself, as first-run steps do ([shouldOpen]): when the help step opened by
 *   itself is left, or else the next time the home list is on screen with the keyboard turned on and
 *   chosen (the help step was left with Home, or opened from Help & feedback). Never from a link or
 *   from Help & feedback.
 * - Opening it makes it [State.DONE] ([markShown]), like the help step: it is shown once. Left with
 *   Home, or with the app swiped away, it is not offered again; the switches stay in Settings. A screen
 *   Android restores (a rotation, the process stopped in the background) is the same showing.
 * - Only in a build that can send logs, and only while the stats are off. Stats turned on another way
 *   (Settings' switch, or on when the help step is left) answer it ([noteStatsOn]): turned off later,
 *   they do not bring it up uninvited.
 */
class LogsOffer(private val store: Store) {

    enum class State { PENDING, DONE }

    /** Where the state is kept: SharedPreferences on the phone ([FirstRunPrefs]), a field in tests. */
    interface Store {
        var logsOffer: State?
    }

    /** At every app start, after the help step's own: the first look follows [step]'s state; later ones change nothing. */
    fun noteStart(step: HelpStep.State?) {
        if (store.logsOffer != null) return
        store.logsOffer = if (step == HelpStep.State.PENDING) State.PENDING else State.DONE
    }

    /**
     * Whether to open the step by itself now: still waiting, after the help step ([helpStepDone]), with
     * the keyboard turned on and chosen ([keyboardReady]), in a build that can send logs
     * ([logsAvailable]) and with the stats off ([statsOn]).
     */
    fun shouldOpen(helpStepDone: Boolean, keyboardReady: Boolean, logsAvailable: Boolean, statsOn: Boolean): Boolean =
        store.logsOffer == State.PENDING && helpStepDone && keyboardReady && logsAvailable && !statsOn

    /** The step was opened: it never opens again. */
    fun markShown() {
        store.logsOffer = State.DONE
    }

    /** The stats are on, turned on without this step: the offer counts as answered and never opens. */
    fun noteStatsOn() {
        if (store.logsOffer == State.PENDING) store.logsOffer = State.DONE
    }
}

/**
 * The tutorial (#114): one page on turning the keyboard on, the main tricks and privacy. It opens once by
 * itself on a fresh install, the first time the home list is on screen, before the keyboard is turned on;
 * the help step and the typing logs' step come after setup as before. About opens it again.
 *
 * It waits ([State.PENDING]) exactly when the help step does at the first look, as [LogsOffer] does: people
 * who already use the keyboard are not interrupted. Opening it, by itself or from About, makes it [State.DONE].
 */
class TutorialStep(private val store: Store) {

    enum class State { PENDING, DONE }

    /** Where the state is kept: SharedPreferences on the phone ([FirstRunPrefs]), a field in tests. */
    interface Store {
        var tutorial: State?
    }

    /** At every app start, after the help step's own: only the first look decides. */
    fun noteStart(step: HelpStep.State?) {
        if (store.tutorial != null) return
        store.tutorial = if (step == HelpStep.State.PENDING) State.PENDING else State.DONE
    }

    /**
     * Whether to open it by itself now: still waiting, and so is the help step ([step]). Someone whose help step
     * was shown has the keyboard set up, as one who moved here from the old application id with its answers (#456).
     */
    fun shouldOpen(step: HelpStep.State?): Boolean = store.tutorial == State.PENDING && step == HelpStep.State.PENDING

    /** It was opened: it never opens by itself again. */
    fun markShown() {
        store.tutorial = State.DONE
    }
}

/** What the step shows, in order. */
enum class HelpSection {
    /** Why crash reports help, what is sent and never sent, and Turn it on. Only with a crash relay. */
    CRASH_REPORTS,

    // TODO(#103): TYPING_STATS, "many phones -> only numbers -> a better keyboard for every language",
    //  with its own Turn it on (a Highlight to its switch), once the anonymous typing statistics exist.

    /** Report a bug, request a feature, share an idea, ask a question (the Help & feedback links, #172). */
    FEEDBACK;

    companion object {
        /**
         * The sections of the step. Without a crash relay in the build ([relayAvailable] false) there
         * is no switch to turn on, so the step shows only the feedback part.
         */
        fun of(relayAvailable: Boolean): List<HelpSection> =
            entries.filter { it != CRASH_REPORTS || relayAvailable }
    }
}

/** Whether [defaultIme] (Settings.Secure.DEFAULT_INPUT_METHOD, "package/class") is a keyboard of [packageName]. */
internal fun isOurKeyboard(defaultIme: String?, packageName: String): Boolean =
    defaultIme != null && defaultIme.substringBefore('/') == packageName

/**
 * The step's state, and the typing logs' step's (#455), in SharedPreferences. Not private data: kept
 * in backups like the settings. The logs step's state only says whether it was shown; what was turned
 * on is in the relay's own prefs (RelayPrefs), written by the consents.
 */
class FirstRunPrefs(context: Context) : HelpStep.Store, LogsOffer.Store, TutorialStep.Store {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var state: HelpStep.State?
        get() = prefs.getString(KEY_HELP_STEP, null)?.let { saved -> HelpStep.State.entries.firstOrNull { it.name == saved } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_HELP_STEP) else putString(KEY_HELP_STEP, v.name) }.apply()

    override var logsOffer: LogsOffer.State?
        get() = prefs.getString(KEY_LOGS_OFFER, null)?.let { saved -> LogsOffer.State.entries.firstOrNull { it.name == saved } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_LOGS_OFFER) else putString(KEY_LOGS_OFFER, v.name) }.apply()

    override var tutorial: TutorialStep.State?
        get() = prefs.getString(KEY_TUTORIAL, null)?.let { saved -> TutorialStep.State.entries.firstOrNull { it.name == saved } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_TUTORIAL) else putString(KEY_TUTORIAL, v.name) }.apply()

    companion object {
        /** Shared-preferences file (classified in [SettingsReset]: kept). */
        const val FILE = "first_run"
        // Public for the move to the new application id (#456), which carries both answers along.
        const val KEY_HELP_STEP = "help_step"
        const val KEY_LOGS_OFFER = "logs_offer"
        const val KEY_TUTORIAL = "tutorial"
    }
}

/** The step on the phone: its state, and whether Typegrain is turned on and chosen. */
object FirstRunHelp {
    fun step(context: Context) = HelpStep(FirstRunPrefs(context))

    /** The tutorial before it (#114). */
    fun tutorial(context: Context) = TutorialStep(FirstRunPrefs(context))

    /** The typing logs' step after it (#455). */
    fun logsOffer(context: Context) = LogsOffer(FirstRunPrefs(context))

    /**
     * Tests only: whether Typegrain counts as turned on and chosen; null asks the system. Robolectric
     * cannot turn an input method on, so the first-run steps' own opening is tested through this.
     */
    @androidx.annotation.VisibleForTesting
    internal var keyboardReadyForTests: Boolean? = null

    /** At every app start ([com.github.dm17ryk.smartaikeyboard.TypegrainApp]): the first one decides, for both steps. */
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
        TutorialStep(prefs).noteStart(prefs.state)
    }

    /** Opens the tutorial by itself now (#114)? */
    fun shouldOpenTutorial(context: Context): Boolean = tutorial(context).shouldOpen(FirstRunPrefs(context).state)

    /** Opens the step by itself now? Pending, with the keyboard turned on and chosen. */
    fun shouldOpen(context: Context): Boolean {
        val step = step(context)
        // Read the cheap preference first: the system calls run only while the step is still pending.
        if (!step.shouldOpen(keyboardEnabled = true, keyboardChosen = true)) return false
        keyboardReadyForTests?.let { return step.shouldOpen(it, it) }
        return step.shouldOpen(keyboardEnabled(context), keyboardChosen(context))
    }

    /**
     * Opens the typing logs' step by itself now (#455)? Waiting, after the help step, with the keyboard
     * turned on and chosen, in a build that can send logs and with the stats off. Stats already on (turned
     * on in Settings) answer the offer for good ([LogsOffer.noteStatsOn]), so turning them off later does
     * not bring the step up uninvited.
     */
    fun shouldOpenLogs(context: Context): Boolean {
        val prefs = FirstRunPrefs(context)
        val offer = LogsOffer(prefs)
        val stats = RelayLogs.statsOn(context)
        if (stats) {
            offer.noteStatsOn()
            return false
        }
        val helpStepDone = prefs.state == HelpStep.State.DONE
        val logs = RelayLogs.available
        // The cheap preferences first: the system calls run only while the step still waits.
        if (!offer.shouldOpen(helpStepDone, keyboardReady = true, logsAvailable = logs, statsOn = stats)) return false
        val ready = keyboardReadyForTests ?: (keyboardEnabled(context) && keyboardChosen(context))
        return offer.shouldOpen(helpStepDone, ready, logs, stats)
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
