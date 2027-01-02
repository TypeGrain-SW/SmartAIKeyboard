package com.github.dm17ryk.smartaikeyboard.voice

/** A clock the test moves on: tasks run in the order of their time. */
class FakeVoiceTimer : VoiceTimer {
    private class Task(val at: Long, val order: Int, val run: () -> Unit)

    private val tasks = mutableListOf<Task>()
    private var order = 0
    private var time = 0L

    /** How many tasks still wait. */
    val waiting: Int get() = tasks.size

    override fun now(): Long = time

    override fun after(delayMs: Long, task: () -> Unit): () -> Unit {
        val t = Task(time + delayMs, order++, task)
        tasks += t
        return { tasks -= t }
    }

    fun advance(ms: Long) {
        val until = time + ms
        while (true) {
            val next = tasks.filter { it.at <= until }.minWithOrNull(compareBy({ it.at }, { it.order })) ?: break
            tasks -= next
            time = next.at
            next.run()
        }
        time = until
    }
}

/** A phone whose recognizers the test plays: what they have, and what they answer. */
class FakeSpeechService(vararg sources: SpeechSource) : SpeechService {
    val present = sources.toMutableSet()
    override var setup: Any = Unit

    /** False: an Android that has no such question (before 13). */
    var canAsk = true

    /** Who listens, whatever is opened. */
    var recognizer: Recognizer = Recognizer.Phone()

    override fun recognizer(source: SpeechSource, language: String) = recognizer

    /** The questions still open, by who asks. */
    val questions = mutableListOf<(SupportAnswer) -> Unit>()
    /** Who was asked, in order. */
    val asked = mutableListOf<SpeechSource>()
    var released = 0
    val opened = mutableListOf<FakeRecognition>()

    val recognition: FakeRecognition get() = opened.last()

    /** What was asked to be downloaded; [canDownload] false: the service cannot be asked. */
    val downloads = mutableListOf<Pair<SpeechSource, String>>()
    var canDownload = true

    /** How the last download asked for goes, told by the test. */
    var downloadReport: (DownloadReport) -> Unit = {}

    override fun download(source: SpeechSource, language: String, report: (DownloadReport) -> Unit): Boolean {
        if (canDownload) downloads += source to language
        downloadReport = report
        return canDownload
    }

    override fun available(source: SpeechSource) = source in present

    override fun askSupport(source: SpeechSource, language: String, answer: (SupportAnswer) -> Unit): (() -> Unit)? {
        if (!canAsk) return null
        questions += answer
        asked += source
        return { released++ }
    }

    override fun open(source: SpeechSource): SpeechRecognition? =
        if (source in present) FakeRecognition(source).also { opened += it } else null
}

/** One recognizer; the test speaks through [listener], also a late one through [listeners]. */
class FakeRecognition(val source: SpeechSource) : SpeechRecognition {
    val calls = mutableListOf<String>()
    val listeners = mutableListOf<SpeechRecognition.Listener>()
    val listener: SpeechRecognition.Listener get() = listeners.last()

    override fun start(language: String, listener: SpeechRecognition.Listener) {
        calls += "start $language"
        listeners += listener
    }

    override fun stop() { calls += "stop" }
    override fun cancel() { calls += "cancel" }
    override fun close() { calls += "close" }
}
