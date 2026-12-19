package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.speech.tts.TextToSpeech
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensVoice
import java.util.Locale

/** What speaks for [LensSpeech]: the system's text to speech, or a fake in the tests. */
interface LensSpeaker {
    /** Says [text] in [locale] (or the closest the engine has), cutting off whatever is being said. */
    fun say(text: String, locale: Locale)

    /** Lets go of the engine. */
    fun shutdown()
}

/**
 * Lens mode's speech (#401, "Speak the key in focus"): says the key in focus in the keyboard's language
 * ([language], "en", "ru" or "he"), with the names of the function keys in that language; then, after a
 * hold, that the extra characters opened and each one as it gets focus. Nothing is said while [allowed]
 * is false (a password or other private field), and nothing said is logged.
 */
class LensSpeech(
    private val context: Context,
    private val language: () -> String,
    private val allowed: () -> Boolean,
    private val speaker: LensSpeaker = TtsSpeaker(context),
) : LensVoice {
    /** The keyboard's language's resources, for the key names; kept while the language stays. */
    private var localized: Pair<String, Context>? = null

    override fun keyFocused(label: String, nameRes: Int) {
        if (nameRes != 0) say { it.getString(nameRes) } else say { label }
    }

    override fun extrasOpened() = say { it.getString(R.string.lens_extras_open) }

    override fun extraFocused(text: String) = say { text }

    private fun say(text: (Context) -> String) {
        if (!allowed()) return
        val code = language()
        val words = text(localizedFor(code)).takeIf { it.isNotBlank() } ?: return
        speaker.say(words, localeOf(code))
    }

    private fun localizedFor(code: String): Context {
        localized?.takeIf { it.first == code }?.let { return it.second }
        val config = Configuration(context.resources.configuration).apply { setLocale(localeOf(code)) }
        return context.createConfigurationContext(config).also { localized = code to it }
    }

    fun shutdown() = speaker.shutdown()

    companion object {
        /** The locale of the keyboard language [code]; the phone's own for none. */
        fun localeOf(code: String): Locale = if (code.isBlank()) Locale.getDefault() else Locale.forLanguageTag(code)
    }
}

/**
 * The system's text to speech for [LensSpeech]: what is asked before the engine is ready is said once it
 * is; a language the engine lacks falls back to the phone's, then to US English.
 */
private class TtsSpeaker(context: Context) : LensSpeaker {
    private var ready = false
    private var waiting: Pair<String, Locale>? = null
    private var spokenIn: Locale? = null

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) waiting?.let { (text, locale) -> say(text, locale) }
        waiting = null
    }

    override fun say(text: String, locale: Locale) {
        if (!ready) {
            waiting = text to locale
            return
        }
        if (locale != spokenIn) {
            val usable = listOf(locale, Locale.getDefault(), Locale.US).firstOrNull {
                tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE
            } ?: Locale.US
            tts.language = usable
            spokenIn = locale
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
    }

    override fun shutdown() {
        ready = false
        waiting = null
        tts.stop()
        tts.shutdown()
    }

    private companion object {
        const val UTTERANCE = "lens"
    }
}
