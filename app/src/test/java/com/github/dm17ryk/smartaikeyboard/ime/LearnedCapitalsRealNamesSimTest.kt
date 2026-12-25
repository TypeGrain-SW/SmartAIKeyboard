package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.hypot

/**
 * The second table for the learned capitals (#679): real first names and places of each language, also those
 * that are words, learned the way a user's are (through [FinalEditLearner] with the capitals provider), then
 * ordinary sentences typed in lower case with touch scatter (0.24, 0.30, 0.36), seeds no earlier measurement used.
 * Every answer with the rule is compared with the answer of the same keyboard without it (the same personal
 * data, only [com.github.dm17ryk.smartaikeyboard.engine.Corrector.learnedCapitals] switched off).
 *
 * The keyboard only OFFERS a learned capital, so every count of what it writes is 0: no capital is given where the
 * same keyboard without the rule gives none (the assert at the end).
 * A. NAMES: a name meant, typed in lower case (exact, or with a slip): the capital given (put in).
 * B. SENTENCES: ordinary held-out sentences typed with scatter. H1: a slip that the keyboard put right before
 *    and is a name now. H2: a word typed right that gets a capital nobody wanted. H3: a slip put right as before
 *    but now with a capital.
 * C. SLIPS ALONE, enumerated: every single edit (a neighbour for a letter with the touch f key widths toward the
 *    meant key, an omission, an insertion, a transposition) of the 5000 most frequent words, those whose typed form
 *    is a learned name: H1 weighted by Zipf frequency; against every single edit of every name (gain).
 */
class LearnedCapitalsRealNamesSimTest {
    private class Language(
        val lang: String, val names: List<String>, val mid: (String) -> String, val start: (String) -> String,
        val plain: (String) -> String, val metWord: String, val contexts: List<String>,
    )

    private val english = Language(
        "en",
        listOf("Mark", "Will", "Grace", "Rose", "Anna", "Jack", "Bill", "Mary", "London", "Paris", "Hope", "Faith", "Joy", "Ben", "Tom", "Eve"),
        { "today we met $it at home" }, { "$it came by today" }, { "we saw the $it there" }, "met", listOf("we", "the", "to"),
    )

    private val russian = Language(
        "ru",
        listOf("Вера", "Надя", "Роман", "Лев", "Юля", "Рома", "Алла", "Лена", "Саша", "Игорь", "Ольга", "Катя", "Москва", "Волга", "Дима", "Антон"),
        { "сегодня мы встретили $it дома" }, { "$it пришёл сегодня" }, { "мы видели тут $it вчера" }, "встретили", listOf("мы", "это", "не"),
    )

    private class User(val lang: String, withNames: Boolean) {
        val corrector = TestData.corrector(lang, withNames = withNames).also { it.personal = PersonalModel(lang) }
        val capitals = LearnedCapitals()
        val learner = FinalEditLearner { corrector }.also { l ->
            l.capitals = { if (LearnedCapitals.takesPart(it)) capitals else null }
            l.countAfterComma = false
        }

        init {
            corrector.learnedCapitals = capitals
        }

        fun send(text: String) {
            text.split(' ').filter { it.isNotEmpty() }.forEach { learner.onCommitted(CommittedWord(it, it, false, null)) }
            learner.finish(text)
            corrector.capitalsChanged()
        }

        /** The auto-correction of [typed] without and with the rule: the same keyboard, the same personal data. */
        fun both(typed: String, previous: String?, touches: List<Touch?>?): Pair<String?, String?> {
            corrector.learnedCapitals = null
            val without = corrector.correct(typed, previous, touches).autoCorrection
            corrector.learnedCapitals = capitals
            val with = corrector.correct(typed, previous, touches).autoCorrection
            return without to with
        }
    }

