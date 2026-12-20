package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensVoice
import java.util.Locale

/** What speaks for [LensSpeech]: the system's text to speech, or a fake in the tests. */
interface LensSpeaker {
    /** Says [text] in [locale] (or the closest the engine has), cutting off whatever is being said. */
    fun say(text: String, locale: Locale)

    /** Stops what is being said and drops what waits for the engine (the field changed). */
    fun stop()

    /** Lets go of the engine. */
    fun shutdown()
}

/**
 * Lens mode's speech (#401, "Speak the key in focus"): says the key in focus in the keyboard's language
 * ([language], "en", "ru" or "he"), with the names of the function keys in that language; then, after a
 * hold, that the extra characters opened and each one as it gets focus. Nothing is said while [allowed]
 * is false (a password or other private field), nothing said is logged, and only a voice on the phone
 * speaks: never one that needs the network.
 */
class LensSpeech(
    private val context: Context,
    private val language: () -> String,
    private val allowed: () -> Boolean,
    private val speaker: LensSpeaker = TtsSpeaker(context, allowed),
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

    /**
     * Stops speaking and forgets what waits: the focus was lost or the touch cancelled, or the field changed
     * (it may be a password field now).
     */
    override fun stop() = speaker.stop()

    fun shutdown() = speaker.shutdown()

    companion object {
        /** The locale of the keyboard language [code]; the phone's own for none. */
        fun localeOf(code: String): Locale = if (code.isBlank()) Locale.getDefault() else Locale.forLanguageTag(code)

        /**
         * The voice of [voices] to speak [wanted] with: one installed on the phone that needs no network, in
         * [wanted]'s language (its country first), else the phone's language, else US English; null when there
         * is none, and then nothing is said: the keys typed never leave the phone.
         */
        fun offlineVoice(voices: Collection<Voice>, wanted: Locale): Voice? {
            val usable = voices.filter {
                !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }
            for (locale in listOf(wanted, Locale.getDefault(), Locale.US)) {
                val same = usable.filter { languageOf(it.locale) == languageOf(locale) }
                (same.firstOrNull { it.locale.country == locale.country } ?: same.firstOrNull())?.let { return it }
            }
            return null
        }

        /** [locale]'s language as a tag ("he", not the old "iw"). */
        private fun languageOf(locale: Locale): String = locale.toLanguageTag().substringBefore('-')
    }
}

/**
 * The system's text to speech for [LensSpeech]: what is asked before the engine is ready is said once it
 * is, if [allowed] still is (the field may have changed meanwhile); the voice is one on the phone, never a
 * network one ([LensSpeech.offlineVoice]); with none, nothing is said.
 */
private class TtsSpeaker(context: Context, private val allowed: () -> Boolean) : LensSpeaker {
    private var ready = false
    private var waiting: Pair<String, Locale>? = null
    private var spokenIn: Locale? = null
    private var voice: Voice? = null

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        val pending = waiting
        waiting = null
        if (ready && allowed()) pending?.let { (text, locale) -> say(text, locale) }
    }

    override fun say(text: String, locale: Locale) {
        if (!ready) {
            waiting = text to locale
            return
        }
        if (locale != spokenIn) {
            spokenIn = locale
            val voices = runCatching { tts.voices }.getOrNull().orEmpty()
            voice = LensSpeech.offlineVoice(voices, locale)?.takeIf { tts.setVoice(it) == TextToSpeech.SUCCESS }
        }
        if (voice == null) return
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
    }

    override fun stop() {
        waiting = null
        if (ready) tts.stop()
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
