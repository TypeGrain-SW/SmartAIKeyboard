package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The light models (#1198) against a made-up library: what it is asked for, and that all it made is freed. */
class TinyLoaderTest {
    private class FakeAsr : TinyAsr {
        val calls = mutableListOf<String>()
        val alive = mutableSetOf<Long>()
        var failing = setOf<String>()
        var chance = 0.9f
        var text: String? = " Привет, мир."
        private var last = 0L

        private fun make(what: String): Long = if (what.substringBefore(' ') in failing) 0 else (++last).also { calls += what; alive += it }

        override fun load(recognizer: String, detector: String) = make("load ${File(recognizer).name} ${File(detector).name}")
        override fun openRecording(model: Long, language: String, words: List<String>) = make("recording $language $words")
        override fun recognize(recording: Long, samples: FloatArray): String? {
            assertTrue(recording in alive)
            return text
        }
        override fun openLive(model: Long, language: String, words: List<String>, isSparing: Boolean) =
            make("live $language $words${if (isSparing) " sparing" else ""}").also { quiet = 0; isOpen = false }

        /** The next answers; without any, one word for speech, and [text] fixed after half a second of silence. */
        val changes = ArrayDeque<LiveChange>()
        private var quiet = 0
        private var isOpen = false

        override fun push(live: Long, samples: FloatArray): LiveChange? {
            assertTrue(live in alive)
            changes.removeFirstOrNull()?.let { return it }
            quiet = if (Level.peak(samples) > 0.1f) 0 else quiet + 1
            return when {
                quiet == 0 -> LiveChange("", if (isOpen) null else " Привет").also { isOpen = true }
                quiet == 5 && isOpen -> finish(live)
                else -> LiveChange("", null)
            }
        }

        override fun finish(live: Long): LiveChange? {
            assertTrue(live in alive)
            return if (isOpen) text?.let { LiveChange(it, "") }.also { isOpen = false } else LiveChange("", null)
        }

        override fun openDetector(model: Long) = make("detector")
        override fun speech(detector: Long, window: FloatArray): Float {
            assertTrue(detector in alive)
            return if (Level.peak(window) > 0.1f) chance else minOf(chance, 0.02f)
        }
        override fun free(id: Long) {
            assertTrue("freed twice", alive.remove(id))
        }
    }

    private val asr = FakeAsr()
    private val loader = TinyLoader({ true }, { asr })
    private val hebrew = OwnModel.tinyHebrew(File("x"))

    private fun load(model: OwnModel = hebrew) = loader.load(model) as PauseModel

    @Test
    fun `each piece is recognized in its language, with the user's words, and freed`() {
        val model = load(OwnModel.tiny(File("x")))
        assertEquals(" Привет, мир.", model.recognize(FloatArray(5), "ru", Hints(listOf("Кочамо"))))
        model.recognize(FloatArray(5), "en", Hints())
        assertEquals(listOf("load en-ru-uk.tzf silero_vad.onnx", "recording ru [Кочамо]", "recording en []"), asr.calls)
        assertEquals("only the model", 1, asr.alive.size)
        model.release()
        assertEquals(emptySet<Long>(), asr.alive)
    }

    @Test
    fun `the detector forgets what it heard with each listening`() {
        val model = load(hebrew)
        model.detector.reset()
        model.detector.speech(FloatArray(SpeechDetector.WINDOW))
        model.detector.speech(FloatArray(SpeechDetector.WINDOW))
        model.detector.reset()
        model.detector.speech(FloatArray(SpeechDetector.WINDOW))
        assertEquals(listOf("detector", "detector"), asr.calls.drop(1))
        model.release()
        assertEquals(emptySet<Long>(), asr.alive)
    }

    @Test
    fun `what the library cannot do is an error, and nothing stays behind`() {
        asr.failing = setOf("load")
        assertThrows(IllegalStateException::class.java) { load() }
        asr.failing = setOf("recording", "detector")
        val model = load()
        assertThrows(IllegalStateException::class.java) { model.recognize(FloatArray(5), "xx", Hints()) }
        assertThrows(IllegalStateException::class.java) { model.detector.speech(FloatArray(SpeechDetector.WINDOW)) }
        asr.failing = emptySet()
        asr.text = null
        assertThrows(IllegalStateException::class.java) { model.recognize(FloatArray(5), "he", Hints()) }
        asr.chance = -1f
        assertThrows(IllegalStateException::class.java) { model.detector.speech(FloatArray(SpeechDetector.WINDOW)) }
        model.release()
        assertEquals(emptySet<Long>(), asr.alive)
    }

    private fun open(vararg changes: LiveChange): LiveStream {
        asr.changes += changes
        return (load(OwnModel.tiny(File("x"))) as LiveModel).open("ru", Hints())
    }

    private fun LiveStream.next(count: Int) = List(count) { accept(FloatArray(1600)) to isPause() }

    @Test
    fun `live words may change until they are fixed, and the piece ends with no open ones`() {
        val stream = open(
            LiveChange("", " При"), LiveChange("", null), LiveChange("", " Привет, мир. Как"),
            LiveChange(" Привет, мир.", " Как"), LiveChange(" Как дела?", ""), LiveChange("", null),
        )
        assertEquals(
            listOf("При", "При", "Привет, мир. Как", "Привет, мир. Как", "Привет, мир. Как дела?").map { it to (it.endsWith("?")) },
            stream.next(5),
        )
        stream.next()
        assertEquals("" to false, stream.next(1).single())
    }

    @Test
    fun `words taken back for a moment are no pause, and for a second they are`() {
        val stream = open(LiveChange("", " Да"), LiveChange("", ""), LiveChange("", " Дом"), LiveChange("", ""))
        assertEquals(listOf(false, false, false, false), stream.next(4).map { it.second })
        assertEquals(List(9) { false } + true, stream.next(10).map { it.second })
        stream.next()
        assertEquals("silence alone is none", List(20) { false }, stream.next(20).map { it.second })
    }

    @Test
    fun `the sparing way is for Hebrew only, and live text and whole pieces share one model`() {
        for ((model, language) in listOf(OwnModel.tiny(File("x")) to "ru", hebrew to "he")) {
            val loaded = loader.load(model) as LiveModel
            loaded.open(language, Hints(listOf("Anna"))).release()
            loaded.recognize(FloatArray(5), language, Hints())
            loaded.release()
        }
        assertEquals(listOf("live ru [Anna]", "live he [Anna] sparing"), asr.calls.filter { it.startsWith("live") })
        assertEquals(2, asr.calls.count { it.startsWith("load") })
        assertEquals(emptySet<Long>(), asr.alive)
    }

    @Test
    fun `the library's answer is the fixed words, and the open ones only when they changed`() {
        fun change(text: String) = NativeTinyAsr.change(text.toByteArray()).let { it.fixed to it.open }
        assertEquals("" to null, change(""))
        assertEquals(" שלום." to null, change(" שלום."))
        assertEquals("" to " Да", change("\u0000 Да"))
        assertEquals(" Да." to "", change(" Да.\u0000"))
    }

    @Test
    fun `without the library nothing is loaded`() {
        val none = TinyLoader({ false }, { error("touched") })
        assertFalse(none.hasLibrary(hebrew))
    }

    @Test
    fun `from sound to text through the engine, and an error ends only the listening`() {
        val worker = FakeWorker()
        val events = mutableListOf<SpeechEvent>()
        val sherpa = FakeLoader().apply { library = false }
        val engine = OwnSpeech(EachByItsLibrary(sherpa, loader), worker, { it() }, { OwnSpeech.Memory(1_800, 400, smallPhone = true) }, { null })
        fun say() {
            val listening = engine.listen(hebrew, Hints(listOf("דנה")), "he") { events += it }
            for (sound in listOf(Sound.silence(600), Sound.speech(1_000), Sound.silence(1_200))) listening.feed(sound)
            listening.finish()
            worker.run()
        }
        say()
        assertEquals(listOf("Привет, мир."), events.filterIsInstance<SpeechEvent.Final>().map { it.text })
        assertEquals(SpeechEvent.Ended, events.last())
        assertTrue("the words are seen before", events.indexOfFirst { it is SpeechEvent.Live } in 0 until events.indexOfFirst { it is SpeechEvent.Final })
        assertTrue("live he [דנה] sparing" in asr.calls)
        asr.text = null
        say()
        assertEquals(SpeechEvent.Failed(Refusal.BROKEN), events.last())
        assertEquals("the model goes too", emptySet<Long>(), asr.alive)
        asr.text = "שלום"
        say()
        assertEquals(SpeechEvent.Ended, events.last())
        assertEquals("sherpa-onnx is not needed", 0, sherpa.loads)
    }
}
