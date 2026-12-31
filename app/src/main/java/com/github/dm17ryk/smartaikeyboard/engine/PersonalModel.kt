package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Where a key was touched, relative to its centre, in key widths (x to the right, y down). [picked]: the key
 * was picked with the lens (#401), not hit: scored as an exact touch, never learned as where the finger lands.
 * [half]: on the split keyboard (#1123), the half the touched key is on, which tells the two copies of a middle
 * letter apart; null on every other layout.
 */
data class Touch(val dx: Float, val dy: Float, val picked: Boolean = false, val half: KeyHalf? = null)

/** A half of the split keyboard (#1123). */
enum class KeyHalf { LEFT, RIGHT }

/**
 * What the keyboard has learned about its user in one language, kept on the phone:
 * - how often they use each word and each pair of words, so corrections and suggestions prefer them;
 * - their own typos ("тв" -> "ты") and the letters they tend to confuse;
 * - where their finger really lands on each key;
 * - how bold auto-correction should be for them ([boldness]);
 * - which words they keep over the keyboard's correction, field after field (#410);
 * - the short phrases they type often, offered whole in the suggestion strip (#140).
 *
 * Written by the typing session (main thread), read by [Corrector] on the suggestion thread, saved
 * as plain text lines. A table that grows past its cap has its counts halved, so old habits fade, and
 * its lowest counts dropped down to 90% of the cap ([prune]).
 */
class PersonalModel(val lang: String) {
    private val casing = Casing.of(lang)

    /** Whether [word] of this language is on the Never suggest list. */
    internal fun isBlocked(word: String): Boolean = blocked.contains(word, casing)

    private val words = ConcurrentHashMap<String, Double>()
    private val pairs = ConcurrentHashMap<String, Double>()
    /** "typed\tintended" -> how many times the user turned the one into the other. */
    private val fixes = ConcurrentHashMap<String, Double>()
    private val fixTargets = ConcurrentHashMap<String, Set<String>>()
    /** Two chars "typed intended" -> how many times that letter was typed for this one. */
    private val confusions = ConcurrentHashMap<String, Double>()
    /** Per letter: [count, sum dx, sum dy] of touches on that key when it was the intended one. */
    private val standardTouches = ConcurrentHashMap<Char, DoubleArray>()
    /** The same on the large keys layout (#387): its keys are elsewhere and wider, so the finger lands differently. */
    private val largeTouches = ConcurrentHashMap<Char, DoubleArray>()

    /** Whether the letters are on the large keys layout (#387): touches are learned and read for it apart. */
    @Volatile var largeKeys: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            changes.incrementAndGet() // a result computed with the other layout's touches is not reused
        }

    private fun touches(large: Boolean) = if (large) largeTouches else standardTouches
    /** Typed word -> in how many fields the user kept it over the keyboard's correction of it (#410). */
    private val keptOverCorrection = ConcurrentHashMap<String, Double>()

    /**
     * Short phrases the user typed as a whole, between punctuation marks ("see you at home", "как
     * дела?"), -> in how many messages they did (#140). Offered once typed often ([learnedPhrases]).
     */
    private val phrases = ConcurrentHashMap<String, Double>()

    /** Goes up with every change to [phrases]: the phrases offered are worked out again only then. */
    private val phraseChanges = AtomicLong()

    /** The phrases offered, worked out at [at] ([phraseChanges]) without the [blocked] words of then. */
    private class OfferedPhrases(val at: Long, val blocked: BlockedWords, val list: Phrases)

    @Volatile private var offeredPhrases: OfferedPhrases? = null

    /** Above 0: correct more readily than the defaults; below 0: more cautiously. */
    @Volatile var boldness: Double = 0.0
        private set

    private val changes = AtomicLong()

    /** Grows with every change to what was learned, so a result computed earlier is reused only while it still holds. */
    val version: Long get() = changes.get()

    /**
     * Held by every change ([changing]) and by the personal store's reads of what changed ([takeChanges],
     * [rowsOf]), so a flush sees each change whole. Never held for disk work: a flush holds it only to
     * copy the values out, so typing waits for it at most that long (#727). Readers do not take it.
     */
    private val lock = Any()

    /** The entries changed since the last [takeChanges], removed ones too; guarded by [lock]. */
    private val changedKeys = HashSet<Key>()

    /** The tags of the tables changed as a whole (pruned at a cap, [prune]) since the last [takeChanges]; guarded by [lock]. */
    private val changedTables = HashSet<Char>()

    /**
     * Set by the personal data's owner (#736): a table that grows past its cap is only noted in the
     * learn call, on the typing thread, and pruned on the owner's thread ([pruneOverCaps]), which this
     * asks for (#733: the pass took up to about 48 ms). Null (a model on its own, as in the pass's
     * tests): pruned at once, in the learn call.
     */
    @Volatile var pruneLater: (() -> Unit)? = null

    /** The tables past their cap that wait for [pruneOverCaps], each with the key learned last into it; guarded by [lock]. */
    private val overCap = HashMap<Char, String?>()

    /**
     * The user's Never suggest words (#45): never learned. No count, pair, fix or kept word is kept
     * for one of them; where the keys are touched is still learned from their letters.
     */
    @Volatile var blocked: BlockedWords = BlockedWords.EMPTY

    /**
     * Whether two letters sit on neighbouring keys of the keyboard this language is typed on, or are
     * forms of one key: only such letters are learned and used as confused (#475). Null until the model
     * is given to its corrector ([useKeys]); every pair is learned and used until then.
     */
    @Volatile private var neighbours: ((Char, Char) -> Boolean)? = null

    /**
     * The keys of the keyboard this language is typed on ([neighbours]), from its corrector, as the user
     * switches layouts or the number row (#514). The confusions of letters that are not neighbours there
     * are kept but not used ([confusionFactor]): one learned on the other layout counts again when the
     * user is back on it, and one a model saved before #475 learned from words swapped for others and
     * from misread edits ("в" -> "и") never makes one letter cheap to read as another far away.
     */
    fun useKeys(neighbours: (Char, Char) -> Boolean) = changing {
        this.neighbours = neighbours
    }

    // ---------------------------------------------------------------- reading

    /**
     * What a table holds for [key], read under every spelling of its marks (the geresh and the apostrophe,
     * [Lexicon.variants]): the rows keep what the user wrote, and a word is one word either way (#761).
     */
    private fun count(table: Map<String, Double>, key: String): Double {
        val spellings = Lexicon.variants(key)
        if (spellings.size == 1) return table[key] ?: 0.0
        var sum = 0.0
        for (k in spellings) sum += table[k] ?: 0.0
        return sum
    }

    /**
     * [count] for a key of two words ([pairKey]): each word is read under all of its spellings
     * ([Lexicon.variants], each mark on its own), so a pair written with one spelling and asked with another is
     * found: the product of the two lists, each key added once. A pair with no mark in it reads one key; with
     * marks, usually two to four, at most 64 (three marks in each word).
     */
    private fun countPair(table: Map<String, Double>, a: String, b: String): Double {
        var sum = 0.0
        for ((x, y) in pairKeysIn(table, a, b)) sum += table[pairKey(x, y)] ?: 0.0
        return sum
    }

    /** The key of the row [table] holds for [key] in any spelling of its marks, or [key] itself when there is none. */
    private fun rowKey(table: Map<String, Double>, key: String): String =
        if (key in table) key else Lexicon.variants(key).firstOrNull { it in table } ?: key

    /** The spellings of [a] and [b] whose [pairKey] [table] holds, [a] and [b] themselves first when it does. */
    private fun pairKeysIn(table: Map<String, Double>, a: String, b: String): List<Pair<String, String>> {
        val xs = Lexicon.variants(a)
        val ys = Lexicon.variants(b)
        if (xs.size == 1 && ys.size == 1) return if (pairKey(a, b) in table) listOf(a to b) else emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (x in xs) for (y in ys) if (pairKey(x, y) in table) out += x to y
        return out
    }

    fun wordCount(word: String): Double = count(words, word)

    /** Score bonus of a word the user often types. */
    fun wordBonus(word: String): Double {
        val c = wordCount(word)
        if (c <= 0.0) return 0.0
        return min(MAX_WORD_BONUS, WORD_WEIGHT * ln(1 + c))
    }

    /**
     * How many times the user wrote [word] right after [previous] (0 when [previous] is null): unlike
     * [pairBonus], it keeps growing, so two pairs used often still compare by use (#523).
     */
    fun pairCount(previous: String?, word: String): Double =
        if (previous == null) 0.0 else countPair(pairs, previous, word)

    /** Score bonus of [word] right after [previous], for word pairs the user often types. */
    fun pairBonus(previous: String?, word: String): Double {
        if (previous == null) return 0.0
        val c = pairCount(previous, word)
        if (c <= 0.0) return 0.0
        return min(MAX_PAIR_BONUS, PAIR_WEIGHT * ln(1 + c))
    }

    /** In how many fields the user kept [typed] over the keyboard's correction of it (#410). */
    fun keptOverCorrectionCount(typed: String): Double = count(keptOverCorrection, typed)

    /** In how many messages the user typed [phrase] as a whole ([learnPhrase]). */
    fun phraseCount(phrase: String): Double = count(phrases, phrase)

    /**
     * The phrases the user typed in [PHRASE_LEARN_COUNT] messages or more, the most used first and at
     * most [MAX_OFFERED_PHRASES] (#140). A phrase with one of the user's Never suggest words ([blocked],
     * #45) is left out, also one learned before the word was blocked, so a shipped phrase can be offered
     * in its place. Worked out again only after a phrase was learned or the Never suggest words changed,
     * not on every key press.
     */
    fun learnedPhrases(): Phrases {
        val at = phraseChanges.get()
        val without = blocked
        offeredPhrases?.let { if (it.at == at && it.blocked === without) return it.list }
        val often = phrases.entries.filter { it.value >= PHRASE_LEARN_COUNT && !without.hits(it.key, casing) }
            .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .take(MAX_OFFERED_PHRASES)
        val list = if (often.isEmpty()) Phrases.EMPTY else Phrases(often.map { it.key }, casing)
        offeredPhrases = OfferedPhrases(at, without, list)
        return list
    }

    fun fixCount(typed: String, intended: String): Double = countPair(fixes, typed, intended)

    /** Words the user has turned [typed] into before, under either spelling of its mark. */
    fun fixesOf(typed: String): Set<String> {
        val spellings = Lexicon.variants(typed)
        if (spellings.size == 1) return fixTargets[typed].orEmpty()
        val out = LinkedHashSet<String>()
        for (k in spellings) fixTargets[k]?.let { out += it }
        return out
    }

    /** Count alone cannot promote a short pair. Corrector also checks the source dictionary. */
    internal fun confirmedFix(typed: String, intended: String): Boolean =
        fixCount(typed, intended) >= TRUSTED_FIX_COUNT && !shortFix(typed, intended)

    /** Score bonus of reading [typed] as [intended] when the user made exactly that fix before. */
    fun fixBonus(typed: String, intended: String): Double {
        val c = fixCount(typed, intended)
        if (c < 1.0) return 0.0
        return min(MAX_FIX_BONUS, FIX_BASE + FIX_WEIGHT * ln(c))
    }

    /**
     * Multiplier (0..1] on the cost of typing [typed] for [intended]: cheaper for the user's usual slips.
     * 1.0 for letters that are not neighbours on the current keys ([useKeys], #514).
     */
    fun confusionFactor(intended: Char, typed: Char): Double {
        val c = confusions["$typed$intended"] ?: return 1.0
        if (neighbours?.invoke(typed, intended) == false) return 1.0
        return max(MIN_CONFUSION_FACTOR, 1.0 / (1.0 + CONFUSION_WEIGHT * c))
    }

    /** Mean landing point of the user's finger on [ch], relative to the key centre; null until known. */
    fun touchOffset(ch: Char): Pair<Double, Double>? {
        val a = touches(largeKeys)[ch] ?: return null
        if (a[0] < MIN_TOUCHES) return null
        return a[1] / a[0] to a[2] / a[0]
    }

    // ---------------------------------------------------------------- learning

    /**
     * The user ended up with [word] after [previous] (null when unknown). Each word kept also moves the
     * [boldness] a little back toward 0 (#475): it follows how often the user has to fix or undo, not
     * how many times they ever did, so it stays at a bound only while that keeps happening.
     */
    fun learnWord(previous: String?, word: String) {
        if (word.isEmpty() || isBlocked(word)) return
        changing {
            setBoldness(boldness * (1 - BOLDNESS_DRIFT))
            val row = rowKey(words, word)
            words.merge(row, 1.0, Double::plus)
            changed(WORD, row)
            val pair = if (previous != null && !isBlocked(previous)) pairKeysIn(pairs, previous, word).firstOrNull()
                ?.let { (a, b) -> pairKey(a, b) } ?: pairKey(previous, word) else null
            if (pair != null) {
                pairs.merge(pair, 1.0, Double::plus)
                changed(PAIR, pair)
            }
            if (words.size > MAX_WORDS) capped(WORD, row)
            if (pairs.size > MAX_PAIRS) capped(PAIR, pair)
        }
    }

    /**
     * The user typed [phrase] as a whole in one more message (#140): words split by single spaces, the
     * last one may end in "?" or "!". Nothing is learned for a phrase that is not one ([isPhrase]) or
     * that has a Never suggest word (#45).
     */
    fun learnPhrase(phrase: String) {
        if (!isPhrase(phrase)) return
        if (blocked.hits(phrase, casing)) return
        changing {
            val row = rowKey(phrases, phrase)
            phrases.merge(row, 1.0, Double::plus)
            changed(PHRASE, row)
            if (phrases.size > MAX_PHRASES) capped(PHRASE, row)
            phraseChanges.incrementAndGet()
        }
    }

    /**
     * The user turned [typed] into [intended]: remember the pair and the letters confused in it, those
     * on neighbouring keys ([useKeys], #475). A letter turned into another letter ("в" -> "и") is a
     * word chosen instead of another, and a word completed ("на" -> "нас", [isCompletion], #488) a
     * completion: never a typo to make a habit of, nothing is learned from either.
     */
    fun learnFix(typed: String, intended: String) {
        if (typed.isEmpty() || intended.isEmpty() || typed == intended || isBlocked(typed) || isBlocked(intended)) return
        if (isLetterSwap(typed, intended) || isCompletion(typed, intended)) return
        changing {
            // Under the spellings of a row that is there already: one fix is one row however its marks were written.
            val (t, i) = pairKeysIn(fixes, typed, intended).firstOrNull() ?: (typed to intended)
            val fix = pairKey(t, i)
            fixes.merge(fix, 1.0, Double::plus)
            changed(FIX, fix)
            fixTargets.merge(t, setOf(i)) { a, b -> a + b }
            // The user fixes the word after all: keeping it over corrections was not meant.
            dropKept(typed)
            adjustConfusions(typed, intended, 1.0)
            if (fixes.size > MAX_FIXES) capped(FIX, fix)
        }
    }

    /**
     * A fix contributes its count once per differing neighbour position (#502). Derive the
     * positions from the pair itself, also on undo and pruning, including repeated letters.
     * Other words may contribute to exactly the same counter.
     */
    private fun adjustConfusions(typed: String, intended: String, delta: Double) {
        if (typed.length != intended.length) return
        val diffs = typed.indices.filter { typed[it] != intended[it] }
        if (diffs.size > MAX_CONFUSIONS_PER_FIX) return
        val near = neighbours
        for (i in diffs) {
            if (near != null && !near(typed[i], intended[i])) continue
            val key = "${typed[i]}${intended[i]}"
            confusions.compute(key) { _, old -> ((old ?: 0.0) + delta).takeIf { it > 0.0 } }
            changed(CONFUSION, key)
        }
    }

    /**
     * [prune] for the fixes: the confusions they counted change with them, and [fixTargets] follows.
     * Both tables change as a whole.
     */
    private fun pruneFixes(learned: String?) {
        prune(FIX, fixes, MAX_FIXES, learned, ::fixCountChanged)
        rebuildTargets()
        changedWhole(CONFUSION)
    }

    /** The count of the fix [key] changed by [delta] in a pass at the cap: the confusions it counted follow. */
    private fun fixCountChanged(key: String, delta: Double) = adjustConfusions(key.substringBefore('\t'), key.substringAfter('\t'), delta)

    /** The table [tag] grew past its cap with [learned]: pruned now, or noted for [pruneOverCaps] ([pruneLater]). Under [lock]. */
    private fun capped(tag: Char, learned: String?) {
        val later = pruneLater
        if (later == null) {
            if (tag == FIX) pruneFixes(learned) else prune(tag, table(tag), cap(tag), learned)
            return
        }
        val first = tag !in overCap
        overCap[tag] = learned
        if (first) later()
    }

    /**
     * Prunes the tables noted past their cap ([pruneLater]), on the owner's thread (#733), as [prune]
     * does: the counts are copied under [lock] (about 1 ms for 30,000 keys), the keys to drop picked
     * from the copy outside it (the sort is most of the cost), then halved and dropped under it in one
     * step. A key learned since the copy, and the one learned last as the table passed its cap, keep
     * their count and stay.
     */
    fun pruneOverCaps() {
        val noted = synchronized(lock) { HashMap(overCap).also { overCap.clear() } }
        for ((tag, learned) in noted) {
            val map = table(tag)
            val cap = cap(tag)
            val copy = synchronized(lock) { HashMap(map) }
            if (copy.size <= cap) continue // forgotten words, a Forget all or an import since
            val drop = lowest(copy, copy.size - (cap - cap / CAP_DROP_PART), learned)
            val counted: ((String, Double) -> Unit)? = if (tag == FIX) ::fixCountChanged else null
            changing {
                changedWhole(tag)
                for ((key, count) in map) {
                    if (key == learned || copy[key] != count) continue
                    map[key] = count / 2
                    counted?.invoke(key, -count / 2)
                }
                for (key in drop) {
                    val was = copy[key] ?: continue
                    val now = map[key] ?: continue
                    if (now != was / 2) continue // learned since the copy
                    map.remove(key)
                    counted?.invoke(key, -now)
                }
                if (tag == FIX) {
                    rebuildTargets()
                    changedWhole(CONFUSION)
                }
                if (tag == PHRASE) phraseChanges.incrementAndGet()
            }
        }
    }

    private fun table(tag: Char): ConcurrentHashMap<String, Double> = when (tag) {
        WORD -> words
        PAIR -> pairs
        FIX -> fixes
        KEPT -> keptOverCorrection
        PHRASE -> phrases
        else -> error("no table with a cap: $tag")
    }

    private fun cap(tag: Char): Int = when (tag) {
        WORD -> MAX_WORDS
        PAIR -> MAX_PAIRS
        FIX -> MAX_FIXES
        KEPT -> MAX_KEPT_OVER_CORRECTION
        PHRASE -> MAX_PHRASES
        else -> error("no table with a cap: $tag")
    }

    /**
     * Rows of one key written in more than one spelling of its marks ("ג׳ינס" and "ג'ינס"; a store written before
     * kept both) are one row: the counts added under the key that came first, the others noted gone, so the next
     * save deletes them (#761). Reads already add the spellings ([Lexicon.variants]); this keeps the store from
     * holding a row twice. Called on load, before anything else touches the model.
     */
    private fun mergeSpellings() {
        val tables = listOf(WORD to words, PAIR to pairs, FIX to fixes, KEPT to keptOverCorrection, PHRASE to phrases)
        for ((tag, table) in tables) {
            val first = HashMap<String, String>()
            for (key in table.keys.toList()) {
                if (key.none { it == '\'' || it == '׳' }) continue
                val kept = first.getOrPut(Lexicon.folded(key)) { key }
                if (kept == key) continue
                table[kept] = (table[kept] ?: 0.0) + (table.remove(key) ?: 0.0)
                changed(tag, key)
                changed(tag, kept)
            }
        }
    }

    private fun rebuildTargets() {
        fixTargets.clear()
        for (key in fixes.keys) {
            fixTargets.merge(key.substringBefore('\t'), setOf(key.substringAfter('\t'))) { a, b -> a + b }
        }
    }

    /** A touch on [ch] in the layout used at commit, which may have changed by the time the text is final. */
    fun learnTouch(ch: Char, touch: Touch, large: Boolean = largeKeys) = changing {
        val table = touches(large)
        val old = table[ch] ?: doubleArrayOf(0.0, 0.0, 0.0)
        // A moving average: once there are many touches, older ones weigh less.
        val keep = if (old[0] >= MAX_TOUCHES) (MAX_TOUCHES - 1) / old[0] else 1.0
        table[ch] = doubleArrayOf(old[0] * keep + 1, old[1] * keep + touch.dx, old[2] * keep + touch.dy)
        changed(if (large) LARGE_TOUCH else TOUCH, ch.toString())
    }

    /**
     * The user undid or reverted an auto-correction of [typed] to [corrected]: the keyboard becomes
     * gentler, and a learned habit of that fix is forgotten, so it does not come back on its own.
     */
    fun learnRejectedCorrection(typed: String? = null, corrected: String? = null) = changing {
        setBoldness((boldness - BOLDNESS_DOWN).coerceAtLeast(MIN_BOLDNESS))
        if (typed != null && corrected != null) forgetFix(typed, corrected)
    }

    /**
     * The user kept [typed] over the keyboard's correction of it, in one more field (#410). Returns in
     * how many fields they did.
     */
    fun learnKeptOverCorrection(typed: String): Double {
        if (typed.isEmpty()) return 0.0
        if (isBlocked(typed)) return keptOverCorrectionCount(typed)
        changing {
            val row = rowKey(keptOverCorrection, typed)
            keptOverCorrection.merge(row, 1.0, Double::plus)
            changed(KEPT, row)
            if (keptOverCorrection.size > MAX_KEPT_OVER_CORRECTION) capped(KEPT, row)
        }
        return keptOverCorrectionCount(typed)
    }

    /** [typed] joined the user's words: its count of fields kept over a correction is done with. */
    fun forgetKeptOverCorrection(typed: String) = changing { dropKept(typed) }

    /** Removes the count of [typed], in each spelling of its mark that the table holds; called under [lock]. */
    private fun dropKept(typed: String) {
        for (k in Lexicon.variants(typed)) if (keptOverCorrection.remove(k) != null) changed(KEPT, k)
    }

    /** Forgets the fix of [typed] to [intended], each spelling of the marks of either word that is learned. */
    private fun forgetFix(typed: String, intended: String) {
        for ((t, i) in pairKeysIn(fixes, typed, intended)) forgetFixKey(t, i)
    }

    /** Forgets the fix of [typed] to [intended] as these exact words, with its letter confusions. */
    private fun forgetFixKey(typed: String, intended: String) {
        val fix = pairKey(typed, intended)
        val count = fixes.remove(fix) ?: return
        changed(FIX, fix)
        adjustConfusions(typed, intended, -count)
        fixTargets.computeIfPresent(typed) { _, targets -> (targets - intended).ifEmpty { null } }
    }

    /** The user had to fix a typo the keyboard left alone. */
    fun learnMissedCorrection() = changing {
        setBoldness((boldness + BOLDNESS_UP).coerceAtMost(MAX_BOLDNESS))
    }

    private fun setBoldness(value: Double) {
        boldness = value
        changed(BOLDNESS, "")
    }

    /**
     * Runs a change under [lock], then moves [version] on. A reader that sees the new version also sees
     * the change; a result computed from the old version during the change is never reused after it.
     */
    private inline fun changing(change: () -> Unit) {
        synchronized(lock) {
            try {
                change()
            } finally {
                changes.incrementAndGet()
            }
        }
    }

    /**
     * Notes an entry changed or removed, for the next flush; called under [lock]. Not when its table is
     * noted whole already: the flush writes that table as it is then, its keys with it.
     */
    private fun changed(tag: Char, key: String) {
        if (tag !in changedTables) changedKeys += Key(tag, key)
    }

    /**
     * Notes the table [tag] changed as a whole, its keys noted so far dropped: the flush writes the table
     * as it is then. So the notes never outgrow the tables, also while nothing takes them (#727: a build
     * that still saves to the text files).
     */
    private fun changedWhole(tag: Char) {
        if (changedTables.add(tag)) changedKeys.removeAll { it.tag == tag }
    }

    /**
     * Forgets [word] everywhere in this model (Dmitry on #644: a word the user deletes is deleted
     * everywhere): its count, every pair with it on either side, the fixes to it and from it with the
     * letter confusions they added, its count of fields kept over a correction, and every phrase that
     * holds it as a whole word. Words compare as [ForgottenWord] folds them (case, "ё", apostrophes),
     * as the Never suggest words do. Where the keys are touched and the boldness are no word's, and stay.
     */
    fun forgetWord(word: String): List<Entry> {
        val gone = ForgottenWord(word)
        val taken = ArrayList<Entry>()
        changing {
            drop(WORD, words, gone::isWord, taken)
            drop(PAIR, pairs, gone::inKey, taken)
            fixes.keys.filter(gone::inKey).forEach { key ->
                fixes[key]?.let { taken += Entry(FIX, key, doubleArrayOf(it)) }
                forgetFixKey(key.substringBefore('\t'), key.substringAfter('\t'))
            }
            drop(KEPT, keptOverCorrection, gone::isWord, taken)
            if (drop(PHRASE, phrases, gone::inPhrase, taken)) phraseChanges.incrementAndGet()
        }
        return taken
    }

    /**
     * Puts back what [forgetWord] gave ([taken]): a deletion that was neither made nor kept (#736). Each
     * count is added to what the model learned since, a fix with its letter confusions; every entry is
     * noted changed, so the next save writes it back. The caps apply at the next learning (#733).
     */
    fun putBack(taken: List<Entry>) = changing {
        for (e in taken) {
            when (e.tag) {
                FIX -> {
                    val typed = e.key.substringBefore('\t')
                    val intended = e.key.substringAfter('\t')
                    fixes.merge(e.key, e.value, Double::plus)
                    adjustConfusions(typed, intended, e.value)
                    fixTargets.merge(typed, setOf(intended)) { a, b -> a + b }
                }
                else -> countTable(e.tag)?.let { (it as MutableMap<String, Double>).merge(e.key, e.value, Double::plus) } ?: continue
            }
            changed(e.tag, e.key)
            if (e.tag == PHRASE) phraseChanges.incrementAndGet()
        }
    }

    /**
     * Removes the keys of [table] that [match], each noted changed and added to [taken] with its count:
     * the next flush deletes their rows, also when it took their earlier change already ([rowsOf] reads
     * the model as it is then).
     */
    private fun drop(tag: Char, table: MutableMap<String, Double>, match: (String) -> Boolean, taken: MutableList<Entry>): Boolean {
        val keys = table.keys.filter(match)
        keys.forEach { key ->
            table.remove(key)?.let { taken += Entry(tag, key, doubleArrayOf(it)) }
            changed(tag, key)
        }
        return keys.isNotEmpty()
    }

    // ---------------------------------------------------------------- what changed (#727)

    /** One entry of the model by its [tag] and [key], as [Entry] has them; it may be gone from the model. */
    data class Key(val tag: Char, val key: String)

    /** What changed between two flushes: these [keys], and the [tables] (by tag) changed as a whole. */
    class Changes(val keys: Set<Key>, val tables: Set<Char>) {
        val isEmpty: Boolean get() = keys.isEmpty() && tables.isEmpty()
    }

    /**
     * What [changes] hold, as the model has it at the moment of the call: the [tables] whole, the
     * [entries] still there, and the keys [gone] from it. A key of a table given whole is in that table only.
     */
    class Rows(val tables: Map<Char, List<Entry>>, val entries: List<Entry>, val gone: List<Key>)

    /** Whether anything changed since the last [takeChanges]: no flush is needed when not. */
    val hasChanges: Boolean get() = synchronized(lock) { changedKeys.isNotEmpty() || changedTables.isNotEmpty() }

    /** What changed since the last call, which starts noting anew. */
    fun takeChanges(): Changes = synchronized(lock) {
        Changes(changedKeys.toHashSet(), changedTables.toHashSet()).also {
            changedKeys.clear()
            changedTables.clear()
        }
    }

    /** [changes] were not written: they are noted again, for the next flush. */
    fun giveBack(changes: Changes) = synchronized(lock) {
        changes.tables.forEach(::changedWhole)
        changes.keys.forEach { changed(it.tag, it.key) }
    }

    /**
     * The rows of [changes] as the model holds them now, not when they were taken: a word forgotten since
     * is [Rows.gone], so a deletion wins over a change taken before it. Holds [lock] only while copying
     * the keys. A table changed whole (20,000 rows and more) is copied without it, so typing never waits
     * for that copy (47 ms on the emulator): its maps take changes while they are read, and a change made
     * meanwhile is noted again, so the next save writes it as it is then.
     */
    fun rowsOf(changes: Changes): Rows {
        val entries = ArrayList<Entry>()
        val gone = ArrayList<Key>()
        synchronized(lock) {
            val start = System.nanoTime()
            for (k in changes.keys) {
                if (k.tag in changes.tables) continue
                val e = entryOf(k)
                if (e == null) gone += k else entries += e
            }
            lastLockNanos = System.nanoTime() - start
        }
        return Rows(changes.tables.associateWith(::tableEntries), entries, gone)
    }

    /** How long the last [rowsOf] held [lock], for the store's bench. */
    @Volatile var lastLockNanos = 0L
        private set

    private fun entryOf(k: Key): Entry? = when (k.tag) {
        BOLDNESS -> Entry(BOLDNESS, "", doubleArrayOf(boldness))
        TOUCH, LARGE_TOUCH -> k.key.singleOrNull()?.let { touches(k.tag == LARGE_TOUCH)[it] }?.let { Entry(k.tag, k.key, it.copyOf()) }
        else -> countTable(k.tag)?.get(k.key)?.let { Entry(k.tag, k.key, doubleArrayOf(it)) }
    }

    private fun tableEntries(tag: Char): List<Entry> = when (tag) {
        TOUCH, LARGE_TOUCH -> touches(tag == LARGE_TOUCH).map { (ch, a) -> Entry(tag, ch.toString(), a.copyOf()) }
        else -> countTable(tag)?.map { (k, c) -> Entry(tag, k, doubleArrayOf(c)) }.orEmpty()
    }

    private fun countTable(tag: Char): Map<String, Double>? = counts().firstOrNull { it.first == tag }?.second

    // ---------------------------------------------------------------- saving

    /**
     * One saved entry of the model, as a line of [save] holds it: [tag] ("b" boldness, "w" word, "p"
     * pair, "f" fix, "r" kept over a correction, "c" confusion, "s" phrase, "t" and "T" touches on the
     * standard and the large keys), [key] (the word, "previous\tword" for a pair, "typed\tintended" for
     * a fix, two letters for a confusion, one letter for a touch, "" for the boldness) and [values]
     * (one count; count, sum dx, sum dy for a touch). The personal store keeps the same entries as
     * rows (#719).
     */
    class Entry(val tag: Char, val key: String, val values: DoubleArray) {
        val value: Double get() = values[0]
    }

    /** Every entry of the model, in the order [save] writes them. */
    fun entries(): Sequence<Entry> = sequence {
        yield(Entry(BOLDNESS, "", doubleArrayOf(boldness)))
        for ((tag, table) in counts()) table.forEach { (k, c) -> yield(Entry(tag, k, doubleArrayOf(c))) }
        standardTouches.forEach { (ch, a) -> yield(Entry(TOUCH, ch.toString(), a.copyOf())) }
        largeTouches.forEach { (ch, a) -> yield(Entry(LARGE_TOUCH, ch.toString(), a.copyOf())) }
    }

    /**
     * The tables of counts, in the order [save] writes them. Phrases come after the confusions: a
     * keyboard from before #140 skips their lines.
     */
    private fun counts(): List<Pair<Char, Map<String, Double>>> =
        listOf(WORD to words, PAIR to pairs, FIX to fixes, KEPT to keptOverCorrection, CONFUSION to confusions, PHRASE to phrases)

    fun save(out: Appendable) {
        out.append(HEADER).append('\n')
        for (e in entries()) {
            out.append(e.tag)
            if (e.tag != BOLDNESS) out.append('\t').append(e.key)
            e.values.forEach { out.append('\t').append(it.toString()) }
            out.append('\n')
        }
    }

    /**
     * Takes [e] into the model when it is one [save] could have written and the model still keeps:
     * the checks of a saved line, whether it was read from the text or from the personal store.
     */
    private fun put(e: Entry) {
        // A stored row the model does not keep is noted changed: the next flush deletes it (#727).
        if (!take(e)) synchronized(lock) { changed(e.tag, e.key) }
    }

    /**
     * Takes [e] into its table; false when the model does not keep it. A value that is not finite
     * ("NaN", "Infinity": a damaged file) is not kept, like any broken line: counts that are not
     * numbers would stop [prune] from dropping anything at the cap (#733).
     */
    private fun take(e: Entry): Boolean {
        if (e.values.size != valueCount(e.tag) || e.values.any { !it.isFinite() }) return false
        val parts = e.key.split('\t')
        val table: MutableMap<String, Double> = when (e.tag) {
            BOLDNESS -> {
                boldness = e.value.coerceIn(MIN_BOLDNESS, MAX_BOLDNESS)
                return true
            }
            TOUCH, LARGE_TOUCH -> {
                if (e.key.length != 1) return false
                touches(e.tag == LARGE_TOUCH)[e.key[0]] = e.values.copyOf()
                return true
            }
            WORD -> words.takeIf { parts.size == 1 }
            PAIR -> pairs.takeIf { parts.size == 2 }
            FIX -> fixes.takeIf { parts.size == 2 && !isLetterSwap(parts[0], parts[1]) && !isCompletion(parts[0], parts[1]) }
            KEPT -> keptOverCorrection.takeIf { parts.size == 1 }
            CONFUSION -> confusions.takeIf { e.key.length == 2 && parts.size == 1 }
            PHRASE -> phrases.takeIf { parts.size == 1 && isPhrase(e.key) }
            else -> null
        } ?: return false
        table[e.key] = e.value
        return true
    }

    /**
     * Brings [map] of the table [tag], just grown past its [cap], back to its cap less one part in
     * [CAP_DROP_PART] (#733). Every count is halved once, so old habits still fade; then the lowest
     * counts go until that many are left, in [lowest]'s fixed order, so what is left never depends on
     * the map's order. [learned], the key just learned, always stays and keeps its count: it is read
     * right after (a word is learned at 3 uses). [changed] hears each change of a key's count: minus
     * its whole count when it goes. Halving alone, as before, dropped nothing when every count was 1 or
     * more, and then the next new key halved the table again, down to nothing. Nearly every row of the
     * table changes, so the next flush writes it whole (#727).
     */
    private fun prune(
        tag: Char,
        map: ConcurrentHashMap<String, Double>,
        cap: Int,
        learned: String?,
        changed: ((key: String, delta: Double) -> Unit)? = null,
    ) {
        changedWhole(tag)
        for ((key, count) in map) {
            if (key == learned) continue
            map[key] = count / 2
            changed?.invoke(key, -count / 2)
        }
        val excess = map.size - (cap - cap / CAP_DROP_PART)
        if (excess <= 0) return
        for (key in lowest(map, excess, learned)) {
            val count = map.remove(key) ?: continue
            changed?.invoke(key, -count)
        }
    }

    companion object {
        private const val HEADER = "personal-model v1"
        private const val WORD_WEIGHT = 0.5
        private const val MAX_WORD_BONUS = 2.5
        private const val PAIR_WEIGHT = 0.8
        private const val MAX_PAIR_BONUS = 3.0
        private const val FIX_BASE = 2.0
        private const val FIX_WEIGHT = 1.5
        private const val MAX_FIX_BONUS = 6.0
        private const val TRUSTED_FIX_COUNT = 2.0

        // Count letters, not UTF-16 units or vowel marks. The same rule applies to every script.
        internal fun shortFix(typed: String, intended: String) =
            Corrector.letterCount(typed) <= 2 || Corrector.letterCount(intended) <= 2
        private const val CONFUSION_WEIGHT = 0.25
        private const val MIN_CONFUSION_FACTOR = 0.4
        private const val MAX_CONFUSIONS_PER_FIX = 2
        private const val MIN_TOUCHES = 15.0
        private const val MAX_TOUCHES = 400.0
        private const val BOLDNESS_DOWN = 0.3
        private const val BOLDNESS_UP = 0.15
        /**
         * The share of the boldness each kept word takes away (#475): about 230 words halve it. A user
         * who fixes a typo the keyboard left alone in one word of 33 or more stays at [MAX_BOLDNESS]
         * (0.15 up, 33 x 0.003 x 1.5 down); one in a hundred settles near 0.5.
         */
        private const val BOLDNESS_DRIFT = 0.003
        private const val MIN_BOLDNESS = -2.0
        private const val MAX_BOLDNESS = 1.5
        private const val MAX_WORDS = 20_000
        private const val MAX_PAIRS = 30_000
        private const val MAX_FIXES = 5_000
        private const val MAX_KEPT_OVER_CORRECTION = 5_000
        private const val MAX_PHRASES = 2_000
        /** A table that grew past its cap is brought back to its cap less one part in this many ([prune]): 90%. */
        private const val CAP_DROP_PART = 10

        /** A phrase typed as a whole in this many messages is offered (#140), as a word typed this often is learned. */
        const val PHRASE_LEARN_COUNT = 3.0

        /** The most learned phrases offered: each key press looks through them all. */
        const val MAX_OFFERED_PHRASES = 100

        /** Longer text is a sentence, not a phrase. */
        private const val MAX_PHRASE_LENGTH = 64

        /**
         * [phrase] is one the model keeps ([learnPhrase]): 2 to [Phrases.MAX_WORDS] words ([Phrases.isWord])
         * split by single spaces, the last one may end in "?" or "!", at most [MAX_PHRASE_LENGTH] characters.
         */
        fun isPhrase(phrase: String): Boolean {
            if (phrase.length > MAX_PHRASE_LENGTH) return false
            val words = phrase.removeSuffix("?").removeSuffix("!").split(' ')
            return words.size in 2..Phrases.MAX_WORDS && words.all(Phrases::isWord)
        }

        private fun pairKey(a: String, b: String) = "$a\t$b"

        /**
         * The [n] keys of [map] with the lowest counts, [kept] never among them. Between equal counts the
         * order is fixed but spread out: by a mixed hash of the key ([spread]), by the key itself only on
         * equal hashes. String order alone would drop, at every pass, the words of one script and one
         * part of the alphabet first. Only the keys at the last count taken are sorted, so a table of
         * mostly different counts costs little more than sorting its counts.
         */
        internal fun lowest(map: Map<String, Double>, n: Int, kept: String?): List<String> {
            val counts = DoubleArray(map.size)
            var size = 0
            for ((key, count) in map) if (key != kept) counts[size++] = count
            if (n >= size) return map.keys.filter { it != kept }
            val sorted = counts.copyOf(size).apply { sort() }
            val limit = sorted[n - 1]
            val below = ArrayList<String>(n)
            val ties = ArrayList<String>()
            for ((key, count) in map) {
                if (key == kept) continue
                if (count < limit) below += key else if (count == limit) ties += key
            }
            return below + firstTies(ties, n - below.size)
        }

        /**
         * The first [n] of [ties] by [spread], by the key on equal hashes. Each hash is worked out once
         * and sorted with its key's index as one long: every key of a full table can be a tie (all seen
         * once), and a comparator working the hash out per comparison took 50 to 140 ms there.
         */
        private fun firstTies(ties: List<String>, n: Int): List<String> {
            val order = LongArray(ties.size) { (spread(ties[it]).toLong() shl 32) or it.toLong() }
            order.sort()
            val out = ArrayList<String>(n)
            var i = 0
            while (out.size < n && i < order.size) {
                val hash = order[i] shr 32
                var j = i + 1
                while (j < order.size && order[j] shr 32 == hash) j++
                if (j == i + 1) {
                    out += ties[(order[i] and 0xFFFF_FFFFL).toInt()]
                } else {
                    // Equal hashes are rare: only then are their keys gathered and sorted.
                    out += (i until j).map { ties[(order[it] and 0xFFFF_FFFFL).toInt()] }.sorted()
                }
                i = j
            }
            return out.take(n)
        }

        /**
         * The key's string hash, its bits mixed (MurmurHash3's final mix), so keys that differ only in
         * their last letters land far apart. The same on every phone and every run.
         */
        internal fun spread(key: String): Int {
            var h = key.hashCode()
            h = h xor (h ushr 16)
            h *= -0x7a143595 // 0x85ebca6b
            h = h xor (h ushr 13)
            h *= -0x3d4d51cb // 0xc2b2ae35
            return h xor (h ushr 16)
        }

        /** [typed] and [intended] are one letter each: a word swapped for another, never a fix learned ([learnFix]). */
        private fun isLetterSwap(typed: String, intended: String) = typed.length == 1 && intended.length == 1

        /**
         * [intended] is [typed] completed, both in lower case ("толь" -> "только"): a word finished, never
         * a typo fixed (#488). Neither the learner nor [learnFix] learns it as a fix: a learned one made
         * the typed prefix and Space turn into the long word.
         */
        fun isCompletion(typed: String, intended: String) =
            typed.isNotEmpty() && intended.length > typed.length && intended.startsWith(typed)

        /**
         * Reads a model written by [save]; unknown or broken lines (a number that is not finite too) are skipped, and so are the fixes
         * [learnFix] no longer learns (a letter for a letter, #475; a word completed, #488). The
         * remaining counts are ranking evidence only. Trust is never loaded: [confirmedFix] and
         * [Corrector.trustedFix] recheck length and the current dictionary even for old v1 data.
         * Confusions of letters that are not neighbours are kept, but not used once the model is given its
         * keys ([useKeys]).
         */
        fun load(lang: String, reader: BufferedReader): PersonalModel {
            val first = reader.readLine() ?: return PersonalModel(lang)
            if (first != HEADER) return PersonalModel(lang)
            return fromEntries(lang, reader.lineSequence().mapNotNull(::entryOf))
        }

        /**
         * A model of [entries] ([Entry], as [entries] gives them or the personal store keeps them, #719),
         * with the checks [load] makes of each saved line: an entry the model would not keep is left out.
         */
        fun fromEntries(lang: String, entries: Sequence<Entry>): PersonalModel {
            val m = PersonalModel(lang)
            entries.forEach(m::put)
            m.mergeSpellings()
            m.rebuildTargets()
            return m
        }

        /**
         * The entry of a saved [line], null when it is not one: a tag with its key and values, split at
         * tabs. The boldness line needs only its value.
         */
        private fun entryOf(line: String): Entry? {
            val f = line.split('\t')
            val tag = f.first().singleOrNull() ?: return null
            if (tag == BOLDNESS) return f.getOrNull(1)?.toDoubleOrNull()?.let { Entry(tag, "", doubleArrayOf(it)) }
            val keyParts = when (tag) {
                PAIR, FIX -> 2
                WORD, KEPT, CONFUSION, PHRASE, TOUCH, LARGE_TOUCH -> 1
                else -> return null
            }
            if (f.size != 1 + keyParts + valueCount(tag)) return null
            val values = DoubleArray(valueCount(tag))
            for (i in values.indices) values[i] = f[1 + keyParts + i].toDoubleOrNull() ?: return null
            return Entry(tag, f.subList(1, 1 + keyParts).joinToString("\t"), values)
        }

        /** How many values an entry of [tag] holds: count, sum dx and sum dy for a touch, one count otherwise. */
        private fun valueCount(tag: Char): Int = if (tag == TOUCH || tag == LARGE_TOUCH) 3 else 1

        const val BOLDNESS = 'b'
        const val WORD = 'w'
        const val PAIR = 'p'
        const val FIX = 'f'
        const val KEPT = 'r'
        const val CONFUSION = 'c'
        const val PHRASE = 's'
        const val TOUCH = 't'
        const val LARGE_TOUCH = 'T'
    }
}
