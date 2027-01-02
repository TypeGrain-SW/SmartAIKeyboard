package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.util.PriorityQueue

/** A thread that runs when the test says so, with a clock of its own. */
internal class FakeWorker : OwnSpeech.Worker {
    private class Later(val at: Long, val task: () -> Unit)

    private val tasks = ArrayDeque<() -> Unit>()
    private val later = PriorityQueue<Later>(compareBy { it.at })
    var now = 0L
        private set
    val waiting get() = tasks.size

    override fun post(task: () -> Unit) {
        tasks += task
    }

    override fun after(delayMs: Long, task: () -> Unit): () -> Unit {
        val entry = Later(now + delayMs, task)
        later += entry
        return { later -= entry }
    }

    /** Runs the next task. */
    fun step() = tasks.removeFirst()()

    /** Runs all that is there. */
    fun run() {
        while (tasks.isNotEmpty()) step()
    }

    fun pass(ms: Long) {
        val end = now + ms
        run()
        while (later.isNotEmpty() && later.peek()!!.at <= end) {
            val next = later.remove()
            now = next.at
            next.task()
            run()
        }
        now = end
    }
}

/** Loads fake models; any sound but silence is speech to them. */
internal class FakeLoader : ModelLoader {
    var library = true
    var loadError: Throwable? = null
    var recognizeError: Throwable? = null
    var loads = 0
    var loadedNow = 0
    var openStreams = 0

    /** So many blocks of speech the live model hears before it has a text for them. */
    var textAfter = 0

    /** The live model has no new word after this many: as with a TV that it makes nothing more of. */
    var lastWord = Int.MAX_VALUE

    /** Blocks the live model has recognized. */
    var blocks = 0
    val names = mutableListOf<String>()

    /** What the model after a pause gets, piece by piece, and what it answers; "piece 1" and so on when empty. */
    val pieces = mutableListOf<FloatArray>()
    val answers = ArrayDeque<String>()
    var whileRecognizing: () -> Unit = {}

    /** While the live model makes its last text of a piece. */
    var whileFinishing: () -> Unit = {}

    /** How sure the detector is of loud sound. */
    var sure = 0.9f
    val hints = mutableListOf<List<String>>()
    val languages = mutableListOf<String>()

    override fun hasLibrary(model: OwnModel) = library

    override fun load(model: OwnModel): LoadedModel {
        loadError?.let { throw it }
        loads++
        loadedNow++
        names += model.name
        return if (model.kind == OwnModel.Kind.LIVE) Live() else AfterPause()
    }

    private inner class Live : AfterPause(), LiveModel {
        override fun open(language: String, hints: Hints): LiveStream {
            languages += language
            this@FakeLoader.hints += hints.words
            openStreams++
            return Stream()
        }
    }

    /** One more word for each block of speech; a pause after a second of silence. */
    private inner class Stream : LiveStream {
        private var words = 0
        private var silence = 0

        /** As TinyASR's: once finished it hears nothing any more, also after [next]. */
        private var isFinished = false

        override fun accept(samples: FloatArray): String {
            recognizeError?.let { throw it }
            blocks++
            whileRecognizing()
            if (isFinished) return ""
            if (Level.peak(samples) > 0.1f) {
                words = minOf(words + 1, lastWord)
                silence = 0
            } else {
                silence++
            }
            return if (words <= textAfter) "" else (1..words).joinToString(" ") { "w$it" }
        }

        override fun isPause() = silence >= 10

        override fun finish(): String {
            isFinished = true
            whileFinishing()
            return (1..words).joinToString(" ") { "w$it" }
        }

        override fun next() {
            words = 0
            silence = 0
        }

        override fun release() {
            openStreams--
        }
    }

    private open inner class AfterPause : PauseModel {
        override val detector = object : SpeechDetector {
            override fun speech(window: FloatArray) = if (Level.peak(window) > 0.1f) sure else 0.02f // as it says of a quiet room
            override fun reset() = Unit
        }

        override fun recognize(samples: FloatArray, language: String, hints: Hints): String {
            pieces += samples
            languages += language
            this@FakeLoader.hints += hints.words
            whileRecognizing()
            recognizeError?.let { throw it }
            return answers.removeFirstOrNull() ?: "piece ${pieces.size}"
        }

        override fun release() {
            loadedNow--
        }
    }
}

internal object Sound {
    fun speech(ms: Int, loud: Float = 0.3f) = FloatArray(ms * SAMPLE_RATE / 1000) { if (it % 2 == 0) loud else -loud }

    /** Nothing but zeros, as from a microphone that another app has. */
    fun silence(ms: Int) = FloatArray(ms * SAMPLE_RATE / 1000)

    /** A quiet room. */
    fun room(ms: Int) = speech(ms, loud = 0.0005f)
}

internal fun model(folder: File, kind: OwnModel.Kind, name: String = "test"): OwnModel {
    val file = File(folder, "model").apply { writeText("x") }
    return OwnModel(name, kind, OwnModel.Parts.Tiny(file, file), memoryMb = 400, phoneMb = 3000)
}
