package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.random.Random

/**
 * The inputs of the evals that draw their words from the dictionary instead of from a file (#550): the
 * evals call these functions to sample, and [FrozenEval.consumedWords] calls the same ones, so the frozen
 * split can never share a word with them.
 * - The top [TOP_RANKS] words: [CorrectorEvalTest]'s pools and LargeKeysEvalTest's (RegressionSetTest's
 *   clean words are the first 5000 of them).
 * - [HebrewPrefixTest]'s PREFIX-EVAL words: ranks [PREFIX_EVAL_FROM] to [PREFIX_EVAL_TO].
 */
internal object DictionaryEvalInputs {

    /** The tuning evals' typo pools are the dictionary's first [TOP_RANKS] words. */
    const val TOP_RANKS = 20000

    /**
     * Words taken out of the first [TOP_RANKS] since the frozen split was made: "ifyou" and "ifwe" (#931), and "dont", "im",
     * "thats", "whats", "youre", "didnt", "hes", "ive" and "theres" (#921); in Hebrew "לעזעזל", "כלכך" and
     * "לעזאזאל" (#984); in Russian "ёто" (#1016) and 26 garbled words (#1052); and "בנתיים" and
     * "пасибо", "орошо", "еперь", "онечно", "ейчас", "нравитс" and "кажетс" (#1236). The pool is that much shorter instead of taking in the next words, some of which the frozen split holds.
     */
    private val TAKEN_OUT = mapOf("en" to 11, "he" to 4, "ru" to 34)

    const val PREFIX_EVAL_SEED = 504
    /** The PREFIX-EVAL words: ranks [PREFIX_EVAL_FROM] to [PREFIX_EVAL_TO], [PREFIX_EVAL_MIN_LETTERS] letters or more. */
    const val PREFIX_EVAL_FROM = 3000
    const val PREFIX_EVAL_TO = 60_000
    const val PREFIX_EVAL_MIN_LETTERS = 5
    const val PREFIX_EVAL_WORDS = 1000

    /**
     * The words of [lexicon] in rank order without the Hebrew words with a geresh (#761) and without the words
     * of he.txt's "#added" block (#761, #868) and the names of its "#generated" block, of which the towns have counts that
     * rank them among the corpus words (#764): the evals draw from the list as it was before they were added, so
     * the frozen split keeps its guarantee and every draw stays the same. The words with an apostrophe of another
     * language ("don't") stay in it.
     */
    fun rankedWords(lexicon: Lexicon, lang: String): List<String> {
        if (lang != "he") return lexicon.words()
        val added = addedWords(lang) + generatedWords(lang)
        return lexicon.words().filter { '\'' !in it && it !in added }
    }

    /** The first [TOP_RANKS] words of [lexicon], in rank order, without room for the words [TAKEN_OUT] of them. */
    fun topWords(lexicon: Lexicon, lang: String = ""): List<String> =
        rankedWords(lexicon, lang).take(TOP_RANKS - (TAKEN_OUT[lang] ?: 0))

    /** The longest of [prefixes] that [word] starts with and leaves a stem [lex] knows, or null. */
    fun prefixOf(word: String, lex: Lexicon, prefixes: List<String>): String? = prefixes.sortedByDescending { it.length }.firstOrNull { p ->
        word.length - p.length >= AttachedPrefixes.MIN_STEM && word.startsWith(p) && lex.contains(word.substring(p.length))
    }

    /**
     * PREFIX-EVAL's words: [heldOut] are dictionary words a prefix and another word make ("ב" + "מרגרינה"),
     * [plain] words no prefix reads. Draws from [rnd], which the eval goes on using for its typos.
     */
    class PrefixEvalWords(val heldOut: Set<String>, val plain: List<String>)

    fun hebrewPrefixEval(rnd: Random): PrefixEvalWords {
        val prefixes = TestData.source("he").rules.wordPrefixes
        // Drawn from the list as the file has it, so the words misspell/he.txt takes out of it (#984) move no draw. They are
        // skipped at the end: no known words any more.
        val full = TestData.rawLexicon("he")
        val misspelled = TestData.misspellings("he").words
        // Drawn as from the corpus words: a stem that is only a generated name (#748) moves no word in or out.
        val generated = generatedWords("he")
        val added = addedWords("he")
        val corpus = { w: String -> w !in generated && w !in added && '\'' !in w && full.contains(w) }
        val letters = TestData.letterRows("he").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val band = rankedWords(full, "he").let { ranked -> ranked.subList(PREFIX_EVAL_FROM, minOf(PREFIX_EVAL_TO, ranked.size)) }
            .filter { w -> w.length >= PREFIX_EVAL_MIN_LETTERS && w.all { it in letters } }
        val heldOut = band.filter { w -> corpusPrefixOf(w, corpus, prefixes) != null }.shuffled(rnd).take(PREFIX_EVAL_WORDS).toSet()
        val plain = band.filter { w -> w !in heldOut && prefixes.none { w.startsWith(it) && corpus(w.substring(it.length)) } }
            .shuffled(rnd).take(PREFIX_EVAL_WORDS)
        return PrefixEvalWords(heldOut - misspelled, plain - misspelled)
    }

    private fun corpusPrefixOf(word: String, known: (String) -> Boolean, prefixes: List<String>): String? =
        prefixes.sortedByDescending { it.length }.firstOrNull { p ->
            word.length - p.length >= AttachedPrefixes.MIN_STEM && word.startsWith(p) && known(word.substring(p.length))
        }

    /** The words after the first "#generated" line of [lang]'s word list: names the tools added, not corpus words. */
    private fun generatedWords(lang: String): Set<String> =
        java.io.File(TestData.moduleDir, "src/main/assets/dict/$lang.txt").readLines(Charsets.UTF_8)
            .dropWhile { !it.startsWith("#generated") }.filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.substringBefore('\t').lowercase() }.toSet()

    /** The words of [lang]'s "#added" block: the lines between its "#added" and "#generated" lines. */
    private fun addedWords(lang: String): Set<String> =
        java.io.File(TestData.moduleDir, "src/main/assets/dict/$lang.txt").readLines(Charsets.UTF_8)
            .dropWhile { !it.startsWith("#added") }.drop(1).takeWhile { !it.startsWith("#generated") }
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t').lowercase() }.toSet()

    /** Every word the dictionary-sampled evals of [lang] type or leave out. */
    fun words(lang: String): Set<String> {
        val out = HashSet(topWords(TestData.lexicon(lang), lang))
        if (lang == "he") hebrewPrefixEval(Random(PREFIX_EVAL_SEED)).let { out += it.heldOut; out += it.plain }
        return out
    }
}
