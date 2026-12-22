package com.github.dm17ryk.smartaikeyboard.ime

/**
 * When the keyboard says that a language types without corrections (#698): its word list could not be
 * read, as when the APK's own compiled file is damaged and there is no text to read instead, which an
 * update or a reinstall fixes. Not when the heap ran out or something else failed while it was built:
 * that advice would be wrong there, and the language is built again later ([CorrectorRepository.Failure]).
 * Typing still works; the user is told once for each language while the keyboard runs, not at every
 * field or switch.
 */
internal object CorrectionsNotice {
    /**
     * Whether to tell the user now that [lang] has no corrections: only when it [loaded] no corrector
     * because its word list is unreadable ([failure]), and the first time for [lang] in [told], which
     * this adds it to.
     */
    fun shouldTell(told: MutableSet<String>, lang: String, loaded: Boolean, failure: CorrectorRepository.Failure?): Boolean =
        !loaded && failure == CorrectorRepository.Failure.UNREADABLE && told.add(lang)
}
