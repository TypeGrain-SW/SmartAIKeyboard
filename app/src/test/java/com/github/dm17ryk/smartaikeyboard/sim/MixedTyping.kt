package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchedPage
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import java.io.File
import kotlin.random.Random

/** Two languages of one message (#977): the [main] one and the [other] one whose words stand in it. */
internal data class MixedPair(val main: String, val other: String) {
    val id get() = "$main-$other"
    val languages get() = listOf(main, other)

    companion object {
        /** The pairs with messages. */
        val ALL = listOf(MixedPair("ru", "en"), MixedPair("he", "en"))

        /** The pairs with the same letters (#980): their words are in packs, so [SameLettersEvalTest] measures them. */
        val SAME_LETTERS = listOf(MixedPair("en", "es"), MixedPair("ru", "uk"))
    }
}

/** A piece of a word typed on one page; [lang] is null for a number. */
internal class MixedPart(val text: String, val lang: String?)

/** What stands between two spaces: one part, or several for a word in two languages (a Hebrew prefix and an English word). */
internal class MixedWord(val parts: List<MixedPart>) {
    val text = parts.joinToString("") { it.text }
    /** The language the word counts for: that of its last part, the word a prefix is attached to. */
    val lang: String? = parts.last().lang
}

/**
 * The mixed messages (#977): `src/test/resources/eval/mixed/<set>_<main>-<other>.txt`, one message a line,
 * `#` for comments. Every word has its language after a `~` (`-` for none: a number); the parts of one word
 * in two languages are joined by `|`: `ה-~he|link~en`.
 */
internal object MixedMessages {
    const val TUNING = "tuning"
    /** To judge a change with, never to tune on, as the split of #550. */
    const val FROZEN = "frozen"
    val SETS = listOf(TUNING, FROZEN)

    fun file(set: String, pair: MixedPair) = File(TestData.resourceDir, "eval/mixed/${set}_${pair.id}.txt")

    fun load(set: String, pair: MixedPair): List<List<MixedWord>> = file(set, pair).readLines(Charsets.UTF_8)
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line -> line.split(' ').map { word(it, pair) } }

    private fun word(token: String, pair: MixedPair) = MixedWord(token.split('|').map { part ->
        val lang = part.substringAfterLast('~', "")
        require(lang == "-" || lang in pair.languages) { "${pair.id}: no language of the pair on '$part' in '$token'" }
        MixedPart(part.substringBeforeLast('~'), lang.takeIf { it != "-" })
    })

    fun text(message: List<MixedWord>) = message.joinToString(" ") { it.text }

    /**
     * The language of a [typed] word by its letters only: the language of [pair] whose page has most of them; null
     * when none or both do. What marks the message files; the keyboard's own guess is [MixedLanguages.guess] (#978).
     */
    fun byLetters(typed: String, pair: MixedPair): String? {
        val counts = pair.languages.associateWith { lang -> typed.count { it.lowercaseChar() in lettersOf(lang) } }
        val best = counts.values.max()
        return counts.filterValues { it == best }.keys.singleOrNull()?.takeIf { best > 0 }
    }

    private val letters = HashMap<String, Set<Char>>()
    private fun lettersOf(lang: String) = letters.getOrPut(lang) { SimLanguage.load(lang).keyboard().letters.toSet() }
}

/** One part of a word as it came out, uncorrected: its letters, their touches, the page on the screen, and whether it was [chosen] for this part. */
internal class TypedPart(val text: String, val touches: List<Touch?>, val page: String, val chosen: Boolean)

/** The languages of a pair as the keyboard sees them, every list at hand (#978). */
internal object MixedLanguages {
    private val pages = HashMap<String, WordLanguage.Page>()
    private fun page(lang: String) = pages.getOrPut(lang) {
        val of = SimLanguage.load(lang)
        WordLanguage.Page(lang, LetterPlaces.of(lang, of.letterRows), TouchedPage(of.letterRows, of.shiftKey), TestData.lexicon(lang))
    }

