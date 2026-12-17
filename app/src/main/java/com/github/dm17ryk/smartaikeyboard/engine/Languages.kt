package com.github.dm17ryk.smartaikeyboard.engine

/** The one place where a [Corrector] gets assembled (app and tests); per-language rules are [LanguageRules]. */
object Languages {

    /**
     * The letter model of a dictionary: trained on its words and on the misspellings left out of it,
     * which keep the shape of real words ("вобщем"). The model then stays the one of the whole word
     * list, and no unknown word is judged differently because the table took words out (#205). A
     * table word the list never had ("дезайнер", #497) is no word the model learns from.
     */
    fun charModel(lexicon: Lexicon, misspellings: Misspellings = Misspellings.EMPTY): CharModel =
        CharModel.train(lexicon.words() + misspellings.words.filter { it in lexicon.leftOut })

    fun buildCorrector(
        /** The language's rules ([LanguageSource.rules]; [LanguageRules.builtIn] for a bundled one). */
        rules: LanguageRules,
        lexicon: Lexicon,
        letterRows: List<List<String>>,
        /** Whether the layout's letter page shows Shift ([KeyGeometry]); false where letters have no case. */
        shiftKey: Boolean,
        config: Corrector.Config = Corrector.Config(),
        /** null: [charModel] of [lexicon] and [misspellings]. */
        charModel: CharModel? = null,
        bigrams: BigramModel? = null,
        abbreviations: Abbreviations = Abbreviations.EMPTY,
        /** Known misspellings; [lexicon] must be loaded without them ([Lexicon.load]). */
        misspellings: Misspellings = Misspellings.EMPTY,
        /** Proper nouns and their written forms (#370); [ProperNouns.EMPTY] for a language without case. */
        properNouns: ProperNouns = ProperNouns.EMPTY,
        /** Where the letters are; null: the standard layout of [letterRows]. */
        geometry: KeyGeometry? = null,
        /** Letters written for others by their sound (#497); [SpellingSlips.EMPTY] for a language without a file. */
        spellingSlips: SpellingSlips = SpellingSlips.EMPTY,
    ): Corrector = Corrector(
        lexicon = lexicon,
        geometry = geometry ?: KeyGeometry(letterRows, shiftKey),
        config = config,
        charModel = charModel ?: charModel(lexicon, misspellings),
        wordPrefixes = rules.wordPrefixes,
        isPlausibleSpelling = rules::isPlausibleSpelling,
        bigrams = bigrams,
        abbreviations = abbreviations,
        hyphenParticles = rules.hyphenParticles,
        misspellings = misspellings,
        properNouns = properNouns,
        spellingSlips = spellingSlips,
    )
}
