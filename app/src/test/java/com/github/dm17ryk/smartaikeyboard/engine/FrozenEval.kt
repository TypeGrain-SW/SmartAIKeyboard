package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import com.github.dm17ryk.smartaikeyboard.engine.Typos.Op

/**
 * The FROZEN split of the corrector evals (#550): cases made once and kept in
 * `src/test/resources/eval/frozen/frozen_<lang>.txt`, to judge a release and nothing else. Never tune
 * [Corrector.Config], the dictionary or a rule against its numbers; if one ever steers a change, make
 * a new split.
 *
 * Why files, not a seed: a seed over the live dictionary gives other cases as soon as the dictionary
 * changes (#246 added Russian forms and the ranks moved). The test reads the files and never makes them;
 * [generate] makes them, only on purpose (`FROZEN_REGEN=1` with a new `FROZEN_SEED`, see [FrozenEvalTest]).
 *
 * Why it is kept apart from the tuning evals: no word of a frozen case occurs in anything another eval
 * reads ([consumedWords]: every held-out sentence, which ContextEvalTest, CorrectorEvalTest's glued
 * pairs, TypingSimulatorTest, HyphenSimTest, ProperNouns*Test and the sim languages type; the held-out
 * rare words; the regression set; and the words the evals that sample the dictionary draw, from
 * [DictionaryEvalInputs], the very functions they call: the top ranks and HebrewPrefixTest's PREFIX-EVAL words).
 *
 * File format, one case per line, tab separated, `#` for comments:
 * - `typo<TAB>OP<TAB>typed<TAB>expected`: [Op] as in the tuning eval. EXTRA_SPACE's typed is `left+right`
 *   (the parts the space split); MISSING_SPACE's expected is `a b`.
 * - `rare<TAB>word`: a valid rare word. The frozen eval loads the dictionary without these words, as a
 *   dictionary that lacks them, and counts how many the corrector changes. Each is unknown to that
 *   corrector under its real rules (a Hebrew prefix plus a known stem is known, so such a word is not chosen).
 *
 * A case whose premise no longer holds (a typo now known, a rare word still known) fails the eval; it is
 * never skipped, since a skip changes the sample and so the numbers.
 */
internal object FrozenEval {

    /**
     * The seed of the first split. A new split needs a new seed ([generate] takes it; the file header
     * records it, [seedOf] reads it back): the same seed over the same dictionary would make the spent
     * split again.
     */
    const val FIRST_SEED = 20261218
    /**
     * Every seed a committed split was made with, oldest first (#752 review): the files keep only the
     * last, and an older one would draw its spent cases again. A new split adds its seed here.
     */
    val SPENT_SEEDS = listOf(FIRST_SEED, 731)
    private val SEED_LINE = Regex("^# seed (-?\\d+);")
    /** Typos per language drawn (those that make another valid word are dropped, so fewer are kept). */
    const val TYPO_DRAWS = 1500
    const val RARE_WORDS = 400
    /** Dictionary ranks the typos' words come from: past the first 20000 the tuning evals draw from. */
    const val TYPO_FIRST_RANK = 20000
    const val TYPO_LAST_RANK = 40000

    class Typo(val op: Op, val typed: String, val expected: String)

    class Cases(val typos: List<Typo>, val rare: List<String>)

    fun file(lang: String) = File(TestData.resourceDir, "eval/frozen/frozen_$lang.txt")

    fun load(lang: String): Cases {
        val typos = ArrayList<Typo>()
        val rare = ArrayList<String>()
        file(lang).readLines(Charsets.UTF_8).forEach { line ->
            if (line.isBlank() || line.startsWith("#")) return@forEach
            val f = line.split('\t')
            when (f[0]) {
                "typo" -> typos += Typo(Op.valueOf(f[1]), f[2], f[3])
                "rare" -> rare += f[1]
                else -> error("frozen_$lang.txt: unknown line '$line'")
            }
        }
        return Cases(typos, rare)
    }