    private class Counts {
        var easyAlready = 0; var slipAlready = 0
        var easyWanted = 0; var easyGained = 0
        var slipWanted = 0; var slipGained = 0
        var sentenceTokens = 0; var slippedTokens = 0
        var sentWantExact = 0; var sentWantExactGained = 0; var sentWantSlip = 0; var sentWantSlipGained = 0
        var h1 = 0; var h2 = 0; var h3 = 0
        val h1Examples = ArrayList<String>(); val h2Examples = ArrayList<String>(); val h3Examples = ArrayList<String>()
        fun add(o: Counts) {
            easyAlready += o.easyAlready; slipAlready += o.slipAlready; easyWanted += o.easyWanted; easyGained += o.easyGained; slipWanted += o.slipWanted; slipGained += o.slipGained
            sentenceTokens += o.sentenceTokens; slippedTokens += o.slippedTokens; sentWantExact += o.sentWantExact; sentWantExactGained += o.sentWantExactGained; sentWantSlip += o.sentWantSlip; sentWantSlipGained += o.sentWantSlipGained; h1 += o.h1; h2 += o.h2; h3 += o.h3
            h1Examples += o.h1Examples; h2Examples += o.h2Examples; h3Examples += o.h3Examples
        }
    }

    private fun cap(w: String) = w.replaceFirstChar(Char::uppercase)

    private fun train(l: Language, u: User, r: Random, corpus: List<List<String>>) {
        val messages = ArrayList<String>()
        val nameWords = l.names.filter { u.corrector.isOrdinaryWord(it.lowercase()) }
        for (n in l.names) repeat(6 + r.nextInt(4)) {
            val x = r.nextInt(100)
            messages += if (x < 80) l.mid(n) else l.start(n)
        }
        // A name that is also a word: the user writes the word in lower case too, 0.5, 2 or 8 times as often.
        for ((i, n) in nameWords.withIndex()) {
            val ratio = listOf(0.5, 2.0, 8.0)[i % 3]
            repeat((8 * ratio).toInt()) { messages += l.plain(n.lowercase()) }
        }
        for (s in corpus) messages += s.joinToString(" ")
        messages.shuffle(r)
        messages.forEach(u::send)
    }

    private fun typeIt(w: String, sd: Double, r: Random, keys: List<Char>, g: com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry): Pair<String, List<Touch?>> {
        val sb = StringBuilder(); val ts = ArrayList<Touch?>()
        for (ch in w) {
            val cc = g.center(ch)
            if (cc == null) { sb.append(ch); ts += null; continue }
            val px = cc.first + r.nextGaussian() * sd
            val py = cc.second + r.nextGaussian() * sd
            val key = keys.minByOrNull { val q = g.center(it)!!; hypot(q.first - px, q.second - py) }!!
            val q = g.center(key)!!
            sb.append(key); ts += Touch((px - q.first).toFloat(), (py - q.second).toFloat())
        }
        return sb.toString() to ts
    }

