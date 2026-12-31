package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs

/**
 * Whether the first start's help is still to come (#260). Since the wizard (#1180) nothing of its own opens:
 * it is what says that this install is a fresh one, for [FirstWizard].
 *
 * - A fresh install starts [State.PENDING]; an update from a build without it starts [State.DONE], so people
 *   who already use the keyboard are not interrupted.
 * - The first look is made at the first start of the app ([noteStart]); later starts and updates never change it.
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

    /** The first start is over: nothing opens by itself for it any more. */
    fun markShown() {
        store.state = State.DONE
    }
}

/**
 * Whether the typing logs are still to be offered (#455): once a step of its own after the help step, now the
 * wizard's page [WizardPage.HELP]. It waits exactly when [HelpStep] does at the first look. Stats turned on
 * another way (Settings' switch) answer it ([noteStatsOn]): turned off later, they do not bring it up uninvited.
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

    /** The stats are on, turned on in Settings: the offer counts as answered. */
    fun noteStatsOn() {
        if (store.logsOffer == State.PENDING) store.logsOffer = State.DONE
    }
}

/**
 * Whether the keyboard is still to be set up (#114): once the tutorial's own opening, now the wizard's first
 * pages. It waits exactly when [HelpStep] does at the first look. The tutorial itself stays in About.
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
}

/** What the step shows, in order. */
enum class HelpSection {
    /** Why crash reports help, what is sent and never sent, and Turn it on. Only with a crash relay. */
    CRASH_REPORTS,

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
 * The first start's state in SharedPreferences. Not private data: kept in backups like the settings. It only
 * says what is still to be shown; what was turned on is in the relay's own prefs (RelayPrefs), written by the
 * consents.
 */
class FirstRunPrefs(context: Context) : HelpStep.Store, LogsOffer.Store, TutorialStep.Store, FirstWizard.Store {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var state: HelpStep.State?
        get() = prefs.getString(KEY_HELP_STEP, null)?.let { saved -> HelpStep.State.entries.firstOrNull { it.name == saved } }
        set(v) = put(KEY_HELP_STEP, v?.name)

    override var logsOffer: LogsOffer.State?
        get() = prefs.getString(KEY_LOGS_OFFER, null)?.let { saved -> LogsOffer.State.entries.firstOrNull { it.name == saved } }
        set(v) = put(KEY_LOGS_OFFER, v?.name)

    override var tutorial: TutorialStep.State?
        get() = prefs.getString(KEY_TUTORIAL, null)?.let { saved -> TutorialStep.State.entries.firstOrNull { it.name == saved } }
        set(v) = put(KEY_TUTORIAL, v?.name)

    override var wizardPage: WizardPage?
        get() = prefs.getString(KEY_WIZARD_PAGE, null)?.let { saved -> WizardPage.entries.firstOrNull { it.name == saved } }
        set(v) = put(KEY_WIZARD_PAGE, v?.name)

    override var helpAsked: FirstWizard.HelpAsked?
        get() = prefs.getString(KEY_HELP_ASKED, null)?.let { saved -> FirstWizard.HelpAsked.entries.firstOrNull { it.name == saved } }
        set(v) = put(KEY_HELP_ASKED, v?.name)

    override var languagesDue: Boolean?
        get() = if (prefs.contains(KEY_LANGUAGES_DUE)) prefs.getBoolean(KEY_LANGUAGES_DUE, false) else null
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_LANGUAGES_DUE) else putBoolean(KEY_LANGUAGES_DUE, v) }.apply()

    private fun put(key: String, value: String?) =
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()

    companion object {
        /** Shared-preferences file (classified in [SettingsReset]: kept). */
        const val FILE = "first_run"
        // Public for the move to the new application id (#456), which carries the answers along.
        const val KEY_HELP_STEP = "help_step"
        const val KEY_LOGS_OFFER = "logs_offer"
        const val KEY_TUTORIAL = "tutorial"
        const val KEY_WIZARD_PAGE = "wizard_page"
        const val KEY_HELP_ASKED = "wizard_help_asked"
        const val KEY_LANGUAGES_DUE = "wizard_languages_due"
    }
}

/** The first start on the phone: its state, and whether Typegrain is turned on and chosen. */
object FirstRunHelp {
    fun step(context: Context) = HelpStep(FirstRunPrefs(context))

    /** The typing logs' offer (#455). */
    fun logsOffer(context: Context) = LogsOffer(FirstRunPrefs(context))

    /** The wizard (#1180). */
    fun wizard(context: Context) = FirstWizard(FirstRunPrefs(context))

    /**
     * Tests only: whether Typegrain counts as turned on and chosen; null asks the system. Robolectric
     * cannot turn an input method on, so what follows from it is tested through this.
     */
    @androidx.annotation.VisibleForTesting
    internal var keyboardReadyForTests: Boolean? = null

    /** Tests only: whether Typegrain counts as turned on, chosen or not; null goes by [keyboardReadyForTests]. */
    @androidx.annotation.VisibleForTesting
    internal var keyboardEnabledForTests: Boolean? = null

    /** Tests only: takes the place of Android's keyboard picker. */
    @androidx.annotation.VisibleForTesting
    internal var pickerForTests: (() -> Unit)? = null

    /** Android's dialog to choose a keyboard. It ignores a window that has no focus. */
    fun showPicker(context: Context) =
        pickerForTests?.invoke() ?: context.getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    /** At every app start ([com.github.dm17ryk.smartaikeyboard.TypegrainApp]): the first one decides. */
    fun noteStart(context: Context) {
        val prefs = FirstRunPrefs(context)
        val step = HelpStep(prefs)
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            step.noteStart(info.firstInstallTime, info.lastUpdateTime)
        } catch (e: Exception) {
            // Unknown: treat it as an update, the quiet choice. The wizard stays in About.
            step.noteStart(firstInstallTime = 0L, lastUpdateTime = 1L)
        }
        LogsOffer(prefs).noteStart(prefs.state)
        TutorialStep(prefs).noteStart(prefs.state)
    }

    /** The page the wizard opens on by itself now (#1180); null when it does not. */
    fun wizardStart(context: Context): WizardPage? {
        val wizard = wizard(context)
        // The cheap preferences first: the system is asked only while something still waits.
        if (!wizard.waits) return null
        return wizard.start(
            keyboardReady = keyboardReady(context),
            helpOpen = RelayLogs.available && !WizardConsents.blocked(context) && HelpKind.entries.any { !WizardConsents.isOn(context, it) },
        )
    }

    /** Typegrain is turned on in the phone's list of keyboards, and is the one chosen. */
    fun keyboardReady(context: Context): Boolean =
        keyboardReadyForTests ?: (keyboardEnabled(context) && keyboardChosen(context))

    fun keyboardEnabled(context: Context): Boolean = keyboardEnabledForTests ?: keyboardReadyForTests ?: try {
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
