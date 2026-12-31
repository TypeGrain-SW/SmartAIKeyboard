package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.SpellingSlips
import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import java.io.File
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random

/**
 * Types held-out sentences on an unpacked language pack with the app's own engine and typing path (#989).
 * Not part of the app, its tests or CI: tools/langpacks/README.md says how to build and run it.
 *
 *   PackEvalKt <pack folder> <layout.xml> <sentences> [how many sentences]
 *
 * The sentences are lines of read_text.py; those with a sign inside or a foreign word are left out. Printed:
 *   exact    every key hit right: how many right words the keyboard changed;
 *   accents  the same, with every long-press letter typed as its plain key: how many words came back;
 *   signs    the same, with the apostrophes inside words left out ("lami"): how many words came back, how many became two
 *            ("l ami") or stayed. A form that is a word itself ("la" for "l'a") is only counted;
 *   touch    the typist fitted to real typing (#250): slips made, put right, and right words changed.
 */
fun main(args: Array<String>) {
    val dir = File(args[0])
    val loaded = PackSource.load(dir, Regex("\"id\": *\"([^\"]+)\"").find(File(dir, "manifest.json").readText())!!.groupValues[1])
    val source = checkNotNull(loaded.source) { "the app refuses the pack: ${loaded.result}" }
    WordMarks.use(listOf(source.rules)) // as the app does: "ի՞նչ" is one word
    val rows = TestData.letterRows(File(args[1]))
    val shift = TestData.shiftKey(File(args[1]))
    val misspellings = Languages.misspellings(source)
    val lexicon = checkNotNull(Languages.lexicon(source, misspellings) { _, _ -> }) { "the pack has no words" }
    val rude = Languages.rudeWords(source)
    val casing = Casing.of(source.id)
    val corrector: Corrector = Languages.buildCorrector(
        source.rules, lexicon, rows, shift,
        bigrams = Languages.bigrams(source, lexicon),
        abbreviations = source.open(LanguageEntry.ABBREVIATIONS)?.use { Abbreviations.load(it, casing) } ?: Abbreviations.EMPTY,
        misspellings = misspellings,
        properNouns = Languages.properNouns(source),
        spellingSlips = source.open(LanguageEntry.SPELLING)?.use { SpellingSlips.load(it, casing) } ?: SpellingSlips.EMPTY,
        casing = casing,
    ).also { it.rude = rude }
    val all = File(args[2]).readLines().filter { line -> '|' !in line && '·' !in line && line.count { it == ' ' } in 3..13 }
    val most = args.getOrNull(3)?.toInt() ?: 1500
    val sentences = all.filterIndexed { i, _ -> i % maxOf(1, all.size / most) == 0 }.take(most)
    val keyboard = SimKeyboard(rows, shift, casing = casing)
    println("pack ${source.id}: ${lexicon.size} words, $rude, ${sentences.size} sentences of ${all.size}")

    fun typed(sentence: String, typist: SimTypist) =
        TypingSimulator.replay(TypingSimulator.type(sentence, keyboard, typist).strokes, corrector, correct = true).text

    val exact = Typist(keyboard, EXACT, Random(1))
    var words = 0; var changed = 0; var unknown = 0
    val examples = HashMap<String, Int>()
    var plain = 0; var back = 0; var plainOther = 0; var plainBroken = 0
    val lost = HashMap<String, Int>()
    var signs = 0; var signBack = 0; var two = 0; var asTyped = 0; var isWord = 0; var signOther = 0; var signBroken = 0
    val signLost = HashMap<String, Int>()
    for (sentence in sentences) {
        val meant = TypingSimulator.words(sentence)
        TypingSimulator.align(meant, TypingSimulator.words(typed(sentence, exact))).forEachIndexed { i, got ->
            words++
            if (!lexicon.contains(casing.lower(meant[i]))) unknown++
            if (got != meant[i]) { changed++; examples.merge("${meant[i]}>$got", 1, Int::plus) }
        }
        val bare = meant.map { word -> plainKeys(word, keyboard) }
        TypingSimulator.align(meant, TypingSimulator.words(typed(bare.joinToString(" "), exact))).forEachIndexed { i, got ->
            if (bare[i] != meant[i]) {
                plain++
                if (got == meant[i]) back++ else lost.merge("${meant[i]}>$got", 1, Int::plus)
            } else { plainOther++; if (got != meant[i]) plainBroken++ }
        }
        val signless = meant.map { word -> word.replace(INNER_APOSTROPHE, "") }
        if (signless != meant) alignTyped(signless, TypingSimulator.words(typed(signless.joinToString(" "), exact))).forEachIndexed { i, got ->
            when {
                signless[i] == meant[i] -> { signOther++; if (got != meant[i]) signBroken++ }
                lexicon.contains(casing.lower(signless[i])) -> isWord++
                else -> {
                    signs++
                    if (got == meant[i]) signBack++ else signLost.merge("${meant[i]}>$got", 1, Int::plus)
                    if (got != null && ' ' in got) two++
                    if (got == signless[i]) asTyped++
                }
            }
        }
    }
    println("exact: %d words, %.2f%% not in the list, %d right words changed (%.2f%%)".format(Locale.ROOT, words, 100.0 * unknown / words, changed, 100.0 * changed / words))
    println("  most changed: ${top(examples, rude)}")
    println("accents: %d words typed without theirs, %.1f%% came back; %.2f%% of the others changed".format(Locale.ROOT, plain, 100.0 * back / maxOf(1, plain), 100.0 * plainBroken / plainOther))
    println("  not back: ${top(lost, rude)}")
    if (signs + isWord > 0) {
        println("signs: %d words typed without their apostrophe, %.1f%% came back, %.1f%% became two words, %.1f%% stayed as typed; %d more are words without it; %.2f%% of the others in these sentences changed".format(
            Locale.ROOT, signs, 100.0 * signBack / maxOf(1, signs), 100.0 * two / maxOf(1, signs), 100.0 * asTyped / maxOf(1, signs), isWord, 100.0 * signBroken / maxOf(1, signOther)))
        println("  not back: ${top(signLost, rude)}")
    }
    val language = SimLanguage(source.id, rows, shift, sentences, null) { corrector }
    for (seed in 1..2) {
        val t = SimRun.run(language, seed, sentences.size, SimTypists.fitted(language))
        println("touch, seed $seed: %d words, %.1f%% typed wrong; %.1f%% of them put right, %.2f%% of the right ones changed; wrong %.1f%% -> %.1f%%".format(
            Locale.ROOT, t.words, t.typoPct, t.fixedPct, t.brokenPct, t.wrongBefore, t.wrongAfter))
        val ms = t.nanos.sorted()
        println("  a word is judged in %.1f ms (median), %.1f ms (95%%)".format(Locale.ROOT, ms[ms.size / 2] / 1e6, ms[ms.size * 95 / 100] / 1e6))
    }
}

