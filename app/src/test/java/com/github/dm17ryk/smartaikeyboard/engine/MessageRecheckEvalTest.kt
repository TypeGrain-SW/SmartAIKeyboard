package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Experiment for #495, mode A: does judging the earlier words of a message again, with the words
 * after them, fix more than it breaks? Word-pair data only (P(word | previous) and P(next | word)),
 * no neural model; app code is not changed.
 *
 * Each held-out sentence (eval/sentences_*.txt, not counted into the word pairs) is typed as a
 * message, word by word, with one in-word typo ([Typos.IN_WORD_WEIGHTS]) per sentence, as
 * [ContextEvalTest] types them. The first pass is the keyboard as it is: [Corrector.correct] with the
 * word before. Each word goes into a journal: what was typed, the corrector's readings of it with
 * their scores (the typed word, its corrections and completions), and what the first pass chose.
 *
 * After every word (and once more at the sentence end) every earlier word that has a word after it
 * is judged again with both neighbours: a reading a's total is the corrector's score of a after the
 * word now before it plus log P(next | a). A word changes to its best reading only when it wins:
 * - [Rule.LEAD]: the total leads the current word's by the margin, and the right context (evidence
 *   X = log P(next | a) - log P(next | current)) is for it;
 * - [Rule.EVIDENCE]: the total leads at all, and X alone reaches the margin (the rule the neural
 *   re-check of feat/neural-lm-app uses).
 * A word the simulated user picked or undid is never changed.
 *
 * The sentences are split in two: the even ones (dev) choose the rule and the margin, the odd ones
 * (test) report the figures. Runs only when app/build/recheck495 exists (it takes minutes); the
 * report goes to stdout and app/build/recheck495-report.txt.
 */
class MessageRecheckEvalTest {

    /**
     * A word of a message: meant, typed, whether it is the rare word put in to measure harm, and
     * whether it is part of a token glued with no space ("can" and "t" of "can't"): the keyboard
     * never judges those pieces as words of their own, so the re-check leaves them.
     */
    private class Planned(val intended: String, val typed: String, val rare: Boolean = false, val glued: Boolean = false)

    /** A reading of a typed word: [score] is the corrector's (after the word [left], less the edit's cost). */
    private class Reading(val text: String, val score: Double, val left: String)

    /** The journal entry of one word. [before]: what stood before any re-check (after the user's own fix, if any). */
    private class Entry(val planned: Planned, val readings: List<Reading>, val firstPass: String, var current: String, val locked: Boolean) {
        val before = current
    }

    private enum class Rule { LEAD, EVIDENCE }

    private data class Setting(val rule: Rule, val margin: Double, val userActs: Boolean = false)

    private class Tally {
        var messages = 0; var words = 0; var typos = 0; var beforeRight = 0; var finalRight = 0
        var fixedMissed = 0; var fixedOwn = 0; var brokenTyped = 0; var brokenFix = 0; var wrongToWrong = 0
        var changeEvents = 0; var changedWords = 0; var messagesChanged = 0; var atEnd = 0; var locked = 0
        val reach = IntArray(4) // 1, 2, 3, 4+ words back
        var rare = 0; var rareFirst = 0; var rareFinal = 0
        val fixedExamples = ArrayList<String>(); val brokenExamples = ArrayList<String>()
        val fixed get() = fixedMissed + fixedOwn
        val broken get() = brokenTyped + brokenFix
        fun perK(n: Int) = 1000.0 * n / maxOf(1, words)
    }

    /** One language's data, with the first pass's results cached (every setting types the same words). */
    private class Lang(val code: String) {
        val lexicon = TestData.lexicon(code)
        val bigrams = TestData.bigrams(code)
        val corrector = TestData.corrector(code)
        private val cache = HashMap<Pair<String, String>, Corrector.Result>()

        fun correct(typed: String, left: String): Corrector.Result = cache.getOrPut(typed to left) { corrector.correct(typed, left) }

        /** log P([word] | [left]) as the corrector reads it; null for a word the dictionary lacks. */
        fun lp(word: String, left: String): Double? {
            val id = lexicon.rank(word) ?: return null
            val ctx = bigrams.contextId(left) ?: return lexicon.logProb(id)
            return bigrams.logProb(ctx, id)
        }

        /** log P([next] | [word]); 0 when there is no next word or the dictionary lacks it (the same for every reading). */
        fun right(word: String, next: String?): Double {
            val id = next?.let(lexicon::rank) ?: return 0.0
            val ctx = bigrams.contextId(word) ?: return lexicon.logProb(id)
            return bigrams.logProb(ctx, id)
        }