    /** The seed the committed split of [lang] was made with, from its header (`# seed N;`). */
    fun seedOf(lang: String): Int = file(lang).readLines(Charsets.UTF_8).firstNotNullOfOrNull { line ->
        SEED_LINE.find(line)?.groupValues?.get(1)?.toInt()
    } ?: error("frozen_$lang.txt: no '# seed N;' header line")

    /**
     * The seed for a new split: [given] (`FROZEN_SEED`) must be set and differ from every [spent] seed,
     * or regeneration would draw the spent cases again.
     */
    fun newSplitSeed(given: String?, spent: Collection<Int>): Int {
        val seed = requireNotNull(given?.trim()?.toIntOrNull()) {
            "set FROZEN_SEED to a new integer seed: the spent split was made with ${spent.distinct()}"
        }
        require(seed !in spent) { "FROZEN_SEED $seed is the spent split's seed; pick a new one" }
        return seed
    }

    private val WORD = Regex("\\p{L}+")

    /** The name evals' inputs (#643), `eval/names/<name>_<lang>.txt`: the name lists and the sentences. */
    val NAME_EVAL_FILES = listOf("names", "context")

    /** The languages the name evals have inputs for. */
    val NAME_EVAL_LANGUAGES = listOf("en", "ru")

    /** The files of the mixed messages (#977, #980), `eval/mixed/<name>.txt`: a language mark after every word. */
    val MIXED_FILES = listOf("tuning_ru-en", "frozen_ru-en", "tuning_he-en", "frozen_he-en", "tuning_en-es", "frozen_en-es", "tuning_ru-uk", "frozen_ru-uk")
    /** English terms as they stand in Russian and Hebrew text (#1167), read by ClearSlipOtherScriptTest. */
    const val TERMS_FILE = "eval/terms_in_other_script.txt"
    private val LANGUAGE_MARK = Regex("~(\\p{L}+|-)")

    /** Every word, lower case, of [text]. */
    fun wordsOf(text: String): List<String> = WORD.findAll(text.lowercase()).map { it.value }.toList()

    /**
     * Every word the other evals of [lang] read: the held-out sentences (all of them: the evals above
     * type all of them, the simulator the first 150), the held-out rare words, the regression set, the
     * mixed messages (#977: every file, as each has words of two languages), for English the technical terms (#1167), and
     * the words the dictionary-sampled evals draw ([DictionaryEvalInputs.words]).
     */
    fun consumedWords(lang: String): Set<String> {
        val out = HashSet<String>()
        File(TestData.resourceDir, "eval/sentences_$lang.txt").forEachLine(Charsets.UTF_8) { out += wordsOf(it) }
        File(TestData.resourceDir, "eval/heldout_$lang.txt").forEachLine(Charsets.UTF_8) { out += wordsOf(it) }
        RegressionSet.file(lang).takeIf { it.isFile }?.forEachLine(Charsets.UTF_8) { out += wordsOf(it) }
        for (name in NAME_EVAL_FILES) {
            File(TestData.resourceDir, "eval/names/${name}_$lang.txt").takeIf { it.isFile }
                ?.forEachLine(Charsets.UTF_8) { out += wordsOf(it) }
        }
        for (name in MIXED_FILES) {
            File(TestData.resourceDir, "eval/mixed/$name.txt").forEachLine(Charsets.UTF_8) { out += wordsOf(it.replace(LANGUAGE_MARK, "")) }
        }
        if (lang == "en") File(TestData.resourceDir, TERMS_FILE).forEachLine(Charsets.UTF_8) { out += wordsOf(it) }
        out += DictionaryEvalInputs.words(lang)
        return out
    }

    /**
     * Every word of a frozen case: the typed text, what it is meant to be, and the rare words. The two
     * pieces a split word was typed as are left out: a piece such as "in" is a word of any text.
     */
    fun wordsOf(cases: Cases): Set<String> {
        val out = HashSet<String>()
        for (t in cases.typos) { if (t.op != Op.EXTRA_SPACE) out += wordsOf(t.typed); out += wordsOf(t.expected) }
        for (w in cases.rare) out += wordsOf(w)
        return out
    }

