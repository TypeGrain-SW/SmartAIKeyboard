package com.github.dm17ryk.smartaikeyboard.ime

/**
 * When the keyboard says that a language types without corrections (#698): its corrector could not be
 * built, as when the APK's own compiled word list is damaged and there is no text to read instead.
 * Typing still works; the user is told once for each language while the keyboard runs, not at every
 * field or switch.
 */
internal object CorrectionsNotice {
    /**
     * Whether to tell the user now that [lang] has no corrections: only when it [loaded] no corrector,
     * and the first time for [lang] in [told], which this adds it to.
     */
    fun shouldTell(told: MutableSet<String>, lang: String, loaded: Boolean): Boolean = !loaded && told.add(lang)
}
