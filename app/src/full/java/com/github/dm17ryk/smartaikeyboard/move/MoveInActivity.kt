package com.github.dm17ryk.smartaikeyboard.move

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.BackupException
import com.github.dm17ryk.smartaikeyboard.backup.BackupProblem
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Where the new app takes the bridge's backup (#456): no screen of its own. Started by the bridge for
 * a result, so [getCallingPackage] names the app that started it. Takes the backup only from the old
 * id signed with a pinned certificate, served by that app's own provider ([AppMove.checkSender]), and
 * only while this app never took one and has no words of its own ([AppMove.refusal]); restores it off
 * the main thread, then opens this app's Settings with Android's keyboard settings on top. Anything
 * else ends it at once, with nothing changed, and answers the bridge why: RESULT_OK only when taken.
 */
class MoveInActivity : ComponentActivity() {

    /**
     * Holds Back, by button or gesture, while the backup is restored: leaving would answer
     * RESULT_CANCELED, and the bridge would delete its backup and say "not taken", while the restore
     * still finishes here. The restore takes seconds; the answer then ends this screen.
     */
    private val holdBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = Unit
    }

    /** The backup is being read and restored (main thread only): Back waits for the answer. */
    @VisibleForTesting
    internal var working: Boolean
        get() = holdBack.isEnabled
        private set(v) {
            holdBack.isEnabled = v
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, holdBack)
        // Rebuilt by Android after its process was stopped: the hand-off is not there any more.
        if (savedInstanceState != null) {
            finish()
            return
        }
        val uri = intent.data
        val verdict = if (AppMove.role == MoveRole.NEW) AppMove.checkSender(this, callingPackage, uri) else SenderVerdict.WRONG_PACKAGE
        if (verdict != SenderVerdict.OK || uri == null) {
            Log.w(TAG, "hand-off refused: $verdict")
            answer(RESULT_CANCELED, R.string.move_in_failed)
            return
        }
        val app = applicationContext
        working = true
        main.postDelayed(watchdog, WATCHDOG_MS)
        work.execute {
            // The fast path first; takeOver checks again, in one step with the restore. Personal data
            // that cannot be read or saved fails either (#736): never RESULT_OK then.
            val taken = runCatching { AppMove.refusal(app) ?: AppMove.takeOver(app, uri) }
            val refusal = taken.getOrNull()
            runOnUiThread {
                main.removeCallbacks(watchdog)
                working = false
                when {
                    refusal == TakeOverRefusal.ALREADY_MOVED -> answer(AppMove.RESULT_ALREADY_MOVED, R.string.move_in_already)
                    refusal == TakeOverRefusal.IN_USE -> answer(AppMove.RESULT_IN_USE, R.string.move_in_has_words)
                    taken.isSuccess -> if (answered.compareAndSet(false, true)) {
                        setResult(RESULT_OK)
                        AppMove.arrived(this)
                        finish()
                    } else {
                        // Taken after the watchdog answered: the words are here, and the user is back in
                        // the old app. Only a toast says so; no screen opens from the background.
                        Log.w(TAG, "hand-off taken after the bridge was answered")
                        Toast.makeText(app, R.string.move_done, Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        val e = taken.exceptionOrNull()
                        Log.w(TAG, "hand-off not taken", e)
                        // This app's own learned words could not be read (#751): said in its own words.
                        val unreadable = (e as? BackupException)?.problem == BackupProblem.WORDS_UNREADABLE
                        answer(RESULT_CANCELED, if (unreadable) R.string.backup_error_words_unreadable else R.string.move_in_failed)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        main.removeCallbacks(watchdog)
        super.onDestroy()
    }

    /** The screen answered the bridge already: it answers once only (main thread). */
    private val answered = AtomicBoolean(false)

    private val main = Handler(Looper.getMainLooper())

    /**
     * A restore stuck for [WATCHDOG_MS] (a backup that never ends, a lock) must not hold Back and the
     * bridge's screen for good: it answers RESULT_CANCELED, and a later answer from the restore is not sent.
     */
    private val watchdog = Runnable {
        Log.w(TAG, "restore did not answer in time")
        working = false
        answer(RESULT_CANCELED, R.string.move_in_failed)
    }

    /** Ends with [result] for the bridge and [message] for the user, the first time only. */
    private fun answer(result: Int, @StringRes message: Int) {
        if (!answered.compareAndSet(false, true)) return
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        setResult(result)
        finish()
    }

    internal companion object {
        private const val TAG = "MoveIn"

        /** How long the restore may take before the bridge is answered RESULT_CANCELED. */
        @VisibleForTesting
        internal const val WATCHDOG_MS = 60_000L

        /** The restore's thread, one at a time. */
        @VisibleForTesting
        internal val work = Executors.newSingleThreadExecutor { r -> Thread(r, "move-in").apply { isDaemon = true } }
    }
}
