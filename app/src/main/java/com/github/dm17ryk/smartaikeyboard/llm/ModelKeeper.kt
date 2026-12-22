package com.github.dm17ryk.smartaikeyboard.llm

import android.content.ComponentCallbacks2

/**
 * The model LlmService keeps loaded (#645): whether a request needs it loaded again and why, and when
 * it is released. Loading takes seconds, so the model stays loaded across features (Translate, the
 * one-tap fixes, the panel, Draw me) and keyboard hides, and is loaded again only when:
 *
 * - nothing is loaded: the first request, the model was released ([Why.IDLE], [Why.HIDDEN_HOT],
 *   [Why.HOT], [Why.MEMORY], [Why.UNLOAD]), or the last load failed ([Why.RETRY]);
 * - the request is for another model file ([Why.MODEL]) or device choice ([Why.DEVICE]);
 * - the request needs more context than the model was loaded with ([Why.CTX]). A request that needs
 *   less runs on the loaded model and is held to its own context by the engine (NativeLlm.nativeGenerate).
 *
 * A new thread count (the phone warmed up or cooled down) is set on the loaded model ([Engine.setThreads]);
 * only an engine that cannot do that loads it again ([Why.THREADS]). The idle release comes
 * [ThermalPolicy.idleMs] after the end of the last request of any feature ([finished], [idleDelay],
 * [releaseIfIdle]); the caller's clock must count deep sleep (SystemClock.elapsedRealtime).
 *
 * Pure, so tests drive it with a fake engine and clock. Used on LlmService's worker thread only.
 */
internal class ModelKeeper(private val engine: Engine) {
    /** The native engine, behind an interface for the tests. */
    interface Engine {
        /** Loads the model; 0 when it did not load. */
        fun load(path: String, device: Int, nCtx: Int, threads: Int): Long

        /** Sets the threads of the next run on the loaded model; false when the engine cannot (it loads again). */
        fun setThreads(handle: Long, threads: Int): Boolean

        fun release(handle: Long)
    }

    /** Why the model was loaded, or released, as the debug log names it ([logName]). */
    enum class Why {
        /** Nothing was loaded before in this process. */
        FIRST,
        /** The request needs more context than the loaded model has. */
        CTX,
        /** Another model file. */
        MODEL,
        /** Another device choice (NPU, GPU, CPU, auto). */
        DEVICE,
        /**
         * A new thread count the engine could not set on the loaded model: a library without
         * NativeLlm.nativeSetThreads. Only a guard: every supported library (version 5) has it.
         */
        THREADS,
        /** The last load failed: this one tries again. */
        RETRY,
        /** Released after the idle time without a request. */
        IDLE,
        /** Released when the keyboard hid on a hot phone (ThermalPolicy.unloadWhenHidden). */
        HIDDEN_HOT,
        /** Released because the phone got too hot (ThermalPolicy.tooHot). */
        HOT,
        /** Released because the phone ran low on memory ([lowOnMemory]), or the process was cached ([releasesOnTrim]). */
        MEMORY,
        /** Released because a page asked (a model chosen, deleted or downloaded). */
        UNLOAD,
        ;

        val logName: String get() = name.lowercase()

        companion object {
            fun ofLogName(name: String?): Why? = entries.firstOrNull { it.logName == name }
        }
    }

    /** What [ensure] did. */
    sealed interface Result {
        /** The model was loaded as the request needs (its threads set when they changed): no load. */
        data object Kept : Result

        /** The model was loaded, for [why]. */
        data class Loaded(val why: Why) : Result

        /** The model did not load ([why]: what the load was for). */
        data class Failed(val why: Why) : Result
    }

    private data class Model(val handle: Long, val path: String, val device: Int, val nCtx: Int, val threads: Int)

    private var model: Model? = null
    /** Why nothing is loaded now; null before the first load. */
    private var released: Why? = null
    /** When the last request ended (the caller's clock), or null before the first. */
    private var lastEnd: Long? = null

    /** The loaded model's engine handle, or 0. */
    val handle: Long get() = model?.handle ?: 0L

    /** The context the model is loaded with, or 0. */
    val context: Int get() = model?.nCtx ?: 0

