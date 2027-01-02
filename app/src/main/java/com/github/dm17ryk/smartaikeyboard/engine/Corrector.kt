package com.github.dm17ryk.smartaikeyboard.engine

import java.text.Normalizer
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Noisy-channel spelling corrector for one language.
 *
 * score(candidate) = log P(candidate) - alpha * typingCost(candidate -> typed)
 *
 * typingCost is a weighted edit distance where the weights come from the keyboard geometry:
 * hitting a neighbouring key is cheap, a key further away dearer, up to [Config.farSubCost]. Space errors are
 * handled separately: a missing space ([correct] splits a glued word) and an extra space or a
 * space hit instead of a nearby letter ([tryMerge] joins two tokens). Letters written for others
 * by their sound make a second channel, from the language's data ([SpellingSlips], #497).
 */
class Corrector(
    private val lexicon: Lexicon,
    /** Where the letters' keys are; [useGeometry] moves them (#387). None: no key is near another (#505). */
    geometry: KeyGeometry = KeyGeometry(emptyList(), shiftKey = false),
    private val config: Config = Config(),
    /** Letter model for the "real word that is not in the dictionary" hypothesis; null disables it. */
    private val charModel: CharModel? = null,
    /** Attached prefixes that still form a valid word with a known remainder (Hebrew ו, ה, ב, ...). */
    private val wordPrefixes: List<String> = emptyList(),
    /** Language spelling rule; a string that breaks it can only be a typo. */
    private val isPlausibleSpelling: (String) -> Boolean = { true },
    /** Previous-word context model; null scores every word by its frequency alone. */
    private val bigrams: BigramModel? = null,
    /** Known abbreviations and their written forms ("usa" -> "USA", "צהל" -> "צה״ל"). */
    private val abbreviations: Abbreviations = Abbreviations.EMPTY,
    /**
     * Particles written with a hyphen ("-то", "кое-") for the hyphenated words put back ([Hyphens]);
     * null: no hyphens are put back in this language.
     */
    hyphenParticles: HyphenParticles? = null,
    /**
     * Known misspellings and their right form ("вобщем" -> "в общем"). The [lexicon] must be
     * loaded without them ([Lexicon.load]), so they are unknown words that are never suggested.
     */
    private val misspellings: Misspellings = Misspellings.EMPTY,
    /** Proper nouns and their written forms ("paris" -> "Paris", #370), given to every result ([named]). */
    private val properNouns: ProperNouns = ProperNouns.EMPTY,
    /**
     * Letters this language's writers put for others by their sound ("дезайнер" for "дизайнер",
     * #497): the spelling channel, next to the keys' distances ([spellingSlipWords]).
     */
    private val spellingSlips: SpellingSlips = SpellingSlips.EMPTY,
    /**
     * Letters written for another in the same word ([LanguageRules.equivalentLetters], Russian ё for
     * е): one spelling ([spellingKey]) and practically the same key.
     */
    private val equivalentLetters: Map<Char, Char> = emptyMap(),
    /** Final letter forms and their letters ([LanguageRules.finalForms], Hebrew ך for כ). */
    finalForms: Map<Char, Char> = emptyMap(),
    /**
     * Marks written inside a word like a letter ([LanguageRules.wordMarks], Hebrew geresh): where the
     * language has the geresh, its words are written with an apostrophe ([Lexicon.folded]), and a word
     * typed without it that is no word gets it ([withGeresh], #761).
     */
    wordMarks: String = "",
    /** [LanguageRules.rareSpellingSlipLength]: where [Config.spellingSlipRareLength] leaves it to the language. */
    private val rareSpellingSlipLength: Int = Int.MAX_VALUE,
    /**
     * [LanguageRules.gluedParticles]: letters that are a word of their own when typed onto a word ([gluedParticle]). A
     * language that has them also keeps a one-letter word glued onto the next one ([gluedFirstWord]).
     */
    private val gluedParticles: String = "",
    /** [LanguageRules.letterMarks]: the marks with which a word is still one of this language to check (#994). */
    val letterMarks: String = "",
    /** The rules for nouns with a capital, words made of nouns and letters typed out, where the language has them (#1033). */
    private val nounRules: NounRules? = null,
    /** [LanguageRules.elidedParts]: what stands behind one and its apostrophe is a word of its own (#1051). */
    val elidedParts: Set<String> = emptySet(),
    /** The capital and small letters of this language (#1100): every word asked here is cased by it. */
    val casing: Casing = Casing.PLAIN,
) {
    private fun String.lower(): String = casing.lower(this)
    private fun Char.lower(): Char = casing.lower(this)

    /** [candidate] with the capitals of [typed], those of this language. */
    private fun matchCase(typed: String, candidate: String): String = Companion.matchCase(typed, candidate, casing)

    data class Config(
        val alpha: Double = 3.0,
        val maxResults: Int = 3,
        /** Minimum score lead of the best correction over the runner-up before auto-replacing. */
        val autoMargin: Double = 0.7,
        /**
         * Typing cost by which a word within [autoMargin] of another must be cheaper (a whole
         * near-key slip, 1.0) to be taken over it: a word that needs a slip more does not make a
         * close call (#247).
         */
        val closeCallSlip: Double = 1.0,
        /**
         * Score lead over keeping the typed word that a word needs before [closeCallSlip] may settle
         * a close call for it. In the evals 4 keeps rare-word harm where it was (en and ru 14.1%,
         * he 13.6% -> 13.7%) and still fixes 1.0 (en), 0.3 (ru) and 1.3 (he) points more typos;
         * with no lead ru harm rose to 15.9%. "Каома" -> "Карма" led by 4.6.
         */
        val closeCallLead: Double = 4.0,
        /**
         * Typing cost under which a word of the typed length is a near-exact reading of the typed
         * letters ([isNearExact]): [closeCallSlip] settles a close call for it without
         * [closeCallLead] (#509). Half a slip: a touch costs
         * less only when it landed nearer the word's key than the typed one ([Typing.touchCost]), so
         * the touches themselves read the word. "Вема" after "и", the touch on м right by с: "веса"
         * (0.08 on the phone) scored within autoMargin of the commoner "весна" (one letter more,
         * 1.48) and led keeping the typed word by less than closeCallLead, so the typo stayed.
         */
        val nearExactCost: Double = 0.5,
        /**
         * Below this cost the one wrong key of a word was hit towards the right one: in a close call ([autoMargin]) the word goes
         * before a reading of two slips or more that costs [touchedSlipLead] more ([touchedSlip], #849). Only where nothing else
         * goes in, and only by the press itself ([hitTowards]).
         * With the fitted typist on the tuning sentences (new seeds; en 9, ru 2, he 6 half sets) the rule put 40 more slips right and 2 wrong,
         * and changed none of 12,272 right words the dictionary lacks. At a higher cost the right ones are as many as the wrong ones.
         */
        val touchedSlipCost: Double = 0.8,
        /**
         * How many key widths towards the right key that press must lean at least. Between keys a whole width apart [touchedSlipCost]
         * asks for as much; on a narrow row it alone let a press in the very middle count (#1227).
         */
        val touchedSlipLean: Double = 0.2,
        /** How much more such a reading must cost ([slipsOf]) than the word one key away ([touchedSlipCost]). */
        val touchedSlipLead: Double = 0.7,
        /** Score lead over the unknown typed word that the word one key away needs for it ([touchedSlipCost]): with less, real words the dictionary lacks changed. */
        val touchedSlipTypedLead: Double = 1.5,
        /**
         * Score lead, per slip of difference, that a word which drops or adds letters needs over a
         * word of the typed length that needs only slips to neighbouring keys ([isNeighbourSlips])
         * and at least [closeCallSlip] fewer slips; with less, the two make a close call that the
         * reading with fewer slips settles ([closeMargin], #444). "Жемть" -> "Есть" (an extra letter,
         * 2.2 slips more) led "Жесть" by 2.73 on the phone, and "Сесьоам" -> "Сестра" (2.2 slips
         * more) led "Сестрам" by 1.09 on the phone and by 1.99 with the touches of NeighbourSlipTest:
         * both times "Жесть" and "Сестрам" were meant; anything above 1.25 (2.73 / 2.2) fixes both.
         * In the evals (#444) no figure is worse than with 0 (autoMargin alone) at 1.5 or 2; 2 fixes
         * a few more typos (corrector eval ru 87.8% -> 87.9%, context eval he 80.1% -> 80.3%, wrong
         * corrections ru 2.4% -> 2.3%, en 2.2% -> 2.1%; the fitted typist he 72.3% -> 72.6%). At
         * 2.5 Hebrew fixes fewer typos (corrector eval 68.7% -> 68.5%).
         */
        val neighbourSlipLead: Double = 2.0,
        /**
         * Score lead, per slip of difference, that a word of the typed length needs over another
         * word of the typed length that needs only slips to neighbouring keys and at least
         * [closeCallSlip] fewer slips; with less, the two make a close call that the reading with
         * fewer slips settles ([sameLengthMargin], #466). "модныц" after "самый": "мощный" (two
         * slips) led "модный" (one, 1.2 slips fewer) by 5.46 on the phone and replaced it, so
         * anything above 4.55 fixes it; [neighbourSlipLead] (2) does not.
         * In the corrector and context evals (#466) 4 and 5 lose no typo fixed before and fix a
         * few more in each language. Against 4, 5 also leaves one wrong correction as typed (en,
         * after "про") and leaves one Hebrew typo in context as typed, as before, that 4 fixes.
         */
        val sameLengthSlipLead: Double = 5.0,
        /**
         * Score lead at which a word one far key away goes in before a word one neighbour key away
         * that the rules above picked ([overFarKey], #924). "мома" after "из", the м hit towards с:
         * "сома" (86 times in the dictionary) went in over "дома" (68664), which led it by 8. Counted
         * over 135000 typos with their touches (#924): at 5 it puts 64 right and 1 wrong; at 4, 84 and
         * 4; at 2, 144 and 12. A word one slip of spelling away needs the same lead over a word that
         * went in only as the one a key away: 18 right and none wrong of 48000 typos.
         */
        val farOverNearLead: Double = 5.0,
        /** Score lead over every other reading that word needs as well: no close call goes in that way (#924). */
        val farOverNearNext: Double = 1.0,
        val splitCost: Double = 0.6,
        val mergeCost: Double = 1.2,
        val mergeMargin: Double = 1.0,
        /**
         * Penalty for reading a token as a word missing from the dictionary when judging an
         * accidental space: "бол шое" is two fragments of one word far more often than two new words.
         */
        val mergeUnknownPenalty: Double = 3.0,
        /**
         * Typing cost added to a merge whose word needs a slip more than the spaces ([slipJoin],
         * #499) for being two errors rather than one: the cost of a whole near-key slip, as for
         * [slipSplitCost].
         */
        val mergeSlipCost: Double = 1.0,
        /**
         * Most the slips of such a merge may cost, the spaces aside ([slipJoin], #499): one slip, a
         * neighbouring key (1.0), a diagonal one or a press that never registered (1.4), as
         * [oneSlipCost]. A far key (up to [farSubCost]) is no slip of the finger next to a space.
         */
        val mergeSlipMaxCost: Double = 1.6,
        /**
         * Score lead such a merge needs over every other word a slip away from the parts ([slipJoin],
         * #499). In the accidental-space eval (a space for a letter and one more slip), against
         * [autoMargin] (0.7), 2.5 merges 0.7 (en), 1.5 (ru) and 1.0 (he) points fewer right and 0.4,
         * 0.5 and 1.1 fewer wrong; 4.0 gives up about as many right ones again for fewer wrong ones.
         */
        val mergeSlipLead: Double = 2.5,
        val completionPenalty: Double = 1.5,
        val userWordLogProb: Double = -11.0,
        /** log P(the user meant a word that is not in the dictionary). */
        val oovLogPrior: Double = 2.0,
        /** How much more likely than the out-of-dictionary reading a correction must be. */
        val oovMargin: Double = 0.0,
        /**
         * Score lead over keeping an unknown typed word that any candidate (a correction, a split, ...)
         * needs to replace it on its own, however bold the setting: the user's boldness lowers the
         * leads measured from the typed word, never this floor (#384: on Strong a split scoring under
         * the typed word replaced it). The word one slip away of #197 needs only to beat its cap
         * ([unknownWordCap]), which is no estimate of the typed word.
         * 0: the largest lead that fixes as many typos as before in every language (corrector eval,
         * #384), so the user's setting still decides how bold to be. 0.1 fixes 0.1 (ru) and 0.3 (he)
         * points fewer typos, 0.3 fixes 0.2, 0.4 and 0.8 fewer for 0.6, 0.3 and 0.8 points less harm,
         * and the lead "виспер" -> "виппер" needs (0.12 on the phone, 0.32 here) costs as much. A lead
         * for splits only (0.3) changed 0.25 (en) points fewer rare words but put back 1 or 2 in 205
         * missed spaces fewer.
         */
        val unknownWordLead: Double = 0.0,
        /**
         * Typing cost added to a split with a slip in one half ([slipSplits], #293) for being two
         * errors, a missed space and a slip, rather than one: the cost of a whole near-key slip. In
         * the corrector eval (#293) with 1.0 the glued words typed right split as often as before,
         * and 57 (en), 63 (ru) and 49% (he) of glued pairs with a slip split right (under 1% before);
         * with 0.5, 62 to 66% split right, but 1.4 (en) and 2.0 (he) in 100 glued words typed right
         * no longer did (a rare half read as a common word one slip away).
         */
        val slipSplitCost: Double = 1.0,
        /**
         * Lead over every other reading that a frequent pair glued with a far key ([phraseSlips], #414) needs
         * to go in; with less it is only offered. With 3, of 250 glued pairs with a far key 77 (en), 63 (ru)
         * and 49 (he) are put right (none before), and of 250 with a near key one in Hebrew is lost. Put in
         * with any lead, seven English ones with a near key were lost, and near keys are far more common.
         */
        val farSplitLead: Double = 3.0,
        /** Lead up to which a word that needs a far key gives way to a frequent pair with every letter as pressed ([farKeyRivals], #1062). */
        val farKeyOverPair: Double = 3.0,
        /**
         * Most typing cost of a next key hit near its edge ([edgeDoubt], #570); a slip on the border costs 0.5, one in the
         * middle of the wrong key 0.9.
         * With 3 off the cap and touches scattered by 0.3 of a key, of the typos of all dictionary words that stayed 1158 in
         * 13378 (ru), 1270 in 8269 (en) and 732 in 15506 (he) are put right and 1, 13 and 9 become another wrong word; of the
         * rare words the dictionary lacks, typed right, 3 in 3637, 2 in 2729 and 3 in 2778 are changed.
         */
        val edgeSlipCost: Double = 0.7,
        /** What such a touch takes off the cap of the unknown typed word ([edgeDoubt], #570). */
        val edgeSlipDoubt: Double = 3.0,
        /**
         * Typing cost added to a known misspelling typed with a slip on top ([misspellingSlips], #404)
         * for being two errors, the misspelling and the slip, rather than one: the cost of a whole
         * near-key slip, as for [slipSplitCost]. "аобщем" -> "в общем" still leads "а общем" by 2.6.
         * Without it, "reay" became "really" ("realy" with the l left out) where "ready" was meant,
         * and the context eval (no context) fixed one English typo in 2301 fewer than without #404.
         */
        val misspellingSlipCost: Double = 1.0,
        /**
         * The furthest an unknown word may be from its replacement and still be replaced on its own;
         * further corrections are only offered ("коччит" is not silently turned into "кричит").
         */
        val autoMaxCost: Double = 3.0,
        /**
         * The most slips ([slipsOf]) a word may need to count as a near reading behind a best word too
         * far to go in ([autoMaxCost], #724). Such a near word leads the strip, one tap away; it is not
         * put in (#803). 1.2 covers one slip to a key at the side (about 1.0 without touch data, 0.1 to
         * 0.5 with a touch at the key's edge), a doubled letter typed once, and a lost last letter that
         * costs 1.0 or a little more; a key on the diagonal (about 1.5) is left out, as is a word of two
         * slips. "Коччит" -> "косит" costs 1.9 and stays outside.
         *
         * Put in, the near word was right only 3.6 (Hebrew) to 9.7 (English) times for each wrong one
         * in natural words typed with touches (#803), and no gate on its lead or on how much cheaper
         * it is than the top word reached ten to one with half of the right ones left. As the strip's
         * first word it was right where the old first word was not nine times for each time it moved
         * the right word down. A near word that is a higher word with one spelling slip ("посмотрем" behind
         * "посмотрим") is not offered: that word was meant.
         */
        val nearBehindCost: Double = 1.2,
        /**
         * Score lead over the typed word that such a near word needs ([nearBehindCost]). None: it
         * still has to win the usual judgement among the words near enough to go in (#803).
         */
        val nearBehindLead: Double = 0.0,
        /**
         * How far the strip's first word may lead such a near word ([nearBehindCost]) in score, and the near
         * word still be offered before it (#803): "текут слёлы" keeps "слёзы" first (6.0 ahead), not "следы".
         * Measured on unseen seeds (80321, 80322; natural words, right : wrong of the changed first word):
         * no limit ru 181:31, en 62:5, he 245:27; 5 gives 144:14, 61:1, 233:19; 4 gives 124:11, 60:0,
         * 223:17, ten to one or better in each; 3 gives 107:6, 48:0, 202:13. With one letter replaced
         * by any key, the wrong first words fall from 782, 250, 578 with no limit to 119, 54, 144 at 4
         * (258, 90, 257 at 5).
         */
        val nearOfferMaxLead: Double = 4.0,

        /**
         * A word with its last letter typed on a far key goes in over the word that only lost its last letter from this
         * lead on ([lostLastLetter], #895). Below it the longer word was meant about 50 times as often in Russian, with
         * one press in 2000 taken to land on any far key.
         */
        val lostLetterLead: Double = 2.0,
        /**
         * Typed letters up to which [autoMaxCost] holds as it is. Each further letter raises it by
         * [autoMaxCostPerLetter], but only for a correction that leads every other reading by
         * [longWordLead]: three slips leave a short word many words it could be, and a long one
         * usually still one ("Пользоапль" -> "Пользователь"): a 10-letter word may cost 4.35 (the
         * search itself stops at 4.6, [maxCostFor]).
         */
        val autoMaxCostLetters: Int = 7,
        val autoMaxCostPerLetter: Double = 0.45,
        /**
         * Score lead over the next different candidate and over keeping the typed word that a
         * correction of a long word needs to use the extra cost allowed by [autoMaxCostPerLetter].
         * At 3 the evals (#194) change twice as many valid rare words; "Пользователь" led by 5.8.
         */
        val longWordLead: Double = 5.0,
        /**
         * Slips ([slipCount]: letters typed in place of others, left out, added or swapped, whatever
         * the keys) a correction may be from the typed word and replace it with no lead of its own
         * ([farSlipLead], #543): the near fixes.
         */
        val nearSlips: Int = 2,
        /**
         * Score lead over the next different candidate and over keeping the typed word that a
         * correction needs for each slip past [nearSlips] before it replaces the word on its own;
         * with less it is only offered (#543). Touches on the edges of keys make each slip cheap,
         * so the cost alone let a word five slips away in on the phone: "песпттание" ->
         * "печатаете" (3.0, [autoMaxCost]) and "ьаблерлне" -> "таблеток", and both times the word
         * meant was one the dictionary lacks. With such touches (CorrectorTest) they cost 3.0 and
         * 3.4 and lead by 6.8 and 7.1. 2.5 (7.5 for five slips) is the
         * least round step that keeps both (2 lets both in). ("печатание" is in the dictionary
         * since #246: three slips away, it now comes first.) Typed that way, with the touches on
         * the key borders (CorrectorEvalTest, several slips), common words with three and four
         * slips and rare words with one to three, it holds back 179 (en), 194 (ru) and 220 (he)
         * right corrections and 127, 123 and 195 wrong ones that every other rule would let in:
         * 53 to 61% right, under the two in
         * three above which holding back costs more than it spares, as a wrong word costs an undo
         * and the word typed again and a right one held back a tap in the strip. 3 holds back a
         * larger share of right ones, and a lead only from four slips on (3.75 or 5 each, enough
         * for the two phone words) held back mostly right ones (85 to 92%). In the corrector and
         * context evals the figures move by 0.1 to 0.2 points at most, wrong and harm down; in
         * the typing simulator (first measured, before #246) the fitted typist fixed 0.3 (ru) and
         * 0.7 (he) points fewer typos. A completion's untyped ending is no slip ([slipCount]).
         * "идиокоатия" -> "демократия" (four slips, "идиократия" meant) leads by 7.4 with such
         * touches, over the 5.0 asked: only a step near 4 would hold it, which holds back far more
         * right fixes.
         */
        val farSlipLead: Double = 2.5,
        /**
         * From this length of the word meant, a double letter of the word typed once is not
         * counted as a slip for the [farSlipLead] gate (#704): "заоегистрировпные"
         * is two near slips from "зарегистрированные" and the dropped "н", not three, and went
         * unfixed. Measured with touch scatter (TouchProbeTest: a double dropped from words of 7
         * letters or more, and ordinary typing of the same words; only calls the rule changes).
         * The limit was picked on seeds 7 and 8: from 9 letters ru 36:2 and en 18:1 (54:3, 55:3
         * with Hebrew's 1:0), from 8 letters ru 45:4, en 30:4 and Hebrew 11:8 (29:11 from 7),
         * under the ten for one asked. On four unseen seeds (11 to 14) with the finished rule,
         * the two halves of the probe apart: with a double dropped on purpose ru 80:4, en 25:2,
         * Hebrew 2:1 (it has few words of 9 letters), ru and en together 105:6; ordinary typing
         * of the same words gains nothing (no right fix) and has 2 wrong in ru (0:2): all right
         * fixes come from the first half, so the ratio depends on how often a double is dropped.
         * In one user's logs (December) 17 of 75 words of 9 letters or more with a double letter
         * were typed with a double missing, about one in four. Valid words the dictionary lacks, 9
         * letters or more (held-out sets, alone and after four different words): none changed.
         * Left as it is: a word with two doubles, one dropped, gains nothing.
         */
        val doubleSlipMinLength: Int = 9,
        /**
         * How much dearer than a form the dictionary lacks ([missingForms], #284) a dictionary word
         * may read the typed keys, and still keep that form from being put in (#762): the form stays
         * first on the strip, one tap away. "ккраигски" gives the form "украинскии" (cost 3.00), no
         * word at all, against the real "украинский" (3.40); a form made up from another word's
         * ending is often one nobody can guess, and a dictionary word nearly as close is the safer
         * fix. Where no such word reads the keys, the form goes in as before: "подкибыват" still
         * becomes "подкидыват" (1.47) against "подкидывать" (2.87), a gap of 1.40, over the band; the
         * forms in -ват are stopped at their source (#773), not here. A negative infinity turns the
         * rule off. Only the forms [missingForms] makes; a word the dictionary has is never held back.
         * A word that is only the form's other spelling (ё for е: "шелковое" beside "шёлковое") is no
         * near word ([spellingKey]). Never held back: a form the user taught as a fix, and any form in
         * a language with attached prefixes (Hebrew). The held form leads the strip.
         *
         * Measured where the pick without the rule is a word in no dictionary (CorrectorEvalTest
         * sentences and held-out rare words, typed with touch scatter 0.28/0.35/0.42; right = the meant
         * word), on seeds 11+12 and 13+14, none used to choose the value (right:wrong, without the
         * rule, then with it): ru 893:121 and 837:110, then 762:51 and 704:44; en 269:41 and 250:47,
         * then 179:24 and 171:20. In ru sentence words alone 98:36 and 91:21, then 82:10 and 77:5.
         * The words with ё alone (ru): 57:12 and 48:8, then 45:11 and 39:4. 1.0 and 1.5 were measured
         * before ё was exempt: 1.0 held back too little, 1.5 lost 37% to 49% of the right forms.
         */
        val formNearWordBand: Double = 1.25,
        /**
         * Whether a form of [missingForms] that is one of the [COMMON_WORDS] with one spelling slip of the
         * language ([spellingSlips], #829) is kept from going in: "несколька" is "несколько" written as
         * heard, not a form the dictionary lacks. It stays among the readings, and where it would go in,
         * the reading next to it goes in if it is that word, otherwise what was typed stays; on the strip
         * that word comes before it. A real form's slip twins are mostly rare ("перемешана",
         * "перемешано"), so it still goes in. False: such forms go in as any other (measurements).
         */
        val formSpellingSlipCheck: Boolean = true,
        /**
         * Score lead over the next different candidate and over keeping the typed word that a
         * correction of a Latin word needs when the word before is written in another script ("про
         * gpt": Cyrillic, then Latin). A Latin word inside Russian or Hebrew text is usually a name
         * or a term the dictionary may lack, not a typo (#195), so only a clear correction replaces
         * it; the rest are offered. The other way round ("gpt вышел") the word is an ordinary word
         * of the text and is corrected as usual. In the evals (CorrectorEvalTest, after a word in
         * another script) 3 halves the rare words changed (en 14.1% -> 6.0%) and cuts wrong
         * corrections to 0.6%, while 52% of English typos are still fixed (75% with no switch);
         * 2 keeps 61% but changes 7.8%, 5 only 34%.
         */
        val otherScriptLead: Double = 3.0,
        /**
         * The lead that is enough in place of [otherScriptLead] for a clear slip ([isClearSlip], #1167): "про
         * setvice" is "service". On the tuning messages, 3 seeds, the English slips mended went from 379 to 447
         * of 696, with no right word more changed and the same 45 of 607 terms the dictionary lacks. 2.0 mended
         * 438; 1.0 mended 460 and changed one term more, and so did a letter lost or doubled, for one slip more.
         */
        val clearSlipLead: Double = 1.5,
        /**
         * Most a letter typed in place of another costs, however far apart their keys are (#321).
         * A slip of the finger costs more the further it reaches, but a slip of the mind (a vowel
         * for a vowel: "токун" for "токен", у and е two keys apart) knows no distance. Without a cap
         * a far key cost up to 4.0, more than an extra letter and a missed one together (3.6), and
         * pushed a real word one letter away below rare words and completions, out of the strip.
         */
        val farSubCost: Double = 2.5,
        /**
         * Score lead over the next different candidate and over keeping the typed word that a
         * correction needs when [farSubCost] is what brings it that close: by key distance alone it
         * would cost more. Otherwise it is only offered, and the auto-correction is judged at the
         * costs by distance (#321). "сеьодня" -> "сегодня" leads by 25; "спосибо" -> "спасибо" (5.8)
         * is offered first. In the evals (#321) 7.5 changes no more rare words than before and puts
         * in 2.1 (en) and 3.2 (ru) more of 100 one-far-key typos; 5 put in 8.0 and 12.2 more, but
         * changed 3 and 6 more of 2000 rare words.
         */
        val farSubLead: Double = 7.5,
        /**
         * Score lead over every other reading and over keeping the typed word that a word one
         * spelling slip from an unknown typed word ([SpellingSlips], [spellingSlipPick], #497) needs
         * to replace it at the slip's cost; with less it is only offered. In a sweep (#497: 1500
         * common words with one slip of assets/spelling each, 2000 held-out rare words, slips
         * costing 0.8 to 1.2) every lead from 0.5 to 1.5 changed 1 to 3 more rare words of 2000 than
         * the keys alone and left the typos of the keys as they were; each 0.5 more fixed about 4
         * points fewer slips. "Дезайнер" at a sentence start leads by 0.83 at the slip's cost (1.0).
         */
        val spellingSlipLead: Double = 0.8,
        /**
         * Typed letters from which a word past [COMMON_WORDS] may be the word of a spelling slip too (#803):
         * "арестократия" is "аристократия". null: the language's ([LanguageRules.rareSpellingSlipLength]),
         * [Int.MAX_VALUE]: never.
         */
        val spellingSlipRareLength: Int? = null,
        /** The lead such a rarer word needs over every other reading and the typed word ([spellingSlipRareLength]). */
        val spellingSlipRareLead: Double = 3.0,
        /**
         * Last letters where a slip never makes such a rarer word ([spellingSlipRareLength]): there the
         * typed word is often another form the dictionary lacks ("встретившейся", not "встретившийся").
         */
        val spellingSlipRareEnding: Int = 4,
        /** Cost of an intended letter that was never registered. */
        val missCost: Double = 1.4,
        /** Cost of an extra letter with no neighbouring key to explain it. */
        val extraCost: Double = 2.2,
        /**
         * How much more likely (in context) a correction must be than the typed word when the typed
         * word is itself in the dictionary ("приет" after "всем" -> "привет"). At 5.5 (5 before #108)
         * "fur" after "for" stays (four led by 5.25); in the typing simulator (#108) 6 and 7 cost
         * fast typists another 0.5 to 1.5 points of fixed typos for no fewer broken words.
         */
        val realWordMargin: Double = 5.5,
        /**
         * The same for a typed word that is known only as an attached prefix and a listed word ([prefixedPick], #1187):
         * how much more likely the listed word one neighbour key away must be ("החה" -> "היה"). In simulated typing
         * (tuning half, 30,412 Hebrew words) 3, 4 and 5 leave 274, 252 and 253 fewer words wrong, 5 without
         * [prefixedWordMaxCost]; 3 changed a right word of the sentences ("ולשקוד"), 4 none.
         */
        val prefixedWordMargin: Double = 4.0,
        /**
         * The most that slip may cost by the touch alone ([touchedNear]), so never without touches. For a key beside it, 0.8 is
         * a touch a fifth of a key width or more off the middle towards it, well short of the edge (a half). Rare right words
         * behind a prefix, typed by the simulated typist with no slip: 3 of 2,022 changed. 0.65 (about a third of a key) changed
         * the same 3 and left about 15% more of the slips unmended (at a lead of 3). Any neighbour key (1.6) changed 11 of
         * 1,147 at that lead.
         */
        val prefixedWordMaxCost: Double = 0.8,
        /**
         * Score lead over [realWordMargin] that a correction of a dictionary word needs as well when
         * it is more than one edit away ([isOneEdit]): a word two letters off is far more often meant
         * than mistyped, so context alone must not swap it ("логи" -> "они" after "а", #108).
         */
        val realWordFarLead: Double = 3.0,
        /**
         * Score lead over a word the dictionary has only as a name, typed in lower case inside a
         * sentence, that the word one neighbouring key away needs to replace it ([nameSlip], #464), in
         * place of [realWordMargin]. With the names lists (#464), every word of the eval sentences typed
         * in lower case after another, at 0: no word typed right changes, two typos more are fixed ("to
         * jim" -> "him", "на лем" -> "лес"), and the simulator fixes 5 and 12 more German typos ("ost"
         * for "ist"). 0.7 and 1.0 leave "зоя" after "ну" as typed without the phone's touch (it leads
         * by 0.16), and fix one English typo fewer ("fred" for "free" after "about"); 3 fixes one.
         */
        val nameSlipLead: Double = 0.0,
        /**
         * Score lead over the next different candidate and over keeping the typed word that a
         * correction of a likely name (a capitalised word inside a sentence) needs, on top of being
         * one edit away ([isOneEdit]), before it replaces the word on its own (#108). In the typing
         * simulator (normal typist) 3 fixed 0.6 (en) and 0.5 (ru) points fewer typos than 1, and no
         * name was broken at 0, 1 or 3: two edits ("Осакой" -> "Собакой") never replace a name.
         */
        val nameLead: Double = 1.0,
        /** Letters an unknown word in capitals needs to be corrected in a text written in capitals (#1262): a shorter one may be an abbreviation. */
        val minLettersInCapitals: Int = 5,
        /** How much of the context's unseen-word weight applies to the out-of-dictionary reading (0..1). */
        val unseenContextWeight: Double = 0.6,
        /** Cost of a hyphen that was left out ("ктотл" -> "кто-то"): cheaper than any other letter. */
        val hyphenMissCost: Double = 0.5,
        /** Cost of a space typed in place of a hyphen ("кто то" -> "кто-то"). */
        val hyphenSpaceCost: Double = 0.3,
        /**
         * Cost of a letter left out of an ending the language lists for it ([Misspellings.endingFixOf]:
         * Russian "нарежте" for "нарежьте", #773): none, as the form is what
         * was meant, not a press that never registered (1.4, where "нарежет", two letters swapped, tied
         * with it). The words with such an ending are dictionary words ("почте") or listed as no slip,
         * so the form with "ь" leads unless a word a slip away is far more common ("слыште": "слышите").
         * Of 684 typed imperatives (and contexts) 0 puts the form in for 568 and first on the strip for
         * 588, against 542 and 548 at 0.3 and 90 and 144 at 1.4. Only for endings that are put in
         * ([Misspellings.Ending.putIn]): Russian "-ват" is not.
         */
        val softSignCost: Double = 0.0,
        /**
         * How much more often (log) the dictionary must have a hyphenated word than the same letters
         * typed as a dictionary word of their own before the hyphenated word replaces it: 30 times.
         * "чтото" (89) becomes "что-то" (162833) and "дайка" (93) "дай-ка" (2951), but "wifi" (318)
         * stays next to "wi-fi" (1419), which is only offered first.
         */
        val hyphenRealWordMargin: Double = ln(30.0),
        /**
         * Most a word may cost to count as one slip away from what was typed ([isOneSlip]): a
         * neighbouring key, a diagonal one included (1.5), or a press that never registered (1.4).
         */
        val oneSlipCost: Double = 1.6,
        /**
         * Score lead a dictionary word one slip away from an unknown typed word needs over every other
         * word one slip away before it may take the cap on the unknown-word reading ([oneSlipWord],
         * #197). At 2 the corrector eval fixes 6.5 (en), 3.2 (ru) and 3.0 (he) more typos in 100 and
         * changes 3.8, 1.4 and 3.3 more correct rare words in 100; with no lead, 1.5 to 3 times as many
         * wrong words and rare words changed.
         */
        val oneSlipLead: Double = 2.0,
        /**
         * Score lead another candidate needs over the correction, both read in the context of the word
         * before with their endings ([formAskedFor], #322), to keep the typed word. Below 2.5 the
         * context eval loses typos it fixed: at 2, "ninety fouyr" kept for "for" ("four"), two in
         * Hebrew; at 1.5, ten in en, ru and he. At 2.5 it loses none, and "זאת לפעםם" is no longer
         * put in as the wrong "לפעמים". "потемтит" after "Надо" turns round by more than 3.
         */
        val formLead: Double = 2.5,
        /**
         * How many times (log) more common a dictionary word one key away must be than a typed rare
         * dictionary word before it may replace it ([commonNeighbour], #244): 50 times.
         */
        val commonNeighbourRatio: Double = ln(50.0),
        /**
         * How many times (log) more likely after the word before that word must also be ([commonNeighbour]):
         * 5 times. "ага" is 7.6 times as likely as "ана" at the start of a message; the context model
         * mixes in how common a word is, so "are" after "i" comes out 1.5 times as likely as "ate".
         */
        val commonNeighbourContextRatio: Double = ln(5.0),
        /**
         * Score lead such a word needs over the typed word's own score in the sentence ([commonPick], #918): its slip is counted,
         * which [commonNeighbourContextRatio] does not do, and how often the user types it is not ([commonPick] asks for that
         * already). "др" after "и" is 30 times rarer than "до" there, but with the slip they are close. With the fitted typist, the
         * user's words learned from the other half of the tuning sentences (14 to 18 passes), a lead under 1 was a right word
         * changed 90 times and a slip put right 8 times; from 1 to 1.5 it was 21 and 11, from 1.5 to 2 13 and 15. With the user's
         * words counted, "др" went to "до" for who types "до" often, and nothing was gained in English.
         */
        val commonNeighbourLead: Double = 1.0,
        /**
         * Below this frequency (log share of all words), a typed dictionary word of three letters or
         * more ([MIN_VERY_RARE_LETTERS]) gives way to its [commonNeighbour] without the user's own
         * words to back it ([commonPick], #512), where there is a word before to read it after: a
         * dictionary word, or the start of a sentence or message. A word this rare, one neighbouring
         * key from a word 50 times as common, is more often a slip than meant. "кхал" (0.21 in a
         * million) after "Сейчас" is "ехал", and at the start of a message too. Never with personal
         * suggestions off ([usePersonal]), as #244.
         * Swept (#512) over every word of the context eval's sentences: of the dictionary words rarer
         * than 2 in a million typed right, 0.25 in a million changed none more in English (of 475) and
         * Russian (of 1159) and 2 more of 977 in Hebrew; of every neighbouring-key slip of those
         * words that makes such a rare word, it fixed 394 (en), 187 (ru) and 426 (he) more for 34, 39
         * and 154 more wrong ones. 0.5 changed one more Russian word ("о сём") and 7 more Hebrew ones;
         * 1 and 2 in a million 9 and 14 more Hebrew ones than 0.25, and 2 one English one ("a yelp").
         * Words of two letters as well put in 397 (en), 50 (ru) and 161 (he) more wrong words for 18,
         * 12 and 18 more fixed: two letters are one slip from many words ("мы ое" is not "мы он").
         * At sentence starts it fixed 20 (en), 11 (ru) and 50 (he) of those slips for 1, 5 and 10
         * wrong words, and changed no right word there.
         */
        val veryRareLogProb: Double = ln(0.25e-6),
        /**
         * How many times (log) more likely after the word before the neighbour of such a word must be
         * ([veryRareLogProb], #512). Where the word pair data has neither word after the word before,
         * the context ratio is the ratio of how common the two words are, already 50 times
         * ([commonNeighbourRatio]), and the check passes. It only keeps a very rare word that the pair
         * data has after the word before often enough to bring the common word within 20 times:
         * "я пожарил" (not "подарил", 6 times as likely there), "to retch" (not "fetch"). So in
         * effect the rule asks for a word before that the context model knows, a dictionary word or
         * a sentence start, and for the rare word not to be at home after it.
         * Stronger rules lose the issue's own "Сейчас кхал": "сейчас ехал" is not in the pair data,
         * so "ехал" is only as much likelier there as it is more common (65 times). In the sweep (at
         * 0.25 in a million), asking for the pair of the word before and the common word fixed 190
         * (en), 52 (ru) and 90 (he) slips for 16, 7 and 17 wrong words, against 394, 187 and 426 for
         * 34, 39 and 154; 100 times as likely fixed 373, 171 and 389 for 29, 32 and 127. 5 times
         * changed one more right Hebrew word than 20, at a sentence start ("השמר" for "השיר").
         */
        val veryRareContextRatio: Double = ln(20.0),
        /**
         * Below this frequency, a pick of the typed dictionary word's [commonNeighbour] is not held
         * back for a fix the user made by hand (#498, #512), unless the user has written the typed
         * word: the user changed this very word to that word before, and a word this rare one
         * neighbouring key from one 50 times as common is a slip, not a word reworded. The fix also
         * makes that slip a little cheaper (a learned confusion, [PersonalModel.learnFix]), so the
         * pick may be one the corrector makes only with that help. "ге" (0.94 in a million) after a
         * fix to "не". 2 in a million, about twice that: "тв" (16) and "ана" (5.5) stay held back.
         * No evals have the user's fixes; only a pair the user has fixed by hand is affected.
         */
        val heldRareLogProb: Double = ln(2e-6),
        /**
         * How many times (log) more likely after the word before than anywhere a word one letter
         * longer than a typed dictionary word must be to read the typed word as it with its last
         * letter lost, where the typed word's ending fits there ([notCompleted], #523): 10 times.
         * "пари" is 8000 times as likely after "заключил" ("заключил пар" is "заключил пари"),
         * "свой" only 7 times after "на" ("на сво" stays).
         */
        val completionContextRatio: Double = ln(10.0),
        /**
         * Fewest dictionary words a word must start ([prefixWords]) to count as a prefix word: a
         * glued word read as such a word and a word never seen after it is not split on its own
         * ([splitPick], #369). At 20, of made-up prefixed verbs ("над" + a Russian past tense,
         * "over" + an English one) that were split before, 725 of 727 (ru) and 475 of 580 (en) stay
         * whole; of the word pairs of the eval sentences glued together, 0.9 (ru), 1.1 (en) and
         * 1.3% (he) no longer split. At 40 about a sixth fewer stay whole for a third fewer pairs.
         */
        val prefixWords: Int = 20,
        /** Below one occurrence per million tokens, check a split half against the letter model (#397). */
        val minSplitLogProb: Double = ln(1e-6),
        /**
         * Score lead over keeping an unknown typed word that a split whose shorter word has exactly
         * two letters ([MIN_SHORT_HALF], [MAX_SHORT_HALF]) needs, on top of [unknownWordLead], when the word
         * pair data does not have the two words together ([splitPick], #384). A long word the dictionary lacks
         * often ends in letters that make a short word of their own (a case ending), so that split
         * is more often a whole word than a missed space. A recorded pair ("of the", "не знал") needs
         * no more than before. The user's boldness does not lower it.
         * 0.5: the largest lead that puts back as many glued pairs as before in every language
         * (corrector eval, #384), and 0.2 (en) and 0.05 (ru) points fewer rare words are changed.
         * 1.0 changes 0.25 and 0.2 points fewer but leaves 2 (en) and 1 (he) glued pairs whole that
         * were put back; 3.0 changes 0.65 (en), 0.45 (ru) and 0.25 (he) fewer and leaves 5 (en)
         * and 2 (he) whole; never splitting such a pair without pair evidence leaves 10 (en, ru)
         * and 15 (he) of 1000 (500 typed right, 500 with a slip) whole. (Swept with words of one
         * letter under the same rule; at 0.5 that changed no figure but one Russian pair, kept now.)
         */
        val shortSplitLead: Double = 0.5,
        /**
         * Score lead over keeping an unknown typed word that a split needs when the word pair data
         * does not have its two words together and neither is a word of one letter ([splitPick],
         * #551). Such a split is scored on the pair data's guess for an unseen pair, and a rare
         * compound the dictionary lacks often reads as two common words: "activewear" led keeping
         * the word by 0.05 as "active wear". A recorded pair ("of the") needs no more than before,
         * nor does a word of one letter, too often a word of its own ("в доме"); the user's
         * boldness does not lower it. 0.2: the largest lead (in steps of 0.05) that puts back as
         * many glued pairs as before in every language (corrector eval with word pairs, #551);
         * 0.25 leaves one English pair of 500 whole (it led by 0.24).
         */
        val unpairedSplitLead: Double = 0.2,
        /**
         * Below this frequency (log share of all words), a dictionary word read before a word of two
         * letters ([MIN_SHORT_HALF], [MAX_SHORT_HALF]) needs evidence for the pair before the split is
         * made ([shortTail], #503): the word pair data has the two together, or the user has made
         * that split by hand. Without it the split is only offered. A long word the dictionary lacks
         * that ends in letters making a very common short word ("из", "is") reads as a rare word and
         * that short word, and the common word's frequency lifts the split far above any lead
         * ([shortSplitLead]): "долбоеб из" led keeping the word by 4.6. One in a million, as for a
         * rare split half ([minSplitLogProb]); "долбоеб" is 0.54 in a million. In the corrector eval
         * (#503) this leaves 1 English glued pair of 500 whole ("decreases in") and splits 1 fewer
         * rare word in English and in Russian; 3 in a million leaves 2 (en), 1 (ru) and 3 (he) whole,
         * and below 0.3 in a million moves nothing but the English rare word.
         */
        val shortTailLogProb: Double = ln(1e-6),
        /**
         * Score lead the two words of a dictionary word need over the word, both read with the
         * words on either side, before the word is split once the next word is finished
         * ([splitBack], #190). A wrong split of a word typed right is far worse than one left. In
         * the context eval (#190) no dictionary word of the sentences typed right leads by more than
         * 1.3 ("кто вовремя не" as "во время"; en 1.1, he 0.2), so from 2 up none is split; words
         * often meant as one lead by up to 5.8 ("раз зато что" as "за то"), so 6 keeps them. At 6,
         * 94 (en), 64 (ru) and 62% (he) of two words of the sentences typed glued, where the
         * dictionary has the glued letters as a word ("какты", "inthe"), are split back; at 4,
         * 96, 75 and 67%, at 8, 89, 50 and 60%.
         */
        val splitBackMargin: Double = 6.0,
        /**
         * The same for a word no list has ("מיזה" for "מי זה", #414), over the score it was kept with. In half of the eval
         * sentences no right word and no word with a slip is split from 8 up; at 6 "tablecloth" and "книгас" are.
         */
        val unknownSplitBackMargin: Double = 8.0,
        /**
         * Only a listed word rarer than this (log share of all words) typed with no capital of the user's may be two
         * words with the space missed ([missedSpace], #1200): "яне" is 0.01 in a million, "сним" 0.37, "мыс" 1.2, "атак" 2.7.
         */
        val missedSpaceLogProb: Double = ln(0.4e-6),
        /**
         * What a listed word counts for at least there (log share): the forms from the names list and the other added
         * forms stand in the list with a made-up count of 1 to 20, which says nothing of how rare they are.
         */
        val missedSpaceFloor: Double = ln(0.13e-6),
        /**
         * How many times (log) as large a share of all word pairs the two words must have as the word has of all words, to
         * go in. "я не" has 26,000 times the share of "яне"; below the bar stay the Hebrew name "ליאת" (3,000, "לי את"),
         * "сним" (2,000), "ане" (1,200) and "выдумаете" (770), which are offered ([missedSpaceOfferRatio]), and "томна" (380), which is not.
         */
        val missedSpaceRatio: Double = ln(5000.0),
        /** The same for the two words to be offered in the strip only. */
        val missedSpaceOfferRatio: Double = ln(400.0),
        /**
         * Lead a reading of the word before the newest one needs over that word, both read with the
         * words on either side, to replace it once the newest word is finished ([recheckBack], #495).
         * In the message eval (MessageRecheckEvalTest, held-out half) 12 fixes en 24, ru 16, he 29
         * typos for 1, 2 and 1 words typed right; at 8 it fixes 54, 29, 81 for 2, 9, 10 (#495).
         */
        val recheckMargin: Double = 12.0,
        /** The lead from which the reading is offered on the strip instead ([recheckBack], #495). */
        val recheckOfferMargin: Double = 8.0,
        /** Corrections and completions of the word read again besides the typed word ([recheckBack]). */
        val recheckCandidates: Int = 6,
        /** A reading the corrector scored this much below the word put in is not read again ([recheckBack]). */
        val recheckMaxDeficit: Double = 12.0,
    )

    enum class Kind { TYPED, CORRECTION, COMPLETION, SPLIT, MERGE }

    /** [offeredOnly]: a short form that has a place on the strip and no score of its own ([withShortForm]). */
    data class Suggestion(val text: String, val score: Double, val cost: Double, val kind: Kind, val offeredOnly: Boolean = false)

    /** Why the typed word is kept ([Result.autoCorrection] is null); [tag] names it in the debug log. */
    enum class Kept(val tag: String) {
        /** No candidate could replace it. */
        NO_CANDIDATE("none"),
        /** The best correction is too far from what was typed: it costs too much. */
        COST("cost"),
        /**
         * The best correction would go in by every other rule, but it needs more slips than its lead
         * covers ([Config.farSlipLead], #543): it is only offered.
         */
        FAR_SLIPS("farSlips"),
        /** A Latin word after another script, and the correction's lead is not clear ([Config.otherScriptLead]). */
        OTHER_SCRIPT("otherScript"),
        /**
         * Keeping the typed word (an unknown word, or the dictionary word itself) scores higher, or
         * an unknown word's best candidate does not lead it by [Config.unknownWordLead] (#384).
         */
        TYPED("typed"),
        /** A word of one or two letters, and the correction is more than a near key. */
        SHORT("short"),
        /** Another, different word scores within [Config.autoMargin] of the best one. */
        MARGIN("margin"),
        /** A dictionary word with no context to judge it, or one the user kept. */
        KNOWN("known"),
        /** A word drawn out on purpose by repeating its last letter ("nooo", "Даняяя", [stretchedBase], #346). */
        STRETCHED("stretched"),
        /** A known abbreviation typed as it is written ("ИИ", "CSS"), not a typo of a word next to it. */
        ABBREVIATION("abbreviation"),
        /** An acronym (all capitals), or a likely name that is no obvious typo ([Corrector.keepName], #108). */
        NAME("name"),
        /** An unknown word read as a prefix word and a word that never follows it ([splitPick], #369). */
        PREFIXED("prefixed"),
        /** A very rare half of a split with no evidence for the pair ([splitPick], #397). */
        RARE_SPLIT("rareSplit"),
        /** A split with a word of two letters, no pair evidence and no clear lead ([splitPick], #384). */
        SHORT_SPLIT("shortSplit"),
        /** A rare word and a word of two letters after it, with no evidence for the pair ([splitPick], #503). */
        SHORT_TAIL("shortTail"),
        /** A split whose two words the word pair data never has together, with no clear lead ([splitPick], #551). */
        UNPAIRED_SPLIT("unpairedSplit"),
        /** The correction is a word the user never wants suggested ([blocked], #45), or a rude one ([rude], #907). */
        BLOCKED("blocked"),
        /** The word before asks for another candidate's form, not the correction's ([formAskedFor], #322). */
        FORM("form"),
        /**
         * The best reading is one that is only offered: the right form of a hyphen written for a
         * space, more than one slip away ("всё же" for "вмежн", #621). This holds for a fix the user
         * has taught too: picking "всё же" for the same typo again and again keeps it only offered.
         * A form no dictionary has ([missingForms]) with a dictionary word nearly as close is only
         * offered too (#762, [Config.formNearWordBand]), and so is one that is a common word with a
         * spelling slip ("несколька", #829, [Config.formSpellingSlipCheck]).
         */
        OFFERED("offered"),
        /** It is a right word in another language with the same letters ([SharedLetters], #980). */
        OTHER_LANGUAGE("otherLanguage"),
    }

    data class Result(
        val typed: String,
        /** Best first; the typed word itself is not included. */
        val suggestions: List<Suggestion>,
        /** What the space key should commit instead of [typed]; null = keep what was typed. */
        val autoCorrection: String?,
        val typedIsKnown: Boolean,
        /** Score of reading the input as a real word missing from the dictionary (debug info). */
        val typedScore: Double,
        /** Why [autoCorrection] is null (debug info); null when there is a correction. */
        val kept: Kept? = null,
        /** [autoCorrection] is written as a proper noun ([ProperNouns], #370): the debug log's `capitalized`. */
        val capitalized: Boolean = false,
        /**
         * [capitalized] by the context rule (#643): a person's name that is also an ordinary word, after
         * a cue ("пришла Роза"). The debug log's `nameCue`, a flag without the word.
         */
        val nameCue: Boolean = false,
        /** [autoCorrection] as a candidate, with its score, where [suggestions] has no room for it (debug info, #924). */
        val unlisted: Suggestion? = null,
        /** The capitals of the language that answered, not always that of the page (#1100). */
        val casing: Casing = Casing.PLAIN,
    ) {
        /** [suggestions] and, last, the word that goes in when it is not one of them: the debug log's `candidates` (#924). */
        fun candidates(): List<Suggestion> {
            val word = autoCorrection
            if (word == null || unlisted == null || suggestions.any { it.text.equals(word, ignoreCase = true) }) return suggestions
            return suggestions + unlisted.copy(text = word)
        }
    }

    /** What [pickAutoCorrection] chose: a correction, or why there is none. */
    private data class Pick(val text: String?, val kept: Kept? = null, val offer: String? = null)

    // Written on the main thread, read by the suggestion worker.
    private val userWords: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Only a word learned passively through repeated use can turn out to be a habitual typo. */
    private val typedOften: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /**
     * Words learned before the keyboard saved where a word came from ([WordSource.UNKNOWN]): perhaps
     * by use as well, so a known misspelling among them is put right (#753).
     */
    private val learnedEarlier: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Dictionary words the user kept as typed: never replaced by a real-word correction again. */
    private val keptWords: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Told about every word newly added with [addUserWord] and where it came from, to save the user's
     * dictionary. [inUse]: the word is being put in now, and the personal model has not counted this use yet.
     */
    @Volatile var onWordLearned: (word: String, source: WordSource, inUse: Boolean) -> Unit = { _, _, _ -> }

    /** Told about every word of the user's own they ask for by hand once more ([askedAgain]), to save when (#750). */
    @Volatile var onWordAsked: (word: String) -> Unit = {}

    /** Told about every use of a learned word (see [noteUsed]), to count its uses. */
    @Volatile var onWordUsed: (String) -> Unit = {}

    /** False for a word the user removed: [addUserWord] does not learn it back. */
    @Volatile var mayLearn: (String) -> Boolean = { true }

    /** False for a word the user marked to keep: [removeUserWord] leaves it. */
    @Volatile var mayForget: (String) -> Boolean = { true }

    /** Grows with every change below that can change a result of [correct]. */
    private val changes = AtomicLong()

    /**
     * What was learned about this user (their words, typos, touches); null = defaults only. It learns
     * none of [blocked], and learns and uses letters as confused only on neighbouring keys of this
     * keyboard ([areNeighbourKeys], #475).
     */
    @Volatile var personal: PersonalModel? = null
        set(value) {
            field = value
            value?.blocked = blocked
            value?.useKeys(keys.isNeighbourKey)
            changes.incrementAndGet()
        }

    /** False: [personal] keeps learning but is not used for suggestions or corrections. */
    @Volatile var usePersonal: Boolean = true
        set(value) { field = value; changes.incrementAndGet() }

    /** The user's autocorrect setting, added to the learned boldness: negative = gentler, positive = bolder. */
    @Volatile var strength: Double = 0.0
        set(value) { field = value; changes.incrementAndGet() }

    /** The user's "Capitalize names" setting (#370): false leaves every word in the case typed. */
    @Volatile var capitalizeNames: Boolean = true
        set(value) { field = value; changes.incrementAndGet() }

    /**
     * The user's Never suggest words (#45): never offered, never put in by a correction, a completion
     * or a merge, never learned ([addUserWord]). A word typed exactly is judged as without the list,
     * so a dictionary word or a learned word stays as typed. Empty: every result is as without it.
     */
    @Volatile var blocked: BlockedWords = BlockedWords.EMPTY
        set(value) { field = value; personal?.blocked = value; changes.incrementAndGet() }

    /**
     * The language's rude words (#907): not offered and not put in, like [blocked], unless [offerRude] is on
     * or the user has taught the keyboard the word ([isTaught]). They are learned as any word is, and one
     * typed exactly stays as typed.
     */
    @Volatile var rude: RudeWords = RudeWords.EMPTY
        set(value) { field = value; changes.incrementAndGet() }

    /** The user's "Suggest rude words" setting (#907), for adults: true offers [rude] like other words. */
    @Volatile var offerRude: Boolean = false
        set(value) { field = value; changes.incrementAndGet() }

    /** Whether any word may be left out of what is offered: [withheld] is asked only then. */
    private val withholds: Boolean get() = !blocked.isEmpty || (!offerRude && !rude.isEmpty)

    /**
     * Whether [text] is not to be offered or put in: it has a Never suggest word ([blocked], #45) or a rude
     * word the user did not teach the keyboard ([rude], #907). The word [typed] itself written another way
     * (a capital, "ё" for "е") is the user's own, not an offer of a rude word.
     */
    internal fun withheld(text: String, typed: String? = null): Boolean {
        if (blocked.hits(text, casing)) return true
        if (offerRude || rude.isEmpty) return false
        val asKey = casing.forPlain(text) // the list compares by the plain rules
        val found = rude.rudeIn(asKey)
        if (found.isEmpty() || (typed != null && BlockedWords.key(asKey) == BlockedWords.key(casing.forPlain(typed)))) return false
        return !isTaught(text.lower()) && found.any { !isTaught(it) }
    }

    /** Whether [word] (lower case) is one of the user's own: learned, kept, or typed often enough. */
    private fun isTaught(word: String): Boolean =
        userWords.holds(word) || keptWords.holds(word) || (habits?.wordCount(word) ?: 0.0) >= RUDE_TAUGHT_COUNT

    /**
     * [result] with its proper nouns written as names, unless the user turned that off (#370); after
     * [cue], the word before, a person's name that is also a word may be one ([ProperNouns], #643).
     */
    private fun named(result: Result, cue: String?, previous: String?): Result {
        if (!capitalizeNames) return result
        val listed = properNouns.apply(result, config.maxResults, cue) { w -> keptWords.holds(w) || userWords.holds(w) }
        // The names the user writes with a capital (#679) are offered second, in the middle of a sentence only.
        return learnedCapitals?.takeIf { usePersonal }?.apply(listed, previous, { isOrdinaryWord(it) || !mayLearn(it) }, ::isCapitalOnly) ?: listed
    }

    /** The name [word] is after [previous] ([ProperNouns.nameOf]), with "Capitalize names" on; the word itself is never corrected (#947). */
    fun nameOf(word: String, previous: String?): String? =
        if (capitalizeNames) properNouns.nameOf(word, previous) { w -> keptWords.holds(w) || userWords.holds(w) } else null

    /**
     * Whether the dictionary has [word] as an ordinary word, not only as a name: "will" and "rose" are, "Anna"
     * is not. The user's own counts say nothing of it (#679).
     */
    fun isOrdinaryWord(word: String): Boolean = nameRules.isOrdinaryWord(word)

    /**
     * Whether [word] (any case) is a name the list keeps only where the user typed its capital by hand
     * ([ProperNouns.isCapitalOnly], #743): never a word learned by use, nor part of a merge then.
     */
    fun isCapitalOnly(word: String): Boolean = nameRules.isCapitalOnly(word)

    /** The rule of both, shared with the Learned words page (#811). */
    private val nameRules = NameRules(lexicon, properNouns, casing)

    /**
     * The names this user writes with a capital (#679), counted by [FinalEditLearner]; null: none, as in
     * every language that takes no part. Only the case of a word changes through it, and only while
     * [usePersonal] and [capitalizeNames] are on. A name on the Removed list ([mayLearn], #811) is offered
     * none, whatever rows an older build counted for it.
     */
    @Volatile var learnedCapitals: LearnedCapitals? = null
        set(value) { field = value; changes.incrementAndGet() }

    /** [learnedCapitals] counted new uses: what [correct] answers may be different now. */
    fun capitalsChanged() { changes.incrementAndGet() }

    /** The whole answer for [typed]: [compute]'s result, its names written as names, the user's blocked words left out. */
    private fun answer(typed: String, previous: String?, touches: List<Touch?>?, autoCapital: Boolean, cue: String?, ownCapital: Boolean, said: String?): Result {
        // A word typed with the geresh (׳) is the list's word with its apostrophe, and what is offered or put in for
        // it is written with the user's mark, never a mix of both in one text (#761).
        // Also a word with both marks ("ג'ורג׳ינכ"): folded whole before the search, so no part of it is cut at a mark.
        if (hasGeresh && '׳' in typed) {
            val read = answerFolded(Lexicon.folded(typed), previous?.let { Lexicon.folded(it) }, touches, autoCapital, cue?.let { Lexicon.folded(it) }, ownCapital, said?.let { Lexicon.folded(it) })
            // The user's marks go back where the letters are the same, position by position; a mark of the result
            // with no mark of the user's at its place is written as the user mostly wrote it (the sign when only
            // the sign was typed, the apostrophe otherwise).
            val folded = Lexicon.folded(typed)
            val other = if ('\'' in typed) '\'' else '׳'
            fun written(s: String): String {
                val out = StringBuilder(s)
                for (i in s.indices) {
                    if (s[i] != '\'') continue
                    out[i] = if (i < typed.length && folded[i] == '\'' && (typed[i] == '\'' || typed[i] == '׳')) typed[i] else other
                }
                return out.toString()
            }
            return read.copy(
                typed = typed,
                suggestions = read.suggestions.map { it.copy(text = written(it.text)) },
                autoCorrection = read.autoCorrection?.let(::written),
            )
        }
        val read = answerFolded(typed, previous, touches, autoCapital, cue, ownCapital, said)
        if (!hasGeresh) return read
        val fixes = habits?.fixesOf(typed.lower()).orEmpty().filterTo(HashSet()) { '׳' in it }
        if (userWords.isEmpty() && keptWords.isEmpty() && fixes.isEmpty()) return read
        // A word the user taught with the sign (U+05F3), or fixed a word to with it, comes back with their own mark, not
        // the list's apostrophe (#761). Searched and scored folded: the user's mark is put back only here, at the end.
        if (read.autoCorrection?.let { ownMark(it, fixes) } == read.autoCorrection && read.suggestions.none { ownMark(it.text, fixes) != it.text }) return read
        return read.copy(
            suggestions = read.suggestions.map { s -> ownMark(s.text, fixes).let { if (it == s.text) s else s.copy(text = it) } },
            autoCorrection = read.autoCorrection?.let { ownMark(it, fixes) },
        )
    }

    /** [text] with the geresh mark the user's own word has, when the user taught it with the other one. */
    private fun ownMark(text: String, fixes: Set<String>): String {
        if ('\'' !in text || text in userWords || text in keptWords) return text
        // The spelling the user wrote it with, if not this one: a taught word, a kept word, or a fix target.
        return Lexicon.variants(text).firstOrNull { it != text && (it in userWords || it in keptWords || it in fixes) } ?: text
    }

    private fun answerFolded(typed: String, previous: String?, touches: List<Touch?>?, autoCapital: Boolean, cue: String?, ownCapital: Boolean, said: String?): Result {
        val computed = compute(typed, previous, touches, autoCapital, ownCapital, said)
        // The other spelling is offered after [compute] left the blocked words out, so [withoutBlocked] looks at it too.
        val offered = nounRules?.withOffer(computed) ?: computed
        return withShortForm(withoutBlocked(named(offered, cue, previous), computed), typed, ownCapital)
    }

    /**
     * [result] with the short form [typed] spells offered second on the strip, period and all, when it is
     * one only offered ("кв. ?", #795): the correction at its period goes on, so this is where the user
     * can have the form. One that stays needs no offer: its period keeps it. Not one that is [withheld].
     */
    private fun withShortForm(result: Result, typed: String, ownCapital: Boolean): Result {
        val entry = abbreviations.shortForm(typed, ownCapital)?.takeIf { it.ambiguous } ?: return result
        val form = matchCase(typed, entry.form)
        if (withheld(form, typed) || result.suggestions.any { it.text == form }) return result
        val offered = Suggestion(form, 0.0, 0.0, Kind.CORRECTION, offeredOnly = true)
        // Nothing is cut off the end: the re-check reads the last candidate too ("לפ שנים", #809 review).
        val suggestions = result.suggestions.take(OFFERED_AT) + offered + result.suggestions.drop(OFFERED_AT)
        return result.copy(suggestions = suggestions)
    }

    /**
     * [result] without the user's Never suggest words (#45) and the rude ones (#907, [withheld]): a suggestion with one of them is dropped,
     * and a correction to one is not made (the typed word is kept, [Kept.BLOCKED]). [computed] already
     * left them out of its suggestions: only those [named] wrote anew (the typed word as a name) are looked at.
     */
    private fun withoutBlocked(result: Result, computed: Result): Result {
        if (!withholds) return result
        val checked = if (result.suggestions === computed.suggestions) null
        else computed.suggestions.mapTo(HashSet()) { it.text.lower() }
        val suggestions = if (checked == null) result.suggestions
        else result.suggestions.filterNot { it.text.lower() !in checked && withheld(it.text, result.typed) }
        val auto = result.autoCorrection?.takeUnless { withheld(it, result.typed) }
        if (auto == result.autoCorrection && suggestions.size == result.suggestions.size) return result
        return result.copy(
            suggestions = suggestions,
            autoCorrection = auto,
            kept = if (auto == null) result.kept ?: Kept.BLOCKED else result.kept,
            capitalized = result.capitalized && auto != null,
            nameCue = result.nameCue && auto != null,
        )
    }

    /** The model that shapes suggestions now, if any. */
    private val habits: PersonalModel? get() = personal?.takeIf { usePersonal }

    /** The phrases the user typed often (#140), offered before the shipped ones; none while [usePersonal] is off. */
    fun learnedPhrases(): Phrases = habits?.learnedPhrases() ?: Phrases.EMPTY

    /**
     * Every exception to a correction veto goes through this check, including saved v1 fixes.
     * Dictionary membership belongs to this language's current lexicon, never to the saved count.
     * A word added merely by frequency may be a typo too, unless the user marked it to keep.
     */
    internal fun trustedFix(typed: String, target: String): Boolean {
        val model = habits ?: return false
        if (!model.confirmedFix(typed, target) || blocked.contains(typed, casing) || blocked.hits(target, casing)) return false
        return !inDictionary(typed) && (!isKnown(typed) || (typedOften.holds(typed) && mayForget(typed)))
    }

    /**
     * Built with the corrector (on the loader thread in the app), so no typed word waits for it. A
     * stray letter's reading beats a hyphen put back where its word is more common by more than an
     * extra letter costs over a hyphen left out ([Hyphens.isStrayLetter], #586).
     */
    private val hyphens = Hyphens(lexicon, hyphenParticles, config.alpha * (config.extraCost - config.hyphenMissCost))

    /** How the dictionary's words change their endings, for the forms it lacks (#284). */
    private val inflections = Inflections(lexicon, finalForms)

    /** Pairs of letters that are practically the same key ([LanguageRules.sameKeyLetters]). */
    private val sameKey: Map<Char, Char> = equivalentLetters + finalForms

    /** Whether this language writes a geresh inside words, as an apostrophe in its list ([wordMarks], #761). */
    private val hasGeresh: Boolean = '׳' in wordMarks

    /**
     * The one rule for the user's own words (#761): they are stored as the user wrote them, with the
     * geresh sign or with the apostrophe, and every look-up asks for both spellings. Stores written
     * before hold either, or a mix of both in a word with more than one mark ([Lexicon.variants]).
     */
    private fun Set<String>.holds(word: String): Boolean =
        word in this || (hasGeresh && Lexicon.variants(word).any { it in this })

    /** Removes [word] in every spelling; true when any was there. */
    private fun MutableSet<String>.dropBoth(word: String): Boolean {
        if (!hasGeresh) return remove(word)
        var any = false
        for (v in Lexicon.variants(word)) if (remove(v)) any = true
        return any
    }

    /** The known misspellings of each right form ([misspellings], #404), for [farSlipsLead]. */
    private val misspellingsOf: Map<String, List<String>> =
        misspellings.words.groupBy { misspellings.fixOf(it)!!.lower() }

    /** The same text for spellings of one word that differ only in [equivalentLetters] ("всё", "все"). Lower case. */
    private fun spellingKey(word: String): String = LanguageRules.spellingKey(word, equivalentLetters)

    /** The dictionary's words with a prefix attached ([wordPrefixes]), for the forms it lacks (#504). */
    private val attached = AttachedPrefixes(lexicon, wordPrefixes)

    /** The dictionary's prefix words ([prefixWords], #369); none without word pairs to check a split. */
    private val prefixWordSet: Set<String> = if (bigrams == null) emptySet() else prefixWords(lexicon, config.prefixWords)

    /**
     * The dictionary's hyphenated word for [parts] joined by hyphens, each letter in the case typed
     * ("Кто", "то" -> "Кто-то"); null when the dictionary has none or prefers the joined spelling.
     */
    fun hyphenWord(parts: List<String>): String? =
        hyphens.ofParts(parts.map { it.lower() })?.let { matchCase(parts.joinToString(""), it) }?.takeUnless { withheld(it) }

    /**
     * The dictionary's word for [parts] typed with a hyphen between each two and a space beside it ("кто",
     * "то" of "кто -то"; "e", "mail" of "e - mail"), after the word [context], each letter in the case typed.
     * The hyphen is the user's, so any hyphenated word the dictionary has will do ("e-mail", though "email"
     * is about as common, and "תל-אביב", in any language), unless it has it as a typo of the joined
     * spelling ([Hyphens.isDominated]: "так-же"). A word said twice only where it often stands so ("вот - вот",
     * [Hyphens.isOftenTwice], #818): the dictionary has other doubles from subtitles ("hello - hello", "привет -
     * привет"), and those stay as typed. [spaceAfter]: the hyphen was typed right after the first of two words, with
     * a space only after it, as a comma is: "меня- то" may be "меня, то", so there a word seldom written with the
     * particle stays apart ([Hyphens.isRareEmphatic]). Null otherwise, and never a Never suggest word (#45, #796).
     */
    fun typedHyphenWord(parts: List<String>, spaceAfter: Boolean = false): String? {
        if (parts.size < 2 || parts.any { it.isEmpty() }) return null
        val lower = parts.map { it.lower() }
        if (lower.distinct().size == 1 && (lower.size > 2 || !hyphens.isOftenTwice(lower[0]))) return null
        if (spaceAfter && hyphens.isRareEmphatic(lower)) return null
        val word = lower.joinToString("-")
        if (!lexicon.contains(word) || hyphens.isDominated(word)) return null
        return matchCase(parts.joinToString(""), word).takeUnless { withheld(it) }
    }

    /** Told about every word removed with [removeUserWord], to drop it from the saved dictionary. */
    @Volatile var onWordForgotten: (String) -> Unit = {}

    /**
     * Remember a word the user insisted on (for example by undoing an auto-correction).
     * [source] says how the user insisted, for the dictionary page. Returns true when the word was
     * not remembered before (and [mayLearn] allowed it), or was learned only by use and is now the
     * user's own ([INSISTED], #753). [inUse]: learned as it is put in (a strip pick, an undo), before
     * the message is finished, so this use is not counted anywhere yet. A word that is the user's own
     * already is asked for again ([askedAgain]), which is not remembering it: false.
     */
    fun addUserWord(word: String, source: WordSource = WordSource.UNKNOWN, inUse: Boolean = false): Boolean {
        val w = word.lower()
        if (userWords.holds(w) && source in INSISTED && (typedOften.dropBoth(w) or learnedEarlier.dropBoth(w))) {
            changes.incrementAndGet()
            onWordLearned(w, source, inUse)
            return true
        }
        if (source in INSISTED && askedAgain(w)) return false
        // A Never suggest word is never learned (#45).
        if (w.isBlank() || ArabicLetters.isOnlyMarks(w) || userWords.holds(w) || keptWords.holds(w) || !mayLearn(w) || blocked.contains(w, casing)) return false
        // A drawn-out word is the word it draws out, not a new one (#346); only the user adds it on purpose.
        if (source in LEARNED_BY_USE && stretchedBase(word) != null) return false
        val added = if (lexicon.contains(w)) keptWords.add(w) else userWords.add(w)
        if (added) {
            if (source == WordSource.TYPED) typedOften.add(w)
            if (source == WordSource.UNKNOWN) learnedEarlier.add(w)
            changes.incrementAndGet()
            onWordLearned(w, source, inUse)
        }
        return added
    }

    /**
     * The user asked for [word] by hand (picked it, undid back or edited to it): when it is one of their words, that
     * is told ([onWordAsked], #750), and nothing else changes. Returns whether it is one. Not for where nothing may be learned.
     */
    fun askedAgain(word: String): Boolean {
        val w = word.lower()
        val own = userWords.holds(w) || keptWords.holds(w)
        if (own) onWordAsked(w)
        return own
    }

    /**
     * The user insisted on [word] where nothing may be learned (learning off, a private field): a word
     * of theirs learned only by use stays as typed from now on, in this corrector only, and nothing is
     * saved (#753). Returns whether that changed anything.
     */
    fun keepWhileHere(word: String): Boolean {
        val w = word.lower()
        val changed = userWords.holds(w) && (typedOften.dropBoth(w) or learnedEarlier.dropBoth(w))
        if (changed) changes.incrementAndGet()
        return changed
    }

    /**
     * Whether the user keeps [word], a known misspelling in lower case ([misspellings]), as typed: one
     * they insisted on, but not one learned only by use ([typedOften], [learnedEarlier]) that they did
     * not mark to keep ([mayForget]): "еслиб" typed and left alone a few times is still put right (#753).
     */
    private fun keepsMisspelling(word: String): Boolean =
        keptWords.holds(word) || userWords.holds(word) && !((typedOften.holds(word) || learnedEarlier.holds(word)) && mayForget(word))

    /**
     * [lower] with the ending it lost a letter from put right ("нарежте": "нарежьте", "подкидыват":
     * "подкидывать", #773, #762), or null: the language's endings ([Misspellings.endingFixOf]) give no such
     * form, or the form is no dictionary word.
     */
    private fun endingForm(lower: String): Misspellings.EndingFix? =
        misspellings.endingFixOf(lower)?.takeIf { lexicon.contains(it.form) }

    /**
     * Whether [form], a form missingForms would make up for the [typed] word, has an ending the language
     * writes with one more letter, and that form is a dictionary word ([endingForm]). The typed word itself
     * is such a form only where its ending is put in ([Misspellings.Ending.putIn]): "убиват" may be "убивает".
     * The typed word counts in any of its spellings ([spellingKey]): "завоёвыват" for a typed "завоевыват"
     * stays as without the endings.
     */
    private fun lacksEndingLetter(form: String, typed: String): Boolean =
        endingForm(form)?.let { it.putIn || spellingKey(form) != spellingKey(typed) } == true

    /** The user used [word] once more: counted when it is one of their learned words. */
    fun noteUsed(word: String) {
        val w = word.lower()
        if ((userWords.holds(w) || keptWords.holds(w)) && !blocked.contains(w, casing)) onWordUsed(w)
    }

    /** Whether [word] is one of the user's own here: added ([addUserWord]), or a word of the dictionary they keep as typed (#979). */
    fun isOwnWord(word: String): Boolean = word.lower().let { userWords.holds(it) || keptWords.holds(it) }

    /** Forget a word added with [addUserWord] that turned out to be a typo. Returns true when it was there. */
    fun removeUserWord(word: String): Boolean {
        val w = word.lower()
        if (!mayForget(w)) return false
        val removed = userWords.dropBoth(w) or keptWords.dropBoth(w)
        if (removed) {
            typedOften.dropBoth(w)
            learnedEarlier.dropBoth(w)
            changes.incrementAndGet()
            onWordForgotten(w)
        }
        return removed
    }

    /** Told about every word taken back with [takeBackUserWord], to drop it from the saved dictionary; returns what that had of it. */
    @Volatile var onWordTakenBack: (String) -> LearnedWord? = { null }

    /** Told about every word given back with [giveBackUserWord], to save it as it was. */
    @Volatile var onWordGivenBack: (LearnedWord) -> Unit = {}

    /** A [word] taken back, its row of the saved dictionary ([saved]; null when that had none) and the [casing] of its language. */
    class TakenBack internal constructor(internal val word: String, internal val saved: LearnedWord?, internal val casing: Casing)

    /**
     * Undoes an [addUserWord] that added [word], which turned out to be a piece of a user name or an address (#1229).
     * Unlike [removeUserWord] it is no deletion: the word can be learned again, or given back as it was
     * ([giveBackUserWord]). Returns what was taken, null when the word was not there.
     */
    fun takeBackUserWord(word: String): TakenBack? {
        val w = word.lower()
        if (!mayForget(w)) return null // one the user marked to keep stays
        val removed = userWords.dropBoth(w) or keptWords.dropBoth(w)
        if (removed) {
            typedOften.dropBoth(w)
            learnedEarlier.dropBoth(w)
            changes.incrementAndGet()
            return TakenBack(w, onWordTakenBack(w), casing)
        }
        return null
    }

    /**
     * The word [takeBackUserWord] took was one of the user's own after all (#1266): theirs again, its saved row as it was. It was
     * added by an undo or a pick, so it is none learned only by use. Not when it is there again, or removed or blocked since.
     */
    fun giveBackUserWord(taken: TakenBack) {
        val w = taken.word
        if (isOwnWord(w) || !mayLearn(w) || blocked.contains(w, casing)) return
        if (lexicon.contains(w)) keptWords.add(w) else userWords.add(w)
        changes.incrementAndGet()
        taken.saved?.let(onWordGivenBack)
    }

    /** Everything a result of [correct] depends on; equal requests have equal results. */
    private data class Request(
        val typed: String,
        val previous: String?,
        val touches: List<Touch?>?,
        val autoCapital: Boolean,
        val cue: String?,
        val ownCapital: Boolean,
        val said: String?,
        val changes: Long,
        val personal: PersonalModel?,
        val personalChanges: Long,
        /** The keys' places it was computed for (compared by identity). */
        val geometry: KeyGeometry,
    )

    /**
     * The newest [correct] call and its result, finished or still being computed. The suggestion
     * thread computes every word as it is typed, and the space bar then asks for the same word on
     * the main thread: it gets that result instead of searching again.
     */
    @Volatile private var latest: Pair<Request, FutureTask<Result>>? = null

    /** Every word passed to [addUserWord], to carry the user's choices over to a rebuilt corrector. */
    fun learnedWords(): List<String> = (userWords + keptWords).sorted()

    /** The prefix a wrong letter was meant to be ([prefixMeant]); [clear]: its key is clearly the nearest to the touch. */
    data class PrefixMeant(val prefix: Char, val clear: Boolean)

    /**
     * The one-letter prefix ([wordPrefixes]) meant by [letter], typed with [touch] before a hyphen and a word of another
     * script: "נ-update" is "ה-update" (#1168). Null for a letter that is a prefix itself, one with no prefix on a
     * key beside it, or one picked with the lens. In simulated typing (tuning messages, 24 seeds) the prefix nearest
     * to the touch was the one meant in all of 226 such slips, and in 223 it was nearer than the next by [PREFIX_LEAD].
     */
    fun prefixMeant(letter: Char, touch: Touch?): PrefixMeant? {
        val prefixes = wordPrefixes.mapNotNull { it.singleOrNull() }
        if (prefixes.isEmpty() || letter in prefixes || touch?.picked == true) return null
        val at = geometry.center(letter) ?: return null
        val x = at.first + (touch?.dx ?: 0f) * geometry.keyWidth
        val y = at.second + (touch?.dy ?: 0f) * geometry.keyWidth
        val near = prefixes.mapNotNull { p -> geometry.center(p)?.let { p to kotlin.math.hypot(x - it.first, y - it.second) } }.sortedBy { it.second }
        val (prefix, distance) = near.firstOrNull() ?: return null
        if ((geometry.neighbourDistance(letter, prefix) ?: Double.MAX_VALUE) > NEIGHBOUR_KEY_DISTANCE) return null
        val next = near.getOrNull(1)?.second ?: Double.MAX_VALUE
        return PrefixMeant(prefix, clear = touch != null && next - distance >= PREFIX_LEAD * geometry.keyWidth)
    }

    /**
     * Whether [word] is one of the [COMMON_WORDS] most frequent words of the built-in dictionary, as
     * it is written (lower case); the user's own words never count. "Also send corrected words" (#336)
     * keeps only such words in the log.
     */
    fun isCommon(word: String): Boolean = (lexicon.rank(word) ?: Int.MAX_VALUE) < COMMON_WORDS

    /**
     * The word [word] draws out by repeating its last letter ("nooo" -> "no", "Даняяя" -> "даня"),
     * in lower case; null when it is not a drawn-out word. The rule is [Stretch]'s (#346). A known
     * abbreviation ("ИИ", "ООО", "CSS") is never drawn out: [word] is as written, since one that is
     * also an ordinary word is the abbreviation only in its capitals ([Abbreviations.isAbbreviation]).
     */
    fun stretchedBase(word: String): String? =
        if (abbreviations.isAbbreviation(word)) null
        else Stretch.baseOf(word.lower(), ::isKnown, lexicon::rank, ::isCommon)

    /**
     * Whether [text] spells one of the language's known abbreviations, whatever its case or marks
     * ("сш.а" is "США"), an ordinary word that may be one included ([Abbreviations.lookup]).
     */
    fun spellsAbbreviation(text: String): Boolean = abbreviations.lookup(text) != null

    /** [lower] first, then what is left of it behind each attached prefix ("בצה" -> "צה"). */
    private fun withoutPrefixes(lower: String): List<String> =
        listOf(lower) + wordPrefixes.sortedByDescending { it.length }.mapNotNull { p -> lower.removePrefix(p).takeIf { it.isNotEmpty() && it.length < lower.length } }

    /**
     * Whether [head], the letters before a typed plain quote, open an abbreviation written with gershayim ("צה"
     * and "בצה" before the quote of "צה"ל"): the word is then left as typed until the letters after the quote
     * are, and not changed to another word at the quote ("מה", #873).
     */
    fun opensAbbreviation(head: String): Boolean = withoutPrefixes(head.lower()).any(abbreviations::opens)

    /**
     * Whether [typed], a word ending with a geresh, is a known short form written with it ("רח'" for "רח.", also behind a
     * prefix), or a single Hebrew letter with it ("מ'" for metre), which is never a misspelt word (#873). Only in a
     * language that writes a geresh: the apostrophe of "др'" is a slip, not the period of "др.".
     */
    fun keepsAtGeresh(typed: String): Boolean = hasGeresh && typed.length > 1 && (typed.length == 2 && typed[0] in 'א'..'ת' && typed[1] in "'׳’" ||
        withoutPrefixes(typed.lower().dropLast(1)).any { abbreviations.shortFormAtGeresh(it + typed.last()) != null })

    /**
     * Whether [typed] is a known abbreviation as it is written, with the plain mark (`"`, `'`) or its own sign (״ ׳), also
     * behind an attached prefix, apart from an ordinary word ([Abbreviations.isAbbreviation]); one only offered is not (#873).
     */
    private fun writtenAbbreviation(lower: String, typed: String): Boolean {
        if (abbreviations.lookup(lower)?.let { Abbreviations.sameWritten(it.form, typed) } == true) return true
        if (hasGeresh && typed.lastOrNull() in "'׳’".toList() && keepsAtGeresh(typed)) return true
        if (!hasGeresh) return false
        // A prefix and an abbreviation that is not an ordinary word as well ("בצה"ל", "לעו"ד" is only offered).
        for (rest in withoutPrefixes(lower).drop(1)) {
            val entry = abbreviations.lookup(rest) ?: continue
            if (!entry.ambiguous && rest.length >= MIN_ABBREVIATION && Abbreviations.sameWritten(entry.form, typed.takeLast(rest.length))) return true
        }
        return false
    }

    /**
     * Whether [typed], followed by a period, is a short form that stays as typed ("др.", "напр.", #795):
     * no correction goes in at that period. [ownCapital] as in [correct]: a form marked " ^" ("Вл.")
     * only with the user's own capital. One only offered (" ?") does not stay ([Abbreviations]).
     */
    fun keepsAtPeriod(typed: String, ownCapital: Boolean): Boolean =
        abbreviations.shortForm(typed, ownCapital)?.ambiguous == false

    /**
     * Whether the word of [result], followed by a period, is read as a word cut short ("кож." for "кожа", "кожаный", #1055),
     * so that the correction, another word one error away ("код"), is only offered. It has
     * [CUT_SHORT_LENGTHS] letters, in the dictionary or not, and a word it begins scores no lower than the correction. Of the
     * right corrections of a sentence's last word with one error this holds back 9 in 26795 (ru), 47 in 23909 (en) and 11 in
     * 15380 (he); without the longer word it would be over ten times as many. Never against a known misspelling or a fix the user makes by hand.
     */
    fun isCutShort(result: Result): Boolean {
        val typed = result.typed.lower()
        val fix = result.autoCorrection?.lower() ?: return false
        if (typed.length !in CUT_SHORT_LENGTHS || fix.startsWith(typed)) return false
        if (!isOneEdit(typed, fix) || misspellings.fixOf(typed) != null || trustedFix(typed, fix)) return false
        val candidates = result.candidates()
        val score = candidates.firstOrNull { casing.same(it.text, fix) }?.score ?: return false
        return candidates.any { it.kind == Kind.COMPLETION && it.cost < COST_EPSILON && it.score >= score && it.text.startsWith(typed, ignoreCase = true) }
    }

    /**
     * Whether [typed], followed by a period, is a short form that stays as typed and that a lower-case word
     * follows far more often than a capital one ("тыс.", "approx.", #801): Shift stays off after it. [ownCapital]
     * as in [keepsAtPeriod]. Any other form leaves Shift as after any period ([Abbreviations]).
     */
    fun lowerFollowsShortForm(typed: String, ownCapital: Boolean): Boolean =
        abbreviations.shortForm(typed, ownCapital)?.let { !it.ambiguous && it.lowerAfter } == true

    /** False for a language without a word list (#965): it knows only the user's own words. */
    val hasDictionary: Boolean get() = lexicon.size > 0

    /** Whether the built-in dictionary has [word], whatever the user's own words are. */
    fun inDictionary(word: String): Boolean = lexicon.contains(word.lower())

    /**
     * Whether [a] and [b] are letters a slip of the finger swaps: keys next to each other, a diagonal
     * one included ([NEIGHBOUR_KEY_DISTANCE]), or two forms of one key ("е" and "ё", a Hebrew final
     * letter and its usual form). Rows drawn farther apart keep their neighbours (#514). The personal
     * model learns and uses only these as confused (#475).
     */
    fun areNeighbourKeys(a: Char, b: Char): Boolean = keys.isNeighbourKey(a, b)

    /**
     * Whether the dictionary lists [word] itself, written with either geresh sign ("ריצ'רד", "ריצ׳רד"). A word
     * typed with an apostrophe is judged in parts while it is typed, so a part such as "ריצ" may be put right
     * before the rest is there: a whole word listed is left as typed (#761).
     */
    fun isListedWhole(word: String): Boolean {
        val w = word.lower().let { if (hasGeresh) Lexicon.folded(it) else it }
        return lexicon.contains(w) || userWords.holds(w)
    }

    /**
     * The right spelling of [word] (lower case), a known misspelling ([misspellings]) or one behind an attached prefix
     * ([wordPrefixes]), which stays: "כלכך" is "כל כך", "שכלכך" is "שכל כך" (#984). Null for any other word, for a word the
     * dictionary lists ("לטאות"), and for a misspelling the user keeps, with its prefix or without: also where the form with
     * the prefix has a line of its own that says the same ("שמישהוא" with "מישהוא" kept, #1010).
     */
    private fun misspellingFix(word: String): String? {
        if (keepsMisspelling(word)) return null
        misspellings.fixOf(word)?.let { fix -> return fix.takeUnless { isKeptBehindPrefix(word, fix) } }
        if (wordPrefixes.isEmpty() || misspellings.size == 0 || lexicon.contains(word)) return null
        return wordPrefixes.firstNotNullOfOrNull { prefix ->
            if (!word.startsWith(prefix)) return@firstNotNullOfOrNull null
            val stem = word.substring(prefix.length)
            misspellings.fixOf(stem)?.takeIf { !keepsMisspelling(stem) }?.let { prefix + it }
        }
    }

    /** Whether [word], a listed misspelling of [fix], is a prefix and a listed misspelling the user keeps, both of the same right word. */
    private fun isKeptBehindPrefix(word: String, fix: String): Boolean = wordPrefixes.any { prefix ->
        val stem = word.removePrefix(prefix)
        stem.length < word.length && misspellings.fixOf(stem)?.let { prefix + it == fix } == true && keepsMisspelling(stem)
    }

    fun isKnown(word: String): Boolean {
        val w = word.lower()
        if (userWords.holds(w)) return true
        // A word of the dictionary is spelled right whatever letter ends it: Hebrew's rule that a regular
        // letter (כ מ נ פ צ) never ends a word is for the typos of the word with the final form ("כספ"),
        // and the loan words that do end in פ (טיפ, קליפ) are listed (#868). So the rule only judges the
        // words that are not listed.
        // A prefix and a listed word end in the same letter, so they follow the same way.
        if (lexicon.contains(w)) return true
        // A known misspelling can read as a prefix and a word ("כלכך" as "כ" and "לכך"): the list wins (#984).
        if (misspellingFix(w) != null) return false
        if (nounRules?.isCompound(w) == true) return true
        return wordPrefixes.any { pre ->
            // A misspelling the user keeps is a word behind a prefix too ("אכשיו" kept, "ואכשיו" typed).
            w.length - pre.length >= 2 && w.startsWith(pre) &&
                w.substring(pre.length).let { lexicon.contains(it) || misspellings.fixOf(it) != null && keepsMisspelling(it) }
        }
    }

    /** Score of the hypothesis "the user typed exactly what they meant, a word we do not know". */
    private fun outOfDictionaryScore(word: String): Double = when {
        !isPlausibleSpelling(word) -> Double.NEGATIVE_INFINITY
        charModel == null -> UNKNOWN_WORD_SCORE
        else -> config.oovLogPrior + charModel.logProb(word)
    }

    /** How common [w] (lower case) is; null when it is no word of the dictionary or the user. */
    internal fun logProbOf(w: String): Double? =
        lexicon.logProb(w) ?: if (userWords.holds(w)) config.userWordLogProb else null

    /**
     * Corrections for [typed]. [previous] is the word before it ([BigramModel.START] at the start of
     * a sentence, null when unknown); with a context model it reranks the candidates. [touches] are
     * where each letter's key was hit (same length as [typed]), when known. [autoCapital] is true
     * when the keyboard's auto caps, not the user's Shift, put in the first capital of [typed] at the
     * start of a sentence (#605); a field's capital for every word after "e.g. " does not count.
     * [cue] is the word a person's name that is also a word is read after ([ProperNouns], #643):
     * [previous], or the word before an address comma ("привет, роза"), which [previous] is not.
     * [ownCapital] is true when the user's own Shift put in the first capital of [typed]: not auto caps,
     * not a field's capital for every word, not Caps Lock (#743, see [keepName]).
     * [said]: the last word before in this language, when [previous] is in another one (#978): the word pairs are
     * then read after it. Everything else still looks at [previous].
     */
    fun correct(
        typed: String,
        previous: String? = null,
        touches: List<Touch?>? = null,
        autoCapital: Boolean = false,
        cue: String? = previous,
        ownCapital: Boolean = false,
        said: String? = null,
    ): Result {
        val me = personal
        val request =
            Request(typed, previous, touches?.toList(), autoCapital, cue, ownCapital, said, changes.get(), me, me?.version ?: 0L, geometry)
        // Waits for the same request if another thread is still computing it.
        latest?.let { (r, task) ->
            if (r == request) {
                try {
                    return await(task)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt() // keep the flag for the caller, and search here instead
                    return answer(typed, previous, touches, autoCapital, cue, ownCapital, said)
                }
            }
        }
        val task = FutureTask { answer(typed, previous, touches, autoCapital, cue, ownCapital, said) }
        latest = request to task
        task.run()
        return await(task)
    }

    private fun await(task: FutureTask<Result>): Result =
        try {
            task.get()
        } catch (e: ExecutionException) {
            // A failed search (out of memory, say) is not kept: the next request searches again.
            if (latest?.second === task) latest = null
            throw e.cause ?: e
        }

    private fun compute(typed: String, previous: String?, touches: List<Touch?>?, autoCapital: Boolean, ownCapital: Boolean, said: String?): Result {
        searchCount.incrementAndGet()
        val lower = typed.lower()
        if (lower.isEmpty() || ArabicLetters.isOnlyMarks(lower)) return Result(typed, emptyList(), null, false, 0.0)
        val known = isKnown(lower)
        val context = (said ?: previous)?.let { bigrams?.contextId(it) }
        fun lp(id: Int): Double = if (context == null) lexicon.logProb(id) else bigrams!!.logProb(context, id)
        val me = habits
        val prevLower = (said ?: previous)?.lower()
        // Keep weak evidence out of every auto-correction score, even for a candidate
        // the normal search found on its own. Add its bonus only after deciding on Space.
        // Targets learned with the sign (U+05F3) are searched as the dictionary's word with the apostrophe, so both
        // spellings are one candidate with the one bonus; [answer] puts the user's mark back (#761).
        val learned = me?.fixesOf(lower).orEmpty().let { all -> if (hasGeresh && all.any { '׳' in it }) all.mapTo(LinkedHashSet()) { Lexicon.folded(it) } else all }
        val trusted = if (learned.isEmpty()) emptySet() else learned.filterTo(HashSet()) { trustedFix(lower, it) }
        fun personalBonus(w: String): Double =
            if (me == null) 0.0 else me.wordBonus(w) + me.pairBonus(prevLower, w) +
                (if (w in trusted) me.fixBonus(lower, w) else 0.0)

        // A word the dictionary lacks is searched with the spelling slips the keys take too (#705):
        // "сьезд" is "съезд", "ь" typed for "ъ", which sits behind a long press. A dictionary word
        // typed is meant as typed, so its search stays by the keys alone ("сел" never nears "съел").
        val keySlips = if (known || isSwapAtSlip(lower)) null else spellingSlips.forKeys.takeUnless { it.isEmpty }
        val typing = Typing(lower, touches?.takeIf { it.size == lower.length }, slips = keySlips)
        // Where every letter was hit is known. A word picked up from the text has nulls for its letters (#924).
        val touched = touches != null && touches.size == lower.length && touches.all { it != null }
        // The same keys costed by distance alone: what a candidate would cost more there is what
        // the cap on a far key ([Config.farSubCost]) took off its cost (#321).
        val byDistance by lazy { Typing(lower, touches?.takeIf { it.size == lower.length }, farCap = MAX_SUB_COST, slips = keySlips) }
        // The keys without the spelling slips, when the search took them ([byKeySlip]).
        val keysAlone = keySlips?.let { lazy { Typing(lower, touches?.takeIf { it.size == lower.length }) } }
        val farKeyDiscounts = HashMap<String, Double>()
        val farKeyDiscount = { s: Suggestion ->
            if (s.kind == Kind.SPLIT) 0.0
            else farKeyDiscounts.getOrPut(s.text) { maxOf(0.0, weightedCost(s.text, byDistance) - weightedCost(s.text, typing)) }
        }
        val search = TrieSearch(typing)
        search.run()
        val best = HashMap<String, Suggestion>()
        fun offer(s: Suggestion) {
            if (s.text == lower || hyphens.isDominated(s.text)) return
            val old = best[s.text]
            if (old == null || s.score > old.score) best[s.text] = s
        }
        search.corrections.forEach { (id, cost) ->
            val w = lexicon.word(id)
            offer(Suggestion(w, lp(id) - config.alpha * cost + personalBonus(w), cost, Kind.CORRECTION))
        }
        search.completions.forEach { (id, cost) ->
            val w = lexicon.word(id)
            if (w.length > lower.length) {
                val score = lp(id) - config.alpha * cost - config.completionPenalty + personalBonus(w)
                offer(Suggestion(w, score, cost, Kind.COMPLETION))
            }
        }
        userWords.forEach { own ->
            val w = if (hasGeresh) Lexicon.folded(own) else own
            val cost = weightedCost(w, typing)
            if (cost <= search.maxCost) {
                offer(Suggestion(w, config.userWordLogProb - config.alpha * cost + personalBonus(w), cost, Kind.CORRECTION))
            }
        }
        // Only confirmed typos can bring an otherwise unreachable target into the search (#498).
        trusted.forEach { w ->
            val base = lexicon.rank(w)?.let(::lp) ?: logProbOf(w) ?: return@forEach
            val cost = weightedCost(w, typing)
            offer(Suggestion(w, base - config.alpha * cost + personalBonus(w), cost, Kind.CORRECTION))
        }
        var slipSplitList = emptyList<Suggestion>()
        var phraseReadings = PhraseReadings()
        if (!known) {
            splits(lower, context).forEach(::offer)
            // Two errors are looked for only where one does not explain the word (#293).
            if (search.corrections.values.none { it <= config.oneSlipCost }) {
                slipSplitList = slipSplits(lower, typing, context) + phraseSlips(lower, typing, context) + letterSlipSplits(lower, typing, context)
                slipSplitList.forEach(::offer)
                if (best.values.none { it.kind == Kind.SPLIT && isKnownPair(it.text) }) {
                    phraseReadings = phraseReadings(lower, typing, context)
                    phraseReadings.all.forEach(::offer)
                }
            } else if (best.values.maxByOrNull { it.score }?.let { it.kind == Kind.SPLIT && !isKnownPair(it.text) } == true) {
                // Two words never seen together lead: a frequent pair one near key away is a rival (#756, "Тыде": "Ты же", not "Ты де").
                slipSplitList = phraseSlips(lower, typing, context, MIN_PHRASE_RIVAL)
                    .filter { it.cost <= config.splitCost + config.slipSplitCost + config.oneSlipCost }
                slipSplitList.forEach(::offer)
            }
        }
        // The candidates with two errors that are offered as such: they never cut the lead another
        // reading needs after another script ([pickAutoCorrection]).
        val slipSplitTexts = (slipSplitList + phraseReadings.all).filter { best[it.text] === it }.mapTo(HashSet()) { it.text }
        // Those with a far key in a frequent pair ([phraseSlips], #414) are only offered, but for a clear leader (below).
        val farSlipSplitTexts = slipSplitList.filter {
            best[it.text] === it && it.cost > config.splitCost + config.slipSplitCost + config.oneSlipCost
        }.mapTo(HashSet()) { it.text }

        // An unknown word after this context is as (un)likely as any word never seen after it.
        val unseenAfter = context?.let { bigrams!!.unseenLogWeight(it) } ?: 0.0 // that share, logged
        val unseenContext = config.unseenContextWeight * unseenAfter
        // A form the dictionary lacks of a word it has, with the ending that was typed (#284): the
        // typed word itself ("хризантема", only "хризантемы" listed) or a correction of it.
        var typedAsForm = Double.NEGATIVE_INFINITY
        // The corrections that are such forms, no dictionary word: not put in beside a near word (#762).
        val generatedForms = HashSet<String>()
        // Those that are a common word with a spelling slip ("несколька"), with the words they are so (#829):
        // never put in. Not one that is what was typed, but for ё.
        val misspeltForms = HashMap<String, Set<String>>()
        // Right forms of a hyphen written for a space, more than one slip away: only offered (#621).
        val farMisspellings = ArrayList<Suggestion>()
        if (!known) {
            // A typo in a word with an attached prefix that the dictionary lacks ("במרגרינב" for
            // "במרגרינה", #504): its stem is searched, and the prefix put back. Like a missing form,
            // no word pair data has it.
            for (s in prefixedWords(lower, typing, touches)) offer(s.copy(score = s.score + unseenContext + personalBonus(s.text)))
            for (form in missingForms(lower, typing, best.values.toList())) {
                if (form.text == lower) typedAsForm = maxOf(typedAsForm, form.score + unseenContext)
                else {
                    generatedForms += form.text
                    if (!sameButYo(form.text, lower)) misspeltWordsOf(form.text).takeIf { it.isNotEmpty() }?.let { misspeltForms[form.text] = it }
                    offer(form.copy(score = form.score + unseenContext + personalBonus(form.text)))
                }
            }
            // An ending without its soft sign that is put in ("нарежте", #773): the form with "ь" at [Config.softSignCost].
            // A fix the user taught for the word ("нарежет", mended so twice) wins over it: the form then gets no such cost.
            misspellings.endingFixOf(lower)?.takeIf { fix -> fix.putIn && trusted.none { it != fix.form } }?.let { fix ->
                val id = lexicon.rank(fix.form) ?: return@let
                offer(Suggestion(fix.form, lp(id) - config.alpha * config.softSignCost + personalBonus(fix.form), config.softSignCost, Kind.CORRECTION))
            }
            // A known misspelling typed with a slip on top ("аобщем": "вобщем" with а for в, #404)
            // is reached at the usual typing cost, up to one slip ([Config.oneSlipCost]), and stands
            // for its right form ("в общем"). A hyphen written for a space ("все-же", #621) is reached
            // as far as the search reaches dictionary words: its right form ("все же") is offered
            // where the misspelling was a candidate before it left the dictionary, never put in.
            val reach = maxOf(search.maxCost, config.oneSlipCost)
            for ((wrong, far, s) in misspellingSlips(lower, typing, context, config.oneSlipCost, reach)) {
                val offered = s.copy(score = s.score + personalBonus(s.text))
                offer(offered)
                if (far) farMisspellings += offered
                // Its cost is the misspelling's: so is what the cap on a far key took off it.
                else if (best[s.text] === offered && s.kind != Kind.SPLIT) {
                    farKeyDiscounts[s.text] = maxOf(0.0, weightedCost(wrong, byDistance) - weightedCost(wrong, typing))
                }
            }
        }

        // A known misspelling ("вобщем" -> "в общем", #205) is put right, unless the user kept it
        // as typed: its right form leads the suggestions and replaces it.
        val kept = keptWords.holds(lower) || userWords.holds(lower)
        // A word of its own is one only where the word before says so ("think were" -> "we're", #921), and never typed in
        // capitals ("ID").
        val misspelled = if (keepsMisspelling(lower)) null
        else misspellingFix(lower) ?: if (kept || isAllCaps(typed)) null else misspellings.fixAfter(lower, previous) ?: nounRules?.spellingOf(lower)
        // The letters of a hyphenated word the dictionary prefers ("ктото" -> "кто-то", even though
        // "ктото" itself is a rare subtitle typo in it): the same word, so it leads the suggestions,
        // and replaces the input when [hyphenReplaces] says so. Its score is the usual one (it can
        // still be compared with the others); its place is set here.
        val hyphenated = if (kept || misspelled != null) null else hyphens.ofJoined(lower)
        val lead = when {
            misspelled != null -> Suggestion(
                misspelled,
                misspelled.split(' ').sumOf { logProbOf(it) ?: UNKNOWN_WORD_SCORE } + personalBonus(misspelled),
                0.0,
                if (' ' in misspelled) Kind.SPLIT else Kind.CORRECTION,
            )
            hyphenated != null -> {
                val cost = weightedCost(hyphenated, typing)
                val base = lexicon.rank(hyphenated)?.let(::lp) ?: logProbOf(hyphenated) ?: UNKNOWN_WORD_SCORE
                Suggestion(hyphenated, base - config.alpha * cost + personalBonus(hyphenated), cost, Kind.CORRECTION)
            }
            else -> null
        }
        // A frequent pair with a far key that leads every other reading by [Config.farSplitLead] may go in (#414):
        // its cost, the split's and the far key's, is over what any correction may cost. Never where a hyphen was typed:
        // that key is no slip, and "может быть" for "может-быть" is only offered (#621).
        if (farSlipSplitTexts.isNotEmpty() && '-' !in lower) best.values.maxByOrNull { it.score }?.takeIf { it.text in farSlipSplitTexts }?.let { top ->
            if (best.values.all { it.text == top.text || top.score - it.score >= config.farSplitLead }) {
                best[top.text] = top.copy(cost = minOf(top.cost, config.autoMaxCost))
                farSlipSplitTexts -= top.text
            }
        }
        val ranked = byWordBefore(best.values, context, lower).sortedByDescending { it.score }.let { byScore ->
            if (lead == null) byScore else listOf(lead) + byScore.filter { it.text != lead.text }
        }
        // The words one spelling slip from an unknown word (#497) at the slip's cost: the strip ranks
        // them by it, and only [spellingSlipPick] puts one in; every other rule below judges
        // [ranked], the keys alone. A dictionary word typed is meant as typed: its strip stays.
        val slipped = if (known || lead != null || spellingSlips.isEmpty) emptyList()
        else spellingSlipWords(lower, touches, ranked, ::lp, ::personalBonus)
        val slippedRanked = if (slipped.isEmpty()) ranked else {
            val texts = slipped.mapTo(HashSet()) { it.text }
            (ranked.filter { it.text !in texts } + slipped).sortedByDescending { it.score }
        }
        // Common words one far key off that a short word's search budget leaves out (#571): offered,
        // and weighed against a correction of a dictionary word two edits away ([nearerReading]).
        // Only for a dictionary word typed: for an unknown one they crowded the strip (top 3 fell 0.1
        // to 0.5 points in the evals) and changed no correction.
        val farSubs = if (!known) emptyList() else farSubstitutions(lower, typing, search.maxCost, best, ::lp, ::personalBonus)
            .filter { s -> slippedRanked.none { it.text == s.text } }
        val twoSlips = if (known || lead != null) emptyList() else twoSpellingSlipWords(lower, touches, slippedRanked, ::lp, ::personalBonus)
        val offeredToo = farSubs + twoSlips
        val listed = if (offeredToo.isEmpty()) slippedRanked else (slippedRanked + offeredToo).sortedByDescending { it.score }
        val typedScore = maxOf(outOfDictionaryScore(lower) + unseenContext, typedAsForm)
        val boldness = (me?.boldness ?: 0.0) + strength
        // A word only the user's dictionary has (perhaps learned on its own after being kept a few
        // times) that the user keeps fixing by hand is a typo after all: judge it as an unknown word.
        val disowned = known && trusted.isNotEmpty()
        val afterOtherScript = isLatinAfterOtherScript(previous, lower)
        // A name or an acronym is not judged by how close it is to a dictionary word (#108).
        val nameLike = looksLikeName(typed, previous)
        // No capital, digit or mark that a name, a term or a code has (#1167).
        val plainWord = !known && typed == lower && typed.all(Char::isLetter)
        val nameParticle = isNameParticle(lower, previous)
        // A dictionary word one key away and far more common than the typed rare word (#244).
        val common = if (!known || kept || nameLike || nameParticle) null else lexicon.rank(lower)?.let { commonNeighbour(lower, it, ranked, ::lp) }
        // So rare a word that the word before alone may decide for [common] (#512). Never with
        // personal suggestions off, as #244 never is there: the words the user has written, which
        // keep such a word, are not read then.
        val veryRare = usePersonal && common != null && context != null && veryRareSlip(lower, common, ::lp)
        // The typed word's own score, which [common] must lead when undone fixes made the user's
        // boldness negative (#647).
        val typedWordScore = common?.let { lexicon.rank(lower)?.let { id -> lp(id) + personalBonus(lower) } } ?: typedScore
        // A rare word that is in its place in the sentence: [common], its slip counted, does not lead it clearly, the user's
        // words aside ([Config.commonNeighbourLead], #918). With no touches the slip's cost is a guess, so then only where
        // the pair data has the typed word right after the word before (any word may start a sentence).
        val inPlace = common != null && common.score - personalBonus(common.text) - typedWordScore < config.commonNeighbourLead &&
            (touched || (context != null && (said ?: previous) != BigramModel.START && lexicon.rank(lower)?.let { bigrams!!.hasPair(context, it) } == true))
        // Swapping a correct word for its ё spelling is not a correction.
        val otherWords = ranked.filter { spellingKey(it.text) != spellingKey(lower) }
        // A word drawn out on purpose ("nooo", "Даняяя") stays as typed, before any other reading (#346).
        val stretched = stretchedBase(typed)
        val asUnknownWord = !known || disowned
        // A word that leaves the first typed letter out steps aside for a doubled letter typed once (#490).
        val firstLetterOut = if (asUnknownWord) firstLetterOut(lower, ranked) else null
        // A word the dictionary has only as a name ("зоя": Зоя), typed in lower case after a word of the
        // sentence and never kept or learned so, is no word as typed (#464): see [nameSlip]. With
        // "Capitalize names" off every word stays in the case typed: a name in lower case is meant so.
        val lowerName = capitalizeNames && known && !kept && typed == lower && previous != null && previous != BigramModel.START &&
            lexicon.contains(lower) && properNouns.isName(lower)
        // A reading one edit away that kept a dictionary word from a correction two edits away ([nearerReading], #571).
        var nearer: Suggestion? = null
        // A generated form that was not put in ([hasNearWord]): it leads the strip, one tap away (#762).
        var heldForm: Suggestion? = null
        // A near word behind a top word too costly to go in, not put in: it leads the strip (#803).
        var nearOffer: Suggestion? = null
        // What goes in where the pick is a form that is a common word misspelt ([misspeltForms], #829).
        var misspeltPick: Pick? = null
        // A word with a particle glued on that would have lost the particle ([gluedParticle], #885).
        var particleSplit: Suggestion? = null
        // The hyphenated word meant by a particle with a letter lost or doubled ([particleWord], #895).
        var hyphenWord: ParticleWord? = null
        val judgedByKeys = when {
            stretched != null -> Pick(null, Kept.STRETCHED)
            // A known abbreviation typed in its capitals ("ИИ" after "про") is not a typo of "и".
            writtenAbbreviation(lower, typed) -> Pick(null, Kept.ABBREVIATION)
            misspelled != null -> Pick(misspelled)
            hyphenated != null && hyphenReplaces(lower, hyphenated, boldness) -> Pick(hyphenated)
            // A dictionary word whose hyphenated spelling is not far more common ("wifi") is judged
            // like any other typed word below; its hyphenated spelling leads the suggestions.
            // However bold the setting, a candidate must lead keeping the word by [Config.unknownWordLead] (#384).
            asUnknownWord -> {
                val aside = farSlipSplitTexts + phraseReadings.offeredOnly + firstLetterOut?.readings.orEmpty() +
                    farKeyRivals(lower, ranked)
                val pickable = if (aside.isEmpty()) ranked else ranked.filter { it.text !in aside }
                // The right form of a hyphen for a space more than one slip away (#621) stays among the
                // readings, so a word it outscores or nearly ties is mostly not put in; it never goes in
                // itself. A word a whole slip cheaper still wins such a close call: the far form is not
                // its runner-up there ([fewerSlipsReading], #247).
                val offeredOnly = farMisspellings.filter { best[it.text] === it }.mapTo(HashSet()) { it.text }
                // A word that is only the start of a likelier word still being typed gets no wider margin for fewer slips (#472).
                val prefixes = completionPrefixes(ranked)
                val usual = pickAutoCorrection(lower, pickable, search.maxCost, typedScore - boldness,
                    truncated = true, afterOtherScript, farKeyDiscount = farKeyDiscount, typedFloor = typedScore + config.unknownWordLead,
                    noRival = slipSplitTexts, completionPrefixes = prefixes, touched = touched, plainWord = plainWord)
                    .let { if (it.text != null && it.text in offeredOnly) Pick(null, Kept.OFFERED) else it }
                val slip = if (usual.kept != Kept.TYPED || nameLike || lower.length < MIN_ONE_SLIP) null else oneSlipWord(lower, ranked)
                // The cap is the most the typed word can score, not an estimate of it: the word one
                // slip away needs only to beat it, and [Config.oneSlipLead] over every other such word.
                val byKeys = slip?.let {
                    val capped = maxOf(minOf(typedScore, unknownWordCap(lower, it) + unseenCap(lower, it.text, unseenAfter) -
                        edgeDoubt(lower, it, touched)), typedAsForm)
                    // Where a spelling slip the keys take made the word one slip away ([SpellingSlips.forKeys]:
                    // "ъ" left out, "ь" for "ъ"), its form with one letter more at the end that needs a whole
                    // slip more is no rival: "на сезд" is "съезд", not kept for "съезде" (#705). Only there:
                    // elsewhere such a longer form (a plural, a case ending) keeps a word typed short, as before.
                    val rivals = if (it.kind == Kind.SPLIT || !byKeySlip(it.text, typing, keysAlone)) pickable else pickable.filterNot { r ->
                        isOneLetterLonger(r.text, it.text) && slipsOf(r) - slipsOf(it) >= config.closeCallSlip
                    }
                    pickAutoCorrection(lower, rivals, search.maxCost, capped - boldness, truncated = true, afterOtherScript,
                        farKeyDiscount, typedFloor = capped, noRival = slipSplitTexts, completionPrefixes = prefixes, touched = touched, plainWord = plainWord)
                        .takeIf { p -> p.text == it.text }
                } ?: usual
                // Where the keys keep the typed word, a word one spelling slip away that clearly leads
                // every reading at the slip's cost (#497). Never for a likely name, after another
                // script, or where the user has fixed this word by hand. A gentle setting raises the
                // bar; a bold one never lowers it.
                // Also over a word one key away that went in by the cap alone and that such a word leads by far:
                // "мома" alone is "мама" (о for а), not the rare "сома" (#924, [Config.farOverNearLead]).
                val outspelt = byKeys !== usual && touched && slipped.isNotEmpty() && ranked.any { w ->
                    w.text == byKeys.text && slipped.maxOf { it.score } - w.score >= config.farOverNearLead
                }
                val bySpelling = if ((byKeys.text != null && !outspelt) || known || nameLike || afterOtherScript || learned.isNotEmpty()) null
                else spellingSlipPick(lower, slipped, slippedRanked, typedScore + maxOf(config.unknownWordLead, -boldness),
                    // Not a word with a capital anywhere, a sentence start included: "Бонковская" is a name; nor a
                    // real word the dictionary lacks one slip from another, "перифразировать" (#848).
                    rareOk = typedAsForm == Double.NEGATIVE_INFINITY && typed == lower && lower !in spellingSlips.realWords,
                    // Not for a user who wants fewer corrections: this word may score below the typed one (#1122).
                    unknownScore = typedScore.takeIf { boldness >= 0 })
                val lastLost = if (bySpelling != null || learned.isNotEmpty()) null else lostLastLetter(lower, byKeys.text, ranked)
                val oneSlip = if (bySpelling != null || lastLost != null || !touched || learned.isNotEmpty()) null
                else neighbourSlipBefore(lower, byKeys.text, ranked) ?: farKeyBefore(lower, byKeys.text, ranked)
                val usualVerdict = when {
                    // For a user who wants fewer corrections it must lead the typed word as any correction (#923).
                    oneSlip != null && boldness < 0 && oneSlip.score < typedScore - boldness -> Pick(null, Kept.TYPED, offer = oneSlip.text)
                    else -> (bySpelling ?: lastLost ?: oneSlip)?.let { Pick(it.text) } ?: byKeys
                }
                // A verb's forms are one reading, and the word before picks the form (#805).
                val read = verbForm(lower, usualVerdict, pickable, previous?.lower(), nameLike) { asOne ->
                    pickAutoCorrection(lower, asOne, search.maxCost, typedScore - boldness, truncated = true, afterOtherScript,
                        farKeyDiscount = farKeyDiscount, typedFloor = typedScore + config.unknownWordLead,
                        noRival = slipSplitTexts, completionPrefixes = prefixes, touched = touched, plainWord = plainWord)
                } ?: usualVerdict
                // Only where nothing goes in by any other reading, a word one key away that was hit towards the right one may
                // (#849): it fills a gap and never takes another correction's place, and one fix by hand leaves the word alone (#1227). A bold setting never lowers its lead.
                val filled = if (read.text != null || usual.text != null || learned.isNotEmpty()) null else pickAutoCorrection(lower, pickable, search.maxCost,
                    typedScore - boldness, truncated = true, afterOtherScript, farKeyDiscount, typedFloor = typedScore + config.unknownWordLead,
                    noRival = slipSplitTexts, completionPrefixes = prefixes, touched = touched, plainWord = plainWord,
                    ownScore = typedScore + maxOf(0.0, -boldness))
                    .takeIf { p -> p.text != null && p.text !in offeredOnly && hitTowards(lower, p.text, touches) }
                val verdict = filled ?: read
                // Not before a word far likelier than it ("текут слёлы": "слёзы", not "следы").
                if (verdict.text == null) nearOffer = verdict.offer?.let { o -> ranked.firstOrNull { it.text == o } }
                    ?.takeIf { ranked.first().score - it.score < config.nearOfferMaxLead }
                    // Where the typed word stays, the word that only lost its last letter is offered before the far key's too (#895).
                    ?: if (learned.isEmpty()) lostLastLetter(lower, ranked.firstOrNull()?.text, ranked) else null
                // A form no dictionary has is put in only where no dictionary word reads the keys
                // nearly as well; otherwise it leads the strip (#762). Never a form the user taught
                // (fixed to by hand), and not in a language with attached prefixes (Hebrew).
                // A form that is a common word with a spelling slip is never put in (#829): the reading
                // next to it goes in where it is that word, otherwise what was typed stays. It was judged
                // with the form among the readings, so the form still keeps a farther word out; and it
                // stays the pick until the word before has asked for its right form (#322).
                val misspeltFix = verdict.text?.takeIf { it !in trusted }?.let(misspeltForms::get)
                val glued = ranked.firstOrNull { it.text == verdict.text && it.text !in learned }
                    ?.let { gluedParticle(lower, it, touches?.takeIf { t -> t.size == lower.length }?.last(), context) }
                hyphenWord = if (glued != null && filled == null || nameLike || afterOtherScript || learned.isNotEmpty()) null
                else particleWord(typed, read.text, ranked) { w ->
                    val cost = weightedCost(w, typing)
                    val base = lexicon.rank(w)?.let(::lp) ?: UNKNOWN_WORD_SCORE
                    Suggestion(w, base - config.alpha * cost + personalBonus(w), cost, Kind.CORRECTION)
                }
                if (hyphenWord?.sure == true) Pick(hyphenWord.word.text)
                else if (glued != null) {
                    particleSplit = glued.split
                    glued.pick
                } else if (misspeltFix != null) {
                    val next = pickable.firstOrNull { it.text != verdict.text }
                    misspeltPick = if (next != null && next.text in misspeltFix) Pick(next.text) else Pick(null, Kept.OFFERED)
                    verdict
                } else if (verdict.text != null && verdict.text in generatedForms && verdict.text !in trusted &&
                    wordPrefixes.isEmpty() && hasNearWord(verdict.text, ranked)
                ) {
                    heldForm = ranked.firstOrNull { it.text == verdict.text }
                    Pick(null, Kept.OFFERED)
                } else if (verdict.text != null && verdict.text !in trusted && isUnsureEnding(lower, verdict.text, ranked)) Pick(null, Kept.OFFERED)
                else verdict
            }
            // A learned swap alone is never context for changing a real word.
            context != null && !keptWords.holds(lower) && !nameParticle -> {
                // A word only the user's dictionary has, or one behind a Hebrew prefix, is not judged by context.
                val usual = lexicon.rank(lower)?.let { id ->
                    val typedReal = lp(id) + personalBonus(lower)
                    val bar = typedReal + config.realWordMargin - boldness / 2
                    fun byContext(pool: List<Suggestion>): Pick {
                        val pick = pickAutoCorrection(lower, pool, search.maxCost, bar,
                            afterOtherScript = afterOtherScript, farKeyDiscount = farKeyDiscount)
                        // Two edits off: never a name, nor a word a reading one edit away nearly matches (#571).
                        val far = farOff(lower, pick, pool, bar)
                        val readings = if (farSubs.isEmpty()) pool else (pool + farSubs).sortedByDescending { it.score }
                        val closer = nearerReading(lower, far, pool, bar, readings)
                        if (pool === otherWords) nearer = closer
                        val refused = closer != null || farName(lower, far)
                        // Never below the typed word's own best reading, in context or as a word the
                        // dictionary lacks, however bold the setting (#108).
                        val fix = scoresHigher(if (refused) Pick(null, Kept.KNOWN) else far, pool, maxOf(typedReal, typedScore))
                        // A rare listed word typed right is not a common one with a letter too many ("к анам" -> "нам", #788).
                        if (fix.text != null && fix.text !in trusted && isFarExtraLetter(lower, fix.text)) return Pick(null, Kept.KNOWN)
                        return notCompleted(lower, prevLower, context, fix)
                    }
                    val fix = byContext(otherWords)
                    // Where that keeps the typed word, a word with its last letter lost that the search
                    // found as a completion counts as the correction it is (#110).
                    if (fix.text != null) fix
                    else withLostLastLetter(lower, otherWords, typing).takeIf { it !== otherWords }
                        ?.let(::byContext)?.takeIf { it.text != null } ?: fix
                } ?: prefixedPick(lower, typing.touches, otherWords, search.maxCost, boldness, afterOtherScript, farKeyDiscount)
                otherForm(lower, commonPick(lower, common, usual, otherWords, search.maxCost, boldness, afterOtherScript, farKeyDiscount, veryRare,
                    typedWordScore, inPlace))
            }
            else -> otherForm(lower, commonPick(lower, common, prefixedPick(lower, typing.touches, otherWords, search.maxCost, boldness, afterOtherScript, farKeyDiscount),
                otherWords, search.maxCost, boldness, afterOtherScript, farKeyDiscount, veryRare, typedWordScore, inPlace))
        }
        val glued = if (!asUnknownWord || misspelled != null) null else ranked.firstOrNull { it.text == judgedByKeys.text && it.text !in learned }
            ?.let { gluedFirstWord(lower, it, touches?.takeIf { t -> t.size == lower.length }?.first(), context) }
        glued?.let { particleSplit = it.split }
        val whole = if (!asUnknownWord || misspelled != null || judgedByKeys.text in learned) null else notSplitBySlip(lower, judgedByKeys.text, ranked)
        val judged = gereshForSplit(glued?.pick ?: whole ?: judgedByKeys, lower)
        val decided = if (!lowerName || judged.text != null || judged.kept == Kept.STRETCHED || judged.kept == Kept.ABBREVIATION) judged
        else nameSlip(lower, otherWords, lp(lexicon.rank(lower)!!) + personalBonus(lower), search.maxCost, boldness, afterOtherScript, farKeyDiscount)
            ?: judged
        // A known misspelling or a hyphen put back is the same word, whatever its case.
        val byName = if (decided.text == null || decided.text == misspelled || decided.text == hyphenated) decided
        else keepName(typed, lower, previous, decided, asUnknownWord, ranked, typedScore, boldness, ownCapital, said)
        // The word before asks for another word's form (#322): the typed word stays, and that word leads the strip.
        val askedFor = byName.text?.takeIf { it != misspelled && it != hyphenated }
            ?.let { formAskedFor(it, best.values, context, lower, truncated = asUnknownWord) }
            // [ranked] holds every word of [best] (as [byWordBefore] scored it); the fallback only spares a crash.
            ?.let { asked -> ranked.firstOrNull { it.text == asked.text } ?: asked }
        // The word the user once fixed this one to by hand, untrusted (#498): picked here, but held back.
        // Not the word one key away from a typed word so rare, and never written, that the fix only agrees with the pick (#512),
        // nor a known misspelling's fix: the list puts it right, learned by use or not (#753).
        val rareSlipFixed = common != null && rarerThan(lower, config.heldRareLogProb) && (me == null || me.wordCount(lower) <= 0.0)
        // Nor where a slip made a prefix and a listed word ([prefixedPick], #1187): the same trap, for a word no list has.
        val prefixedSlip = known && !disowned && wordPrefixes.isNotEmpty() && !userWords.holds(lower) && !lexicon.contains(lower)
        val heldFix = byName.text?.takeIf {            it != misspelled && askedFor == null && it in learned && it !in trusted && (known || PersonalModel.shortFix(lower, it)) &&
                !(rareSlipFixed && it == common?.text) && !(prefixedSlip && it != hyphenated)
        }
        // A very rare listed word that is two very common words with the space missed (#1200): "яне" is "я не".
        val ownCase = typed != lower && !(autoCapital && typed.drop(1) == lower.drop(1))
        val missed = if (!known || kept || ownCase || misspelled != null || hyphenated != null || stretched != null || learned.isNotEmpty() ||
            nameParticle || afterOtherScript || (me?.wordCount(lower) ?: 0.0) > 0.0) null
        else missedSpace(lower, context, boldness)?.takeUnless { withheld(it.split.text, typed) }
        val missedGoesIn = missed != null && missed.made &&
            (byName.text == null || ranked.none { it.text == byName.text && it.score >= missed.split.score })
        val pick = when {
            missedGoesIn -> Pick(missed!!.split.text)
            askedFor != null -> Pick(null, Kept.FORM)
            heldFix != null -> Pick(null, if (known) Kept.KNOWN else Kept.SHORT)
            // A form that is a common word misspelt is not put in ([misspeltPick], #829).
            misspeltPick != null && byName.text == judged.text -> misspeltPick
            else -> byName
        }
        // Where it stays out, its common word leads the strip, if a reading, as a held #762 form would.
        if (pick === misspeltPick && pick.text == null) {
            val words = judged.text?.let(misspeltForms::get).orEmpty()
            heldForm = ranked.firstOrNull { it.text in words }
        }
        val auto = pick.text
        // The doubled-letter word comes before the readings that step aside for it (#490).
        // A word one spelling slip away ranks there at the slip's cost (#497).
        val forStrip = if (me == null || learned.size == trusted.size) listed else listed.map { s ->
            if (s.text !in learned || s.text in trusted) s else s.copy(score = s.score + me.fixBonus(lower, s.text))
        }.sortedByDescending { it.score }
        val inStrip = firstLetterOut?.let { ahead(forStrip, it) } ?: forStrip
        val nearerLead = nearer?.takeIf { auto == null }
        val strip = when {
            // The word drawn out leads the strip, for a user who did not mean to draw it out.
            stretched != null -> listOf(
                ranked.firstOrNull { it.text == stretched }
                    ?: Suggestion(stretched, logProbOf(stretched) ?: UNKNOWN_WORD_SCORE, weightedCost(stretched, typing), Kind.CORRECTION),
            ) + ranked.filter { it.text != stretched }
            missedGoesIn -> listOf(missed!!.split) + inStrip
            askedFor != null -> listOf(askedFor) + inStrip.filter { it.text != askedFor.text }
            particleSplit != null -> listOf(particleSplit) + inStrip.filter { it.text != particleSplit.text }
            // Put in, it leads; not sure enough for that, it is the second word, still in view.
            hyphenWord != null -> inStrip.filter { it.text != hyphenWord.word.text }.let { others ->
                val at = if (hyphenWord.sure) 0 else OFFERED_AT
                others.take(at) + hyphenWord.word + others.drop(at)
            }
            heldForm != null && auto == null -> listOf(heldForm) + inStrip.filter { it.text != heldForm.text }
            nearOffer != null && auto == null -> listOf(nearOffer) + inStrip.filter { it.text != nearOffer.text }
            // The word one edit away that kept a dictionary word from a jump of two edits (#571).
            nearerLead != null -> listOf(nearerLead) + inStrip.filter { it.text != nearerLead.text }
            // A far more common word one key away leads the strip even where it does not replace the word.
            common == null || auto != null -> inStrip
            else -> listOf(common) + inStrip.filter { it.text != common.text }
        }
        // A form that is a common word with a spelling slip does not lead the strip where that word is on it (#829).
        val ordered = strip.firstOrNull()?.let { first -> misspeltForms[first.text] }
            ?.let { words -> strip.firstOrNull { it.text in words } }
            ?.let { word -> listOf(word) + strip.filter { it !== word } } ?: strip
            .let { if (missed == null || missedGoesIn) it else it.take(OFFERED_AT) + missed.split + it.drop(OFFERED_AT) }
        // The user's Never suggest words (#45) and rude words (#907) leave their places to the next words: looked at only as
        // far as the strip needs, all of them where a one-slip word further down may move up.
        val unblocked = when {
            // The hyphenated word keeps its second place: "почему-то" for "почемут", not "почешут" (#1018).
            !withholds -> if (known || hyphenWord != null) ordered else withOneSlipWord(lower, ordered)
            known || hyphenWord != null -> ordered.asSequence().filterNot { withheld(it.text, typed) }.take(config.maxResults).toList()
            else -> withOneSlipWord(lower, ordered.filterNot { withheld(it.text, typed) })
        }
        val paired = if (known) null else nearPair(lower, typing, context, unblocked)?.takeUnless { withheld(it.text, typed) }
        val offers = if (paired == null) unblocked else unblocked.take(OFFERED_AT) + paired + unblocked.drop(OFFERED_AT).filter { it.text != paired.text }
        val shown = offers.take(config.maxResults).map { it.copy(text = matchCase(typed, misspellings.written(it.text))) }
        val unlisted = auto?.takeIf { a -> shown.none { casing.same(it.text, a) } }?.let { a -> listed.firstOrNull { it.text == a } }
        val abbreviation = abbreviationOf(typed, lower)?.takeUnless { withheld(it.form, typed) }
            ?: return Result(typed, shown, auto?.let { matchCase(typed, misspellings.written(it)) }, known, typedScore, pick.kept, unlisted = unlisted, casing = casing)
        // An abbreviation is written one way whatever the case typed. It replaces the word and leads
        // the suggestions, unless it is also an ordinary word ("us"), the user turned it back before,
        // or a short one is a slip of another word in its context or at a sentence start (below): then
        // it is only offered, second. The strip shows the first two suggestions next to the word itself
        // (see LlmKeyboardService.renderSuggestions), so second is always in view.
        val offered = Suggestion(abbreviation.form, 0.0, 0.0, Kind.CORRECTION, offeredOnly = true)
        val others = shown.filter { it.text != abbreviation.form }
        // A short one the dictionary also has as a word was judged above as that word, in its context
        // (#508): where a word one slip away replaces it ("что тв" is "что ты", в and ы are
        // neighbours), that word goes in and the abbreviation is only offered. Alone, or after a word
        // it goes with ("по тв"), nothing replaces it and it is put in as before. A longer one is
        // typed on purpose, though the word before may prefer a word one slip away ("i gpt", "to usa").
        val short = known && lower.length <= MAX_SHORT_ABBREVIATION
        val slipOfWord = auto != null && short
        val wouldPutIn = !abbreviation.ambiguous && !userWords.holds(lower) && !keptWords.holds(lower) && !slipOfWord
        // At a sentence start the capital is the sentence's, not the abbreviation's (#605): "Тв" there
        // is no evidence for "ТВ". Where the abbreviation would go in, a word one key away that is far
        // more common ([commonNeighbour]: "ты") goes in instead, also where the judgement above kept
        // the word (a fix the user made by hand is never trusted for a dictionary word, #498, so one
        // fix of "тв" to "ты" kept "тв", and "ТВ" went in). Typed in capitals, it is the abbreviation.
        // Only when auto caps put the capital in for a sentence ([autoCapital]): one the user typed
        // with Shift is theirs, and so is a field's capital for every word after "e.g. ", which the
        // context below still reads as a sentence start. In such a field a real sentence start counts:
        // the capital there is the sentence's as well. And only with a context model that knows sentence starts ([context]): without one,
        // [commonNeighbour] would weigh the words by their overall frequency, which says nothing of
        // a sentence start.
        val sentenceStart = autoCapital && context != null && isSentenceCase(typed, previous)
        val sentenceFix = common?.takeIf {
            wouldPutIn && auto == null && short && sentenceStart && !withheld(it.text, typed) &&
                // No further from the keys than any correction of a word this short may be.
                !tooFarForShortWord(lower, it.cost)
        }
        // A word that the judgement above picked but held back for a fix the user made by hand (#498)
        // still argues against a short one, as the pick itself would (#615): one fix of "тв" to "ты"
        // kept "тв" after "что", and "ТВ" went in. The typed word stays, the abbreviation only
        // offered; the rule of #605 above still puts the far more common word in.
        val heldSlip = heldFix != null && short
        val sure = wouldPutIn && sentenceFix == null && !heldSlip
        val replaced = if (sure) abbreviation.form else (auto ?: sentenceFix?.text)?.let { matchCase(typed, misspellings.written(it)) }
        // The word that goes in leads the others, the abbreviation right after it.
        val rest = when {
            sentenceFix == null -> others
            others.any { it.text == replaced } -> others.sortedByDescending { it.text == replaced }
            else -> listOf(sentenceFix.copy(text = replaced!!)) + others
        }
        val suggestions =
            if (sure) (listOf(offered) + rest).take(config.maxResults)
            else (rest.take(OFFERED_AT) + offered + rest.drop(OFFERED_AT)).take(config.maxResults)
        return Result(typed, suggestions, replaced, known, typedScore, pick.kept.takeIf { replaced == null }, unlisted = unlisted.takeIf { !sure }, casing = casing)
    }

    /**
     * [pick] unless it splits [lower] after its first letter ("גירפה" -> "ג ירפה") and the dictionary has the word
     * with a geresh there ([withGeresh]): that word is the reading, the keys' split is no word. Every other pick,
     * a typo put right included, stays: a word typed without its geresh is told from a typo by nothing but
     * the dictionary, and "אוצו" is the typo of "אותו" as much as it is "אוצ'ו" without its mark (#761).
     */
    private fun gereshForSplit(pick: Pick, lower: String): Pick {
        val text = pick.text ?: return pick
        if (!hasGeresh || ' ' !in text || text.indexOf(' ') != 1 || text.replace(" ", "") != lower) return pick
        return withGeresh(lower)?.let { Pick(it) } ?: pick
    }

    /**
     * The commonest word of the dictionary that is [lower] with a geresh put in ("ג'ירפה" for "גירפה"), when
     * [lower] is no word of the dictionary itself. A word that is a word is never changed: "גינס" is a name,
     * "ציפס" a spelling (#761).
     */
    private fun withGeresh(lower: String): String? {
        if (!hasGeresh || lexicon.contains(lower) || lower.length < MIN_GERESH_WORD) return null
        var best: String? = null
        var bestId = Int.MAX_VALUE
        for (i in 1 until lower.length) {
            val id = lexicon.idOf(lower.substring(0, i) + '\'' + lower.substring(i))
            if (id != WordIndex.ABSENT && id < bestId) {
                bestId = id
                best = lexicon.word(id)
            }
        }
        return best
    }

    /**
     * Whether [hyphenated], the hyphenated word the letters [typed] spell, replaces them on its own.
     * Letters the dictionary does not have as a word ("чьегото") are always replaced: the particle
     * form already asks for a typed word far rarer than its base ([Hyphens.ofJoined]). A dictionary
     * word is replaced only when the dictionary has the hyphenated spelling far more often
     * ([Config.hyphenRealWordMargin]), and the user's [boldness] moves that bar by half, as it does
     * for every other real word: "wifi" stays, "чтото" becomes "что-то".
     */
    private fun hyphenReplaces(typed: String, hyphenated: String, boldness: Double): Boolean {
        val typedLogProb = lexicon.logProb(typed) ?: return true
        val hyphenatedLogProb = lexicon.logProb(hyphenated) ?: return true
        return hyphenatedLogProb - typedLogProb >= config.hyphenRealWordMargin - boldness / 2
    }

    /**
     * [candidates] with the word before ([context]) weighing in on which of them is meant (#416).
     *
     * The pair data is cut at a minimum count, so after a preposition most nouns were never seen,
     * and each of their forms scored by how common it is: after "без" a noun typed without its last
     * letter became its more common instrumental ("-ом"), not the genitive plural ("-ов") the
     * preposition asks for; after an adjective in the instrumental plural a two-slip typo became an
     * everyday noun as close as the agreeing one. Each candidate now scores as
     * [BigramModel.formLogProb] has it: the endings seen after the word before ([Endings]) share
     * out what the pair data left to the words it never saw there.
     *
     * The endings only choose among the best word and the words as close as it to what was typed
     * ([SAME_DISTANCE]): the forms of a word whose ending was never typed, or two words as many
     * slips away. Moving every candidate by its ending changed rare words typed right in the evals
     * (#416: ru 10.2% -> 11.8% with context), and a word with a lost last letter outscored the word
     * itself (#206). A glued pair split apart ([Kind.SPLIT]) takes no part: no ending speaks for
     * it, and it was only moved to keep the best score in place. Left out, more typos are fixed
     * with the word before (ru 92.9% -> 93.0%, glued pairs with a slip en 62.4% -> 62.6%).
     *
     * What stays as before is the best score: the word that leads after the endings takes exactly
     * the score the best word had, the others there keep their distance from it, and every other
     * candidate keeps its own. So the bar a correction must clear against keeping what was typed
     * (an unknown word's own score, or [Config.realWordMargin] over a dictionary word) is cleared
     * or not as before. What can change is which word holds that score and how far the next one
     * trails it, and [pickAutoCorrection] judges the new order: the lead over the runner-up
     * ([Config.autoMargin]), the cost the lead allows, and whether the word now on top is one
     * edit or one slip away ([isOneEdit], [oneSlipWord]). That is how "для партнеро" becomes
     * "партнеров": without the endings its two forms are a close call and the typo stays.
     *
     * Tried and dropped in the review of #426 (evals with the word before): deciding whether to
     * correct on the scores without the endings, and only then which form to put in, lost that
     * case and wrongly changed more real words (en 3.6% -> 4.1%); never lifting the winner above
     * its own score cut rare-word harm (ru 10.3% -> 9.4%) but fixed fewer typos (he 80.1% ->
     * 79.4%, fewer in the simulator too); leaving out words of one or two letters, whose ending is
     * the whole word, wrongly changed more real words (en 3.6% -> 3.9%); leaving out the sentence
     * start broke more glued pairs typed with a slip (ru wrong 12.0% -> 12.2%).
     */
    private fun byWordBefore(candidates: Collection<Suggestion>, context: Int?, typed: String): Collection<Suggestion> {
        val model = bigrams ?: return candidates
        if (context == null) return candidates
        val words = candidates.filter { it.kind != Kind.SPLIT }
        if (words.size < 2) return candidates
        val top = words.maxBy { it.score }
        val distance = distanceOf(top, typed)
        val close = words.filter { abs(distanceOf(it, typed) - distance) <= SAME_DISTANCE }
        if (close.size < 2) return candidates
        val moved = close.map { s -> s.copy(score = s.score + endingShift(model, context, s.text)) }
        val winner = moved.maxBy { it.score }
        val level = top.score - winner.score
        val closeTexts = close.mapTo(HashSet()) { it.text }
        // The winner takes the best score exactly, not as a sum that may drift from it.
        return moved.map { if (it === winner) it.copy(score = top.score) else it.copy(score = it.score + level) } +
            candidates.filter { it.text !in closeTexts }
    }

    /**
     * What the ending of [word] adds to its score after [context] ([BigramModel.formLogProb] over
     * [BigramModel.logProb] for a dictionary word; [BigramModel.endingLogRatio] for any other, a
     * learned word say, which no pair data scores in context).
     */
    private fun endingShift(model: BigramModel, context: Int, word: String): Double =
        lexicon.rank(word)?.let { model.formLogProb(context, it) - model.logProb(context, it) }
            ?: model.endingLogRatio(context, word)

    /**
     * The candidate whose form the word before ([context]) asks for in place of [pick], the
     * correction of [typed] (#322); null when there is none. [candidates] are scored as before
     * [byWordBefore]. It is a word that reads what was typed ([readsTyped]), scores lower than
     * [pick], gains more than the pick from its ending after the word before ([endingShift], the
     * same quantity [byWordBefore] weighs: next to nothing for a pair the data has, whose count
     * already speaks), and leads the pick by [Config.formLead] once both are read in that context
     * ([formInContext]): the endings turn the order round clearly. A word that already scored
     * higher was passed over by other rules ([pickAutoCorrection]) and is left to them, and so is
     * a close call: there a whole slip fewer decides ("Карма", not "Карта", #247).
     *
     * "потемтит" after "Надо" (debug log 2026-12-12): the learned "потестим" (two near keys) led
     * "поместить" (one more key and a lost "ь") by 2.2 and replaced the typo. After "надо" a word
     * in "ть" is ten times as likely as after any word, one in "им" a tenth as likely ([Endings]),
     * but the two are a whole slip apart, so [byWordBefore] never weighed them against each other;
     * a learned word scores the same after any word. Nothing here knows a language or a word list:
     * whatever the pair data shows after "to" or "צריך" counts the same way. The endings are too
     * coarse to put the other word in ([byWordBefore] tells why), so the typed word stays and that
     * word leads the strip. A fix the user has made by hand is trusted, and a word the user never
     * wants suggested or a rude one ([withheld], #45, #907) asks for nothing: the strip could not show it.
     * [truncated] is as for [pickAutoCorrection]: whether a lost last letter may be read at all.
     */
    private fun formAskedFor(
        pick: String,
        candidates: Collection<Suggestion>,
        context: Int?,
        typed: String,
        truncated: Boolean,
    ): Suggestion? {
        val model = bigrams ?: return null
        if (context == null || trustedFix(typed, pick)) return null
        val words = candidates.filter { it.kind != Kind.SPLIT }
        val chosen = words.firstOrNull { it.text == pick } ?: return null
        val chosenShift = endingShift(model, context, pick)
        val chosenInContext = formInContext(model, context, chosen)
        return words.asSequence()
            .filter { it.score < chosen.score && readsTyped(it, typed, truncated) && !isSameWord(it, chosen, words) }
            .filter { !withheld(it.text, typed) }
            .filter { endingShift(model, context, it.text) > chosenShift }
            .map { it to formInContext(model, context, it) }
            .filter { (_, inContext) -> inContext - chosenInContext >= config.formLead }
            .maxByOrNull { (_, inContext) -> inContext }?.first
    }

    /**
     * The score of [s] with its form weighed after [context] ([endingShift]). A learned word scores
     * the same after every word, so it is first read as the pair data reads any word it never saw
     * there ([BigramModel.unseenLogWeight]), as [BigramModel.formLogProb] reads a dictionary word
     * with no pair there.
     */
    private fun formInContext(model: BigramModel, context: Int, s: Suggestion): Double {
        // All of the unseen share, not [Config.unseenContextWeight] of it as for an unknown typed
        // word: that one may be no word at all, a learned word is a real one the pairs never saw.
        val unseen = if (userWords.holds(s.text) && !lexicon.contains(s.text)) model.unseenLogWeight(context) else 0.0
        return s.score + unseen + endingShift(model, context, s.text)
    }

    /**
     * Whether [s] may stand for what was [typed] as one whole word ([pickAutoCorrection]): a
     * correction, or with [truncated] (an unknown typed word) a word whose last letter was lost: a
     * [Kind.COMPLETION] one letter longer than a typed word of [MIN_TRUNCATED] letters or more
     * ("делат" may be "делать"). A longer completion is a word still being typed.
     */
    private fun readsTyped(s: Suggestion, typed: String, truncated: Boolean): Boolean =
        s.kind == Kind.CORRECTION ||
            (truncated && typed.length >= MIN_TRUNCATED && s.kind == Kind.COMPLETION && s.text.length == typed.length + 1)

    /**
     * Typing cost of [s] for what was [typed] counting each letter past its end as a press that never
     * registered ([Config.missCost]): a completion's cost covers only the letters typed.
     */
    private fun distanceOf(s: Suggestion, typed: String): Double =
        if (s.kind != Kind.COMPLETION) s.cost else s.cost + config.missCost * maxOf(0, s.text.length - typed.length)

    /** Log-probability of the rarest dictionary word: a word the dictionary lacks is rarer still. */
    private val floorLogProb: Double = if (lexicon.size == 0) UNKNOWN_WORD_SCORE else lexicon.floorLogProb

    /**
     * The dictionary word one slip away from the unknown word [typed] ([isOneSlip]) that leads every
     * other such word by [Config.oneSlipLead]; null when there is none (#197). [ranked] is best first.
     */
    private fun oneSlipWord(typed: String, ranked: List<Suggestion>): Suggestion? {
        val slips = ranked.filter {
            it.kind == Kind.CORRECTION && it.cost <= config.oneSlipCost && lexicon.contains(it.text) &&
                isOneSlip(typed, it.text) && !changesPrefix(typed, it.text)
        }
        val best = slips.firstOrNull() ?: return null
        val next = slips.firstOrNull { spellingKey(it.text) != spellingKey(best.text) }
        return best.takeIf { next == null || best.score - next.score >= config.oneSlipLead }
    }

    /**
     * The corrections of [ranked] (best first) that are only the start of a word still being typed:
     * a [Kind.COMPLETION] that starts with the correction scores higher and reads the typed letters
     * at no more cost (#472). Against another word of the typed length, needing fewer slips gives
     * such a correction no wider margin than [Config.autoMargin] ([fewerSlipsReading],
     * [sameLengthMargin]): beyond a near tie it needs the lead any correction needs. The touches
     * that make it cheap make the likelier word just as cheap, and that word is the one they point to.
     *
     * "ьоль" (#472), the ь hit towards т: "толь" (a rare word, 40 times in the list) cost 0.36 as
     * "только" did, which led every reading by far but is no whole word for the typed letters;
     * "боль" (б for ь) cost 1.43 and led "толь" by 2.7. Needing a slip fewer, "толь" won over the
     * wider margin of #466 ([sameLengthMargin], 5 per slip) and replaced the word, though it was
     * never in the strip.
     *
     * Only that margin: most words start some likelier longer word. Denying such a word every
     * close call and the cap of a word one slip away ([oneSlipWord]) left real fixes as typed in
     * the corrector eval ("impott" -> "import", "snif" -> "sniff"), and the wider margin against
     * a word that drops or adds a letter too ([closeMargin], #444) put in "мог" for "мррг" ("морг").
     */
    private fun completionPrefixes(ranked: List<Suggestion>): Set<String> {
        val completions = ArrayList<Suggestion>()
        val out = HashSet<String>()
        for (s in ranked) {
            if (s.kind == Kind.COMPLETION) completions += s
            else if (s.kind == Kind.CORRECTION && completions.any { c ->
                    c.score > s.score && c.text.length > s.text.length && c.text.startsWith(s.text) && c.cost <= s.cost + COST_EPSILON
                }) out += s.text
        }
        return out
    }

    /**
     * The dictionary words one spelling slip from [typed] ([SpellingSlips], #497): [typed] with one
     * letter put back for the one its writer wrote by sound, each at its typing cost with the
     * spelling channel ([Typing] with the slips; [touches] as typed). A word [ranked] already has is
     * given again with the lower cost and its score raised by as much (the word before weighed in on
     * it as on any word there); one the slip does not make cheaper is left out, and so is a word the
     * user never wants suggested or a rude one ([withheld], #45, #907).
     *
     * The keys alone ([Config.farSubCost], [byKeyDistance]) cost "дизайнер" for "дезайнер" 2.5, and 3.6
     * by distance: е and и are two rows apart. The letter model scored the typed word higher, so the
     * typo stayed, and the strip ranked the word below rarer ones nearer by keys. A slip of spelling
     * knows no distance, and a clean tap on the key typed is no evidence against it.
     *
     * Only one slip, a letter for a letter: the search keeps costing every word by the keys, so the
     * slips cost no search time and change no other word's cost.
     */
    private fun spellingSlipWords(
        typed: String,
        touches: List<Touch?>?,
        ranked: List<Suggestion>,
        lp: (Int) -> Double,
        bonus: (String) -> Double,
    ): List<Suggestion> {
        val typing by lazy { Typing(typed, touches?.takeIf { it.size == typed.length }, slips = spellingSlips) }
        val byText = ranked.associateBy { it.text }
        val out = LinkedHashMap<String, Suggestion>()
        for (i in typed.indices) {
            for ((meant, _) in spellingSlips.meantFor(typed[i], typed.getOrNull(i - 1))) {
                val word = typed.substring(0, i) + meant + typed.substring(i + 1)
                if (word in out) continue
                val id = lexicon.rank(word) ?: continue
                if (hyphens.isDominated(word) || withheld(word, typed)) continue
                val cost = weightedCost(word, typing)
                val old = byText[word]
                out[word] = when {
                    old == null -> Suggestion(word, lp(id) - config.alpha * cost + bonus(word), cost, Kind.CORRECTION)
                    old.kind != Kind.CORRECTION || cost >= old.cost - COST_EPSILON -> continue
                    else -> old.copy(score = old.score + config.alpha * (old.cost - cost), cost = cost)
                }
            }
        }
        return out.values.toList()
    }

    /**
     * The dictionary words two spelling slips from the long unknown word [typed] (#1074), at the slips' cost: "interstellar" for
     * "interstaller", two far keys, costs more than the search goes. Only offered: no pick sees them. [ranked]: what is found already.
     */
    private fun twoSpellingSlipWords(
        typed: String,
        touches: List<Touch?>?,
        ranked: List<Suggestion>,
        lp: (Int) -> Double,
        bonus: (String) -> Double,
    ): List<Suggestion> {
        if (typed.length < MIN_TWO_SLIPS || spellingSlips.isEmpty) return emptyList()
        val meant = typed.indices.map { i -> spellingSlips.meantFor(typed[i], typed.getOrNull(i - 1)) }
        val typing by lazy { Typing(typed, touches?.takeIf { it.size == typed.length }, slips = spellingSlips) }
        val letters = StringBuilder(typed)
        val out = LinkedHashMap<String, Suggestion>()
        for (i in typed.indices) for ((first, _) in meant[i]) {
            letters[i] = first
            for (j in i + 1 until typed.length) {
                for ((second, _) in meant[j]) {
                    letters[j] = second
                    val word = letters.toString()
                    val id = lexicon.rank(word) ?: continue
                    if (word in out || ranked.any { it.text == word } || hyphens.isDominated(word)) continue
                    val cost = weightedCost(word, typing)
                    out[word] = Suggestion(word, lp(id) - config.alpha * cost + bonus(word), cost, Kind.CORRECTION)
                }
                letters[j] = typed[j]
            }
            letters[i] = typed[i]
        }
        return out.values.toList()
    }

    /**
     * The [COMMON_WORDS] of the typed length one letter from [typed], a dictionary word typed
     * ([oneEditWords]), that the search
     * left out ([found] lacks them) because that one letter, on a far key, costs more than the
     * search's [maxCost] (#571). Each is at its own typing cost, at most [Config.farSubCost], and
     * scored as the search scores a word ([lp] in context, [bonus] the user's). Only for a word the
     * search's budget is under [Config.farSubCost] for (three letters, [maxCostFor]), from
     * [MIN_ONE_SLIP] letters up.
     *
     * "yon" after "see" (debug log 2026-12-18): "you" is n for u, keys two rows apart, 2.5; the search
     * stops a three-letter word at 2.0, so "you" was never a candidate, while "Tom", two near keys
     * (2.0), was, and replaced the word. These words are only offered and weighed against a
     * correction two edits away ([nearerReading]); like any far-key word ([byKeyDistance]) they never go
     * in on their own past the search's budget.
     */
    private fun farSubstitutions(
        typed: String,
        typing: Typing,
        maxCost: Double,
        found: Map<String, Suggestion>,
        lp: (Int) -> Double,
        bonus: (String) -> Double,
    ): List<Suggestion> {
        if (maxCost >= config.farSubCost || typed.length < MIN_ONE_SLIP) return emptyList()
        return oneEditWords(typed).mapNotNull { id ->
            val word = lexicon.word(id)
            if (id >= COMMON_WORDS || word.length != typed.length || word in found || hyphens.isDominated(word)) return@mapNotNull null
            val cost = weightedCost(word, typing)
            if (cost <= maxCost || cost > config.farSubCost + COST_EPSILON) return@mapNotNull null
            Suggestion(word, lp(id) - config.alpha * cost + bonus(word), cost, Kind.CORRECTION)
        }.sortedByDescending { it.score }
    }

    /**
     * The word one spelling slip from the unknown word [typed] ([spellingSlipWords]) that replaces it
     * on its own (#497); null when there is none. [slipped] are those words, [pool] every reading
     * with them at the slip's cost, best first; [keepScore] is what keeping the typed word scores.
     *
     * A first, careful policy (the review of #497): the word must lead the readings that may stand
     * for what was typed ([readsTyped], a split included) and keeping the typed word by
     * [Config.spellingSlipLead], be one of the [COMMON_WORDS] (a slip of spelling turns a word into
     * a well-known one, not into a rare one that happens to be a vowel away), and the typed word must
     * have [MIN_SPELLING_SLIP] letters or more. Its cost is the slip's: [byKeyDistance] does not put
     * the keys' distance back on it. The caller asks only where the keys alone keep the typed word
     * (a word they put in stays theirs: "адвокато" after "без" is "адвокатов", a lost last letter,
     * though "адвоката" is one slip away too), and leaves out a likely name, a Latin word after
     * another script, and a word the user has fixed by hand; a word known as typed never gets here.
     */
    private fun spellingSlipPick(typed: String, slipped: List<Suggestion>, pool: List<Suggestion>, keepScore: Double, rareOk: Boolean = false, unknownScore: Double? = null): Suggestion? {
        if (slipped.isEmpty() || typed.length < MIN_SPELLING_SLIP) return null
        val eligible = pool.filter { it.kind == Kind.SPLIT || readsTyped(it, typed, truncated = true) }
        val top = eligible.firstOrNull() ?: return null
        if (slipped.none { it === top }) return null
        if (rareOk && unknownScore != null && isClearSoundAlike(typed, top, eligible, unknownScore)) return top
        // A rarer word only in a long word that is no missing form ([rareOk]), for a slip in the stem:
        // in the ending the typed word is often another form the dictionary lacks (#803).
        val common = isCommon(top.text)
        if (!common && (!rareOk || typed.length < (config.spellingSlipRareLength ?: rareSpellingSlipLength))) return null
        if (!common && (typed.indices.firstOrNull { it >= top.text.length || typed[it] != top.text[it] } ?: typed.length) >= typed.length - config.spellingSlipRareEnding) return null
        val next = eligible.firstOrNull { !isSameWord(it, top, eligible) }
        val lead = top.score - maxOf(next?.score ?: Double.NEGATIVE_INFINITY, keepScore)
        return top.takeIf { lead >= if (common) config.spellingSlipLead else config.spellingSlipRareLead }
    }

    /**
     * Whether [top], one vowel written for another by its sound ([SOUND_ALIKE_VOWELS]) in the stem of the unknown word [typed], is
     * its one clear reading (#1122): "ключивые" is "ключевые" and "дезайн" "дизайн". With such a slip the letters of [typed] still
     * read like a word, so its own score ([unknownScore]) may be a little higher; no other reading may be near ([SOUND_ALIKE_NEXT_LEAD]).
     * Only in a language where such slips are counted for rarer words too, and in a word shorter than [rareSpellingSlipLength]:
     * in a longer one the rarer words' rule of [spellingSlipPick] decides. The caller leaves out the real
     * words the dictionary lacks ([SpellingSlips.realWords]: "интраверт"), which tools/dict_paradigms finds with these same limits.
     */
    private fun isClearSoundAlike(typed: String, top: Suggestion, readings: List<Suggestion>, unknownScore: Double): Boolean {
        if (rareSpellingSlipLength == Int.MAX_VALUE || typed.length !in MIN_SOUND_ALIKE until rareSpellingSlipLength) return false
        if (top.text.length != typed.length) return false
        val at = typed.indices.singleOrNull { typed[it] != top.text[it] } ?: return false
        if (setOf(typed[at], top.text[at]) !in SOUND_ALIKE_VOWELS) return false
        val ending = SOUND_ALIKE_ENDING + if (typed.endsWith(REFLEXIVE)) REFLEXIVE.length else 0
        if (typed.length - 1 - at < ending || top.score - unknownScore < SOUND_ALIKE_TYPED_LEAD) return false
        val next = readings.firstOrNull { !isSameWord(it, top, readings) }
        return next == null || top.score - next.score >= SOUND_ALIKE_NEXT_LEAD
    }

    /**
     * The word one neighbouring key away ([isNeighbourSlips]) that replaces [typed], a word the
     * dictionary has only as a name ([ProperNouns.isName]) typed in lower case after a word of the
     * sentence; null when there is none (#464). [typedReal] is the name's score there, [pool] the
     * other readings, best first.
     *
     * The dictionary counts words in lower case, so a name makes its lower-case spelling a dictionary
     * word: "зоя" (the name Зоя) was kept after "Ну" by [Config.realWordMargin] as a word typed on
     * purpose, though "зря", one key away, scored higher there; the user fixed it by hand. Written
     * in lower case inside a sentence the name is no word as typed, so it is judged as the unknown
     * word one slip from a dictionary word is ([oneSlipWord], #197): the word one slip away must lead
     * every other such word by [Config.oneSlipLead] and win over every reading as any correction does
     * ([pickAutoCorrection]), against the name's own score plus [Config.nameSlipLead], not
     * [Config.realWordMargin]; the user's boldness lowers that bar but never below the name's own
     * score, as [scoresHigher] keeps it for any dictionary word. The letter model's reading of the typed word ([outOfDictionaryScore])
     * does not count: what it rates is the word's pieces, and the cap of #197 ([unknownWordCap]) would
     * put it below the name anyway. At a sentence's start, with a capital, or once the user has kept
     * or learned the lower-case word, or with "Capitalize names" off ([capitalizeNames]: every word
     * stays in the case typed, a name in lower case too), it is judged as any dictionary word, and so
     * is a word of one or two letters ([MIN_ONE_SLIP]): one slip from too many words ("mr" is not
     * "me"). The word one slip away must be an ordinary word: one only ever written as a name too is
     * no word in lower case either (German writes every noun with a capital: "ist aachen" is not
     * "ist Sachen").
     */
    private fun nameSlip(
        typed: String,
        pool: List<Suggestion>,
        typedReal: Double,
        maxCost: Double,
        boldness: Double,
        afterOtherScript: Boolean,
        farKeyDiscount: (Suggestion) -> Double,
    ): Pick? {
        if (typed.length < MIN_ONE_SLIP) return null
        val slip = oneSlipWord(typed, pool)?.takeIf { isNeighbourSlips(typed, it.text) && !properNouns.isName(it.text) } ?: return null
        val bar = typedReal + config.nameSlipLead - boldness / 2
        // The user's boldness lowers the bar, never below the name's own score: a word that scores
        // lower than the name is no fix however bold the setting ("to gary" is not "to vary").
        return pickAutoCorrection(typed, pool, maxCost, bar, afterOtherScript = afterOtherScript,
            farKeyDiscount = farKeyDiscount, typedFloor = typedReal)
            .takeIf { it.text == slip.text }
    }

    /**
     * Whether the one slip between [typed] and [word] ([isOneSlip]) falls in a letter of an attached
     * prefix ([wordPrefixes]): Hebrew "ישוסף" and "משוסף" are two forms, not a typo and its word (#108).
     */
    private fun changesPrefix(typed: String, word: String): Boolean {
        val i = typed.indices.firstOrNull { typed[it] != word[it] } ?: typed.length
        return wordPrefixes.any { it.length == i + 1 && (typed.startsWith(it) || word.startsWith(it)) }
    }

    /**
     * The most the unknown word [typed] may score, without context, as a word the dictionary lacks
     * when the dictionary word [neighbour] is one slip away from it (#197).
     *
     * The letter model scores how word-like a string is, and a string one letter off a real word is
     * built from that word's pieces: "мегала" ("мега-", "-ала") scored as more likely than "мешала"
     * itself, one key away, so the typo stayed. But the dictionary is a frequency list cut at a
     * minimum count: a word it lacks is rarer than its rarest word ([floorLogProb]), and rarer still
     * when it looks less like a word than its neighbour does.
     */
    private fun unknownWordCap(typed: String, neighbour: Suggestion): Double {
        val model = charModel ?: return floorLogProb
        return floorLogProb + minOf(0.0, model.logProb(typed) - model.logProb(neighbour.text))
    }

    /**
     * What the word before takes off [unknownWordCap] for the unknown word [typed] one slip away
     * from [neighbour]; [unseenAfter] is the log share of words never seen after the word before.
     * Usually [Config.unseenContextWeight] of it, as for any unknown word. When the slip is one of
     * two identical letters typed once ([isDoubledLetterTypedOnce], #403: "корекция" for
     * "коррекция"), all of it: the cap stands for the rarest dictionary word, which the context
     * scores as it scores [neighbour] when the two were never seen together, so a word before no
     * longer keeps the typo the word alone has corrected. In the context eval (#403) this moves no
     * figure; all of it for every slip fixed 0.1 points more non-word typos in context but changed
     * 0.5 (ru) to 1.0 (en) points more rare words.
     */
    private fun unseenCap(typed: String, neighbour: String, unseenAfter: Double): Double =
        if (isDoubledLetterTypedOnce(typed, neighbour)) unseenAfter else config.unseenContextWeight * unseenAfter

    /**
     * What a touch near the edge of its key takes off [unknownWordCap] for the unknown word [typed] (#570). The cap
     * lets a rare word win only when it is about 15 times as common as the rarest one, so "паскают" stayed even with
     * the "с" hit at the border to "ч" ("пачкают"). Such a touch says little about which of the two keys was meant, and a
     * dictionary word one key away is then far likelier than a word no dictionary has. Only where every letter
     * was typed by touch ([touched]) and the slips are next keys at no more than [Config.edgeSlipCost].
     */
    private fun edgeDoubt(typed: String, neighbour: Suggestion, touched: Boolean): Double =
        if (touched && neighbour.cost <= config.edgeSlipCost && isNeighbourSlips(typed, neighbour.text)) config.edgeSlipDoubt else 0.0

    /** A word read as a doubled letter typed once ([doubled]) and the [readings] that step aside for it ([firstLetterOut]). */
    private class FirstLetterOut(val doubled: Suggestion, val readings: Set<String>)

    /**
     * The readings of the unknown word [typed] that leave its first letter out of the word, when a
     * word reads every letter typed with one of two identical letters typed once
     * ([isDoubledLetterTypedOnce]) and needs at least [Config.closeCallSlip] fewer slips (#490);
     * null otherwise. [ranked] is best first.
     *
     * "Востанови" at a sentence start became "Останови" (the first letter read as an extra key,
     * 2.2), though "Восстанови" (a с typed once, 1.0) was meant: "Останови" is far more common
     * there, and "Восстанови" was never seen after a sentence start. A letter typed before the
     * first one is a rare slip; a doubled letter typed once is one of the most common. So the word
     * with the first letter left out never goes in over it, however frequent: it steps aside, and
     * so does the same word after the first letter read as a word of its own ("В останови") when
     * the word pair data never has the two together. A pair it has ("a count" for "acount") is a
     * missed space as likely as a doubled letter, and stays a reading.
     *
     * The doubled-letter word must still win over keeping the typed word as any correction does
     * ([pickAutoCorrection], the cap of #197): a word too rare for that ("Восстанови") leaves the
     * typed word as it is, the doubled-letter word first in the strip ([ahead]). A fix the user has
     * made by hand more than once still goes in.
     */
    private fun firstLetterOut(typed: String, ranked: List<Suggestion>): FirstLetterOut? {
        if (typed.length < MIN_ONE_SLIP) return null
        val rest = typed.substring(1)
        val dropped = ranked.firstOrNull { it.kind == Kind.CORRECTION && it.text == rest } ?: return null
        // A Never suggest word (#45) or a rude one (#907) never goes in, so it does not make another reading step aside.
        val doubled = ranked.firstOrNull {
            it.kind == Kind.CORRECTION && isDoubledLetterTypedOnce(typed, it.text) && !withheld(it.text, typed)
        } ?: return null
        if (slipsOf(dropped) - slipsOf(doubled) < config.closeCallSlip) return null
        if (trustedFix(typed, dropped.text)) return null
        val split = "${typed[0]} $rest"
        val trustedSplit = trustedFix(typed, split)
        val unpaired = ranked.any { it.kind == Kind.SPLIT && it.text == split } && !isPair(typed.substring(0, 1), rest) && !trustedSplit
        return FirstLetterOut(doubled, if (unpaired) setOf(dropped.text, split) else setOf(dropped.text))
    }

    /** Whether the word pair data has [left] followed by [right], both dictionary words. */
    private fun isPair(left: String, right: String): Boolean {
        val leftId = lexicon.rank(left) ?: return false
        val rightId = lexicon.rank(right) ?: return false
        return bigrams?.hasPair(leftId, rightId) == true
    }

    /** [ranked] with [out]'s doubled-letter word moved up before the first reading that steps aside for it. */
    private fun ahead(ranked: List<Suggestion>, out: FirstLetterOut): List<Suggestion> {
        val at = ranked.indexOfFirst { it.text in out.readings }
        val doubledAt = ranked.indexOf(out.doubled)
        if (at < 0 || doubledAt < at) return ranked
        return ranked.take(at) + out.doubled + ranked.drop(at).filter { it !== out.doubled }
    }

    /**
     * The dictionary word one neighbouring key away from the typed rare dictionary word [typed] (rank
     * [id]) that is [Config.commonNeighbourRatio] times as common, and [Config.commonNeighbourContextRatio]
     * times as likely after the word before ([lp] is in context); the best one, if any (#244: "ага",
     * 80 times as common as "ана"). Context alone does not tell such pairs apart well: in the evals,
     * replacing the rare word on these grounds changed about as many correct words as it fixed typos
     * (in Hebrew more), so [commonPick] also asks for the user's own words, unless the typed word
     * is very rare ([veryRareSlip], #512).
     */
    private fun commonNeighbour(typed: String, id: Int, ranked: List<Suggestion>, lp: (Int) -> Double): Suggestion? {
        val typedLogProb = lexicon.logProb(id)
        val typedInContext = lp(id)
        return ranked.firstOrNull { s ->
            val other = if (s.kind == Kind.CORRECTION && s.cost <= config.oneSlipCost &&
                s.text.length == typed.length && isOneSlip(typed, s.text) &&
                // Its ё spelling is the same word, not a correction.
                spellingKey(s.text) != spellingKey(typed)) lexicon.rank(s.text) else null
            other != null && lexicon.logProb(other) - typedLogProb >= config.commonNeighbourRatio &&
                lp(other) - typedInContext >= config.commonNeighbourContextRatio
        }
    }

    /**
     * Whether the typed dictionary word [typed], with its [common] neighbour ([commonNeighbour]), is
     * so rare that the word before alone may decide for [common] (#512): it is rarer than
     * [Config.veryRareLogProb], has [MIN_VERY_RARE_LETTERS] letters or more (a shorter word is one
     * slip from many words), and [common] is [Config.veryRareContextRatio] times as likely after the
     * word before ([lp] is in context; where the pair data has neither word after it, that is how
     * much more common [common] is).
     */
    private fun veryRareSlip(typed: String, common: Suggestion, lp: (Int) -> Double): Boolean {
        val id = lexicon.rank(typed) ?: return false
        val other = lexicon.rank(common.text) ?: return false
        return letterCount(typed) >= MIN_VERY_RARE_LETTERS && rarerThan(typed, config.veryRareLogProb) &&
            lp(other) - lp(id) >= config.veryRareContextRatio
    }

    /** Whether the dictionary has [word] less often than [logProb] (log share of all words). */
    private fun rarerThan(word: String, logProb: Double): Boolean = lexicon.logProb(word)?.let { it < logProb } == true

    /**
     * Whether [typed] is [word] with one letter more, whose key is next to the key of neither letter beside it: a finger hits
     * a key twice or brushes the one beside it, so such a letter was meant (#788). Space is the key before and after a word:
     * "thank youn" is "thank you". In simulated typing of 809,000 sentences (ru, en, he) this put 15 more slips right in all
     * (2 fewer in Russian) and turned 64 fewer into yet another word.
     */
    private fun isFarExtraLetter(typed: String, word: String): Boolean {
        if (typed.length != word.length + 1) return false
        val extra = typed.indices.filter { typed.removeRange(it, it + 1) == word }
        return extra.isNotEmpty() && extra.none { i ->
            (i == 0 || i == typed.lastIndex) && (geometry.neighbourSpaceDistance(typed[i]) ?: Double.MAX_VALUE) <= NEAR_SPACE ||
            listOfNotNull(typed.getOrNull(i - 1), typed.getOrNull(i + 1)).any {
                it == typed[i] || (geometry.neighbourDistance(it, typed[i]) ?: 0.0) <= NEIGHBOUR_KEY_DISTANCE
            }
        }
    }

    /**
     * [common] ([commonNeighbour]) in place of the typed rare word [typed] when the user's own words
     * agree: they type [common] and have never written [typed] (#244). Otherwise [usual]. A
     * [veryRare] word ([veryRareSlip], #512) needs no words of the user's for [common], only that
     * the user has never written it.
     *
     * Either reason, the user's words or a [veryRare] word (the corpus and the word before), only
     * lowers the bar the typed word sets, to [common]'s own score: [common] must still win over
     * every other reading in [pool] as any correction does ([pickAutoCorrection]).
     * Another word as likely ("анна" for "ана" after "и") makes a close call the user settles.
     * A bold [boldness] lowers that bar by half. The gentle setting ([strength]) keeps the typed
     * word. Caution learned from undone fixes of other words does not end the rule: [common] must
     * then lead the typed word's own score [typedWordScore] by half of it, as a real word's fix in
     * context does ("таи" with no word before it is "там" for a user who types "там", #647).
     * A rare word that is [inPlace] in the sentence stays ("и др", #918), and [common] is only offered.
     */
    private fun commonPick(
        typed: String,
        common: Suggestion?,
        usual: Pick,
        pool: List<Suggestion>,
        maxCost: Double,
        boldness: Double,
        afterOtherScript: Boolean,
        farKeyDiscount: (Suggestion) -> Double,
        veryRare: Boolean,
        typedWordScore: Double,
        inPlace: Boolean,
    ): Pick {
        val me = habits
        if (usual.text != null || common == null) return usual
        if (me != null && me.wordCount(typed) > 0.0) return usual
        val userTypesCommon = me != null && me.wordCount(common.text) >= 1.0
        if (!userTypesCommon && !veryRare) return usual
        val learnedCaution = boldness < 0 && strength >= 0
        if (inPlace) return Pick(null, Kept.KNOWN)
        if (learnedCaution && common.score - typedWordScore < -boldness / 2) return Pick(null, Kept.TYPED)
        val bar = common.score - config.oovMargin - (if (learnedCaution) 0.0 else boldness) / 2
        val pick = pickAutoCorrection(typed, pool, maxCost, bar, afterOtherScript = afterOtherScript, farKeyDiscount = farKeyDiscount)
        return pick.takeIf { it.text == common.text } ?: Pick(null, pick.kept ?: usual.kept)
    }

    /**
     * [strip] (best first) with its best dictionary word one slip away from the unknown word
     * [typed] ([isOneSlip]: one letter typed in place of another, whatever the two keys, or one
     * left out) moved up to second place ([OFFERED_AT]), the last one the strip always shows, when
     * neither of the first two is such a word (#321). A far key costs [Config.farSubCost], so
     * "токен" for "токун" (у and е two keys apart) still ranks below a rarer word, completions and a
     * split that explain the keys more cheaply: it is offered, but it does not take the first place.
     */
    private fun withOneSlipWord(typed: String, strip: List<Suggestion>): List<Suggestion> {
        fun oneSlip(s: Suggestion) = s.kind != Kind.SPLIT && isOneSlip(typed, s.text) && lexicon.contains(s.text)
        if (strip.take(OFFERED_AT + 1).any(::oneSlip)) return strip
        val word = strip.firstOrNull(::oneSlip) ?: return strip
        return strip.take(OFFERED_AT) + word + strip.drop(OFFERED_AT).filter { it !== word }
    }

    /**
     * A very common half can lift a split above [typed] even when the other half is barely attested
     * ("זה חא", #397). For either kind of space error, trust a recorded pair. Otherwise check
     * each half separately and leave a doubtful split on the strip so a weaker correction cannot
     * take its place.
     *
     * A missed space after a prefix word (#369) may instead be a word the dictionary
     * lacks (Russian "под" and a verb, English "over" and a past tense), and a preposition followed
     * by a verb is hardly ever meant. A common pair ("не знал", "out of") still splits, and so does
     * one after a word of one letter ("в доме"), too often a word of its own to be read as a
     * prefix. A split the user has made by hand more than once is still made.
     *
     * A split with a word of two letters ([letterCount]) and no recorded pair must lead keeping the
     * typed word ([lead], over [Config.unknownWordLead]) by [Config.shortSplitLead] (#384): a long
     * word the dictionary lacks often ends in a short word (made-up "kormidanow" read as "kormidan
     * ow"). A word of one letter is left out ([MIN_SHORT_HALF]).
     *
     * Every split with no recorded pair and no word of one letter must also lead keeping the typed
     * word by [Config.unpairedSplitLead] (#551): a rare compound the dictionary lacks ("activewear") reads
     * as two common words that the pair data has never seen together, barely ahead of the word.
     * Without pair data there is no telling a recorded pair from another, and this is not asked.
     *
     * Whatever its lead, a split of a rare word and a word of two letters after it with no recorded
     * pair is only offered ([shortTail], #503): "долбоебиз" is no "долбоеб из". A word of two letters
     * first ("не хватало") and a word of one letter ("в доме") are not affected.
     */
    private fun splitPick(typed: String, text: String, lead: Double): Pick {
        val space = text.indexOf(' ')
        val left = text.substring(0, space)
        val right = text.substring(space + 1)
        // Of three words ([phraseReadings]), whose pairs the pair data has, [right] is the last two: no word, so only a clear lead counts.
        val leftId = lexicon.rank(left)
        val rightId = lexicon.rank(right)
        if (leftId != null && rightId != null && bigrams?.hasPair(leftId, rightId) == true) return Pick(text)
        val shortest = minOf(letterCount(left), letterCount(right))
        if (shortest in MIN_SHORT_HALF..MAX_SHORT_HALF && lead < config.shortSplitLead) return Pick(null, Kept.SHORT_SPLIT)
        if (bigrams != null && shortest >= MIN_SHORT_HALF && lead < config.unpairedSplitLead) return Pick(null, Kept.UNPAIRED_SPLIT)
        // Only a missed space can be a prefix, not a letter typed in place of the space. A split
        // with a slip in one half ([slipSplits]) is always a missed space.
        val letterForSpace = text.length == typed.length && typed.startsWith(left) && typed.endsWith(right)
        return refusedAtAnyLead(left, leftId, right, rightId, missedSpace = !letterForSpace)?.let { Pick(null, it) } ?: Pick(text)
    }

    /** Why a split with no recorded pair is not made whatever its lead ([splitPick]), or null: asked by [splitBack] too (#414). */
    private fun refusedAtAnyLead(left: String, leftId: Int?, right: String, rightId: Int?, missedSpace: Boolean = true): Kept? = when {
        weakSplitHalf(leftId) || weakSplitHalf(rightId) -> Kept.RARE_SPLIT
        shortTail(leftId, right) -> Kept.SHORT_TAIL
        missedSpace && left in prefixWordSet && rightId != null && right.length >= MIN_PREFIXED_REST -> Kept.PREFIXED
        else -> null
    }

    /** [gluedParticle]'s answer: what goes in, and the two words, which lead the strip. */
    private class GluedParticle(val pick: Pick, val split: Suggestion)

    /**
     * The one word that goes in for [picked], a split of [typed] at its last letter, where that letter is only a
     * slip of spelling the keys take ([SpellingSlips.forKeys]): "птици" after "на" is "птицы", not "птиц и" (#1019).
     * The word before favours "птиц" and gives the split that whole gain. In the dictionary's counts the words in
     * "-цы" with such a split stand 4275 times, the two words 32 times. "немеци" is still "немец и": there is no "немецы".
     */
    private fun notSplitBySlip(typed: String, picked: String?, ranked: List<Suggestion>): Pick? {
        if (picked == null || typed.length < 3 || picked != "${typed.dropLast(1)} ${typed.last()}") return null
        val meant = spellingSlips.forKeys.meantFor(typed.last(), typed[typed.length - 2]).map { typed.dropLast(1) + it.first }
        return ranked.firstOrNull { it.text in meant && lexicon.contains(it.text) }?.let { Pick(it.text) }
    }

    /**
     * Whether [typed] is a dictionary word with two keys swapped, where the first of them reads as a slip of spelling
     * the keys take after one letter: "чюь" is "чью", "ничюь" is "ничью" (#1025). The keys explain all of it, while
     * the slip needs a second error ("чуть"). Not where the slip alone gives a word.
     */
    private fun isSwapAtSlip(typed: String): Boolean {
        for (i in 1 until typed.length - 1) {
            val meant = spellingSlips.forKeys.meantAfter(typed[i], typed[i - 1])
            if (meant.isEmpty() || !lexicon.contains(typed.substring(0, i) + typed[i + 1] + typed[i] + typed.substring(i + 2))) continue
            if (meant.none { lexicon.contains(typed.substring(0, i) + it + typed.substring(i + 1)) }) return true
        }
        return false
    }

    /** What [particleWord] found: the hyphenated [word], and whether it is [sure] enough to go in. */
    private class ParticleWord(val word: Suggestion, val sure: Boolean)

    /**
     * The hyphenated word with a particle ([Hyphens]) that [typed], no dictionary word, means with a
     * letter lost or doubled (#895), where [picked] is about to go in. [scored]: the word as a candidate,
     * for one that is not among the [ranked]. Null when there is none, or another word goes in.
     *
     * "чтотто": the keys read two words, "что то", which typed apart are "что-то" as well. "какт" with
     * its last letter lost: the keys read "как" and drop the "т", but in the dictionary's counts "как-то"
     * is meant 30 times for one of any other word (#895: "гдет" 44, "когдат" and "кудат" over 700). Not
     * where the letter left over is a neighbour of the one before it: "чтот" is "что" with a key
     * brushed 6 times for one "что-то", "ктот" about as often either. There the word is only offered.
     *
     * A word that mostly stands alone but goes with the particle at times is only offered too ("почемут", #1018).
     */
    private fun particleWord(typed: String, picked: String?, ranked: List<Suggestion>, scored: (String) -> Suggestion): ParticleWord? {
        fun found(word: String) = ranked.firstOrNull { it.text == word } ?: scored(word)
        val lower = typed.lower()
        // The particle's first letter doubled (#1018): the same word as with the letter once, unless another word goes in.
        hyphens.ofJoinedDoubled(lower)?.takeUnless { withheld(it, typed) }
            ?.takeIf { picked == null || picked.replace(' ', '-') == it }?.let { return ParticleWord(found(it), sure = true) }
        if (picked != null && ' ' in picked) {
            val parts = picked.split(' ')
            val word = hyphens.ofParts(parts)?.takeIf { hyphens.isParticleForm(parts) && !withheld(it, typed) } ?: return null
            return ParticleWord(found(word), sure = true)
        }
        val word = hyphens.ofJoinedCut(lower)?.takeUnless { withheld(it, typed) } ?: return null
        val base = word.substringBefore('-')
        if (picked != null && picked != base) return null
        // "почемут": "почему" goes in, with "почему-то" second (#1018).
        if (!hyphens.isOftenWithParticle(base)) return if (picked == null) null else ParticleWord(found(word), sure = false)
        val brushed = (geometry.neighbourDistance(base.last(), lower[base.length]) ?: Double.MAX_VALUE) <= NEIGHBOUR_KEY_DISTANCE
        return ParticleWord(found(word), sure = !brushed)
    }

    /**
     * [typed] is a word with a one-letter particle glued on ([gluedParticles], "ктож" is "кто ж") and
     * [picked], the word about to go in, drops that letter ("кто") or reads it as another key ("яд" for
     * "яж") (#885). Where the word pair data has the word with the particle, the two words go in, over a
     * word with another last letter only within [GLUED_OTHER_KEY_LEAD] of it ("наб" is "над", not "на б").
     * Where it does not, one of the [GLUED_WORDS] most common words is left as typed instead of losing
     * the letter, unless the finger may have touched two keys at once ("опятьб": "б" is next to "ь"). A
     * last key hit near its edge ([touch]) is a slip: null, and [picked] goes in as before.
     */
    private fun gluedParticle(typed: String, picked: Suggestion, touch: Touch?, context: Int?): GluedParticle? {
        val particle = typed.last()
        if (particle !in gluedParticles || typed.length < 2 || particle in picked.text.drop(typed.length - 1)) return null
        if (touch != null && maxOf(abs(touch.dx), abs(touch.dy)) >= SLIPPED_TOUCH) return null
        val stem = typed.dropLast(1)
        val dropped = spellingKey(picked.text) == spellingKey(stem)
        // The word before the particle: as typed, or with the one slip that [picked] puts right in it.
        val word = when {
            dropped -> picked.text
            lexicon.contains(stem) -> stem
            picked.text.length == stem.length && isOneSlip(stem, picked.text) -> picked.text
            else -> return null
        }
        val right = particle.toString()
        val id = lexicon.rank(word) ?: return null
        val split = split(word, right, splitLogProb(context, word, right) ?: return null, config.splitCost)
        val paired = lexicon.rank(right)?.let { bigrams?.hasPair(id, it) } == true
        return when {
            paired && (word == picked.text || picked.score - split.score <= GLUED_OTHER_KEY_LEAD) -> GluedParticle(Pick(split.text), split)
            dropped && picked.cost >= config.extraCost && id < GLUED_WORDS -> GluedParticle(Pick(null, Kept.OFFERED), split)
            else -> null
        }
    }

    /**
     * [typed] is a word of one letter glued onto the next word ("алучше" is "а лучше"), and [picked], the word about
     * to go in, drops that letter ("лучше"): the front twin of [gluedParticle] (#1002). Where the word pair data has
     * the two words, they go in; where it does not, the typed word stays, with the two words first on the strip.
     *
     * The letter still goes as a stray press where it is next to the first key of the word or the same key ("имне"),
     * where it was hit near its edge ([touch]), and where [picked] leads the two words by more than
     * [GLUED_FIRST_LEAD]. Only one of the [GLUED_FIRST_WORDS] most common words of the language counts, so a single
     * letter the word list has as an abbreviation does not. Only in a language whose short words are typed onto their
     * neighbours ([gluedParticles], Russian): in Hebrew such a letter is a prefix, and in English "a" and "i" were
     * dropped 13 times in 980 glued pairs of running text, too few for the stray letters that would then stay.
     *
     * A form the dictionary lacks ("линуксах", [generatedForms]) has no pairs. How common its ending is after the letter
     * tells there (#1116): the two words go in where it is clearly more common than elsewhere ([GLUED_FORM_FIT], "в линуксах"),
     * are only offered where it is a little more common, and the letter goes as before where it is not.
     */
    private fun gluedFirstWord(typed: String, picked: Suggestion, touch: Touch?, context: Int?): GluedParticle? {
        if (gluedParticles.isEmpty() || typed.length < 3 || picked.kind != Kind.CORRECTION) return null
        if (spellingKey(picked.text) != spellingKey(typed.substring(1))) return null
        val left = typed.take(1)
        val leftId = lexicon.rank(left)?.takeIf { it < GLUED_FIRST_WORDS } ?: return null
        if (typed[1] == typed[0] || (geometry.neighbourDistance(typed[1], typed[0]) ?: Double.MAX_VALUE) <= NEIGHBOUR_KEY_DISTANCE) return null
        if (touch != null && maxOf(abs(touch.dx), abs(touch.dy)) >= SLIPPED_TOUCH) return null
        val rightId = lexicon.rank(picked.text)
        if (rightId == null) {
            val fit = bigrams?.endingLogRatio(leftId, picked.text)?.takeIf { it > 0.0 } ?: return null
            // The same reading of the word, with a missed space in the place of the stray letter.
            val score = picked.score + config.alpha * (picked.cost - config.splitCost)
            val split = Suggestion("$left ${picked.text}", score, config.splitCost, Kind.SPLIT)
            return GluedParticle(if (fit >= GLUED_FORM_FIT) Pick(split.text) else Pick(null, Kept.OFFERED), split)
        }
        val split = split(left, picked.text, splitLogProb(context, left, picked.text) ?: return null, config.splitCost)
        if (picked.score - split.score > GLUED_FIRST_LEAD) return null
        return GluedParticle(if (bigrams?.hasPair(leftId, rightId) == true) Pick(split.text) else Pick(null, Kept.OFFERED), split)
    }

    /**
     * Whether a split reads a rare dictionary word (rank [leftId], below [Config.shortTailLogProb])
     * and a word of two letters [right] after it (#503). [splitPick] asks this only when the word pair
     * data lacks the pair; a split the user has made by hand never gets here. A word known only to
     * the user has no corpus count and is the user's own evidence.
     */
    private fun shortTail(leftId: Int?, right: String): Boolean {
        if (leftId == null || letterCount(right) !in MIN_SHORT_HALF..MAX_SHORT_HALF) return false
        return lexicon.logProb(leftId) < config.shortTailLogProb
    }

    /**
     * A rare word can still be distinctive. "пианистка" is far more likely as a dictionary word
     * than its letter patterns alone predict. For "חא" the letters are about 23 times as likely
     * as the word. Without a letter model use just the frequency floor.
     */
    private fun weakSplitHalf(id: Int?): Boolean {
        if (id == null) return false // A word known only to the user has no corpus count.
        val frequency = lexicon.logProb(id)
        if (frequency >= config.minSplitLogProb) return false
        return charModel == null || frequency <= charModel.logProb(lexicon.word(id))
    }

    /**
     * Whether [typed] (in the case typed) looks like a name or an acronym:
     * all capitals (two letters or more), or a capital first letter after a word of the sentence
     * (not at its start, [BigramModel.START], where every word has one) (#108).
     */
    private fun looksLikeName(typed: String, previous: String?): Boolean {
        if (isAcronym(typed)) return true
        // Where nouns have a capital it tells a name only of a word the list marks as one ([ProperNouns.isCapitalOnly]).
        if (nounRules?.capitals == true && !properNouns.isCapitalOnly(typed)) return false
        return typed.firstOrNull(Char::isLetter)?.isUpperCase() == true && previous != BigramModel.START
    }

    /**
     * Whether [word] (lower case) is a particle of a foreign name ([NAME_PARTICLES]) typed after a name: "де" after
     * "Шарль" is not a slip of "же", however often the user writes "же" (#899). A name is a word the dictionary lacks,
     * one it has only as a name, one of its names typed with a capital ("Вера"), or another particle ("де ла"). After
     * any other word the particle is judged as before ("так де" is "так же").
     */
    private fun isNameParticle(word: String, previous: String?): Boolean {
        if (word !in NAME_PARTICLES || previous == null || previous == BigramModel.START || previous.none(Char::isLetter)) return false
        val before = previous.lower()
        return !lexicon.contains(before) || properNouns.isName(before) || (before in NAME_PARTICLES && before != "да") ||
            (previous.first().isUpperCase() && properNouns.lookup(before) != null)
    }

    /**
     * Whether [previous], the word before [typed] in its sentence, is a name nobody knows, a first name say (#1261): an
     * unknown word with a capital, in no list of names either ("Вове ^"), in the letters of [typed]. Where it stands in the sentence does not matter: a capital
     * at its start tells nothing, but "Привет" is a known word, and an unknown one still stands there as it was typed.
     */
    private fun isUnknownName(previous: String?, typed: String): Boolean =
        previous != null && previous != BigramModel.START && previous.count(Char::isLetter) >= 2 && previous.first().isUpperCase() &&
            !isAcronym(previous) && Character.UnicodeScript.of(previous.first().code) == Character.UnicodeScript.of(typed.first(Char::isLetter).code) &&
            !isKnown(previous) && properNouns.lookup(previous) == null && !properNouns.isCapitalOnly(previous)

    /**
     * Whether [typed], a word in capitals, is one of a text written in capitals and not an acronym (#1262): the word before
     * is in capitals too, an ordinary word of two letters or more, and [typed] has at least [Config.minLettersInCapitals]
     * letters. A word of one letter tells nothing: "I" always has its capital, and "Я" has it at the start of a sentence. So a
     * typo right after one stays ("Я ПРИВКТ"), as does one in the first word of the text. Nor does a word that is an abbreviation
     * too ("US", "IT", "ВОЗ") tell anything: it is written so in any text.
     */
    private fun isInCapitals(typed: String, previous: String?): Boolean =
        typed.count(Char::isLetter) >= config.minLettersInCapitals && previous != null && previous != BigramModel.START &&
            isAcronym(previous) && isOrdinaryWord(previous) && abbreviations.lookup(previous)?.let { isAcronym(it.form) } != true

    /**
     * [decided] for the typed word [typed] ([lower] in lower case), unless it looks like an acronym
     * or a name ([looksLikeName], #108): then the typed word stays, and the correction is only
     * offered ([Kept.NAME]). An acronym ("GOP") always stays. A likely name stays unless the typo is
     * obvious: it is no dictionary word ([unknown]), the correction is one edit away ([isOneEdit]),
     * and it leads the next different candidate and keeping the typed word by [Config.nameLead].
     * A name the list keeps out as a slip ([ProperNouns.isCapitalOnly], #743) is no obvious typo
     * where the user's own Shift ([ownCapital]) typed its capital, its other letters in lower case:
     * nobody presses Shift by a slip. A fix the user has made by hand more than once is still made.
     * Two things the word before tells: an unknown word right after an unknown name ([isUnknownName]) is the rest of that
     * name, however obvious the typo looks, unless the correction is a name of the list (#1261); and a word in a text
     * written in capitals ([isInCapitals]) is no acronym, so an obvious typo in it is put right (#1262).
     */
    private fun keepName(
        typed: String,
        lower: String,
        previous: String?,
        decided: Pick,
        unknown: Boolean,
        ranked: List<Suggestion>,
        typedScore: Double,
        boldness: Double,
        ownCapital: Boolean,
        said: String?,
    ): Pick {
        val text = decided.text ?: return decided
        if (!looksLikeName(typed, previous) || trustedFix(lower, text)) return decided
        val acronym = isAcronym(typed) && !isInCapitals(typed, previous)
        if (!acronym && unknown && said == null && isUnknownName(previous, typed) && properNouns.lookup(text) == null) return Pick(null, Kept.NAME)
        val ownName = ownCapital && !isAcronym(typed) && typed.drop(1).none(Char::isUpperCase) && properNouns.isCapitalOnly(lower)
        if (acronym || ownName || !unknown || !isOneEdit(lower, text)) return Pick(null, Kept.NAME)
        val top = ranked.firstOrNull { it.text == text } ?: return Pick(null, Kept.NAME)
        val next = ranked.firstOrNull { spellingKey(it.text) != spellingKey(text) }
        val lead = top.score - maxOf(next?.score ?: Double.NEGATIVE_INFINITY, typedScore)
        return if (lead >= config.nameLead - boldness / 2) decided else Pick(null, Kept.NAME)
    }

    /**
     * [usual], a correction of the dictionary word [typed] that scores [bar] or more, unless it is
     * more than one edit away ([isOneEdit]) and does not lead [bar] by [Config.realWordFarLead] as
     * well: context alone does not turn a word into another one two letters off (#108).
     */
    private fun farOff(typed: String, usual: Pick, pool: List<Suggestion>, bar: Double): Pick {
        val text = usual.text ?: return usual
        if (isOneEdit(typed, text)) return usual
        val score = pool.firstOrNull { it.text == text }?.score ?: return usual
        return if (score >= bar + config.realWordFarLead) usual else Pick(null, Kept.KNOWN)
    }

    /**
     * Whether [pick], a correction of the dictionary word [typed] by context, is a word only ever
     * written as a name ([ProperNouns.isName]) two edits or more away ([isOneEdit]): it never
     * replaces the word (#571). The word pair data has names after nearly any word ("Tom" starts
     * many of its sentences, and follows "see" nearly as often as "you" does), so their context says
     * little, and a name two letters off a word typed letter for letter is rarely what was meant.
     */
    private fun farName(typed: String, pick: Pick): Boolean {
        val text = pick.text ?: return false
        return !isOneEdit(typed, text) && properNouns.isName(text)
    }

    /**
     * The reading one edit from the dictionary word [typed] ([isOneEdit]) that [pick], a correction
     * of it two edits or more away ([farOff]), does not lead by [Config.realWordFarLead]: the best of
     * [readings] (best first) that is another word than the pick and scores [bar] or more itself.
     * Null when there is none, or [pick] is no such correction. Where there is one, the two make a
     * close call: the typed word stays, and that reading leads the strip (#571).
     *
     * "yon" after "see" (debug log 2026-12-18): "Tom" (two near keys) led "you" (n for u, a far
     * key) by 1.0 and replaced the word; the jump of two letters needs the same lead over a word
     * one letter off as over the typed word itself.
     */
    private fun nearerReading(typed: String, pick: Pick, pool: List<Suggestion>, bar: Double, readings: List<Suggestion>): Suggestion? {
        val text = pick.text ?: return null
        if (isOneEdit(typed, text)) return null
        val score = pool.firstOrNull { it.text == text }?.score ?: return null
        val nearer = readings.firstOrNull {
            it.kind == Kind.CORRECTION && it.score >= bar && spellingKey(it.text) != spellingKey(text) && isOneEdit(typed, it.text)
        } ?: return null
        return nearer.takeIf { score - it.score < config.realWordFarLead }
    }

    /**
     * What goes in for [typed], a word known only as an attached prefix ([wordPrefixes]) and a listed word ("החה": ה and
     * the rare "חה"), which had stayed whatever it stood beside (#1187): the listed word one neighbour key away
     * ("היה") that leads it by [Config.prefixedWordMargin]. [typed] counts as common as [attached] makes it, at most as the rarest
     * listed word. A word the user has written, learned or kept stays, and so does one whose part behind the prefix is such
     * a word ([usesBehindPrefix]).
     */
    private fun prefixedPick(
        typed: String, touches: List<Touch?>?, pool: List<Suggestion>, maxCost: Double, boldness: Double, afterOtherScript: Boolean,
        farKeyDiscount: (Suggestion) -> Double,
    ): Pick {
        val stays = Pick(null, Kept.KNOWN)
        if (wordPrefixes.isEmpty() || config.prefixedWordMargin.isInfinite() || lexicon.contains(typed) || userWords.holds(typed) ||
            keptWords.holds(typed) || (habits?.wordCount(typed) ?: 0.0) > 0.0 || usesBehindPrefix(typed)) return stays
        val own = attached.of(typed).mapNotNull { p -> lexicon.logProb(typed.substring(p.length))?.let { attached.logProb(p, it) } }.maxOrNull() ?: floorLogProb
        val pick = pickAutoCorrection(typed, pool, maxCost, own + config.prefixedWordMargin - boldness / 2,
            afterOtherScript = afterOtherScript, farKeyDiscount = farKeyDiscount)
        val text = pick.text ?: return stays
        return if (lexicon.contains(text) && isNeighbourSlips(typed, text) && isOneEdit(typed, text) && touchedNear(typed, text, touches)) pick else stays
    }

    /** Whether the user keeps, or has written, what [typed] has behind a prefix ("חה" of "החה"), of two letters or more. */
    private fun usesBehindPrefix(typed: String): Boolean = wordPrefixes.any { prefix ->
        typed.length - prefix.length >= 2 && typed.startsWith(prefix) && typed.substring(prefix.length).let {
            userWords.holds(it) || keptWords.holds(it) || (habits?.wordCount(it) ?: 0.0) > 0.0
        }
    }

    /**
     * Whether the one letter of [word] that [typed] has another for was hit near its own key: the touch alone costs no more
     * than [Config.prefixedWordMaxCost]. Not the cost the candidates carry, which a slip the user has often made lowers for a
     * key hit in its middle too; never without the letter's touch, nor for one picked with the lens (#1187).
     */
    private fun touchedNear(typed: String, word: String, touches: List<Touch?>?): Boolean {
        val at = typed.indices.singleOrNull { typed[it] != word[it] } ?: return false
        val touch = touches?.takeIf { it.size == typed.length }?.get(at) ?: return false
        return !touch.picked && weightedCost(word, Typing(typed, touches, confusions = false)) <= config.prefixedWordMaxCost
    }

    /**
     * [pick], a correction of a dictionary word by context, unless it scores lower than keeping the
     * typed word ([typedBest], its best reading): then the typed word stays (#108). The user's
     * [boldness] lowers the bar of the context ([Config.realWordMargin]), never this one.
     */
    private fun scoresHigher(pick: Pick, pool: List<Suggestion>, typedBest: Double): Pick {
        val text = pick.text ?: return pick
        val score = pool.firstOrNull { it.text == text }?.score ?: return pick
        return if (score < typedBest) Pick(null, Kept.KNOWN) else pick
    }

    /**
     * [pick], a correction of the dictionary word [typed] by context, unless it is [typed] with one
     * letter more at its end, [typed] has [MIN_TRUNCATED] letters or more, and [typed] is no word
     * out of place after [previous] ([context]): then the typed word stays (#523). A dropped last
     * letter is the cheapest slip to assume, so a short known word typed letter for letter was
     * completed wherever the word before asks for the longer word: "на сво" became "на свой".
     *
     * The typed word is in its place when the longer word is not more common than it ("and rim" is
     * not "and rima", a pair the data happens to have), or when the word before asks for the typed
     * word's ending at least as much as for the longer word's ([BigramModel.endingLogRatio]: words
     * in "во" are as usual after "на" as words in "ой") and does not make the longer word itself
     * [Config.completionContextRatio] times as likely as it is anywhere ("свой" is 7 times as likely
     * after "на", "пари" 8000 times after "заключил"). A typed word in a form the word before does
     * not take ("наша школ"), a rare word whose ending fits less well ("the wor"), or one where the
     * word before all but names the longer word ("заключил пар") is still read as the longer word
     * with its last letter lost. The user's own words may say so too: they have written the longer
     * word after [previous] more often than the typed one ([PersonalModel.pairCount], not the pair
     * bonus, which stops growing). The same rule for every language: the
     * endings and the pairs are whatever the pair data shows.
     */
    private fun notCompleted(typed: String, previous: String?, context: Int, pick: Pick): Pick {
        val text = pick.text ?: return pick
        if (typed.length < MIN_TRUNCATED || text.length != typed.length + 1 || !text.startsWith(typed)) return pick
        val me = habits
        if (me != null && me.pairCount(previous, text) > me.pairCount(previous, typed)) return pick
        val model = bigrams ?: return pick
        val typedLogProb = lexicon.logProb(typed) ?: return pick
        val longerId = lexicon.rank(text) ?: return pick
        if (lexicon.logProb(longerId) <= typedLogProb) return Pick(null, Kept.KNOWN)
        val formFits = model.endingLogRatio(context, typed) >= model.endingLogRatio(context, text)
        val askedFor = model.logProb(context, longerId) - lexicon.logProb(longerId) >= config.completionContextRatio
        return if (formFits && !askedFor) Pick(null, Kept.KNOWN) else pick
    }

    /**
     * [pool] with each word that is [typed] and one letter more ([isLostLastLetter]) read as the
     * correction it is: [typed] with its last letter lost, at the typing cost of that press
     * ([weightedCost]) and the score that cost gives (#110). For a dictionary word judged in
     * context, where the usual pool keeps it.
     *
     * Such a word is found as a correction ([TrieSearch.corrections], a missed press) unless it is
     * among the most frequent words [typed] begins ([Lexicon.topWords]): then it is a completion, and
     * a completion is never read as a dictionary word typed (only [readsTyped] with a lost last
     * letter, for an unknown word). So "the wor" became "the word", but "у теб" and "i wil" (both
     * dictionary words, subtitle typos) never became "у тебя" and "i will": those are the commonest
     * completions of what was typed. Read the same way as "word", they now clear the bar of a real
     * word in context ([Config.realWordMargin]) as any correction must, and [notCompleted] (#523)
     * still keeps a typed word that is in its place ("на сво"). The strip ranks them as before.
     *
     * Only where the usual pool keeps the typed word: there those completions take no part, so a
     * correction it puts in ("the wor" -> "word") is not turned into a close call with one of them
     * ("work"). In the context eval (#110) this fixes 1.6 (en) and 2.6 (ru) more typos that make
     * another dictionary word and changes no more correct words. Reading an unknown word's lost
     * last letter the same way for the word one slip away ([oneSlipWord]) was tried and dropped:
     * it fixed 0.9 (en) and 0.6 (he) points more dropped letters but changed 0.2 to 0.3 points
     * more rare words ("leanin", "invit", "надеемс" are rare words cut short the same way).
     */
    private fun withLostLastLetter(typed: String, pool: List<Suggestion>, typing: Typing): List<Suggestion> {
        if (typed.length < MIN_TRUNCATED || pool.none { isLostLastLetter(typed, it) }) return pool
        return pool.map { s ->
            if (!isLostLastLetter(typed, s)) s else {
                val cost = weightedCost(s.text, typing)
                s.copy(score = s.score + config.completionPenalty - config.alpha * (cost - s.cost), cost = cost, kind = Kind.CORRECTION)
            }
        }.sortedByDescending { it.score }
    }

    /** Whether [s] is a completion that is [typed] and one letter more: [typed] with its last letter lost. */
    private fun isLostLastLetter(typed: String, s: Suggestion): Boolean =
        s.kind == Kind.COMPLETION && s.text.length == typed.length + 1 && s.text.startsWith(typed)

    /**
     * [pick] for the dictionary word [typed], unless it is the same word with an attached prefix
     * added, dropped or swapped ([differsInPrefixOnly]): Hebrew "חלו" and "החלו" are two forms, not
     * a typo and its word, and only the user can tell which one they meant (#108).
     */
    private fun otherForm(typed: String, pick: Pick): Pick =
        if (pick.text != null && differsInPrefixOnly(typed, pick.text)) Pick(null, Kept.KNOWN) else pick

    /**
     * Whether [a] and [b] are one word behind different attached prefixes ([wordPrefixes], one of
     * them possibly none): "חלו" and "החלו", "הישיבה" and "בישיבה". The rest must keep two letters.
     */
    private fun differsInPrefixOnly(a: String, b: String): Boolean {
        if (wordPrefixes.isEmpty() || a == b) return false
        val ofA = listOf("") + wordPrefixes.filter(a::startsWith)
        val ofB = listOf("") + wordPrefixes.filter(b::startsWith)
        return ofA.any { pa ->
            a.length - pa.length >= 2 && ofB.any { pb -> pa != pb && a.substring(pa.length) == b.substring(pb.length) }
        }
    }

    /**
     * The abbreviation [typed] spells, if it is written differently: "usa" -> "USA". In Hebrew it may
     * follow an attached prefix ("בצהל" -> "בצה״ל"), unless the whole word is in the dictionary.
     */
    private fun abbreviationOf(typed: String, lower: String): Abbreviations.Entry? {
        val exact = abbreviations.lookup(lower)
        if (exact != null) return exact.takeIf { it.form != typed }
        // A word the user kept as typed still gets its abbreviation offered; [compute] only stops
        // putting it in by itself.
        if (lexicon.contains(lower)) return null
        for (prefix in wordPrefixes.sortedByDescending { it.length }) {
            val rest = lower.removePrefix(prefix)
            if (rest.length == lower.length || rest.length < MIN_ABBREVIATION) continue
            val entry = abbreviations.lookup(rest) ?: continue
            return entry.copy(form = typed.substring(0, prefix.length) + entry.form)
        }
        return null
    }

    /**
     * [truncated]: also accept a word one letter longer than [typed] that starts with it, for an
     * unknown word whose last letter was never registered ("можн" -> "можно").
     * [afterOtherScript]: a Latin word after a word in another script; the correction needs
     * [Config.otherScriptLead], or [Config.clearSlipLead] when it is a [plainWord] (unknown, small letters
     * only) and a clear slip ([isClearSlip], #1167).
     * [farKeyDiscount]: how much a candidate's cost was lowered by the cap on a far key
     * ([Config.farSubCost], [byKeyDistance]).
     * [typedFloor]: the least score that replaces the typed word whatever [typedScore] is, for an
     * unknown word its own score plus [Config.unknownWordLead] (#384); the user's boldness moves
     * [typedScore] and the leads measured from it, never this floor.
     * [noRival]: candidates that may win but never cut another one's [Config.otherScriptLead] (the
     * glued words with a slip of [slipSplits], #293: after a Russian word, "devastated but" cut the
     * lead "devastated buy" needed). In a close call ([Config.autoMargin]) they still count: there
     * the reading with the slip is often the one meant.
     *
     * Judging a far-key word at its cost by distance ([byKeyDistance]) does not put in a word two
     * edits or more from [typed] ([isOneEdit]) that a far-key word one edit away outscores at its
     * capped cost, the score the strip shows (#453: "ללכט" after "אפשר" became "ללכוד", a slip and a
     * lost letter, while "ללכת", ט for ת, led it by 3.9 and was first in the strip). The typed word
     * would be replaced anyway, so the pool is judged again with the far-key words one edit away at
     * their capped cost: the better word goes in, or the typed word stays when no word is clear.
     * [completionPrefixes]: words that are only the start of a likelier word still being typed
     * ([Corrector.completionPrefixes], #472); needing fewer slips gives them no wider margin.
     * [ownScore]: the unknown typed word's own score, for [touchedSlip] (#849); where the typed word is judged by another
     * score (a dictionary word, the cap of [unknownWordCap]) it is not given, and that rule does nothing.
     *
     * This is the only place a far-key word goes in without [Config.farSubLead]: when the pick it
     * replaces is two edits or more away. With no pick, or a pick one edit away, the lead is needed
     * as before but for [overFarKey] (in the evals, #453, the far-key word that outscored a pick one
     * edit away was nearly always wrong). A far-key word two edits or more away is still judged at its cost by distance,
     * and the new pick is taken only when it is one edit away or keeps the typed word.
     */
    private fun pickAutoCorrection(
        typed: String,
        ranked: List<Suggestion>,
        maxCost: Double,
        typedScore: Double,
        truncated: Boolean = false,
        afterOtherScript: Boolean = false,
        farKeyDiscount: (Suggestion) -> Double = { 0.0 },
        typedFloor: Double = Double.NEGATIVE_INFINITY,
        noRival: Set<String> = emptySet(),
        completionPrefixes: Set<String> = emptySet(),
        touched: Boolean = false,
        plainWord: Boolean = false,
        ownScore: Double = Double.POSITIVE_INFINITY,
    ): Pick {
        val eligible = ranked.filter { it.kind == Kind.SPLIT || readsTyped(it, typed, truncated) }
        if (eligible.isEmpty()) return Pick(null, Kept.NO_CANDIDATE)
        // Completions that never replace the word still read its keys another way: a word several
        // slips away must lead them too (#648).
        val farRivals = ranked.filter { it.kind == Kind.COMPLETION && !readsTyped(it, typed, truncated) }
        val pool = byKeyDistance(typed, eligible, maxCost, typedScore, farKeyDiscount)
        val pick = pickFrom(typed, pool, maxCost, typedScore, afterOtherScript, typedFloor, noRival, completionPrefixes, farRivals, plainWord = plainWord, ownScore = ownScore)
        if (pick.text == null && pool !== eligible && farKeyDiscount(eligible.first()) > COST_EPSILON && isOnlyOneSlipWord(typed, eligible, typedScore)) {
            // Where the typed word would stay (#1114). Only that word: a nearer one that wins the close calls is not what was counted.
            pickFrom(typed, eligible, maxCost, typedScore, afterOtherScript, typedFloor, noRival, completionPrefixes, farRivals, plainWord = plainWord, ownScore = ownScore)
                .takeIf { it.text == eligible.first().text }?.let { return it }
        }
        val chosen = eligible.firstOrNull { it.text == pick.text } ?: return pick
        overFarKey(typed, chosen, eligible, touched)?.let { return it }
        if (pool === eligible) return pick
        if (chosen.kind == Kind.SPLIT || isOneEdit(typed, chosen.text)) return pick
        val outscored = eligible.any {
            it.score > chosen.score && farKeyDiscount(it) > COST_EPSILON && isOneEdit(typed, it.text) &&
                !isSameWord(it, chosen, eligible)
        }
        if (!outscored) return pick
        val oneEditFar = byKeyDistance(typed, eligible, maxCost, typedScore) {
            if (isOneEdit(typed, it.text)) 0.0 else farKeyDiscount(it)
        }
        val better = pickFrom(typed, oneEditFar, maxCost, typedScore, afterOtherScript, typedFloor, noRival, completionPrefixes, farRivals, plainWord = plainWord, ownScore = ownScore)
        return better.takeIf { it.text == null || isOneEdit(typed, it.text) } ?: pick
    }

    /**
     * The word that goes in instead of [chosen], the pick for [typed] one neighbour key away ("сома" for
     * "мома", #924); null to leave the pick. It is the best of [ranked] (the readings, best first, at the
     * cost the strip shows), one far key away ("дома"), when it leads [chosen] by [Config.farOverNearLead]
     * and the rest by [Config.farOverNearNext]. Only with every touch known ([touched]): that is what was
     * counted. Never over a fix the user makes by hand ([trustedFix]).
     *
     * A pick one far key away never gives way to the typed letters with one more at the end ("больше" to
     * "большую", #895). Such a rule was counted on every key a little farther than a neighbour's in the
     * 20000 commonest words: it lost "отлично" for "отлични" and "прямо" for "прято", and of 4000 limits
     * by cost, lead, frequency, length and place the best put as many words wrong as right.
     */
    private fun overFarKey(typed: String, chosen: Suggestion, ranked: List<Suggestion>, touched: Boolean): Pick? {
        if (!touched || chosen.kind != Kind.CORRECTION || chosen.text.length != typed.length) return null
        if (!isOneEdit(typed, chosen.text) || !isNeighbourSlips(typed, chosen.text) || trustedFix(typed, chosen.text)) return null
        val far = ranked.first()
        val isFarKey = far.kind == Kind.CORRECTION && far.text.length == typed.length && !isNeighbourSlips(typed, far.text) && isOneEdit(typed, far.text)
        if (!isFarKey || far.score - chosen.score < config.farOverNearLead) return null
        val next = ranked.firstOrNull { !isSameWord(it, far, ranked) }
        return Pick(far.text).takeIf { next == null || far.score - next.score >= config.farOverNearNext }
    }

    /** For tests: the pick of [pickAutoCorrection] for a ranked list, as (text, kept tag). */
    internal fun pickForTest(typed: String, ranked: List<Suggestion>, maxCost: Double, typedScore: Double): Pair<String?, String?> {
        val p = pickAutoCorrection(typed, ranked, maxCost, typedScore)
        return p.text to p.kept?.tag
    }

    /** Whether [word] is [meant] with one letter written for another as a spelling slip of the language ([spellingSlips]). */
    private fun isSpellingSlipOf(word: String, meant: String): Boolean {
        if (word.length != meant.length) return false
        val at = word.indices.filter { word[it] != meant[it] }
        return at.size == 1 && spellingSlips.cost(meant[at[0]], word[at[0]], word.getOrNull(at[0] - 1)) != null
    }

    /** For tests: the near word [pickAutoCorrection] offers first on the strip for a ranked list (#803). */
    internal fun offerForTest(typed: String, ranked: List<Suggestion>, maxCost: Double, typedScore: Double): String? =
        pickAutoCorrection(typed, ranked, maxCost, typedScore).offer

    /**
     * [pickAutoCorrection] from [pool] (best first) as it is, its words' costs and scores final.
     * [farRivals]: completions outside [pool] that a word several slips away must still lead (#648).
     * [retried]: [pool] is already the one left once the words too costly to go in were dropped
     * (#724); it is judged as it is, and the costly top word does not drop words a second time.
     */
    private fun pickFrom(
        typed: String,
        pool: List<Suggestion>,
        maxCost: Double,
        typedScore: Double,
        afterOtherScript: Boolean,
        typedFloor: Double,
        noRival: Set<String>,
        completionPrefixes: Set<String>,
        farRivals: List<Suggestion> = emptyList(),
        retried: Boolean = false,
        plainWord: Boolean = false,
        ownScore: Double = Double.POSITIVE_INFINITY,
    ): Pick {
        val best = pool.firstOrNull() ?: return Pick(null, Kept.COST)
        // A word read with its last letter lost ("норме" for "нлрм") explains the same keys as the
        // same word without that letter ("норм"), plus a press that never registered. Unless it
        // leads by autoMargin with that press paid for, the word that needs none is the reading
        // (#206, #576: [untypedLetterLead]).
        val first = withoutLostLetter(best, pool)
            ?.takeIf { best.score - it.score < config.autoMargin + untypedLetterLead(best) } ?: best
        val top = fewerSlipsReading(typed, first, pool, typedScore, completionPrefixes) ?: touchedSlip(typed, first, pool, ownScore) ?: first
        val habit = trustedFix(typed, top.text)
        val topKey = spellingKey(top.text)
        // The lead counts every other reading, a lost-letter one included.
        val next = pool.firstOrNull { it !== top && spellingKey(it.text) != topKey }
        val lead = top.score - maxOf(next?.score ?: Double.NEGATIVE_INFINITY, typedScore)
        if (!habit && (top.cost > maxCost || top.cost > autoMaxCostFor(typed.length, lead))) {
            // A top word too costly to go in must not hide a near one behind it (#724): when a word
            // one near slip away scores over the typed word, the pool is judged again without the
            // words that cost too much, by the usual rules (lead, margin: two near words stay a close
            // call). The near word that wins is only offered first on the strip (#803); the typed word
            // stays. Otherwise the costly word stays the top and the typed word is kept.
            fun nearBehind(s: Suggestion) = s.kind != Kind.SPLIT && slipsOf(s) <= config.nearBehindCost &&
                s.score - typedScore >= config.nearBehindLead
            val affordable = if (retried || pool.none { it !== top && nearBehind(it) }) emptyList()
            else pool.filter { it.cost <= maxCost && it.cost <= config.autoMaxCost }
            if (affordable.isEmpty()) return Pick(null, Kept.COST)
            val again = pickFrom(typed, affordable, maxCost, typedScore, afterOtherScript, typedFloor, noRival, completionPrefixes, farRivals, retried = true, plainWord = plainWord, ownScore = ownScore)
            // Only the near word itself is offered: a word of middling cost that the retry also leaves
            // in the pool is a rival of it, not a reading the costly top word made room for.
            val chosen = again.text?.let { text -> affordable.firstOrNull { it.text == text } }
            return when {
                again.text == null -> again
                // Not a misspelling of a word that scores higher ("отвёртко" for "отвёртка"): that one was meant.
                chosen != null && nearBehind(chosen) && pool.none { it.score > chosen.score && isSpellingSlipOf(chosen.text, it.text) } ->
                    Pick(null, Kept.COST, offer = chosen.text)
                else -> Pick(null, Kept.COST)
            }
        }
        val scriptNext = if (top.text in noRival) next else pool.firstOrNull {
            it !== top && spellingKey(it.text) != topKey && it.text !in noRival
        }
        val scriptLead = top.score - maxOf(scriptNext?.score ?: Double.NEGATIVE_INFINITY, typedScore)
        val leadNeeded = if (plainWord && isClearSlip(typed, top)) config.clearSlipLead else config.otherScriptLead
        if (!habit && afterOtherScript && scriptLead < leadNeeded) return Pick(null, Kept.OTHER_SCRIPT)
        if (top.score < maxOf(typedScore + config.oovMargin, typedFloor)) return Pick(null, Kept.TYPED)
        if (!habit && tooFarForShortWord(typed, top.cost)) return Pick(null, Kept.SHORT)
        // Another spelling of the top word ("всё" for "все") or the top word with a lost last letter
        // fixes the typo as well: the runner-up that makes a close call is the next word that is
        // really different, and one that needs a whole slip more than the top word does not make
        // one ([fewerSlipsReading], #247).
        val bySlips = decidesBySlips(typed, top, typedScore)
        val runnerUp = pool.firstOrNull {
            !isSameWord(it, top, pool) && !(bySlips && slipsOf(it) - slipsOf(top) >= config.closeCallSlip) && !isTwoSlipsBeside(typed, it, top, ownScore)
        }
        if (runnerUp != null && top.score - runnerUp.score < config.autoMargin) return Pick(null, Kept.MARGIN)
        // Last, once every other rule lets the word in: a word several slips away needs a lead for
        // each slip (#543) over the typed word and the next different reading below it. Not the same
        // word (another spelling, or with its last letter lost), not the word with one letter more
        // or less at the end ([isOneLetterLonger]: it needs every slip the pick needs, so it does
        // not dispute them), and not a reading above it that the rules above already set aside for
        // it ([withoutLostLetter], [fewerSlipsReading]): "кдпвиаьур" after "обычных" is
        // "клавиатур", whatever "клавиатуры" and "клавиатуре" score.
        // A longer word still being typed counts as well ([farRivals], #648), unless it is the
        // pick with more letters: "приип" after "на" is no "приёме" (three slips) when
        // "примерно" scores 0.71 below it.
        if (!habit && top.kind != Kind.SPLIT) {
            val below = pool.firstOrNull {
                it !== top && it.score <= top.score && !isSameWord(it, top, pool) &&
                    !isOneLetterLonger(it.text, top.text) && !isOneLetterLonger(top.text, it.text)
            }
            val completion = farRivals.filter { !it.text.startsWith(top.text, ignoreCase = true) }.maxByOrNull { it.score }
            val rival = maxOf(below?.score ?: Double.NEGATIVE_INFINITY, completion?.score ?: Double.NEGATIVE_INFINITY)
            val farLead = top.score - maxOf(rival, typedScore)
            if (farLead < farSlipsLead(typed, top)) return Pick(null, Kept.FAR_SLIPS)
        }
        if (top.kind == Kind.SPLIT && !habit) return splitPick(typed, top.text, top.score - typedFloor)
        return Pick(top.text)
    }

    /**
     * Whether [typed], a word the dictionary lacks, is [top] with one letter hit on the key beside its own, and [top]
     * is a common word ([isCommon]): a slip rather than a term, also inside a text in another script (#1167). Not a
     * short word: those are one key from too many words, and most abbreviations are short ("gpt", #195).
     */
    private fun isClearSlip(typed: String, top: Suggestion): Boolean {
        if (top.kind == Kind.SPLIT || typed.length < MIN_CLEAR_SLIP) return false
        val word = top.text.lower()
        return isCommon(word) && isNeighbourSlips(typed, word) && typed.indices.count { typed[it] != word[it] } == 1
    }

    /**
     * [pool] (best first) for an auto-correction of [typed], judged as before the cap on a far key
     * ([Config.farSubCost], #321): each word whose cost the cap lowered ([farKeyDiscount]) gets
     * its cost by key distance back, and drops out past [maxCost], where the search would not have
     * found it. A far-key word ranks fairly among the suggestions, but replaces the typed word only
     * when it is the best word and leads every other reading, keeping the typed word included
     * ([typedScore]), by [Config.farSubLead] ("спосибо" -> "спасибо"); then [pool] is judged as it
     * is. A fix the user has made by hand keeps its cost.
     */
    private fun byKeyDistance(
        typed: String,
        pool: List<Suggestion>,
        maxCost: Double,
        typedScore: Double,
        farKeyDiscount: (Suggestion) -> Double,
    ): List<Suggestion> {
        val best = pool.first()
        val next = pool.firstOrNull { spellingKey(it.text) != spellingKey(best.text) }
        val lead = best.score - maxOf(next?.score ?: Double.NEGATIVE_INFINITY, typedScore)
        if (lead >= config.farSubLead && farKeyDiscount(best) > COST_EPSILON) return pool
        if (pool.none { farKeyDiscount(it) > COST_EPSILON }) return pool
        return pool.mapNotNull { s ->
            val discount = farKeyDiscount(s)
            when {
                discount <= COST_EPSILON || trustedFix(typed, s.text) -> s
                s.cost + discount > maxCost -> null
                else -> s.copy(score = s.score - config.alpha * discount, cost = s.cost + discount)
            }
        }.sortedByDescending { it.score }
    }

    /**
     * Whether the first of [ranked] is one wrong letter from the long unknown word [typed] and leads clearly (#1114):
     * keeping [typed] by [ONE_FAR_KEY_TYPED_LEAD], every other word one slip away by [ONE_FAR_KEY_LEAD] and the rest by
     * [ONE_FAR_KEY_REST_LEAD]. "Дкзайну" is "дизайну": the next words there ("дизайны") need the same far key and a slip
     * more, so they do not ask for the whole [Config.farSubLead].
     */
    private fun isOnlyOneSlipWord(typed: String, ranked: List<Suggestion>, typedScore: Double): Boolean {
        val best = ranked.first()
        if (typed.length < MIN_ONE_FAR_KEY || best.kind != Kind.CORRECTION || best.text.length != typed.length || !isOneEdit(typed, best.text) ||
            best.score - typedScore < ONE_FAR_KEY_TYPED_LEAD || isKnown(typed)
        ) return false
        return ranked.none {
            best.score - it.score < (if (isOneEdit(typed, it.text)) ONE_FAR_KEY_LEAD else ONE_FAR_KEY_REST_LEAD) &&
                spellingKey(it.text) != spellingKey(best.text)
        }
    }

    /**
     * The reading among those within [Config.autoMargin] of [top] (it included) that needs at least
     * [Config.closeCallSlip] fewer slips than each of the other words there ([decidesBySlips]);
     * null when there is none, or when it is [top] itself or another spelling of it.
     *
     * "Каома" at the start of a message (#247): "Карма" (one near key, cost 0.29 with the touch)
     * and "Карта" (that key and one more, about 2.0) scored within autoMargin, "Карта" being far
     * more common, so the clear one-slip typo stayed. Two words that need about as many slips still
     * make a close call ("ночь" and "ночи" for "ноч"). A word of the typed length with only
     * neighbour slips counts as close over a wider margin ([closeMargin], #444).
     *
     * When [top] has the typed length too and this settles nothing, the words within
     * [sameLengthMargin] are judged the same way (#466). Only then: a third word that only the
     * wider margin brings in must not undo a close call the usual margin settles ("בדתל" after
     * "מסתגרת" stays "בדלת", a swap, though "בשתל", one slip, joins "בגלל" and "בדלת" there).
     *
     * A word that is only the start of a likelier word still being typed ([completionPrefixes],
     * #472) is close in that second pass only within [Config.autoMargin]: its fewer slips do not
     * make up a lead another word of the typed length has over it.
     */
    private fun fewerSlipsReading(
        typed: String,
        top: Suggestion,
        pool: List<Suggestion>,
        typedScore: Double,
        completionPrefixes: Set<String>,
    ): Suggestion? {
        val reading = fewerSlipsAmong(typed, top, pool, typedScore) { closeMargin(typed, top, it) }
        if (reading != null || top.kind == Kind.SPLIT || top.text.length != typed.length) return reading
        return fewerSlipsAmong(typed, top, pool, typedScore) {
            if (it.text in completionPrefixes) config.autoMargin else sameLengthMargin(typed, top, it)
        }
    }

    /**
     * The word of [pool] within [Config.autoMargin] of [first] that goes before it, as [first] needs two slips or more and the
     * word one key that was hit towards the right one ([isTwoSlipsBeside], #849); null when there is none. "выезал", the з
     * hit towards х, is "выехал" whatever farther word scores a little higher. Not before a word too far to go in itself: behind
     * such a one the near word is only offered ([Config.nearBehindCost], #803).
     */
    private fun touchedSlip(typed: String, first: Suggestion, pool: List<Suggestion>, ownScore: Double): Suggestion? =
        if (ownScore.isInfinite() || first.cost > config.autoMaxCost || trustedFix(typed, first.text)) null
        else pool.firstOrNull { it !== first && first.score - it.score < config.autoMargin && isTwoSlipsBeside(typed, first, it, ownScore) }

    /**
     * Whether [far], a word or a longer word with its last letter lost, needs two slips or more for the unknown word [typed],
     * and [near] only one key hit towards the right one ([Config.touchedSlipCost]), by [Config.touchedSlipLead] less. [near]
     * must lead the typed word's [ownScore] by [Config.touchedSlipTypedLead].
     */
    private fun isTwoSlipsBeside(typed: String, far: Suggestion, near: Suggestion, ownScore: Double): Boolean =
        near.score - ownScore >= config.touchedSlipTypedLead && far.kind != Kind.SPLIT &&
            slipsOf(far) - slipsOf(near) >= config.touchedSlipLead && isNearExact(typed, near, config.touchedSlipCost) &&
            isOneEdit(typed, near.text) && !isOneEdit(typed, far.text)

    /**
     * Whether the press of the one letter where [typed] differs from [word] leaned so far towards [word]'s key that it costs under
     * [Config.touchedSlipCost] by the press alone, and at least [Config.touchedSlipLean]: no learned habit and no usual aim of the user makes it so.
     */
    private fun hitTowards(typed: String, word: String, touches: List<Touch?>?): Boolean {
        if (touches?.size != typed.length || word.length != typed.length) return false
        val i = typed.indices.singleOrNull { typed[it] != word[it].lower() } ?: return false
        val touch = touches[i] ?: return false
        val (ix, iy) = geometry.center(word[i].lower()) ?: return false
        val (tx, ty) = geometry.center(typed[i]) ?: return false
        val px = tx + touch.dx * geometry.keyWidth
        val py = ty + touch.dy * geometry.keyWidth
        val lean = ((px - tx) * (ix - tx) + (py - ty) * (iy - ty)) / hypot(ix - tx, iy - ty) / geometry.keyWidth
        return lean >= config.touchedSlipLean && 0.5 + 0.5 * ((px - ix) * (px - ix) + (py - iy) * (py - iy) - (px - tx) * (px - tx) - (py - ty) * (py - ty)) < config.touchedSlipCost
    }

    /** [fewerSlipsReading] among the words of [pool] that [top] leads by less than their [margin]. */
    private fun fewerSlipsAmong(
        typed: String,
        top: Suggestion,
        pool: List<Suggestion>,
        typedScore: Double,
        margin: (Suggestion) -> Double,
    ): Suggestion? {
        val close = pool.filter { top.score - it.score < margin(it) }
        val fewest = close.minByOrNull(::slipsOf) ?: return null
        if (isSameWord(fewest, top, pool) || !decidesBySlips(typed, fewest, typedScore)) return null
        return fewest.takeIf {
            close.all { other -> isSameWord(other, fewest, pool) || slipsOf(other) - slipsOf(fewest) >= config.closeCallSlip }
        }
    }

    /**
     * Whether needing fewer slips may settle a close call for [s]: it leads keeping the typed word
     * by [Config.closeCallLead], or it is a near-exact reading of [typed] ([isNearExact], #509), and
     * it is one word. A glued pair's split ("поуютнее" -> "по уютнее") costs only its space; letting
     * it win this way changed rare words in the evals.
     */
    private fun decidesBySlips(typed: String, s: Suggestion, typedScore: Double): Boolean =
        s.kind != Kind.SPLIT && (s.score - typedScore >= config.closeCallLead || isNearExact(typed, s))

    /**
     * Whether [s] reads [typed] almost exactly: a correction of the typed length that costs under
     * [under], none of its letters another form of the typed one ([isOtherFormOfLetter]).
     * Such a cost comes from the touches ([Typing.touchCost]) or the user's own habits, which point
     * to the word. Another form of a letter costs as little (е for ё, a Hebrew final form) but says
     * nothing of the touches: with it the Hebrew context eval put in one more wrong word. So does a
     * spelling slip ([SpellingSlips], "ь" for "ъ" at 0.3, #705): it is a slip of spelling, not a
     * reading of the touches.
     */
    private fun isNearExact(typed: String, s: Suggestion, under: Double = config.nearExactCost): Boolean =
        s.kind == Kind.CORRECTION && slipsOf(s) < under && s.text.length == typed.length &&
            typed.indices.none { i ->
                val meant = s.text[i].lower()
                val typedCh = typed[i].lower()
                isOtherFormOfLetter(meant, typedCh) || (meant != typedCh && spellingSlips.cost(meant, typedCh, typed.getOrNull(i - 1)?.lower()) != null)
            }

    /**
     * How far [top] must lead [other] for [other] not to be a close reading of [typed] that needing
     * fewer slips may settle ([fewerSlipsReading]): [Config.autoMargin], or, when [top] drops or
     * adds letters and [other] has the typed length and needs only slips to neighbouring keys
     * ([isNeighbourSlips]) and at least [Config.closeCallSlip] fewer slips,
     * [Config.neighbourSlipLead] for each slip of difference (#444). The frequent "Есть" (an extra
     * letter) led "Жесть" (м for с) for "Жемть" by 2.7 and replaced it.
     *
     * Only the reading with fewer slips gains from it: a runner-up within this margin that does not
     * lead keeping the typed word by [Config.closeCallLead] does not keep the typed word. Keeping it
     * there too (a close call) left fewer typos wrongly corrected, but also left typos fixed before
     * as typed (in Hebrew 3 of 6000 more in context) and changed a rare word more (ru).
     *
     * The margin has no cap of its own: [top] is a candidate the search found, so it costs at most
     * the search's limit ([maxCostFor], 4.6), and [other] leads by at most 4.6 slips.
     * Internal for the tests of each condition (NeighbourSlipTest).
     */
    internal fun closeMargin(typed: String, top: Suggestion, other: Suggestion): Double {
        if (top.kind == Kind.SPLIT || top.text.length == typed.length) return config.autoMargin
        return neighbourSlipMargin(typed, top, other, config.neighbourSlipLead)
    }

    /**
     * How far [top], a word of the typed length, must lead [other] for [other] not to be a close
     * reading of [typed] when [closeMargin] settles nothing ([fewerSlipsReading]): when [other]
     * needs only slips to neighbouring keys and at least [Config.closeCallSlip] fewer slips,
     * [Config.sameLengthSlipLead] for each slip of difference; [Config.autoMargin] otherwise, and
     * for a [top] that is a split or drops or adds letters (#466). "мощный" (д for щ and ц for й)
     * led "модный" (ц for й) for "модныц" after "самый" by 5.5 and replaced it.
     * Internal for the tests of each condition (NeighbourSlipTest).
     */
    internal fun sameLengthMargin(typed: String, top: Suggestion, other: Suggestion): Double {
        if (top.kind == Kind.SPLIT || top.text.length != typed.length) return config.autoMargin
        return neighbourSlipMargin(typed, top, other, config.sameLengthSlipLead)
    }

    /**
     * [perSlip] for each slip [other] needs fewer than [top], when [other] is a correction of the
     * typed length with only neighbour slips ([isNeighbourSlips]) and at least
     * [Config.closeCallSlip] fewer slips; never less than [Config.autoMargin].
     */
    private fun neighbourSlipMargin(typed: String, top: Suggestion, other: Suggestion, perSlip: Double): Double {
        if (other.kind != Kind.CORRECTION || !isNeighbourSlips(typed, other.text)) return config.autoMargin
        val fewer = slipsOf(top) - slipsOf(other)
        if (fewer < config.closeCallSlip) return config.autoMargin
        return maxOf(config.autoMargin, perSlip * fewer)
    }

    /**
     * Whether [word] is [typed] with only letters typed in place of their neighbours (a diagonal
     * one included, [NEIGHBOUR_KEY_DISTANCE]): the same length, nothing dropped, added or swapped
     * (#444). Another form of the same letter ([isOtherFormOfLetter]) is no neighbour, wherever the
     * layout puts its key: a Hebrew letter typed at the end in its middle form ("תוכ") is more often
     * a word not finished ("תוכל") than its final form ("תוך").
     */
    private fun isNeighbourSlips(typed: String, word: String): Boolean =
        word.length == typed.length && word != typed && typed.indices.all { i ->
            val (meant, hit) = word[i] to typed[i]
            meant == hit || (geometry.neighbourDistance(meant, hit) ?: Double.MAX_VALUE) <= NEIGHBOUR_KEY_DISTANCE &&
                !isOtherFormOfLetter(meant, hit)
        }

    /**
     * Whether [word] costs less with the spelling slips the keys take ([typing]) than by the keys alone
     * ([keysAlone], null when the search took no such slip): one of those slips made it (#705).
     */
    private fun byKeySlip(word: String, typing: Typing, keysAlone: Lazy<Typing>?): Boolean =
        keysAlone != null && weightedCost(word, keysAlone.value) - weightedCost(word, typing) > KEY_SLIP_EPSILON

    /** [byKeySlip] for [word] read for [typed] (lower case) as the search for a word the dictionary lacks reads it (tests). */
    internal fun byKeySlip(typed: String, word: String): Boolean {
        val keySlips = spellingSlips.forKeys.takeUnless { it.isEmpty }
        return byKeySlip(word, Typing(typed, null, slips = keySlips), keySlips?.let { lazy { Typing(typed, null) } })
    }

    /**
     * Typing cost of [s] counting a lost last letter ([Kind.COMPLETION] in a [pickAutoCorrection]
     * pool) as the missed press it is: a completion's cost covers only the letters typed.
     */
    private fun slipsOf(s: Suggestion): Double = s.cost + if (s.kind == Kind.COMPLETION) config.missCost else 0.0

    /** [longer] is [shorter] with one letter more at the end ("клавиатуры", "клавиатур"), any case. */
    private fun isOneLetterLonger(longer: String, shorter: String): Boolean =
        longer.length == shorter.length + 1 && longer.startsWith(shorter, ignoreCase = true)

    /** [a] and [b] are one word: the same one, another spelling of it, or it with a lost last letter. */
    private fun isSameWord(a: Suggestion, b: Suggestion, pool: List<Suggestion>): Boolean =
        a === b || spellingKey(a.text) == spellingKey(b.text) ||
            withoutLostLetter(a, pool) === b || withoutLostLetter(b, pool) === a

    /**
     * For [s], a word one letter longer than the typed word read with its last letter lost (the
     * only [Kind.COMPLETION] in a [pickAutoCorrection] pool), the candidate of [pool] that is the
     * same word without that letter: it explains the same keys at the same cost. Null otherwise.
     */
    private fun withoutLostLetter(s: Suggestion, pool: List<Suggestion>): Suggestion? =
        if (s.kind != Kind.COMPLETION) null
        else pool.firstOrNull { it.kind != Kind.COMPLETION && it.text == s.text.dropLast(1) }

    /**
     * What [s], a word read with its last letter lost ([withoutLostLetter]), still owes for that
     * letter when it is weighed against the same word without it (#576). As a [Kind.COMPLETION] it
     * paid [Config.completionPenalty], the price of a word still being typed; read as the typed word
     * it needs a press that never registered ([missCost], weighed by [Config.alpha]), the price
     * [withLostLastLetter] (#110) charges such a word. The letter was never typed, so it earns the
     * longer form no bonus: only the rest of its lead counts, against [Config.autoMargin].
     *
     * "клпвиаьур" after "обычных" (phone log 2026-12-18): "клавиатур", as long as what was typed and
     * the genitive plural the adjective asks for, and "клавиатуры", one letter more, read the nine
     * keys at the same cost. The user often writes "клавиатуры", and with its ending priced as a word
     * still being typed it led by 0.95, past autoMargin, and went in; the user put back "клавиатур".
     * With the missed press paid (2.7 more) it leads by nothing, and the word of the typed length is
     * the reading. A form the word before clearly asks for still wins: after "на" the prepositional
     * "клавиатуре" leads by 9. Nothing here knows a language: only the typing costs.
     *
     * In the evals (#576) English fixes more typos and puts in fewer wrong words (corrector eval
     * 83.0% -> 83.2%, wrong 4.0% -> 3.7%), and no headline figure of en, ru, he, the context eval,
     * FROZEN or the simulator is worse. One spelling slip at a sentence start moves the other way:
     * "semon" ("simon" meant) becomes "demon", the word one slip away ([oneSlipWord], #197), as it
     * already did with no word before; "demons" no longer keeps the typed word there.
     */
    private fun untypedLetterLead(s: Suggestion): Double =
        maxOf(0.0, config.alpha * missCost(s.text.last(), s.text.getOrNull(s.text.length - 2)) - config.completionPenalty)

    /**
     * Whether a correction costing [cost] is too far from [typed], a word of two letters or fewer, to
     * replace it on its own ([MAX_SHORT_WORD_COST]): such a word is one slip from too many others.
     */
    private fun tooFarForShortWord(typed: String, cost: Double): Boolean =
        typed.length <= 2 && cost > MAX_SHORT_WORD_COST

    /**
     * The furthest a correction leading every other reading by [lead] may be from a typed word of
     * [length] letters and still replace it on its own: [Config.autoMaxCost], raised for a long word
     * with a clear lead ([Config.autoMaxCostPerLetter], [Config.longWordLead]).
     */
    private fun autoMaxCostFor(length: Int, lead: Double): Double {
        val extraLetters = length - config.autoMaxCostLetters
        if (extraLetters <= 0 || lead < config.longWordLead) return config.autoMaxCost
        return config.autoMaxCost + config.autoMaxCostPerLetter * extraLetters
    }

    /**
     * The lead [word] needs to replace [typed] on its own for its number of slips: none up to
     * [Config.nearSlips], then [Config.farSlipLead] for each slip more (#543). Slips are counted
     * as [slipCount] counts them, letters that are one key ([equivalentLetters]: ё and е) as one.
     * A Hebrew final form and its letter are two keys of the layout, and a press on the other one
     * counts as a slip: counted as one letter, the several-slips eval put in more wrong Hebrew words
     * (3 slips +0.8, 4 slips +1.2, rare words changed +1.0) and fixed almost no more. A completion's ending past the typed letters is priced by the
     * completion rules ([Config.completionPenalty], [untypedLetterLead] for a lost last letter,
     * #576), not counted again as slips: "клпвиаьур" -> "клавиатуре" after "на" is two slips. The
     * right form of a known misspelling counts from the misspelling the user typed with slips
     * ([misspellingSlips], #404): "tommorpw" is one slip from "tommorow", not three from "tomorrow".
     */
    private fun farSlipsLead(typed: String, word: Suggestion): Double {
        val lowerTyped = typed.lower()
        val lowerWord = word.text.lower()
        val prefix = word.kind == Kind.COMPLETION
        var slips = slipCount(lowerTyped, lowerWord, prefix, equivalentLetters)
        if (slips > config.nearSlips && lowerWord.length >= config.doubleSlipMinLength) {
            // A double letter of the word typed once is no slip in a long word (#704). A letter typed
            // twice that the word has once is one, as before: "песпттание" (#543).
            slips = minOf(slips, slipCount(lowerTyped, collapseDoubles(lowerWord), prefix, equivalentLetters))
        }
        if (slips > config.nearSlips) {
            for (wrong in misspellingsOf[lowerWord].orEmpty()) slips = minOf(slips, slipCount(lowerTyped, wrong, prefix, equivalentLetters))
        }
        val past = slips - config.nearSlips
        return if (past <= 0) Double.NEGATIVE_INFINITY else config.farSlipLead * past
    }

    /**
     * "кто то" -> "кто-то": the tokens are the parts of a hyphenated dictionary word ([Hyphens]).
     * Returns the word when it is clearly more likely than the separate words; null otherwise.
     *
     * A particle written apart ("кто то") or a part that is hardly ever a word of its own ("русски"
     * of "по русски") makes the separate words a misspelling ([Hyphens.isSpaceMisspelling]). Other
     * pairs are real words too ("как будто", not "как-будто") and are scored in context. The word
     * pair data split hyphenated words into their parts ("кто-то" was counted as "кто то"), so the
     * word is scored through its first part, P(word | context) = P(first | context) * P(word) /
     * P(first), and each pair of the separate reading loses that share ([BigramModel.logProbWithout]).
     */
    private fun hyphenMerge(lower: List<String>, start: Int?): String? {
        val word = hyphens.ofParts(lower) ?: return null
        if (hyphens.isSpaceMisspelling(lower, word)) return word
        val wordLogProb = lexicon.logProb(word)!!
        val firstLogProb = lexicon.logProb(lower[0])
        val joined = if (firstLogProb == null) logProbInContext(start, word)!!
        else logProbInContext(start, lower[0])!! + minOf(0.0, wordLogProb - firstLogProb)
        var separate = scoreInContext(start, lower[0])
        for (k in 1 until lower.size) {
            val prevLogProb = lexicon.logProb(lower[k - 1])
            val id = lexicon.rank(lower[k])
            val ctx = bigrams?.contextId(lower[k - 1])
            separate += if (ctx == null || id == null || prevLogProb == null) scoreInContext(ctx, lower[k])
            else bigrams!!.logProbWithout(ctx, id, share = minOf(1.0, exp(wordLogProb - prevLogProb)))
        }
        val score = joined - config.alpha * config.hyphenSpaceCost * (lower.size - 1)
        return word.takeIf { score > separate + config.mergeMargin }
    }

    /**
     * A dictionary word read as two words once the word after it is known (#190): "атак" typed for
     * "а так", seen to be two once "вообще" follows. The word as typed is scored with the words on
     * both sides, P([word] | [context]) * P([next] | [word]); each split into two dictionary words A
     * and B that the word pair data has together, P(A | [context]) * P(B | A) * P([next] | B), less
     * the missed space ([Config.splitCost]), the same probabilities and costs the corrector reads
     * every word and split with. A half that is an attached prefix ([wordPrefixes]) is never a word
     * of its own. Returns the best split and its lead over the word, [SplitBack.made] when the lead
     * passes [Config.splitBackMargin]; null when there is none to weigh: no word pair data, the word
     * is not in the dictionary or is one the user kept, the next word is unknown, or no split has
     * pair evidence. Every language alike: only the dictionary and the word pairs speak.
     * A listed word is read as likely as the pair data allows (#1081): a language pack keeps only its frequent pairs, so a pair it
     * lacks with the word may just be a rarer one ([BigramModel.logProbAtMost]). Without that the Czech "toma", 8,311 times in
     * the list and with 151 pairs kept, was all but impossible before "už", and "tom a" led by 12. The app's own lists are not cut.
     * A word typed with a capital inside a sentence may be a name, listed or not (#1081, #414): the Czech "Toma" is no "Tom a",
     * "Сильверадо" no "Сильвера до". Never [SplitBack.made] then. A listed word in all capitals, or with a capital the keyboard
     * put in ([keyboardCapital]), is a name only where the list of names has it.
     *
     * A word the dictionary lacks (#414) is weighed by [result], what [correct] gave for it after [context]: see [keptUnknown].
     * Its two words need no pair evidence, but a higher lead ([Config.unknownSplitBackMargin]), and must also lead every
     * reading of it as one word by [Config.autoMargin]: a slip ("книгас") is no missed space. A split Space refuses whatever its
     * lead ([refusedAtAnyLead]) stays refused. A word counted as right ([isKnown]: a Hebrew prefix and a listed word, "לישנים")
     * is never split, listed or not. Null without [result].
     */
    fun splitBack(word: String, context: String?, next: String, result: Result? = null, keyboardCapital: Boolean = false): SplitBack? {
        val model = bigrams ?: return null
        val w = word.lower()
        val n = next.lower()
        if (keptWords.holds(w) || userWords.holds(w) || logProbOf(n) == null) return null
        val listed = lexicon.contains(w)
        if (!listed && (result == null || isKnown(w) || !keptUnknown(w, result))) return null
        val start = context?.let { model.contextId(it) }
        val whole = if (listed) atMostInContext(start, w) + atMostInContext(model.contextId(w), n) else result!!.typedScore + logProbOf(n)!!
        var best: String? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (i in 1 until w.length) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            val idA = lexicon.rank(a) ?: continue
            val idB = lexicon.rank(b) ?: continue
            if (a in wordPrefixes || b in wordPrefixes || isElided(a, b) || listed && !model.hasPair(idA, idB)) continue
            val score = logProbInContext(start, a)!! + model.logProb(idA, idB) +
                logProbInContext(idB, n)!! - config.alpha * config.splitCost
            if (score > bestScore) { bestScore = score; best = "$a $b" }
        }
        val split = best?.let { matchCase(word, it) }?.takeUnless { withheld(it) } ?: return null
        val lead = bestScore - whole
        val capitalInside = word[0].isUpperCase() && context != BigramModel.START
        if (!listed) {
            val space = split.indexOf(' ')
            val a = split.substring(0, space).lower()
            val b = split.substring(space + 1).lower()
            val idA = lexicon.rank(a)!!
            if (!model.hasPair(idA, lexicon.rank(b)!!) && refusedAtAnyLead(a, idA, b, lexicon.rank(b)!!) != null) return null

            val oneWord = result!!.suggestions.filter { it.kind != Kind.SPLIT && ' ' !in it.text }
                .maxOfOrNull { it.score + logProbInContext(model.contextId(it.text.lower()), n)!! }
            val clear = oneWord == null || bestScore - oneWord > config.autoMargin
            return SplitBack(split, lead, made = clear && lead > config.unknownSplitBackMargin && !capitalInside)
        }
        val allCapitals = word.length > 1 && word.none(Char::isLowerCase)
        val asName = capitalInside && (!allCapitals && !keyboardCapital || properNouns.lookup(w) != null)
        return SplitBack(split, lead, made = lead > config.splitBackMargin && !asName)
    }

    /**
     * Whether the word [w] the dictionary lacks, kept as typed with [result], may still be two words once the next word is known
     * ([splitBack]). A name, an abbreviation, a word drawn out, a compound and a word behind a prefix word ("незадолго") are meant as
     * one, and so is a word the user has typed before and left.
     */
    private fun keptUnknown(w: String, result: Result): Boolean =
        result.autoCorrection == null && result.typed.lower() == w && result.kept !in MEANT_AS_ONE &&
            properNouns.lookup(w) == null && nounRules?.isCompound(w) != true && (habits?.wordCount(w) ?: 0.0) <= 0.0

    /** Whether [word] alone is read as two words with the space missed, put in or offered ([missedSpace]): for the count over the whole list. */
    internal fun mayBeMissedSpace(word: String): Boolean = missedSpace(word.lower(), null, 0.0) != null

    /** The two words a rare listed word may be ([missedSpace]), and whether they go in or are only offered. */
    private class MissedSpace(val split: Suggestion, val made: Boolean)

    /**
     * The rare listed word [typed] read as two words with the space missed (#1200), before the next word is known
     * ([splitBack] weighs that one): "яне" is listed as a form of the name Яна, and "я не" is one of the most frequent
     * pairs there are. Only for a word rarer than [Config.missedSpaceLogProb] and two words the word pair data has
     * together. By [Config.missedSpaceRatio] they go in, by [Config.missedSpaceOfferRatio] they are offered; less is null.
     * After a word before, only where the pair data has the first of the two after it ("ну я", not "позвони я": there the
     * name is meant) and not the typed word. The user's [boldness] only
     * raises the bar. A few lookups, nothing is searched; every language alike.
     */
    private fun missedSpace(typed: String, context: Int?, boldness: Double): MissedSpace? {
        val model = bigrams ?: return null
        val id = lexicon.rank(typed) ?: return null
        val own = lexicon.logProb(id)
        if (own >= config.missedSpaceLogProb) return offeredSplit(typed, context)
        val bar = ln(exp(own) + exp(config.missedSpaceFloor))
        var best: String? = null
        var bestLead = config.missedSpaceOfferRatio
        for (i in 1 until typed.length) {
            val a = typed.substring(0, i)
            val b = typed.substring(i)
            val idA = lexicon.rank(a) ?: continue
            val idB = lexicon.rank(b) ?: continue
            if (a in wordPrefixes || b in wordPrefixes || isElided(a, b) || !model.hasPair(idA, idB)) continue
            val lead = model.pairShare(idA, idB)!! - bar
            if (lead >= bestLead) { bestLead = lead; best = a + " " + b }
        }
        val text = best ?: return offeredSplit(typed, context)
        val space = text.indexOf(' ')
        val inContext = splitLogProb(context, text.substring(0, space), text.substring(space + 1)) ?: return null
        val needed = config.missedSpaceRatio + maxOf(0.0, -boldness)
        val first = lexicon.rank(text.substring(0, space))!!
        val made = bestLead >= needed && (context == null || model.hasPair(context, first) && !model.hasPair(context, id))
        return MissedSpace(split(text.substring(0, space), text.substring(space + 1), inContext, config.splitCost), made)
    }

    /**
     * The listed word [typed] as two words, offered only (#1081): where the pair data was cut ([BigramModel.isCut]) [splitBack]
     * leaves many a word as typed that it would split by the pairs kept, so the two words are in the strip where they are
     * likelier than the word, read as [splitBack] reads it, after the word before.
     */
    private fun offeredSplit(typed: String, context: Int?): MissedSpace? {
        val model = bigrams?.takeIf { pairsCut } ?: return null
        var best: Suggestion? = null
        var bestScore = atMostInContext(context, typed)
        for (i in 1 until typed.length) {
            val a = typed.substring(0, i)
            val b = typed.substring(i)
            val idA = lexicon.rank(a) ?: continue
            val idB = lexicon.rank(b) ?: continue
            if (a in wordPrefixes || b in wordPrefixes || !model.hasPair(idA, idB)) continue
            val reading = split(a, b, splitLogProb(context, a, b) ?: continue, config.splitCost)
            if (reading.score > bestScore) { bestScore = reading.score; best = reading }
        }
        return best?.let { MissedSpace(it, made = false) }
    }

    /** A dictionary word read as two ([splitBack]): the two words, their lead over it, and whether that is enough. */
    data class SplitBack(val split: String, val lead: Double, val made: Boolean)

    /**
     * The word before the newest one read again once the newest, [next], is finished (#495): "th" left
     * as typed is "the" once "violin" follows it. [result] is what [correct] gave for that word when it
     * was finished, after the word [scoredAfter]; [current] is what went in for it. Each reading of it
     * (the typed word, up to [Config.recheckCandidates] corrections and completions of one word, and
     * [current]; none scored more than [Config.recheckMaxDeficit] below [current]) is scored as the
     * corrector scored it, its context part moved to [context], the word before it now, plus
     * log P([next] | reading). The best reading the next word speaks for (a higher P([next] | reading)
     * than [current]'s) and that leads [current] by [Config.recheckOfferMargin] is returned with its
     * lead; [RecheckBack.made] when the lead reaches [Config.recheckMargin]. Null when there is none, no
     * word pair data, [next] is a word the dictionary lacks, the word is one the user kept or added, or
     * [current] has no score of its own as one word (a split, #920).
     * Only the word pairs and the corrector's own scores speak: every language alike. A few lookups:
     * nothing is searched again.
     */
    fun recheckBack(result: Result, current: String, scoredAfter: String?, context: String?, next: String): RecheckBack? {
        val model = bigrams ?: return null
        val cur = current.lower()
        val typed = result.typed.lower()
        if (keptWords.holds(cur) || userWords.holds(cur) || keptWords.holds(typed) || userWords.holds(typed)) return null
        val nextId = lexicon.rank(next.lower()) ?: return null
        val readings = recheckReadings(result, typed, cur, scoredAfter)
        if (readings.size < 2) return null
        fun lp(word: String, left: String?): Double? {
            val id = lexicon.rank(word) ?: return null
            val ctx = left?.let(model::contextId) ?: return lexicon.logProb(id)
            return model.logProb(ctx, id)
        }
        // The reading's score with the word before it now: the context part moved from the word it was scored after.
        fun score(r: RecheckReading): Double {
            if (context == scoredAfter) return r.score
            val now = lp(r.text, context) ?: return r.score
            return r.score + now - lp(r.text, scoredAfter)!!
        }
        fun right(word: String): Double = model.contextId(word)?.let { model.logProb(it, nextId) } ?: lexicon.logProb(nextId)
        val mine = readings.first { it.text == cur }
        val mineRight = right(cur)
        val mineTotal = score(mine) + mineRight
        var best: RecheckReading? = null
        var bestLead = Double.NEGATIVE_INFINITY
        var bestEvidence = 0.0
        for (r in readings) {
            if (r === mine) continue
            val evidence = right(r.text) - mineRight
            val lead = score(r) + evidence + mineRight - mineTotal
            if (evidence > 0 && lead >= config.recheckOfferMargin && lead > bestLead) {
                best = r; bestLead = lead; bestEvidence = evidence
            }
        }
        val found = best ?: return null
        // A name keeps its capitals ("Paris"); any other word takes the case of the word in the text.
        val word = if (found.shown != found.shown.lower()) found.shown else matchCase(current, found.text)
        if (word == current) return null
        // An acronym or a name typed so ("TH", "Th" after a word) is kept, as [keepName] keeps it: offered only.
        val made = bestLead >= config.recheckMargin && !looksLikeName(result.typed, context) &&
            nounRules?.onlyOffers(typed, word) != true
        return RecheckBack(word, bestLead, bestEvidence, made = made)
    }

    /**
     * The readings of a finished word for [recheckBack]: its typed word, its corrections and completions
     * of one word, and the word put in ([cur]), each with the corrector's score after [scoredAfter].
     * Empty when the word put in has no such score (a split, a contraction): nothing can be weighed against it.
     */
    private fun recheckReadings(result: Result, typed: String, cur: String, scoredAfter: String?): List<RecheckReading> {
        val model = bigrams
        fun lp(word: String): Double? {
            val id = lexicon.rank(word) ?: return null
            val ctx = scoredAfter?.let { model?.contextId(it) } ?: return lexicon.logProb(id)
            return model!!.logProb(ctx, id)
        }
        // Nor has a contraction the table put in ("I'm" for "im", #921): the list holds no word with an apostrophe, and
        // "in" would beat it.
        if ('\'' in cur && lexicon.rank(cur) == null) return emptyList()
        val single = result.suggestions.filter {
            // An offered short form ("наб.", #795) is no reading of the word: it never goes in without its period.
            (it.kind == Kind.CORRECTION || it.kind == Kind.COMPLETION) && ' ' !in it.text && '.' !in it.text &&
                it.text.lower() != typed
        }
        val readings = ArrayList<RecheckReading>()
        readings += RecheckReading(typed, typed, lp(typed) ?: result.typedScore)
        single.take(config.recheckCandidates).forEach { readings += RecheckReading(it.text.lower(), it.text, it.score) }
        if (readings.none { it.text == cur }) {
            val s = single.firstOrNull { it.text.lower() == cur }
            // A split ("Ты видимо" for "Тывидимо") is no reading of one word, and the dictionary has no score
            // for it: on the typed letters' score any other reading would beat it and drop a word (#920).
            val score = s?.score ?: lp(cur) ?: return emptyList()
            readings += RecheckReading(cur, s?.text ?: cur, score)
        }
        val curScore = readings.first { it.text == cur }.score
        return readings.filter { it.text == cur || it.score - curScore > -config.recheckMaxDeficit }
    }

    /** A reading of a finished word ([recheckReadings]): lower case, as the corrector wrote it, and its score. */
    private class RecheckReading(val text: String, val shown: String, val score: Double)

    /**
     * Another reading of the word before the newest one ([recheckBack]): the [word] in the case of the
     * text, its [lead] over the word in the text, how much of it the next word gives ([evidence]), and
     * whether it is enough to put it in ([made]; else it is only offered).
     */
    data class RecheckBack(val word: String, val lead: Double, val evidence: Double, val made: Boolean)

    /**
     * Was the space between [previous] and [current] an accident? Returns the joined word
     * (with the case of [previous]) when joining is clearly more likely than two separate words.
     * [context] is the word before [previous] ([BigramModel.START] at a sentence start).
     */
    fun tryMerge(previous: String, current: String, context: String? = null): String? =
        tryMerge(listOf(previous, current), context)

    /**
     * Same for several tokens split by accidental spaces ("при в ет"). Every space is either an
     * extra press (the halves just join) or a press meant for a letter right above the space bar;
     * the word may need one more slip as well ([slipJoin], #499). The joined word must also beat
     * joining only some of the tokens ([apart]). [committed]: what went into the editor for each
     * part, when a part was corrected on its own ("ро" went in as "по"): the merge reads each such
     * part both ways and prefers the correction on a tie (#507). Null: every part as typed.
     */
    fun tryMerge(parts: List<String>, context: String? = null, committed: List<String>? = null): String? =
        merged(parts, context, committed)?.takeUnless { withheld(it) } // never into a Never suggest word (#45) or a rude one (#907)

    private fun merged(parts: List<String>, context: String?, committed: List<String>?): String? {
        if (parts.size < 2 || parts.any { it.isEmpty() || ArabicLetters.isOnlyMarks(it) }) return null
        val lower = parts.map { it.lower() }
        val start = context?.let { bigrams?.contextId(it) }
        hyphenMerge(lower, start)?.let { return matchCase(parts.joinToString(""), it) }
        val tokens = lower.mapIndexed { i, typed ->
            // A correction of one word that is a word of letters ("по", not a split "привет как").
            val fixed = committed?.getOrNull(i)?.lower()
                ?.takeIf { it != typed && it.isNotEmpty() && it.all(Char::isLetter) }
            Token(typed, listOfNotNull(fixed, typed))
        }
        val joined = bestJoin(tokens, start) ?: return null
        if (areTwoWords(lower, joined.word)) return null
        return if (joined.score > apart(tokens, 0, start) + joined.margin) matchCase(parts[0], joined.word) else null
    }

    /**
     * Whether the two [parts] are words typed apart on purpose, whatever [joined] scores (#897). Either one
     * is a common word and the other an abbreviation in capitals typed in small letters ("с ии" is no "сии";
     * it counts as common as [ABBREVIATION_LOG_PROB] at least), both more common than [joined] by
     * [APART_RATIO]. Or both have [MIN_APART_LONG] letters, are no rare words, and more common than [joined]
     * by [APART_LONG_RATIO] ("цвет очков" is no "цветочков", but "down town" is "downtown").
     *
     * Not any common word of one letter beside another word ("сказал и" is joined to "сказали"): that kept
     * 12 of 50 wrongly joined pairs of 37000 apart, but also 3 in 100 words that a space had cut in two, and
     * in the context eval (ru) a space typed for a letter was put right 93.7% of the time, not 96.3%.
     */
    private fun areTwoWords(parts: List<String>, joined: String): Boolean {
        if (parts.size != 2) return false
        val isAbbreviation = parts.map { p -> abbreviations.lookup(p)?.form?.let { f -> f.length > 1 && f.all(Char::isUpperCase) } == true }
        val logProbs = parts.mapIndexed { i, p ->
            val word = lexicon.logProb(p)
            (if (isAbbreviation[i]) maxOf(word ?: ABBREVIATION_LOG_PROB, ABBREVIATION_LOG_PROB) else word) ?: return false
        }
        val ratio = logProbs.min() - (lexicon.logProb(joined) ?: return false)
        val besideAbbreviation = parts.indices.any { i -> isAbbreviation[1 - i] && logProbs[i] >= COMMON_LOG_PROB }
        return besideAbbreviation && ratio >= APART_RATIO ||
            parts.all { it.length >= MIN_APART_LONG } && ratio >= APART_LONG_RATIO && logProbs.min() >= KNOWN_LOG_PROB
    }

    /**
     * A part of a merge: the letters [typed], and the words it may stand for, the correction it went
     * in as first ([tryMerge], #507), then [typed] itself.
     */
    private class Token(val typed: String, val readings: List<String>)

    /**
     * A reading of some tokens: the word they stand for and its score in context. [margin]: the lead
     * it needs over the other readings of the tokens ([apart]) to be the merge.
     */
    private data class Reading(val word: String, val score: Double, val margin: Double = 0.0)

    /** The best word [tokens] make together, every space between them an accident, in [context]. */
    private fun bestJoin(tokens: List<Token>, context: Int?): Reading? {
        var best: Reading? = null
        // Halves of a known misspelling ("дес твительно") make its right word, if that is one word.
        // Not when every half is a word: "will be live" must not become "believe" (#209 review).
        val fixMisspelling = !tokens.all { isKnown(it.typed) }
        fun consider(joined: String, cost: Double) {
            if (hyphens.isDominated(joined)) return
            val listed = if (keepsMisspelling(joined)) null else misspellings.fixOf(joined)
            // A misspelling whose right form is apart ("ктоб", "кто б"), learned by use or not, is no join (#753).
            if (listed != null && ' ' in listed) return
            val fix = if (fixMisspelling) listed else null
            val word = fix ?: joined
            val lp = logProbInContext(context, word) ?: return
            val score = lp - config.alpha * cost
            // Strictly better: on a tie the reading of a corrected part, tried first, stays (#507).
            if (score > (best?.score ?: Double.NEGATIVE_INFINITY)) best = Reading(word, score, config.mergeMargin)
        }
        fun join(i: Int, acc: String, cost: Double) {
            if (i == tokens.size) { consider(acc, cost); return }
            for (part in tokens[i].readings) {
                join(i + 1, acc + part, cost + config.mergeCost)
                for (x in lettersNearSpace) join(i + 1, acc + x + part, cost + spaceSubCost(x))
            }
        }
        for (part in tokens[0].readings) join(1, part, 0.0)
        // A word the parts make as they are is the merge, as before (#499): a word a slip further
        // took it over far more often wrongly ("алге ре" -> "лагере", "e abled" -> "enables").
        return best ?: slipJoin(tokens, context)
    }

    /**
     * The best word [tokens], as typed, make with a slip more than the spaces, when they make none
     * without (#499): "ан мауия" is "анимация", a space for "и" and "у" for its neighbour "ц". One
     * search of the dictionary reads
     * each space as nothing or as any letter near the space bar ([Typing.spaceSlips]), the same costs
     * as the exact join. The slips must cost at most [Config.mergeSlipMaxCost], twice that in a word
     * of [MIN_TWO_SLIP_MERGE] letters or more with a lead of [Config.longWordLead] (as a long word
     * corrected alone, [autoMaxCostFor]), and the word must lead every other word found by
     * [Config.mergeSlipLead] (by [Config.longWordLead] with two slips). A word found alone needs no
     * such lead; like every merge, it still needs its lead over the parts read apart ([merged],
     * [apart]), where each unknown part is read as its best correction. Never when every part is a
     * word: two real words typed apart are far more often meant than a word two errors away. Null
     * when no word does.
     */
    private fun slipJoin(tokens: List<Token>, context: Int?): Reading? {
        if (tokens.all { isKnown(it.typed) }) return null
        val typed = tokens.joinToString(" ") { it.typed }
        val letters = typed.length - (tokens.size - 1)
        if (letters < MIN_SLIP_MERGE) return null
        var best: Reading? = null
        var bestSlips = 0.0
        var second = Double.NEGATIVE_INFINITY
        for ((id, slips, cost) in slipHits(typed, letters)) {
            val word = lexicon.word(id)
            val lp = logProbInContext(context, word) ?: continue
            val score = lp - config.alpha * (cost + config.mergeSlipCost)
            val top = best
            if (top == null || score > top.score) {
                if (top != null) second = maxOf(second, top.score)
                best = Reading(word, score, config.mergeMargin); bestSlips = slips
            } else {
                second = maxOf(second, score)
            }
        }
        val top = best ?: return null
        if (bestSlips <= config.mergeSlipMaxCost) return top.takeIf { it.score > second + config.mergeSlipLead }
        return top.copy(margin = config.longWordLead).takeIf { it.score > second + config.longWordLead }
    }

    /**
     * The dictionary words a slip or two from the parts [typed] (joined by their spaces, [letters]
     * letters in all), for [slipJoin], whatever the word before: each found once ([mergeSearches]).
     * The exact join (no slip) is left out: [bestJoin] reads it itself.
     */
    private fun slipHits(typed: String, letters: Int): List<SlipHit> = mergeSearches().slips(typed) {
        val maxSlips = if (letters >= MIN_TWO_SLIP_MERGE) 2 * config.mergeSlipMaxCost else config.mergeSlipMaxCost
        // The slips alone: each space read as whatever costs nothing ([Typing.freeSpaces]).
        val search = TrieSearch(Typing(typed, null, freeSpaces = true), maxCost = maxSlips, completionMaxCost = NO_COMPLETIONS)
        search.run()
        mergeSearchCount.incrementAndGet()
        val withSpaces = Typing(typed, null)
        search.corrections.mapNotNull { (id, slips) ->
            if (slips < COST_EPSILON || hyphens.isDominated(lexicon.word(id))) null
            else SlipHit(id, slips, weightedCost(lexicon.word(id), withSpaces))
        }
    }

    /** A word [slipHits] found: its [id], what its [slips] cost alone, and its whole [cost] with the spaces. */
    private data class SlipHit(val id: Int, val slips: Double, val cost: Double)

    /**
     * Dictionary searches of merges (#499 review): the IME asks [tryMerge] for the last two or three
     * parts on every space, and a merge reads the same parts in several groupings and contexts
     * ([apart]). A search depends only on the letters and what [stamp] holds, so each runs once.
     */
    private class MergeSearches(val stamp: List<Any?>) {
        private val slipHits = HashMap<String, List<SlipHit>>()
        private val corrections = HashMap<String, Map<Int, Double>>()

        @Synchronized fun slips(typed: String, search: () -> List<SlipHit>): List<SlipHit> =
            slipHits[typed] ?: search().also { trim(slipHits); slipHits[typed] = it }

        @Synchronized fun corrections(word: String, search: () -> Map<Int, Double>): Map<Int, Double> =
            corrections[word] ?: search().also { trim(corrections); corrections[word] = it }

        private fun trim(map: HashMap<String, *>) { if (map.size >= MAX_MERGE_SEARCHES) map.clear() }
    }

    @Volatile private var searches: MergeSearches? = null

    /**
     * The [MergeSearches] still good for the corrector as it is now: the costs follow the user's
     * [habits] and the keys' places ([useGeometry]).
     */
    @Synchronized private fun mergeSearches(): MergeSearches {
        val me = habits
        val stamp = listOf(changes.get(), me, me?.version, keys)
        searches?.takeIf { it.stamp == stamp }?.let { return it }
        return MergeSearches(stamp).also { searches = it }
    }

    /** How many words [correct] has searched, not found worked out already ([latest]); for the tests. */
    internal val searchCount = AtomicLong()

    /** How many dictionary searches merges have run ([MergeSearches]); for the tests. */
    internal val mergeSearchCount = AtomicLong()

    /**
     * The best score of the other readings of [tokens] from [from] on, in [context]: each token a
     * word of its own, or some of them, but not all, one word ("No o e" is "No one", not "Noone",
     * #109). Each word is scored in the context of the one before it, the word it is read as: a
     * token the dictionary lacks is read as its best correction ([readingInContext]).
     */
    private fun apart(tokens: List<Token>, from: Int, context: Int?): Double {
        if (from == tokens.size) return 0.0
        var best = Double.NEGATIVE_INFINITY
        for (to in from + 1..tokens.size) {
            if (from == 0 && to == tokens.size) continue // all of them one word: the merge itself
            val readings = if (to == from + 1) tokens[from].readings.map { readingInContext(context, it) }
            else listOfNotNull(bestJoin(tokens.subList(from, to), context))
            for (reading in readings) best = maxOf(best, reading.score + apart(tokens, to, bigrams?.contextId(reading.word)))
        }
        return best
    }

    /** [id]: the dictionary's id of [word] when the caller looked it up already. */
    private fun logProbInContext(context: Int?, word: String, id: Int = lexicon.idOf(word)): Double? {
        if (id == WordIndex.ABSENT) return logProbOf(word)
        return if (context == null) lexicon.logProb(id) else bigrams!!.logProb(context, id)
    }

    /** [logProbInContext] of a word [logProbOf] knows, a pair the data may have cut off read as high as it may have been ([BigramModel.logProbAtMost]). */
    private fun atMostInContext(context: Int?, word: String): Double {
        val id = lexicon.rank(word)
        return if (context == null || id == null) logProbInContext(context, word)!! else bigrams!!.logProbAtMost(context, id)
    }
    /** A token read as its own word: its probability in context if known, else its best reading. */
    private fun scoreInContext(context: Int?, word: String): Double = readingInContext(context, word).score

    /** [scoreInContext], with the word the token is read as: itself, or its best correction. */
    private fun readingInContext(context: Int?, word: String): Reading =
        if (lexicon.contains(word)) Reading(word, logProbInContext(context, word)!!) else bestReading(word, context)

    /**
     * The most plausible reading of a single token and its score, for comparisons. Corrections are
     * scored in [context] like the joined word they compete with, so context is fair to both. The
     * word is the token itself when it is read as a word the dictionary lacks.
     */
    private fun bestReading(word: String, context: Int? = null): Reading {
        logProbOf(word)?.let { return Reading(word, it) }
        val corrections = mergeSearches().corrections(word) {
            // Keys costed by distance alone: a far-key word does not make two tokens look like two words (#321).
            mergeSearchCount.incrementAndGet()
            TrieSearch(Typing(word, null, farCap = MAX_SUB_COST)).also { it.run() }.corrections
        }
        fun lp(id: Int) = if (context == null) lexicon.logProb(id) else bigrams!!.logProb(context, id)
        val bestCorrection = corrections.maxByOrNull { (id, cost) -> lp(id) - config.alpha * cost }
            ?.let { (id, cost) -> Reading(lexicon.word(id), lp(id) - config.alpha * cost) }
        val unseen = context?.let { config.unseenContextWeight * bigrams!!.unseenLogWeight(it) } ?: 0.0
        val asTyped = Reading(word, outOfDictionaryScore(word) + unseen - config.mergeUnknownPenalty)
        val corrected = bestCorrection ?: Reading(word, UNKNOWN_WORD_SCORE)
        return if (corrected.score >= asTyped.score) corrected else asTyped
    }

    /**
     * Glued words: "приветкак" -> "привет как", or a letter typed instead of the space. Each is
     * scored in [context] like the corrections it competes with ([splitLogProb], #293).
     */
    private fun splits(typed: String, context: Int?): List<Suggestion> {
        if (typed.length < 3) return emptyList()
        val out = ArrayList<Suggestion>()
        for (i in 1 until typed.length) {
            val left = typed.substring(0, i)
            if (logProbOf(left) == null) continue
            splitLogProb(context, left, typed.substring(i))?.let { lp ->
                out += split(left, typed.substring(i), lp, config.splitCost)
            }
            if (i < typed.length - 1) {
                val cost = spaceSubCost(typed[i])
                if (cost < MAX_SUB_COST) {
                    val right = typed.substring(i + 1)
                    splitLogProb(context, left, right)?.let { lp -> out += split(left, right, lp, cost) }
                }
            }
        }
        return out
    }

    /**
     * [slipSplits] for a word of one letter glued before or after the word with the slip (#414): "вболен" is "в более" and
     * "вдорогк" "в дороге", where the word pair data has the two words. Before, the letter was dropped with the slip
     * ("дорогу"), and a lost word is easily missed. The frequent pairs are read by [phraseSlips]. The slip is a near key.
     */
    private fun letterSlipSplits(typed: String, typing: Typing, context: Int?): List<Suggestion> {
        val pairs = bigrams
        if (pairs == null || typed.length < MIN_LETTER_SLIP_SPLIT) return emptyList()
        val out = ArrayList<Suggestion>()
        fun consider(letter: String, rest: String, first: Boolean) {
            val letterId = lexicon.rank(letter)?.takeIf { it < GLUED_FIRST_WORDS && letter !in wordPrefixes } ?: return
            for (id in oneEditWords(rest)) {
                val word = lexicon.word(id)
                if (word.length != rest.length || !(if (first) pairs.hasPair(letterId, id) else pairs.hasPair(id, letterId))) continue
                val left = if (first) letter else word
                val right = if (first) word else letter
                val cost = weightedCost(left + right, typing)
                if (cost > config.oneSlipCost) continue
                splitLogProb(context, left, right)?.let { out += split(left, right, it, config.splitCost + config.slipSplitCost + cost) }
            }
        }
        consider(typed.take(1), typed.drop(1), first = true)
        consider(typed.takeLast(1), typed.dropLast(1), first = false)
        return out
    }

    /**
     * Glued words with one slip in one of them (#293): "длятелефога" -> "для телефона", "ofthw" ->
     * "of the". One half is a dictionary word as typed; the other, of [MIN_SLIPPED_HALF] letters or
     * more, is a dictionary word one edit away ([oneEditWords]). The slip costs what it costs in any
     * correction ([weightedCost], the touches included), at most [Config.oneSlipCost], and the
     * missed space [Config.splitCost] and [Config.slipSplitCost] on top. A prefix attached to the
     * next word ([wordPrefixes]) is never a word of its own. [compute] looks for these only when
     * no dictionary word is one slip from the whole word. A frequent pair may have a shorter half
     * or a far key ([phraseSlips], #414).
     */
    private fun slipSplits(typed: String, typing: Typing, context: Int?): List<Suggestion> {
        if (typed.length < MIN_SLIP_SPLIT) return emptyList()
        val out = ArrayList<Suggestion>()
        fun consider(left: String, right: String) {
            if (left in wordPrefixes || right in wordPrefixes) return
            val cost = weightedCost(left + right, typing)
            if (cost > config.oneSlipCost) return
            splitLogProb(context, left, right)?.let { lp -> out += split(left, right, lp, config.splitCost + config.slipSplitCost + cost) }
        }
        for (i in MIN_EXACT_HALF..typed.length - MIN_EXACT_HALF) {
            val left = typed.substring(0, i)
            val right = typed.substring(i)
            if (right.length >= MIN_SLIPPED_HALF && lexicon.contains(left)) {
                for (id in oneEditWords(right)) lexicon.word(id).takeIf { it.length >= MIN_SLIPPED_HALF }?.let { consider(left, it) }
            }
            if (left.length >= MIN_SLIPPED_HALF && lexicon.contains(right)) {
                for (id in oneEditWords(left)) lexicon.word(id).takeIf { it.length >= MIN_SLIPPED_HALF }?.let { consider(it, right) }
            }
        }
        return out
    }

    /**
     * The frequent word pairs of the pair data ([BigramModel.frequentPairs], at least
     * [MIN_PHRASE_SHARE] of all pairs) written without the space ("тоесть", "хотябы"), as a trie
     * ([words]) and with the two words each stands for ([left], [right]); built with the corrector
     * (#414). Both words have [MIN_EXACT_HALF] letters or more, neither is an attached prefix
     * ([wordPrefixes]), and the letters together are no dictionary word ("потом" stays a word).
     * Null without pair data. The halves are kept as the dictionary's ids, both in one Long per glued
     * word: a mapped dictionary (#644) makes each word it is asked for a String of its own, which
     * kept here would take about a megabyte.
     */
    private class GluedPairs(val words: Lexicon, private val halves: LongArray) {
        /** The dictionary id of the first word of the glued word [id] of [words]. */
        fun left(id: Int): Int = (halves[id] ushr Int.SIZE_BITS).toInt()

        /** The dictionary id of the second word. */
        fun right(id: Int): Int = halves[id].toInt()
    }

    // Built with the corrector, off the typing path, like [prefixWordSet]: built lazily it would stall
    // the first unknown word, and a Space that waits for that word on the main thread.
    private val gluedPairs: GluedPairs? = buildGluedPairs(oneLetter = false)

    /**
     * As [gluedPairs], for the frequent pairs with a word of one letter ("я говорил", "in a"), of at least
     * [MIN_SLIP_SPLIT] letters together (#414). Apart from them: here a slip may be only a near key.
     */
    private val oneLetterPairs: GluedPairs? = buildGluedPairs(oneLetter = true)

    /** [BigramModel.isCut], read with the corrector for the same reason (#1081): the first call goes through the pair counts. */
    private val pairsCut: Boolean = bigrams?.isCut == true

    /** The glued pairs as (letters, first word id, second word id), in their order: what a test compares (#644 stage 2). */
    internal fun gluedPairList(): List<Triple<String, Int, Int>> =
        gluedPairs?.let { g -> (0 until g.words.size).map { Triple(g.words.word(it), g.left(it), g.right(it)) } }.orEmpty()

    private fun buildGluedPairs(oneLetter: Boolean): GluedPairs? {
        val model = bigrams ?: return null
        val counts = HashMap<String, Long>()
        val halves = HashMap<String, Long>()
        for ((a, b, count) in model.frequentPairs(MIN_PHRASE_SHARE)) {
            val left = lexicon.word(a)
            val right = lexicon.word(b)
            if ((minOf(left.length, right.length) < MIN_EXACT_HALF) != oneLetter || left in wordPrefixes || right in wordPrefixes) continue
            if (isElided(left, right)) continue
            val glued = left + right
            if (oneLetter && glued.length < MIN_SLIP_SPLIT) continue
            if (lexicon.contains(glued)) continue
            // Letters that two pairs spell alike stand for the more frequent one.
            if (count > (counts[glued] ?: 0L)) {
                counts[glued] = count.toLong()
                halves[glued] = (a.toLong() shl Int.SIZE_BITS) or (b.toLong() and INT_MASK)
            }
        }
        val words = Lexicon.build(counts)
        return GluedPairs(words, LongArray(words.size) { halves.getValue(words.word(it)) })
    }

    /**
     * The words of [ranked] that need one key far from the one pressed where [typed], every letter as pressed, is a
     * frequent pair without its space ([gluedPairs]): they are no rivals of the pair (#1062). "теже" is "те же", not
     * "тебе" (ж for б), which scored higher only for being one word: two words cost two probabilities. Never a word
     * more than [Config.farKeyOverPair] ahead, a spelling slip, or a fix the user makes by hand ([trustedFix]).
     */
    private fun farKeyRivals(typed: String, ranked: List<Suggestion>): Set<String> {
        if (gluedPairs?.words?.contains(typed) != true) return emptySet()
        val pair = ranked.firstOrNull { it.kind == Kind.SPLIT && it.text.replace(" ", "") == typed && isKnownPair(it.text) } ?: return emptySet()
        return ranked.filter {
            it.kind == Kind.CORRECTION && it.cost > config.oneSlipCost && it.score - pair.score <= config.farKeyOverPair &&
                isOneFarKey(typed, it.text) && !isSpellingSlipOf(typed, it.text) && !trustedFix(typed, it.text)
        }.mapTo(HashSet()) { it.text }
    }

    /**
     * The frequent pair one key from [typed], a word of [MIN_PHRASE_RIVAL] letters with its space missed as well, that is
     * offered second where the word that leads [strip] needs a farther key than the pair does (#1062): "теде" goes in as "тебе",
     * with "те же" (ж next to д) in view. Longer words are read so by [slipSplits] and [phraseSlips]. Null when there is none.
     */
    private fun nearPair(typed: String, typing: Typing, context: Int?, strip: List<Suggestion>): Suggestion? {
        val first = strip.firstOrNull()?.takeIf { it.kind == Kind.CORRECTION && it.text.length == typed.length } ?: return null
        if (typed.length != MIN_PHRASE_RIVAL) return null
        val spaceCost = config.splitCost + config.slipSplitCost
        return phraseSlips(typed, typing, context, MIN_PHRASE_RIVAL).filter { it.text.length == typed.length + 1 && it.cost - spaceCost < first.cost }
            .maxByOrNull { it.score }?.takeIf { it.cost - spaceCost <= config.oneSlipCost }
    }

    /**
     * The word [typed] is without its last letter, where [picked], about to go in or to lead the strip, needs that last letter typed on a far
     * key instead and leads by less than [Config.lostLetterLead] (#895): "приехат" is "приехать", not "приехал" (л for т).
     * A finger that misses a key hits its neighbour; a far one is much rarer than a press that is lost. Null where
     * [picked] stays: the last letter is a neighbour's or a spelling slip, or the longer word is far less likely.
     */
    private fun lostLastLetter(typed: String, picked: String?, ranked: List<Suggestion>): Suggestion? {
        if (typed.length < MIN_LOST_LETTER || picked == null) return null
        val far = ranked.firstOrNull { it.text == picked && it.kind == Kind.CORRECTION } ?: return null
        if (far.cost <= config.oneSlipCost || !far.text.startsWith(typed.dropLast(1)) || !isOneFarKey(typed, far.text, LOST_LETTER_KEY_DISTANCE) ||
            isSpellingSlipOf(typed, far.text)
        ) return null
        return ranked.filter {
            it.kind == Kind.COMPLETION && isOneLetterLonger(it.text, typed) && lexicon.contains(it.text) &&
                far.score - it.score < config.lostLetterLead
        }.maxByOrNull { it.score }
    }

    /**
     * The word one neighbour key from [typed] that goes in before [picked], which needs a whole slip more
     * ([SLIP_BEFORE_COMMON_COST]) and leads by less than [SLIP_BEFORE_COMMON_LEAD] only for being more common
     * (#923): "чеоно" is "черно" (о for р), not "верно" (ч for в as well), and "miseum"
     * is "museum", not the start of "museums". Counted with the touches of the typed letters
     * known, so only then. It may score below the typed word: [picked] was going in there, and was the word meant
     * in none of 82 such cases, this one in 75. Null where [picked] stays.
     */
    private fun neighbourSlipBefore(typed: String, picked: String?, ranked: List<Suggestion>): Suggestion? {
        val dear = ranked.firstOrNull { it.text == picked && it.kind != Kind.SPLIT } ?: return null
        val near = ranked.firstOrNull { it.kind == Kind.CORRECTION && isNeighbourSlips(typed, it.text) && isOneEdit(typed, it.text) && lexicon.contains(it.text) }
        return near?.takeIf {
            slipsOf(dear) - slipsOf(it) >= SLIP_BEFORE_COMMON_COST && dear.score - it.score < SLIP_BEFORE_COMMON_LEAD &&
                spellingKey(it.text) != spellingKey(dear.text)
        }
    }

    /**
     * The word one far key from [typed] that goes in before [picked], which needs two changes, or is a letter longer or
     * shorter (#1134): "תודח" at the start of a message is "תודה", not "תודיע", and "ехть" is "есть", not "ехать", only where
     * it leads. The keys drop a far word from the choice ([byKeyDistance]), so [picked] never had to lead it. It must be the
     * best of the other readings ([FAR_BEFORE_NEXT_LEAD]), the longer forms of [picked] left out. Null where [picked] stays: a word of the typed length one
     * near key away has its own rule ([overFarKey]).
     */
    private fun farKeyBefore(typed: String, picked: String?, ranked: List<Suggestion>): Suggestion? {
        val pick = ranked.firstOrNull { it.text == picked && it.kind != Kind.SPLIT } ?: return null
        val oneChange = isOneEdit(typed, pick.text)
        if (oneChange && pick.text.length == typed.length) return null
        val others = ranked.filter { spellingKey(it.text) != spellingKey(pick.text) }
        val far = others.firstOrNull() ?: return null
        if (far.kind != Kind.CORRECTION || far.text.length != typed.length || far.cost <= config.oneSlipCost || !isOneEdit(typed, far.text) ||
            isNeighbourSlips(typed, far.text) || !lexicon.contains(far.text) || !lexicon.contains(pick.text) || trustedFix(typed, pick.text)
        ) return null
        // A longer form of [picked] needs the same changes and more letters after them ("תודיעי" of "תודיע"): it falls with it.
        val next = others.firstOrNull {
            spellingKey(it.text) != spellingKey(far.text) && !(it.kind == Kind.COMPLETION && it.text.startsWith(pick.text))
        }
        if (next != null && far.score - next.score < FAR_BEFORE_NEXT_LEAD) return null
        return far.takeIf { it.score - pick.score >= if (oneChange) FAR_BEFORE_OTHER_LENGTH_LEAD else FAR_BEFORE_TWO_CHANGES_LEAD }
    }

    /** Whether [word] is [typed] with one letter typed on a key more than [distance] away from its own. */
    private fun isOneFarKey(typed: String, word: String, distance: Double = FAR_KEY_DISTANCE): Boolean {
        if (word.length != typed.length) return false
        val at = typed.indices.singleOrNull { typed[it] != word[it] } ?: return false
        return (geometry.neighbourDistance(typed[at], word[at]) ?: Double.MAX_VALUE) > distance
    }

    /**
     * Glued words with one slip that [slipSplits] does not look for (#414), when the two words are
     * a frequent pair ([gluedPairs]): the slip may fall in a word of two letters ("ьоесть" -> "то
     * есть", ь next to т) or be a key far from the right one ("хотабы" -> "хотя бы", а for я), up to
     * [Config.farSubCost]. The pair data stands in for the length the slipped half lacks. Costed and
     * scored as [slipSplits] does. A far key costs more than one slip ([Config.oneSlipCost]); those
     * are offered, never put in on their own ([compute]): the split cost and the far key together
     * cost more than [Config.autoMaxCost] allows, so as the best candidate one would only keep the
     * typed word in place of a correction that could replace it. One that leads clearly may still go
     * in ([Config.farSplitLead]). A pair with a word of one letter ([oneLetterPairs], "яговооил" -> "я
     * говорил") is read with a near key only: before, the letter was dropped ("говорил").
     */
    private fun phraseSlips(typed: String, typing: Typing, context: Int?, minLength: Int = MIN_SLIP_SPLIT): List<Suggestion> {
        if (typed.length < minLength) return emptyList()
        val out = ArrayList<Suggestion>()
        fun search(glued: GluedPairs, maxCost: Double) {
            for (id in oneEditWords(typed, glued.words)) {
                val cost = weightedCost(glued.words.word(id), typing)
                if (cost > maxCost) continue
                val left = lexicon.word(glued.left(id))
                val right = lexicon.word(glued.right(id))
                splitLogProb(context, left, right)?.let { lp -> out += split(left, right, lp, config.splitCost + config.slipSplitCost + cost) }
            }
        }
        gluedPairs?.let { search(it, config.farSubCost) }
        oneLetterPairs?.let { search(it, config.oneSlipCost) }
        return out
    }

    /** What [phraseReadings] found: [all] of them, and the texts of those that never go in on their own. */
    private class PhraseReadings(val all: List<Suggestion> = emptyList(), val offeredOnly: Set<String> = emptySet())

    /**
     * Glued words around a frequent pair ([gluedPairs]) with one error more than [phraseSlips] reads (#414),
     * looked for only where no split into a pair the pair data has was found:
     * - two near keys hit for others ("вскде" -> "все же");
     * - a letter hit for the space, and a near key ("кактмнн" -> "как мне");
     * - two missed spaces, with at most one near key: the pair and a word before or after it, typed right
     *   ("онабыладома"). Where the pair data does not have that word beside the pair, it must be one of the
     *   [COMMON_THIRD_WORDS] most common words, and the three words are only offered ("Конечножкдумал").
     * Each slip is a key in place of another, so the walk along the trie of the pairs stays small. Unlike a far
     * key, such a reading stays among the candidates though it costs too much to go in: it was right far
     * more often than the word that would have gone in instead.
     */
    private fun phraseReadings(typed: String, typing: Typing, context: Int?): PhraseReadings {
        val glued = gluedPairs
        if (glued == null || typed.length < MIN_SLIP_SPLIT) return PhraseReadings()
        val all = ArrayList<Suggestion>()
        val offeredOnly = HashSet<String>()
        fun add(cost: Double, vararg words: String) {
            val logProb = phraseLogProb(context, words.asList()) ?: return
            all += Suggestion(words.joinToString(" "), logProb - config.alpha * cost, cost, Kind.SPLIT)
        }
        fun left(id: Int) = lexicon.word(glued.left(id))
        fun right(id: Int) = lexicon.word(glued.right(id))

        nearKeyWalk(glued.words, typed, typing, 0, 2) { id, end, slips, cost ->
            if (end == typed.length && slips == 2) add(config.splitCost + config.slipSplitCost + cost, left(id), right(id))
        }
        for (i in MIN_EXACT_HALF until typed.length - MIN_EXACT_HALF) {
            val space = spaceSubCost(typed[i])
            if (space > config.oneSlipCost) continue
            nearKeyWalk(glued.words, typed.removeRange(i, i + 1), typing, 0, 1, leftOutAt = i) { id, end, slips, cost ->
                if (end == typed.length - 1 && slips == 1 && lexicon.word(glued.left(id)).length == i) {
                    add(space + config.slipSplitCost + cost, left(id), right(id))
                }
            }
        }
        pairReadings(typed, typing) { left, right, cost -> add(cost, left, right) }
        // The word beside the pair, typed right: whether the pair data has it there, or null for one too rare to guess.
        fun beside(word: String, id: Int, paired: Boolean): Boolean? = when {
            paired -> true
            word.length >= MIN_THIRD_WORD && id < COMMON_THIRD_WORDS -> false
            else -> null
        }
        fun addThree(known: Boolean, slips: Int, cost: Double, vararg words: String) {
            if (!known) offeredOnly += words.joinToString(" ")
            add(2 * config.splitCost + (if (slips > 0) config.slipSplitCost else 0.0) + cost, *words)
        }
        nearKeyWalk(glued.words, typed, typing, 0, 1) { id, end, slips, cost ->
            if (end > typed.length - MIN_EXACT_HALF) return@nearKeyWalk
            val last = typed.substring(end)
            val lastId = lexicon.rank(last) ?: return@nearKeyWalk
            val known = beside(last, lastId, bigrams?.hasPair(glued.right(id), lastId) == true) ?: return@nearKeyWalk
            addThree(known, slips, cost, left(id), right(id), last)
        }
        for (i in MIN_EXACT_HALF..typed.length - 2 * MIN_EXACT_HALF) {
            val first = typed.substring(0, i)
            val firstId = lexicon.rank(first) ?: continue
            nearKeyWalk(glued.words, typed, typing, i, 1) { id, end, slips, cost ->
                if (end != typed.length) return@nearKeyWalk
                val known = beside(first, firstId, bigrams?.hasPair(firstId, glued.left(id)) == true) ?: return@nearKeyWalk
                addThree(known, slips, cost, first, left(id), right(id))
            }
        }
        return PhraseReadings(all, offeredOnly)
    }

    /**
     * The first two kinds of [phraseReadings] for any two words the pair data has together, frequent or not (#414): a near
     * key in each word ("немеюкагда" -> "немею когда"), and a letter hit for the space with a near key in one of the words
     * ("этусчоду" -> "эту воду"). The halves are looked up in the dictionary itself, so no table of the pairs is kept.
     */
    private fun pairReadings(typed: String, typing: Typing, found: (left: String, right: String, cost: Double) -> Unit) {
        val pairs = bigrams ?: return
        class Half(val id: Int, val slips: Int, val cost: Double)
        fun halves(s: String, from: Int, leftOutAt: Int): List<Half> {
            val out = ArrayList<Half>()
            nearKeyWalk(lexicon, s, typing, from, 1, leftOutAt) { id, end, slips, cost -> if (end == s.length) out += Half(id, slips, cost) }
            return out
        }
        fun pair(i: Int, rest: String, leftOutAt: Int, slips: Int, cost: Double) {
            val lefts = halves(typed.substring(0, i), 0, Int.MAX_VALUE)
            if (lefts.isEmpty()) return
            for (r in halves(rest, i, leftOutAt)) for (l in lefts) {
                if (l.slips + r.slips != slips || !pairs.hasPair(l.id, r.id)) continue
                val left = lexicon.word(l.id)
                val right = lexicon.word(r.id)
                if (left !in wordPrefixes && right !in wordPrefixes && !isElided(left, right)) found(left, right, cost + config.slipSplitCost + l.cost + r.cost)
            }
        }
        for (i in MIN_EXACT_HALF..typed.length - MIN_EXACT_HALF) {
            pair(i, typed, Int.MAX_VALUE, slips = 2, config.splitCost)
            if (i == typed.length - MIN_EXACT_HALF) break
            val space = spaceSubCost(typed[i])
            if (space <= config.oneSlipCost) pair(i, typed.removeRange(i, i + 1), i, slips = 1, space)
        }
    }

    /**
     * Walks [dict] along [s] from [from] on, a letter for a letter, with at most [maxSlips] near keys hit for
     * others (each at most [Config.oneSlipCost]), and calls [found] with each word on the way: its id, where in
     * [s] it ends, its slips and their cost. [leftOutAt]: the letter of [typing] that [s] was cut at, as [typing]
     * knows the costs by the place of each letter.
     */
    private fun nearKeyWalk(
        dict: Lexicon, s: String, typing: Typing, from: Int, maxSlips: Int, leftOutAt: Int = Int.MAX_VALUE,
        found: (id: Int, end: Int, slips: Int, cost: Double) -> Unit,
    ) {
        fun walk(node: Int, pos: Int, slips: Int, cost: Double) {
            val id = dict.wordAt(node)
            if (id >= 0) found(id, pos, slips, cost)
            if (pos == s.length) return
            var child = dict.firstChild(node)
            while (child >= 0) {
                val ch = dict.nodeChar(child)
                if (ch == s[pos]) walk(child, pos + 1, slips, cost)
                else if (slips < maxSlips) {
                    val slip = typing.subRow(ch)[if (pos < leftOutAt) pos + 1 else pos + 2]
                    if (slip <= config.oneSlipCost) walk(child, pos + 1, slips + 1, cost + slip)
                }
                child = dict.nextSibling(child)
            }
        }
        walk(Lexicon.ROOT, from, 0, 0.0)
    }

    /** Whether [text] is two dictionary words that the word pair data has together. */
    private fun isKnownPair(text: String): Boolean {
        val space = text.indexOf(' ')
        val left = lexicon.rank(text.substring(0, space)) ?: return false
        val right = lexicon.rank(text.substring(space + 1)) ?: return false
        return bigrams?.hasPair(left, right) == true
    }

    /**
     * The right forms of the known misspellings ([misspellings]) that [typed] reaches at the usual
     * typing cost ([weightedCost], at most [maxCost]), each with the misspelling it stands for (#404):
     * "аобщем" is "вобщем" with а for в, so "в общем". The misspellings are left out of the
     * dictionary ([Lexicon.load]) and the trie search never finds them; their right form is what is
     * offered, never the misspelling. It is scored like any candidate of its kind, in [context]
     * ([phraseLogProb]), at the cost of typing the misspelling and [Config.misspellingSlipCost] on
     * top. [typed] itself is no misspelling (the table puts that right on its own), nor one the
     * user kept as a word. Past [nearCost], up to [farCost], only a hyphen written for a space
     * ([isHyphenForSpace], #621) is reached, marked far.
     */
    private fun misspellingSlips(typed: String, typing: Typing, context: Int?, nearCost: Double, farCost: Double): List<MisspellingSlip> {
        val out = ArrayList<MisspellingSlip>()
        for (wrong in misspellings.words) {
            if (wrong == typed || keepsMisspelling(wrong)) continue
            val slip = weightedCost(wrong, typing)
            if (slip > farCost) continue
            val right = misspellings.fixOf(wrong) ?: continue
            val far = slip > nearCost
            if (far && !isHyphenForSpace(wrong, right)) continue
            val logProb = phraseLogProb(context, right.split(' ')) ?: continue
            val kind = if (' ' in right) Kind.SPLIT else Kind.CORRECTION
            val cost = slip + config.misspellingSlipCost
            out += MisspellingSlip(wrong, far, Suggestion(right, logProb - config.alpha * cost, cost, kind))
        }
        return out
    }

    /** A known misspelling [wrong] the typed word reaches, [far] past one slip, and its right form [right] as offered. */
    private data class MisspellingSlip(val wrong: String, val far: Boolean, val right: Suggestion)

    /** log P of [words] in a row after [context], each read after the one before it; null when one is no word. */
    private fun phraseLogProb(context: Int?, words: List<String>): Double? {
        var ctx = context
        var sum = 0.0
        for (w in words) {
            val id = lexicon.idOf(w) // once for both, as in [splitLogProb]
            sum += logProbInContext(ctx, w, id) ?: return null
            ctx = bigrams?.contextId(w, id, lexicon)
        }
        return sum
    }

    /**
     * Ids of the words of [dict] (the dictionary unless another is given) one edit from [s]
     * ([isOneEdit]: a letter in place of another, one left out, one extra, two neighbours swapped),
     * [s] itself left out. The trie is walked along
     * [s], leaving it at most once, so the walk visits about as many nodes as [s] has letters times
     * the letters of the alphabet.
     */
    private fun oneEditWords(s: String, dict: Lexicon = lexicon): Set<Int> {
        val out = HashSet<Int>()
        fun childOf(node: Int, ch: Char): Int {
            var c = dict.firstChild(node)
            while (c >= 0 && dict.nodeChar(c) != ch) c = dict.nextSibling(c)
            return c
        }
        // The rest of [s] from [pos] on, as typed.
        fun exact(node: Int, pos: Int) {
            var n = node
            for (k in pos until s.length) {
                n = childOf(n, s[k])
                if (n < 0) return
            }
            val id = dict.wordAt(n)
            if (id >= 0) out += id
        }
        // Up to [pos] as typed; the edit is still to come.
        fun walk(node: Int, pos: Int) {
            if (pos < s.length) exact(node, pos + 1) // an extra letter
            if (pos + 1 < s.length && s[pos] != s[pos + 1]) { // two letters swapped
                val a = childOf(node, s[pos + 1])
                if (a >= 0) childOf(a, s[pos]).takeIf { it >= 0 }?.let { exact(it, pos + 2) }
            }
            var child = dict.firstChild(node)
            while (child >= 0) {
                exact(child, pos) // a letter left out
                if (pos < s.length) {
                    if (dict.nodeChar(child) == s[pos]) walk(child, pos + 1) else exact(child, pos + 1) // one in place of another
                }
                child = dict.nextSibling(child)
            }
        }
        walk(Lexicon.ROOT, 0)
        dict.rank(s)?.let(out::remove)
        return out
    }

    /**
     * log P([left] | [context]) + log P([right] | [left]): a split read in context on both sides,
     * the way a correction is read after [context] (#293: "сюдабысьрый" after "поставь" is read as
     * "сюда" after "поставь" and "быстрый" after "сюда"). Null when a half is no word; a half only the user's dictionary has
     * counts as without context.
     */
    private fun splitLogProb(context: Int?, left: String, right: String): Double? {
        if (isElided(left, right)) return null
        // [left] is looked up once, for its own probability and as the context of [right] (#644 stage 1b).
        val leftId = lexicon.idOf(left)
        val first = logProbInContext(context, left, leftId) ?: return null
        val second = logProbInContext(bigrams?.contextId(left, leftId, lexicon), right) ?: return null
        return first + second
    }

    /**
     * [left] is written onto [right] with an apostrophe ([elidedParts], "l'ami"): with it left out they are no two words
     * (#1051). A longer part may be a word as well (Italian "un amico", "un'amica"): there the list says which.
     */
    private fun isElided(left: String, right: String): Boolean =
        left in elidedParts && (left.length == 1 || lexicon.contains("$left'$right"))

    private fun split(left: String, right: String, logProb: Double, cost: Double) =
        Suggestion("$left $right", logProb - config.alpha * cost, cost, Kind.SPLIT)

    /**
     * A verb typed with its ending cut to its last letter (#805): "Он подкибыват" is подкидывает,
     * "Надо подкибыват" подкидывать. The forms of one verb ([Misspellings.verbEndings] after one stem:
     * подкидывает, подкидывал, подкидывать) read the keys alike, so they took the margin from each other
     * and the typed word stayed, though every reading near the top was that verb. Decided in two steps:
     * - the verb: all its forms count as one reading, at the best form's score, and that reading must
     *   lead every other reading and the typed word as any word does ([judge], the usual rules);
     * - the form: the word before ([Misspellings.formAfter]) decides, the infinitive after a modal
     *   verb, -ет after "он", and only a form that ends in the typed word's last letter.
     * Only where the usual [verdict] keeps the typed word by the margin: a word it puts in stays its
     * pick ("они сделалт" stays сделали, not сделают). Null where the rule has nothing to say: a
     * language without these lines, a likely name, a top reading that is no such verb, no word before
     * that decides. [pool]: the readings, best first.
     */
    private fun verbForm(
        typed: String, verdict: Pick, pool: List<Suggestion>, previous: String?, nameLike: Boolean,
        judge: (List<Suggestion>) -> Pick,
    ): Pick? {
        val endings = misspellings.verbEndings
        if (endings.isEmpty() || nameLike || verdict.text != null || verdict.kept != Kept.MARGIN) return null
        val last = typed.last()
        val asked = previous?.let { misspellings.formAfter[it] }?.takeIf { it.last() == last } ?: return null
        val top = pool.firstOrNull() ?: return null
        val stem = endings.sortedByDescending { it.length }
            .firstOrNull { top.text.endsWith(it) && top.text.length > it.length + MIN_VERB_STEM }
            ?.let { top.text.dropLast(it.length) } ?: return null
        // A verb, not a noun that happens to end so: its infinitive (the first ending) is a word.
        if (!lexicon.contains(stem + endings.first())) return null
        val family = pool.filter { s -> s.text.startsWith(stem) && s.text.length > stem.length && s.text.substring(stem.length) in endings }
        val target = family.firstOrNull { it.text == stem + asked } ?: return null
        // Another form of the verb nearly as good is a slip of that form, not of the asked one ("он думат": думал).
        if (family.any { it !== target && it.score > target.score - VERB_FORM_LEAD }) return null
        val asOne = (pool.filter { s -> family.none { it === s } } + target.copy(score = top.score)).sortedByDescending { it.score }
        return judge(asOne).takeIf { it.text == target.text }
    }

    /**
     * Whether a dictionary word among [ranked] reads the typed keys at most [Config.formNearWordBand]
     * dearer than the generated form [form] (#762): such a form is not put in.
     */
    private fun hasNearWord(form: String, ranked: List<Suggestion>): Boolean {
        val formCost = ranked.firstOrNull { it.text == form }?.cost ?: return false
        val formKey = spellingKey(form)
        return ranked.any {
            it.text != form && it.kind != Kind.SPLIT && lexicon.contains(it.text) &&
                spellingKey(it.text) != formKey && it.cost <= formCost + config.formNearWordBand
        }
    }

    /**
     * Whether [text] is one of several words of one stem that read the keys about as well, with two letters or more in its
     * ending that were never typed (#1078): "technologia" is no nearer to "technological" than to "technologies", and the
     * letters typed do not say which was meant. Such a word is offered, not put in. Only where the stem itself was typed,
     * with one wrong key at most, and the typed word does not end as [text] does: letters lost inside a word ("congrs")
     * leave its ending clear.
     */
    private fun isUnsureEnding(typed: String, text: String, ranked: List<Suggestion>): Boolean {
        if (text.length < typed.length + 2 || text.last() == typed.last()) return false
        val chosen = ranked.firstOrNull { it.text == text && it.kind == Kind.CORRECTION } ?: return false
        return ranked.any {
            if (it === chosen || it.kind != Kind.CORRECTION || it.cost > chosen.cost + SAME_DISTANCE || isSameWord(it, chosen, ranked)) return@any false
            val stem = it.text.commonPrefixWith(text)
            stem.length >= maxOf(MIN_SHARED_STEM, typed.length - 2) && stem.indices.count { i -> typed.getOrNull(i) != stem[i] } <= 1
        }
    }

    /**
     * Forms the dictionary lacks of the best dictionary words among [found], with the ending of
     * [typed] (#284): each word's last letters (up to [MAX_ENDING]) swapped for the typed word's
     * last letters, when that matches what was typed better and the dictionary's words change their
     * endings that way often ([Inflections.reliability]). Scored as an unseen word
     * ([Inflections.unseenLogProb]) without context; the typed word itself may be one of them.
     */
    private fun missingForms(typed: String, typing: Typing, found: Collection<Suggestion>): List<Suggestion> {
        val sources = found.filter { it.kind != Kind.SPLIT && lexicon.contains(it.text) }
            .sortedByDescending { it.score }.take(FORM_SOURCES)
        val out = ArrayList<Suggestion>()
        for (source in sources) {
            val word = source.text
            val seenLogProb = lexicon.logProb(word) ?: continue
            // A completion's cost covers only the letters typed; its ending is what differs here.
            val sourceCost = if (source.kind == Kind.COMPLETION) weightedCost(word, typing) else source.cost
            for (cut in 0..minOf(MAX_ENDING, word.length - Inflections.MIN_STEM)) {
                val stem = word.substring(0, word.length - cut)
                val from = word.substring(stem.length)
                for (keep in 0..minOf(MAX_ENDING, typed.length)) {
                    val to = typed.substring(typed.length - keep)
                    if (to == from) continue
                    val form = inflections.join(stem, to)
                    // A known misspelling ("прийди") is left out of the dictionary, not missing from it; and so is
                    // a form that lost a letter of its ending ("подкидыват" for "подкидывать", #762). A form that is
                    // a common word with a spelling slip ("несколька") stays among the readings, so it keeps its
                    // part in every close call; only it is not put in ([misspeltWordsOf], #829).
                    if (form == word || lexicon.contains(form) || userWords.holds(form) || misspellings.fixOf(form) != null ||
                        lacksEndingLetter(form, typed) || !isPlausibleSpelling(form)) continue
                    val cost = weightedCost(form, typing)
                    if (cost >= sourceCost) continue
                    val reliability = inflections.reliability(stem.last(), from, to)
                    if (reliability < MIN_FORM_RELIABILITY) continue
                    val logProb = inflections.unseenLogProb(seenLogProb, reliability)
                    out += Suggestion(form, logProb - config.alpha * cost, cost, Kind.CORRECTION)
                }
            }
        }
        return out
    }

    /** Whether [a] and [b] are the same word but for "ё" written as "е". */
    private fun sameButYo(a: String, b: String): Boolean = a.replace('ё', 'е') == b.replace('ё', 'е')

    /**
     * The [COMMON_WORDS] that [form] is with one letter written for another as a spelling slip of the
     * language ([spellingSlips], [Config.formSpellingSlipCheck]): "несколько" for "несколька" (#829).
     * Empty for most forms, and always where the check is off.
     */
    private fun misspeltWordsOf(form: String): Set<String> {
        if (!config.formSpellingSlipCheck) return emptySet()
        val out = HashSet<String>()
        for (i in form.indices) for ((meant, _) in spellingSlips.meantFor(form[i], form.getOrNull(i - 1))) {
            val word = form.substring(0, i) + meant + form.substring(i + 1)
            if (isCommon(word)) out += word
        }
        return out
    }

    /**
     * Words with an attached prefix ([wordPrefixes]) that the dictionary lacks, read in the unknown
     * word [typed] (#504): a prefix as typed, then a dictionary word that the usual search finds in
     * the rest ([TrieSearch] with the rest's own cost limit), the prefix put back in front.
     * "במרגרינב" is "ב" + "מרגרינב", and the search finds "מרגרינה" there: "במרגרינה". Each form
     * costs what it costs against the whole typed word, and scores as [AttachedPrefixes.logProb]
     * has it: below every dictionary word, so a dictionary word as close always comes first.
     *
     * A form the dictionary has was found by the usual search with its own count, and is left
     * out here; so is a known misspelling, a form that breaks the spelling rules, and one that stacks
     * two prefixes the language never chains ([AttachedPrefixes.stacks]: "ל" + "שהתחנה"). A typo in the
     * prefix itself is not looked for, and a stem shorter than [AttachedPrefixes.MIN_STEM] letters
     * neither. Only the [MAX_PREFIXED] best forms are kept, whatever the number of prefixes.
     */
    private fun prefixedWords(typed: String, typing: Typing, touches: List<Touch?>?): List<Suggestion> {
        val prefixes = attached.of(typed)
        if (prefixes.isEmpty()) return emptyList()
        val touched = touches?.takeIf { it.size == typed.length }
        val out = HashMap<String, Suggestion>()
        for (prefix in prefixes) {
            val search = TrieSearch(Typing(typed.substring(prefix.length), touched?.subList(prefix.length, typed.length)))
            search.run()
            for (id in search.corrections.keys) {
                val stem = lexicon.word(id)
                if (stem.length < AttachedPrefixes.MIN_STEM) continue
                val form = prefix + stem
                if (form == typed || lexicon.contains(form) || misspellings.fixOf(form) != null || !isPlausibleSpelling(form) ||
                    attached.stacks(prefix, stem)) continue
                val cost = weightedCost(form, typing)
                val s = Suggestion(form, attached.logProb(prefix, lexicon.logProb(id)) - config.alpha * cost, cost, Kind.CORRECTION)
                val old = out[form]
                if (old == null || s.score > old.score) out[form] = s
            }
        }
        return out.values.sortedByDescending { it.score }.take(MAX_PREFIXED)
    }

    // ---------------------------------------------------------------- costs

    /** The keys' places and what follows from them alone, replaced as one by [useGeometry]. */
    private class Keys(val geometry: KeyGeometry, sameKey: Map<Char, Char>) {
        val isNeighbourKey = neighbourKeys(geometry, sameKey)
        /** The layout's own letters near the space bar, whatever its script (#505). */
        val lettersNearSpace: List<Char> = geometry.lettersNearSpace(NEAR_SPACE)
        val nearSpace: Set<Char> = lettersNearSpace.toHashSet()
    }

    @Volatile private var keys = Keys(geometry, sameKey)
    private val geometry: KeyGeometry get() = keys.geometry
    /** Where the letters are now ([useGeometry]): a corrector kept for a switch back follows the keys too (#625). */
    @androidx.annotation.VisibleForTesting
    internal val keyGeometry: KeyGeometry get() = keys.geometry
    internal val lettersNearSpace: List<Char> get() = keys.lettersNearSpace
    private val nearSpace: Set<Char> get() = keys.nearSpace

    /**
     * Puts the letters where [geometry] has them, as when the large keys layout (#387) is turned on or off,
     * without loading the language again. A result computed for the old places is not reused. The
     * personal model keeps every confusion it learned and uses those of the new neighbours (#514).
     */
    fun useGeometry(geometry: KeyGeometry) {
        if (keys.geometry === geometry) return
        keys = Keys(geometry, sameKey)
        personal?.useKeys(keys.isNeighbourKey)
        latest = null
    }

    private fun spaceSubCost(ch: Char): Double {
        val d = geometry.neighbourSpaceDistance(ch) ?: return MAX_SUB_COST
        return minOf(0.5 + 0.5 * d * d, MAX_SUB_COST)
    }

    /**
     * Cost of typing [typedCh] when [intended] was meant, from the key centres alone, at most
     * [farCap] ([Config.farSubCost]).
     */
    private fun subCost(intended: Char, typedCh: Char, farCap: Double): Double {
        if (intended == typedCh) return 0.0
        if (sameKey[intended] == typedCh || sameKey[typedCh] == intended) return 0.2
        val d = geometry.distance(intended, typedCh) ?: return MAX_SUB_COST
        return minOf(0.5 + 0.5 * d * d, farCap)
    }

    /**
     * What was typed: the letters, where each key was hit, and the user's habits, which together
     * set the cost of each letter standing for another one. [farCap]: the most a letter typed in
     * place of another may cost ([Config.farSubCost]; [MAX_SUB_COST] for the cost by distance alone).
     * [slips]: the spelling channel as well (#497): a letter the language's writers put for another
     * by its sound costs no more than its [SpellingSlips.cost], wherever its key is and however
     * cleanly it was hit, and a letter they leave out no more than its [SpellingSlips.leftOutCost]
     * ([miss], #705). Null: the keys alone, as the search costs every word.
     *
     * [t] may hold spaces: the parts of a merge typed apart ([slipJoin], #499). A space is an extra
     * press ([Config.mergeCost]) or a press meant for a letter near the space bar ([spaceSubCost]),
     * as in [bestJoin], and never stands for any other letter. [freeSpaces]: both cost nothing, so
     * that a cost counts only the slips beside the spaces.
     */
    private inner class Typing(
        val t: String,
        val touches: List<Touch?>?,
        private val farCap: Double = config.farSubCost,
        private val slips: SpellingSlips? = null,
        val freeSpaces: Boolean = false,
        /** Whether the user's usual slips make a letter cheaper; false where the cost must say how the key was touched ([touchedNear]). */
        private val confusions: Boolean = true,
    ) {
        private val me = habits

        /** Cost of each typed letter (index j, 1-based) pressed in excess ([extraCosts]). */
        val extra: DoubleArray = extraCosts(t, freeSpaces)

        /** [subRow] of the letters with small char codes (Latin, Cyrillic, Hebrew, ...). */
        private val rowsByCode = arrayOfNulls<DoubleArray>(TABLE_CHARS)
        private val otherRows = HashMap<Char, DoubleArray>()

        /**
         * [sub] of [intended] for every typed letter: index j (1-based) for the j-th letter. The
         * trie search asks for the same few letters millions of times; each is worked out once.
         */
        fun subRow(intended: Char): DoubleArray {
            val code = intended.code
            if (code < TABLE_CHARS) {
                return rowsByCode[code] ?: newSubRow(intended).also { rowsByCode[code] = it }
            }
            return otherRows.getOrPut(intended) { newSubRow(intended) }
        }

        private fun newSubRow(intended: Char) = DoubleArray(t.length + 1) { j -> if (j == 0) 0.0 else sub(intended, j) }

        /** Cost of the [j]-th typed letter (1-based) when [intended] was meant. */
        private fun sub(intended: Char, j: Int): Double {
            val typedCh = t[j - 1]
            if (intended == typedCh) return 0.0
            if (typedCh == ' ') return spaceSlips(intended)
            val base = touchCost(intended, typedCh, touches?.get(j - 1)) ?: subCost(intended, typedCh, farCap)
            val byKeys = if (me == null || !confusions) base else base * me.confusionFactor(intended, typedCh)
            val bySound = slips?.cost(intended, typedCh, t.getOrNull(j - 2)) ?: return byKeys
            return minOf(byKeys, bySound)
        }

        /**
         * A touch near the edge of a key makes its neighbour on that side cheap: compares how far the
         * touch was from where the user usually hits each of the two keys.
         */
        private fun touchCost(intended: Char, typedCh: Char, touch: Touch?): Double? {
            if (touch == null || sameKey[intended] == typedCh || sameKey[typedCh] == intended) return null
            val (ix, iy) = geometry.center(intended) ?: return null
            val (tx, ty) = geometry.center(typedCh) ?: return null
            // Touches and the learned offsets are in the touched key's widths; the geometry may count in narrower ones (#387).
            val k = geometry.keyWidth
            val px = tx + touch.dx * k
            val py = ty + touch.dy * k
            val (iox, ioy) = me?.touchOffset(intended)?.let { (x, y) -> x * k to y * k } ?: (0.0 to 0.0)
            val (tox, toy) = me?.touchOffset(typedCh)?.let { (x, y) -> x * k to y * k } ?: (0.0 to 0.0)
            val toIntended = sq(px - ix - iox) + sq(py - iy - ioy)
            val toTyped = sq(px - tx - tox) + sq(py - ty - toy)
            return (0.5 + 0.5 * (toIntended - toTyped)).coerceIn(MIN_TOUCH_SUB_COST, farCap)
        }

        /**
         * [SpellingSlips.leftOutCost] of the [slips] by char code, infinite for a letter they never
         * leave out; null without any. [miss] runs on every node of the trie search: a table, not a map.
         */
        private val leftOutByCode: DoubleArray? = slips?.takeUnless { it.leftOutLetters.isEmpty() }?.let { s ->
            DoubleArray(TABLE_CHARS) { Double.POSITIVE_INFINITY }.also { table ->
                for (c in s.leftOutLetters) if (c.code < TABLE_CHARS) table[c.code] = s.leftOutCost(c)!!
            }
        }

        /** Cost of [intended] never typed: [missCost], or less when leaving it out is one of the [slips] (#705). */
        fun miss(intended: Char, previousIntended: Char?): Double {
            val usual = missCost(intended, previousIntended)
            val table = leftOutByCode ?: return usual
            val code = intended.code
            val bySound = if (code < TABLE_CHARS) table[code] else slips?.leftOutCost(intended) ?: return usual
            return minOf(usual, bySound)
        }

        /** Cost of a space typed when [intended] was meant: only a letter near the space bar may be. */
        private fun spaceSlips(intended: Char): Double = when {
            intended !in nearSpace -> Double.POSITIVE_INFINITY
            freeSpaces -> 0.0
            else -> spaceSubCost(intended)
        }

        private fun sq(x: Double) = x * x
    }

    /** Cost of an intended letter that never got typed. */
    private fun missCost(intended: Char, previousIntended: Char?): Double = when {
        intended == '-' && hyphens.enabled -> config.hyphenMissCost
        intended == previousIntended -> 1.0
        else -> config.missCost
    }

    /** [Typing.extra]: [freeSpaces], a space pressed in excess costs nothing ([Typing.freeSpaces]). */
    private fun extraCosts(t: String, freeSpaces: Boolean): DoubleArray = DoubleArray(t.length + 1) { j ->
        if (j == 0) return@DoubleArray 0.0
        val ch = t[j - 1]
        val before = t.getOrNull(j - 2)
        val after = t.getOrNull(j)
        when {
            ch == ' ' -> if (freeSpaces) 0.0 else config.mergeCost // a space in a word typed apart (#499)
            ch == before -> 1.0 // key registered twice
            // Finger touched two keys: neighbours, in the layout's own key widths.
            listOfNotNull(before, after).any { (geometry.distance(ch, it) ?: 99.0) <= 1.2 * geometry.keyWidth } -> 1.4
            else -> config.extraCost
        }
    }

    private fun maxCostFor(length: Int): Double = when {
        length <= 2 -> 1.3
        length == 3 -> 2.0
        length == 4 -> 2.6
        else -> minOf(2.0 + 0.35 * length, 4.6)
    }

    /** Weighted edit cost of a single [word] against what was typed (user dictionary, past fixes). */
    private fun weightedCost(word: String, typing: Typing): Double {
        val typed = typing.t
        val extra = typing.extra
        var prev2: DoubleArray? = null
        var prev = DoubleArray(typed.length + 1)
        for (j in 1..typed.length) prev[j] = prev[j - 1] + extra[j]
        for (i in word.indices) {
            val row = DoubleArray(typed.length + 1)
            fillRow(row, prev, prev2, word[i], word.getOrNull(i - 1), typing, extra)
            prev2 = prev; prev = row
        }
        return prev[typed.length]
    }

    private fun fillRow(
        row: DoubleArray, prev: DoubleArray, prev2: DoubleArray?,
        c: Char, parent: Char?, typing: Typing, extra: DoubleArray,
    ) {
        val t = typing.t
        val subs = typing.subRow(c)
        val miss = typing.miss(c, parent)
        row[0] = prev[0] + miss
        for (j in 1..t.length) {
            var v = prev[j - 1] + subs[j]
            v = minOf(v, prev[j] + miss)
            v = minOf(v, row[j - 1] + extra[j])
            if (prev2 != null && parent != null && j >= 2 && c != parent && c == t[j - 2] && parent == t[j - 1]) {
                v = minOf(v, prev2[j - 2] + TRANSPOSE_COST)
            }
            row[j] = v
        }
    }

    // ---------------------------------------------------------------- trie search

    /**
     * The dictionary words within [maxCost] of [typing] ([corrections]), and the most frequent words
     * that start with a prefix within [completionMaxCost] of it ([completions]; none below 0).
     */
    private inner class TrieSearch(
        private val typing: Typing,
        val maxCost: Double = maxCostFor(typing.t.length),
        private val completionMaxCost: Double = if (typing.t.length >= 3) 1.2 else 0.0,
    ) {
        private val t = typing.t
        private val extra = typing.extra
        private val rows = ArrayList<DoubleArray>()
        val corrections = HashMap<Int, Double>()
        val completions = HashMap<Int, Double>()

        private fun row(depth: Int): DoubleArray {
            while (rows.size <= depth) rows.add(DoubleArray(t.length + 1))
            return rows[depth]
        }

        fun run() {
            val root = row(0)
            for (j in 0..t.length) root[j] = if (j == 0) 0.0 else root[j - 1] + extra[j]
            var child = lexicon.firstChild(Lexicon.ROOT)
            while (child >= 0) {
                visit(child, 1, null)
                child = lexicon.nextSibling(child)
            }
        }

        private fun visit(node: Int, depth: Int, parent: Char?) {
            if (depth > t.length + MAX_EXTRA_DEPTH) return
            val c = lexicon.nodeChar(node)
            val cur = row(depth)
            fillRow(cur, row(depth - 1), if (depth >= 2) row(depth - 2) else null, c, parent, typing, extra)
            val cost = cur[t.length]
            val wordId = lexicon.wordAt(node)
            if (wordId >= 0 && cost <= maxCost) keepMin(corrections, wordId, cost)
            if (depth == t.length && cost <= completionMaxCost) {
                lexicon.topWords(node).forEach { keepMin(completions, it, cost) }
            }
            // Keep descending while a transposition from this row could still fit the budget.
            if (cur.min() > maxCost && row(depth - 1).min() + TRANSPOSE_COST > maxCost) return
            var child = lexicon.firstChild(node)
            while (child >= 0) {
                visit(child, depth + 1, c)
                child = lexicon.nextSibling(child)
            }
        }

        private fun keepMin(map: HashMap<Int, Double>, id: Int, cost: Double) {
            val old = map[id]
            if (old == null || cost < old) map[id] = cost
        }
    }

    companion object {
        /**
         * The dictionary's most frequent words that count as common ([isCommon], #336): 20,000, the
         * everyday vocabulary, well short of the rare words and names further down the list.
         */
        const val COMMON_WORDS = 20_000

        /** How much nearer to the touch than any other prefix the one put in must be, in key widths ([prefixMeant], #1168). */
        private const val PREFIX_LEAD = 0.4

        /** The shortest word a clear slip is put right in after another script ([isClearSlip], #1167). */
        private const val MIN_CLEAR_SLIP = 5

        /** So many uses of a rude word make it the user's own ([rude], #907), as they make an unknown word a learned one. */
        const val RUDE_TAUGHT_COUNT = 3.0

        /**
         * Particles of foreign names ([isNameParticle], #899), Russian: the ones the word list has. "де", "ла" and "дос"
         * went to "же", "да" and "дом" after any name once the user had written those; "сан" went to "ван" after "Винсент".
         */
        private val NAME_PARTICLES = setOf(
            "де", "да", "ди", "ла", "ле", "фон", "ван", "дер", "ден", "дель", "делла", "дю", "дос", "ду", "эль", "аль", "бен", "ибн",
            "сан", "сен", "лас", "лос",
        )

        /** How a word learned by itself can come about: [addUserWord] leaves a drawn-out word out of these (#346). */
        private val LEARNED_BY_USE = setOf(WordSource.TYPED, WordSource.EDITED, WordSource.UNDO, WordSource.PICKED)
        /** The ways the user insists on a word as typed: a word learned only by use becomes theirs (#753). */
        private val INSISTED = setOf(WordSource.EDITED, WordSource.UNDO, WordSource.PICKED, WordSource.HAND)
        private const val MAX_SUB_COST = 4.0
        /** Typing costs closer than this are the same cost (sums of the same steps in another order). */
        private const val COST_EPSILON = 1e-9
        /** Even a touch right on the border between two keys costs a little. */
        private const val MIN_TOUCH_SUB_COST = 0.15

        /** How far from its key's centre, in key widths, a hit is a slip and no particle ([gluedParticle]). */
        private const val SLIPPED_TOUCH = 0.4f

        /**
         * The most a word with another last letter may lead the word and its particle by where the two words
         * still go in ([gluedParticle]): "яд" leads "я ж" by 3.0 at most, "над" leads "на б" by 4.3 or more.
         */
        private const val GLUED_OTHER_KEY_LEAD = 3.5

        /**
         * The most common words that are left as typed with a particle glued on and no such pair in the
         * word pair data ([gluedParticle]). With 1,000 no figure of the corrector and context evals moves;
         * with 20,000 a stray last key is put right less often (89.2% for 89.4%).
         */
        private const val GLUED_WORDS = 1000

        /**
         * The most common words among which a word of one letter counts as one that may be glued onto the next
         * ([gluedFirstWord]): Russian "я", "в", "и", "с", "у", "а", "о" and "к" are among the first 38, and "п" (page)
         * is the 82nd.
         */
        private const val GLUED_FIRST_WORDS = 60

        /** The most the word without its first letter may lead the two words by where the letter is kept ([gluedFirstWord]). */
        private const val GLUED_FIRST_LEAD = 3.0

        /** How much more common an ending must be after a one-letter word than elsewhere (natural log) for the two to go in ([gluedFirstWord], #1116). */
        private const val GLUED_FORM_FIT = 1.0
        private const val TRANSPOSE_COST = 1.4
        /**
         * Farthest two key centres may be apart, in key widths, for the keys to be neighbours
         * ([isNeighbourSlips]): a key beside (1.0) or diagonally above or below (about 1.1); the
         * key after next is 2.0 away. Measured with the rows as far apart as usual
         * ([KeyGeometry.neighbourDistance]): stretched rows keep their neighbours (#514).
         */
        internal const val NEIGHBOUR_KEY_DISTANCE = 1.5

        /** Beyond this a key is far from another, in key sizes ([isOneFarKey], #1062). */
        private const val FAR_KEY_DISTANCE = 1.8

        /** The leads of a word one far key away for it to go in before one that needs two changes, before one a letter longer or shorter, and over the rest ([farKeyBefore], #1134). */
        private const val FAR_BEFORE_TWO_CHANGES_LEAD = -0.5
        private const val FAR_BEFORE_OTHER_LENGTH_LEAD = 1.0
        private const val FAR_BEFORE_NEXT_LEAD = 0.7

        /**
         * Letters an unknown word must have, how many must follow the slip, and the leads over keeping it and over the next
         * reading, for a sound-alike word to go in ([isClearSoundAlike], #1122). With one such slip in a thousand letters this mends
         * 14 more of 100,000 typed Russian words and changes 1 rare one, a foreign name in lower case as a rule. A slip in the last
         * letters is as often another form of the word, also before the [REFLEXIVE] ending ("родившейся" is no "родившийся").
         */
        private val SOUND_ALIKE_VOWELS = setOf(setOf('е', 'и'), setOf('о', 'а'))
        private const val MIN_SOUND_ALIKE = 6
        private const val SOUND_ALIKE_ENDING = 3
        private const val REFLEXIVE = "ся"
        private const val SOUND_ALIKE_TYPED_LEAD = -3.5
        private const val SOUND_ALIKE_NEXT_LEAD = 6.0

        /**
         * Letters an unknown word must have, and the leads over keeping it, over other words one slip away and over the
         * rest, for its only near word to go in over a far key ([isOnlyOneSlipWord], #1114). Of 100,000 typed words, with far
         * keys as often as in the real logs, this mends 72 more in Russian, 30 in English and 8 in Hebrew, and no wrong
         * word went in. With five letters or without the lead over the rest, wrong ones did.
         */
        private const val MIN_ONE_FAR_KEY = 6
        private const val ONE_FAR_KEY_TYPED_LEAD = 9.0
        private const val ONE_FAR_KEY_LEAD = 5.0
        private const val ONE_FAR_KEY_REST_LEAD = 3.0

        /**
         * How much dearer than a word one neighbour key away a more common word must be, and by how much it may lead, for
         * the nearer word to go in ([neighbourSlipBefore], #923). Over all kinds of slips, as often as real typing makes
         * them, the nearer word was meant 22 times as often in Russian, 10 times in English and in Hebrew.
         */
        private const val SLIP_BEFORE_COMMON_COST = 1.0
        private const val SLIP_BEFORE_COMMON_LEAD = 4.0

        /** The letters typed, at least, for a last letter to be read as lost over a far key's ([lostLastLetter], #895). */
        private const val MIN_LOST_LETTER = 6

        /** A last letter's key farther than this from the one pressed is far for [lostLastLetter]: no fitted press landed there (#895). */
        private const val LOST_LETTER_KEY_DISTANCE = 1.6

        /**
         * [areNeighbourKeys] for the keys of [geometry] alone. The personal model keeps this test, and a
         * model outlives its corrector when the user switches languages, so it must not hold the corrector.
         */
        private fun neighbourKeys(geometry: KeyGeometry, sameKey: Map<Char, Char>): (Char, Char) -> Boolean = { a, b ->
            a != b && (sameKey[a] == b || sameKey[b] == a ||
                (geometry.neighbourDistance(a, b) ?: Double.MAX_VALUE) <= NEIGHBOUR_KEY_DISTANCE)
        }
        private const val MAX_EXTRA_DEPTH = 4
        /** Letters below this char code get a slot in [Typing]'s cost table (up to the end of Hebrew). */
        private const val TABLE_CHARS = 0x600
        /** Less than any slip's cost: a word that costs this much less with the spelling slips took one ([byKeySlip]). */
        private const val KEY_SLIP_EPSILON = 1e-6
        private const val UNKNOWN_WORD_SCORE = -25.0
        /** Words kept for what they are, never split by the next word ([keptUnknown]). */
        private val MEANT_AS_ONE = setOf(Kept.NAME, Kept.ABBREVIATION, Kept.STRETCHED, Kept.PREFIXED, Kept.BLOCKED, Kept.OTHER_LANGUAGE)
        /** Shortest unknown word read as a longer word missing its last letter. */
        private const val MIN_TRUNCATED = 3
        /**
         * Shortest unknown word whose reading as a word the dictionary lacks is capped by a word one
         * slip away ([Corrector.unknownWordCap]): one or two letters are one slip from many words.
         */
        private const val MIN_ONE_SLIP = 3

        /** A word this short with its geresh left out is a slip of its own, not a missing mark ([withGeresh]). */
        private const val MIN_GERESH_WORD = 4
        /** Shortest very rare dictionary word the word before alone may replace ([veryRareSlip], #512). */
        private const val MIN_VERY_RARE_LETTERS = 3
        /** Shortest unknown word a spelling slip may put right on its own ([spellingSlipPick], #497). */
        private const val MIN_SPELLING_SLIP = 4

        /** The letters of a word two spelling slips are looked for in ([twoSpellingSlipWords], #1074): in a shorter one they fit too many words. */
        private const val MIN_TWO_SLIPS = 9
        /** Shortest abbreviation recognised after a Hebrew prefix ("בצהל"). */
        private const val MIN_ABBREVIATION = 2
        /**
         * Longest abbreviation that a word one slip away may replace in its context (#508): two
         * letters are one key from the most common short words ("тв" and "ты", "un" and "in").
         */
        private const val MAX_SHORT_ABBREVIATION = 2
        /** Most a correction of a word of two letters or fewer may cost to replace it on its own. */
        private const val MAX_SHORT_WORD_COST = 1.2
        /** Where an abbreviation that is only offered goes among the suggestions: second, always shown. */
        private const val OFFERED_AT = 1
        /** Letters of a word that a period may have cut short ([isCutShort], #1055). */
        private val CUT_SHORT_LENGTHS = 3..5
        /** Bottom-row letters sit about 1.45 key widths above the space bar. */
        private const val NEAR_SPACE = 2.0
        /**
         * Most two candidates' typing costs ([distanceOf]) may differ for them to count as equally close
         * to what was typed, so that the word before decides between them ([byWordBefore], #416): well
         * under a slip to a neighbouring key (1.0), about what one touch's place changes.
         */
        private const val SAME_DISTANCE = 0.3

        /** The letters two words share at the start, at least, to be forms of one stem ([isUnsureEnding]). */
        private const val MIN_SHARED_STEM = 5
        /** Best dictionary candidates whose missing forms are looked for ([missingForms]). */
        private const val FORM_SOURCES = 8
        /** Most words with an attached prefix offered for one typed word ([prefixedWords], #504). */
        private const val MAX_PREFIXED = 8
        /** Longest ending swapped for the typed one ("ами" for "а"). */
        private const val MAX_ENDING = 3
        /** A verb's stem ([verbForm], #805) is longer than this: "да" of "дать" is too short to tell. */
        private const val MIN_VERB_STEM = 2
        /**
         * Least lead of the asked verb form over the verb's other forms ([verbForm], #812 review). Without
         * it "он" was only 3:1 right to wrong over the words after "он" at their real counts (118:43 and
         * 102:38 on two seeds, 170:56 with the learned touch table), most wrong ones pasts in -ал: "он
         * думат" (думал) gave думает. With 0.25 it is 132:15 (61:3 round the key centres, 71:12 with the
         * table). 0.5 is no better and loses "Он подкибыват" with the table, whose lead is 0.47.
         */
        private const val VERB_FORM_LEAD = 0.25
        /**
         * Least [Inflections.reliability] of an ending swap that makes a missing form. Real endings
         * are far above it (Russian "мы" -> "ма" 0.83, English "rs" -> "r" 0.97, Hebrew "רים" -> "ר"
         * 0.91); below it are words that only look alike ("ла" -> "лы" 0.12: past tenses have no "ы").
         */
        private const val MIN_FORM_RELIABILITY = 0.3
        /** Shortest and longest prefix word ([prefixWords]): one letter is too often a word of its own. */
        private const val MIN_PREFIX_WORD = 2
        private const val MAX_PREFIX_WORD = 5
        /** Fewest letters of the word after a prefix word ([prefixWords], [splitPick]). */
        private const val MIN_PREFIXED_REST = 4
        /** Shortest glued word read as two words with a slip in one of them ([slipSplits], #293). */
        private const val MIN_SLIP_SPLIT = 5
        /** As [MIN_SLIP_SPLIT], for a word of one letter in a pair that is not frequent ([letterSlipSplits]): "вскде" is as well "все же" as "в суде". */
        private const val MIN_LETTER_SLIP_SPLIT = 6
        /** As [MIN_SLIP_SPLIT], for a frequent pair against two words never seen together (#756): both of [MIN_EXACT_HALF]. */
        private const val MIN_PHRASE_RIVAL = 4
        /** How much commoner than the joined word a word and an abbreviation must be to stay apart ([areTwoWords], #897): twice, as a log. */
        private const val APART_RATIO = 0.7
        /**
         * The same for two longer words: 20 times. "цвет очков" is 49 times as common as "цветочков". At twice,
         * 24 words cut by a space (en, ru: "base ball", "теле порт") stayed apart, at 20 times 6 of them (#897).
         */
        private const val APART_LONG_RATIO = 3.0
        /** Fewest letters of each of two words that stay apart with no abbreviation among them ([areTwoWords], #897). */
        private const val MIN_APART_LONG = 4
        /** Least log probability of a word that keeps an abbreviation beside it apart: 1 in 1000 ("с", "на"; not "м") (#897). */
        private const val COMMON_LOG_PROB = -6.9
        /** Least log probability of each of two longer words that stay apart: 2 in a million, 300 times in the Russian dictionary (#897). */
        private const val KNOWN_LOG_PROB = -13.1
        /** Least log probability of an abbreviation in capitals typed in small letters: 2 in 100000 (#897). */
        private const val ABBREVIATION_LOG_PROB = -10.8
        /** Fewest letters of all the parts of a merge read with a slip more ([slipJoin], #499), as [MIN_SLIP_SPLIT]. */
        private const val MIN_SLIP_MERGE = 5
        /**
         * Fewest letters of all the parts of a merge whose word may need two slips more ([slipJoin],
         * #499): "пол зрвптеля" (11) is "пользователя". Fewer letters are two slips from many words.
         */
        private const val MIN_TWO_SLIP_MERGE = 10
        /** [TrieSearch] without completions. */
        private const val NO_COMPLETIONS = -1.0
        /**
         * Most searches of each kind [MergeSearches] keeps before it starts over: a space asks for a
         * handful, and the parts of the last few words are all it needs.
         */
        private const val MAX_MERGE_SEARCHES = 64
        /** Fewest letters of the half with the slip, as typed and as meant ([slipSplits]). */
        private const val MIN_SLIPPED_HALF = 3
        /**
         * Fewest letters of the half typed right ([slipSplits]): a letter of the word next to it
         * read as a word of one letter ("разгильдяи" -> "разгильдяй и") is a slip of its own.
         */
        private const val MIN_EXACT_HALF = 2
        /**
         * Least share of all word pairs in the pair data that a pair needs to be read glued with a
         * slip ([phraseSlips], #414): ten in a million, about 12000 pairs in English and Russian
         * ("то есть", "хотя бы", "to the") and 17700 in Hebrew (each seen 6 times or more). In the
         * evals and the typing simulator (#414) this moves no figure but the glued pairs with a slip
         * of the corrector eval: 5.8 (en), 5.4 (ru) and 3.8 (he) points more of them are put right.
         */
        private const val MIN_PHRASE_SHARE = 1e-5
        /**
         * How common a word glued beside a frequent pair must be to be offered without the pair data having it
         * there ([phraseReadings], #414), and its fewest letters.
         */
        private const val COMMON_THIRD_WORDS = 3000
        private const val MIN_THIRD_WORD = 3
        /** The low 32 bits of a Long: an id packed beside another ([GluedPairs]). */
        private const val INT_MASK = 0xFFFFFFFFL
        /** Most letters ([letterCount]) of the short word of a split that needs [Config.shortSplitLead] (#384). */
        internal const val MAX_SHORT_HALF = 2
        /**
         * Fewest letters of that short word. A word of one letter ("в", "a") is a missed space far
         * more often than a word's ending: in the corrector eval (#384) a lead of 0.25 or 0.5 for it
         * left a real glued pair ("в" and a rare adjective, a pair the pair data lacks) of 300 whole
         * in Russian, and changed no fewer rare words in any language.
         */
        private const val MIN_SHORT_HALF = 2

        /** Letters of [word], by code point: combining marks, apostrophes and hyphens do not count. */
        internal fun letterCount(word: String): Int = word.codePoints().filter(Character::isLetter).count().toInt()

        /**
         * The words of [lexicon] that start at least [minWords] other words of it, each of them the
         * prefix word and a word of [MIN_PREFIXED_REST] letters or more: Russian "под" ("подсказал"),
         * English "over" ("overtake"), #369. Nothing here knows a language: the prefixes are whatever
         * the dictionary's words are made of. Of [MIN_PREFIX_WORD] to [MAX_PREFIX_WORD] letters.
         */
        internal fun prefixWords(lexicon: Lexicon, minWords: Int): Set<String> {
            val counts = HashMap<String, Int>()
            for (id in 0 until lexicon.size) {
                val word = lexicon.word(id)
                for (end in MIN_PREFIX_WORD..minOf(MAX_PREFIX_WORD, word.length - MIN_PREFIXED_REST)) {
                    val prefix = word.substring(0, end)
                    if (lexicon.contains(prefix) && lexicon.contains(word.substring(end))) counts.merge(prefix, 1, Int::plus)
                }
            }
            return counts.filterValues { it >= minWords }.keys
        }

        /**
         * Whether [a] and [b] are two forms of one letter, in any script (#444): the same letter
         * once compatibility forms are taken apart and accents and other marks dropped (Unicode
         * NFKD: "ё" and "е", "é" and "e", Arabic presentation forms and their letter), or a final
         * form and its letter, which Unicode does not decompose but names alike ("HEBREW LETTER
         * FINAL KAF" ך and "HEBREW LETTER KAF" כ, Greek ς and σ; [FINAL_FORMS]). Typing one for the
         * other is a spelling or a word not finished, not a finger landing on the key beside.
         *
         * Letters that differ by a mark count as one letter here even where a language holds them
         * apart (Russian "й" and "и", German "ä" and "a"): this only takes a word out of the
         * neighbour-slip rule ([isNeighbourSlips]), back to how it was judged before, so reading
         * too many pairs as one letter costs nothing that worked before.
         */
        internal fun isOtherFormOfLetter(a: Char, b: Char): Boolean = a != b && letterBase(a) == letterBase(b)

        /**
         * [c] decomposed (NFKD) without its marks ([CharCategory.NON_SPACING_MARK] and the like),
         * each final form put back to its letter ([FINAL_FORMS]).
         */
        private fun letterBase(c: Char): String =
            Normalizer.normalize(c.toString(), Normalizer.Form.NFKD)
                .filter { it.category !in MARKS }
                .map { FINAL_FORMS[it] ?: it }
                .joinToString("")

        private val MARKS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK)

        /**
         * Every final form of a letter in the Basic Multilingual Plane and its letter: the letters
         * whose Unicode names differ only by "FINAL" ("HEBREW LETTER FINAL KAF" ך, "HEBREW LETTER
         * KAF" כ). A table rather than [Character.getName], which on Android loads the whole
         * character-name table on the first call (#444). NeighbourSlipTest derives the pairs from
         * the names on the JVM and checks the table holds exactly those.
         */
        internal val FINAL_FORMS: Map<Char, Char> = mapOf(
            'ς' to 'σ', // Greek
            'ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ', // Hebrew
            'ܤ' to 'ܣ', // Syriac final semkath
            'ᙾ' to 'ᖟ', // Canadian syllabics
            'ㆴ' to 'ㄆ', 'ㆵ' to 'ㄊ', 'ㆶ' to 'ㄎ', 'ㆷ' to 'ㄏ',
            'ㆻ' to 'ㄍ', // Bopomofo final P, T, K, H, G
            'ךּ' to 'כּ', 'ףּ' to 'פּ', // Hebrew final kaf and pe with dagesh
        )

        /**
         * Whether [typed] is [word] with one slip: one letter typed in place of another, or one
         * letter left out. Which letters is up to the typing cost.
         */
        internal fun isOneSlip(typed: String, word: String): Boolean = when (word.length - typed.length) {
            0 -> typed.indices.count { typed[it] != word[it] } == 1
            1 -> {
                val i = typed.indices.firstOrNull { typed[it] != word[it] } ?: typed.length
                typed.regionMatches(i, word, i + 1, typed.length - i)
            }
            else -> false
        }

        /**
         * Whether the known misspelling [wrong] is its right form [right] with a hyphen for each
         * space and nothing else wrong: "все-же" for "все же" (#621), "потому-что" for "потому что";
         * not "вобщем" for "в общем" nor "что-нибуть" for "что-нибудь".
         */
        internal fun isHyphenForSpace(wrong: String, right: String): Boolean =
            ' ' in right && wrong == right.replace(' ', '-')

        /**
         * Whether [typed] is [word] with one of two identical letters in a row left out ("корекция"
         * for "коррекция", "ocurred" for "occurred", #403), in any script.
         */
        internal fun isDoubledLetterTypedOnce(typed: String, word: String): Boolean {
            if (word.length != typed.length + 1) return false
            // Within a run of one letter, the first difference falls right after the run.
            val i = typed.indices.firstOrNull { typed[it] != word[it] } ?: typed.length
            return i > 0 && word[i - 1] == word[i] && typed.regionMatches(i, word, i + 1, typed.length - i)
        }

        /** [s] with each run of one letter cut to a single letter ("зарегистрированные" -> "зарегистрированые"). */
        internal fun collapseDoubles(s: String): String {
            val sb = StringBuilder(s.length)
            for (c in s) if (sb.isEmpty() || sb.last() != c) sb.append(c)
            return sb.toString()
        }

        /**
         * Whether [typed] is [word] with one edit: one letter typed in place of another, one left
         * out, one added, or two neighbouring letters swapped (#108).
         */
        internal fun isOneEdit(typed: String, word: String): Boolean {
            if (isOneSlip(typed, word) || isOneSlip(word, typed)) return true
            if (typed.length != word.length) return false
            val diff = typed.indices.filter { typed[it] != word[it] }
            return diff.size == 2 && diff[1] == diff[0] + 1 && typed[diff[0]] == word[diff[1]] && typed[diff[1]] == word[diff[0]]
        }

        /**
         * How many slips turn [word] into [typed], whatever the keys: letters typed in place of
         * others, left out or added, and two neighbouring letters swapped, each one slip (#543).
         * The pairs of [sameKey] (Russian ё and е) count as one letter. A Hebrew final form and its
         * letter (ם and מ) are two keys and stay two letters ([farSlipsLead]). A hyphen of
         * [word] left out is no slip: the typing cost charges it half a letter
         * ([Config.hyphenMissCost]), less than any slip.
         * [prefix]: [word] is a completion, and the letters after the start of it that [typed]
         * reads best are its ending, not slips ("клпвиаьур" -> "клавиатуре", two).
         */
        internal fun slipCount(typed: String, word: String, prefix: Boolean = false, sameKey: Map<Char, Char> = emptyMap()): Int {
            fun base(c: Char): Char = sameKey[c] ?: c
            val t = CharArray(typed.length) { base(typed[it]) }
            val w = CharArray(word.length) { base(word[it]) }
            fun leftOut(j: Int): Int = if (w[j] == '-') 0 else 1
            var before = IntArray(w.size + 1) // the row for typed[..i-2]
            var prev = IntArray(w.size + 1) // the row for typed[..i-1]
            for (j in 1..w.size) prev[j] = prev[j - 1] + leftOut(j - 1)
            for (i in 1..t.size) {
                val row = IntArray(w.size + 1)
                row[0] = i
                for (j in 1..w.size) {
                    val same = if (t[i - 1] == w[j - 1]) 0 else 1
                    var v = minOf(prev[j] + 1, row[j - 1] + leftOut(j - 1), prev[j - 1] + same)
                    if (i > 1 && j > 1 && t[i - 1] == w[j - 2] && t[i - 2] == w[j - 1]) v = minOf(v, before[j - 2] + 1)
                    row[j] = v
                }
                before = prev; prev = row
            }
            return if (prefix) prev.min() else prev[w.size]
        }

        /** Whether [typed] is written in capitals only, two letters or more: an acronym ("GOP", #108). */
        internal fun isAcronym(typed: String): Boolean {
            val letters = typed.filter(Char::isLetter)
            return letters.length >= 2 && letters.all(Char::isUpperCase)
        }

        /**
         * Whether [typed] starts a sentence ([previous] is [BigramModel.START]) with a capital first
         * letter and no other capital: the case the start of a sentence gives any word, so it tells
         * nothing of an abbreviation ("Тв" for "тв", #605). "ТВ" and "тв" are not.
         */
        internal fun isSentenceCase(typed: String, previous: String?): Boolean {
            if (previous != BigramModel.START) return false
            val letters = typed.filter(Char::isLetter)
            return letters.length >= 2 && letters.first().isUpperCase() && letters.drop(1).none(Char::isUpperCase)
        }

        /**
         * Whether [typed] is a Latin word after a word in another script: "про gpt" (Cyrillic, then
         * Latin), "שלום hi". Not the other way round ("gpt вышел": a word of the text itself). False
         * at a sentence start ([BigramModel.START], whose "s" is no word) and without letters.
         */
        internal fun isLatinAfterOtherScript(previous: String?, typed: String): Boolean {
            if (previous == BigramModel.START || scriptOf(typed) != Character.UnicodeScript.LATIN) return false
            val before = previous?.let(::scriptOf) ?: return false
            return before != Character.UnicodeScript.LATIN
        }

        /** The script of the first letter of [word] (Latin, Cyrillic, Hebrew, ...); null without letters. */
        private fun scriptOf(word: String): Character.UnicodeScript? =
            word.firstOrNull(Char::isLetter)?.let { Character.UnicodeScript.of(it.code) }

        /** [hyphenated] (lower case) with the case of each letter of [typed], its letters without the hyphens. */
        private fun hyphenatedLike(typed: String, hyphenated: String, casing: Casing): String {
            var i = 0
            return buildString {
                for (ch in hyphenated) {
                    if (ch == '-') append(ch) else append(if (typed[i++].isUpperCase()) casing.upper(ch) else ch)
                }
            }
        }

        /** Whether [typed] is two letters or more, every one a capital ("ID"). */
        private fun isAllCaps(typed: String): Boolean = typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }

        /** Give [candidate] the capitalisation pattern of what the user typed, with the capitals of its language ([casing]). */

        fun matchCase(typed: String, candidate: String, casing: Casing = Casing.PLAIN): String = when {
            // The same letters with hyphens put in keep each letter's case: "НьюЙорк" -> "Нью-Йорк".
            candidate.length > typed.length && candidate.replace("-", "") == casing.lower(typed) ->
                hyphenatedLike(typed, candidate, casing)
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> casing.upper(candidate)
            typed.firstOrNull()?.isUpperCase() == true -> candidate.replaceFirstChar(casing::upper)
            else -> candidate
        }
    }
}
