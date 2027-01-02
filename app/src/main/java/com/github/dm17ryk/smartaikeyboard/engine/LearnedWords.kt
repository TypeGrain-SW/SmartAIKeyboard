package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where a learned word came from. [code] is what the file keeps: never change one. What the settings
 * page shows for each is a string resource (#759).
 */
enum class WordSource(val code: String) {
    /** An unknown word the user kept as typed several times. */
    TYPED("typed"),
    /** The user edited a word into it by hand. */
    EDITED("edited"),
    /** The user undid (or reverted) the keyboard's correction of it. */
    UNDO("undo"),
    /** The user picked exactly what they typed in the suggestions. */
    PICKED("picked"),
    /** Added on the dictionary page. */
    HAND("hand"),
    /** Added by the dictionary review (#91). */
    AI("ai"),
    /** Learned before the keyboard kept where words came from. */
    UNKNOWN("unknown"),
    /**
     * Not a learned word: the mark of a name the user deleted on the Learned words page (#811). It is on the
     * Removed list only, so that the keyboard does not count that name's capital again; restoring it
     * only lifts that, it brings back no word ([LearnedWords.restore]).
     */
    NAME("name");

    companion object {
        fun byCode(code: String?): WordSource = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/**
 * Why a word left the learned words. [code] is what the file keeps: never change one. What the settings
 * page shows for each is a string resource (#759).
 */
enum class RemovedReason(val code: String) {
    DELETED("deleted"),
    /** Renamed on the dictionary page: the old spelling. */
    EDITED("edited"),
    /** Learned from an undo, then the user corrected the word after all. */
    FIXED("fixed"),
    /** A clean-up of words that do not look like words (#89). */
    CLEANUP("cleanup"),
    /** The dictionary review (#91). */
    REVIEW("review");

    companion object {
        fun byCode(code: String?): RemovedReason = entries.firstOrNull { it.code == code } ?: DELETED
    }
}

/**
 * One learned word. [added] and [lastUsed] are epoch ms, 0 when not known (words learned before
 * this was kept). [kept]: the user checked it, so clean-ups and reviews leave it alone. [asked]: when the
 * user last asked for the word by hand (added, edited into, moved here, restored, checked, undone back or
 * picked), epoch ms; 0 when never, or not known (a row from before #750). The keyboard's own learning never
 * sets it: it is what a deletion known only later is compared with ([TextMerge][com.github.dm17ryk.smartaikeyboard.store.TextMerge]).
 */
data class LearnedWord(
    val word: String,
    val source: WordSource,
    val count: Int,
    val added: Long,
    val lastUsed: Long,
    val kept: Boolean = false,
    val asked: Long = 0L,
)

/**
 * A word taken out of the learned words, kept so it can be restored. [note]: the new spelling of an edit. Its
 * [entry] has no [LearnedWord.asked]: the user no longer asks for it, and one who restores it asks for it then.
 */
data class RemovedWord(val entry: LearnedWord, val removedAt: Long, val reason: RemovedReason, val note: String? = null) {
    val word: String get() = entry.word
}

enum class WordSort { NEWEST, MOST_USED }

/**
 * The words the keyboard learned in one language, with where each came from, how often it was used
 * and when, plus the words removed from it (so they can be restored, and are not learned back on
 * their own). Words are kept lowercase, as the corrector keeps them.
 *
 * Saved as text: a header line, then one tab-separated line per word ("w") and per removed word
 * ("r"). A word's [LearnedWord.asked] is one more field at the end of its line, when there is one: a build that
 * does not know it reads the line without it. The file of older versions, one word per line, is read as words of unknown source.
 * Changed on the main thread and saved on a worker: every method is synchronized.
 */
class LearnedWords {
    private val words = LinkedHashMap<String, LearnedWord>()
    private val removed = LinkedHashMap<String, RemovedWord>()

    /** Read from the old one-word-per-line file: saving it writes the new format. */
    var migrated: Boolean = false
        private set

    @get:Synchronized val size: Int get() = words.size
    @get:Synchronized val removedSize: Int get() = removed.size

    /**
     * The key a word [w] (normalized) is kept under in [words]: as the user wrote it, so the same word in
     * another spelling of its marks (the Hebrew geresh or the apostrophe, each mark on its own, [Lexicon.variants],
     * #761) finds the entry that is there; [w] itself when none is. One rule for every look-up, so one word is
     * never two entries.
     */
    private fun wordKey(w: String): String =
        if (w in words) w else Lexicon.variants(w).firstOrNull { it in words } ?: w

    /** As [wordKey], for the Removed list. */
    private fun removedKey(w: String): String =
        if (w in removed) w else Lexicon.variants(w).firstOrNull { it in removed } ?: w

    @Synchronized fun get(word: String): LearnedWord? = words[wordKey(normalize(word))]

    @Synchronized operator fun contains(word: String): Boolean = wordKey(normalize(word)) in words

    /** True for a word removed from the list: it is not learned back on its own. */
    @Synchronized fun isRemoved(word: String): Boolean = removedKey(normalize(word)) in removed

    /**
     * Adds a new word. A removed word comes back only when added by hand ([WordSource.HAND]); the
     * keyboard's own learning leaves it out. Returns false when nothing was added.
     */
    @Synchronized fun add(word: String, source: WordSource, now: Long, count: Int = 1): Boolean {
        val w = normalize(word)
        if (!isValid(w) || wordKey(w) in words) return false
        val gone = removedKey(w)
        if (gone in removed) {
            if (source != WordSource.HAND) return false
            unsetRemoved(gone)
        }
        setWord(w, LearnedWord(w, source, max(1, count), now, now, asked = if (source in INSISTED) now else 0L))
        return true
    }

    /**
     * The user insisted on a word learned only by use ([WordSource.TYPED], [WordSource.UNKNOWN]): it is
     * theirs now, from [source] ([Corrector.addUserWord], #753). [inUse]: as it is put in (an undo, a
     * pick), a use counted here, as [add] counts it, at [now]. Returns false when nothing changed.
     */
    @Synchronized fun insist(word: String, source: WordSource, now: Long, inUse: Boolean = false): Boolean {
        val w = wordKey(normalize(word))
        val e = words[w] ?: return false
        if (e.source !in UNCLAIMED || source in UNCLAIMED) return false
        val own = e.copy(source = source, asked = if (source in INSISTED) max(e.asked, now) else e.asked)
        setWord(w, if (inUse) own.copy(count = e.count + 1, lastUsed = now) else own)
        return true
    }

    /**
     * The user asked by hand for a word that is there already, and their own ([LearnedWord.asked], #750). Returns
     * false when it is not a learned word.
     */
    @Synchronized fun ask(word: String, now: Long): Boolean {
        val w = wordKey(normalize(word))
        val e = words[w] ?: return false
        setWord(w, e.copy(asked = max(e.asked, now)))
        return true
    }

    /** What [askFor] did: a word [ADDED], one learned only by use now the user's own ([CLAIMED]), one asked for [AGAIN], or [NOTHING]. */
    enum class Asked { ADDED, CLAIMED, AGAIN, NOTHING }

    /**
     * The one door for a word the user asks for by hand ([source]), new, learned by use or their own already:
     * whatever the list had of it, it ends with the time [now] ([LearnedWord.asked], #750). The keyboard's own
     * learning ([UNCLAIMED]) comes through here too and sets no time. A word on the Removed list comes back only
     * as [add] lets it. [count]: its uses when it is new; [inUse]: see [insist].
     */
    @Synchronized fun askFor(word: String, source: WordSource, now: Long, count: Int = 1, inUse: Boolean = false): Asked = when {
        add(word, source, now, count) -> Asked.ADDED
        insist(word, source, now, inUse) -> Asked.CLAIMED
        source in INSISTED && ask(word, now) -> Asked.AGAIN
        else -> Asked.NOTHING
    }

    /** The word was used once more. Returns false when it is not a learned word. */
    @Synchronized fun bump(word: String, now: Long): Boolean {
        val w = wordKey(normalize(word))
        val e = words[w] ?: return false
        setWord(w, e.copy(count = e.count + 1, lastUsed = now))
        return true
    }

    /**
     * Takes [word] out as if it had never been learned: not on the removed list, so it can be learned again
     * ([Corrector.takeBackUserWord], #1229). Returns it as it was, for [putBack]; null when it is not a learned word.
     */
    @Synchronized fun drop(word: String): LearnedWord? {
        val w = wordKey(normalize(word))
        val e = words.remove(w) ?: return null
        noteWord(w, moved = false)
        return e
    }

    /** Puts back [e], which [drop] took out, as it was (#1266). Returns false, and nothing changes, when the word is there again or was removed since. */
    @Synchronized fun putBack(e: LearnedWord): Boolean {
        if (wordKey(e.word) in words || removedKey(e.word) in removed) return false
        setWord(e.word, e)
        return true
    }

    /** Moves the word to the removed list. Returns false when it is not a learned word. */
    @Synchronized fun remove(word: String, reason: RemovedReason, now: Long, note: String? = null): Boolean {
        val w = wordKey(normalize(word))
        val e = words.remove(w) ?: return false
        noteWord(w, moved = false)
        unsetRemoved(removedKey(w)) // re-inserted last: the newest removal
        setRemoved(w, RemovedWord(e.copy(asked = 0L), now, reason, note?.let(::normalize)?.takeIf(::isValid)))
        while (removed.size > MAX_REMOVED) unsetRemoved(removed.keys.first())
        return true
    }

    /**
     * Brings a removed word back as it was; a deleted name ([removeName]) only comes off the list, it was
     * no word. [now]: when the user asked for it back ([LearnedWord.asked]); when a deletion that failed is
     * undone, the time it had ([askedFor]). Returns false when it is not in the removed list.
     */
    @Synchronized fun restore(word: String, now: Long = 0L): Boolean {
        val w = normalize(word)
        val r = unsetRemoved(removedKey(w)) ?: return false
        if (wordKey(w) !in words && r.entry.source != WordSource.NAME) setWord(r.entry.word, r.entry.copy(asked = now))
        return true
    }

    /**
     * The user deleted the name [word] on the Learned words page (#811), whose capital rows are kept under
     * [spellings] (as [ForgottenWord] reads them: "ё" as "е"): the learned forms of the word are [forget]ten,
     * and [word] and every spelling go on the Removed list, none of which was a learned word, as [removeName]
     * does. Returns what [restore] puts back, to undo it: the learned forms and the spellings marked.
     */
    @Synchronized fun forgetName(word: String, spellings: Collection<String>, now: Long): List<String> {
        val forms = forget(word, now)
        val marked = (listOf(word) + spellings).map(::normalize).distinct().filter { removeName(it, now) }
        return forms + marked
    }

    /**
     * The user deleted the name [word] on the Learned words page (#811), which is no learned word: it goes on
     * the Removed list as a word does ([RemovedReason.DELETED]), so that the keyboard does not count its
     * capital again ([Corrector.mayLearn]) until the user adds or restores it. False, and nothing changed,
     * when it is a learned word (that one is [forget]ten) or is on the list already.
     */
    @Synchronized fun removeName(word: String, now: Long): Boolean {
        val w = normalize(word)
        if (!isValid(w) || wordKey(w) in words || removedKey(w) in removed) return false
        setRemoved(w, RemovedWord(LearnedWord(w, WordSource.NAME, 1, now, now), now, RemovedReason.DELETED))
        while (removed.size > MAX_REMOVED) unsetRemoved(removed.keys.first())
        return true
    }

    /**
     * Forgets a removed word for good (the keyboard may then learn it again): no note of the removed
     * list names it any more either (#719).
     */
    @Synchronized fun dropRemoved(word: String): Boolean {
        if (unsetRemoved(removedKey(normalize(word))) == null) return false
        clearNotes(ForgottenWord(word))
        return true
    }

    /** Empties the Removed list. Returns false when it was empty. */
    @Synchronized fun clearRemoved(): Boolean {
        if (removed.isEmpty()) return false
        removed.keys.toList().forEach(::unsetRemoved)
        return true
    }

    /**
     * The user deleted [word] (#644 stage 4): every learned form of it ([ForgottenWord]: any case, "ё"
     * as "е", so "ещё" takes "еще" along) goes to the removed list as [RemovedReason.DELETED], and no
     * note of that list names it any more. Returns the forms that were learned.
     */
    @Synchronized fun forget(word: String, now: Long): List<String> {
        val gone = ForgottenWord(word)
        val forms = words.keys.filter(gone::isWord)
        forms.forEach { remove(it, RemovedReason.DELETED, now) }
        clearNotes(gone)
        return forms
    }

    /**
     * The notes of the Removed list that name [word], by the removed word: what [forget] is about to clear,
     * for [putBackNotes] when the deletion comes to nothing (#750).
     */
    @Synchronized fun notesNaming(word: String): Map<String, String> {
        val gone = ForgottenWord(word)
        return removed.values.mapNotNull { r -> r.note?.takeIf(gone::isWord)?.let { r.word to it } }.toMap()
    }

    /** When the user last asked for each learned form of [word]: what [forget] is about to drop, for [restore] when the deletion comes to nothing. */
    @Synchronized fun askedFor(word: String): Map<String, Long> {
        val gone = ForgottenWord(word)
        return words.values.filter { gone.isWord(it.word) }.associate { it.word to it.asked }
    }

    /** Puts [notes] ([notesNaming]) back on the words still on the Removed list; one with another note by now keeps that. */
    @Synchronized fun putBackNotes(notes: Map<String, String>) {
        for ((w, note) in notes) removed[w]?.let { if (it.note == null) setRemoved(w, it.copy(note = note)) }
    }

    /** Takes the note off every removed word whose note is [gone] (the new spelling of an edit). */
    private fun clearNotes(gone: ForgottenWord) {
        for ((w, r) in removed.entries.toList()) {
            if (r.note != null && gone.isWord(r.note)) setRemoved(w, r.copy(note = null)) // keeps its place
        }
    }

    /**
     * Renames [old] to [new]: the word keeps its source, count, dates and kept mark. When [new] is
     * already learned the two are merged ([oneOf]). The old spelling goes to the removed list,
     * so the keyboard does not learn it back. Returns false when nothing changed.
     */
    @Synchronized fun rename(old: String, new: String, now: Long): Boolean {
        val from = wordKey(normalize(old))
        val to = wordKey(normalize(new))
        val e = words[from] ?: return false
        if (!isValid(to)) return false
        if (to == from) {
            // Only the mark of a Hebrew geresh changed ("צ'יפס" to "צ׳יפס"): the same word, written the other way (#761).
            val written = normalize(new)
            if (written == from || !isValid(written) || Lexicon.folded(from) != Lexicon.folded(written)) return false
            words.remove(from)
            noteWord(from, moved = false)
            setWord(written, e.copy(word = written, asked = max(e.asked, now)))
            return true
        }
        val merged = joined(e, to, now)
        remove(from, RemovedReason.EDITED, now, note = to)
        unsetRemoved(removedKey(to))
        setWord(to, merged)
        return true
    }

    /**
     * Takes in [e] of another language's list, edited to [word] at [now] (#1086): with its uses and marks, as [rename] keeps them.
     * Returns false when [word] is no word.
     */
    @Synchronized fun takeIn(e: LearnedWord, word: String, now: Long): Boolean {
        val to = wordKey(normalize(word))
        if (!isValid(to)) return false
        val merged = joined(e, to, now)
        unsetRemoved(removedKey(to))
        setWord(to, merged)
        return true
    }

    /** [e] as the word [to], which the user asked for at [now], together with what the list has of [to] already. */
    private fun joined(e: LearnedWord, to: String, now: Long): LearnedWord =
        (words[to]?.let { oneOf(it, e) } ?: e.copy(word = to)).let { it.copy(asked = max(it.asked, now)) }

    /** Marks the word checked (or not) at [now]: one checked is one the user wants. Returns false when it is not a learned word or already so. */
    @Synchronized fun setKept(word: String, kept: Boolean, now: Long = 0L): Boolean {
        val w = wordKey(normalize(word))
        val e = words[w] ?: return false
        if (e.kept == kept) return false
        setWord(w, e.copy(kept = kept, asked = if (kept) max(e.asked, now) else e.asked))
        return true
    }

    // ---------------------------------------------------------------- what changed (#727)

    /** The learned words changed or removed since the last [takeChanges]; [movedWords] went to the end of the order. */
    private val changedWords = HashSet<String>()
    private val movedWords = HashSet<String>()

    /** The same for the Removed list. */
    private val changedRemoved = HashSet<String>()
    private val movedRemoved = HashSet<String>()

    /**
     * The notes outgrew the lists (words dropped off the Removed list stay noted while nothing takes the
     * notes: a build that still saves to the text file): they were dropped, and the next flush writes
     * both lists whole ([Changes.whole]). Nothing more is noted until then.
     */
    private var changedWhole = false

    /** Puts [e] as the learned word [w], noted changed; a word not there yet goes to the end of the order. */
    private fun setWord(w: String, e: LearnedWord) {
        val moved = w !in words
        words[w] = e
        noteWord(w, moved)
    }

    private fun setRemoved(w: String, r: RemovedWord) {
        val moved = w !in removed
        removed[w] = r
        noteRemoved(w, moved)
    }

    private fun unsetRemoved(w: String): RemovedWord? = removed.remove(w)?.also { noteRemoved(w, moved = false) }

    private fun noteWord(w: String, moved: Boolean) {
        if (changedWhole) return
        if (moved) movedWords += w
        changedWords += w
        boundNotes()
    }

    private fun noteRemoved(w: String, moved: Boolean) {
        if (changedWhole) return
        if (moved) movedRemoved += w
        changedRemoved += w
        boundNotes()
    }

    /** Once the notes outnumber the lists by more than [MAX_REMOVED], the lists are noted changed whole. */
    private fun boundNotes() {
        if (changedWords.size + changedRemoved.size > words.size + removed.size + MAX_REMOVED) markWhole()
    }

    private fun markWhole() {
        changedWhole = true
        changedWords.clear()
        movedWords.clear()
        changedRemoved.clear()
        movedRemoved.clear()
    }

    /**
     * What changed between two flushes: the learned [words] and the [removed] ones by word, changed or
     * gone; the [movedWords] and [movedRemoved] among them went to the end of their list's order. [whole]:
     * both lists changed as a whole, written whole (the sets are then empty).
     */
    class Changes(
        val words: Set<String>,
        val movedWords: Set<String>,
        val removed: Set<String>,
        val movedRemoved: Set<String>,
        val whole: Boolean = false,
    ) {
        val isEmpty: Boolean get() = !whole && words.isEmpty() && removed.isEmpty()
    }

    /** A word of [Changes] still there: [moved] when it went to the end of its list's order. */
    class Row<T>(val value: T, val moved: Boolean)

    /**
     * What [Changes] hold, as the lists are at the moment of the call: the [words] and [removed] ones
     * still there, in their lists' order, and those [goneWords] and [goneRemoved].
     */
    class Rows(
        val words: List<Row<LearnedWord>>,
        val goneWords: List<String>,
        val removed: List<Row<RemovedWord>>,
        val goneRemoved: List<String>,
    )

    /** Whether anything changed since the last [takeChanges]. */
    @get:Synchronized val hasChanges: Boolean get() = changedWhole || changedWords.isNotEmpty() || changedRemoved.isNotEmpty()

    /** What changed since the last call, which starts noting anew. */
    @Synchronized fun takeChanges(): Changes =
        Changes(changedWords.toHashSet(), movedWords.toHashSet(), changedRemoved.toHashSet(), movedRemoved.toHashSet(), changedWhole).also {
            changedWhole = false
            changedWords.clear()
            movedWords.clear()
            changedRemoved.clear()
            movedRemoved.clear()
        }

    /** [changes] were not written: they are noted again, for the next flush. */
    @Synchronized fun giveBack(changes: Changes) {
        if (changes.whole) {
            markWhole()
            return
        }
        if (changedWhole) return
        changedWords += changes.words
        movedWords += changes.movedWords
        changedRemoved += changes.removed
        movedRemoved += changes.movedRemoved
        boundNotes()
    }

    /** The rows of [changes] as the lists hold them now, not when they were taken: a word removed since is gone. */
    @Synchronized fun rowsOf(changes: Changes): Rows {
        val learned = if (changes.words.isEmpty()) emptyList() else words.values.filter { it.word in changes.words }
        val gone = changes.words.filter { it !in words }
        val stillRemoved = if (changes.removed.isEmpty()) emptyList() else removed.values.filter { it.word in changes.removed }
        val goneRemoved = changes.removed.filter { it !in removed }
        return Rows(
            learned.map { Row(it, it.word in changes.movedWords) }, gone,
            stillRemoved.map { Row(it, it.word in changes.movedRemoved) }, goneRemoved,
        )
    }

    /** The learned words containing [query] (any case), in [sort] order. */
    @Synchronized fun list(query: String = "", sort: WordSort = WordSort.NEWEST): List<LearnedWord> {
        val indexed = words.values.withIndex().filter { matches(it.value.word, query) }
        // Ties (words learned before dates were kept) fall back to the order they were learned in.
        val newest = compareByDescending<IndexedValue<LearnedWord>> { it.value.added }.thenByDescending { it.index }
        val order = when (sort) {
            WordSort.NEWEST -> newest
            WordSort.MOST_USED -> compareByDescending<IndexedValue<LearnedWord>> { it.value.count }.then(newest)
        }
        return indexed.sortedWith(order).map { it.value }
    }

    /** The removed words containing [query], the newest removal first. */
    @Synchronized fun removedList(query: String = ""): List<RemovedWord> {
        return removed.values.filter { matches(it.word, query) }.reversed()
    }

    @Synchronized fun save(out: Appendable) {
        out.append(HEADER).append('\n')
        words.values.forEach { e ->
            out.appendEntry("w", e)
            if (e.asked > 0L) out.append('\t').append(e.asked.toString())
            out.append('\n')
        }
        removed.values.forEach { r ->
            out.appendEntry("r", r.entry).append('\t').append(r.removedAt.toString()).append('\t')
                .append(r.reason.code).append('\t').append(r.note.orEmpty()).append('\n')
        }
    }

    fun toText(): String = StringBuilder().also(::save).toString()

    /** The learned words in the order [save] writes them: the order they were learned in (#719). */
    @Synchronized fun entries(): List<LearnedWord> = words.values.toList()

    /** The removed words in the order [save] writes them, the oldest removal first (#719). */
    @Synchronized fun removedEntries(): List<RemovedWord> = removed.values.toList()

    /** Both lists taken at one moment ([entries], [removedEntries]). */
    class Snapshot(val learned: List<LearnedWord>, val removed: List<RemovedWord>)

    /**
     * The learned and the removed words together, under one lock: a word restored or removed while a
     * store writes them is in exactly one of the two, never in neither or both.
     */
    @Synchronized fun snapshot(): Snapshot = Snapshot(words.values.toList(), removed.values.toList())

    private fun Appendable.appendEntry(kind: String, e: LearnedWord): Appendable =
        append(kind).append('\t').append(e.word).append('\t').append(e.source.code).append('\t')
            .append(e.count.toString()).append('\t').append(e.added.toString()).append('\t')
            .append(e.lastUsed.toString()).append('\t').append(if (e.kept) "1" else "0")

    companion object {
        const val HEADER = "learned-words v1"
        private const val HEADER_PREFIX = "learned-words "
        /** The oldest removals are forgotten beyond this. */
        const val MAX_REMOVED = 500
        /** Longer "words" are not words. */
        const val MAX_WORD_LENGTH = 64
        /** A word learned only by use, or before the source was saved: the user has not insisted on it ([insist]). */
        internal val UNCLAIMED = setOf(WordSource.TYPED, WordSource.UNKNOWN)
        /** The sources of a word the user insisted on by hand ([LearnedWord.asked]). */
        internal val INSISTED = setOf(WordSource.EDITED, WordSource.UNDO, WordSource.PICKED, WordSource.HAND)

        /**
         * Two rows of one word as one, under the spelling of [a]: the one rule wherever rows meet (the store's and a
         * text file's, the two spellings of a geresh, a word edited into another, #750). The counts are added, the first
         * and the last use kept. A source the user insisted on ([INSISTED]) wins over one learned by use, whatever
         * the last use; else it is the newer row's. Checked on either side stays checked, and the later time the
         * user asked for the word stays.
         */
        internal fun oneOf(a: LearnedWord, b: LearnedWord): LearnedWord {
            val source = when {
                a.source in INSISTED && b.source in UNCLAIMED -> a.source
                b.source in INSISTED && a.source in UNCLAIMED -> b.source
                else -> (if (b.lastUsed >= a.lastUsed) b else a).source
            }
            return LearnedWord(
                a.word, source, a.count + b.count, listOf(a.added, b.added).filter { it > 0 }.minOrNull() ?: 0L,
                max(a.lastUsed, b.lastUsed), a.kept || b.kept, asked = max(a.asked, b.asked),
            )
        }

        fun normalize(word: String): String = word.trim().lowercase()

        /**
         * Whether [word] (lower case) contains what the user typed into the search, [query]: any case, "ё" as "е"
         * ("елка" finds "ёлка"). The one rule of the words, the removed words and the names of the page (#811).
         */
        fun matches(word: String, query: String): Boolean {
            val q = normalize(query)
            return q.isEmpty() || foldYo(q) in foldYo(word)
        }

        private fun foldYo(s: String): String = s.replace('ё', 'е')

        /** One word: not blank, not too long, no tabs, line breaks or other control characters. */
        fun isValid(normalized: String): Boolean =
            normalized.isNotEmpty() && !ArabicLetters.isOnlyMarks(normalized) && normalized.length <= MAX_WORD_LENGTH &&
                normalized.none { it.isISOControl() || it.isWhitespace() }

        /**
         * Reads what [save] wrote, or the old file (one word per line), whose words get the source
         * [WordSource.UNKNOWN] and the use count [countOf] knows (the personal model's), at least 1.
         * Broken lines are skipped; an empty or unreadable text gives an empty list.
         */
        fun parse(text: String, countOf: (String) -> Double? = { null }): LearnedWords {
            val store = LearnedWords()
            val lines = text.lineSequence().map { it.removeSuffix("\r") }.iterator()
            if (!lines.hasNext()) return store
            val first = lines.next()
            if (first.startsWith(HEADER_PREFIX)) {
                lines.forEach { store.readLine(it) }
            } else {
                store.migrated = true
                (sequenceOf(first) + lines.asSequence()).forEach { line ->
                    val w = normalize(line)
                    if (!isValid(w) || store.wordKey(w) in store.words) return@forEach
                    val count = countOf(w)?.takeIf { it.isFinite() }?.roundToInt() ?: 1
                    store.words[w] = LearnedWord(w, WordSource.UNKNOWN, max(1, count), 0L, 0L)
                }
            }
            return store
        }

        /**
         * The learned words of [words] and the removed ones of [removed], in that order, with the checks
         * [parse] makes of each line: the personal store (#719) keeps them as rows.
         */
        fun of(words: List<LearnedWord>, removed: List<RemovedWord>): LearnedWords {
            val store = LearnedWords()
            words.forEach { store.putWord(it) }
            removed.forEach { store.putRemoved(it.entry, it.removedAt, it.reason, it.note) }
            return store
        }

        private fun LearnedWords.readLine(line: String) {
            val f = line.split('\t')
            when (f.firstOrNull()) {
                "w" -> putWord((entryOf(f) ?: return).copy(asked = f.getOrNull(7)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L))
                "r" -> {
                    val e = entryOf(f) ?: return
                    if (f.size < 9) return
                    val at = f[7].toLongOrNull() ?: return
                    putRemoved(e, at, RemovedReason.byCode(f[8]), f.getOrNull(9))
                }
            }
        }

        /** A learned word read back ([parse], [of]); its word is already normalized and valid. */
        private fun LearnedWords.putWord(e: LearnedWord) {
            if (!isValid(e.word) || e.word != normalize(e.word)) return
            dropRemovedRows(e.word)
            // A store written before keeps a word in both spellings of its mark: one entry of both ([oneOf]), under
            // the spelling that came first (#761). The row of the spelling not kept is noted gone and the kept one
            // changed, so one save writes both: left in the store, the other row would be read back as the word at
            // the next start, even after the user removed the word, and its uses would be added twice.
            val key = wordKey(e.word)
            val own = e.copy(count = max(1, e.count))
            val there = words[key]
            if (there == null || key == e.word) {
                words[key] = own
            } else {
                words[key] = oneOf(there, own)
                noteWord(e.word, moved = false)
                noteWord(key, moved = false)
            }
        }

        /** The Removed rows of [w] in either spelling go, and are noted gone for the next save. */
        private fun LearnedWords.dropRemovedRows(w: String) {
            for (s in Lexicon.variants(w)) if (removed.remove(s) != null) noteRemoved(s, moved = false)
        }

        /** A removed word read back ([parse], [of]); the oldest removals go beyond [MAX_REMOVED]. */
        private fun LearnedWords.putRemoved(e: LearnedWord, at: Long, reason: RemovedReason, note: String?) {
            if (!isValid(e.word) || e.word != normalize(e.word)) return
            if (wordKey(e.word) in words) return noteRemoved(e.word, moved = false) // a learned word: its removed row goes
            val key = removedKey(e.word)
            if (key != e.word) {
                // The later row replaces the kept one: the kept row is written again, the later one deleted.
                noteRemoved(e.word, moved = false)
                noteRemoved(key, moved = false)
            }
            removed[key] = RemovedWord(e.copy(word = key, count = max(1, e.count), asked = 0L), at, reason, note?.let(::normalize)?.takeIf(::isValid))
            while (removed.size > MAX_REMOVED) removed.remove(removed.keys.first())
        }

        private fun entryOf(f: List<String>): LearnedWord? {
            if (f.size < 7) return null
            val w = normalize(f[1])
            if (!isValid(w)) return null
            val count = f[3].toIntOrNull() ?: return null
            val added = f[4].toLongOrNull() ?: return null
            val lastUsed = f[5].toLongOrNull() ?: return null
            return LearnedWord(w, WordSource.byCode(f[2]), max(1, count), added, lastUsed, kept = f[6] == "1")
        }
    }
}
