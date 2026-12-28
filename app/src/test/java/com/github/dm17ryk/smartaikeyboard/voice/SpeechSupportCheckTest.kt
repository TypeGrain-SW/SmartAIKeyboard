package com.github.dm17ryk.smartaikeyboard.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** Asking a recognizer for its languages (#946): errors first, answers twice, no answer, older phones. */
class SpeechSupportCheckTest {
    private val service = FakeSpeechService(SpeechSource.ON_DEVICE)
    private val timer = FakeVoiceTimer()
    private val told = mutableListOf<SpeechSupport>()
    private val english = SpeechLanguages(installed = listOf("en-US"))

    private fun ask(source: SpeechSource = SpeechSource.ON_DEVICE) = SpeechSupportCheck(service, timer).ask(source, "en-US") { told += it }

    private fun answer(languages: SpeechLanguages) = service.questions.last()(SupportAnswer.Languages(languages))
    private fun fail(code: Int) = service.questions.last()(SupportAnswer.Failed(code))

    @Test
    fun `the languages are told and the recognizer let go of`() {
        ask()
        answer(english)
        assertEquals(listOf(SpeechSupport.Known(english)), told)
        timer.advance(SpeechSupportCheck.SECOND_ANSWER_MS)
        assertEquals(1, service.released)
        assertEquals(0, timer.waiting)
    }

    @Test
    fun `error 14 first and the languages later`() {
        ask()
        fail(SpeechErrors.CANNOT_CHECK_SUPPORT)
        timer.advance(2_000)
        assertEquals(emptyList<SpeechSupport>(), told)
        answer(english)
        assertEquals(listOf(SpeechSupport.Known(english)), told)
    }

    @Test
    fun `an error alone means that nothing is known`() {
        ask()
        fail(SpeechErrors.CANNOT_CHECK_SUPPORT)
        timer.advance(SpeechSupportCheck.WAIT_MS)
        assertEquals(listOf<SpeechSupport>(SpeechSupport.Unknown), told)
        assertEquals(1, service.released)
        answer(english) // too late: the question is over
        assertEquals(1, told.size)
    }

    @Test
    fun `no answer at all means that nothing is known`() {
        ask()
        timer.advance(SpeechSupportCheck.WAIT_MS)
        assertEquals(listOf<SpeechSupport>(SpeechSupport.Unknown), told)
    }

    @Test
    fun `the same answer twice is told once, another one again`() {
        ask()
        answer(english)
        answer(english)
        assertEquals(1, told.size)
        fail(SpeechErrors.CANNOT_CHECK_SUPPORT) // an error after the languages takes nothing back
        val more = SpeechLanguages(installed = listOf("en-US", "ru-RU"))
        answer(more)
        assertEquals(listOf(SpeechSupport.Known(english), SpeechSupport.Known(more)), told)
        timer.advance(SpeechSupportCheck.SECOND_ANSWER_MS)
        answer(english)
        assertEquals(2, told.size)
        assertEquals(1, service.released)
    }

    @Test
    fun `an ended question tells nothing`() {
        val end = ask()
        end()
        end()
        answer(english)
        timer.advance(SpeechSupportCheck.WAIT_MS)
        assertEquals(emptyList<SpeechSupport>(), told)
        assertEquals(1, service.released)
        assertEquals(0, timer.waiting)
    }

    @Test
    fun `no such recognizer on the phone`() {
        ask(SpeechSource.DEFAULT)
        assertEquals(listOf<SpeechSupport>(SpeechSupport.None), told)
        assertEquals(0, service.questions.size)
    }

    @Test
    fun `before Android 13 there is a recognizer but no list`() {
        service.canAsk = false
        ask()
        assertEquals(listOf<SpeechSupport>(SpeechSupport.Unknown), told)
        timer.advance(SpeechSupportCheck.WAIT_MS)
        assertEquals(1, told.size)
    }
}
