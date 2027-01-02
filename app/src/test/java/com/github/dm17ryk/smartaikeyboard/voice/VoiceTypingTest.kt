package com.github.dm17ryk.smartaikeyboard.voice

import com.github.dm17ryk.smartaikeyboard.ime.FieldPrivacy
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Voice typing in a field (#947): what may listen where, and how it ends with its field. */
class VoiceTypingTest {
    private val service = FakeSpeechService(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT)
    private val timer = FakeVoiceTimer()
    private val inserted = mutableListOf<String>()
    private val states = mutableListOf<State>()

    private val host = object : VoiceTyping.Host {
        override var language = "en"
        override var privacy = FieldPrivacy.NORMAL
        override var incognito = false
        override var onlineConsent = false
        var microphoneAllowed = true
        var languageAllowed: String? = null

        /** The engine chosen in the settings, and whether Typegrain's own has its yes. */
        var chosen: Recognizer = Recognizer.Phone()
        var ownAgreed = true
        override fun microphoneAllowed(language: String, listens: Recognizer?) = microphoneAllowed && (ownAgreed || (listens ?: chosen) is Recognizer.Phone) &&
            (listens != null || languageAllowed.let { it == null || language.startsWith(it) })
        override var screenOn = true
        var writable = true
        var onInsert: () -> Unit = {}
        override fun insert(segment: String): Boolean {
            if (writable) inserted += segment
            onInsert()
            return writable
        }
        override fun changed(state: State) { states += state }
    }
    private val voice = VoiceTyping(service, timer, host, { "US" })

    private val english = SupportAnswer.Languages(SpeechLanguages(installed = listOf("en-US")))
    private val nothing = SupportAnswer.Languages(SpeechLanguages())
    private val phone get() = service.recognition

    private fun listening() {
        voice.start()
        service.questions.last()(english)
        phone.listener.onReady()
        assertTrue(voice.state is State.Listening)
    }

    @Test
    fun `a segment goes into the field, the words being spoken only to the panel`() {
        listening()
        assertEquals(SpeechSource.ON_DEVICE, phone.source)
        phone.listener.onPartial("hello")
        assertEquals("hello", (voice.state as State.Listening).text)
        assertEquals(emptyList<String>(), inserted)
        phone.listener.onFinal("Hello.")
        assertEquals(listOf("Hello."), inserted)
        assertEquals("", (voice.state as State.Listening).text)
    }

    /** The capitals of the text are those of this language (#1110). */
    @Test
    fun `the language spoken stays when the keyboard changes its own`() {
        assertEquals(null, voice.spoken)
        host.language = "tr"
        voice.start()
        service.questions.last()(SupportAnswer.Languages(SpeechLanguages(installed = listOf("tr-TR"))))
        phone.listener.onReady()
        host.language = "en"
        var spoken: String? = null
        host.onInsert = { spoken = voice.spoken }
        phone.listener.onFinal("istanbul")
        assertEquals("tr-TR", spoken)
    }

    /** Each engine has a consent of its own, and the language decides which one listens (the review of #1242). */
    @Test
    fun `the consent asked about while it listens is that of who listens, at the tap that of the keyboard's language`() {
        host.languageAllowed = "en"
        listening()
        host.language = "he"
        phone.listener.onFinal("One.")
        timer.advance(1_000)
        assertTrue("${voice.state}", voice.state is State.Listening || voice.state == State.Starting)
        voice.start()
        assertEquals(State.NeedsPermission, voice.state)
    }

    @Test
    fun `a model that arrives while the phone's recognizer listens does not end it`() {
        listening()
        host.chosen = Recognizer.Own
        host.ownAgreed = false
        voice.privacyChanged()
        phone.listener.onFinal("One.")
        timer.advance(0)
        phone.listener.onReady()
        assertTrue("${voice.state}", voice.state is State.Listening)
        voice.start()
        assertEquals("its own yes is asked for at the next tap", State.NeedsPermission, voice.state)
    }

    @Test
    fun `the second time it listens at once`() {
        listening()
        voice.cancel()
        voice.start()
        assertEquals(1, service.questions.size)
        assertEquals(2, service.opened.size)
    }

    @Test
    fun `after another engine was chosen the phone is asked again`() {
        listening()
        voice.cancel()
        service.setup = "own"
        voice.start()
        assertEquals("not the old answer", 2, service.questions.size)
        assertEquals(1, service.opened.size)
        service.questions.last()(nothing)
        assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
    }

    @Test
    fun `a language that a silent recognizer turned out not to have is looked for elsewhere at the same tap, for five minutes`() {
        service.canAsk = false // Android 12
        host.onlineConsent = true
        host.language = "he"
        voice.start()
        assertEquals(SpeechSource.ON_DEVICE, phone.source)
        phone.listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED)
        assertEquals("online, as the user allowed", SpeechSource.DEFAULT, phone.source)
        assertEquals(State.Starting, voice.state)
        voice.cancel()
        host.onlineConsent = false
        voice.start()
        assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
        timer.advance(VoiceTyping.MISSING_MS - 1)
        voice.start()
        assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
        timer.advance(1)
        val opened = service.opened.size
        voice.start()
        assertEquals("the user may have added it", SpeechSource.ON_DEVICE, phone.source)
        assertEquals(opened + 1, service.opened.size)
        phone.listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED)
        assertEquals("without the consent nothing goes online", State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
        assertEquals(opened + 1, service.opened.size)
        host.language = "en"
        voice.start()
        assertEquals("another language is tried", SpeechSource.ON_DEVICE, phone.source)
    }

    @Test
    fun `with no other way the recognizer is tried again after that was said, as the language may be there now`() {
        service.canAsk = false
        service.present -= SpeechSource.DEFAULT
        voice.start()
        phone.listener.onError(SpeechErrors.LANGUAGE_UNAVAILABLE)
        assertEquals(State.Unavailable(VoiceRoute.NoLanguage), voice.state)
        assertEquals("not at this tap", 1, service.opened.size)
        voice.start()
        assertEquals(2, service.opened.size)
    }

    @Test
    fun `going on another way keeps to what is allowed by then, and to the user's stop`() {
        service.canAsk = false
        for (change in listOf<() -> Unit>({ host.incognito = true }, { host.privacy = FieldPrivacy.NO_LEARNING })) {
            host.onlineConsent = true
            host.incognito = false
            host.privacy = FieldPrivacy.NORMAL
            timer.advance(VoiceTyping.MISSING_MS)
            voice.start()
            change()
            phone.listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED)
            assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
        }
        host.privacy = FieldPrivacy.NORMAL
        timer.advance(VoiceTyping.MISSING_MS)
        voice.start()
        phone.listener.onReady()
        voice.stop()
        val opened = service.opened.size
        phone.listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED)
        assertEquals(State.Failed(SpeechError.LANGUAGE_NOT_SUPPORTED), voice.state)
        assertEquals(opened, service.opened.size)
    }

    @Test
    fun `the same on a newer phone whose recognizer does not answer`() {
        host.onlineConsent = true
        voice.start()
        timer.advance(SpeechSupportCheck.WAIT_MS)
        assertEquals(SpeechSource.ON_DEVICE, phone.source)
        phone.listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED)
        timer.advance(SpeechSupportCheck.WAIT_MS)
        assertEquals(SpeechSource.DEFAULT, phone.source)
    }

    @Test
    fun `the recognizer that just failed is not taken again at the same tap, though it now says that it has the language`() {
        host.onlineConsent = true
        voice.start()
        timer.advance(SpeechSupportCheck.WAIT_MS)
        service.questions.clear()
        phone.listener.onError(SpeechErrors.LANGUAGE_NOT_SUPPORTED)
        assertEquals(listOf(SpeechSource.ON_DEVICE, SpeechSource.DEFAULT), service.asked.takeLast(2))
        service.questions.toList().forEach { it(english) }
        assertEquals(SpeechSource.DEFAULT, phone.source)
        assertEquals(2, service.opened.size)
    }

    @Test
    fun `with the screen off nothing listens`() {
        host.screenOn = false
        voice.start()
        service.questions.last()(english)
        assertEquals(State.Off, voice.state)
        assertEquals(0, service.opened.size)
        host.screenOn = true
        listening()
        host.screenOn = false
        phone.listener.onFinal("One.")
        timer.advance(60_000)
        assertEquals("not the next one either", State.Off, voice.state)
    }

    @Test
    fun `never in a password field`() {
        host.privacy = FieldPrivacy.PASSWORD
        assertFalse(voice.offered)
        voice.start()
        assertEquals(State.Off, voice.state)
        assertEquals(0, service.questions.size + service.opened.size)
    }

    @Test
    fun `without the permission nothing is asked and nothing opened`() {
        host.microphoneAllowed = false
        voice.start()
        assertEquals(State.NeedsPermission, voice.state)
        assertEquals(0, service.questions.size + service.opened.size)
    }

    @Test
    fun `without consent only the phone's own recognizer is asked and used`() {
        voice.start()
        assertEquals(1, service.questions.size)
        service.questions.last()(nothing)
        assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
        assertEquals(0, service.opened.size)
    }

    @Test
    fun `consent does not count in incognito nor in a field that asks for no learning`() {
        host.onlineConsent = true
        for (setPrivate in listOf({ host.incognito = true }, { host.incognito = false; host.privacy = FieldPrivacy.NO_LEARNING })) {
            setPrivate()
            service.questions.clear()
            voice.start()
            assertEquals(1, service.questions.size)
            service.questions.last()(nothing)
            assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
        }
        assertEquals(0, service.opened.size)
    }

    @Test
    fun `with consent the default service is used for what the phone has not`() {
        host.onlineConsent = true
        host.language = "he"
        voice.start()
        assertEquals(2, service.questions.size)
        service.questions[0](english)
        assertEquals(State.Starting, voice.state) // the other one may have it
        service.questions[1](english)
        assertEquals(SpeechSource.DEFAULT, phone.source)
        phone.listener.onReady()
        host.incognito = true
        voice.privacyChanged()
        assertEquals(State.Off, voice.state)
        assertEquals("close", phone.calls.last())
    }

    /** What takes the default service's permission away; each is undone by the next [allowOnline]. */
    private val withdrawals = listOf<() -> Unit>(
        { host.incognito = true }, { host.onlineConsent = false }, { host.privacy = FieldPrivacy.NO_LEARNING },
    )

    private fun allowOnline() {
        voice.cancel()
        host.incognito = false
        host.onlineConsent = true
        host.privacy = FieldPrivacy.NORMAL
        service.questions.clear()
    }

    @Test
    fun `made private while the phone is asked, the default service never opens`() {
        for (withdraw in withdrawals) for (told in listOf(true, false)) for (defaultFirst in listOf(true, false)) {
            allowOnline()
            voice.start()
            assertEquals(2, service.questions.size)
            val answers = service.questions.toList().let { if (defaultFirst) it.reversed() else it }
            if (defaultFirst) answers[0](english)
            withdraw()
            if (told) voice.privacyChanged()
            if (!defaultFirst) answers[0](nothing)
            answers[1](if (defaultFirst) nothing else english)
            timer.advance(60_000)
            assertEquals(State.Unavailable(VoiceRoute.NeedsOnline), voice.state)
            assertEquals(0, service.opened.size)
        }
    }

    @Test
    fun `made private while the phone is asked, its own recognizer still listens`() {
        host.onlineConsent = true
        voice.start()
        host.incognito = true
        voice.privacyChanged()
        assertEquals(State.Starting, voice.state)
        service.questions.first()(english)
        assertEquals(listOf(SpeechSource.ON_DEVICE), service.opened.map { it.source })
    }

    private fun withdrawnWhileAsked(withdraw: () -> Unit) {
        voice.start()
        withdraw()
        service.questions.first()(english)
        assertEquals(State.Off, voice.state)
        assertEquals(0, service.opened.size)
    }

    @Test
    fun `the permission withdrawn while the phone is asked opens nothing`() = withdrawnWhileAsked { host.microphoneAllowed = false }

    @Test
    fun `a password field while the phone is asked opens nothing`() = withdrawnWhileAsked { host.privacy = FieldPrivacy.PASSWORD }

    @Test
    fun `made private between two utterances, the default service does not hear the next one`() {
        for (withdraw in withdrawals) {
            allowOnline()
            voice.start()
            service.questions.toList().forEach { it(nothing) }
            assertEquals(SpeechSource.DEFAULT, phone.source)
            phone.listener.onReady()
            withdraw()
            phone.listener.onFinal("One.")
            timer.advance(60_000)
            assertEquals(1, phone.listeners.size)
            assertEquals("close", phone.calls.last())
            assertEquals(State.Off, voice.state)
        }
    }

    @Test
    fun `incognito leaves the phone's own recognizer listening`() {
        listening()
        host.incognito = true
        voice.privacyChanged()
        assertTrue(voice.state is State.Listening)
    }

    @Test
    fun `a later answer brings the language`() {
        voice.start()
        service.questions.last()(nothing)
        assertTrue(voice.state is State.Unavailable)
        service.questions.last()(english)
        assertEquals(1, service.opened.size)
        assertEquals(1, service.released)
    }

    @Test
    fun `the field goes while words are spoken, and nothing of them is written`() {
        listening()
        phone.listener.onPartial("for the old field")
        voice.fieldGone()
        phone.listener.onFinal("For the old field.")
        timer.advance(60_000)
        assertEquals(State.Off, voice.state)
        assertEquals(emptyList<String>(), inserted)
        assertEquals("close", phone.calls.last())
    }

    @Test
    fun `the field goes while the phone is asked`() {
        voice.start()
        voice.fieldGone()
        service.questions.last()(english)
        timer.advance(60_000)
        assertEquals(0, service.opened.size)
        assertEquals(State.Off, voice.state)
    }

    @Test
    fun `a field that cannot be written to ends it`() {
        listening()
        host.writable = false
        phone.listener.onFinal("One.")
        timer.advance(60_000)
        assertEquals(State.Off, voice.state)
        assertEquals(1, phone.listeners.size)
    }

    @Test
    fun `the field closes because of the text put in`() {
        listening()
        host.onInsert = { voice.fieldGone() }
        phone.listener.onFinal("One.")
        timer.advance(60_000)
        assertEquals(State.Off, voice.state)
        assertEquals(1, phone.listeners.size)
    }

    @Test
    fun `stop still writes the last words`() {
        listening()
        phone.listener.onPartial("the last")
        voice.stop()
        assertEquals("the last", (voice.state as State.Finishing).text)
        phone.listener.onFinal("The last words.")
        assertEquals(listOf("The last words."), inserted)
        assertEquals(State.Off, voice.state)
    }

    @Test
    fun `stop before it listens`() {
        voice.start()
        voice.stop()
        assertEquals(State.Off, voice.state)
        voice.stop()
        assertEquals(State.Off, voice.state)
    }

    @Test
    fun `an error is told, and a missing language is asked for again`() {
        listening()
        phone.listener.onError(SpeechErrors.LANGUAGE_UNAVAILABLE)
        assertEquals(State.Failed(SpeechError.LANGUAGE_NOT_DOWNLOADED), voice.state)
        voice.start()
        assertEquals(2, service.questions.size)
    }

    private val dead = State.Failed(SpeechError.NOT_ANSWERING)
    private val silent = State.Failed(SpeechError.NOTHING_HEARD)

    /** One listening, from the tap to its end by [end]. */
    private fun listening(sound: Boolean, end: () -> Unit = { timer.advance(15_000); phone.listener.onError(SpeechErrors.NO_MATCH) }): State {
        voice.start()
        if (voice.recognizer == null) service.questions.last()(english) // later it is known, and listens at once
        phone.listener.onReady()
        if (sound) phone.listener.onSpeechBegan()
        end()
        return voice.state
    }

    @Test
    fun `sound and no word, twice in a row, is a recognizer that does not answer`() {
        assertEquals(silent, listening(sound = true))
        assertEquals(dead, listening(sound = true))
        assertEquals("until a word comes", dead, listening(sound = true))
        listening(sound = true) { phone.listener.onFinal("Word."); voice.stop() }
        assertEquals(silent, listening(sound = true))
    }

    @Test
    fun `a user who says nothing hears that nothing was heard, however often`() {
        repeat(4) { assertEquals(silent, listening(sound = false)) }
        listening(sound = true)
        listening(sound = false)
        assertEquals("not in a row", silent, listening(sound = true))
    }

    @Test
    fun `the panel does not flicker while the phone's recognizer is opened again after a silence`() {
        val states = mutableListOf<State>()
        listening(sound = false) {
            repeat(2) {
                timer.advance(5_000)
                phone.listener.onError(SpeechErrors.SPEECH_TIMEOUT)
                states += voice.state
                timer.advance(0)
                states += voice.state
                phone.listener.onReady()
                states += voice.state
            }
        }
        assertEquals(List(6) { "" }, states.map { (it as? State.Listening)?.text })
    }

    @Test
    fun `a stop after speaking in vain counts, leaving does not`() {
        val stop = { voice.stop(); timer.advance(VoiceSession.FINAL_MS) }
        assertEquals(State.Off, listening(sound = true, stop))
        assertEquals(State.Off, listening(sound = true) { voice.cancel() })
        assertEquals(dead, listening(sound = true, stop))
    }

    @Test
    fun `an error with a reason of its own is told as that`() {
        listening(sound = true)
        assertEquals(State.Failed(SpeechError.NO_NETWORK), listening(sound = true) { phone.listener.onError(SpeechErrors.NETWORK) })
        assertEquals(silent, listening(sound = true))
    }

    @Test
    fun `another recognizer starts anew, and Typegrain's own is never the phone's`() {
        listening(sound = true)
        service.recognizer = Recognizer.Phone("com.example.other", "Other")
        assertEquals(silent, listening(sound = true))
        service.recognizer = Recognizer.Own
        repeat(3) { assertEquals(silent, listening(sound = true)) }
    }

    @Test
    fun `who listens is known while it listens`() {
        service.recognizer = Recognizer.Phone("com.example.speech", "Speech")
        voice.start()
        assertEquals(null, voice.recognizer)
        service.questions.last()(english)
        assertEquals(service.recognizer, voice.recognizer)
        phone.listener.onReady()
        phone.listener.onError(SpeechErrors.SERVER_DISCONNECTED)
        assertEquals("the microphone is off for a moment", State.Starting, voice.state)
        timer.advance(VoiceSession.REOPEN_MS)
        phone.listener.onReady()
        assertTrue(voice.state is State.Listening)
        assertEquals(1, service.opened.size)
        voice.cancel()
        assertEquals(null, voice.recognizer)
    }

    @Test
    fun `made private before the new try, the default service is not opened again`() {
        host.onlineConsent = true
        voice.start()
        service.questions.toList().forEach { it(nothing) }
        assertEquals(SpeechSource.DEFAULT, phone.source)
        phone.listener.onError(SpeechErrors.SERVER_DISCONNECTED)
        host.incognito = true
        timer.advance(60_000)
        assertEquals(1, phone.listeners.size)
        assertEquals(State.Off, voice.state)
    }

    @Test
    fun `a microphone taken away - the panel writes on, then tells why`() {
        listening()
        phone.listener.onPartial("so far")
        phone.listener.onMicrophoneLost(SpeechErrors.AUDIO)
        assertEquals("so far", (voice.state as State.Finishing).text)
        phone.listener.onPartial("so far and")
        assertEquals("so far and", (voice.state as State.Finishing).text)
        phone.listener.onFinal("So far and on.")
        assertEquals(listOf("So far and on."), inserted)
        assertEquals(State.Failed(SpeechError.MICROPHONE), voice.state)
    }

    @Test
    fun `an error with a reason after Stop is told as that reason, and is never a recognizer that does not answer`() {
        for (code in listOf(
            SpeechErrors.NETWORK, SpeechErrors.AUDIO, SpeechErrors.RECOGNIZER_BUSY, SpeechErrors.INSUFFICIENT_PERMISSIONS,
            SpeechErrors.LANGUAGE_NOT_SUPPORTED, SpeechErrors.LANGUAGE_UNAVAILABLE, SpeechErrors.SERVER_DISCONNECTED,
        )) {
            repeat(3) {
                val state = listening(sound = true) { voice.stop(); phone.listener.onError(code) }
                assertEquals("$code", State.Failed(SpeechErrors.of(code)), state)
            }
            assertEquals("$code did not count", silent, listening(sound = true))
            listening(sound = false)
        }
    }
}
