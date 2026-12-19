package com.github.dm17ryk.smartaikeyboard.engine

/**
 * The rules of one language that the [Corrector] needs beyond its word lists (#476), as data: a
 * language with no special rules takes [DEFAULT] and needs no code. The bundled languages get
 * theirs from [builtIn] ([KnownLanguages]); a language pack will give them in its manifest.
 */
data class LanguageRules(
    /**
     * Prefixes the language attaches to the next word (Hebrew ו+ה+בית = "והבית"): a known word
     * behind one is a valid word.
     */
    val wordPrefixes: List<String> = emptyList(),
    /** Letters with a separate final form (Hebrew כמנפצ): the regular form never ends a word. */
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
) {
    /** Whether [word] keeps the spelling rules: false for a word ending in a [nonFinalLetters] letter. */
    fun isPlausibleSpelling(word: String): Boolean = word.isEmpty() || word.last() !in nonFinalLetters

    /** Pairs of letters that are practically the same key: [equivalentLetters] and [finalForms]. */
    val sameKeyLetters: Map<Char, Char> get() = equivalentLetters + finalForms

    /** [spellingKey] of [word] by these rules' [equivalentLetters]. */
    fun spellingKey(word: String): String = spellingKey(word, equivalentLetters)

    companion object {
        /** A language with no special rules. */
        val DEFAULT = LanguageRules()

        /** Hebrew attaches prepositions, the article and conjunctions to the next word. */
        val HEBREW = LanguageRules(
            wordPrefixes = listOf(
                "ו", "ה", "ב", "כ", "ל", "מ", "ש",
                "וה", "וב", "וכ", "ול", "ומ", "וש", "שה", "שב", "שכ", "של", "שמ", "כש", "מה",
                "וכש", "ושה", "כשה", "ומה", "ושב", "ושל",
            ),
            nonFinalLetters = "כמנפצ",
            hyphenParticles = null,
            finalForms = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ'),
            wordMarks = "׳״",
        )

        /** Russian indefinite particles: "кто-то", "где-либо", "что-нибудь", "кое-что" (#177); ё written as е. */
        val RUSSIAN = LanguageRules(
            hyphenParticles = HyphenParticles(suffixes = listOf("то", "либо", "нибудь"), prefixes = listOf("кое")),
            equivalentLetters = mapOf('ё' to 'е'),
        )

        /** The rules of a language bundled with the app ([KnownLanguages]); [DEFAULT] for any other. */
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
