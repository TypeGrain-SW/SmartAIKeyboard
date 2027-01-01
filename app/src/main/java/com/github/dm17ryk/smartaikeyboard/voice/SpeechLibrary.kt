package com.github.dm17ryk.smartaikeyboard.voice

import android.os.Build
import android.util.Log
import dalvik.system.BaseDexClassLoader

/**
 * A library of Typegrain's own speech recognition, for arm64 only. [shared] is sherpa-onnx with ONNX Runtime
 * inside (#996), about 25 MB; [light] is TinyASR (#1198), about 1 MB. Each is loaded by its first [load] and never
 * before: nothing at the keyboard's start asks for it, so a user who does not use own recognition pays neither time
 * nor memory.
 *
 * Whatever goes wrong is an [Outcome], not a crash; the phone's own recognizer is used then. The outcome is
 * kept: Android loads a library once per process, and one that failed would only fail again.
 *
 * The classes of com.k2fsa.sherpa.onnx load the library themselves when they are first touched, without this
 * care: use them only after [load] answered [Outcome.READY].
 */
class SpeechLibrary internal constructor(
    private val processors: () -> Array<String>,
    private val isInstalled: () -> Boolean,
    private val loadIt: () -> Unit,
) {
    enum class Outcome {
        READY,

        /** The library is built for arm64 only; this phone has another processor. */
        WRONG_PROCESSOR,

        /** The app was installed without the file: a 32-bit install, or a build without it. */
        MISSING,

        /** The file is there and Android could not load it. */
        FAILED,
    }

    /** What the first [load] answered; null while nobody has asked for the library. */
    @Volatile
    var outcome: Outcome? = null
        private set

    /**
     * Loads the library the first time, and says at once what came of it every time after. The first time
     * reads the whole file: call it off the main thread. Two threads at once wait for one load.
     */
    fun load(): Outcome = outcome ?: synchronized(this) {
        outcome ?: tryLoad().also { outcome = it }
    }

    /** Why this phone cannot have the library, as far as that is known without loading it; null when nothing speaks against it. */
    fun unfit(): Outcome? = outcome?.takeIf { it != Outcome.READY } ?: when {
        PROCESSOR !in processors() -> Outcome.WRONG_PROCESSOR
        !isInstalled() -> Outcome.MISSING
        else -> null
    }

    private fun tryLoad(): Outcome {
        unfit()?.let { return it }
        return try {
            loadIt()
            Outcome.READY
        } catch (e: LinkageError) {
            failed(e)
        } catch (e: SecurityException) {
            failed(e)
        }
    }

    private fun failed(e: Throwable): Outcome {
        Log.w(TAG, "The speech library could not be loaded", e)
        return Outcome.FAILED
    }

    companion object {
        private const val TAG = "SpeechLibrary"
        private const val PROCESSOR = "arm64-v8a"
        private const val SHERPA = "sherpa-onnx-jni"
        private const val TINY = "typegrain_tinyasr"

        /** sherpa-onnx, the one of this process. */
        val shared = ofThisPhone()

        /** TinyASR, the one of this process. */
        val light = ofThisPhone(TINY)

        internal fun ofThisPhone(name: String = SHERPA) = SpeechLibrary(
            processors = { Build.SUPPORTED_64_BIT_ABIS },
            isInstalled = {
                // Looks where System.loadLibrary looks. Another class loader cannot be asked: then the load says it.
                val loader = SpeechLibrary::class.java.classLoader
                loader !is BaseDexClassLoader || loader.findLibrary(name) != null
            },
            loadIt = { System.loadLibrary(name) },
        )
    }
}
