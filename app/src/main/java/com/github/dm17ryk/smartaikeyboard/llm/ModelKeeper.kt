package com.github.dm17ryk.smartaikeyboard.llm

import android.content.ComponentCallbacks2

/**
 * The model LlmService keeps loaded (#645): whether a request needs it loaded again and why, and when
 * it is released. Loading takes seconds, so the model stays loaded across features (Translate, the
 * one-tap fixes, the panel, Draw me) and keyboard hides, and is loaded again only when:
 *
 * - nothing is loaded: the first request, or the model was released ([Why.IDLE], [Why.HIDDEN_HOT],
 *   [Why.HOT], [Why.MEMORY], [Why.UNLOAD]);
 * - the request is for another model file ([Why.MODEL]) or device choice ([Why.DEVICE]);
 * - the request needs more context than the model was loaded with ([Why.CTX]). A request that needs
 *   less runs on the loaded model and is held to its own context by the engine (NativeLlm.nativeGenerate).
 *
 * A new thread count (the phone warmed up or cooled down) is set on the loaded model ([Engine.setThreads]),
 * never by a reload. The idle release comes [ThermalPolicy.idleMs] after the end of the last request
 * of any feature ([finished], [idleDelay], [releaseIfIdle]).
 *
 * Pure, so tests drive it with a fake engine and clock. Used on LlmService's worker thread only.
 */
internal class ModelKeeper(private val engine: Engine) {
    /** The native engine, behind an interface for the tests. */
    interface Engine {
        /** Loads the model; 0 when it did not load. */
        fun load(path: String, device: Int, nCtx: Int, threads: Int): Long

        /** Sets the threads of the next run on the loaded model. */
        fun setThreads(handle: Long, threads: Int)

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
        /** Released after the idle time without a request. */
        IDLE,
        /** Released when the keyboard hid on a hot phone (ThermalPolicy.unloadWhenHidden). */
        HIDDEN_HOT,
        /** Released because the phone got too hot (ThermalPolicy.tooHot). */
        HOT,
        /** Released because the phone ran low on memory (onTrimMemory, [releasesOnTrim]). */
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
        if (now != null && why == null) {
            if (now.threads != threads) {
                engine.setThreads(now.handle, threads)
                model = now.copy(threads = threads)
            }
            return Result.Kept
        }
        val reason = why ?: Why.FIRST
        release(reason)
        onLoading(reason)
        val h = engine.load(path, device, nCtx, threads)
        if (h == 0L) return Result.Failed(reason)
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

    companion object {
        /**
         * Whether onTrimMemory at [level] frees the model at once: the phone runs low on memory
         * (RUNNING_LOW, RUNNING_CRITICAL) or the process is in the background list (BACKGROUND and
         * above). Android 14 sends only UI_HIDDEN and BACKGROUND; the model process has no UI, so
         * UI_HIDDEN keeps it.
         */
        @Suppress("DEPRECATION") // the RUNNING_* levels: still sent before Android 14
        fun releasesOnTrim(level: Int): Boolean =
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
    }
}
