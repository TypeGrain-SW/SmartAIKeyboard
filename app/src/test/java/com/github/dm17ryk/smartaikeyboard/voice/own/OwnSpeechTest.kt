package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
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
    private var nanos = 0L
    private val speech = OwnSpeech(loader, worker, answers = { it() }, memory = { memory }, nanos = { nanos })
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

    /** Each block of 0.1 s takes the live model [ms] of work. */
    private fun liveTakes(ms: Int) {
        loader.whileRecognizing = { nanos += ms * 1_000_000L }
    }

    @Test
    fun `a phone too slow for live text goes on with text after a pause, with the same model`() {
        liveTakes(100)
        val listening = listen(live)
        listening.say(Sound.speech(11_000))
        assertEquals("the piece that was begun stays live", "live ${(1..110).joinToString(" ") { "w$it" }}", told.last())
        listening.say(Sound.silence(1_000))
        assertEquals("its stream is given back", 0, loader.openStreams)
        told.clear()
        listening.say(Sound.speech(1_000), Sound.silence(1_000), Sound.speech(1_000))
        listening.finishNow()
        assertTold("Began", "final piece 1", "Began", "final piece 2", "Ended")
        told.clear()
        useOnceWith(live, Hints())
        assertTold("Began", "final piece 3", "Ended")
        assertEquals(1, loader.loads)
        nanos += Pace.REST_MS * 1_000_000
        told.clear()
        useOnceWith(live, Hints())
        assertEquals("it may have been busy or hot: another try", "Began, live w1", told.take(2).joinToString())
    }

    @Test
    fun `short dictations show a slow phone as well`() {
        liveTakes(100)
        repeat(3) {
            val listening = listen(live)
            listening.say(Sound.speech(4_000))
            listening.finishNow()
        }
        told.clear()
        useOnceWith(live, Hints())
        assertTold("Began", "final piece 1", "Ended")
    }

    @Test
    fun `a phone fast enough stays with live text, also when it stumbles for a moment`() {
        liveTakes(60)
        val listening = listen(live)
        for ((ms, seconds) in listOf(60 to 5, 120 to 3, 60 to 11, 120 to 3, 60 to 5)) { // too slow for less than two spans
            liveTakes(ms)
            listening.say(Sound.speech(seconds * 1_000))
            nanos += 3_000_000_000 // not work: nobody fed anything
            listening.say(Sound.silence(1_000))
        }
        listening.say(Sound.speech(200))
        listening.finishNow()
        assertEquals(listOf("live w1 w2", "final w1 w2", "Ended"), told.takeLast(3))
        assertTrue(loader.pieces.isEmpty())
    }

    @Test
    fun `live text far behind is cut in the middle of a piece, and no sound is lost`() {
        liveTakes(200)
        val listening = listen(live)
        worker.run()
        for (i in 0 until 300) listening.feed(Sound.speech(100)) // 30 s without a pause
        listening.finishNow()
        val finals = told.filter { it.startsWith("final") }
        assertEquals("live up to the tenth second, then the rest", "final ${(1..101).joinToString(" ") { "w$it" }}", finals.first())
        assertTrue(finals.size > 1)
        assertEquals(19_900.0, loader.pieces.sumOf { it.size } / 16.0, 200.0)
        assertEquals("Ended", told.last())
    }

    @Test
    fun `a cancel while live text is too slow is the end as well`() {
        liveTakes(100)
        val listening = listen(live)
        listening.say(Sound.speech(11_000), Sound.silence(1_000), Sound.speech(1_000))
        told.clear()
        listening.cancel()
        worker.run()
        assertTold()
        assertEquals(0, loader.openStreams)
        assertTrue(loader.pieces.isEmpty())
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

    // ------------------------------------------------------------------ a pause to think (#1283)

    /** 0.1 s at a time, as the microphone gives it. */
    private fun Listening.hear(sound: FloatArray) {
        for (at in sound.indices step 1600) say(sound.copyOfRange(at, minOf(at + 1600, sound.size)))
    }

    /** How long a listening goes on in [sound], in ms, which is there without end. */
    private fun Listening.endsAfter(sound: FloatArray): Int {
        var ms = 0
        while ("Silence" !in told && ms < 60_000) {
            say(sound)
            ms += sound.size / 16
        }
        return ms
    }

    private fun each(what: (OwnModel) -> Unit) {
        for (model in listOf(afterPause, live)) {
            told.clear()
            loader.pieces.clear()
            loader.sure = 0.9f
            loader.textAfter = 0
            what(model)
        }
    }

    @Test
    fun `a sentence after a pause of up to fourteen seconds is written`() = each { model ->
        for (pause in listOf(4_000, 8_000, 14_000)) {
            told.clear()
            val listening = listen(model)
            listening.hear(Sound.room(1000) + Sound.speech(1000) + Sound.room(pause) + Sound.speech(1000) + Sound.room(1500))
            assertEquals("${model.kind} $pause $told", 2, told.count { it.startsWith("final") })
            assertFalse("${model.kind} $pause", "Silence" in told)
            listening.cancel()
            worker.run()
        }
    }

    @Test
    fun `silence alone ends the listening after fifteen seconds`() = each { model ->
        assertEquals("${model.kind}", 15_000.0, listen(model).endsAfter(Sound.room(100)).toDouble(), 200.0)
    }

    @Test
    fun `a sentence that has just begun when the end is due is heard, though the detector is late`() = each { model ->
        for (before in listOf(200, 500, 1_000)) {
            told.clear()
            loader.textAfter = 15
            val listening = listen(model)
            listening.hear(Sound.room(15_000 - before))
            loader.sure = 0.2f
            listening.hear(Sound.speech(1500))
            assertFalse("${model.kind} $before", "Silence" in told)
            loader.sure = 0.9f
            listening.hear(Sound.speech(1000) + Sound.room(1500))
            assertEquals("${model.kind} $before $told", 1, told.count { it.startsWith("final") })
            assertFalse("${model.kind} $before", "Silence" in told)
            listening.cancel()
            worker.run()
        }
    }

    @Test
    fun `a door, or a fan that starts, holds the end back for two seconds at most`() = each { model ->
        for (noise in listOf(300, 30_000)) {
            told.clear()
            loader.textAfter = Int.MAX_VALUE
            loader.sure = 0.2f
            val listening = listen(model)
            listening.hear(Sound.room(14_800))
            var ms = 14_800
            while ("Silence" !in told && ms < 60_000) {
                listening.say(if (ms < 14_800 + noise) Sound.speech(100) else Sound.room(100))
                ms += 100
            }
            assertTrue("${model.kind} $noise: $ms", ms in 15_000..17_200)
            listening.cancel()
            worker.run()
        }
    }

    @Test
    fun `a microphone that gives only zeros is told after five seconds`() = each { model ->
        assertEquals("${model.kind}", 5_000.0, listen(model).endsAfter(Sound.silence(100)).toDouble(), 200.0)
    }

    @Test
    fun `a thin sentence is asked about after five seconds of silence, and the listening goes on`() {
        doubt()
        val listening = listen(afterPause)
        listening.hear(Sound.room(1000) + Sound.speech(1500) + Sound.room(4800))
        assertTold()
        listening.hear(Sound.room(400))
        assertTold("Began", "final call me that again")
        loader.sure = 0.9f
        listening.hear(Sound.room(4000) + Sound.speech(1000) + Sound.room(1000))
        assertTold("Began", "final call me that again", "Began", "final piece 2")
    }

    @Test
    fun `sound that is hardly like speech does not keep the microphone on`() {
        loader.sure = 0.2f
        loader.answers += List(3) { "Да." }
        val listening = listen(afterPause)
        var ms = 0
        while ("Silence" !in told && ms < 60_000) {
            listening.hear(Sound.speech(100) + Sound.room(900))
            ms += 1000
        }
        assertTold("Silence")
        assertTrue("$ms: fifteen seconds, and two more as the last sound has just begun", ms in 15_000..18_000)
    }

    @Test
    fun `a voice of which the detector is hardly sure is heard to its end`() {
        loader.sure = 0.2f
        loader.answers += listOf("the first part of it", "the second part of it", "the third part of it")
        val listening = listen(afterPause)
        listening.hear(Sound.room(1000) + thin(39_000))
        assertEquals(listOf("final the first part of it", "final the second part of it"), finals)
        listening.hear(Sound.room(5100))
        assertEquals("final the third part of it", finals.last())
        assertAsked(44_800) // all of it, and five seconds after its last sound
        assertFalse("Silence" in told)
        listening.hear(Sound.room(10_000))
        assertEquals("Silence", told.last())
        assertEquals(3, loader.pieces.size)
    }

    @Test
    fun `a thin voice that began when the end was due is waited for no longer than any other`() {
        loader.sure = 0.2f
        loader.answers += listOf("the first part of it", "the second part of it")
        val listening = listen(afterPause)
        listening.hear(Sound.room(14_800) + thin(3000))
        assertEquals(listOf("final the first part of it"), finals)
        assertEquals(15_000.0, listening.endsAfter(Sound.room(100)).toDouble(), 300.0)
        assertEquals(listOf("final the first part of it", "final the second part of it"), finals)
    }

    @Test
    fun `a sentence of which the detector is hardly sure is asked about when it has ended, also after a silence`() {
        doubt()
        loader.sure = 0.2f
        val listening = listen(afterPause)
        listening.hear(Sound.room(7000) + thin(3000) + Sound.room(4500))
        assertTold()
        listening.hear(Sound.room(400))
        assertTold("Began", "final call me that again")
        assertTrue("all of it: $asked", asked.single() >= 8000)
    }

    @Test
    fun `a thin sentence after a long silence is asked about too`() {
        doubt()
        val listening = listen(afterPause)
        listening.hear(Sound.room(12_000) + Sound.speech(1500) + Sound.room(5300))
        assertTold("Began", "final call me that again")
    }

    // ------------------------------------------------------------------ speech that the detector is not sure of (#1276)

    /** The detector is in doubt about all loud sound, and the model would understand it. */
    private fun doubt() {
        loader.sure = 0.4f
        loader.answers += "call me that again"
    }

    @Test
    fun `sound the detector only doubts is given to the model before nothing was heard`() {
        doubt()
        val listening = listen(afterPause)
        listening.say(Sound.silence(1000), Sound.speech(2000))
        listening.say(Sound.silence(4900))
        assertTold()
        listening.say(Sound.silence(200))
        assertTold("Began", "final call me that again", "Silence")
        assertEquals("all of it, from the begin", 8_000 * 16.0, loader.pieces.single().size.toDouble(), 600.0)
        assertEquals("evened out", Level.TARGET, Level.peak(loader.pieces.single()), 0.001f)
    }

    @Test
    fun `a listening does not end in the middle of speech that the detector only doubts, but after twenty seconds`() {
        doubt()
        val listening = listen(afterPause)
        listening.say(Sound.silence(1000))
        repeat(9) { listening.say(Sound.speech(1000), Sound.silence(1000)) }
        assertTold()
        listening.say(Sound.speech(1100))
        assertTold("Began", "final call me that again") // somebody still speaks
        listening.say(Sound.silence(4800))
        assertEquals(2, told.size)
        listening.say(Sound.silence(300))
        assertTold("Began", "final call me that again", "Silence")
        assertEquals(1, loader.pieces.size)
    }

    @Test
    fun `Stop asks the model as well, and after a text only about what came since`() {
        doubt()
        var listening = listen(afterPause)
        listening.say(Sound.silence(500), Sound.speech(2000))
        listening.finishNow()
        assertTold("Began", "final call me that again", "Ended")
        told.clear()
        doubt()
        listening = listen(afterPause)
        listening.say(Sound.silence(500), Sound.speech(2000), Sound.silence(5500))
        assertTold("Began", "final call me that again", "Silence")
        loader.answers += "he murmured once more"
        listening.say(Sound.speech(2000))
        listening.finishNow()
        assertTold("Began", "final call me that again", "Silence", "Began", "final he murmured once more", "Ended")
        assertEquals(3, loader.pieces.size)
        assertEquals("with the last half second of the silence", 2_500 * 16.0, loader.pieces.last().size.toDouble(), 1_000.0)
    }

    @Test
    fun `the model is not asked about a quiet room, even sound, or sound the detector is sure of`() {
        doubt()
        val quiet = Sound.silence(3000)
        val even = Sound.speech(3000) // a fan: as loud as its quietest part
        for ((sure, sound) in listOf(0.4f to quiet, 0.4f to even, 0.09f to Sound.silence(1000) + Sound.speech(2000))) {
            loader.sure = sure
            val listening = listen(afterPause)
            listening.say(sound)
            listening.finishNow()
        }
        assertTold("Ended", "Ended", "Ended")
        assertTrue(loader.pieces.isEmpty())
    }

    @Test
    fun `a word or two are not believed, as the model writes them into noise`() {
        for (answer in listOf("", "Спасибо.", "Нет, мы", "Mm-hmm. Yeah.", "I'm sorry", "Что-то там", "Да — да.")) {
            loader.sure = 0.4f
            loader.answers += answer
            val listening = listen(afterPause)
            listening.say(Sound.silence(500), Sound.speech(2000))
            listening.finishNow()
        }
        assertEquals(List(7) { "Ended" }, told)
        assertEquals(7, loader.pieces.size)
    }

    @Test
    fun `what gave a text is not asked about again`() {
        loader.answers += "one piece"
        val listening = listen(afterPause)
        listening.say(Sound.silence(500), Sound.speech(1000), Sound.silence(1000))
        loader.sure = 0.4f
        listening.say(Sound.speech(1000), Sound.silence(8000))
        listening.finishNow()
        assertTold("Began", "final one piece", "Silence", "Ended")
        assertEquals(1, loader.pieces.size)
    }

    @Test
    fun `a knock that gave no text does not hide the speech after it`() {
        loader.answers += ""
        doubt()
        val listening = listen(afterPause)
        loader.sure = 0.9f
        listening.say(Sound.silence(500), Sound.speech(110), Sound.silence(1000))
        assertTold("Began", "final ")
        loader.sure = 0.4f
        repeat(6) { listening.say(Sound.speech(1000), Sound.silence(100)) }
        assertEquals("it does not end in the middle of the sentence", 2, told.size)
        listening.say(Sound.silence(5000))
        assertTold("Began", "final ", "Began", "final call me that again", "Silence")
        listening.finishNow()
        assertEquals("asked once", 2, loader.pieces.size)
    }

    @Test
    fun `a short piece without a text in the middle of doubtful speech does not hide the rest`() {
        loader.answers += ""
        doubt()
        val listening = listen(afterPause)
        listening.say(Sound.silence(500), Sound.speech(1000))
        loader.sure = 0.9f
        listening.say(Sound.speech(110))
        loader.sure = 0.14f // in doubt, and under the end of a piece
        listening.say(Sound.speech(2000))
        assertTold("Began", "final ")
        listening.finishNow()
        assertTold("Began", "final ", "Began", "final call me that again", "Ended")
        assertEquals("all of it, also from before the piece", 3_600 * 16.0, loader.pieces.last().size.toDouble(), 600.0)
    }

    @Test
    fun `what is said while the model is asked is heard before the listening ends`() {
        for (answer in listOf("call me that again", "")) {
            told.clear()
            loader.pieces.clear()
            loader.sure = 0.4f
            loader.answers += answer
            val listening = listen(afterPause)
            loader.whileRecognizing = {
                loader.whileRecognizing = {}
                loader.sure = 0.9f
                for (i in 0 until 10) listening.feed(Sound.speech(100))
            }
            listening.say(Sound.silence(500), Sound.speech(2000), Sound.silence(5100))
            val first = if (answer.isEmpty()) emptyList() else listOf("Began", "final $answer")
            assertEquals(first + "Began", told)
            listening.say(Sound.silence(5600)) // it counts from the end of the piece, 0.8 s after the speech
            assertEquals(first + listOf("Began", "final piece 2"), told)
            listening.say(Sound.silence(400))
            assertEquals(first + listOf("Began", "final piece 2", "Silence"), told)
            listening.cancel()
            worker.run()
        }
    }

    private val finals get() = told.filter { it.startsWith("final") }

    /** What the model was given, in ms. */
    private val asked get() = loader.pieces.map { it.size / 16 }

    private fun assertAsked(ms: Int) = assertEquals("$asked", ms.toDouble(), asked.sum().toDouble(), 100.0)

    @Test
    fun `a sentence that goes on over the cut after noise is written once`() {
        loader.answers += listOf("", "call me that again", "he murmured ecstatically")
        val listening = listen(afterPause)
        listening.say(Sound.speech(16_000))
        listening.say(Sound.silence(300))
        repeat(60) { listening.say(Sound.speech(100)) }
        listening.finishNow()
        assertEquals(listOf("final ", "final call me that again", "final he murmured ecstatically"), finals)
        assertFalse("Silence" in told)
        assertAsked(22_300)
    }

    @Test
    fun `a word or two in the rest after noise are not believed, and its sound is asked about with the whole`() {
        for (whole in listOf("", "call me that again")) {
            told.clear()
            loader.pieces.clear()
            loader.answers += listOf("", "Okay.", whole)
            val listening = listen(afterPause)
            repeat(12) { listening.say(Sound.speech(1000), Sound.silence(300)) }
            repeat(44) { listening.say(Sound.speech(100)) } // to the twentieth second
            val text = if (whole.isEmpty()) listOf("Silence") else listOf("Began", "final $whole")
            assertEquals(listOf("Began", "final ", "Began", "final ") + text, told)
            assertEquals(20_000.0, asked.last().toDouble(), 100.0)
            listening.cancel()
            worker.run()
        }
    }

    @Test
    fun `sound that became a text is not the begin of the next piece`() {
        doubt()
        val listening = listen(afterPause)
        repeat(10) { listening.say(Sound.silence(1000), Sound.speech(1000)) }
        assertTold("Began", "final call me that again")
        loader.sure = 0.9f
        listening.say(Sound.speech(1000))
        listening.finishNow()
        assertEquals(2, finals.size)
        assertAsked(21_000)
    }

    @Test
    fun `a thin voice that goes on while the model is asked is asked about too`() {
        loader.sure = 0.4f
        loader.answers += listOf("call me that again", "he murmured once more")
        val listening = listen(afterPause)
        loader.whileRecognizing = {
            loader.whileRecognizing = {}
            for (i in 0 until 20) listening.feed(Sound.speech(100))
        }
        listening.say(Sound.silence(500), Sound.speech(2000), Sound.silence(5100))
        assertTold("Began", "final call me that again")
        listening.say(Sound.silence(4900))
        assertTold("Began", "final call me that again")
        listening.say(Sound.silence(200))
        assertTold("Began", "final call me that again", "Began", "final he murmured once more", "Silence")
    }

    @Test
    fun `a thin voice is written to its end, each part of it once`() {
        for (stopped in listOf(false, true)) {
            told.clear()
            loader.pieces.clear()
            loader.sure = 0.4f
            loader.answers += listOf("the first part of it", "the second part of it", "the third part of it")
            val listening = listen(afterPause)
            repeat(25) { listening.say(Sound.silence(500), Sound.speech(1500)) }
            assertEquals(listOf("final the first part of it", "final the second part of it"), finals)
            assertFalse("Silence" in told)
            if (stopped) {
                listening.finishNow()
                assertAsked(50_000)
                assertEquals("Ended", told.last())
            } else {
                repeat(51) { listening.say(Sound.silence(100)) }
                assertAsked(55_000)
                assertEquals("Silence", told.last())
                listening.finishNow()
            }
            assertEquals("final the third part of it", finals.last())
            assertEquals(3, loader.pieces.size)
        }
    }

    @Test
    fun `an answer that is not believed does not end the questions`() {
        loader.sure = 0.4f
        loader.answers += listOf("Угу.", "call me that again")
        val listening = listen(afterPause)
        repeat(10) { listening.say(Sound.silence(1000), Sound.speech(1000)) }
        assertTold("Silence")
        repeat(5) { listening.say(Sound.silence(1000), Sound.speech(1000)) }
        listening.finishNow()
        assertTold("Silence", "Began", "final call me that again", "Ended")
        assertEquals(2, loader.pieces.size)
        assertAsked(30_000)
    }

    @Test
    fun `after a question that was not believed a thin sentence is asked about again, also after a believed one`() {
        for (isBelievedBefore in listOf(false, true)) for (isStopped in listOf(false, true)) {
            told.clear()
            loader.pieces.clear()
            loader.sure = 0.4f
            val before = if (isBelievedBefore) listOf("the first part of it") else emptyList()
            loader.answers += before + listOf("Угу.", "call me that again")
            val listening = listen(afterPause)
            if (isBelievedBefore) listening.hear(Sound.room(1_000) + thin(3_000) + Sound.room(5_500))
            listening.hear(Sound.room(1_000) + thin(1_000) + Sound.room(5_500))
            val asked = loader.pieces.size
            assertEquals(before.size + 1, asked)
            listening.hear(Sound.room(3_000))
            assertEquals("silence is no new question", asked, loader.pieces.size)
            listening.hear(thin(3_000))
            if (isStopped) listening.finishNow() else listening.hear(Sound.room(5_500))
            assertEquals("$isBelievedBefore $isStopped", (before + "call me that again").map { "final $it" }, finals)
            assertEquals(asked + 1, loader.pieces.size)
            assertFalse("$told", "Silence" in told)
            listening.cancel()
            worker.run()
        }
    }

    @Test
    fun `a part told before a blank piece is a text too, and the listening goes on`() {
        loader.answers += listOf("the first part of it", "then the second part", "", "")
        val listening = listen(afterPause)
        loader.sure = 0.4f
        listening.hear(thin(20_000) + thin(12_000))
        loader.sure = 0.9f
        listening.hear(Sound.speech(10_000) + Sound.room(1_000))
        assertEquals(listOf("final the first part of it", "final then the second part", "final "), finals)
        assertFalse("$told", "Silence" in told)
    }

    /** Thin speech with the pauses between its words. */
    private fun thin(ms: Int): FloatArray {
        val word = Sound.speech(800) + Sound.room(200)
        return FloatArray(ms * 16) { word[it % word.size] }
    }

    @Test
    fun `one sure syllable of a thin voice loses nothing that was kept, and the listening goes on`() {
        loader.answers += listOf("the first part of it", "then the second part", "and the third part")
        val listening = listen(afterPause)
        loader.sure = 0.4f
        listening.hear(thin(20_000))
        assertEquals(listOf("final the first part of it"), finals)
        listening.hear(thin(10_000))
        loader.sure = 0.9f
        listening.hear(Sound.speech(110))
        listening.hear(Sound.room(1_000))
        assertEquals(listOf("final the first part of it", "final then the second part"), finals)
        loader.sure = 0.4f
        listening.hear(thin(9_000))
        assertFalse("$told", "Silence" in told)
        listening.finishNow()
        assertEquals("final and the third part", finals.last())
        assertAsked(40_110)
        assertEquals(3, loader.pieces.size)
    }

    @Test
    fun `a long sure piece after thin speech is asked about after it, as the model takes no more than twenty seconds`() {
        loader.answers += listOf("the first part of it", "then the second part", "and the third part")
        val listening = listen(afterPause)
        loader.sure = 0.4f
        listening.hear(thin(20_000) + thin(15_000))
        loader.sure = 0.9f
        listening.hear(Sound.speech(12_000) + Sound.room(1_000))
        assertEquals(listOf("final the first part of it", "final then the second part", "final and the third part"), finals)
        assertTrue("$asked", asked.all { it <= 20_000 })
        listening.finishNow()
        assertEquals("the silence after the last piece is no question: $asked", 47_500.0, asked.sum().toDouble(), 200.0)
    }

    @Test
    fun `among talkers a piece with a text still switches the question off`() {
        loader.answers += "the user said this"
        val listening = listen(afterPause)
        listening.hear(Sound.speech(1_000) + Sound.room(1_000))
        loader.sure = 0.4f
        listening.hear(thin(10_000))
        listening.finishNow()
        assertEquals(1, loader.pieces.size)
    }

    /** [share]: the time the model takes for a second of sound; the noise goes on meanwhile. */
    private fun endOfNoise(share: Int): Int {
        told.clear()
        loader.pieces.clear()
        repeat(20) { loader.answers += "" }
        val listening = listen(afterPause)
        var blocks = 0
        fun noise() = listening.feed(if (blocks++ % 13 < 10) Sound.speech(100) else Sound.silence(100))
        loader.whileRecognizing = { repeat(loader.pieces.last().size / 1600 * share / 100) { noise() } }
        while ("Silence" !in told && blocks < 1000) {
            noise()
            worker.run()
        }
        listening.cancel()
        worker.run()
        loader.answers.clear()
        return blocks
    }

    @Test
    fun `noise taken for speech still ends the listening at twenty seconds`() {
        assertEquals(200.0, endOfNoise(0).toDouble(), 2.0)
        assertEquals("the piece, the rest after its cut, and both together", 3, loader.pieces.size)
    }

    @Test
    fun `noise ends the listening also when the model takes its time`() {
        val blocks = endOfNoise(20)
        assertTrue("$blocks, asked $asked", blocks < 350)
        assertEquals("the long ones, then ever less that came meanwhile: $asked", 6, loader.pieces.size)
    }

    @Test
    fun `what is said while live text is finished is heard as well, and no word comes twice`() {
        loader.lastWord = 3
        val listening = listen(live)
        loader.whileFinishing = {
            loader.whileFinishing = {}
            loader.lastWord = Int.MAX_VALUE
            for (i in 0 until 10) listening.feed(Sound.speech(100))
        }
        for (i in 0 until 205) listening.say(Sound.speech(100))
        val finals = { told.filter { it.startsWith("final") || it == "Silence" } }
        assertEquals(listOf("final w1 w2 w3"), finals())
        listening.finishNow()
        assertEquals(2, finals().size)
        assertEquals("final " + (1..told.count { it.startsWith("live") } - 3).joinToString(" ") { "w$it" }, finals().last())
        assertEquals(0, loader.openStreams)
    }

    @Test
    fun `a cancelled listening does not ask the model, and a cancel meanwhile drops the text`() {
        doubt()
        val first = listen(afterPause)
        first.say(Sound.silence(500), Sound.speech(2000))
        first.feed(Sound.silence(8000))
        first.cancel()
        worker.run()
        assertTrue(loader.pieces.isEmpty())
        val second = listen(afterPause)
        loader.whileRecognizing = { second.cancel() }
        second.say(Sound.silence(500), Sound.speech(2000), Sound.silence(8000))
        assertEquals(1, loader.pieces.size)
        assertTold()
    }

    @Test
    fun `no more than the last twenty seconds are kept for it`() {
        val unheard = Unheard()
        repeat(Pieces.MAX * 3) { unheard.add(FloatArray(SpeechDetector.WINDOW) { _ -> if (it % 40 < 20) 0.3f else 0.001f }, 0.4f) }
        assertEquals(Pieces.MAX, unheard.size)
        assertEquals(Pieces.MAX * SpeechDetector.WINDOW, unheard.take()!!.size)
        assertEquals("let go of", 0, unheard.size)
        unheard.add(FloatArray(SpeechDetector.WINDOW), 0.4f)
        assertEquals("what comes is kept", 1, unheard.size)
    }

    @Test
    fun `a light model too slow for live text is not asked about doubts`() {
        liveTakes(100)
        val listening = listen(live)
        listening.say(Sound.speech(11_000), Sound.silence(1_000))
        told.clear()
        doubt()
        listening.say(Sound.speech(1_000), Sound.silence(8_000))
        listening.finishNow()
        assertTold("Silence", "Ended")
        assertTrue(loader.pieces.isEmpty())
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

    @Test
    fun `a word blocked while it listens is given to no model from the next piece on`() {
        for (model in listOf(live, afterPause)) {
            var blocked = BlockedWords.EMPTY
            loader.hints.clear()
            loader.answers.clear()
            repeat(2) { loader.answers += "Качама" }
            told.clear()
            val listening = listen(model, Hints(listOf("Кочамо", "Соланки"), blocked = { blocked }) { false })
            listening.say(Sound.speech(1000), Sound.silence(1100))
            assertEquals("${model.kind}", listOf("Кочамо", "Соланки"), loader.hints.last())
            blocked = BlockedWords.of(listOf("Кочамо"))
            listening.say(Sound.silence(200), Sound.speech(1000), Sound.silence(1100))
            assertEquals("${model.kind}", listOf("Соланки"), loader.hints.last())
            if (model === afterPause) assertEquals(listOf("final Кочамо", "final Качама"), told.filter { it.startsWith("final") })
            listening.finishNow()
            assertEquals(0, loader.openStreams)
        }
    }

    @Test
    fun `what is said after the end for want of new text is still heard, as Stop may come before that end is told`() {
        loader.lastWord = 3
        val listening = listen(live)
        listening.say(Sound.speech(21_000))
        assertEquals(listOf("final w1 w2 w3", "Silence"), told.filter { it.startsWith("final") || it == "Silence" })
        loader.lastWord = Int.MAX_VALUE
        told.clear()
        listening.say(Sound.speech(500))
        listening.finishNow()
        // The rest of the 21 s has its words too.
        assertTrue(told.toString(), told.any { it.startsWith("final w1 w2 w3 w4 w5") })
        assertEquals("Ended", told.last())
        assertEquals(0, loader.openStreams)
    }

    @Test
    fun `a word blocked in the middle of speech loses nothing of it`() {
        var blocked = BlockedWords.EMPTY
        val listening = listen(live, Hints(listOf("Кочамо"), blocked = { blocked }) { false })
        listening.say(Sound.speech(300))
        blocked = BlockedWords.of(listOf("Кочамо"))
        listening.say(Sound.speech(300), Sound.silence(1100))
        assertEquals("final w1 w2 w3 w4 w5 w6", told.last { it.startsWith("final") })
        listening.say(Sound.silence(200))
        assertEquals(listOf(listOf("Кочамо"), emptyList()), loader.hints)
        assertEquals(1, loader.openStreams)
        listening.finishNow()
        assertEquals(0, loader.openStreams)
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
