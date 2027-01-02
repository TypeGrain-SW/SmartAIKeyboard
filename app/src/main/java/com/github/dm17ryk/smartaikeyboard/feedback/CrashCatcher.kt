package com.github.dm17ryk.smartaikeyboard.feedback

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.content.pm.PackageInfoCompat
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Crash report settings. */
class CrashPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Offer to report a crash on GitHub the next time Settings opens. On by default. */
    var offer: Boolean
        get() = prefs.getBoolean(KEY_OFFER, true)
        set(v) = prefs.edit().putBoolean(KEY_OFFER, v).apply()

    /** How far the system's exit records (ApplicationExitInfo) have been handled; null before the first look. */
    var exitsMark: ExitMark?
        get() = ExitMark.parse(prefs.getString(KEY_EXITS_MARK, null))
        set(v) = prefs.edit().putString(KEY_EXITS_MARK, v?.serialize()).apply()

    /** Exits up to this time are not offered ([ExitKeeping]): when the offer switch last moved; 0 before. */
    var offeredAfter: Long
        get() = prefs.getLong(KEY_OFFERED_AFTER, 0L)
        set(v) = prefs.edit().putLong(KEY_OFFERED_AFTER, v).apply()

    companion object {
        const val FILE = "crash"
        private const val KEY_OFFER = "offer"
        private const val KEY_EXITS_MARK = "exits_mark"
        private const val KEY_OFFERED_AFTER = "offered_after"
    }
}

/**
 * Keeps what went wrong when the app stops: an uncaught exception is written down before the app
 * dies (in every process), and on Android 11+ engine crashes and "not responding" closes are read
 * from the system's exit records the next time Settings opens. Each is kept with a small dump
 * ([CrashDump]). Nothing is sent from here; Settings offers the report and the user posts it on GitHub.
 */
object CrashCatcher {
    private const val TAG = "CrashCatcher"
    /**
     * Exit records asked for: 0 means every record the system still keeps. Each process death adds
     * one (also ordinary low-memory kills of the model's process), so a cap would let an engine
     * crash slip past unread while the mark moves on.
     */
    private const val ALL_EXITS = 0
    /**
     * The system's trace is read only this far: in a "not responding" dump the main thread comes
     * first, and in a tombstone the threads come before the memory maps and log lines.
     */
    private const val MAX_DUMP_BYTES = 1 shl 20

    @Volatile private var installed = false

    fun store(context: Context) = CrashStore(File(context.filesDir, CrashStore.DIR))

    /**
     * Crashes are kept when the user wants them offered, when automatic reporting (#248) is on, or
     * for testers in debug mode (sent with the log): [CrashRecording.records].
     */
    fun shouldRecord(context: Context) = CrashRecording.records(
        offer = CrashPrefs(context).offer,
        debug = DebugPrefs(context).enabled,
        autoReport = CrashRelay.autoSendSince(context) != null,
    )

    /**
     * With crash offers off, deletes the kept crashes up to [upTo] that nothing else still needs:
     * those not yet uploaded in Debug mode, and those automatic reporting has yet to send, stay.
     * Off the main thread.
     */
    fun forgetUnoffered(context: Context, upTo: Long = Long.MAX_VALUE) {
        if (CrashPrefs(context).offer) return
        forgetUnneeded(context, upTo)
    }

    /** Deletes the kept crashes up to [upTo] except those Debug mode's upload or automatic reporting still needs. */
    fun forgetUnneeded(context: Context, upTo: Long) = store(context).deleteAll(
        keepUnsent = DebugPrefs(context).enabled,
        upTo = upTo,
        relaySince = CrashRelay.autoSendSince(context),
    )

    /** Chains a handler to the existing one that writes the crash down first. Once per process. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        Thread.setDefaultUncaughtExceptionHandler(handler(context.applicationContext, Thread.getDefaultUncaughtExceptionHandler()))
    }

    /**
     * Writes the crash down, then hands it to [previous]. A phone always has one; with none (the unit tests)
     * the error is printed and [end] stops the process, which would else end with no word about why (#1282).
     */
    @VisibleForTesting
    internal fun handler(
        app: Context,
        previous: Thread.UncaughtExceptionHandler?,
        end: () -> Unit = ::endProcess,
    ) = Thread.UncaughtExceptionHandler { thread, error ->
        try {
            if (shouldRecord(app)) record(app, error)
        } catch (t: Throwable) {
            Log.w(TAG, "crash not recorded", t) // never let the report hide the crash
        }
        if (previous != null) previous.uncaughtException(thread, error)
        else {
            System.err.println("Uncaught on thread \"${thread.name}\":\n${error.stackTraceToString()}")
            System.err.flush()
            end()
        }
    }

    private fun endProcess() {
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(10)
    }

    private fun record(context: Context, error: Throwable) {
        val time = System.currentTimeMillis()
        val process = processName()
        val info = CrashInfo(
            kind = CrashKind.JAVA,
            time = time,
            version = version(context),
            device = device(),
            process = CrashReport.processLabel(process),
            title = CrashReport.titleOf(error),
            trace = CrashReport.traceOf(error),
        )
        // The dump is gathered after the trace is safe in memory; if it fails, the crash is kept without it.
        val dump = try {
            DumpCollector.forCrash(context, process)
        } catch (t: Throwable) {
            ""
        }
        store(context).save(info.copy(dump = dump))
    }