        /** [r]'s score after [left]: the context part moved from the word it was scored after. */
        fun score(r: Reading, left: String): Double {
            if (left == r.left) return r.score
            val now = lp(r.text, left) ?: return r.score
            return r.score + now - lp(r.text, r.left)!!
        }
    }

    @Test
    fun evaluate() {
        val gate = File(TestData.moduleDir, "build/recheck495")
        assumeTrue("create app/build/recheck495 to run the #495 experiment", gate.exists())
        val out = StringBuilder()
        fun say(s: String) { println(s); out.appendLine(s) }
        val langs = listOf("en", "ru", "he").map(::Lang)
        val sentences = langs.associate { it.code to sentences(it.code) }
        val settings = Rule.entries.flatMap { rule -> MARGINS.map { Setting(rule, it) } }

        // Dev: every rule and margin, chosen by fixed - HARM_WEIGHT * broken over the three languages.
        val devScores = HashMap<Setting, Int>()
        val ownChoice = HashMap<String, Setting>()
        for (lang in langs) {
            val dev = messages(lang, sentences.getValue(lang.code), dev = true)
            say("===== ${lang.code} dev: ${dev.size} messages, ${dev.sumOf { it.size }} words, ${dev.sumOf { m -> m.count { it.typed != it.intended } }} typos")
            say(HEADER)
            var bestOwn = Int.MIN_VALUE
            for (s in settings) {
                val t = run(lang, dev, s)
                val objective = t.fixed - HARM_WEIGHT * t.broken
                devScores.merge(s, objective, Int::plus)
                if (objective > bestOwn || (objective == bestOwn && s.margin > ownChoice.getValue(lang.code).margin)) {
                    bestOwn = objective; ownChoice[lang.code] = s
                }
                say(row(s, t))
            }
        }
        val chosen = devScores.entries.sortedWith(compareByDescending<Map.Entry<Setting, Int>> { it.value }.thenByDescending { it.key.margin }).first().key
        say("")
        say("CHOSEN on dev: rule ${chosen.rule}, margin ${chosen.margin} (fixed - $HARM_WEIGHT x broken summed over en, ru, he: ${devScores[chosen]})")
        for (rule in Rule.entries) say("  dev objective ${rule}: " + MARGINS.joinToString(" ") { "%.0f:%d".format(it, devScores[Setting(rule, it)]) })

        // Test: the chosen setting, the user who undoes and picks, and rare words typed right.
        say("")
        say("===== TEST (odd sentences, held out), rule ${chosen.rule}, margin ${chosen.margin}")
        say(HEADER)
        for (lang in langs) {
            val test = messages(lang, sentences.getValue(lang.code), dev = false)
            val t = run(lang, test, chosen)
            say("${lang.code} " + row(chosen, t))
            say("   first pass right %.2f%% -> after re-check %.2f%% of %d words (%d typos); fixed: %d missed typos, %d own wrong corrections; broken: %d words typed right, %d right fixes undone".format(
                100.0 * t.beforeRight / t.words, 100.0 * t.finalRight / t.words, t.words, t.typos, t.fixedMissed, t.fixedOwn, t.brokenTyped, t.brokenFix))
            say("   reach (words back when changed): 1=%d 2=%d 3=%d 4+=%d; changes made at the sentence end: %d; messages with a change %.1f%%".format(
                t.reach[0], t.reach[1], t.reach[2], t.reach[3], t.atEnd, 100.0 * t.messagesChanged / t.messages))
            say("   fixed:  " + t.fixedExamples.take(EXAMPLES))
            say("   broken: " + t.brokenExamples.take(EXAMPLES))
            val user = run(lang, test, chosen.copy(userActs = true))
            say("   with the user's undo/pick (locked %d words): fixed %d broken %d net %+d".format(user.locked, user.fixed, user.broken, user.fixed - user.broken))
            val rare = run(lang, rareMessages(lang, sentences.getValue(lang.code)), chosen)
            say("   rare words typed right (one per message, %d): first pass changed %.1f%%, after re-check changed %.1f%%; other words broken %d".format(
                rare.rare, 100.0 * rare.rareFirst / maxOf(1, rare.rare), 100.0 * rare.rareFinal / maxOf(1, rare.rare), rare.broken))
            val own = ownChoice.getValue(lang.code)
            val o = run(lang, test, own)
            say("   with ${lang.code}'s own setting chosen on dev (rule ${own.rule}, margin ${own.margin}): fixed %d broken %d net %+d, changes %.2f per 1000 words".format(
                o.fixed, o.broken, o.fixed - o.broken, o.perK(o.changeEvents)))
            say("   test sweep for information (not used to choose): " + MARGINS.joinToString(" ") { m ->
                val x = run(lang, test, chosen.copy(margin = m)); "%.0f:+%d/-%d".format(m, x.fixed, x.broken)
            })
        }
        File(TestData.moduleDir, "build/recheck495-report.txt").writeText(out.toString(), Charsets.UTF_8)
    }

