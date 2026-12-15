package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

/**
 * The "Help make Typegrain better" step (#260): shown once, by itself, on a fresh install, the first
 * time Settings is on screen with Typegrain turned on and chosen as the keyboard. It asks nicely for
 * crash reports and shows how to send feedback; it never turns anything on by itself.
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

/** The step's state in SharedPreferences. Not private data: kept in backups like the settings. */
class FirstRunPrefs(context: Context) : HelpStep.Store {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var state: HelpStep.State?
        get() = prefs.getString(KEY_HELP_STEP, null)?.let { saved -> HelpStep.State.entries.firstOrNull { it.name == saved } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_HELP_STEP) else putString(KEY_HELP_STEP, v.name) }.apply()

    companion object {
        /** Shared-preferences file (classified in [SettingsReset]: kept). */
        const val FILE = "first_run"
        const val KEY_HELP_STEP = "help_step"
    }
}

/** The step on the phone: its state, and whether Typegrain is turned on and chosen. */
object FirstRunHelp {
    fun step(context: Context) = HelpStep(FirstRunPrefs(context))

    /** At every app start ([com.github.dm17ryk.smartaikeyboard.TypegrainApp]): the first one decides. */
    fun noteStart(context: Context) {
        val step = step(context)
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            step.noteStart(info.firstInstallTime, info.lastUpdateTime)
        } catch (e: Exception) {
            // Unknown: treat it as an update, the quiet choice. The step stays in Help & feedback.
            step.noteStart(firstInstallTime = 0L, lastUpdateTime = 1L)
        }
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
