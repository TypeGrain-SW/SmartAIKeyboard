package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The engine's core (#998) with fake models: the order of events, cancel, unloading, errors, silence, long speech. */
class OwnSpeechTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val worker = FakeWorker()
    private val loader = FakeLoader()
    private var memory = OwnSpeech.Memory(total = 6000, free = 2000)
    private val speech = OwnSpeech(loader, worker, answers = { it() }, memory = { memory })
    private val told = mutableListOf<String>()

    private val afterPause by lazy { model(folder.root, OwnModel.Kind.AFTER_PAUSE) }
    private val live by lazy { model(folder.root, OwnModel.Kind.LIVE, "live") }

    private fun name(event: SpeechEvent) = when (event) {
        is SpeechEvent.Live -> "live ${event.text}"
        is SpeechEvent.Final -> "final ${event.text}"
        is SpeechEvent.Failed -> "failed ${event.why}"
        else -> event.toString()
    }

    private fun listen(model: OwnModel, hints: Hints = Hints()) = speech.listen(model, hints) { told += name(it) }

    private fun Listening.say(vararg sound: FloatArray) {
        for (part in sound) for (at in part.indices step 1600) feed(part.copyOfRange(at, minOf(at + 1600, part.size)))
        worker.run()
    }

    private fun Listening.finishNow() {
        finish()
        worker.run()
    }

    private fun assertTold(vararg events: String) = assertEquals(events.toList(), told)

    // ------------------------------------------------------------------ the order of events

    @Test
    fun `after a pause the text comes, and the next piece begins with the next speech`() {
        val listening = listen(afterPause)
        listening.say(Sound.silence(500), Sound.speech(1000))
        assertTold("Began")
        listening.say(Sound.silence(1000))
        assertTold("Began", "final piece 1")
        listening.say(Sound.speech(700))
        listening.finishNow()
        assertTold("Began", "final piece 1", "Began", "final piece 2", "Ended")
    }

    @Test
    fun `the model is let go of before its files go, also while someone speaks`() {
        val listening = listen(afterPause)
        listening.say(Sound.speech(1000))
        val loadedThen = mutableListOf<Int>()
        speech.free { loadedThen += loader.loadedNow }
        listening.feed(Sound.speech(100))
        worker.run()
        assertEquals(listOf(0), loadedThen)
        assertTold("Began", "failed NO_MODEL")
    }

    @Test
    fun `a listening that has not begun when the files go loads nothing`() {
        val gone = mutableListOf<Int>()
        speech.free { gone += loader.loads }
        listen(afterPause)
        worker.run()
        assertEquals(listOf(0), gone)
        assertEquals(0, loader.loads)
        assertTold("failed NO_MODEL")
    }

    @Test
    fun `live text grows, and is final at a pause`() {
        val listening = listen(live)
        listening.say(Sound.speech(200), Sound.silence(1000), Sound.speech(100))
        listening.finishNow()
        assertTold("Began", "live w1", "live w1 w2", "final w1 w2", "Began", "live w1", "final w1", "Ended")
        assertEquals("the stream is given back", 0, loader.openStreams)
    }

    @Test
    fun `sound that comes while the model loads is not lost`() {
        val listening = listen(afterPause)
        listening.feed(Sound.speech(1000))
        assertEquals(0, loader.loads)
        listening.finishNow()
        assertTold("Began", "final piece 1", "Ended")
    }

    @Test
    fun `sixteen bit samples and any length are the same sound`() {
        val listening = listen(afterPause)
        val sound = Sound.silence(300) + Sound.speech(900)
        var at = 0
        while (at < sound.size) {
            val part = ShortArray(333) { i -> ((sound.getOrNull(at + i) ?: 0f) * 32768).toInt().toShort() }
            listening.feed(part, minOf(333, sound.size - at))
            at += 333
        }
        listening.finishNow()
        assertTold("Began", "final piece 1", "Ended")
        assertEquals("evened out", Level.TARGET, Level.peak(loader.pieces.single()), 0.001f)
    }

    @Test
    fun `the caller may use its buffer again at once`() {
        val listening = listen(afterPause)
        val buffer = Sound.speech(1000)
        listening.feed(buffer)
        buffer.fill(0f)
        listening.finishNow()
        assertTold("Began", "final piece 1", "Ended")
    }

    @Test
    fun `a piece in which nothing is understood is a blank final`() {
        loader.answers += " "
        val listening = listen(afterPause)
        listening.say(Sound.speech(400))
        listening.finishNow()
        assertTold("Began", "final ", "Ended")
    }

    @Test
    fun `nothing is taken after the end`() {
        val listening = listen(afterPause)
        listening.finishNow()
        listening.say(Sound.speech(1000))
        listening.finishNow()
        assertTold("Ended")
    }

    // ------------------------------------------------------------------ silence and long speech

    @Test
    fun `silence is told once, and again after speech`() {
        for (model in listOf(afterPause, live)) {
            told.clear()
            val listening = listen(model)
            listening.say(Sound.silence(4900))
            assertTold()
            listening.say(Sound.silence(9000))
            assertTold("Silence")
            listening.say(Sound.speech(300), Sound.silence(8000))
            assertEquals(listOf("Silence", "Began"), told.take(2))
            assertEquals("${model.kind}", 2, told.count { it == "Silence" })
            listening.finishNow()
        }
        assertTrue("silence is never recognized", loader.pieces.size == 1)
    }

    @Test
    fun `very long speech comes in pieces, and none of it is lost`() {
        val listening = listen(afterPause)
        repeat(130) { listening.say(Sound.speech(1000)) }
        listening.finishNow()
        val longest = Pieces.MAX * SpeechDetector.WINDOW
        assertTrue(loader.pieces.all { it.size <= longest })
        val all = loader.pieces.sumOf { it.size }
        assertTrue("$all samples", all in 130 * SAMPLE_RATE until 130 * SAMPLE_RATE + SpeechDetector.WINDOW)
        assertEquals(told.count { it == "Began" }, told.count { it.startsWith("final") })
        assertEquals("Ended", told.last())
    }

    @Test
    fun `a phone that cannot keep up says so and holds no more sound`() {
        val listening = listen(afterPause)
        repeat(61) { listening.feed(Sound.speech(1000)) }
        val before = worker.waiting
        listening.feed(Sound.speech(1000))
        assertEquals("no more is taken", before, worker.waiting)
        worker.run()
        assertEquals("failed TOO_SLOW", told.last())
        assertEquals(1, told.count { it.startsWith("failed") })
    }

    // ------------------------------------------------------------------ cancel

    @Test
    fun `after a cancel nothing is told, whenever it comes`() {
        val sound = arrayOf(Sound.speech(1000), Sound.silence(1000), Sound.speech(500))
        var steps = 0
        while (true) {
            told.clear()
            val listening = listen(afterPause)
            for (part in sound) listening.feed(part)
            listening.finish()
            repeat(steps) { if (worker.waiting > 0) worker.step() }
            val isDone = worker.waiting == 0
            val before = told.size
            listening.cancel()
            listening.feed(Sound.speech(1000))
            listening.finish()
            worker.run()
            assertEquals("cancelled after $steps steps", before, told.size)
            if (isDone) break
            steps++
        }
        assertEquals("open, three sounds, finish", 5, steps)
    }

    @Test
    fun `a cancel while a piece is recognized drops its text`() {
        val listening = listen(afterPause)
        loader.whileRecognizing = { listening.cancel() }
        listening.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000))
        assertTold("Began")
        assertEquals("the rest is not recognized", 1, loader.pieces.size)
    }

    @Test
    fun `a cancel stops live recognition in the middle of a long sound`() {
        val listening = listen(live)
        loader.whileRecognizing = { if (loader.blocks == 3) listening.cancel() }
        listening.feed(Sound.speech(20_000))
        listening.finish()
        worker.run()
        assertEquals("of 200", 3, loader.blocks)
        assertEquals(0, loader.openStreams)
    }

    @Test
    fun `a cancel from inside an event is the end`() {
        var listening: Listening? = null
        listening = speech.listen(live) {
            told += name(it)
            listening?.cancel()
        }
        listening.say(Sound.speech(1000))
        assertTold("Began")
        assertEquals(0, loader.openStreams)
    }

    @Test
    fun `a new listening ends the one before and uses the same model`() {
        val first = listen(afterPause)
        first.feed(Sound.speech(1000))
        val second = speech.listen(afterPause) { told += "second ${name(it)}" }
        second.say(Sound.speech(1000))
        second.finishNow()
        assertTold("second Began", "second final piece 1", "second Ended")
        assertEquals(1, loader.loads)
    }

    // ------------------------------------------------------------------ loading and unloading

    private fun useOnce(model: OwnModel = afterPause) = listen(model).finishNow()

    @Test
    fun `the model stays for a while after its last use, then goes`() {
        useOnce()
        worker.pass(OwnSpeech.KEEP_MS - 1)
        assertEquals(1, loader.loadedNow)
        useOnce()
        assertEquals("not loaded again", 1, loader.loads)
        worker.pass(OwnSpeech.KEEP_MS - 1)
        assertEquals("the time counts from the last use", 1, loader.loadedNow)
        worker.pass(1)
        assertEquals(0, loader.loadedNow)
        useOnce()
        assertEquals(2, loader.loads)
    }

    @Test
    fun `it is not unloaded while somebody speaks`() {
        val listening = listen(afterPause)
        worker.pass(OwnSpeech.KEEP_MS * 2)
        speech.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        worker.run()
        assertEquals(1, loader.loadedNow)
        listening.say(Sound.speech(500))
        listening.finishNow()
        assertTold("Began", "final piece 1", "Ended")
        assertEquals("but right after it", 0, loader.loadedNow)
    }

    @Test
    fun `a listening cancelled before it began leaves no second clock running`() {
        useOnce()
        worker.pass(OwnSpeech.LOOK_MS)
        listen(afterPause).cancel()
        worker.run()
        val listening = listen(afterPause)
        worker.run()
        memory = memory.copy(short = true)
        worker.pass(OwnSpeech.KEEP_MS * 2)
        assertEquals("somebody speaks", 1, loader.loadedNow)
        told.clear()
        listening.say(Sound.speech(500))
        listening.finishNow()
        assertTold("Began", "final piece 1", "Ended")
    }

    @Test
    fun `it goes at once when memory is short`() {
        useOnce()
        speech.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        worker.run()
        assertEquals("the keyboard hid: no reason", 1, loader.loadedNow)
        speech.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        worker.run()
        assertEquals(0, loader.loadedNow)
        useOnce()
        memory = memory.copy(short = true)
        worker.pass(OwnSpeech.LOOK_MS)
        assertEquals("seen without being told", 0, loader.loadedNow)
    }

    @Test
    fun `another model takes the place of the first`() {
        useOnce(afterPause)
        useOnce(live)
        assertEquals(listOf("test", "live"), loader.names)
        assertEquals(1, loader.loadedNow)
    }

    @Test
    fun `a cancel while the model loads leaves it for the next time`() {
        val listening = listen(afterPause)
        listening.cancel()
        worker.run()
        assertEquals("cancelled before it began to load", 0, loader.loads)
        useOnce()
        worker.pass(OwnSpeech.KEEP_MS)
        assertEquals(0, loader.loadedNow)
    }

    // ------------------------------------------------------------------ what goes wrong

    @Test
    fun `a phone that cannot use it gets the reason, and no model is loaded`() {
        fun refused(): Refusal? {
            told.clear()
            useOnce()
            assertEquals("${told}", 1, told.size)
            return speech.refusal(afterPause).also { assertEquals(0, loader.loads) }
        }
        val good = memory
        memory = good.copy(total = 2999)
        assertEquals(Refusal.SMALL_PHONE, refused())
        assertTold("failed SMALL_PHONE")
        memory = good.copy(smallPhone = true)
        assertEquals(Refusal.SMALL_PHONE, refused())
        memory = good.copy(free = 399)
        assertNull("not now is not never", refused())
        assertTold("failed NO_MEMORY_NOW")
        memory = good.copy(short = true)
        assertNull(refused())
        assertTold("failed NO_MEMORY_NOW")
        memory = good
        loader.library = false
        assertEquals(Refusal.NO_LIBRARY, refused())
        assertTold("failed NO_LIBRARY")
        loader.library = true
        afterPause.files.first().delete()
        assertNull(refused())
        assertTold("failed NO_MODEL")
    }

    @Test
    fun `a model that does not load is told, and tried again the next time`() {
        loader.loadError = IllegalArgumentException("a word")
        useOnce()
        assertTold("failed BROKEN")
        loader.loadError = null
        told.clear()
        useOnce()
        assertTold("Ended")
    }

    @Test
    fun `an error in the middle ends it once, and the model is loaded afresh`() {
        for (error in listOf(IllegalStateException("a word"), UnsatisfiedLinkError(), OutOfMemoryError())) {
            for (model in listOf(afterPause, live)) {
                told.clear()
                val loads = loader.loads
                loader.recognizeError = error
                val listening = listen(model)
                listening.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
                listening.finishNow()
                assertEquals("failed BROKEN", told.last())
                assertEquals(1, told.count { it.startsWith("failed") })
                assertEquals(0, loader.loadedNow)
                assertEquals(0, loader.openStreams)
                loader.recognizeError = null
                useOnce(model)
                assertEquals(loads + 2, loader.loads)
                speech.release()
                worker.run()
            }
        }
    }

    // ------------------------------------------------------------------ the user's words, and privacy

    @Test
    fun `the user's words reach the live model, and mend the text of the other`() {
        val hints = Hints(listOf("Кочамо")) { it == "озеро" }
        useOnceWith(live, hints)
        assertEquals(listOf(listOf("Кочамо")), loader.hints)
        loader.answers += "Озеро Качама."
        told.clear()
        useOnceWith(afterPause, hints)
        assertTold("Began", "final Озеро Кочамо.", "Ended")
    }

    private fun useOnceWith(model: OwnModel, hints: Hints) {
        val listening = listen(model, hints)
        listening.say(Sound.speech(500))
        listening.finishNow()
    }

    @Test
    fun `an event written to a log by mistake holds no text`() {
        for (event in listOf(SpeechEvent.Live("secret"), SpeechEvent.Final("secret"))) {
            assertFalse("$event", "secret" in "$event")
        }
    }
}
