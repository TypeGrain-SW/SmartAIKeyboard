package com.github.dm17ryk.smartaikeyboard.update

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * The release update check or download running now (#335), kept for the process rather than for a
 * screen: Android rebuilds Settings on a rotation, and the rebuilt About still shows "Checking…" and
 * then the result (Codex on #340). Like the translation packs' downloads (MlKitTranslator.watch), a
 * screen watches while it is shown and stops when it is taken off.
 */
object UpdateWork {
    private const val TAG = "ReleaseUpdates"

    /** [MOVE]: the bridge downloads and installs the new application id's app (#456). */
    enum class Kind { CHECK, DOWNLOAD, MOVE }

    private val current = AtomicReference<Kind?>(null)
    private val watchers = CopyOnWriteArraySet<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** One check or download at a time. */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "release-updates").apply { isDaemon = true } }

    /** What runs now, or null. */
    val running: Kind? get() = current.get()

    /** [watcher] is called on the main thread when work starts or ends, or the state changes otherwise. */
    fun watch(watcher: () -> Unit) {
        watchers += watcher
    }

    fun unwatch(watcher: () -> Unit) {
        watchers -= watcher
    }

    /** Runs [block] on the updater's thread, unless a check or download already runs: false then. */
    fun start(kind: Kind, block: () -> Unit): Boolean {
        if (!current.compareAndSet(null, kind)) return false
        changed()
        worker.execute {
            try {
                block()
            } catch (e: RuntimeException) {
                Log.w(TAG, "update work failed", e)
            } finally {
                current.set(null)
                changed()
            }
        }
        return true
    }

    /** Tells the watchers the state changed: also from outside the work, such as the installer's answer. */
    fun changed() {
        main.post { watchers.forEach { it() } }
    }

    /** Waits until the work started before this has ended and told the watchers (posted to the main thread). */
    @VisibleForTesting
    fun drain() {
        worker.submit {}.get()
    }
}
