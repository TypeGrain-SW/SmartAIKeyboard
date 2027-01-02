package com.github.dm17ryk.smartaikeyboard.ime

/**
 * Where the keyboard adds a space by itself (#40), as set in Settings > Typing. The defaults are how it
 * always typed: [afterComma] on, [afterPeriod] off, [afterPick] on.
 *
 * - [afterComma]: a comma, semicolon, "!" or "?", also those of Arabic script, typed right after a word gets a space when the next
 *   letter comes ("yes,no" -> "yes, no"); a digit or anything else after it stays glued ("1,000").
 * - [afterPeriod]: likewise a period typed right after a word ("Yes.no" -> "Yes. no"). Off by default,
 *   since a period between letters is often a web address or an abbreviation ("site.com", "e.g.").
 * - [afterPick]: a word, phrase or emoji tapped in the suggestions goes in with a space after it; off,
 *   it goes in alone, ready for a comma or a period.
 *
 * The spaces after punctuation ([afterComma], [afterPeriod]) are never added in fields where correction
 * is off (passwords, e-mail addresses, links): AutocorrectSession checks correctionEnabled. [afterPick]
 * is not checked against it, since no pick can be made there: the suggestion strip shows nothing in
 * those fields, the emoji offered after a space included.
 */
data class AutoSpace(
    val afterComma: Boolean = true,
    val afterPeriod: Boolean = false,
    val afterPick: Boolean = true,
) {
    /** Whether [mark], typed right after a word, gets a space before the next letter. */
    fun after(mark: String): Boolean = when (mark) {
        in COMMA_LIKE -> afterComma
        PERIOD -> afterPeriod
        else -> false
    }

    /** What goes in after a tapped suggestion: a space, or nothing. */
    val pickTrailing: String get() = if (afterPick) " " else ""

    companion object {
        /** The marks the comma's switch covers. The Urdu full stop too: unlike a period, it is in no address and no abbreviation (#1291). */
        val COMMA_LIKE = setOf(",", ";", "!", "?", "،", "؛", "؟", "۔")
        const val PERIOD = "."
    }
}