private val INNER_APOSTROPHE = Regex("(?<=\\p{L})'(?=\\p{L})")

private val EXACT = TypistProfile("exact", aim = 0.0, travel = 0.0, overshoot = 0.0, low = 0.0, lost = 0.0, double = 0.0)

/** [word] as typed by one who never holds a key: "también" -> "tambien", "groß" -> "gross". */
private fun plainKeys(word: String, keyboard: SimKeyboard): String = buildString {
    for (c in word) when {
        keyboard.center(c) != null || !c.isLetter() -> append(c)
        c == 'ß' -> append("ss")
        c == 'ґ' -> append('г')
        c == 'ı' -> append('i')
        c == 'ə' || c == 'Ə' -> append(if (c == 'ə') 'e' else 'E')
        c == 'I' -> append('İ') // only Turkish and Azerbaijani have no key for it: Shift and the key i
        else -> append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first())
    }
}

/**
 * What became of each word of [typed]. [TypingSimulator.align] gives the "l" of "vois l ami" to the word before it; here
 * two words that have the letters of one typed word together are that word.
 */
private fun alignTyped(typed: List<String>, output: List<String>): List<String?> {
    fun same(a: String, b: String) = a.replace("'", "").equals(b.replace("'", ""), ignoreCase = true)
    val n = typed.size
    val m = output.size
    val cost = Array(n + 1) { i -> IntArray(m + 1) { j -> if (i == 0) 3 * j else if (j == 0) 3 * i else Int.MAX_VALUE } }
    fun one(i: Int, j: Int) = cost[i - 1][j - 1] + if (same(typed[i - 1], output[j - 1])) 0 else 2
    fun two(i: Int, j: Int) = if (j < 2) Int.MAX_VALUE else cost[i - 1][j - 2] + if (same(typed[i - 1], output[j - 2] + output[j - 1])) 1 else 4
    for (i in 1..n) for (j in 1..m) cost[i][j] = minOf(minOf(one(i, j), two(i, j)), cost[i - 1][j] + 3, cost[i][j - 1] + 3)
    val out = arrayOfNulls<String>(n)
    var i = n
    var j = m
    while (i > 0 && j > 0) when (cost[i][j]) {
        one(i, j) -> { i--; j--; out[i] = output[j] }
        two(i, j) -> { i--; j -= 2; out[i] = output[j] + " " + output[j + 1] }
        cost[i - 1][j] + 3 -> i--
        else -> j--
    }
    return out.asList()
}

/** The commonest of [map], never a rude word: this is printed. */
private fun top(map: Map<String, Int>, rude: com.github.dm17ryk.smartaikeyboard.engine.RudeWords): String =
    map.entries.filter { rude.rudeIn(it.key.replace('>', ' ')).isEmpty() }
        .sortedWith(compareBy({ -it.value }, { it.key })).take(25).joinToString { "${it.key} ${it.value}" }
