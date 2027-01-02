package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in measurement of the counts of Israel's towns (#764): the same corrector with the towns that
 * tools/make_proper_nouns.py added at count 1, by their count in the corpus (tools/make_he_towns.py) and by
 * their population, what each does with the same input.
 *
 * Run: `TOWNS_EVAL=1`; `TOWNS_COUNTS` is the file of counts that make_he_towns.py writes, `TOWNS_RARE` a file of
 * rare words, one to a line, that the list lacks. It writes build/towns-eval/he.txt: every call that differs from
 * count 1, then a summary.
 *   * A town or its form with a prefix, one slip at every letter: right, wrong (changed into another word), left.
 *   * Ordinary words, one slip each, when what is typed is also one slip from a town: today's fixes must stay.
 *   * Words of the held-out sentences with one typo each, after the word before.
 *   * Words of the list and rare words one slip from a town, typed right: a change is wrong.
 */
class HebrewTownsEvalTest {
    private val table = File(TestData.moduleDir.canonicalFile.parentFile, "tools/make_proper_nouns_out/places_he.txt")
        .readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
    private val lines = File(TestData.moduleDir, "src/main/assets/dict/he.txt").readLines(Charsets.UTF_8)

    /** The words the list has counted itself. */
    private val counted = lines.takeWhile { !it.startsWith(Lexicon.ADDED_MARKER) }.map { it.substringBefore('\t') }.toSet()
    private val later = lines.map { it.substringBefore('\t') }.filter { it !in counted && '\'' !in it }.toSet()

    /** The towns the list lacked, with their people. */
    private val towns: Map<String, Int> = table
        .filter { it[1] == "israel" && it[0] in later }
        .associate { it[0] to (HAND_PEOPLE[it[0]] ?: it[2].toInt()) }
    private val forms: Map<String, String> = (towns.keys + NAMES).flatMap { t -> PREFIXES.map { it + t to t } }.toMap()
    private val g = TestData.geometry("he")
    private val letters = ('א'..'ת').toList()
    private val contexts = listOf("גר", BigramModel.START)

    @Test
    fun measure() {
        assumeTrue("set TOWNS_EVAL=1 to measure", System.getenv("TOWNS_EVAL") != null)
        val out = File("build/towns-eval").also { it.mkdirs() }.resolve("he.txt").printWriter(Charsets.UTF_8)
        val corpus = System.getenv("TOWNS_COUNTS")?.let { path ->
            File(path).readLines(Charsets.UTF_8).associate { it.substringBefore('\t') to it.substringAfter('\t').toInt() }
        }.orEmpty()
        val variants = linkedMapOf(
            "count 1" to corrector(emptyMap()),
            "corpus" to corrector(forms.keys.filter { (corpus[it] ?: 0) >= CUT }.associateWith { corpus.getValue(it) }),
            "people" to corrector(towns.mapValues { maxOf(CUT, it.value / PEOPLE_PER_USE) }),
            "the list" to build(lines), // as the app has it, with the places of NAMES
        )
        val list = TestData.lexicon("he")
        val known = variants.getValue("count 1")
        fun slipsOf(words: Set<String>) = forms.filterValues { it in words }.keys
            .flatMap { w -> slips(w).filterNot(known::isKnown).map { it to w } }
        val near = forms.keys.flatMapTo(HashSet()) { around(it) }
        val common = DictionaryEvalInputs.rankedWords(list, "he").filter { it !in forms }.take(COMMON)
        val rank = common.withIndex().associate { it.value to it.index }
        val ordinary = common.flatMap { w -> slips(w).filter { it in near && !known.isKnown(it) }.map { it to w } }
        val right = list.words().filter { it in near && it !in forms }
        val rare = System.getenv("TOWNS_RARE")?.let { File(it).readLines(Charsets.UTF_8) }.orEmpty().filter { it in near && !known.isKnown(it) }
        val typos = sentenceTypos(known)
        for ((name, cases) in listOf("towns" to slipsOf(towns.keys), "names" to slipsOf(NAMES), "names typed right" to NAMES.map { it to it },
            "sentences" to emptyList(), "ordinary" to ordinary, "listed" to right.map { it to it }, "rare" to rare.map { it to it })) {
            val calls = if (name == "sentences") typos else cases.flatMap { (typed, meant) -> contexts.map { p -> Triple(typed, meant, p) } }
            // Each corrector on a thread of its own.
            val results = variants.toList().parallelStream()
                .map { (variant, c) -> variant to calls.map { (typed, _, p) -> c.correct(typed, p).autoCorrection } }.toList().toMap()
            val before = results.getValue("count 1")
            for (variant in variants.keys) {
                var fixed = 0; var wrong = 0; var left = 0; var lost = 0; var won = 0
                calls.forEachIndexed { i, (typed, meant, p) ->
                    val a = results.getValue(variant)[i]
                    if (a == null || a == typed) left++ else if (a == meant) fixed++ else wrong++
                    val b = before[i]
                    if (a == b) return@forEachIndexed
                    val good = { r: String? -> if (r == meant || r == null && typed == meant) 2 else if (r == null) 1 else 0 }
                    if (good(a) > good(b)) won++ else if (good(a) < good(b)) lost++
                    out.println("$name\t$variant\t$p\t$typed\tmeant=$meant\trank=${rank[meant]}\t$b -> $a")
                }
                val line = "SUMMARY $name, $variant: ${calls.size} calls, fixed $fixed, wrong $wrong, left $left; better $won, worse $lost"
                out.println(line)
                println("TOWNS $line")
            }
        }
        out.close()
    }