    /**
     * Makes the model ready for a request: [path] on [device] with at least [nCtx] context, running on
     * [threads]. Loads it only when needed (see the class), calling [onLoading] with the reason first.
     */
    fun ensure(path: String, device: Int, nCtx: Int, threads: Int, onLoading: (Why) -> Unit = {}): Result {
        val now = model
        val why = when {
            now == null -> released ?: Why.FIRST
            now.path != path -> Why.MODEL
            now.device != device -> Why.DEVICE
            nCtx > now.nCtx -> Why.CTX
            else -> null
        }
        val reason = if (now != null && why == null) {
            if (now.threads == threads) return Result.Kept
            if (engine.setThreads(now.handle, threads)) {
                model = now.copy(threads = threads)
                return Result.Kept
            }
            Why.THREADS
        } else {
            why ?: Why.FIRST
        }
        release(reason)
        onLoading(reason)
        val h = engine.load(path, device, nCtx, threads)
        if (h == 0L) {
            released = Why.RETRY
            return Result.Failed(reason)
        }
        model = Model(h, path, device, nCtx, threads)
        released = null
        return Result.Loaded(reason)
    }

    /** A request ended at [now]: the idle time counts from here. */
    fun finished(now: Long) {
        lastEnd = now
    }

    /**
     * How long from [now] until the idle release at thermal [status] ([ThermalPolicy.idleMs] after the
     * last request's end): 0 when it is due, null when nothing is loaded.
     */
    fun idleDelay(now: Long, status: Int): Long? {
        if (model == null) return null
        val end = lastEnd ?: now
        return (end + ThermalPolicy.idleMs(status) - now).coerceAtLeast(0L)
    }

    /**
     * Releases the model when its idle time at [status] is over: returns why ([Why.IDLE], or [Why.HOT]
     * on a hot phone), or null when it is not over or nothing is loaded.
     */
    fun releaseIfIdle(now: Long, status: Int): Why? {
        if (idleDelay(now, status) != 0L) return null
        val why = if (ThermalPolicy.tooHot(status)) Why.HOT else Why.IDLE
        return why.takeIf { release(it) }
    }

    /** Frees the model now, for [why]; false when nothing was loaded. */
    fun release(why: Why): Boolean {
        val m = model ?: return false
        model = null
        released = why
        engine.release(m.handle)
        return true
    }

    /** The phone's memory, as ActivityManager.getMemoryInfo reports it (availMem, threshold, lowMemory). */
    data class Memory(val available: Long, val threshold: Long, val low: Boolean)

    companion object {
        /**
         * How close free memory may come to the system's low-memory [Memory.threshold] before the model
         * goes. At the threshold the system starts killing cached apps (the model process is bound by
         * the keyboard, so the user's recent apps go first), and each run of the model allocates on top
         * of its weights and KV cache: compute buffers and the prompt batch, about 100-200 MB for Gemma 4
         * E4B at 2048 tokens. With less than this margin left, the next run would push the phone under
         * the threshold, so the model's gigabytes go back now instead. A phone with normal headroom (a
         * gigabyte or more above the threshold) never comes near it. To be tuned from real logs:
         * llm_load records the headroom ([headroomMb]).
         *
         * On a CPU run the weights are mmap'd from the model file, and availMem may count their pages
         * as free page cache (the system can drop and read them again), so the headroom can look larger
         * than what the phone can give without slowing the model down.
         */
        const val LOW_MEMORY_MARGIN = 256L * 1024 * 1024

        /** Whether [memory] is low enough to release the model (#645): the system says so, or within [LOW_MEMORY_MARGIN]. */
        fun lowOnMemory(memory: Memory): Boolean = memory.low || memory.available < memory.threshold + LOW_MEMORY_MARGIN

        /** The step of [headroomMb], in MB. */
        const val HEADROOM_STEP_MB = 256
        /** The largest [headroomMb]: more is reported as this. */
        const val HEADROOM_MAX_MB = 4096

        /**
         * Free memory above the threshold (availMem - threshold), coarse for the debug log (#645): in
         * MB, rounded down to [HEADROOM_STEP_MB] (0, 256, 512...), at most [HEADROOM_MAX_MB].
         */
        fun headroomMb(memory: Memory): Int {
            val mb = ((memory.available - memory.threshold) / (1024 * 1024)).coerceIn(0L, HEADROOM_MAX_MB.toLong()).toInt()
            return mb / HEADROOM_STEP_MB * HEADROOM_STEP_MB
        }

        /**
         * Whether onTrimMemory at [level] frees the model at once: the process is in the cached list
         * (BACKGROUND and above), or, on a phone that still sends them, memory runs low (RUNNING_LOW,
         * RUNNING_CRITICAL). The model runs on Android 14 and newer only (NativeLlm.ensureLoaded), which
         * send only UI_HIDDEN and BACKGROUND, and BACKGROUND only once the process is cached, which it
         * is not while a keyboard is bound to it. So low memory is caught by LlmService's own memory
         * check ([lowOnMemory]), not here. The model process has no UI, so UI_HIDDEN keeps it.
         */
        @Suppress("DEPRECATION") // the RUNNING_* levels: deprecated, and not sent from Android 14 on
        fun releasesOnTrim(level: Int): Boolean =
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
    }
}
