package com.github.dm17ryk.smartaikeyboard.engine

/**
 * The rules of one language that the [Corrector] needs beyond its word lists (#476), as data: a
 * language with no special rules takes [DEFAULT] and needs no code. Every language gets them from
 * its pack's manifest ([com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest], the "rules"
 * object, field for field): a bundled one through [builtIn], a downloaded one through its PackSource.
 */
data class LanguageRules(
    /**
     * Prefixes the language attaches to the next word (Hebrew ו+ה+בית = "והבית"): a known word
     * behind one is a valid word.
     */
    val wordPrefixes: List<String> = emptyList(),
    /**
     * Letters with a separate final form (Hebrew כמנפצ): the regular form never ends a word that the
     * dictionary does not list. It judges the typos ("סופ" for "סוף", "כספ"), which are put right whatever
     * their count; a word the dictionary has, such as the loan words that do end in פ (טיפ, קליפ, #868), is
     * spelled right ([Corrector.isKnown]).
     */
    val nonFinalLetters: String = "",
    /**
     * Particles written with a hyphen ("кто-то", "кое-что") for the hyphenated words put back
     * ([Hyphens]); null for a language whose hyphens are not put back (Hebrew: no maqaf for now).
     */
    val hyphenParticles: HyphenParticles? = HyphenParticles.NONE,
    /**
     * Letters often written for another in the same word, and the letter each stands for (Russian
     * ё for е: "всё", "все"). Spellings that differ only in them are one word ([spellingKey]), and
     * typing one for the other is nearly free.
     */
    val equivalentLetters: Map<Char, Char> = emptyMap(),
    /**
     * The final forms of letters, and the letter of each (Hebrew ך for כ): the form a letter takes at
     * the end of a word. Typing one for the other is nearly free, and a word's ending is joined to its
     * stem with the right form ([Inflections.join]).
     */
    val finalForms: Map<Char, Char> = emptyMap(),
    /** Marks written inside a word, like a letter (Hebrew geresh and gershayim: "צ׳", "צה״ל"). */
    val wordMarks: String = "",
    /**
     * Typed letters from which a word past the common words may be the word of one spelling slip
     * ([Corrector.Config.spellingSlipRareLength], #803): Russian "арестократия" is "аристократия".
     * [Int.MAX_VALUE]: never. Russian has 10: on the eval sentences with a touch scatter (two seeds) it
     * put right 579 spelling slips of long words with none wrong, changed no word typed right, and of
     * the held-out words the dictionary lacks only "дизориентирован" (itself a misspelling). English
     * stays without: at 10 it changed "sergeivich", one rare word past the spelling eval's guard, and
     * at 11 Russian kept only 60% of its fixes.
     */
    val rareSpellingSlipLength: Int = Int.MAX_VALUE,
    /**
     * Particles of one letter that are written apart but often typed onto the word before them (Russian
     * "ж", "б": "ктож" is "кто ж", #885): the letter is not dropped as a stray press. "": none.
     */
    val gluedParticles: String = "",
    /**
     * Those of [wordMarks] that are written like a letter (Catalan "·": "col·legi", #994): between two letters, such
     * a mark leaves the word one to check, correct and learn. A word with any other mark (Hebrew "צה״ל") is one word
     * too, but is kept as typed.
     */
    val letterMarks: String = "",
    /**
     * Whether every noun has a capital (German, Luxembourgish, #1033): a capital inside a sentence then tells no name,
     * and the word is corrected like one in small letters. The pack's names list has the nouns.
     */
    val nounCapitals: Boolean = false,
    /**
     * The letters written between the nouns of one word (German "s", "n", "en", "es": "Gewichtseinheit"), where the
     * language joins nouns freely; none between them is always right. A word made so counts as known ([NounRules],
     * #1033). null: the language makes no such words. Without
     * [nounCapitals] (Danish "s", "e": "fødselsdagskage", #1087) any word but the commonest may be a part.
     */
    val compoundJoints: List<String>? = null,
    /** Letters written out as others where the keyboard lacks them (German "ae" for "ä", "ss" for "ß", #1033). */
    val digraphs: Map<String, String> = emptyMap(),
    /**
     * Those letters of [digraphs] that are only offered for a word the list has with them written out: "weiss" is
     * right in Switzerland, so "weiß" never replaces it.
     */
    val offeredLetters: String = "",
    /**
     * The short words written onto the next one with an apostrophe, without it (French "l", "d", "qu": "l'homme",
     * Italian "dell": "dell'acqua", #1051): what stands behind one is a word to correct ([correctBehind]).
     */
    val elidedParts: List<String> = emptyList(),
) {
    /**
     * Whether [word] keeps the spelling rules: false for a word ending in a [nonFinalLetters] letter. A word the
     * dictionary lists is right whatever this says ([Corrector.isKnown]).
     */
    fun isPlausibleSpelling(word: String): Boolean = word.isEmpty() || word.last() !in nonFinalLetters

    /** Pairs of letters that are practically the same key: [equivalentLetters] and [finalForms]. */
    val sameKeyLetters: Map<Char, Char> get() = equivalentLetters + finalForms

    /** [spellingKey] of [word] by these rules' [equivalentLetters]. */
    fun spellingKey(word: String): String = spellingKey(word, equivalentLetters)

    companion object {
        /** A language with no special rules. */
        val DEFAULT = LanguageRules()

        /**
         * The rules of a language bundled with the app ([KnownLanguages], from its manifest in
         * assets/langpacks/<id>/manifest.json); [DEFAULT] for any other.
         */
        fun builtIn(lang: String): LanguageRules = KnownLanguages.byId(lang)?.rules ?: DEFAULT

        /**
         * The same text for spellings of one word that differ only in a letter written either way
         * ([equivalentLetters]): Russian "всё" and "все". Lower case.
         */
        fun spellingKey(word: String, equivalentLetters: Map<Char, Char>): String {
            val lower = word.lowercase()
            if (equivalentLetters.isEmpty() || lower.none { it in equivalentLetters }) return lower
            return buildString(lower.length) { for (c in lower) append(equivalentLetters[c] ?: c) }
        }
    }
}
