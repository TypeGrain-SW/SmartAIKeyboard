package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.MergedManifest
import com.github.dm17ryk.smartaikeyboard.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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

    private class FakeSpeaker : LensSpeaker {
        val said = mutableListOf<Pair<String, Locale>>()
        var shut = false
        override fun say(text: String, locale: Locale) { said += text to locale }
        override fun shutdown() { shut = true }
    }
}
