package com.github.dm17ryk.smartaikeyboard.engine

/** The one place where a [Corrector] gets assembled (app and tests); per-language rules are [LanguageRules]. */
object Languages {

    /**
     * The letter model of a dictionary: trained on its words and on the words [misspellings] left out of it,
     * which keep the shape of real words ("вобщем") or are garbled ones it always learned from (#1052).
     * The model then stays the one of the whole word list, and no unknown word is judged
     * differently because the table took words out (#205). A table word the list never had ("дезайнер",
     * #497) is no word the model learns from.
     *
     * Nor is a generated form ([Lexicon.countedWords], #246): the model learns each word once, so
     * the many forms of one stem the list was filled in with would weigh that stem's letters many
     * times over. Trained on them, it judged unknown Russian words about one log unit less likely:
     * of the 1298 held-out rare words the dictionary still lacks, the evals changed 221 (17.0%),
     * against 202 (15.6%) before the forms were added, and 15.6% again with them left out here.
     *
     * A compiled word list has the model in its file ([CharModel.compiled], #644 stage 3), made from the same words
     * while every word left out of it is one of [misspellings], as in the app.
     */
    fun charModel(lexicon: Lexicon, misspellings: Misspellings = Misspellings.EMPTY): CharModel =
        (if (misspellings.leftOut.containsAll(lexicon.leftOut)) CharModel.compiled(lexicon) else null)
            // One word at a time (#644): a mapped list makes each word a String only while it is counted.
            ?: CharModel.train((lexicon.countedWordSequence() + misspellings.leftOut.asSequence().filter { it in lexicon.leftOut }).asIterable())

    /**
     * The word list of [source] without [misspellings] (#205): the file compiled at build time and
     * mapped ([LanguageSource.mapLexicon], #644), which keeps the words off the Java heap. When there
     * is none, or it cannot be mapped (no room for a copy, an old format, a damaged file, other
     * misspellings left out, a file that breaks the reader), [fallBack] is told why, and the same file
     * is read whole into the heap ([LanguageSource.readLexicon], #698), with the same words, ids and
     * trie. When that fails too, [readFailed] is told why, and the list is built from its text where
     * the language has one (a test's assets, a language pack; the APK has none). Null when the
     * language has no words that can be read: it then types without corrections.
     *
     * [damaged] holds the languages whose file was found damaged before (a [LexiconFormatException]:
     * its format, its length or its CRC): it is filled here, and such a file is not read again
     * ([readFailed] is told so, with no error). A file in the APK does not change while the app runs,
     * so the app keeps this for the life of its process, and a damaged file is not inflated whole
     * again at every switch to its language. Any other error is no damage: running out of memory
     * goes to the caller as it is, and another IOException or RuntimeException of the read is thrown
     * on when there is no text either, so the caller can read the file again later.
     */
    fun lexicon(
        source: LanguageSource,
        misspellings: Misspellings,
        readFailed: (reason: String, error: Exception?) -> Unit = { _, _ -> },
        damaged: MutableSet<String>? = null,
        fallBack: (reason: String, error: Exception?) -> Unit,
    ): Lexicon? {
        try {
            val mapped = source.mapLexicon()
            if (mapped != null) return LexiconFile.open(mapped.buffer, misspellings.leftOut, checkBody = !mapped.bodyChecked)
            fallBack("${source.id} has no compiled word list", null)
        } catch (e: java.io.IOException) {
            // LexiconFormatException too: an old, damaged or mismatched file.
            fallBack("cannot use the compiled word list of ${source.id}: ${e.message}", e)
        } catch (e: RuntimeException) {
            // A file the checks let through that still breaks the reader (an index out of its bounds).
            fallBack("cannot read the compiled word list of ${source.id}: $e", e)
        }
        // An error reading the file that is no damage (an IOException of the stream, a reader that
        // broke): thrown on when the language has no text either, so the caller tries again later.
        var unread: Exception? = null
        if (damaged != null && source.id in damaged) {
            readFailed("the compiled word list of ${source.id} was found damaged before; not read again", null)
        } else {
            try {
                // Its CRC is checked as it opens: a bad block of the APK shows here, as a format error.
                val read = source.readLexicon()
                if (read != null) return LexiconFile.open(read, misspellings.leftOut, checkBody = true)
            } catch (e: LexiconFormatException) {
                // Damaged, cut off, grown, of another version: the file itself, which stays so.
                damaged?.add(source.id)
                readFailed("cannot read the compiled word list of ${source.id} into memory: ${e.message}", e)
            } catch (e: java.io.IOException) {
                unread = e
                readFailed("cannot read the compiled word list of ${source.id} into memory: ${e.message}", e)
            } catch (e: RuntimeException) {
                unread = e
                readFailed("cannot read the compiled word list of ${source.id} into memory: $e", e)
            }
        }
        val text = source.open(LanguageEntry.WORDS)?.use { Lexicon.load(it, misspellings.leftOut, Casing.of(source.id)) }
        if (text == null && unread != null) throw unread
        return text
    }

    /**
     * The word pairs of [source] over [lexicon] ([lexicon]'s result): those compiled into its file
     * (#644 stage 2), mapped or read into the heap with it, or, for a word list built from its text,
     * those of the text, with the same counts. Null when the language has no pairs.
     */
    fun bigrams(source: LanguageSource, lexicon: Lexicon): BigramModel? =
        BigramModel.compiled(lexicon, Casing.of(source.id))
            ?: source.open(LanguageEntry.BIGRAMS)?.use { BigramModel.load(it, lexicon, Casing.of(source.id)) }

    /** The misspellings of [source] with their endings; [Misspellings.EMPTY] when it has none. */
    fun misspellings(source: LanguageSource): Misspellings =
        (source.open(LanguageEntry.MISSPELLINGS)?.use { Misspellings.load(it, Casing.of(source.id)) } ?: Misspellings.EMPTY)
            .let { table -> source.open(LanguageEntry.MISSPELLED_ENDINGS)?.use(table::withEndings) ?: table }

    /** The proper nouns of [source]; [ProperNouns.EMPTY] when it has none. */
    fun properNouns(source: LanguageSource): ProperNouns =
        source.open(LanguageEntry.NAMES)?.use { ProperNouns.load(it, Casing.of(source.id)) } ?: ProperNouns.EMPTY

    /** The rude words of [source] (#907), with the prefixes its language attaches; [RudeWords.EMPTY] when it has none. */
    fun rudeWords(source: LanguageSource): RudeWords =
        source.open(LanguageEntry.RUDE)?.use { RudeWords.load(it, source.rules.wordPrefixes) } ?: RudeWords.EMPTY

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
        /** The language's capital and small letters (#1100); the lists above must be loaded with it. */
        casing: Casing = Casing.PLAIN,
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
        equivalentLetters = rules.equivalentLetters,
        finalForms = rules.finalForms,
        wordMarks = rules.wordMarks,
        rareSpellingSlipLength = rules.rareSpellingSlipLength,
        gluedParticles = rules.gluedParticles,
        letterMarks = rules.letterMarks,
        nounRules = NounRules.of(rules, lexicon, properNouns, bigrams, casing),
        elidedParts = rules.elidedParts.toSet(),
        casing = casing,
    )
}
