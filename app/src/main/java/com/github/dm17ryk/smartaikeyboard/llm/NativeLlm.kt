package com.github.dm17ryk.smartaikeyboard.llm

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * The native engine (native/llm: llama.cpp on the Hexagon NPU, OpenCL GPU or CPU). Used only in the
 * ":llm" process (LlmService), so a driver crash or a memory kill never takes the keyboard down.
 */
object NativeLlm {
    /** Order matches tg::Device in native/llm/tg_engine.h. */
    enum class Device { AUTO, NPU, GPU, CPU }

    /** One generation's numbers, for the screen and the logs. */
    data class Stats(val promptTokens: Int, val outputTokens: Int, val promptMs: Long, val outputMs: Long) {
        val outputPerSecond get() = if (outputMs > 0) outputTokens * 1000.0 / outputMs else 0.0

        /**
         * Whether the answer stopped at its length limit, not at the model's own end. The engine
         * (tg_engine.cpp, generate) writes at most min([maxTokens], [contextTokens] - promptTokens)
         * tokens and does not count the end-of-text token, so an answer that reached that limit was cut
         * off. One that happened to end exactly there counts as cut too: the safe side.
         */
        fun cutOff(maxTokens: Int, contextTokens: Int): Boolean =
            outputTokens > 0 && outputTokens >= minOf(maxTokens, contextTokens - promptTokens)

        companion object {
            /** Parses nativeGenerate's "promptTokens outputTokens promptMs outputMs". */
            fun parse(line: String): Stats? {
                val n = line.trim().split(' ').mapNotNull { it.toLongOrNull() }
                return if (n.size == 4) Stats(n[0].toInt(), n[1].toInt(), n[2], n[3]) else null
            }
        }
    }

    /** Receives the answer as it is written; return false to stop. Bytes, because emoji do not survive JNI strings. */
    fun interface PieceCallback {
        fun onPiece(utf8: ByteArray): Boolean
    }

    private const val TAG = "TypegrainLlm"

    /**
     * CPU features the libraries are compiled for (native/llm/build.sh: -march=armv8.7a+fp16+dotprod+i8mm),
     * as /proc/cpuinfo names them. A core without them would die with SIGILL, which no catch can stop,
     * so such phones are told the model is unavailable instead. Every phone with a supported NPU
     * (Hexagon v73 and newer) has them.
     */
    internal val REQUIRED_CPU_FEATURES = setOf("fphp", "asimdhp", "asimddp", "atomics", "i8mm", "bf16")

    /** True when every core listed in [cpuinfo] (the text of /proc/cpuinfo) has [REQUIRED_CPU_FEATURES]. */
    internal fun cpuSupported(cpuinfo: String): Boolean {
        val cores = cpuinfo.lines()
            .filter { it.startsWith("Features") }
            .map { it.substringAfter(':').trim().split(Regex("\\s+")).toSet() }
        return cores.isNotEmpty() && cores.all { it.containsAll(REQUIRED_CPU_FEATURES) }
    }

    private fun readCpuinfo(): String = try {
        File("/proc/cpuinfo").readText()
    } catch (e: IOException) {
        Log.w(TAG, "Could not read /proc/cpuinfo", e)
        ""
    }

    /** Why this device cannot run the on-device model at all (#1126). */
    enum class Obstacle { OLD_ANDROID, NOT_ARM64, OLD_CPU }

    /**
     * Which of [ensureLoaded]'s conditions the device fails, in its order; null when it fails none, or
     * when [cpuinfo] lists no features: a processor that could not be read is not called too old.
     */
    internal fun obstacle(sdk: Int, abis: Array<out String>, cpuinfo: String): Obstacle? = when {
        sdk < 34 -> Obstacle.OLD_ANDROID
        !abis.contains("arm64-v8a") -> Obstacle.NOT_ARM64
        cpuinfo.lines().any { it.startsWith("Features") } && !cpuSupported(cpuinfo) -> Obstacle.OLD_CPU
        else -> null
    }

    private val ownObstacle by lazy { obstacle(Build.VERSION.SDK_INT, Build.SUPPORTED_64_BIT_ABIS.orEmpty(), readCpuinfo()) }

    /** Where [obstacle] looks; a test puts another device here. */
    internal var obstacleSource: (() -> Obstacle?)? = null