    /** Every single edit of [word]: the typed form and the touches. */
    private fun edits(word: String, keys: List<Char>, g: com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry): List<Pair<String, List<Touch?>>> {
        val out = ArrayList<Pair<String, List<Touch?>>>()
        fun neighbours(ch: Char): List<Char> {
            val c = g.center(ch) ?: return emptyList()
            return keys.filter { it != ch && g.center(it)!!.let { q -> hypot(q.first - c.first, q.second - c.second) } < 1.5 }
        }
        val none = List<Touch?>(word.length) { null }
        for (i in word.indices) {
            out += (word.removeRange(i, i + 1)) to none.toMutableList().also { it.removeAt(i) }
            for (n in neighbours(word[i])) {
                out += (word.substring(0, i) + n + word.substring(i)) to none.toMutableList().also { it.add(i, null) }
                val m = g.center(word[i])!!; val t = g.center(n)!!
                for (f in listOf(0.5, 0.35)) {
                    out += (word.substring(0, i) + n + word.substring(i + 1)) to
                        none.toMutableList().also { it[i] = Touch(((m.first - t.first) * f).toFloat(), ((m.second - t.second) * f).toFloat()) }
                }
            }
            if (i + 1 < word.length && word[i] != word[i + 1]) {
                out += (word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2)) to none
            }
        }
        return out.filter { it.first.length >= 2 && it.first != word }
    }

    private fun measure(l: Language, seed: Long, withNames: Boolean, counts: Counts, enumeration: MutableList<DoubleArray>) {
        val g = TestData.geometry(l.lang)
        val keys = TestData.letterRows(l.lang).flatten().mapNotNull { it.singleOrNull()?.lowercaseChar() }.filter { it.isLetter() && g.contains(it) }
        val lex = TestData.lexicon(l.lang)
        val r = Random(seed)
        // The sentences as the author wrote them (the user's own text, names with a capital) train; the other
        // half, in lower case, is typed in the test.
        val raw = File(TestData.resourceDir, "eval/sentences_${l.lang}.txt").readLines(Charsets.UTF_8)
            .map { x -> Regex("\\p{L}+").findAll(x).map { it.value }.toList() }.filter { it.size >= 2 }
        val u = User(l.lang, withNames)
        train(l, u, r, raw.filterIndexed { i, _ -> i % 2 == 0 })
        val rawHeld = raw.filterIndexed { i, _ -> i % 2 == 1 }.take(300)
        val held = rawHeld.map { s -> s.map { it.lowercase() } }
        // A capital in the middle of a sentence, as the author wrote it, is wanted.
        val wantedCap = rawHeld.map { s -> s.mapIndexed { k, w -> k > 0 && w[0].isUpperCase() && w.drop(1).isNotEmpty() && w.drop(1) == w.drop(1).lowercase() } }
        val nameKeys = l.names.map { it.lowercase() }.toSet()
        val formOf = nameKeys.associateWith { u.capitals.row(it)?.form ?: cap(it) }
        println("DEBUG ${l.lang} seed $seed rows ${u.capitals.size}: " + nameKeys.joinToString { k ->
            val row = u.capitals.row(k)
            "$k ordinary=${u.corrector.isOrdinaryWord(k)} " + (row?.let { "${it.capitalUses}/${it.lowerUses} offered=${it.offered(u.corrector.isOrdinaryWord(k))}" } ?: "no row")
        })
        for (k in nameKeys.take(4)) println("DEBUG $k after ${l.metWord}: ${u.both(k, l.metWord, null)} after ${l.contexts[0]}: ${u.both(k, l.contexts[0], null)}")

        // A. names meant, typed in lower case.
        for (sd in listOf(0.24, 0.30, 0.36)) for (n in l.names) repeat(12) {
            val (typed, ts) = typeIt(n.lowercase(), sd, r, keys, g)
            val (without, with) = u.both(typed, l.metWord, ts)
            val gained = with == n && without != n
            if (typed == n.lowercase()) { counts.easyWanted++; if (gained) counts.easyGained++; if (without == n) counts.easyAlready++ }
            else { counts.slipWanted++; if (gained) counts.slipGained++; if (without == n) counts.slipAlready++ }
        }

        // B. held-out ordinary sentences, typed lower case with scatter.
        for (sd in listOf(0.30)) for ((si, s) in held.withIndex()) for ((k, meant) in s.withIndex()) {
            if (meant.length < 3) continue
            val prev = if (k == 0) BigramModel.START else s[k - 1]
            val (typed, ts) = typeIt(meant, sd, r, keys, g)
            val (without, with) = u.both(typed, prev, ts)
            counts.sentenceTokens++
            val slipped = typed != meant
            if (slipped) counts.slippedTokens++
            if (wantedCap[si][k]) {
                val gained = with != null && with != without && with.lowercase() == (without ?: typed).lowercase() && with[0].isUpperCase()
                if (slipped) { counts.sentWantSlip++; if (gained) counts.sentWantSlipGained++ } else { counts.sentWantExact++; if (gained) counts.sentWantExactGained++ }
                continue
            }
            if (with == without || with == null) continue
            val names = formOf.values
            when {
                with.lowercase() == (without ?: typed).lowercase() && with != without ->
                    if (slipped) { counts.h3++; counts.h3Examples += "$typed>$meant: $without -> $with" } else { counts.h2++; counts.h2Examples += "$meant: $without -> $with" }
                slipped && without == meant && with in names -> { counts.h1++; counts.h1Examples += "$typed>$meant: $without -> $with" }
            }
        }

        // C. enumerated single edits.
        val frequent = lex.words().filter { it !in nameKeys && it.length >= 3 && lex.rank(it) != null }.sortedBy { lex.rank(it)!! }.take(1200)
        val total = frequent.sumOf { 1.0 / (lex.rank(it)!! + 1) }
        var h1Weighted = 0.0
        var hits = 0
        for (w in frequent) {
            val all = edits(w, keys, g)
            if (all.isEmpty()) continue
            val relevant = all.filter { it.first in nameKeys }
            var share = 0.0
            for ((typed, ts) in relevant) {
                var inContext = 0
                for (c in l.contexts) {
                    val (without, with) = u.both(typed, c, ts)
                    if (without == w && with == formOf[typed]) inContext++
                }
                if (inContext > 0) { hits++; share += inContext / l.contexts.size.toDouble() }
            }
            h1Weighted += (1.0 / (lex.rank(w)!! + 1)) / total * share / all.size
        }
        var gainSum = 0.0
        for (n in l.names) {
            val all = edits(n.lowercase(), keys, g)
            var got = 0.0
            for ((typed, ts) in all) {
                var inContext = 0
                for (c in l.contexts) {
                    val (without, with) = u.both(typed, c, ts)
                    if (with == n && without != n) inContext++
                }
                got += inContext / l.contexts.size.toDouble()
            }
            gainSum += got / all.size
        }
        val gainRate = gainSum / l.names.size
        enumeration += doubleArrayOf(h1Weighted, gainRate, hits.toDouble())
    }

    @Test
    fun `the second table, real names, English and Russian`() {
        for (withNames in listOf(false, true)) for (l in listOf(english, russian)) {
            println("=== names list of the dictionary: $withNames")
            val counts = Counts()
            val enumeration = ArrayList<DoubleArray>()
            for (seed in listOf(201L)) {
                val c = Counts()
                measure(l, seed, withNames, c, enumeration)
                counts.add(c)
            }
            println("real names ${l.lang}: A names typed lower: exact ${counts.easyGained}/${counts.easyWanted} given (${counts.easyAlready} already given without the rule), slipped ${counts.slipGained}/${counts.slipWanted} given (${counts.slipAlready} already)")
            println("  B sentences: ${counts.sentenceTokens} words (${counts.slippedTokens} with a slip); capital wanted (the author wrote one): typed right ${counts.sentWantExactGained}/${counts.sentWantExact} given, with a slip ${counts.sentWantSlipGained}/${counts.sentWantSlip} given; where none was wanted: H1 slip put right before, a name now: ${counts.h1}; " +
                "H2 typed right, capital nobody wanted: ${counts.h2}; H3 slip put right as before, now with a capital: ${counts.h3}")
            counts.h1Examples.distinct().take(15).forEach { println("    H1 $it") }
            counts.h2Examples.distinct().take(15).forEach { println("    H2 $it") }
            counts.h3Examples.distinct().take(15).forEach { println("    H3 $it") }
            // The bar (#679): nothing the keyboard writes changes, wanted or not (the third review of #807).
            assertEquals("${l.lang} names list $withNames: capitals nobody wanted", 0, counts.h1 + counts.h2 + counts.h3)
            assertEquals("${l.lang} names list $withNames: capitals given", 0,
                counts.easyGained + counts.slipGained + counts.sentWantExactGained + counts.sentWantSlipGained)
            val h1 = enumeration.map { it[0] }.average()
            val gain = enumeration.map { it[1] }.average()
            println("  C enumerated slips: ${enumeration.sumOf { it[2] }.toInt()} (word, edit) pairs of frequent words typed as a name; " +
                "H1 rate per slipped ordinary word ${"%.6f".format(h1)}, gain rate per slipped name ${"%.4f".format(gain)}")
            for (lambda in listOf(1.0, 0.3, 0.1)) {
                val pi = 0.005
                val ratio = if (h1 == 0.0) Double.POSITIVE_INFINITY else gain * pi * lambda / ((1 - pi) * h1)
                println("    names are $pi of tokens, typed lower in ${(lambda * 100).toInt()}% of uses: gain:H1 = ${"%.1f".format(ratio)} to 1")
            }
        }
    }
}
