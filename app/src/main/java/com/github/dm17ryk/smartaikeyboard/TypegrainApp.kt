package com.github.dm17ryk.smartaikeyboard

import android.app.Application
import android.content.res.Configuration
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.launcher.LauncherIcon
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs

/**
 * Starts first in every process (the keyboard and settings, and the model's `:llm`): keeps crashes
 * for a report, and, with automatic crash reports on, sends the ones kept so far (#248; only in the
 * keyboard and settings process, off the main thread).
 */
class TypegrainApp : Application() {
    /** The phone's dark mode the launcher icon was last matched to (#183). */
    private var night = false

    override fun onCreate() {
        super.onCreate()
        CrashCatcher.install(this)
        CrashRelay.sendAtStart(this)
        // Feedback messages kept because the relay was out of reach go now (#278).
        FeedbackRelay.sendAtStart(this)
        // The first start of a fresh install, not an update, gets the help step after setup (#260).
        FirstRunHelp.noteStart(this)
        // The launcher icon matches the saved settings, also after a restored backup or a settings reset (#183).
        night = isNight(resources.configuration)
        if (ownsSettings()) LauncherIcon.sync(this, StylePrefs.load(this), night)
    }

    /**
     * Whether this process may change the launcher icon (#183): only the keyboard and settings one. The
     * model's `:llm` has its own copy of the settings, which goes out of date and would bring an old icon back.
     */
    @VisibleForTesting
    internal var ownsSettings: () -> Boolean = { CrashCatcher.isMainProcess(this) }

    /** The phone's dark mode turned on or off: a theme that follows it shows another Enter color (#183). */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val now = isNight(newConfig)
        if (now == night) return
        night = now
        if (ownsSettings()) LauncherIcon.onSystemNight(this, now)
    }

    /**
     * Never called on a phone; Robolectric calls it at the end of each test. A thread the test left
     * then never stops the next test's personal-data owner ([PersonalData.appEnded], #780).
     */
    override fun onTerminate() {
        PersonalData.appEnded(this)
        super.onTerminate()
    }

    private fun isNight(config: Configuration) =
        (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