    /** Seen from the page [here]. */
    fun seenFrom(here: String, pair: MixedPair, corrector: Corrector) =
        WordLanguage(page(here), pair.languages.filter { it != here }.map(::page), corrector::logProbOf)

    /** The keyboard's guess of the language [part] was meant in, after words in the languages [before], the nearest first. */
    fun guess(part: TypedPart, before: List<String?>, pair: MixedPair, corrector: Corrector): String? {
        val languages = seenFrom(part.page, pair, corrector)
        val meant = if (part.chosen) null else languages.meantIn(part.text, part.touches, before)
        return meant ?: languages.of(part.text, before.firstOrNull())
    }
}

/** When the user goes back to the main language's page after a word of the other language. */
internal enum class PageHabit(val label: String) {
    /** The page is switched before every word of another language. */
    AT_ONCE("at once"),
    /** The first word of the main language after an other-language one is still typed on the other page, by place, and left so. */
    LATE("late"),
}

/** What became of the words of one language in the messages of one set. */
internal class MixedTally(val lang: String, typist: String) {
    /** The words typed on their own page, counted as [SimRun] counts them. */
    val sim = SimTally(lang, typist)
    /** Of those, the words the correction changed into a word of the other language only, but for [prefixMends]. */
    var toOther = 0
    /** The words of which only a wrong Hebrew prefix was put right ([MixedRun.isPrefixMend], #1168): not in [toOther]. */
    val prefixMends = ArrayList<String>()
    /** The parts of words with a language, the wrong page's too, and how many the guess had right. */
    var guesses = 0; var guessedRight = 0
    /** Words typed on the wrong page ([PageHabit.LATE]); changed at all; changed into a word of that page's language. */
    var wrongPage = 0; var wrongPageChanged = 0; var wrongPageToOther = 0
    val toOtherExamples = ArrayList<String>()

    val toOtherPct get() = sim.pct(toOther, sim.words)
    val guessPct get() = sim.pct(guessedRight, guesses)
    val wrongPageToOtherPct get() = sim.pct(wrongPageToOther, wrongPage)
}

/** Types mixed messages through the real typing path, the page switched on the way (#977). */
internal object MixedRun {

    /**
     * One typist per language, both drawing from one random source, type every message of [messages]
     * for each of [seeds]. [correctorOf]: the corrector of a language's page. The result has one tally per
     * language of [pair]. [fit]: the typist's numbers. [onWord] hears of every word typed on its own page.
     */
    fun run(
        pair: MixedPair, messages: List<List<MixedWord>>, habit: PageHabit, seeds: Iterable<Int>,
        correctorOf: (String) -> Corrector = { SimLanguage.load(it).corrector }, fit: TypistModel = SimTypists.model,
        onWord: ((WordTyped) -> Unit)? = null,
    ): Map<String, MixedTally> {
        val keyboards = pair.languages.associateWith { SimLanguage.load(it).keyboard() }
        val tallies = pair.languages.associateWith { MixedTally(it, FittedTypist.NAME) }
        for (seed in seeds) {
            val rnd = Random(seed)
            val typists = pair.languages.associateWith { SimTypists.fitted(SimLanguage.load(it), fit = fit)(keyboards.getValue(it), rnd) }
            for (message in messages) {
                val typed = type(message, pair, habit, keyboards, typists)
                val raw = TypingSimulator.replay(typed.strokes, pair.main, correct = false, correctorOf = correctorOf)
                val fixed = TypingSimulator.replay(typed.strokes, pair.main, correct = true, { MixedLanguages.seenFrom(it, pair, correctorOf(it)) }, correctorOf = correctorOf)
                count(tallies, pair, message, typed, raw.text, fixed.text, correctorOf, onWord)
            }
        }
        return tallies
    }

    /** One word of a message: what stood for it [before] and [after] correction, its [slips] and its own [strokes] (space included). */
    class WordTyped(
        val word: MixedWord, val before: String?, val after: String?, val slips: List<TypingSimulator.Slip>, val strokes: List<Stroke>,
    )

