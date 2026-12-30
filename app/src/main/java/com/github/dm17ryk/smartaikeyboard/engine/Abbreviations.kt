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
 * for a word typed without one. When the user types its period, the word stays as typed ([shortForm]),
 * where the corrector would otherwise put in a word one slip away ("др." was "до."). Marked " ?", it is
 * only offered on the strip, and the correction at its period goes on as before: a slip of a frequent
 * word types it too often ("кв.", "ст."). Marked " ^", it stays only with the user's own capital ("Вл.",
 * "Mrs."); typed in lower case it is judged as before. Both marks, " ? ^", offer a form only for a word
 * the user wrote with its capital ("Дм." for "Дм", never for the decimetre "дм").
 * A short form marked " ~" ([Entry.lowerAfter], #801) is one a lower-case word follows far more often than a
 * capital one ("тыс.", "напр.", "approx."): Shift stays off after its period. After every other form it goes on
 * as after any period, though the form stays as typed ("др.": a capital follows 1224 times, lower case 414, and
 * a line end 1,576; "Mrs." 2605:7, "etc." 725:338, counted in ru and en Wikipedia, Tatoeba and books). The
 * mark is read together with the others (" ^ ~"); a build that does not know it skips it.
 * A pack (LanguageManifest abbrev.tsv) with short forms or these marks says "minFormat": 2
 * (PackFormat, #852): a build before #795 reads "др." as an abbreviation that is always put in, so every "др"
 * typed became "др.", and "Вл. ^" made every "вл" "Вл.".
 */
class Abbreviations(entries: List<Entry>, /** That of the language. */ private val casing: Casing = Casing.PLAIN) {

    /** [capitalOnly]: a short form marked " ^", which stays only with the user's own capital (see the class). */
    data class Entry(val form: String, val ambiguous: Boolean, val capitalOnly: Boolean = false, val lowerAfter: Boolean = false) {
        /** A short form, written with its period ("др."): only read at a typed period. */
        val isShortForm: Boolean get() = form.endsWith('.')
    }

    /** [word] without its capitals and marks, as it is typed: "usa" for "USA", "צהל" for "צה״ל". */
    internal fun keyOf(word: String): String = casing.lower(unmarked(word))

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
     * Whether [head], the letters before a typed mark, open an abbreviation written with gershayim: "צה" in
     * front of the mark of "צה״ל" (#873). Said when the mark is typed, before the letters after it are.
     */
    fun opens(head: String): Boolean {
        val key = keyOf(head)
        if (key.isEmpty()) return false
        return entries.any { entry ->
            entry.form.indices.any { i -> entry.form[i] == GERSHAYIM && keyOf(entry.form.substring(0, i)) == key }
        }
    }

    /** The short form [typed] spells when it ends with a geresh instead of its period ("עמ'" for "עמ."); null if none (#873). */
    fun shortFormAtGeresh(typed: String): Entry? =
        if (typed.length > 1 && typed.last() in GERESHES) shortByKey[keyOf(typed.dropLast(1))] ?: capitalShortByKey[keyOf(typed.dropLast(1))] else null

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
        private const val GERSHAYIM = '״'
        private const val GERESHES = "'׳’"
        private const val AMBIGUOUS = "?"
        private const val CAPITAL_ONLY = "^"
        private const val LOWER_AFTER = "~"

        /** Whether [a] and [b] are the same text when the plain quote is read as the gershayim and the plain apostrophe as the geresh (#873). */
        internal fun sameWritten(a: String, b: String): Boolean = signs(a) == signs(b)

        private fun signs(word: String): String = word.replace('"', GERSHAYIM).replace('\'', '׳').replace('’', '׳')

        private fun unmarked(word: String): String = word.filterNot { it in MARKS }

        fun load(reader: BufferedReader, casing: Casing = Casing.PLAIN): Abbreviations = Abbreviations(
            reader.lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .map { line ->
                    val parts = line.split(Regex("\\s+"))
                    val marks = parts.drop(1)
                    Entry(parts[0], ambiguous = AMBIGUOUS in marks, capitalOnly = CAPITAL_ONLY in marks, lowerAfter = LOWER_AFTER in marks)
                }
                .toList(),
            casing,
        )
    }
}
