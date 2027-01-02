package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.voice.FakeSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.FakeVoiceTimer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechError
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLanguages
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SupportAnswer
import com.github.dm17ryk.smartaikeyboard.voice.VoiceSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Own recognition behind voice typing's session (#998): a fake microphone, a fake recognizer, the real rest. */
class OwnRecognitionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val worker = FakeWorker()
    private val loader = FakeLoader()
    private val runs = mutableListOf<RunNumbers>()
    private val freed = mutableListOf<Long>()
    private val clock = object : RunMeter {
        override fun memoryMb() = 100L + 400 * loader.loadedNow
        override fun now() = worker.now
        override fun ran(numbers: RunNumbers) { runs += numbers }
        override fun unloaded(memoryMb: Long) { freed += memoryMb }
    }
    private var refusal: Refusal? = null
    private val engine = OwnSpeech(
        loader, worker, answers = { it() }, memory = { OwnSpeech.Memory(6000, 2000) }, check = { refusal }, meter = clock,
    )
    private var microphone = FakeMicrophone()
    private val phone = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)
    private val timer = FakeVoiceTimer()
    private var kind: OwnModel.Kind? = OwnModel.Kind.AFTER_PAUSE

    /** The languages of the models here. */
    private var languages = listOf("ru")

    private fun modelFor(language: String) = kind?.takeIf { languages.any(language::startsWith) }?.let { model(folder.root, it, it.name) }

    private val service = OwnSpeechService(phone, ::modelFor, { languages }) {
        OwnRecognition(engine, microphone, ::modelFor) { Hints() }
    }
    private val told = mutableListOf<String>()

    private fun session(language: String = "ru-RU") = VoiceSession(service, timer, SpeechSource.ON_DEVICE, language, object : VoiceSession.Listener {
        override fun onListening() { told += "listening" }
        override fun onPartial(text: String) { told += "partial $text" }
        override fun onSegment(text: String) { told += "text $text" }
        override fun onEnd(error: SpeechError?) { told += "end $error" }
    }, mayListen = { allowed }).also { it.start() }

    private var allowed = true

    /** What is written and how it ends, without what the panel shows meanwhile. */
    private fun written() = told.filter { it.startsWith("text") || it.startsWith("end") }

    /** Sound, then all that follows from it; the session's next utterance is asked for in between. */
    private fun say(vararg sound: FloatArray) {
        for (part in sound) {
            microphone.say(part)
            settle()
        }
    }

    private fun settle() = repeat(5) {
        worker.run()
        timer.advance(0)
    }

    private fun assertTold(vararg events: String) = assertEquals(events.toList(), told)

    // ------------------------------------------------------------------ order

    @Test
    fun `each piece is a text, and the microphone stays open between them`() {
        session()
        assertTrue(microphone.isOpen)
        say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000))
        assertTold("listening", "text piece 1", "listening", "text piece 2", "listening")
        assertEquals(1, microphone.opens)
    }

    @Test
    fun `pieces that are ready before the next is asked for are not lost`() {
        session()
        // Both are recognized before the session's timer runs once.
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000))
        worker.run()
        settle()
        assertEquals(listOf("text piece 1", "text piece 2"), told.filter { it.startsWith("text") })
    }

    @Test
    fun `live text is shown and becomes the text`() {
        kind = OwnModel.Kind.LIVE
        session()
        say(Sound.speech(200), Sound.silence(1000))
        assertTold("listening", "partial w1", "partial w1 w2", "text w1 w2", "listening")
        microphone.fail(Microphone.Problem.BUSY)
        settle()
        assertEquals("live", runs.single().way)
    }

    @Test
    fun `stop frees the microphone at once, and what was said still comes, as one text`() {
        val session = session()
        // One piece is complete and one is not when the user stops; neither was recognized yet.
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        session.stop()
        assertFalse(microphone.isOpen)
        assertTold("listening")
        timer.advance(OwnRecognition.FINAL_MS - 1) // a slow phone loads the model
        settle()
        assertTold("listening", "partial piece 1", "partial piece 1 piece 2", "text piece 1 piece 2", "end null")
    }

    @Test
    fun `a stop without a word ends without a text`() {
        val session = session()
        say(Sound.silence(500))
        session.stop()
        settle()
        assertTold("listening", "end null")
    }

    @Test
    fun `after Stop it waits on while pieces still come`() {
        val session = session()
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        session.stop()
        loader.whileRecognizing = { timer.advance(OwnRecognition.FINAL_MS * 2 / 3) } // all of them: twice the time
        settle()
        assertEquals(listOf("text piece 1 piece 2 piece 3", "end null"), written())
    }

    @Test
    fun `when the time after Stop is up, what there is is written, and that the end is missing is told`() {
        val session = session()
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        session.stop()
        loader.whileRecognizing = { if (loader.pieces.size == 3) timer.advance(OwnRecognition.FINAL_MS) }
        settle()
        assertEquals(listOf("text piece 1 piece 2", "end CUT_SHORT"), written())
    }

    @Test
    fun `when nothing at all is ready in time, that is an error and no silence`() {
        val session = session()
        microphone.say(Sound.speech(1000))
        session.stop()
        timer.advance(OwnRecognition.FINAL_MS)
        settle()
        assertEquals(listOf("end SERVICE"), written())
    }

    // ------------------------------------------------------------------ silence

    @Test
    fun `nobody speaks - it ends as the phone's recognizer does, and the microphone is free`() {
        session()
        say(Sound.silence(6000))
        assertTold("listening", "end NOTHING_HEARD")
        assertFalse(microphone.isOpen)
        assertEquals("silence", runs.single().end)
    }

    @Test
    fun `silence after some text ends without an error`() {
        session()
        say(Sound.speech(1000), Sound.silence(1000), Sound.silence(7000))
        assertTold("listening", "text piece 1", "listening", "end null")
        assertFalse(microphone.isOpen)
    }

    @Test
    fun `a cough is no text and no end`() {
        loader.answers += ""
        session()
        say(Sound.speech(300), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000))
        assertTold("listening", "text piece 2", "listening")
    }

    // ------------------------------------------------------------------ cancel

    @Test
    fun `a cancel frees the microphone at once and nothing comes after it`() {
        for (kind in OwnModel.Kind.entries) {
            this.kind = kind
            told.clear()
            val session = session()
            microphone.say(Sound.speech(2000), Sound.silence(1000))
            session.cancel()
            assertFalse("$kind", microphone.isOpen)
            settle()
            assertTold("listening")
            assertEquals(0, loader.openStreams)
            assertEquals("cancel", runs.last().end)
        }
    }

    @Test
    fun `a cancel before the microphone opened keeps it closed`() {
        microphone = FakeMicrophone(opensAtOnce = false)
        val session = session()
        val late = microphone.events!!
        session.cancel()
        late.opened()
        late.sound(ShortArray(1600) { 9000 }, 1600)
        late.failed(Microphone.Problem.BUSY)
        settle()
        assertTold()
        assertFalse(microphone.isOpen)
    }

    @Test
    fun `it can listen again after a cancel`() {
        session().cancel()
        told.clear()
        session()
        say(Sound.speech(1000), Sound.silence(1000))
        assertTold("listening", "text piece 1", "listening")
    }

    // ------------------------------------------------------------------ what goes wrong

    @Test
    fun `a microphone that is busy or not allowed is told as what it is`() {
        for ((problem, error) in listOf(
            Microphone.Problem.BUSY to SpeechError.MICROPHONE, Microphone.Problem.NOT_ALLOWED to SpeechError.NO_PERMISSION,
        )) {
            told.clear()
            microphone = FakeMicrophone(opensAtOnce = false)
            session()
            microphone.fail(problem)
            settle()
            assertTold("end $error")
        }
    }

    @Test
    fun `the permission taken away in the middle ends it, and the words already shown stay`() {
        kind = OwnModel.Kind.LIVE
        session()
        say(Sound.speech(200))
        microphone.fail(Microphone.Problem.NOT_ALLOWED)
        settle()
        assertTold("listening", "partial w1", "partial w1 w2", "text w1 w2", "end NO_PERMISSION")
        assertEquals(0, loader.openStreams)
    }

    @Test
    fun `missing or wrong files are told, and no model is loaded`() {
        for (why in listOf(Refusal.NO_MODEL, Refusal.WRONG_FILES)) {
            told.clear()
            refusal = why
            session()
            settle()
            assertTold("listening", "end LANGUAGE_NOT_DOWNLOADED")
            assertFalse(microphone.isOpen)
            assertEquals(why.name.lowercase(), runs.last().end)
        }
        assertEquals(0, loader.loads)
    }

    @Test
    fun `a model that breaks ends it, and frees the microphone`() {
        loader.recognizeError = UnsatisfiedLinkError("a word")
        session()
        say(Sound.speech(1000), Sound.silence(1000))
        assertTold("listening", "end SERVICE")
        assertFalse(microphone.isOpen)
        assertEquals("broken", runs.single().end)
    }

    @Test
    fun `a model that breaks after Stop keeps the texts it had, and says that the end is missing`() {
        val session = session()
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        session.stop()
        loader.whileRecognizing = { if (loader.pieces.size == 2) error("a word") }
        settle()
        assertTold("listening", "partial piece 1", "text piece 1", "end CUT_SHORT")
    }

    @Test
    fun `a model that breaks after Stop keeps the words on the panel, not only the finished piece`() {
        kind = OwnModel.Kind.LIVE
        val session = session()
        microphone.say(Sound.speech(200), Sound.silence(1000), Sound.speech(300))
        session.stop()
        loader.whileRecognizing = { if (loader.blocks == 15) error("a word") }
        settle()
        assertEquals("partial w1 w2 w1 w2", told.last { it.startsWith("partial") })
        assertEquals(listOf("text w1 w2 w1 w2", "end CUT_SHORT"), written())
    }

    @Test
    fun `what was recorded before the microphone was taken away is still written, then the reason is told`() {
        for ((problem, error) in listOf(
            Microphone.Problem.BUSY to SpeechError.MICROPHONE, Microphone.Problem.NOT_ALLOWED to SpeechError.NO_PERMISSION,
        )) {
            told.clear()
            loader.pieces.clear()
            session()
            say(Sound.speech(5000)) // no pause yet
            microphone.fail(problem)
            settle()
            assertEquals(listOf("text piece 1", "end $error"), written())
        }
    }

    @Test
    fun `a microphone that gave only zeros is told at once, with no wait for the model`() {
        session()
        microphone.say(Sound.silence(1000))
        microphone.fail(Microphone.Problem.BUSY)
        assertTold("listening", "end MICROPHONE")
        settle()
        assertEquals(0, loader.loads)
    }

    @Test
    fun `pieces that wait when the microphone is taken away are written too`() {
        session()
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        microphone.fail(Microphone.Problem.BUSY)
        settle()
        assertEquals(listOf("text piece 1 piece 2", "end MICROPHONE"), written())
    }

    @Test
    fun `the permission goes between two pieces, and none of them is lost`() {
        session()
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        worker.run() // two are ready; the session has asked for the first only
        allowed = false
        microphone.fail(Microphone.Problem.NOT_ALLOWED)
        settle()
        assertEquals(listOf("text piece 1", "text piece 2", "text piece 3", "end NO_PERMISSION"), written())
    }

    // ------------------------------------------------------------------ which recognizer

    @Test
    fun `its setup is another one when the choice is`() {
        val before = service.setup
        assertEquals(before, service.setup)
        kind = null
        assertFalse(before == service.setup)
    }

    @Test
    fun `a model of any language listens, and once it is removed the phone does`() {
        languages = listOf("de")
        session("de-DE")
        settle()
        assertTrue(microphone.isOpen)
        assertTrue(phone.opened.isEmpty())
        languages = emptyList()
        session("de-DE")
        assertEquals(listOf("start de-DE"), phone.recognition.calls)
    }

    @Test
    fun `other languages and the default service stay the phone's`() {
        session("de-DE")
        assertEquals(listOf("start de-DE"), phone.recognition.calls)
        assertEquals(SpeechSource.ON_DEVICE, phone.recognition.source)
        assertFalse(microphone.isOpen)
        val listener = phone.recognition.listener
        service.open(SpeechSource.DEFAULT)!!.start("ru-RU", listener)
        assertEquals(SpeechSource.DEFAULT, phone.recognition.source)
        assertFalse(microphone.isOpen)
    }

    @Test
    fun `its languages are said to be on this phone, the others are asked of the phone`() {
        var answer: SupportAnswer? = null
        service.askSupport(SpeechSource.ON_DEVICE, "ru-RU") { answer = it }
        assertEquals(SupportAnswer.Languages(SpeechLanguages(installed = listOf("ru-RU"))), answer)
        assertEquals(0, phone.questions.size)
        service.askSupport(SpeechSource.ON_DEVICE, "de-DE") { answer = it }
        assertEquals(1, phone.questions.size)
        service.askSupport(SpeechSource.DEFAULT, "ru-RU") { answer = it }
        assertEquals(2, phone.questions.size)
    }

    @Test
    fun `a phone without a recognizer has own recognition only when it was chosen`() {
        phone.present.clear()
        assertTrue(service.available(SpeechSource.ON_DEVICE))
        assertFalse(service.available(SpeechSource.DEFAULT))
        var answer: SupportAnswer? = null
        service.askSupport(SpeechSource.ON_DEVICE, "de-DE") { answer = it }
        assertEquals(SupportAnswer.Languages(SpeechLanguages()), answer)
        kind = null
        assertFalse(service.available(SpeechSource.ON_DEVICE))
        assertNull(service.open(SpeechSource.ON_DEVICE))
    }

    // ------------------------------------------------------------------ the numbers

    @Test
    fun `the numbers of a run are told, and the memory once the model went`() {
        val session = session()
        loader.whileRecognizing = { worker.pass(300) }
        say(Sound.speech(1000), Sound.silence(1000))
        session.stop()
        settle()
        val run = runs.single()
        assertEquals("ended", run.end)
        assertEquals(2000, run.soundMs)
        assertEquals(300, run.workMs)
        assertEquals(300, run.longestMs)
        assertEquals(0.15, run.perSecond!!, 0.001)
        assertEquals(0L, run.loadMs)
        assertEquals(100L, run.memoryBeforeMb)
        assertEquals(500, run.memoryAfterMb)
        session().stop()
        settle()
        assertNull("it was loaded already", runs.last().loadMs)
        worker.pass(OwnSpeech.KEEP_MS)
        assertEquals(listOf(100L), freed)
    }

    // ------------------------------------------------------------------ nothing said is lost (the second review of #1222)

    @Test
    fun `speech that begins late in a quiet stretch is heard, though the live model has no text for it yet`() {
        kind = OwnModel.Kind.LIVE
        loader.textAfter = 15
        session()
        say(Sound.silence(4000), Sound.speech(1500))
        assertTold("listening")
        say(Sound.speech(100))
        assertEquals("partial ${(1..16).joinToString(" ") { "w$it" }}", told.last())
    }

    @Test
    fun `a sound that never becomes a text ends as silence, counted from its end`() {
        kind = OwnModel.Kind.LIVE
        loader.textAfter = 100
        session()
        say(Sound.silence(4000), Sound.speech(500), Sound.silence(4500))
        assertTold("listening")
        say(Sound.silence(1000))
        assertTold("listening", "end NOTHING_HEARD")
    }

    @Test
    fun `silence is not the end while speech waits behind it, as when the model is still loading`() {
        for (kind in OwnModel.Kind.entries) {
            this.kind = kind
            told.clear()
            val session = session()
            microphone.say(Sound.silence(6000), Sound.speech(1000), Sound.silence(1000))
            settle()
            assertEquals("$kind", 1, written().size)
            assertTrue("$kind $told", written().single().startsWith("text"))
            session.cancel()
        }
    }

    @Test
    fun `the sound not read yet at Stop is recognized too`() {
        val session = session()
        microphone.say(Sound.speech(1000))
        microphone.heldBack = Sound.speech(100)
        session.stop()
        assertFalse(microphone.isOpen)
        settle()
        assertEquals(listOf("text piece 1", "end null"), written())
        assertEquals(1100.0, loader.pieces.single().size / 16.0, 32.0)
    }

    @Test
    fun `a Stop in the instant between two pieces drops nothing`() {
        val session = session()
        microphone.say(Sound.speech(1000), Sound.silence(1000), Sound.speech(1000), Sound.silence(1000), Sound.speech(1000))
        worker.run() // two are ready, the session was told one and has not asked for the next yet
        assertEquals(listOf("text piece 1"), written())
        allowed = false // no microphone opens any more: this must not matter
        session.stop()
        assertFalse(microphone.isOpen)
        settle()
        assertEquals(listOf("text piece 1", "text piece 2", "text piece 3", "end null"), written())
    }

    @Test
    fun `a microphone that failed just before Stop still lets the text come, with no error`() {
        val session = session()
        microphone.say(Sound.speech(1000))
        val late = microphone.events!!
        microphone.isBroken = true
        session.stop()
        late.failed(Microphone.Problem.BUSY)
        settle()
        assertEquals(listOf("text piece 1", "end null"), written())
    }

    // ------------------------------------------------------------------ a TV does not keep it open (the third review of #1222)

    /** [seconds] of speech, one second at a time, as long as it listens. */
    private fun talk(seconds: Int) {
        repeat(seconds) { if (microphone.isOpen) say(Sound.speech(1000)) }
    }

    @Test
    fun `speech that brings no text ends the listening after about 20 s, as silence does`() {
        for (kind in OwnModel.Kind.entries) {
            this.kind = kind
            loader.textAfter = Int.MAX_VALUE
            loader.answers.clear()
            repeat(10) { loader.answers += "" }
            told.clear()
            session()
            talk(19)
            assertEquals("$kind", emptyList<String>(), written())
            talk(26)
            assertEquals("$kind", listOf("end NOTHING_HEARD"), written())
            assertFalse("$kind", microphone.isOpen)
        }
    }

    @Test
    fun `a live text that stops changing while the sound goes on does not keep it open`() {
        kind = OwnModel.Kind.LIVE
        loader.lastWord = 3
        session()
        talk(60)
        assertFalse(told.toString(), microphone.isOpen)
        assertEquals("text w1 w2 w3", written().first())
        assertTrue(written().toString(), written().last().startsWith("end"))
    }

    @Test
    fun `long dictation is never cut, also when it begins late in a quiet stretch`() {
        for (kind in OwnModel.Kind.entries) {
            this.kind = kind
            told.clear()
            val session = session()
            say(Sound.silence(4500))
            talk(90)
            assertTrue("$kind $told", microphone.isOpen)
            assertFalse("$kind $told", told.any { it.startsWith("end") })
            session.cancel()
        }
    }

    @Test
    fun `speech without text does not end it while more sound waits to be recognized`() {
        kind = OwnModel.Kind.LIVE
        loader.textAfter = 230
        session()
        repeat(250) { microphone.say(Sound.speech(100)) }
        settle()
        assertTrue(told.toString(), microphone.isOpen)
        assertFalse(told.toString(), told.any { it.startsWith("end") })
    }
}