    /**
     * The typos of [cases] that [frozen] (the corrector without the rare words) knows as words: each breaks
     * the premise of a typo case. An EXTRA_SPACE's parts may be words, so they are not checked.
     */
    fun knownTypos(cases: Cases, frozen: Corrector): List<String> =
        cases.typos.filter { it.op != Op.EXTRA_SPACE && frozen.isKnown(it.typed) }.map { "${it.op} ${it.typed}" }

    /**
     * The rare words of [cases] that [frozen] still knows without their own entry (in Hebrew an attached
     * prefix plus a known stem, `ל` + `מיקרוגל`): such a word is not a word the dictionary lacks.
     */
    fun knownRareWords(cases: Cases, frozen: Corrector): List<String> = cases.rare.filter(frozen::isKnown)

    /**
     * The first [RARE_WORDS] of [candidates] (in their order) that the corrector without them does not know.
     * Putting a known word back can make a chosen one known again (its stem), so it repeats until none is.
     */
    private fun unknownRareWords(lang: String, candidates: List<String>): List<String> {
        val rejected = HashSet<String>()
        while (true) {
            val chosen = candidates.asSequence().filter { it !in rejected }.take(RARE_WORDS).toList()
            val known = TestData.correctorWithout(lang, chosen.toSet()).let { c -> chosen.filter(c::isKnown) }
            if (known.isEmpty()) return chosen
            rejected += known
        }
    }

    /**
     * Makes the cases of [lang] from the dictionary as it is now, drawn with [seed] (recorded in the header).
     * Only [FrozenEvalTest]'s opt-in test calls it, with a seed that differs from the spent split's.
     */
    fun generate(lang: String, seed: Int): String {
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val consumed = consumedWords(lang)
        fun usable(w: String) = w.length >= 3 && w.all { it in letters } && w !in consumed
        val rnd = Random(seed)

        val rare = unknownRareWords(lang, lexicon.countedWords()
            .filter { (lexicon.rank(it) ?: 0) >= TYPO_LAST_RANK && it.length >= 4 && usable(it) }.sorted().shuffled(Random(seed)))
        val rareSet = rare.toSet()
        // The corrector the cases are scored with; its isKnown is the real recognition (attached prefixes too).
        val frozen = TestData.correctorWithout(lang, rareSet)
        val pool = (TYPO_FIRST_RANK until minOf(TYPO_LAST_RANK, lexicon.size)).map(lexicon::word).filter(::usable)
        val common = pool.take(2000)

        val lines = ArrayList<String>()
        repeat(TYPO_DRAWS) {
            val intended = pool[rnd.nextInt(pool.size)]
            val op = Typos.pickOp(rnd)
            fun keep(typed: String) = typed !in consumed && typed !in rareSet && !lexicon.contains(typed) && !frozen.isKnown(typed)
            when (op) {
                Op.EXTRA_SPACE -> {
                    val cut = 1 + rnd.nextInt(intended.length - 1)
                    lines += "typo\t$op\t${intended.substring(0, cut)}+${intended.substring(cut)}\t$intended"
                }
                else -> {
                    val second = common[rnd.nextInt(common.size)]
                    val typed = if (op == Op.MISSING_SPACE) intended + second else Typos.typo(intended, op, geometry, letters, rnd)
                    if (typed != null && keep(typed)) lines += "typo\t$op\t$typed\t" + if (op == Op.MISSING_SPACE) "$intended $second" else intended
                }
            }
        }
        return buildString {
            appendLine("# FROZEN split (#550) of $lang, made once by FrozenEvalTest (FROZEN_REGEN=1). Do not edit, do not tune on it.")
            appendLine("# seed $seed; typos: dictionary ranks $TYPO_FIRST_RANK..$TYPO_LAST_RANK, rare words: counted words ranked past $TYPO_LAST_RANK;")
            appendLine("# no word of a case is in the held-out sentences, heldout_$lang.txt, the regression set or the")
            appendLine("# words the dictionary-sampled evals draw (DictionaryEvalInputs);")
            appendLine("# no typo and no rare word is known to the corrector whose dictionary lacks the rare words.")
            lines.forEach(::appendLine)
            rare.forEach { appendLine("rare\t$it") }
        }
    }
}
