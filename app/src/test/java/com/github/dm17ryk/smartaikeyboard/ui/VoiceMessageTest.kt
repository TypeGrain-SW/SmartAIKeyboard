package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.voice.SpeechError
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.VoiceRoute
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the voice panel offers in each state (#948). */
class VoiceMessageTest {
    private fun help(state: State, onlyHere: Boolean = false) = VoiceMessage.of(state, onlyHere).help

    @Test
    fun `what the user can do about it is offered`() {
        assertEquals(VoiceHelp.ALLOW, help(State.NeedsPermission))
        assertEquals(VoiceHelp.ALLOW, help(State.Failed(SpeechError.NO_PERMISSION)))
        assertEquals(VoiceHelp.DOWNLOAD, help(State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "ru-RU", running = false))))
        assertNull(help(State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "ru-RU", running = true))))
        assertEquals(VoiceHelp.SETTINGS, help(State.Unavailable(VoiceRoute.NeedsOnline)))
    }

    @Test
    fun `a download asked for is not said to run, and can be asked for again`() {
        val asked = VoiceMessage.of(State.Unavailable(VoiceRoute.Download(SpeechSource.ON_DEVICE, "ru-RU", running = false, asked = true)), onlyHere = false)
        assertEquals(VoiceMessage(R.string.voice_download_asked, VoiceHelp.DOWNLOAD, canListen = false), asked)
    }

    @Test
    fun `where going online is ruled out the settings are not offered for it`() {
        assertNull(help(State.Unavailable(VoiceRoute.NeedsOnline), onlyHere = true))
    }

    @Test
    fun `every failure that may pass can be tried again`() {
        for (error in SpeechError.entries - SpeechError.NO_PERMISSION) {
            assertTrue(error.name, VoiceMessage.of(State.Failed(error), onlyHere = false).canListen)
        }
    }

    @Test
    fun `a recognizer that does not answer has no help of its own, the models decide it`() {
        assertNull(help(State.Failed(SpeechError.NOT_ANSWERING)))
    }

    @Test
    fun `each reason has a text of its own`() {
        val apart = SpeechError.entries - SpeechError.LANGUAGE_NOT_DOWNLOADED
        assertEquals(apart.size, apart.map { VoiceMessage.of(State.Failed(it), onlyHere = false).text }.toSet().size)
    }
}
