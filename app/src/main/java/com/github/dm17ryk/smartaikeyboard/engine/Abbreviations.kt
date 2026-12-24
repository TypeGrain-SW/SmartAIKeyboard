package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader

/**
 * Known abbreviations of one language and how they are written (#139): "usa" is "USA", "сша" is
 * "США", and Hebrew, which has no capitals, puts gershayim before the last letter: "צהל" is "צה״ל".
 *
 * Read from assets/abbrev/<lang>.txt, one written form per line. "#" starts a comment. A form
 * followed by " ?" is also an ordinary word ("US" and "us", "IT" and "it"): it is only offered as a
 * suggestion, never put in by itself.
 *
 * A form that ends in a period is a short form ("др.", "напр.", "approx."; #795): it is never put in
 * for a word typed without one. When the user types its period, the word stays as typed ([atPeriod]),
 * where the corrector would otherwise put in a word one slip away ("др." was "до."). Marked " ?", it is
 * only offered on the strip, and the correction at its period goes on as before: a slip of a frequent
 * word types it too often ("кв.", "ст."). Marked " ^", it stays only with the user's own capital ("Мих.",
 * "Mr."); typed in lower case it is judged as before. Both marks, " ? ^", offer a form only for a word
 * the user wrote with its capital ("Дм." for "Дм", never for the decimetre "дм").
 * A downloaded abbreviations pack (LanguageManifest abbrev.tsv) with short forms needs a minimum app
 * version: a build before #795 reads "др." as an abbreviation that is always put in, so every "др"
 * typed became "др.", and "Мих. ^" made every "мих" "Мих.".
 */
class Abbreviations(entries: List<Entry>) {

    /** [capitalOnly]: a short form marked " ^", which stays only with the user's own capital (see the class). */
    data class Entry(val form: String, val ambiguous: Boolean, val capitalOnly: Boolean = false) {
        /** How it is typed without its capitals and marks: "usa" for "USA", "צהל" for "צה״ל". */
        val typed: String get() = keyOf(form)

        /** A short form, written with its period ("др."): only read at a typed period. */
        val isShortForm: Boolean get() = form.endsWith('.')
    }

    /** The abbreviations, short forms left out. */
    val entries: List<Entry> = entries.filterNot { it.isShortForm }

    private val byKey: Map<String, Entry> = this.entries.associateBy { keyOf(it.form) }

    /** The short forms ("др."), read only at a typed period ([shortForm]). */
    val shortForms: List<Entry> = entries.filter { it.isShortForm }

    /** The short forms by key, those marked " ^" apart: "Ст. ^" stays where "ст. ?" is only offered. */
    private val shortByKey: Map<String, Entry> = shortForms.filterNot { it.capitalOnly }.associateBy { keyOf(it.form) }
    private val capitalShortByKey: Map<String, Entry> = shortForms.filter { it.capitalOnly }.associateBy { keyOf(it.form) }

    val size: Int get() = byKey.size

    /**
     * The abbreviation [typed] spells, whatever its case or marks; null if none. A Hebrew word typed
     * with a final letter ("בעם", "in a people") is a word of its own, not the abbreviation "בע״מ".
     */
    fun lookup(typed: String): Entry? = byKey[keyOf(typed)]

    /**
     * The short form [typed] spells when its period follows (#795), whatever its case ("Др.", "ДР.");
     * one marked " ^" only where the user's own Shift put in its first capital ([ownCapital]). Null if none.
     */
    fun shortForm(typed: String, ownCapital: Boolean): Entry? {
        val key = keyOf(typed)
        if (ownCapital && typed.firstOrNull()?.isUpperCase() == true) capitalShortByKey[key]?.let { return it }
        return shortByKey[key]
    }

    /**
     * Whether [word], as written, is one of these abbreviations and not an ordinary word: any case of
     * one that is never an ordinary word ("ии" is "ИИ"); one that also is ("ООО" and the drawn-out
     * "ооо") only in the capitals it is written with.
     */
    fun isAbbreviation(word: String): Boolean {
        val entry = lookup(word) ?: return false
        return !entry.ambiguous || unmarked(word) == unmarked(entry.form)
    }

    companion object {
        val EMPTY = Abbreviations(emptyList())

        /** The marks a written form has and a typed one may lack: periods, geresh, gershayim, quotes. */
        private const val MARKS = ".'\"׳״"
        private const val AMBIGUOUS = "?"
        private const val CAPITAL_ONLY = "^"

        internal fun keyOf(word: String): String = unmarked(word).lowercase()

        private fun unmarked(word: String): String = word.filterNot { it in MARKS }

        fun load(reader: BufferedReader): Abbreviations = Abbreviations(
            reader.lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .map { line ->
                    val parts = line.split(Regex("\\s+"))
                    val marks = parts.drop(1)
                    Entry(parts[0], ambiguous = AMBIGUOUS in marks, capitalOnly = CAPITAL_ONLY in marks)
                }
                .toList(),
        )
    }
}
