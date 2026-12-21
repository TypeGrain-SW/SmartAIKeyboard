package com.github.dm17ryk.smartaikeyboard.llm

/**
 * How hard the on-device model may run at the phone's thermal status (#148). Pure, so it can be tested:
 * the status is a PowerManager.THERMAL_STATUS_* value, read by [ThermalWatch].
 *
 * - None or light: full speed. The model stays loaded until [IDLE_MS] without a request.
 * - Moderate: fewer threads and a shorter answer; the model is released sooner, after [WARM_IDLE_MS]
 *   without a request, but not when the keyboard hides (#645).
 * - Severe or worse: no model runs, a running answer stops, and the model is released.
 *
 * Nothing is remembered between calls, so the model is back to full speed as soon as the phone cools down.
 * The thread count changes on the loaded model (NativeLlm.nativeSetThreads), so a change of heat
 * never reloads it (#645).
 */
object ThermalPolicy {
    // The values of PowerManager.THERMAL_STATUS_*.
    const val NONE = 0
    const val LIGHT = 1
    const val MODERATE = 2
    const val SEVERE = 3
    const val CRITICAL = 4
    const val EMERGENCY = 5
    const val SHUTDOWN = 6

    /** Threads the model loads with when the phone is cool. */
    const val FULL_THREADS = 4
    /** Threads when the phone is warm (moderate). */
    const val WARM_THREADS = 2
    /** The longest answer when the phone is warm (moderate). */
    const val WARM_MAX_TOKENS = 256

    /** What the panel says when the phone is too hot to run the model. */
    const val HOT_MESSAGE = "The phone is hot. Try again in a minute."

    /** What one run may use: [allowed] false means no run at all. */
    data class Limits(val allowed: Boolean, val threads: Int, val maxTokens: Int) {
        /** True when the run is held back below full speed. */
        val slowed get() = allowed && threads < FULL_THREADS
    }

    /** The limits for a run that asks for [maxTokens] at thermal [status]. */
    fun limits(status: Int, maxTokens: Int): Limits = when {
        tooHot(status) -> Limits(allowed = false, threads = 0, maxTokens = 0)
        status >= MODERATE -> Limits(allowed = true, threads = WARM_THREADS, maxTokens = minOf(maxTokens, WARM_MAX_TOKENS))
        else -> Limits(allowed = true, threads = FULL_THREADS, maxTokens = maxTokens)
    }

    /**
     * Readies the model for the status now ([load]: loads it, or only sets the threads of the loaded
     * one), then reads the status again: loading takes seconds, and the phone may warm up or cool down
     * meanwhile. If the thread count it needs changed, readies it again with those (at most [MAX_LOADS]
     * calls in all; on a loaded model that only sets the threads). Returns the limits to run with (not
     * allowed when the phone is too hot), or null when [load] returned false: it failed, or the request
     * was cancelled before it (it has reported which), and nothing more is loaded.
     */
    fun prepare(status: () -> Int, maxTokens: Int, load: (threads: Int) -> Boolean): Limits? {
        var loaded = 0
        var now = limits(status(), maxTokens)
        repeat(MAX_LOADS) {
            if (!now.allowed || now.threads == loaded) return now
            if (!load(now.threads)) return null
            loaded = now.threads
            now = limits(status(), maxTokens)
        }
        // The status kept changing: run on the model as loaded, with the answer limit for the status now.
        return if (!now.allowed || now.threads == loaded) now else now.copy(threads = loaded)
    }

    /** Readyings for one run: the first, and one more if the phone warmed up or cooled down meanwhile. */
    const val MAX_LOADS = 2

    /** Severe or worse: no new run starts, a running answer stops and the model is released. */
    fun tooHot(status: Int) = status >= SEVERE

    /**
     * Severe or worse: the model is unloaded when the keyboard hides, so it holds no memory or power. A
     * warm (moderate) phone keeps it: in a chat the keyboard hides after every message, and loading the
     * model again each time is slow (#645); the shorter [WARM_IDLE_MS] releases it instead.
     */
    fun unloadWhenHidden(status: Int) = status >= SEVERE

    /** How long the model stays loaded after the end of the last request of any feature (#645). */
    const val IDLE_MS = 15 * 60_000L

    /** As [IDLE_MS] on a warm (moderate) phone: the memory and power go back sooner. */
    const val WARM_IDLE_MS = 5 * 60_000L

    /** How long the model stays loaded without a request at thermal [status]: none on a hot phone. */
    fun idleMs(status: Int): Long = when {
        tooHot(status) -> 0L
        status >= MODERATE -> WARM_IDLE_MS
        else -> IDLE_MS
    }

    /** The status as the debug log records it. */
    fun name(status: Int) = when (status) {
        NONE -> "none"
        LIGHT -> "light"
        MODERATE -> "moderate"
        SEVERE -> "severe"
        CRITICAL -> "critical"
        EMERGENCY -> "emergency"
        SHUTDOWN -> "shutdown"
        else -> "unknown($status)"
    }
}