    /** Types every message of [messages] with [setting] and tallies what the re-check did. */
    private fun run(lang: Lang, messages: List<List<Planned>>, setting: Setting): Tally {
        val t = Tally()
        messages.forEachIndexed { k, message ->
            val user = Random(USER_SEED + k)
            val entries = ArrayList<Entry>(message.size)
            val eventsBefore = t.changeEvents
            for (planned in message) {
                val left = entries.lastOrNull()?.current ?: BigramModel.START
                entries += firstPass(lang, planned, left, setting, user, t)
                recheck(lang, entries, entries.lastIndex, setting, t, atEnd = false)
            }
            recheck(lang, entries, entries.lastIndex, setting, t, atEnd = true)
            if (t.changeEvents > eventsBefore) t.messagesChanged++
            tally(entries, t)
        }
        return t
    }

    private fun firstPass(lang: Lang, planned: Planned, left: String, setting: Setting, user: Random, t: Tally): Entry {
        val result = lang.correct(planned.typed, left)
        val committed = result.autoCorrection?.lowercase() ?: planned.typed
        val single = result.suggestions.filter {
            (it.kind == Corrector.Kind.CORRECTION || it.kind == Corrector.Kind.COMPLETION) && ' ' !in it.text && it.text.lowercase() != planned.typed
        }
        val readings = ArrayList<Reading>()
        readings += Reading(planned.typed, lang.lp(planned.typed, left) ?: result.typedScore, left)
        single.take(CANDIDATES).forEach { readings += Reading(it.text.lowercase(), it.score, left) }
        if (readings.none { it.text == committed }) {
            readings += single.firstOrNull { it.text.lowercase() == committed }?.let { Reading(committed, it.score, left) }
                ?: Reading(committed, lang.lp(committed, left) ?: result.typedScore, left)
        }
        val committedScore = readings.first { it.text == committed }.score
        val kept = readings.filter { it.text == committed || it.score - committedScore > -MAX_DEFICIT }
        // The simulated user: undoes a wrong correction, or picks the meant word from the strip.
        var current = committed
        var locked = false
        if (setting.userActs) {
            val wrongFix = committed != planned.intended && committed != planned.typed
            val missed = committed == planned.typed && planned.typed != planned.intended
            if (wrongFix && user.nextDouble() < UNDO_CHANCE) { current = planned.typed; locked = true }
            else if (missed && result.suggestions.take(3).any { it.text.lowercase() == planned.intended } && user.nextDouble() < PICK_CHANCE) {
                current = planned.intended; locked = true
            }
            if (locked) t.locked++
        }
        return Entry(planned, kept, committed, current, locked || planned.glued)
    }

    /** Judges every word before [last] again with the words on both sides (a word after it is needed). */
    private fun recheck(lang: Lang, entries: List<Entry>, last: Int, setting: Setting, t: Tally, atEnd: Boolean) {
        repeat(MAX_SWEEPS) {
            var changed = false
            for (i in last - 1 downTo 0) {
                val e = entries[i]
                if (e.locked || e.readings.size < 2) continue
                val left = if (i == 0) BigramModel.START else entries[i - 1].current
                val next = entries[i + 1].current
                val cur = e.readings.first { it.text == e.current }
                val curRight = lang.right(cur.text, next)
                val curTotal = lang.score(cur, left) + curRight
                var best: Reading? = null
                var bestLead = Double.NEGATIVE_INFINITY
                for (r in e.readings) {
                    if (r === cur) continue
                    val evidence = lang.right(r.text, next) - curRight
                    val lead = lang.score(r, left) + evidence + curRight - curTotal
                    val wins = when (setting.rule) {
                        Rule.LEAD -> lead >= setting.margin && evidence > 0
                        Rule.EVIDENCE -> lead > 0 && evidence >= setting.margin
                    }
                    if (wins && lead > bestLead) { best = r; bestLead = lead }
                }
                if (best != null) {
                    e.current = best.text
                    changed = true
                    t.changeEvents++
                    t.reach[minOf(3, last - i - 1)]++
                    if (atEnd) t.atEnd++
                }
            }
            if (!changed) return
        }
    }

