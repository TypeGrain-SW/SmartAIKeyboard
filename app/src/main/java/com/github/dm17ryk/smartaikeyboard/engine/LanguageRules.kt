package com.github.dm17ryk.smartaikeyboard.engine

/**
 * The rules of one language that the [Corrector] needs beyond its word lists (#476), as data: a
 * language with no special rules takes [DEFAULT] and needs no code. The bundled languages get
 * theirs from [builtIn]; a language pack will give them in its manifest.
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
) {
    /** Whether [word] keeps the spelling rules: false for a word ending in a [nonFinalLetters] letter. */
    fun isPlausibleSpelling(word: String): Boolean = word.isEmpty() || word.last() !in nonFinalLetters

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
        )

        /** Russian indefinite particles: "кто-то", "где-либо", "что-нибудь", "кое-что" (#177). */
        val RUSSIAN = LanguageRules(
            hyphenParticles = HyphenParticles(suffixes = listOf("то", "либо", "нибудь"), prefixes = listOf("кое")),
        )

        /** The rules of a language bundled with the app; [DEFAULT] for any other. */
        fun builtIn(lang: String): LanguageRules = when (lang) {
            "he" -> HEBREW
            "ru" -> RUSSIAN
            else -> DEFAULT
        }
    }
}
