package com.github.dm17ryk.smartaikeyboard.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A listening session (#946) with a fake recognizer: segments, every error, a stop at any moment, late answers. */
class VoiceSessionTest {
    private val service = FakeSpeechService(SpeechSource.ON_DEVICE)
    private val timer = FakeVoiceTimer()
    private val told = mutableListOf<String>()
    private val logged = mutableListOf<List<Pair<String, Any?>>>()
    private var onSegment: () -> Unit = {}

    private val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
        override fun onListening() { told += "listening" }
        override fun onReopening() { told += "reopening" }
        override fun onPartial(text: String) { told += "partial $text" }
        override fun onSegment(text: String) { told += "segment $text"; onSegment() }
        override fun onEnd(error: SpeechError?) { told += "end $error" }
    }, recognizer = Recognizer.Phone("com.example.speech", "Speech")) { logged += it }

    private val phone get() = service.recognition
    private fun toldNow() = told.toList().also { told.clear() }

    /** Started, the microphone open. */
    private fun listening() {
        session.start()
        phone.listener.onReady()
        assertEquals(listOf("listening"), toldNow())
    }

    @Test
    fun `the text while speaking, a segment, then the next one`() {
        listening()
        phone.listener.onPartial("hello")
        phone.listener.onPartial("hello") // the same again
        phone.listener.onPartial("hello world")
        phone.listener.onFinal("Hello world.")
        assertEquals(listOf("partial hello", "partial hello world", "segment Hello world."), toldNow())
        timer.advance(0)
        phone.listener.onReady()
        phone.listener.onFinal("Again.")
        assertEquals(listOf("listening", "segment Again."), toldNow())
        assertEquals(1, service.opened.size)
        assertEquals(listOf("start en-US", "start en-US"), phone.calls)
    }

    @Test
    fun `silence at the start is nothing heard, after some text it is just the end`() {
        listening()
        timer.advance(15_000)
        phone.listener.onError(SpeechErrors.SPEECH_TIMEOUT)
        assertEquals(listOf("end NOTHING_HEARD"), toldNow())
        assertEquals(listOf("start en-US", "cancel", "close"), phone.calls)
    }

    /** Android's recognizer hears nothing for 5 s (#1283); [end]: null is a blank text. */
    private fun silentFor5s(end: Int? = SpeechErrors.SPEECH_TIMEOUT) {
        timer.advance(5_000)
        if (end == null) phone.listener.onFinal("") else phone.listener.onError(end)
        timer.advance(0)
    }

    @Test
    fun `it listens again until fifteen seconds without a text have passed`() {
        for (end in listOf(SpeechErrors.SPEECH_TIMEOUT, SpeechErrors.NO_MATCH, null)) for (some in listOf(false, true)) {
            val told = mutableListOf<String>()
            val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
                override fun onListening() { told += "listening" }
                override fun onReopening() { told += "reopening" }
                override fun onPartial(text: String) = Unit
                override fun onSegment(text: String) { told += text }
                override fun onEnd(error: SpeechError?) { told += "end $error" }
            })
            session.start()
            phone.listener.onReady()
            if (some) {
                timer.advance(7_000)
                phone.listener.onFinal("One.")
                timer.advance(0)
                phone.listener.onReady()
            }
            val before = phone.listeners.size
            told.clear()
            repeat(2) {
                silentFor5s(end)
                phone.listener.onReady()
            }
            assertEquals("$end $some", listOf("listening", "listening"), told)
            silentFor5s(end)
            assertEquals("$end $some", "end ${if (some) null else SpeechError.NOTHING_HEARD}", told.last())
            assertEquals("$end $some", before + 2, phone.listeners.size)
        }
    }

    @Test
    fun `a sentence after the second opening is written, and the silence counts from it anew`() {
        listening()
        repeat(2) {
            silentFor5s()
            phone.listener.onReady()
        }
        timer.advance(3_000)
        phone.listener.onPartial("here")
        phone.listener.onFinal("Here I am.")
        timer.advance(0)
        phone.listener.onReady()
        toldNow()
        repeat(2) {
            silentFor5s()
            phone.listener.onReady()
        }
        assertEquals(listOf("listening", "listening"), toldNow())
        silentFor5s()
        assertEquals(listOf("end null"), toldNow())
    }

    @Test
    fun `a recognizer that gives up at once is opened twice more, not for ever`() {
        listening()
        repeat(3) {
            phone.listener.onError(SpeechErrors.NO_MATCH)
            timer.advance(0)
        }
        assertEquals(listOf("end NOTHING_HEARD"), toldNow())
        assertEquals(3, phone.listeners.size)
    }

    @Test
    fun `each opening after silence is one line in the log, and Stop in it ends as ever`() {
        listening()
        silentFor5s()
        phone.listener.onReady()
        assertEquals(listOf("ready", "error", "ready"), logged.map { it.toMap()["what"] })
        toldNow()
        session.stop()
        phone.listener.onError(SpeechErrors.NO_MATCH)
        timer.advance(60_000)
        assertEquals(listOf("end null"), toldNow())
        assertEquals(2, phone.listeners.size)
    }

    @Test
    fun `Stop during an opening after silence ends at once`() {
        listening()
        silentFor5s()
        toldNow()
        session.stop()
        assertEquals(listOf("end null"), toldNow())
        timer.advance(60_000)
        assertEquals(emptyList<String>(), toldNow())
        assertEquals(2, phone.listeners.size)
    }

    /** A session of its own, silent for 5 s, with a text before or none: what it tells from then on. */
    private fun afterSilence(some: Boolean, then: () -> Unit): List<String> {
        val told = mutableListOf<String>()
        val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
            override fun onListening() { told += "listening" }
            override fun onReopening() { told += "reopening" }
            override fun onPartial(text: String) = Unit
            override fun onSegment(text: String) { told += text }
            override fun onEnd(error: SpeechError?) { told += "end $error" }
        })
        session.start()
        phone.listener.onReady()
        if (some) {
            phone.listener.onFinal("One.")
            timer.advance(0)
            phone.listener.onReady()
        }
        silentFor5s()
        told.clear()
        then()
        session.cancel()
        return told
    }

    private class Failure(val name: String, val reason: SpeechError, val happens: () -> Unit)

    /** How an opening can fail, with the reason that is told when somebody may have been speaking. */
    private val failedOpenings = listOf(
        Failure("too many requests", SpeechError.BUSY) { phone.listener.onError(10) },
        Failure("client", SpeechError.SERVICE) { phone.listener.onError(SpeechErrors.CLIENT) },
        Failure("busy", SpeechError.BUSY) {
            repeat(VoiceSession.BUSY_TRIES + 1) { phone.listener.onError(SpeechErrors.RECOGNIZER_BUSY); timer.advance(VoiceSession.BUSY_MS) }
        },
        Failure("gone twice", SpeechError.SERVICE) { repeat(2) { phone.listener.onError(gone); timer.advance(VoiceSession.REOPEN_MS) } },
        Failure("no answer", SpeechError.SERVICE) { timer.advance(VoiceSession.READY_MS) },
    )

    @Test
    fun `an opening after silence that fails ends as the silence would have`() {
        for (failure in failedOpenings) for (some in listOf(false, true)) {
            val end = afterSilence(some, failure.happens).filter { it.startsWith("end") }
            assertEquals("${failure.name} $some", listOf("end ${if (some) null else SpeechError.NOTHING_HEARD}"), end)
        }
    }

    @Test
    fun `an error while it listens after such an opening is told with its reason`() {
        val reasons = mapOf(
            SpeechErrors.NETWORK to SpeechError.NO_NETWORK, 3 to SpeechError.MICROPHONE, 4 to SpeechError.SERVICE,
            SpeechErrors.CLIENT to SpeechError.SERVICE, 9 to SpeechError.NO_PERMISSION,
        )
        for (some in listOf(false, true)) {
            for ((code, reason) in reasons) {
                val told = afterSilence(some) { phone.listener.onReady(); phone.listener.onError(code) }
                assertEquals("$code $some", listOf("listening", "end $reason"), told)
            }
            val goneTwice = afterSilence(some) {
                phone.listener.onReady()
                repeat(2) { phone.listener.onError(gone); timer.advance(VoiceSession.REOPEN_MS); phone.listener.onReady() }
            }
            assertEquals("gone twice $some", listOf("listening", "reopening", "listening", "end SERVICE"), goneTwice)
        }
    }

    @Test
    fun `an error after speech began is told with its reason, also from a recognizer that never says it is ready`() {
        for (some in listOf(false, true)) {
            val told = afterSilence(some) { phone.listener.onSpeechBegan(); phone.listener.onError(SpeechErrors.NETWORK) }
            assertEquals("$some", listOf("end NO_NETWORK"), told)
        }
    }

    @Test
    fun `a service that goes away while it listens after silence and cannot be opened again is told with its reason`() {
        for (failure in failedOpenings) for (some in listOf(false, true)) {
            val told = afterSilence(some) {
                phone.listener.onReady()
                phone.listener.onError(gone)
                timer.advance(VoiceSession.REOPEN_MS)
                failure.happens()
            }
            assertEquals("${failure.name} $some", listOf("listening", "reopening", "end ${failure.reason}"), told)
        }
    }

    @Test
    fun `a service that goes away after every utterance, the silent ones too, still hears the sentence after the pause`() {
        val told = afterSilence(some = false) {
            phone.listener.onReady()
            phone.listener.onFinal("One.")
            timer.advance(0)
            repeat(3) {
                phone.listener.onError(gone)
                timer.advance(VoiceSession.REOPEN_MS)
                phone.listener.onReady()
                if (it < 2) silentFor5s()
            }
            phone.listener.onFinal("Two.")
        }
        assertEquals(listOf("One.", "Two."), told.filter { it.endsWith(".") })
        assertFalse("$told", told.any { it.startsWith("end") })
    }

    @Test
    fun `an error in an opening after a text is told as ever`() {
        listening()
        silentFor5s()
        phone.listener.onReady()
        phone.listener.onFinal("One.")
        timer.advance(0)
        toldNow()
        phone.listener.onError(SpeechErrors.CLIENT)
        assertEquals(listOf("end SERVICE"), toldNow())
    }

    @Test
    fun `an opening after silence that takes long is told, a short one is not`() {
        assertEquals(listOf("listening"), afterSilence(some = true) { timer.advance(400); phone.listener.onReady(); timer.advance(1_000) })
        assertEquals(listOf("reopening", "listening"), afterSilence(some = true) { timer.advance(600); phone.listener.onReady(); timer.advance(1_000) })
        assertEquals(listOf("reopening"), afterSilence(some = true) { phone.listener.onError(gone); timer.advance(VoiceSession.REOPEN_MS + 400) })
    }

    @Test
    fun `silence after a segment ends without an error`() {
        for (silence in listOf(SpeechErrors.NO_MATCH, SpeechErrors.SPEECH_TIMEOUT, null)) {
            val told = mutableListOf<String>()
            val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
                override fun onListening() = Unit
                override fun onPartial(text: String) = Unit
                override fun onSegment(text: String) { told += text }
                override fun onEnd(error: SpeechError?) { told += "end $error" }
            })
            session.start()
            phone.listener.onReady()
            phone.listener.onFinal("One.")
            timer.advance(0)
            phone.listener.onReady()
            timer.advance(15_000)
            if (silence == null) phone.listener.onFinal("") else phone.listener.onError(silence)
            assertEquals("$silence", listOf("One.", "end null"), told)
        }
    }

    @Test
    fun `every error ends the session with its reason`() {
        val reasons = mapOf(
            1 to SpeechError.NO_NETWORK, 2 to SpeechError.NO_NETWORK, 3 to SpeechError.MICROPHONE, 4 to SpeechError.SERVICE,
            5 to SpeechError.SERVICE, 6 to SpeechError.NOTHING_HEARD, 7 to SpeechError.NOTHING_HEARD, 8 to SpeechError.BUSY,
            9 to SpeechError.NO_PERMISSION, 10 to SpeechError.BUSY, // 11 has a second try, below
            12 to SpeechError.LANGUAGE_NOT_SUPPORTED, 13 to SpeechError.LANGUAGE_NOT_DOWNLOADED, 14 to SpeechError.SERVICE,
            15 to SpeechError.SERVICE, 99 to SpeechError.SERVICE,
        )
        for ((code, reason) in reasons) {
            val ends = mutableListOf<SpeechError?>()
            val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
                override fun onListening() = Unit
                override fun onPartial(text: String) = Unit
                override fun onSegment(text: String) = Unit
                override fun onEnd(error: SpeechError?) { ends += error }
            })
            session.start()
            phone.listener.onReady()
            timer.advance(15_000)
            phone.listener.onError(code)
            phone.listener.onError(code) // once more: no second end
            timer.advance(60_000)
            assertEquals("error $code", listOf<SpeechError?>(reason), ends)
            assertEquals("close", phone.calls.last())
        }
        assertEquals(0, timer.waiting)
    }

    @Test
    fun `words already shown are kept when an error ends them`() {
        listening()
        phone.listener.onPartial("half a sentence")
        phone.listener.onError(SpeechErrors.NETWORK)
        assertEquals(listOf("partial half a sentence", "segment half a sentence", "end NO_NETWORK"), toldNow())
    }

    @Test
    fun `words shown and then no match are a segment, and listening goes on`() {
        listening()
        phone.listener.onPartial("some words")
        phone.listener.onPartial("") // some recognizers clear it before the final text
        phone.listener.onError(SpeechErrors.NO_MATCH)
        assertEquals(listOf("partial some words", "segment some words"), toldNow())
        timer.advance(0)
        assertEquals(2, phone.listeners.size)
    }

    @Test
    fun `stop waits for the final text of what was said`() {
        listening()
        phone.listener.onPartial("the last")
        session.stop()
        session.stop()
        assertEquals("stop", phone.calls.last())
        phone.listener.onFinal("The last words.")
        assertEquals(listOf("partial the last", "segment The last words.", "end null"), toldNow())
        assertEquals(0, timer.waiting)
    }

    @Test
    fun `stop with no final text, or with an error, takes the words shown`() {
        listening()
        phone.listener.onPartial("shown")
        session.stop()
        timer.advance(VoiceSession.FINAL_MS)
        phone.listener.onFinal("Too late.")
        assertEquals(listOf("partial shown", "segment shown", "end null"), toldNow())
    }

    @Test
    fun `stop before anything was said is no error`() {
        listening()
        session.stop()
        phone.listener.onError(SpeechErrors.NO_MATCH)
        assertEquals(listOf("end null"), toldNow())
    }

    @Test
    fun `stop while the microphone opens, and between two segments`() {
        session.start()
        session.stop()
        assertEquals(listOf("end null"), toldNow())
        phone.listener.onReady()
        assertEquals(emptyList<String>(), toldNow())
        assertEquals("close", phone.calls.last())
    }

    @Test
    fun `stop from the receiver of a segment`() {
        listening()
        onSegment = { session.stop() }
        phone.listener.onFinal("One.")
        assertEquals("segment One.", told.first())
        timer.advance(60_000)
        assertEquals(listOf("segment One.", "end null"), toldNow())
        assertEquals(1, phone.listeners.size)
    }

    @Test
    fun `cancel tells nothing more, at any moment`() {
        listening()
        phone.listener.onPartial("private")
        toldNow()
        session.cancel()
        session.cancel()
        phone.listener.onFinal("Private.")
        phone.listener.onError(SpeechErrors.CLIENT)
        timer.advance(60_000)
        assertEquals(emptyList<String>(), toldNow())
        assertEquals(listOf("start en-US", "cancel", "close"), phone.calls)
        assertEquals(0, timer.waiting)
    }

    @Test
    fun `cancel from the receiver of a segment`() {
        listening()
        onSegment = { session.cancel() }
        phone.listener.onFinal("One.")
        timer.advance(60_000)
        assertEquals(listOf("segment One."), toldNow())
        assertEquals(1, phone.listeners.size)
    }

    @Test
    fun `a second answer to an utterance is let go`() {
        listening()
        val first = phone.listener
        first.onFinal("One.")
        first.onFinal("One.")
        first.onError(SpeechErrors.CLIENT)
        timer.advance(0)
        first.onFinal("One.")
        first.onPartial("one")
        assertEquals(listOf("segment One."), toldNow())
        phone.listener.onReady()
        phone.listener.onFinal("Two.")
        assertEquals(listOf("listening", "segment Two."), toldNow())
    }

    @Test
    fun `a busy recognizer is asked again, not for ever`() {
        session.start()
        repeat(VoiceSession.BUSY_TRIES) {
            phone.listener.onError(SpeechErrors.RECOGNIZER_BUSY)
            assertEquals(emptyList<String>(), toldNow())
            timer.advance(VoiceSession.BUSY_MS)
        }
        assertEquals(VoiceSession.BUSY_TRIES + 1, phone.listeners.size)
        phone.listener.onError(SpeechErrors.RECOGNIZER_BUSY)
        assertEquals(listOf("end BUSY"), toldNow())
    }

    @Test
    fun `a recognizer that never answers`() {
        session.start()
        timer.advance(VoiceSession.READY_MS)
        assertEquals(listOf("end SERVICE"), toldNow())
        assertEquals("close", phone.calls.last())
    }

    @Test
    fun `text without a word that it is ready`() {
        session.start()
        phone.listener.onPartial("hi")
        assertEquals(listOf("listening", "partial hi"), toldNow())
        timer.advance(VoiceSession.READY_MS)
        assertEquals(emptyList<String>(), toldNow())
    }

    @Test
    fun `no recognizer on the phone`() {
        service.present.clear()
        session.start()
        assertEquals(listOf("end NO_RECOGNIZER"), toldNow())
        assertTrue(service.opened.isEmpty())
    }

    @Test
    fun `the log has no text and nothing about it`() {
        listening()
        phone.listener.onPartial("secret")
        phone.listener.onFinal("Secret.")
        timer.advance(0)
        phone.listener.onPartial("secret two")
        phone.listener.onError(SpeechErrors.NETWORK)
        assertTrue(logged.isNotEmpty())
        val names = logged.flatten().map { it.first }.toSet()
        assertEquals(setOf("what", "engine", "recognizer", "lang", "ms", "code", "error", "segments", "sound"), names)
        assertFalse(logged.toString().contains("secret", ignoreCase = true))
    }

    /** The service went away (#1222). */
    private val gone = SpeechErrors.SERVER_DISCONNECTED

    @Test
    fun `a service that went away is opened once more, and listening goes on`() {
        session.start()
        phone.listener.onError(gone)
        assertEquals(listOf("reopening"), toldNow())
        assertEquals(1, phone.listeners.size)
        timer.advance(VoiceSession.REOPEN_MS)
        assertEquals(2, phone.listeners.size)
        phone.listener.onReady()
        phone.listener.onFinal("Hello.")
        assertEquals(listOf("listening", "segment Hello."), toldNow())
    }

    @Test
    fun `the second time in a row without a text between is the end, also much later`() {
        listening()
        phone.listener.onPartial("one")
        phone.listener.onError(gone)
        assertEquals("the words shown stay", listOf("partial one", "segment one", "reopening"), toldNow())
        timer.advance(VoiceSession.REOPEN_MS)
        phone.listener.onReady()
        toldNow()
        timer.advance(9_000)
        phone.listener.onError(gone)
        timer.advance(60_000)
        assertEquals(listOf("end SERVICE"), toldNow())
        assertEquals(2, phone.listeners.size)
    }

    @Test
    fun `a service that goes away after each sentence is opened again each time (#1284)`() {
        session.start()
        for (i in 1..5) {
            phone.listener.onReady()
            if (i % 2 == 0) {
                phone.listener.onFinal("Sentence $i.")
                timer.advance(0)
                phone.listener.onReady()
            } else {
                phone.listener.onPartial("Sentence $i.")
            }
            phone.listener.onError(gone)
            timer.advance(VoiceSession.REOPEN_MS)
        }
        assertEquals((1..5).map { "segment Sentence $it." }, told.filter { it.startsWith("segment") })
        assertFalse("$told", told.any { it.startsWith("end") })
    }

    @Test
    fun `busy while it is opened again gets the same tries as at the first opening`() {
        for (busy in listOf(1, 2, 4)) {
            val ends = mutableListOf<SpeechError?>()
            val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
                override fun onListening() = Unit
                override fun onPartial(text: String) = Unit
                override fun onSegment(text: String) = Unit
                override fun onEnd(error: SpeechError?) { ends += error }
            })
            session.start()
            phone.listener.onReady()
            phone.listener.onError(gone)
            timer.advance(VoiceSession.REOPEN_MS)
            repeat(busy) {
                phone.listener.onError(SpeechErrors.RECOGNIZER_BUSY)
                timer.advance(VoiceSession.BUSY_MS)
            }
            assertEquals("$busy", if (busy == 4) listOf(SpeechError.BUSY) else emptyList(), ends)
            assertEquals("$busy", 2 + minOf(busy, VoiceSession.BUSY_TRIES), phone.listeners.size)
            session.cancel()
        }
    }

    @Test
    fun `no match and gone at the same moment are one try, in either order`() {
        for (codes in listOf(listOf(SpeechErrors.NO_MATCH, gone), listOf(gone, SpeechErrors.NO_MATCH))) {
            val ends = mutableListOf<SpeechError?>()
            val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
                override fun onListening() = Unit
                override fun onPartial(text: String) = Unit
                override fun onSegment(text: String) = Unit
                override fun onEnd(error: SpeechError?) { ends += error }
            })
            session.start()
            phone.listener.onReady()
            val first = phone.listener
            codes.forEach(first::onError)
            timer.advance(VoiceSession.REOPEN_MS)
            assertEquals("$codes", 2, phone.listeners.size)
            phone.listener.onReady()
            phone.listener.onError(codes.first { it != codes[0] }) // the other kind has its own try still
            timer.advance(VoiceSession.REOPEN_MS)
            assertEquals("$codes", emptyList<SpeechError?>(), ends)
            assertEquals("$codes", 3, phone.listeners.size)
            session.cancel()
        }
    }

    @Test
    fun `whatever goes wrong with the new try is told, with no third one`() {
        for (code in listOf(gone, SpeechErrors.CLIENT, null)) {
            val ends = mutableListOf<SpeechError?>()
            val session = VoiceSession(service, timer, SpeechSource.ON_DEVICE, "en-US", object : VoiceSession.Listener {
                override fun onListening() = Unit
                override fun onPartial(text: String) = Unit
                override fun onSegment(text: String) = Unit
                override fun onEnd(error: SpeechError?) { ends += error }
            })
            session.start()
            phone.listener.onError(gone)
            timer.advance(VoiceSession.REOPEN_MS)
            if (code == null) timer.advance(VoiceSession.READY_MS) else phone.listener.onError(code)
            timer.advance(60_000)
            assertEquals("$code", listOf(SpeechError.SERVICE), ends)
            assertEquals("$code", 2, phone.listeners.size)
        }
    }

    @Test
    fun `no new try after a stop or a cancel`() {
        listening()
        session.stop()
        phone.listener.onError(gone)
        timer.advance(60_000)
        assertEquals("told as what it is", listOf("end SERVICE"), toldNow())
        assertEquals(1, phone.listeners.size)
    }

    @Test
    fun `a cancel while the new try waits opens nothing`() {
        listening()
        phone.listener.onError(gone)
        session.cancel()
        timer.advance(60_000)
        assertEquals(1, phone.listeners.size)
    }

    @Test
    fun `the log names the recognizer and tells whether there was sound`() {
        listening()
        phone.listener.onSpeechBegan()
        timer.advance(15_000)
        phone.listener.onError(SpeechErrors.NO_MATCH)
        assertEquals(listOf("ready", "error", "end"), logged.map { it.toMap()["what"] })
        assertEquals(setOf<Any?>("com.example.speech"), logged.map { it.toMap()["recognizer"] }.toSet())
        assertEquals(listOf(null, true, true), logged.map { it.toMap()["sound"] })
    }
}