    /** What the editor holds when [message] is typed with every key hit in its middle, uncorrected. */
    fun exactText(message: List<MixedWord>, pair: MixedPair, habit: PageHabit): String {
        val keyboards = pair.languages.associateWith { SimLanguage.load(it).keyboard() }
        val typed = type(message, pair, habit, keyboards, keyboards.mapValues { Typist(it.value, EXACT, Random(0)) })
        val correctorOf = { lang: String -> SimLanguage.load(lang).corrector }
        return TypingSimulator.replay(typed.strokes, pair.main, correct = false, correctorOf = correctorOf).text
    }

    /** Hits every key at its centre and never loses or doubles a press, as HyphenSimTest's. */
    private val EXACT = TypistProfile("exact", aim = 0.0, travel = 0.0, overshoot = 0.0, low = 0.0, lost = 0.0, double = 0.0)

    /** [typedParts]: what came out of each part, uncorrected; [wrongPage], [lost]: indexes of words. */
    private class Typed(val strokes: List<Stroke>, val typedParts: List<List<TypedPart>>, val wrongPage: Set<Int>, val lost: Set<Int>,
        /** The slips and the strokes of each word. */
        val slips: List<List<TypingSimulator.Slip>>, val own: List<List<Stroke>>)

    private fun type(
        message: List<MixedWord>, pair: MixedPair, habit: PageHabit,
        keyboards: Map<String, SimKeyboard>, typists: Map<String, SimTypist>,
    ): Typed {
        val strokes = ArrayList<Stroke>()
        val wrongPage = HashSet<Int>()
        val lost = HashSet<Int>()
        val slips = List(message.size) { ArrayList<TypingSimulator.Slip>() }
        val ownStrokes = List(message.size) { ArrayList<Stroke>() }
        var shown = pair.main
        val parts = message.mapIndexed { i, word ->
            word.parts.mapIndexed { k, part ->
                val lang = part.lang ?: shown // a number is typed on the page at hand
                val afterOther = k == 0 && i > 0 && message[i - 1].lang == pair.other && i - 1 !in wrongPage
                var chosen = false
                if (lang != shown) {
                    if (habit == PageHabit.LATE && lang == pair.main && afterOther) wrongPage += i
                    else { shown = lang; chosen = true; strokes += Stroke.Page(lang) }
                }
                val last = k == word.parts.lastIndex
                val typed = TypingSimulator.type(
                    if (last && i < message.lastIndex) part.text + " " else part.text,
                    keyboards.getValue(lang), typists.getValue(lang), keyboards.getValue(shown),
                )
                if (typed.slips.any { it.kind == TypingSimulator.Slip.Kind.LOST }) lost += i
                // [TypingSimulator.type] ends with a space of its own: only the last word of the message needs it.
                val own = typed.strokes.dropLast(1)
                strokes += own
                slips[i] += typed.slips
                ownStrokes[i] += own
                val letters = own.filterIsInstance<Stroke.Letter>()
                val touches = letters.flatMap { l -> l.text.map { if (l.text.length == 1) l.touch else null } }
                TypedPart(letters.joinToString("") { it.text }, touches, shown, chosen)
            }
        }
        strokes += Stroke.Space
        return Typed(strokes, parts, wrongPage, lost, slips, ownStrokes)
    }

