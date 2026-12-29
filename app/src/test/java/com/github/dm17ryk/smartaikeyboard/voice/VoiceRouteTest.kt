package com.github.dm17ryk.smartaikeyboard.voice

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which recognizer and which language tag a keyboard language gets (#946). */
class VoiceRouteTest {
    private val none = SpeechSupport.None
    private val unknown = SpeechSupport.Unknown
    private val regions = mapOf("en" to "US", "ru" to "RU", "he" to "IL")

    /** What the Samsung phone of #53 answered on 2026-12-28, shortened. */
    private val samsungHere = known(installed = listOf("en-US", "ru-RU"), downloadable = listOf("cmn-Hans-CN", "de-DE", "en-GB"))
    private val samsungDefault = known(installed = listOf("en-US"), downloadable = listOf("de-DE", "ru-RU", "sv-SE"))

    private fun known(
        installed: List<String> = emptyList(), pending: List<String> = emptyList(),
        downloadable: List<String> = emptyList(), online: List<String> = emptyList(),
    ) = SpeechSupport.Known(SpeechLanguages(installed, pending, downloadable, online))

    private fun choose(
        keyboard: String, onDevice: SpeechSupport, default: SpeechSupport, online: Boolean = false, locale: Locale = Locale.US,
    ) = VoiceRoute.choose(keyboard, onDevice, default, online, locale) { regions[it].orEmpty() }

    @Test
    fun `an installed language is heard on the phone, with consent to go online too`() {
        for (online in listOf(false, true)) {
            assertEquals(VoiceRoute.Listen(SpeechSource.ON_DEVICE, "ru-RU", sure = true), choose("ru", samsungHere, samsungDefault, online))
        }
    }

    @Test
    fun `without consent the default service is never used, whatever it has`() {
        val all = known(installed = listOf("he-IL"), online = listOf("he-IL"))
        for (here in listOf(none, unknown, samsungHere)) {
            val route = choose("he", here, all, online = false)
            assertEquals("$here -> $route", false, route is VoiceRoute.Listen && route.source == SpeechSource.DEFAULT)
        }
        assertEquals(VoiceRoute.NeedsOnline, choose("he", samsungHere, all))
        assertEquals(VoiceRoute.NeedsOnline, choose("he", none, unknown))
    }

    @Test
    fun `with consent a language in no list is tried with the default service`() {
        assertEquals(VoiceRoute.Listen(SpeechSource.DEFAULT, "he-IL", sure = false), choose("he", samsungHere, samsungDefault, online = true))
        val lists = known(online = listOf("he-IL"))
        assertEquals(VoiceRoute.Listen(SpeechSource.DEFAULT, "he-IL", sure = true), choose("he", samsungHere, lists, online = true))
    }

    @Test
    fun `a language to be downloaded`() {
        assertEquals(VoiceRoute.Download(SpeechSource.ON_DEVICE, "de-DE", running = false), choose("de", samsungHere, samsungDefault))
        val running = known(pending = listOf("de-DE"), downloadable = listOf("de-DE"))
        assertEquals(VoiceRoute.Download(SpeechSource.ON_DEVICE, "de-DE", running = true), choose("de", running, none))
        // Chinese under the name some services give it.
        assertEquals(VoiceRoute.Download(SpeechSource.ON_DEVICE, "cmn-Hans-CN", running = false), choose("zh", samsungHere, none))
    }

    @Test
    fun `a recognizer that does not say what it has is tried`() {
        assertEquals(VoiceRoute.Listen(SpeechSource.ON_DEVICE, "ru-RU", sure = false), choose("ru", unknown, none))
        assertEquals(VoiceRoute.Listen(SpeechSource.DEFAULT, "ru-RU", sure = false), choose("ru", none, unknown, online = true))
    }

    @Test
    fun `nothing there`() {
        assertEquals(VoiceRoute.NoRecognizer, choose("en", none, none))
        assertEquals(VoiceRoute.NoRecognizer, choose("en", none, none, online = true))
        assertEquals(VoiceRoute.NoLanguage, choose("he", samsungHere, none))
    }

    @Test
    fun `the phone's own region is wanted, any other of the language will do`() {
        val both = known(installed = listOf("en-US", "en-GB"))
        assertEquals("en-GB", (choose("en", both, none, locale = Locale.UK) as VoiceRoute.Listen).language)
        assertEquals("en-US", (choose("en", both, none, locale = Locale.GERMANY) as VoiceRoute.Listen).language)
        assertEquals("en-US", (choose("en", samsungHere, none, locale = Locale.UK) as VoiceRoute.Listen).language)
        assertEquals("en-GB", VoiceRoute.wantedTag("en", Locale.UK) { "US" })
        assertEquals("sr", VoiceRoute.wantedTag("sr", Locale.UK) { "" })
    }

    @Test
    fun `Hebrew under its old name, and tags with an underscore`() {
        assertEquals("iw-IL", VoiceRoute.bestTag("he-IL", listOf("en-US", "iw-IL")))
        assertEquals("he_IL", VoiceRoute.bestTag("he-IL", listOf("he_IL")))
        assertEquals("he-IL", VoiceRoute.wantedTag("he", Locale.forLanguageTag("iw-IL")) { "" })
        assertEquals(null, VoiceRoute.bestTag("he-IL", listOf("en-US", "")))
    }
}
