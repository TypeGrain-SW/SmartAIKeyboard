package com.github.dm17ryk.smartaikeyboard.engine

import java.text.Normalizer

/** An elided part ([LanguageRules.elidedParts]) and its apostrophe right before a word: "l'" of "l'homme" (#1051). */
data class ElidedPart(
    /** The part in small letters, without its apostrophe. */
    val part: String,
    /** The word before the part, which the whole ("l'homme") is read after, as [Corrector.correct]'s `previous`. */
    val context: String?,
) {
    companion object {
        /** Characters of the text before a word that [endOf] needs: the longest part, its apostrophe and what stands before it. */
        const val READ = 18

        /**
         * The one of [parts] that [text], the text right before a word, ends with, in small letters; null when there is
         * none, or when it is only the end of a longer word or token ("Hall'" is no "all'"). [atFieldStart]: nothing stands before [text].
         */
        fun endOf(text: String, atFieldStart: Boolean, parts: Set<String>): String? {
            if (parts.isEmpty() || text.lastOrNull()?.let { it in APOSTROPHES } != true) return null
            val head = text.dropLast(1)
            val part = head.takeLastWhile(Char::isLetter)
            val before = head.getOrNull(head.length - part.length - 1)
            if (before == null && !atFieldStart || before != null && (before.isLetterOrDigit() || before in APOSTROPHES || Character.getType(before) == Character.NON_SPACING_MARK.toInt())) return null
            return part.lowercase().takeIf { it in parts }
        }

        private const val APOSTROPHES = "'’"
    }
}

/**
 * [Corrector.correct] for [typed], the letters behind [elided] and its apostrophe ("hommr" of "l'hommr", #1051). They
 * are read alone, as any word, and with the part, as the lists have many such words whole ("l'homme"): the whole tells
 * "c'etait" and "jusqu'a" (jusqu'à), where the letters alone do not. The result is about [typed]
 * alone: the part and its apostrophe are never changed.
 */
fun Corrector.correctBehind(
    elided: ElidedPart, typed: String, touches: List<Touch?>? = null, autoCapital: Boolean = false, ownCapital: Boolean = false,
): Corrector.Result {
    val rest = casing.lower(typed)
    val lead = elided.part + "'"
    // A word never to suggest is told with its part and without: "l'homme" and "homme" are two words to that list (#45, #907).
    fun offered(text: String) = !withheld(text, typed) && !withheld(lead + text, lead + typed)
    val alone = correct(typed, null, touches, autoCapital, null, ownCapital).let { read ->
        val kept = read.copy(suggestions = read.suggestions.filter { offered(it.text) })
        if (read.autoCorrection?.let(::offered) != false) kept
        else kept.copy(autoCorrection = null, kept = Corrector.Kept.BLOCKED, capitalized = false, nameCue = false, unlisted = null)
    }
    if (rest.isEmpty() || isOwnWord(rest)) return alone
    if (isListedWhole(lead + rest)) {
        // Right as it is ("aujourd'hui", though "hui" is no word), but for a name's capital ("l'europe").
        if (alone.autoCorrection == null || alone.autoCorrection.equals(typed, ignoreCase = true)) return alone
        return alone.copy(autoCorrection = null, typedIsKnown = true, kept = Corrector.Kept.KNOWN, capitalized = false, nameCue = false, unlisted = null)
    }
    // A capital behind the part is a name's ("d'Artagnan"): only the reading alone knows the rules for names.
    if (typed != rest) return alone
    val whole = correct(lead + rest, elided.context, touches?.let { List<Touch?>(lead.length) { null } + it })
    fun behind(text: String): String? = text.takeIf { it.length > lead.length && it.startsWith(lead, ignoreCase = true) && ' ' !in it }?.substring(lead.length)
    val fix = whole.autoCorrection?.let(::behind)?.takeIf(::offered) ?: return alone
    // A word that is right alone changes only its accents: "jusqu'a", but no rare word the list lacks with this part.
    if (isKnown(rest) && plainLetters(fix) != plainLetters(rest)) return alone
    val offers = whole.suggestions.mapNotNull { s -> behind(s.text)?.takeIf(::offered)?.let { s.copy(text = it) } }
    return alone.copy(
        suggestions = (offers + alone.suggestions).distinctBy { it.text }.take(maxOf(alone.suggestions.size, whole.suggestions.size)),
        autoCorrection = fix, kept = null, capitalized = whole.capitalized, nameCue = false,
        unlisted = whole.unlisted?.let { s -> behind(s.text)?.let { s.copy(text = it) } },
    )
}

/** [word] in small letters without its accents ("été" -> "ete"). */
private fun plainLetters(word: String): String =
    Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