    private fun tally(entries: List<Entry>, t: Tally) {
        t.messages++
        for ((i, e) in entries.withIndex()) {
            val p = e.planned
            t.words++
            if (p.typed != p.intended) t.typos++
            if (e.before == p.intended) t.beforeRight++
            if (e.current == p.intended) t.finalRight++
            if (e.current != e.before) t.changedWords++
            val note = { "${entries.getOrNull(i - 1)?.current ?: "^"} [${p.typed}: ${e.before} -> ${e.current} (${p.intended})] ${entries.getOrNull(i + 1)?.current ?: "$"}" }
            when {
                e.before != p.intended && e.current == p.intended -> {
                    if (e.firstPass == p.typed) t.fixedMissed++ else t.fixedOwn++
                    if (t.fixedExamples.size < EXAMPLES) t.fixedExamples += note()
                }
                e.before == p.intended && e.current != p.intended -> {
                    if (p.typed == p.intended) t.brokenTyped++ else t.brokenFix++
                    if (t.brokenExamples.size < EXAMPLES) t.brokenExamples += note()
                }
                e.before != p.intended && e.current != e.before -> t.wrongToWrong++
            }
            if (p.rare) {
                t.rare++
                if (e.firstPass != p.intended) t.rareFirst++
                if (e.current != p.intended) t.rareFinal++
            }
        }
    }

    private fun row(s: Setting, t: Tally) = "%-8s %5.1f %6d %6d %+6d %6d %8.2f %8.2f %6.2f".format(
        s.rule, s.margin, t.fixed, t.broken, t.fixed - t.broken, t.wrongToWrong, t.perK(t.changeEvents), t.perK(t.changedWords),
        100.0 * t.messagesChanged / maxOf(1, t.messages))

    /** A sentence's words (lower case) and, for each, whether it is glued to a word next to it with no space ("can't", "кто-то"). */
    private class Sentence(val words: List<String>, val glued: BooleanArray)

    private fun sentences(lang: String): List<Sentence> =
        File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8).map { line ->
            val m = WORD.findAll(line).toList()
            val joined = BooleanArray(m.size) { i -> i > 0 && line.substring(m[i - 1].range.last + 1, m[i].range.first).none(Char::isWhitespace) }
            Sentence(m.map { it.value.lowercase() }, BooleanArray(m.size) { i -> joined[i] || (i + 1 < m.size && joined[i + 1]) })
        }

    /** The sentences of one half as messages, one in-word typo each (a sentence's own random numbers: every setting types the same). */
    private fun messages(lang: Lang, sentences: List<Sentence>, dev: Boolean): List<List<Planned>> {
        val geometry = TestData.geometry(lang.code)
        val letters = TestData.letterRows(lang.code).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        return sentences.withIndex().filter { (k, s) -> s.words.size >= 2 && (k % 2 == 0) == dev }.map { (k, s) ->
            val words = s.words
            val rnd = Random(SEED * 1_000_003L + k)
            val positions = words.indices.filter { i -> words[i].length >= 3 && lang.lexicon.contains(words[i]) && words[i].all { it in letters } }
            val at = if (positions.isEmpty()) -1 else positions[rnd.nextInt(positions.size)]
            val typo = if (at < 0) null else Typos.typo(words[at], Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)
            words.mapIndexed { i, w -> Planned(w, if (i == at && typo != null) typo else w, glued = s.glued[i]) }
        }
    }

    /** Test sentences typed right, one word replaced by a rare valid word the dictionary lacks (eval/heldout_*.txt). */
    private fun rareMessages(lang: Lang, sentences: List<Sentence>): List<List<Planned>> {
        val rare = File(TestData.resourceDir, "eval/heldout_${lang.code}.txt").readLines(Charsets.UTF_8)
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() && !lang.corrector.isKnown(it) }
        return sentences.withIndex().filter { (k, s) -> s.words.size >= 2 && k % 2 == 1 }.map { (k, s) ->
            val rnd = Random(RARE_SEED + k)
            val at = rnd.nextInt(s.words.size)
            val word = rare[k % rare.size]
            s.words.mapIndexed { i, w -> if (i == at) Planned(word, word, rare = true) else Planned(w, w, glued = s.glued[i]) }
        }
    }

    private companion object {
        const val SEED = 11L
        const val USER_SEED = 4951L
        const val RARE_SEED = 4952L
        /** Readings per word besides the typed one: the corrector's best corrections and completions. */
        const val CANDIDATES = 6
        /** A reading scored this much below the committed word by the corrector is not tried. */
        const val MAX_DEFICIT = 12.0
        /** Passes over the earlier words per check, so a change can carry to its neighbour. */
        const val MAX_SWEEPS = 2
        /** In choosing the margin a broken word weighs as much as this many fixed ones. */
        const val HARM_WEIGHT = 2
        const val UNDO_CHANCE = 0.5
        const val PICK_CHANCE = 0.3
        const val EXAMPLES = 12
        val MARGINS = listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0, 12.0, 15.0)
        val WORD = Regex("\\p{L}+")
        const val HEADER = "rule     margin  fixed broken    net  w->w   chg/1k  words/1k msgs%"
    }
}
