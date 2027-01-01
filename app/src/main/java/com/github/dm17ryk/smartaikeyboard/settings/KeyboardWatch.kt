package com.github.dm17ryk.smartaikeyboard.settings

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * Waits for the keyboard to be turned on in Android's settings, which lead nowhere themselves, and calls [cameOn]
 * once when it was (#1180). It looks every short while. About a minute after this app left the screen Android may
 * freeze it, and no look runs then: a job on the list of turned-on keyboards ([KeyboardWatchJob]) wakes it. It ends
 * when [cameOn] was called, with [stop], or after [LIMIT_MS].
 */
internal class KeyboardWatch(context: Context, private val isOn: () -> Boolean, private val cameOn: () -> Unit) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var until = 0L
    private val look = Runnable { check() }

    fun start() {
        stop()
        until = SystemClock.elapsedRealtime() + LIMIT_MS
        waiting = this
        KeyboardWatchJob.schedule(app)
        handler.postDelayed(look, EVERY_MS)
    }

    fun stop() {
        handler.removeCallbacks(look)
        // Another screen's watch keeps its job. One left by a process that was stopped goes too.
        if (waiting != null && waiting !== this) return
        waiting = null
        KeyboardWatchJob.cancel(app)
    }

    /** One look, from the timer or from the job. */
    fun check() {
        handler.removeCallbacks(look)
        if (waiting !== this) return
        if (SystemClock.elapsedRealtime() >= until) {
            stop()
        } else if (isOn()) {
            stop() // first: the other of the two must not call [cameOn] a second time
            cameOn()
        } else {
            handler.postDelayed(look, EVERY_MS)
        }
    }

    companion object {
        const val EVERY_MS = 500L
        /** Long enough to find the keyboard in the list and read Android's warnings. */
        const val LIMIT_MS = 5 * 60_000L

        /** The watch that is waiting, for its job; null in a process started again, which has no screen to bring back. */
        var waiting: KeyboardWatch? = null
            private set
    }
}

/**
 * Runs when Android's list of turned-on keyboards changes, also while this app is frozen: the system wakes it for a
 * job. A job on a content URI runs once, so it is scheduled again while the watch waits.
 */
class KeyboardWatchJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        KeyboardWatch.waiting?.check()
        if (KeyboardWatch.waiting != null) schedule(this)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        internal const val ID = 1180
        private const val SETTLE_MS = 100L
        private const val AT_LATEST_MS = 500L

        internal fun schedule(context: Context) {
            val keyboards = Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS)
            val job = JobInfo.Builder(ID, ComponentName(context, KeyboardWatchJob::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(keyboards, 0))
                .setTriggerContentUpdateDelay(SETTLE_MS)
                .setTriggerContentMaxDelay(AT_LATEST_MS)
                .build()
            // Without the job the timer still works, and Back leads to the wizard as ever.
            try {
                context.getSystemService(JobScheduler::class.java)?.schedule(job)
            } catch (e: RuntimeException) {
                Log.w("Settings", "cannot watch the list of keyboards", e)
            }
        }

        internal fun cancel(context: Context) {
            try {
                context.getSystemService(JobScheduler::class.java)?.cancel(ID)
            } catch (e: RuntimeException) {
                Log.w("Settings", "cannot stop watching the list of keyboards", e)
            }
        }
    }
}