    /** This device's [Obstacle], from any process: no library is loaded to find it. */
    fun obstacle(): Obstacle? = obstacleSource.let { if (it != null) it() else ownObstacle }

    @Volatile private var loaded: Boolean? = null

    /**
     * Loads the libraries once. False on phones that cannot run them: not arm64, older than Android 14
     * (the libraries target API 34), a CPU without the features they are built for, or a build without
     * them (an emulator).
     */
    @Synchronized
    fun ensureLoaded(context: Context): Boolean {
        loaded?.let { return it }
        val ok = Build.VERSION.SDK_INT >= 34 && Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a") &&
            cpuSupported(readCpuinfo()) && try {
            System.loadLibrary("typegrain_llm")
            nativeInit(context.applicationInfo.nativeLibraryDir)
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "The on-device model libraries are not available", e)
            false
        }
        loaded = ok
        return ok
    }

    external fun nativeInit(nativeLibDir: String)
    external fun nativeDevices(): String
    external fun nativeLoad(path: String, device: Int, nCtx: Int, nThreads: Int): Long
    external fun nativeLastError(): String
    external fun nativeUsedDevice(handle: Long): String
    /**
     * Streams one answer. [nCtx] is the request's own context, prompt and answer together (at most the
     * loaded one; 0: the loaded one), so a model loaded with a larger context for another request still
     * holds this one to its own (#645).
     */
    external fun nativeGenerate(
        handle: Long, prompt: ByteArray, maxTokens: Int, nCtx: Int, temperature: Float, topP: Float, seed: Int, callback: PieceCallback,
    ): String?
    /**
     * Sets the threads of the next nativeGenerate on the loaded model, with no reload (#645). Worker
     * thread only. Every supported library (version 5) has it; should one not, the call throws
     * UnsatisfiedLinkError and LlmService loads the model again instead.
     */
    external fun nativeSetThreads(handle: Long, nThreads: Int)
    /** Sets the engine's stop flag: a running nativeGenerate stops at its next check. It stays set until [nativeResetCancel]. */
    external fun nativeCancel(handle: Long)
    /** Clears the stop flag before a request starts; nativeGenerate never clears it itself. */
    external fun nativeResetCancel(handle: Long)
    external fun nativeRelease(handle: Long)
}

/**
 * What LlmService uses of the engine: [NativeLlm] on the phone ([REAL]); a fake in the tests, which have
 * no native library (#645). Each call is the NativeLlm one of the same name.
 */
internal interface LlmNative {
    fun ensureLoaded(context: Context): Boolean
    fun devices(): String
    fun load(path: String, device: Int, nCtx: Int, threads: Int): Long
    fun lastError(): String
    fun usedDevice(handle: Long): String
    fun generate(
        handle: Long, prompt: ByteArray, maxTokens: Int, nCtx: Int, temperature: Float, topP: Float, seed: Int,
        callback: NativeLlm.PieceCallback,
    ): String?
    fun setThreads(handle: Long, threads: Int)
    fun cancel(handle: Long)
    fun resetCancel(handle: Long)
    fun release(handle: Long)

    companion object {
        val REAL: LlmNative = object : LlmNative {
            override fun ensureLoaded(context: Context) = NativeLlm.ensureLoaded(context)
            override fun devices() = NativeLlm.nativeDevices()
            override fun load(path: String, device: Int, nCtx: Int, threads: Int) = NativeLlm.nativeLoad(path, device, nCtx, threads)
            override fun lastError() = NativeLlm.nativeLastError()
            override fun usedDevice(handle: Long) = NativeLlm.nativeUsedDevice(handle)
            override fun generate(
                handle: Long, prompt: ByteArray, maxTokens: Int, nCtx: Int, temperature: Float, topP: Float, seed: Int,
                callback: NativeLlm.PieceCallback,
            ) = NativeLlm.nativeGenerate(handle, prompt, maxTokens, nCtx, temperature, topP, seed, callback)
            override fun setThreads(handle: Long, threads: Int) = NativeLlm.nativeSetThreads(handle, threads)
            override fun cancel(handle: Long) = NativeLlm.nativeCancel(handle)
            override fun resetCancel(handle: Long) = NativeLlm.nativeResetCancel(handle)
            override fun release(handle: Long) = NativeLlm.nativeRelease(handle)
        }
    }
}
