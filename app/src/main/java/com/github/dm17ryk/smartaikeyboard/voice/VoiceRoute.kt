package com.github.dm17ryk.smartaikeyboard.voice

import java.util.Locale

/** What voice typing can do on this phone for one keyboard language ([VoiceRoute.choose]). */
sealed interface VoiceRoute {
    /**
     * Listen with [source] in [language]. [sure]: the recognizer reports the language; otherwise it does not
     * say what it has, and trying tells (error 12 or 13 when it is not there).
     */
    data class Listen(val source: SpeechSource, val language: String, val sure: Boolean) : VoiceRoute

    /**
     * [source] can download [language] to this phone; [running]: it is doing so already. [asked]: the user wants it,
     * but nothing says yet that it runs: Android may still ask, have been told no, or wait for a network.
     */
    data class Download(val source: SpeechSource, val language: String, val running: Boolean, val asked: Boolean = false) : VoiceRoute

    /** Not on this phone; the default service, which may go online, could be tried once the user allows that. */
    data object NeedsOnline : VoiceRoute

    /** Nothing on this phone has the language. */
    data object NoLanguage : VoiceRoute

    /** This phone has no speech recognition at all. */
    data object NoRecognizer : VoiceRoute

    companion object {
        /**
         * The way to listen to the keyboard language [keyboard] ("en"), from what this phone's recognizers
         * said of themselves. The on-device one comes first, always. The default service may go online
         * without telling, so [onlineAllowed] (the user's consent, and no incognito) decides whether it is
         * used at all, for a language it has on the phone too. With consent it is also tried for a language it does
         * not list: some do not report their online languages (#53).
         * [locale] tells which variant is wanted when there are several ("en-GB" on a British phone).
         */
        fun choose(
            keyboard: String,
            onDevice: SpeechSupport,
            default: SpeechSupport,
            onlineAllowed: Boolean,
            locale: Locale = Locale.getDefault(),
            regionOf: (String) -> String = { "" },
        ): VoiceRoute {
            val wanted = wantedTag(keyboard, locale, regionOf)
            fun match(tags: List<String>) = bestTag(wanted, tags)

            val here = (onDevice as? SpeechSupport.Known)?.languages
            here?.let { match(it.installed) }?.let { return Listen(SpeechSource.ON_DEVICE, it, sure = true) }
            if (onDevice == SpeechSupport.Unknown) return Listen(SpeechSource.ON_DEVICE, wanted, sure = false)

            val download = here?.let { langs ->
                match(langs.pending)?.let { Download(SpeechSource.ON_DEVICE, it, running = true) }
                    ?: match(langs.downloadable)?.let { Download(SpeechSource.ON_DEVICE, it, running = false) }
            }
            if (onlineAllowed && default != SpeechSupport.None) {
                val there = (default as? SpeechSupport.Known)?.languages
                there?.let { match(it.installed) ?: match(it.online) }
                    ?.let { return Listen(SpeechSource.DEFAULT, it, sure = true) }
                return download ?: Listen(SpeechSource.DEFAULT, wanted, sure = false)
            }
            return when {
                download != null -> download
                default != SpeechSupport.None -> NeedsOnline
                onDevice == SpeechSupport.None -> NoRecognizer
                else -> NoLanguage
            }
        }

        /** The tag to ask for: [keyboard] with the phone's own region when it speaks that language, else the usual one ([regionOf]). */
        internal fun wantedTag(keyboard: String, locale: Locale, regionOf: (String) -> String): String {
            val asked = Locale.forLanguageTag(keyboard)
            if (asked.country.isNotEmpty()) return asked.toLanguageTag()
            val region = if (sameLanguage(asked, locale)) locale.country else ""
            val country = region.ifEmpty { regionOf(asked.toLanguageTag()) }
            return if (country.isEmpty()) asked.toLanguageTag()
            else Locale.Builder().setLocale(asked).setRegion(country).build().toLanguageTag()
        }

        /** The tag of [tags], as the recognizer wrote it, that fits [wanted] best: its region, else none, else the first of its language. */
        internal fun bestTag(wanted: String, tags: List<String>): String? {
            val want = Locale.forLanguageTag(wanted)
            val same = tags.filter { sameLanguage(Locale.forLanguageTag(it.replace('_', '-')), want) }
            fun country(tag: String) = Locale.forLanguageTag(tag.replace('_', '-')).country
            return same.firstOrNull { country(it) == want.country }
                ?: same.firstOrNull { country(it).isEmpty() }
                ?: same.firstOrNull()
        }

        /** The same language, whichever way it is written: "he" and the old "iw", "zh" and the "cmn" of some services are one. */
        private fun sameLanguage(a: Locale, b: Locale): Boolean = a.language.isNotEmpty() && plain(a) == plain(b)

        private fun plain(locale: Locale): String = when (val l = locale.language) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            "cmn" -> "zh"
            "no" -> "nb"
            else -> l
        }
    }
}
