package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.MergedManifest
import com.github.dm17ryk.smartaikeyboard.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowTextToSpeech
import org.robolectric.util.ReflectionHelpers
import java.util.Locale

/**
 * Lens mode's speech (#401): the key in focus in the keyboard's language, the function keys by their names
 * in that language, the extra characters as they open and get focus; nothing in a password field.
 */
@RunWith(RobolectricTestRunner::class)
class LensSpeechTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val speaker = FakeSpeaker()
    private var language = "en"
    private var field: EditorInfo? = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }

    private val speech = LensSpeech(
        context,
        language = { language },
        allowed = { field?.let { FieldPrivacy.of(it).remembers } == true },
        speaker = speaker,
    )

    @Test
    fun `the manifest asks to see the speech engines, as Android 11 and later need`() {
        assertTrue(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE in MergedManifest.queriedActions())
    }

    @Test
    fun `the key in focus is said in the keyboard's language`() {
        speech.keyFocused("q", 0)
        language = "ru"
        speech.keyFocused("й", 0)
        language = "he"
        speech.keyFocused("ש", 0)
        assertEquals(
            listOf("q" to Locale.forLanguageTag("en"), "й" to Locale.forLanguageTag("ru"), "ש" to Locale.forLanguageTag("he")),
            speaker.said,
        )
    }

    @Test
    fun `a function key is said by its name, in the keyboard's language`() {
        speech.keyFocused("Delete", R.string.key_name_delete)
        language = "ru"
        speech.keyFocused("Delete", R.string.key_name_delete)
        speech.keyFocused("Space", R.string.key_name_space)
        language = "he"
        speech.keyFocused("Space", R.string.key_name_space)
        assertEquals(listOf("Delete", "Удалить", "Пробел", "רווח"), speaker.said.map { it.first })
    }

    @Test
    fun `the extra characters are announced as they open, then each one in focus`() {
        speech.extrasOpened()
        speech.extraFocused("é")
        language = "ru"
        speech.extrasOpened()
        language = "he"
        speech.extrasOpened()
        assertEquals(
            listOf("Extra characters open", "é", "Дополнительные символы открыты", "תווים נוספים פתוחים"),
            speaker.said.map { it.first },
        )
    }

    @Test
    fun `nothing is said in a password field, nor with no field`() {
        field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        speech.keyFocused("q", 0)
        speech.extrasOpened()
        speech.extraFocused("é")
        field = EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        speech.keyFocused("1", 0)
        field = null
        speech.keyFocused("q", 0)
        assertTrue(speaker.said.isEmpty())
    }

    @Test
    fun `shut down, the speaker is let go`() {
        speech.shutdown()
        assertTrue(speaker.shut)
    }

    @Test
    fun `no language known, the phone's is used`() {
        assertEquals(Locale.getDefault(), LensSpeech.localeOf(""))
    }

    @Test
    fun `stopped, the speaker stops (the field changed)`() {
        speech.stop()
        assertTrue(speaker.stopped)
    }

    @Test
    fun `only a voice on the phone is chosen, in the language asked, never a network one`() {
        val network = voice("he-network", Locale.forLanguageTag("he-IL"), network = true)
        val notInstalled = voice("he-later", Locale.forLanguageTag("he-IL"), features = setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
        val hebrew = voice("he-local", Locale("iw", "IL"))
        val english = voice("en-local", Locale.US)
        assertEquals(hebrew, LensSpeech.offlineVoice(listOf(network, notInstalled, hebrew, english), Locale.forLanguageTag("he")))
        // No Hebrew voice on the phone: the phone's language, then US English.
        val phone = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
            assertEquals(english, LensSpeech.offlineVoice(listOf(network, notInstalled, english), Locale.forLanguageTag("he")))
        } finally {
            Locale.setDefault(phone)
        }
        // Only network voices: none, and nothing is said.
        assertNull(LensSpeech.offlineVoice(listOf(network, voice("en-network", Locale.US, network = true)), Locale.US))
    }

    @Test
    fun `with only a network voice the engine is never asked to speak`() {
        ShadowTextToSpeech.addVoice(voice("en-network", Locale.US, network = true))
        val real = LensSpeech(context, language = { "en" }, allowed = { true })
        ready()
        real.keyFocused("q", 0)
        assertTrue(engine().spokenTextList.isEmpty())
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        val again = LensSpeech(context, language = { "en" }, allowed = { true })
        ready()
        again.keyFocused("q", 0)
        assertEquals(listOf("q"), engine().spokenTextList)
    }

    @Test
    fun `what waits for the engine is not said once the field became a password field, or after a stop`() {
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        var password = false
        val real = LensSpeech(context, language = { "en" }, allowed = { !password })
        val tts = engine()
        real.keyFocused("q", 0) // asked before the engine is ready: it waits
        password = true
        shadowOf(tts).onInitListener.onInit(TextToSpeech.SUCCESS)
        assertTrue("not said in the password field", shadowOf(tts).spokenTextList.isEmpty())

        val other = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts2 = engine()
        other.keyFocused("w", 0)
        other.stop()
        shadowOf(tts2).onInitListener.onInit(TextToSpeech.SUCCESS)
        assertTrue("dropped by the stop", shadowOf(tts2).spokenTextList.isEmpty())

        val third = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts3 = engine()
        third.keyFocused("e", 0)
        shadowOf(tts3).onInitListener.onInit(TextToSpeech.SUCCESS)
        assertEquals("said once ready, the field still allowed", listOf("e"), shadowOf(tts3).spokenTextList)
    }

    @Test
    fun `the extra characters' opening is said to its end, then only the latest one in focus`() {
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        // The engine still starting: the opening and two quick focuses wait.
        val starting = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts = engine()
        starting.extrasOpened()
        starting.extraFocused("é")
        starting.extraFocused("è")
        ready()
        assertEquals("the opening first, not cut off", listOf(OPEN), tts.spokenTextList)
        idle() // the opening ends
        assertEquals(listOf(OPEN, "è"), tts.spokenTextList)

        // The engine ready: two quick focuses right after the opening.
        val running = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts2 = engine()
        ready()
        running.extrasOpened()
        running.extraFocused("é")
        running.extraFocused("è")
        assertEquals(listOf(OPEN), tts2.spokenTextList)
        idle()
        assertEquals(listOf(OPEN, "è"), tts2.spokenTextList)
        // After the opening, each focus cuts off the one before it at once.
        running.extraFocused("ê")
        assertEquals(listOf(OPEN, "è", "ê"), tts2.spokenTextList)
    }

    @Test
    fun `with no voice for the keyboard's language, names are said in the language of the voice that speaks`() {
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        val hebrewKeys = LensSpeech(context, language = { "he" }, allowed = { true })
        val tts = engine()
        ready()
        hebrewKeys.keyFocused("Delete", R.string.key_name_delete)
        hebrewKeys.extrasOpened()
        assertEquals(listOf(context.getString(R.string.key_name_delete), OPEN), tts.spokenTextList)
    }

    @Test
    fun `leaving the extra characters for the room around them lets their opening be said to its end`() {
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        val speech = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts = engine()
        ready()
        speech.extrasOpened()
        speech.extraFocused("é") // waits for the opening's end
        speech.focusLost() // the finger in the room around the characters
        assertFalse("the opening goes on", shadowOf(tts).isStopped)
        idle()
        assertEquals("the character no longer in focus is not said", listOf(OPEN), tts.spokenTextList)
        // A character being said when the focus is lost stops.
        speech.extraFocused("è")
        speech.focusLost()
        assertTrue(shadowOf(tts).isStopped)
    }

    @Test
    fun `an opening the engine could not queue (it disconnected) does not hold back what comes next`() {
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        val speech = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts = engine()
        ready()
        ReflectionHelpers.setField(shadowOf(tts), "shutdown", true) // speak() returns ERROR
        speech.extrasOpened()
        ReflectionHelpers.setField(shadowOf(tts), "shutdown", false) // connected again
        speech.extraFocused("é")
        assertEquals("said at once, not waiting for an opening never queued", listOf("é"), tts.spokenTextList)
    }

    @Test
    fun `an engine that connects after the shutdown is let go at once, and says nothing`() {
        ShadowTextToSpeech.addVoice(voice("en-local", Locale.US))
        val speech = LensSpeech(context, language = { "en" }, allowed = { true })
        val tts = engine()
        speech.keyFocused("q", 0) // waits for the engine
        speech.shutdown()
        // Android 15: a shutdown before the connection has no session to let go.
        ReflectionHelpers.setField(shadowOf(tts), "shutdown", false)
        ready()
        assertTrue("let go once connected", shadowOf(tts).isShutdown)
        speech.keyFocused("w", 0)
        assertEquals(emptyList<String>(), tts.spokenTextList)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The engine the last [LensSpeech] made. */
    private fun engine(): TextToSpeech = ShadowTextToSpeech.getLastTextToSpeechInstance()

    /** The last engine made says it is ready. */
    private fun ready() = shadowOf(engine()).onInitListener.onInit(TextToSpeech.SUCCESS)

    private val TextToSpeech.spokenTextList: List<String> get() = shadowOf(this).spokenTextList

    private fun voice(name: String, locale: Locale, network: Boolean = false, features: Set<String> = emptySet()) =
        Voice(name, locale, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, network, features)

    private companion object {
        const val OPEN = "Extra characters open"
    }

    /** A speaker with a voice for every language: says each text in the language asked. */
    private class FakeSpeaker : LensSpeaker {
        val said = mutableListOf<Pair<String, Locale>>()
        var shut = false
        var stopped = false
        override fun say(locale: Locale, announcement: Boolean, text: (voice: Locale) -> String) { said += text(locale) to locale }
        override fun dropFocus() = Unit
        override fun stop() { stopped = true }
        override fun shutdown() { shut = true }
    }
}
