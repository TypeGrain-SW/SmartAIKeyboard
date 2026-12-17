package com.github.dm17ryk.smartaikeyboard.ime

import android.util.Log
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/** The log tag of [executeOrDrop]; one of the app's own tags (DumpScrubber.OWN_TAGS). */
private const val TAG = "LateTasks"

/**
 * Runs [task] on this executor, or drops it with a warning when the executor has stopped (#400): a
 * task that comes as the keyboard is destroyed must not crash it. The warning's stack names the
 * caller, never anything typed. Returns whether the task was queued.
 */
internal fun Executor.executeOrDrop(task: () -> Unit): Boolean =
    try {
        execute { task() }
        true
    } catch (e: RejectedExecutionException) {
        Log.w(TAG, "a task was dropped: its worker has stopped", e)
        false
    }
