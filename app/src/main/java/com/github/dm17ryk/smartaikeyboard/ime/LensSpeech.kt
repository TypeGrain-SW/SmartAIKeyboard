package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensVoice
import java.util.Locale

/** What speaks for [LensSpeech]: the system's text to speech, or a fake in the tests. */
interface LensSpeaker {
    /**
     * Says what [text] gives in the language of the voice that speaks: one for [locale], or the closest the
     * phone has (it may be another language). It cuts off whatever is being said, except an [announcement]
     * still being said: what comes after one waits for its end, only the latest of it. Blank text is not said.
     */
    fun say(locale: Locale, announcement: Boolean, text: (voice: Locale) -> String)

    /** Stops a key or character being said and drops one that waits; an announcement goes on. */
    fun dropFocus()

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
 * speaks: never one that needs the network. The names and the announcement are in the language of the
 * voice that speaks, also when the phone has none for the keyboard's language.
 */
class LensSpeech(
    private val context: Context,
    private val language: () -> String,
    private val allowed: () -> Boolean,
    private val speaker: LensSpeaker = TtsSpeaker(context, allowed),
) : LensVoice {
    /** The resources in a voice's language, for the key names; kept while that language stays. */
    private var localized: Pair<Locale, Context>? = null

    override fun keyFocused(label: String, nameRes: Int) {
        if (nameRes != 0) say { it.getString(nameRes) } else say { label }
    }

    override fun extrasOpened() = say(announcement = true) { it.getString(R.string.lens_extras_open) }

    override fun extraFocused(text: String) = say { text }

    private fun say(announcement: Boolean = false, text: (Context) -> String) {
        if (!allowed()) return
        speaker.say(localeOf(language()), announcement) { voice -> text(localizedFor(voice)) }
    }

    private fun localizedFor(locale: Locale): Context {
        localized?.takeIf { it.first == locale }?.let { return it.second }
        val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(config).also { localized = locale to it }
    }

    /**
     * Stops speaking and forgets what waits: the focus was lost or the touch cancelled, or the field changed
     * (it may be a password field now).
     */
    override fun stop() = speaker.stop()

    override fun focusLost() = speaker.dropFocus()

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
 * network one ([LensSpeech.offlineVoice]); with none, nothing is said. An announcement is said to its end:
 * the latest focus asked meanwhile waits for it, also while the engine starts.
 */
private class TtsSpeaker(context: Context, private val allowed: () -> Boolean) : LensSpeaker {
    private class Said(val locale: Locale, val announcement: Boolean, val text: (Locale) -> String)

    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    /** Asked before the engine is ready: an announcement, if any, then the latest focus. */
    private val waiting = mutableListOf<Said>()
    /** The utterance id of the announcement being said, or null. */
    private var announcing: String? = null
    /** The latest focus asked while [announcing]: said once it ends. */
    private var next: Said? = null
    private var announcements = 0
    private var spokenIn: Locale? = null
    private var voice: Voice? = null
    /** Shut down: nothing more is said, and an engine that connects only now is let go at once. */
    private var closed = false

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (closed) {
            // Connected after the shutdown (the keyboard hid, or Lens went off, while it was binding): a
            // shutdown before the connection had nothing to let go, so it is let go now.
            tts.shutdown()
            return@TextToSpeech
        }
        ready = status == TextToSpeech.SUCCESS
        val pending = waiting.toList()
        waiting.clear()
        if (ready && allowed()) pending.forEach(::speak)
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = ended(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = ended(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = ended(utteranceId)
        })
    }

    override fun say(locale: Locale, announcement: Boolean, text: (voice: Locale) -> String) {
        if (closed) return
        val said = Said(locale, announcement, text)
        if (ready) return speak(said)
        // An announcement makes what waited before it stale; a focus replaces the focus that waited.
        if (announcement) waiting.clear() else waiting.removeAll { !it.announcement }
        waiting += said
    }

    private fun speak(said: Said) {
        if (!said.announcement && announcing != null) {
            next = said
            return
        }
        val spoken = voiceFor(said.locale) ?: return
        val words = said.text(spoken).takeIf { it.isNotBlank() } ?: return
        val id = if (said.announcement) "$ANNOUNCEMENT${++announcements}" else UTTERANCE
        if (said.announcement) {
            announcing = id
            next = null
        }
        val queued = tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        // Not queued (the engine disconnected): no end of it will come, so nothing waits for one.
        if (!queued && announcing == id) announcing = null
    }

    /** The locale of the voice that speaks for [wanted] (set on the engine), or null with none on the phone. */
    private fun voiceFor(wanted: Locale): Locale? {
        if (wanted != spokenIn) {
            spokenIn = wanted
            val voices = runCatching { tts.voices }.getOrNull().orEmpty()
            voice = LensSpeech.offlineVoice(voices, wanted)?.takeIf { tts.setVoice(it) == TextToSpeech.SUCCESS }
        }
        return voice?.locale
    }

    /** The engine finished [id] (on its own thread): after the announcement, the focus that waited. */
    private fun ended(id: String?) {
        main.post {
            if (id == null || id != announcing) return@post
            announcing = null
            val waited = next
            next = null
            if (waited != null && allowed()) speak(waited)
        }
    }

    override fun dropFocus() {
        waiting.removeAll { !it.announcement }
        next = null
        // A key or character being said stops; an announcement is said to its end.
        if (ready && announcing == null) tts.stop()
    }

    override fun stop() {
        waiting.clear()
        next = null
        announcing = null
        if (ready) tts.stop()
    }

    override fun shutdown() {
        closed = true
        ready = false
        waiting.clear()
        next = null
        announcing = null
        tts.stop()
        tts.shutdown()
    }

    private companion object {
        const val UTTERANCE = "lens"
        const val ANNOUNCEMENT = "lens-announcement-"
    }
}
