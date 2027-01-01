package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import kotlin.random.Random

/**
 * What one simulated typist did in one language. For every intended word:
 * - typo: it came out wrong without correction;
 * - fixed: typo, and correction made it right;
 * - broken: typed right, and correction made it wrong;
 * - missed: typo, and still wrong with correction.
 *
 * Words lost entirely (a lost press on a one-letter word) count as missed.
 */
internal class SimTally(val lang: String, val typist: String, val shape: SimShape = SimShape.PHONE) {
    /** False for texts of real people ([TalkTexts]): the report then has counts and single words, no examples. */
    var showTexts = true
    var sentences = 0
    var words = 0; var typos = 0; var fixed = 0; var broken = 0; var missed = 0
    /** Words with a lost press, and how many of them ended right with correction. */
    var lostWords = 0; var lostRecovered = 0
    val nanos = ArrayList<Long>()
    /** Intended key -> what registered ("a>s", "a>␣"), over all presses. */
    val confused = HashMap<String, Int>()
    /** Slips by kind, over all presses. */
    val slips = HashMap<TypingSimulator.Slip.Kind, Int>()
    val brokenWords = HashMap<String, Int>()
    val brokenExamples = ArrayList<String>()
    val missedExamples = ArrayList<String>()
    /** Presses the typist aimed, spaces between words included ([TypingSimulator.Typed.presses]). */
    var presses = 0

    fun pct(n: Int, of: Int) = if (of == 0) 0.0 else 100.0 * n / of
    val typoPct get() = pct(typos, words)
    val fixedPct get() = pct(fixed, typos)
    val brokenPct get() = pct(broken, words - typos)
    val wrongBefore get() = typoPct
    val wrongAfter get() = pct(missed + broken, words)
    val lostRecoveredPct get() = pct(lostRecovered, lostWords)

    /** Counts one intended [word]: what stands for it [before] correction and [after]; [lostPress]: a press of it was lost. */
    fun add(word: String, before: String?, after: String?, lostPress: Boolean) {
        val typedRight = before == word
        val endedRight = after == word
        words++
        if (!typedRight) typos++
        if (lostPress && !typedRight) { lostWords++; if (endedRight) lostRecovered++ }
        when {
            !typedRight && endedRight -> fixed++
            typedRight && !endedRight -> {
                broken++
                brokenExamples += "$word -> $after"
                brokenWords.merge(word, 1, Int::plus)
            }
            !typedRight -> { missed++; missedExamples += "$word: $before -> $after" }
        }
    }

    fun top(map: Map<String, Int>, n: Int) = map.entries.sortedWith(compareBy({ -it.value }, { it.key })).take(n)
}

/** Types a language's sentences with one typist through the real typing path and counts the outcome. */
internal object SimRun {

    fun run(lang: SimLanguage, seed: Int, sentences: Int, typist: TypistFactory): SimTally =
        runOn(lang, seed, sentences, typist, lang.keyboard(), lang.corrector)

    /** [keyboard] and [corrector]: another geometry than the language's own (#387 PHASE 1 EVAL). */
    fun runOn(
        lang: SimLanguage, seed: Int, sentences: Int, typist: TypistFactory,
        keyboard: SimKeyboard,
        corrector: com.github.dm17ryk.smartaikeyboard.engine.Corrector,
    ): SimTally {
        val simTypist = typist(keyboard, Random(seed))
        return SimTally(lang.code, simTypist.name).also { typeInto(it, lang, sentences, simTypist, keyboard, corrector) }
    }

    /** [run] on a keyboard of [shape]; [showTexts] as in [SimTally]. */
    fun runShape(lang: SimLanguage, seed: Int, sentences: Int, typist: TypistFactory, shape: SimShape, corrector: com.github.dm17ryk.smartaikeyboard.engine.Corrector, showTexts: Boolean): SimTally {
        val keyboard = shape.keyboard(lang)
        val simTypist = typist(keyboard, Random(seed))
        return SimTally(lang.code, simTypist.name, shape).also {
            it.showTexts = showTexts
            typeInto(it, lang, sentences, simTypist, keyboard, corrector)
        }
    }

    /** [run], counted into [t], which may hold other seeds already (#977). */
    fun runInto(t: SimTally, lang: SimLanguage, seed: Int, sentences: Int, typist: TypistFactory) {
        val keyboard = lang.keyboard()
        typeInto(t, lang, sentences, typist(keyboard, Random(seed)), keyboard, lang.corrector)
    }

