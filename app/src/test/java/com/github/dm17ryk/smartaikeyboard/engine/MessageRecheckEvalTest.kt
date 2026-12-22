package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The re-check of the word before the newest one with the word after it (#495), as the keyboard makes
 * it: [Corrector.recheckBack] with the shipped margins ([Corrector.Config.recheckMargin] to change the
 * word, [Corrector.Config.recheckOfferMargin] to offer the change on the strip).
 *
 * Each held-out sentence (eval/sentences_*.txt, not counted into the word pairs) is typed as a message,
 * word by word, with one in-word typo ([Typos.IN_WORD_WEIGHTS]) per sentence, as [ContextEvalTest]
 * types them. The first pass is [Corrector.correct] with the word before. Once each word is finished,
 * the word right before it is read again with the word before it now and this word after it, once, as
 * AutocorrectSession does: a change is made at the margin, and an offer between the two margins is
 * counted as right or wrong but changes nothing. A word the simulated user picked or undid is never
 * read again, nor the pieces of a token glued with no space ("can" and "t" of "can't").
 *
 * The experiment on branch exp/495-message-recheck chose the margins on the even sentences; this
 * reports the odd ones (held out) and guards them: few words typed right broken, a net gain in every
 * language, and rare words typed right left as the first pass left them. The report goes to stdout and
 * app/build/recheck495-report.txt.
 */
class MessageRecheckEvalTest {

    /**
     * A word of a message: meant, typed, whether it is the rare word put in to measure harm, and
     * whether it is part of a token glued with no space ("can" and "t" of "can't").
     */
    private class Planned(val intended: String, val typed: String, val rare: Boolean = false, val glued: Boolean = false)

    /** The journal entry of one word: the corrector's [result] for it after the word [left]. */
    private class Entry(val planned: Planned, val result: Corrector.Result, val left: String, val firstPass: String, var current: String, val locked: Boolean) {
        val before = current
    }

    private class Tally {
        var messages = 0; var words = 0; var typos = 0; var beforeRight = 0; var finalRight = 0
        var fixedMissed = 0; var fixedOwn = 0; var brokenTyped = 0; var brokenFix = 0; var wrongToWrong = 0
        var changes = 0; var messagesChanged = 0; var locked = 0
        var offers = 0; var offersRight = 0; var offersWrong = 0
        var rare = 0; var rareFirst = 0; var rareFinal = 0
        /** Rare words the first pass left as typed and the re-check changed, as notes (#672). */
        val rareRechecked = ArrayList<String>()
        val fixedExamples = ArrayList<String>(); val brokenExamples = ArrayList<String>(); val offerExamples = ArrayList<String>()
        val fixed get() = fixedMissed + fixedOwn
        val broken get() = brokenTyped + brokenFix
        fun perK(n: Int) = 1000.0 * n / maxOf(1, words)
    }

    /** One language's data, with the first pass's results cached. */
    private class Lang(val code: String) {
        val lexicon = TestData.lexicon(code)
        val corrector = TestData.corrector(code)
        private val cache = HashMap<Pair<String, String>, Corrector.Result>()

        fun correct(typed: String, left: String): Corrector.Result = cache.getOrPut(typed to left) { corrector.correct(typed, left) }
    }

    @Test
    fun evaluate() {
        val out = StringBuilder()
        fun say(s: String) { println(s); out.appendLine(s) }
        val config = Corrector.Config()
        say("#495 message re-check, held-out (odd) sentences: change at lead ${config.recheckMargin}, offer from ${config.recheckOfferMargin}")
        say("lang  words typos  fixed broken    net  w->w  chg/1k msgs%  offers right wrong  first%  after%")
        val failures = ArrayList<String>()
        for (lang in listOf("en", "ru", "he").map(::Lang)) {
            val sentences = sentences(lang.code)
            val test = messages(lang, sentences)
            val t = run(lang, test, userActs = false)
            say("%-4s %6d %5d %6d %6d %+6d %5d %7.2f %5.2f %7d %5d %5d %7.2f %7.2f".format(
                lang.code, t.words, t.typos, t.fixed, t.broken, t.fixed - t.broken, t.wrongToWrong, t.perK(t.changes),
                100.0 * t.messagesChanged / maxOf(1, t.messages), t.offers, t.offersRight, t.offersWrong,
                100.0 * t.beforeRight / t.words, 100.0 * t.finalRight / t.words))
            say("   fixed: %d missed typos, %d own wrong corrections; broken: %d words typed right, %d right fixes undone".format(
                t.fixedMissed, t.fixedOwn, t.brokenTyped, t.brokenFix))
            say("   fixed:  " + t.fixedExamples.take(EXAMPLES))
            say("   broken: " + t.brokenExamples.take(EXAMPLES))
            say("   offers: " + t.offerExamples.take(EXAMPLES))
            val user = run(lang, test, userActs = true)
            say("   with the user's undo/pick (locked %d words): fixed %d broken %d net %+d".format(user.locked, user.fixed, user.broken, user.fixed - user.broken))
            val rareSet = rareMessages(lang, sentences)
            val rare = run(lang, rareSet.messages, userActs = false)
            say("   rare words typed right (one per message, %d; %d held-out places skipped as known): first pass changed %.1f%%, after re-check %.1f%%; other words broken %d".format(
                rare.rare, rareSet.skipped, 100.0 * rare.rareFirst / maxOf(1, rare.rare), 100.0 * rare.rareFinal / maxOf(1, rare.rare), rare.broken))
            if (rare.rare < RARE_MESSAGES) failures += "${lang.code}: only ${rare.rare} rare words checked"
            // The guard: bounds with room around the first run (2026-12-19), so tuning moves a few words without failing.
            if (t.perK(t.broken) > MAX_BROKEN_PER_K) failures += "${lang.code}: broke %.2f words per 1000".format(t.perK(t.broken))
            if (t.fixed <= t.broken) failures += "${lang.code}: fixed ${t.fixed}, broke ${t.broken}"
            if (user.fixed <= user.broken) failures += "${lang.code} with the user: fixed ${user.fixed}, broke ${user.broken}"
            if (rare.rareFinal > rare.rareFirst) failures += "${lang.code}: the re-check changed rare words typed right"
            // One way too (#672): the totals above miss a re-check that changes some rare words and puts back others.
            if (rare.rareRechecked.isNotEmpty()) {
                failures += "${lang.code}: the re-check changed ${rare.rareRechecked.size} rare words the first pass left as typed: ${rare.rareRechecked}"
            }
        }
        runCatching { File(TestData.moduleDir, "build/recheck495-report.txt").writeText(out.toString(), Charsets.UTF_8) }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Types every message of [messages], the re-check after every word, and tallies what it did. */
    private fun run(lang: Lang, messages: List<List<Planned>>, userActs: Boolean): Tally {
        val t = Tally()
        messages.forEachIndexed { k, message ->
            val user = Random(USER_SEED + k)
            val entries = ArrayList<Entry>(message.size)
            val changesBefore = t.changes
            for (planned in message) {
                val left = entries.lastOrNull()?.current ?: BigramModel.START
                entries += firstPass(lang, planned, left, userActs, user, t)
                recheck(lang, entries, t)
            }
            if (t.changes > changesBefore) t.messagesChanged++
            tally(entries, t)
        }
        return t
    }

    private fun firstPass(lang: Lang, planned: Planned, left: String, userActs: Boolean, user: Random, t: Tally): Entry {
        val result = lang.correct(planned.typed, left)
        val committed = result.autoCorrection?.lowercase() ?: planned.typed
        // The simulated user: undoes a wrong correction, or picks the meant word from the strip.
        var current = committed
        var locked = false
        if (userActs) {
            val wrongFix = committed != planned.intended && committed != planned.typed
            val missed = committed == planned.typed && planned.typed != planned.intended
            if (wrongFix && user.nextDouble() < UNDO_CHANCE) { current = planned.typed; locked = true }
            else if (missed && result.suggestions.take(3).any { it.text.lowercase() == planned.intended } && user.nextDouble() < PICK_CHANCE) {
                current = planned.intended; locked = true
            }
            if (locked) t.locked++
        }
        return Entry(planned, result, left, committed, current, locked || planned.glued)
    }

    /** The word before the newest one, read again with the word now before it and the newest after it, as the keyboard does. */
    private fun recheck(lang: Lang, entries: List<Entry>, t: Tally) {
        val i = entries.lastIndex - 1
        if (i < 0) return
        val e = entries[i]
        val next = entries[i + 1]
        if (e.locked || next.planned.glued) return
        val left = if (i == 0) BigramModel.START else entries[i - 1].current
        val back = lang.corrector.recheckBack(e.result, e.current, e.left, left, next.current) ?: return
        val word = back.word.lowercase()
        if (back.made) {
            e.current = word
            t.changes++
            return
        }
        t.offers++
        val p = e.planned
        if (word == p.intended && e.current != p.intended) t.offersRight++
        else if (e.current == p.intended) t.offersWrong++
        if (t.offerExamples.size < EXAMPLES) t.offerExamples += "$left [${p.typed}: ${e.current} ?-> $word (${p.intended})] ${next.current}"
    }

    private fun tally(entries: List<Entry>, t: Tally) {
        t.messages++
        for ((i, e) in entries.withIndex()) {
            val p = e.planned
            t.words++
            if (p.typed != p.intended) t.typos++
            if (e.before == p.intended) t.beforeRight++
            if (e.current == p.intended) t.finalRight++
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
                if (e.firstPass == p.intended && e.current != p.intended) t.rareRechecked += note()
            }
        }
    }

    /** A sentence's words (lower case) and, for each, whether it is glued to a word next to it with no space ("can't", "кто-то"). */
    private class Sentence(val words: List<String>, val glued: BooleanArray)

    private fun sentences(lang: String): List<Sentence> =
        File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8).map { line ->
            val m = WORD.findAll(line).toList()
            val joined = BooleanArray(m.size) { i -> i > 0 && line.substring(m[i - 1].range.last + 1, m[i].range.first).none(Char::isWhitespace) }
            Sentence(m.map { it.value.lowercase() }, BooleanArray(m.size) { i -> joined[i] || (i + 1 < m.size && joined[i + 1]) })
        }

    /** The odd sentences as messages, one in-word typo each (a sentence's own random numbers, as in the experiment). */
    private fun messages(lang: Lang, sentences: List<Sentence>): List<List<Planned>> {
        val geometry = TestData.geometry(lang.code)
        val letters = TestData.letterRows(lang.code).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        return sentences.withIndex().filter { (k, s) -> s.words.size >= 2 && k % 2 == 1 }.map { (k, s) ->
            val words = s.words
            val rnd = Random(SEED * 1_000_003L + k)
            val positions = words.indices.filter { i -> words[i].length >= 3 && lang.lexicon.contains(words[i]) && words[i].all { it in letters } }
            val at = if (positions.isEmpty()) -1 else positions[rnd.nextInt(positions.size)]
            val typo = if (at < 0) null else Typos.typo(words[at], Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)
            words.mapIndexed { i, w -> Planned(w, if (i == at && typo != null) typo else w, glued = s.glued[i]) }
        }
    }

    /** The rare-word messages, and how many places of the held-out list were skipped as words the dictionary knows. */
    private class RareMessages(val messages: List<List<Planned>>, val skipped: Int)

    /**
     * The odd sentences typed right, one word replaced by a rare valid word the dictionary lacks
     * (eval/heldout_*.txt). Message `n` always pairs the same sentence (`n` modulo their count) with
     * the same place of the whole held-out list (`n` modulo its length), and is skipped when the
     * dictionary knows that place's word (#672): a word the dictionary learns takes only its own
     * messages away and moves no other word to another sentence. Messages are made until there are
     * [RARE_MESSAGES], so the skips never lower the count.
     */
    private fun rareMessages(lang: Lang, sentences: List<Sentence>): RareMessages {
        val list = File(TestData.resourceDir, "eval/heldout_${lang.code}.txt").readLines(Charsets.UTF_8)
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val odd = sentences.withIndex().filter { (k, s) -> s.words.size >= 2 && k % 2 == 1 }
        val messages = ArrayList<List<Planned>>(RARE_MESSAGES)
        var skipped = 0
        var n = 0
        while (messages.size < RARE_MESSAGES && n < RARE_MESSAGES * RARE_PLACE_TRIES) {
            val (k, s) = odd[n % odd.size]
            val word = list[n % list.size]
            n++
            if (lang.corrector.isKnown(word)) { skipped++; continue }
            val at = Random(RARE_SEED + k).nextInt(s.words.size)
            messages += s.words.mapIndexed { i, w -> if (i == at) Planned(word, word, rare = true) else Planned(w, w, glued = s.glued[i]) }
        }
        return RareMessages(messages, skipped)
    }

    private companion object {
        const val SEED = 11L
        const val USER_SEED = 4951L
        const val RARE_SEED = 4952L
        /** Rare-word messages per language: as many as the odd sentences gave before #672. */
        const val RARE_MESSAGES = 1500
        /** Places of the held-out list tried per message wanted, a bound for a list the dictionary mostly knows. */
        const val RARE_PLACE_TRIES = 4
        const val UNDO_CHANCE = 0.5
        const val PICK_CHANCE = 0.3
        const val EXAMPLES = 12
        /** Words typed right that the re-check may break per 1000 words (the experiment: 0.1 to 0.25 at margin 12). */
        const val MAX_BROKEN_PER_K = 1.0
        val WORD = Regex("\\p{L}+")
    }
}
