package com.github.dm17ryk.smartaikeyboard.store

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.RemovedWord
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import kotlin.math.max

/**
 * How a text file written after its language moved into the store (by a build without the store, the
 * user went back to: #736) is merged into what the store holds. That build found no text file and
 * started from empty, so the file holds only what was learned and deleted there, after the store's
 * data. A file the store holds newer rows than (its first move failed and the run learned into the
 * store, or the language was learned or imported there first) is merged the same way: the two hold
 * different uses, so the counts add. A deletion wins over learning, from either side:
 * - a word on the store's Removed list stays removed: the file's learning of it is dropped, but for a
 *   word the user added by hand there ([WordSource.HAND]), which comes back off the list;
 * - a word on the file's Removed list is deleted from the store as the user deletes one
 *   ([MergedWords.deleted]: every form of it, [ForgottenWord]), but for a word the user added by hand
 *   in the store after that deletion, or edited another word into, which stays (#750).
 * Otherwise the learned words are merged word by word and the model's counts added.
 */
internal object TextMerge {
    /** The merged [words], and the words the file's Removed list deletes from the store. */
    class MergedWords(val words: LearnedWords, val deleted: List<String>)

    /**
     * [stored] (the store's words) and [later] (the file's) as one list:
     * - the store's learned words but the forms of a word the file deleted, which go to the Removed
     *   list as deleted then;
     * - then the file's learned words but those on the store's Removed list (bar [WordSource.HAND]),
     *   as the keyboard itself never learns a removed word back. A word learned on both sides is one
     *   ([both]), with both counts added (the file counted only the uses since);
     * - the Removed lists joined, the later removal of a word winning, the oldest first; a note that
     *   names a deleted word is taken off, as [LearnedWords.forget] does.
     */
    fun words(stored: LearnedWords, later: LearnedWords): MergedWords {
        val storedRemoved = stored.removedEntries().associateBy { it.word }
        val laterRemoved = later.removedEntries()
        val deletionOf = laterRemoved.associateBy { BlockedWords.key(it.word) }.toMutableMap()
        // Added by hand after the file deleted it, or edited into (the old spelling's note has the time): the file
        // never heard of that, and its deletion is over (#750).
        val byHand = stored.entries().filter { it.source == WordSource.HAND }.map { it.word to it.added } +
            storedRemoved.values.mapNotNull { r -> r.note?.takeIf { it in stored }?.let { it to r.removedAt } }
        for ((word, at) in byHand) {
            val key = BlockedWords.key(word)
            if (deletionOf[key].let { it != null && at > it.removedAt }) deletionOf -= key
        }
        val deleted = laterRemoved.map { it.word }.filter { BlockedWords.key(it) in deletionOf }
        val gone = BlockedWords.of(deleted)

        val learned = LinkedHashMap<String, LearnedWord>()
        // The store's forms of a word deleted there go to the Removed list, as [LearnedWords.forget] puts them.
        val formsGone = ArrayList<RemovedWord>()
        for (e in stored.entries()) {
            val deletion = deletionOf[BlockedWords.key(e.word)]
            if (deletion == null) learned[e.word] = e else formsGone += RemovedWord(e, deletion.removedAt, RemovedReason.DELETED)
        }
        for (e in later.entries()) {
            if (e.word in storedRemoved && e.source != WordSource.HAND) continue
            learned[e.word] = learned[e.word]?.let { both(it, e) } ?: e
        }

        val removed = LinkedHashMap<String, RemovedWord>()
        // Stable: on the same time, the file's own removal comes last and wins.
        for (r in (storedRemoved.values + formsGone + laterRemoved).sortedBy { it.removedAt }) {
            removed.remove(r.word)
            removed[r.word] = if (r.note != null && r.note in gone) r.copy(note = null) else r
        }
        // A word learned again by hand is taken off the Removed list by [LearnedWords.of].
        return MergedWords(LearnedWords.of(learned.values.toList(), removed.values.toList()), deleted)
    }

    /**
     * One word learned on both sides: the counts added, the first and last use. A source the user insisted on
     * ([INSISTED]) wins over one learned by use, whatever the last use (#750); else it is the newer row's. A word
     * the user checked on either side stays checked, as when two are joined by an edit ([LearnedWords.rename]).
     */
    private fun both(stored: LearnedWord, later: LearnedWord): LearnedWord {
        val source = when {
            stored.source in INSISTED && later.source in BY_USE -> stored.source
            later.source in INSISTED && stored.source in BY_USE -> later.source
            else -> (if (later.lastUsed >= stored.lastUsed) later else stored).source
        }
        val added = listOf(stored.added, later.added).filter { it > 0 }.minOrNull() ?: 0L
        return LearnedWord(
            stored.word, source, stored.count + later.count, added, max(stored.lastUsed, later.lastUsed), stored.kept || later.kept,
        )
    }

    /** The sources of a word the user insisted on, and of one learned only by use. */
    private val INSISTED = setOf(WordSource.EDITED, WordSource.UNDO, WordSource.PICKED, WordSource.HAND)
    private val BY_USE = setOf(WordSource.TYPED, WordSource.UNKNOWN)

    /**
     * [stored] and [later] as one model of [lang]: every count added (the touches' count and sums too),
     * the file's boldness (the newer). The file's learning of a word on the store's Removed list
     * ([removed]) is first forgotten from it as [PersonalModel.forgetWord] forgets a deleted word,
     * with the letter confusions its fixes added. The caps apply at the next learning (#733). The model
     * is merged before the words, so a word the file added by hand again comes back without the
     * file's counts of it.
     */
    fun model(lang: String, stored: PersonalModel, later: PersonalModel, removed: Collection<String>): PersonalModel {
        for (word in heldWords(later, removed)) later.forgetWord(word)
        val sums = LinkedHashMap<Pair<Char, String>, DoubleArray>()
        for (e in stored.entries()) sums[e.tag to e.key] = e.values.copyOf()
        for (e in later.entries()) {
            val have = sums[e.tag to e.key]
            sums[e.tag to e.key] = when {
                have == null || e.tag == PersonalModel.BOLDNESS || have.size != e.values.size -> e.values.copyOf()
                else -> DoubleArray(have.size) { have[it] + e.values[it] }
            }
        }
        return PersonalModel.fromEntries(lang, sums.entries.asSequence().map { (k, v) -> PersonalModel.Entry(k.first, k.second, v) })
    }

    /**
     * The words of [removed] that [model] holds anywhere: each key is folded once, so a full model
     * against a full Removed list is one pass, not one per word.
     */
    private fun heldWords(model: PersonalModel, removed: Collection<String>): Set<String> {
        val list = BlockedWords.of(removed)
        if (list.isEmpty) return emptySet()
        val held = LinkedHashSet<String>()
        fun note(text: String, inPhrase: Boolean) {
            for (w in removed) {
                val f = ForgottenWord(w)
                if (if (inPhrase) f.inPhrase(text) else f.inKey(text)) held += w
            }
        }
        for (e in model.entries()) {
            when (e.tag) {
                PersonalModel.WORD, PersonalModel.KEPT, PersonalModel.PAIR, PersonalModel.FIX ->
                    if (e.key.split('\t').any { it in list }) note(e.key, inPhrase = false)
                PersonalModel.PHRASE -> if (list.hits(e.key)) note(e.key, inPhrase = true)
            }
        }
        return held
    }
}