    private fun count(
        tallies: Map<String, MixedTally>, pair: MixedPair, message: List<MixedWord>, typed: Typed, raw: String, fixed: String,
        correctorOf: (String) -> Corrector, onWord: ((WordTyped) -> Unit)?,
    ) {
        val intended = message.map { it.text }
        val before = TypingSimulator.align(intended, TypingSimulator.words(raw))
        val after = TypingSimulator.align(intended, TypingSimulator.words(fixed))
        val guessed = ArrayDeque<String?>()
        message.forEachIndexed { i, word ->
            word.parts.forEachIndexed { k, part ->
                val at = typed.typedParts[i][k]
                val guess = MixedLanguages.guess(at, guessed.take(WORDS_BEFORE), pair, correctorOf(at.page))
                if (guess != null) guessed.addFirst(guess)
                val t = tallies[part.lang] ?: return@forEachIndexed
                t.guesses++
                if (guess == part.lang) t.guessedRight++
            }
            val lang = word.lang ?: return@forEachIndexed
            val t = tallies.getValue(lang)
            // On the wrong page the main language was meant, a prefix of an other-language word too.
            val own = if (i in typed.wrongPage) pair.main else lang
            val other = pair.languages.first { it != own }
            val turned = before[i] != after[i] && (turnedInto(before[i], after[i], correctorOf(own), correctorOf(other)) ||
                i !in typed.wrongPage && isOtherPrefix(word, before[i], after[i]))
            val change = "${word.text}: ${before[i]} -> ${after[i]}"
            val mend = i !in typed.wrongPage && isPrefixMend(word, before[i], after[i])
            if (mend) t.prefixMends += change else if (turned) t.toOtherExamples += change
            if (i in typed.wrongPage) {
                t.wrongPage++
                if (before[i] != after[i]) t.wrongPageChanged++
                if (turned) t.wrongPageToOther++
            } else {
                t.sim.add(word.text, before[i], after[i], lostPress = i in typed.lost)
                if (turned && !mend) t.toOther++
                onWord?.invoke(WordTyped(word, before[i], after[i], typed.slips[i], typed.own[i]))
            }
        }
    }

    /**
     * Whether the change of an English [word] is only that it got the very Hebrew prefix the message has there: "נ-update"
     * became "ה-update" (#1168). [turnedInto] takes each such mend for harm, as the prefix is a Hebrew word that was not
     * there before; 35 of the 36 cases it counted with that fix were correct mends, so the owner agreed on 2026-12-31
     * to leave these out. Nothing else is left out: not another prefix, a Hebrew part besides it, or an
     * English part changed into anything but the word meant.
     */
    internal fun isPrefixMend(word: MixedWord, before: String?, after: String?): Boolean {
        val prefix = hebrewPrefix(word) ?: return false
        val (typed, typedRest) = PREFIXED.matchEntire(before.orEmpty())?.destructured ?: return false
        if (typed == prefix || after?.startsWith("$prefix-") != true) return false
        // As meant, or the English part exactly as it was typed, its own slip left.
        return after == word.text || after == "$prefix-$typedRest"
    }

    /**
     * Whether an English [word] got another Hebrew prefix than the message has: "נ-update" or "ה-update" became
     * "מ-update" (#1168). Counted as [turnedInto] is, which does not see it: "מ" alone is no word of the list.
     */
    internal fun isOtherPrefix(word: MixedWord, before: String?, after: String?): Boolean {
        val prefix = hebrewPrefix(word) ?: return false
        val put = PREFIXED.matchEntire(after.orEmpty())?.groupValues?.get(1) ?: return false
        return put != prefix && before?.startsWith("$put-") != true
    }

    /** The one-letter Hebrew prefix the message has before an English [word]; null without one. */
    private fun hebrewPrefix(word: MixedWord): String? =
        word.parts.takeIf { it.size == 2 && it[0].lang == "he" && it[1].lang == "en" }?.let { ONE_PREFIX.matchEntire(it[0].text)?.groupValues?.get(1) }

    private val ONE_PREFIX = Regex("([א-ת])-")
    private val PREFIXED = Regex("([א-ת])-(.+)")

    /** Whether [after] has a word that only the [other] language knows and that was not there [before]. */
    internal fun turnedInto(before: String?, after: String?, own: Corrector, other: Corrector): Boolean {
        val had = wordsIn(before).toSet()
        return wordsIn(after).any { it !in had && other.isKnown(it) && !own.isKnown(it) }
    }

    private fun wordsIn(text: String?) = text.orEmpty().lowercase().split(NOT_IN_WORD).filter { it.isNotEmpty() }

    /** How many words back the keyboard looks. */
    private const val WORDS_BEFORE = 6

    private val NOT_IN_WORD = Regex("[^\\p{L}'’]+")
}