    /**
     * Reads the system's records of engine crashes and "not responding" closes since the last look
     * (Android 11+) and keeps them. The first look reads only exits since the installed build was
     * installed or updated ([ExitMark.firstLook]): older builds' exits are not offered, but an engine
     * crash on this build before Settings first opened is. True when something new was kept. Off
     * the main thread.
     */
    @Synchronized
    fun collectExits(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return try {
            collectExitsR(context)
        } catch (e: RuntimeException) {
            Log.w(TAG, "exit records not read", e)
            false
        }
    }

    /**
     * Exits up to [time] are never offered: called when crash offers are turned off or on, with the
     * time the switch moved, before the new choice is saved. Exits from while offers were off do not
     * show up later; exits after the switch moved are offered as usual. The read mark does not move:
     * an exit not read yet is still kept in Debug mode, for the debug log. Never moves back.
     */
    fun stopOffersUntil(context: Context, time: Long) {
        val prefs = CrashPrefs(context)
        if (time > prefs.offeredAfter) prefs.offeredAfter = time
    }

    /**
     * Exits are handled oldest first, and the mark moves past an exit only once its report is
     * saved (or it needs none): a report that could not be written is tried again next time.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun collectExitsR(context: Context): Boolean {
        val prefs = CrashPrefs(context)
        val updatedAt by lazy { lastUpdateTime(context) }
        val mark = prefs.exitsMark
            ?: ExitMark.firstLook(updatedAt, System.currentTimeMillis()).also { prefs.exitsMark = it }
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, ALL_EXITS)
        // The choice first, then the cutoff: the switch saves the cutoff first, so a look that sees
        // offers turned on also sees the time they were turned on.
        val offer = prefs.offer
        val keeping = ExitKeeping(offer, DebugPrefs(context).enabled, prefs.offeredAfter, CrashRelay.autoSendSince(context))
        val store by lazy { store(context) }
        var added = false
        mark.advance(exits, { it.timestamp }, { it.pid }, onMark = { prefs.exitsMark = it }) { exit ->
            val info = CrashReport.exitKind(exit.reason)
                ?.takeIf { keeping.keeps(exit.timestamp, relayable = RelayPayload.relayKind(it) != null) }
                ?.let { toInfo(context, exit, it, updatedAt) }
            when {
                info == null -> true // nothing to keep for this exit
                store.save(info) == null -> false
                else -> { added = true; true }
            }
        }
        return added
    }

    /** When the installed build was installed or updated; 0 when unknown. */
    private fun lastUpdateTime(context: Context): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    } catch (e: Exception) {
        0L
    }

    /**
     * Java crashes are already written by the handler; only native crashes and freezes are new here
     * ([CrashReport.exitKind]). An exit from before the last update is not put on the installed build
     * ([CrashReport.versionAt]).
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun toInfo(context: Context, exit: ApplicationExitInfo, kind: CrashKind, updatedAt: Long): CrashInfo {
        val process = CrashReport.processLabel(exit.processName)
        val (title, trace) = when (kind) {
            CrashKind.NATIVE -> {
                // Android 12+ gives the tombstone; only its frames are kept (Tombstone.trace).
                val frames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Tombstone.trace(readDump(exit)) else ""
                "signal ${CrashReport.signalTitle(exit.status)}" to CrashReport.nativeTrace(exit.status, process, frames)
            }
            else -> "$process process" to
                CrashReport.anrTrace(String(readDump(exit), Charsets.UTF_8)).ifEmpty { "No trace from the system" }
        }
        val version = CrashReport.versionAt(exit.timestamp, updatedAt, version(context))
        val dump = try {
            DumpCollector.forExit(exit)
        } catch (e: RuntimeException) {
            ""
        }
        return CrashInfo(kind, exit.timestamp, version, device(), process, title, trace, dump)
    }

    /** The system's trace for [exit] (a "not responding" dump or a tombstone), read up to [MAX_DUMP_BYTES]; empty when there is none. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun readDump(exit: ApplicationExitInfo): ByteArray = try {
        exit.traceInputStream?.use { readCapped(it) } ?: ByteArray(0)
    } catch (e: IOException) {
        ByteArray(0)
    }

    private fun readCapped(input: InputStream): ByteArray {
        val bytes = ByteArray(MAX_DUMP_BYTES)
        var total = 0
        while (total < bytes.size) {
            val n = input.read(bytes, total, bytes.size - total)
            if (n < 0) break
            total += n
        }
        return bytes.copyOf(total)
    }

    /** "1.2.3 (build 10203)". */
    fun version(context: Context): String = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (build ${PackageInfoCompat.getLongVersionCode(info)})"
    } catch (e: Exception) {
        "unknown"
    }

    /** "samsung SM-S938B, Android 16 (API 36)". */
    fun device(): String = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    /** True in the keyboard and settings process; false in the model's `:llm` or when it cannot be told. */
    fun isMainProcess(context: Context): Boolean = processName() == context.packageName

    private fun processName(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            try {
                File("/proc/self/cmdline").readText().trimEnd('\u0000')
            } catch (e: IOException) {
                null
            }
        }


    /** Debug builds only: stops the app with an error, to try the report. */
    fun testCrash(): Nothing = throw IllegalStateException("Test crash from Settings")
}
