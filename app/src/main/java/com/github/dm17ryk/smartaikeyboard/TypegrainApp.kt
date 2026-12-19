package com.github.dm17ryk.smartaikeyboard

import android.app.Application
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.launcher.LauncherIcon
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs

/**
 * Starts first in every process (the keyboard and settings, and the model's `:llm`): keeps crashes
 * for a report, and, with automatic crash reports on, sends the ones kept so far (#248; only in the
 * keyboard and settings process, off the main thread).
 */
class TypegrainApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashCatcher.install(this)
        CrashRelay.sendAtStart(this)
        // Feedback messages kept because the relay was out of reach go now (#278).
        FeedbackRelay.sendAtStart(this)
        // The first start of a fresh install, not an update, gets the help step after setup (#260).
        FirstRunHelp.noteStart(this)
        // The launcher icon matches the saved settings, also after a restored backup or a settings reset (#183).
        LauncherIcon.sync(this, StylePrefs.load(this))
    }
}