    private fun typeInto(
        t: SimTally, lang: SimLanguage, sentences: Int, simTypist: SimTypist, keyboard: SimKeyboard,
        corrector: com.github.dm17ryk.smartaikeyboard.engine.Corrector,
    ) {
        for (sentence in lang.sentences.take(sentences)) {
            t.sentences++
            val typed = TypingSimulator.type(sentence, keyboard, simTypist)
            val raw = TypingSimulator.replay(typed.strokes, corrector, correct = false)
            val fixed = TypingSimulator.replay(typed.strokes, corrector, correct = true)
            t.nanos += fixed.finishNanos
            count(t, sentence, typed, raw.text, fixed.text)
        }
    }

    private fun count(t: SimTally, sentence: String, typed: TypingSimulator.Typed, raw: String, fixed: String) {
        t.presses += typed.presses
        for (s in typed.slips) {
            t.slips.merge(s.kind, 1, Int::plus)
            if (s.kind == TypingSimulator.Slip.Kind.SUBSTITUTED || s.kind == TypingSimulator.Slip.Kind.SPACE_FOR_LETTER ||
                s.kind == TypingSimulator.Slip.Kind.LETTER_FOR_SPACE
            ) {
                t.confused.merge("${show(s.intended.lowercaseChar())}>${s.got.map(::show).joinToString("")}", 1, Int::plus)
            }
        }
        val lostIn = typed.slips.filter { it.kind == TypingSimulator.Slip.Kind.LOST }.map { it.word }.toSet()
        val intended = TypingSimulator.words(sentence)
        val before = TypingSimulator.align(intended, TypingSimulator.words(raw))
        val after = TypingSimulator.align(intended, TypingSimulator.words(fixed))
        intended.forEachIndexed { i, word -> t.add(word, before[i], after[i], lostPress = i in lostIn) }
    }

    private fun show(c: Char) = if (c == ' ') "␣" else c.toString()
}

/** Makes a typist for a keyboard, reproducibly from a random source. */
internal typealias TypistFactory = (SimKeyboard, Random) -> SimTypist

/** The simulated typists by name: the fitted one and the guessed profiles of #98. */
internal object SimTypists {
    /** The committed fit (src/test/resources/sim/typist_fitted.json). */
    val model: TypistModel by lazy { TypistModel.read(File(TestData.resourceDir, TypistModel.RESOURCE)) }

    /**
     * The fit of 2026-12-11, from 4,181 letter presses. A gate whose numbers were written down with this typist
     * keeps typing with it: numbers compare only with numbers from the same input (#1132).
     */
    val modelOf20261211: TypistModel by lazy { TypistModel.read(File(TestData.resourceDir, "sim/typist_fitted_2026-12-11.json")) }

    /**
     * The fit of 2026-12-31, as it was before all its counts were written in fives (#1193): for the gates whose
     * numbers were made with it. The committed fit has the same statistics, a little differently rounded.
     * Its counts are in fives, but for the places of [SpacePlaces.letterForSpace], which the typist draws from.
     */
    val modelOf20261231: TypistModel by lazy { TypistModel.read(File(TestData.resourceDir, "sim/typist_fitted_2026-12-31.json")) }

    fun fitted(lang: SimLanguage, kind: TypistKind = TypistKind.OWNER, fit: TypistModel = model): TypistFactory =
        { kb, rnd -> FittedTypist(kb, fit, rnd, lang.layoutId, kind) }

    fun guessed(profile: TypistProfile): TypistFactory = { kb, rnd -> Typist(kb, profile, rnd) }

    /**
     * Typists for [spec]: "fitted"; "guessed" (the normal profile); a guessed profile by name
     * ("careful", "normal", "fast", "thumbs"); a [TypistKind] by name, or "kinds" for all of them; "compare"
     * (guessed normal and fitted); "all" (the guessed ones and fitted). [fit]: another fit than the committed one.
     */
    fun parse(spec: String, lang: SimLanguage, fit: TypistModel = model): List<TypistFactory> = spec.split(',').map { it.trim().lowercase() }.flatMap { name ->
        when (name) {
            "kinds" -> TypistKind.entries.map { fitted(lang, it, fit) }
            in TypistKind.entries.map { it.id } -> listOf(fitted(lang, TypistKind.entries.first { it.id == name }, fit))
            "guessed" -> listOf(guessed(TypistProfile.NORMAL))
            "compare" -> listOf(guessed(TypistProfile.NORMAL), fitted(lang, fit = fit))
            "all" -> TypistProfile.ALL.map(::guessed) + fitted(lang, fit = fit)
            else -> listOf(guessed(TypistProfile.ALL.firstOrNull { it.name == name } ?: error("no typist '$name'")))
        }
    }
}