    /** Words of the held-out sentences with one typo and the word before each, for each of [SEEDS]. */
    private fun sentenceTypos(known: Corrector): List<Triple<String, String, String>> {
        val keys = TestData.letterRows("he").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val sentences = File(TestData.resourceDir, "eval/sentences_he.txt").readLines(Charsets.UTF_8)
            .map { line -> Regex("[א-ת]+").findAll(line).map { it.value }.toList() }
        return SEEDS.flatMap { seed ->
            val rnd = Random(seed)
            sentences.flatMap { words ->
                words.mapIndexedNotNull { i, w ->
                    if (w.length < 3 || !known.isKnown(w) || rnd.nextInt(words.size) > 1) return@mapIndexedNotNull null
                    Typos.typo(w, Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), g, keys, rnd)?.takeIf { !known.isKnown(it) }
                        ?.let { Triple(it, w, if (i == 0) BigramModel.START else words[i - 1]) }
                }
            }
        }
    }

    /** The app's Hebrew corrector with [counts] for these words, among the generated ones. */
    private fun corrector(counts: Map<String, Int>): Corrector {
        val firstAdded = lines.indexOfFirst { it.startsWith(Lexicon.ADDED_MARKER) }
        val plain = lines.filterIndexed { i, l -> i <= firstAdded || l.substringBefore('\t') !in forms }
        val at = plain.indexOfFirst { it.startsWith(Lexicon.GENERATED_MARKER) }
        val own = plain.take(at).map { it.substringBefore('\t') }.toSet()
        val put = counts.filterKeys { it !in own }
        val text = plain + put.map { "${it.key}\t${it.value}" } + (towns.keys - put.keys - own).map { "$it\t1" }
        return build(text)
    }

    /** The app's Hebrew corrector with the word list [text]. */
    private fun build(text: List<String>): Corrector {
        val misspelt = TestData.misspellings("he")
        val lexicon = Lexicon.load(text.joinToString("\n").reader().buffered(), misspelt.leftOut)
        return Languages.buildCorrector(
            TestData.source("he").rules, lexicon, TestData.letterRows("he"), TestData.shiftKey("he"), Corrector.Config(),
            Languages.charModel(lexicon, misspelt),
            TestData.textBigrams("he", lexicon), Abbreviations.EMPTY, misspelt, ProperNouns.EMPTY,
            spellingSlips = TestData.spellingSlips("he"),
        )
    }

    /** [word] with one slip at every letter: each key beside it, the letter left out, doubled, and swapped with the next. */
    private fun slips(word: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (i in word.indices) {
            for (c in letters) if (c != word[i] && (g.distance(word[i], c) ?: 9.0) <= 1.2) out += word.replaceRange(i, i + 1, c.toString())
            out += word.removeRange(i, i + 1)
            out += word.substring(0, i) + word[i] + word.substring(i)
            if (i + 1 < word.length) out += word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2)
        }
        return out.filterTo(LinkedHashSet()) { it != word && it.length >= 2 }
    }

    /** Everything one letter from [word]: another, one less, one more, two swapped. */
    private fun around(word: String): Set<String> {
        val out = HashSet(slips(word))
        for (i in 0..word.length) for (c in letters) {
            out += word.substring(0, i) + c + word.substring(i)
            if (i < word.length) out += word.replaceRange(i, i + 1, c.toString())
        }
        return out - word
    }

    private companion object {
        const val CUT = 20
        val SEEDS = listOf(1, 2, 3)
        const val COMMON = 30_000
        val PREFIXES = listOf("", "ב", "ל", "מ", "ה", "ו")
        /** People to one use in the corpus: the median of the towns the list has counted that are no other word (אשדוד, חיפה, אילת, טבריה, נצרת, ירושלים). */
        const val PEOPLE_PER_USE = 1_400
        /** The names of places the word list left out with the parts of longer labels (the comment of #764). */
        val NAMES = setOf("אבחזיה", "זגרוס", "טנגניקה", "טסמן", "יקוטיה", "קנריה", "קרבאך", "אסמרה", "תמזה")
        /** The towns of the hand list, which the table has without their people (from the snapshot, places.tsv). */
        val HAND_PEOPLE = mapOf("לוד" to 75_700, "רהט" to 64_462, "צפת" to 35_700, "ערד" to 24_436)
    }
}
