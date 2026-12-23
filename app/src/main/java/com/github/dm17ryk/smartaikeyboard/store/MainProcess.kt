package com.github.dm17ryk.smartaikeyboard.store

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher

/**
 * The personal data is opened only in the app's main process, the keyboard's and the settings' (#736):
 * never in the model's `:llm` process, which would be a second writer of the same database and keep
 * a second copy of the user's words in memory.
 */
internal object MainProcess {
    /** A test's process name, in place of the real one. */
    @VisibleForTesting
    @Volatile
    internal var nameForTest: String? = null

    /** Throws when this is not the app's main process (or it cannot be told): [what] is not opened there. */
    fun require(context: Context, what: String) {
        val main = nameForTest?.let { it == context.packageName } ?: CrashCatcher.isMainProcess(context)
        check(main) { "$what is used in the app's main process only" }
    }
}
