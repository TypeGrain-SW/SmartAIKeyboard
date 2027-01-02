package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnRule
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWord
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts

/** A word the keyboard put into the editor. */
data class CommittedWord(
    /** What the user typed (several tokens joined by spaces for a merge). */
    val typed: String,
    /** What went into the editor. */
    val committed: String,
    /** The keyboard replaced [typed] on its own. */
    val corrected: Boolean,
    /** Where each letter of [typed] was touched, when known. */
    val touches: List<Touch?>?,
    /** The user chose [committed] from the suggestions. */
    val picked: Boolean = false,
    /** How many earlier words this one replaces (a merge of words split by accidental spaces). */
    val replaces: Int = 0,
    /** [typed] joined the user's words when an undo restored it: forgotten again if the user replaces it. */
    val undoLearned: Boolean = false,
    /** This pick of the typed word added it to the user's words: that counted as its first use. */
    val pickLearned: Boolean = false,
    /**
     * The word's number (`n`) in the event that put it in, carried by the learner's events about it,
     * so a log without words still tells which word they name (#336); 0 when none.
     */
    val id: Int = 0,
    /** Dictionary corrections considered but withheld on Space. Empty for unchecked words and picks. */
    val heldBack: Set<String> = emptySet(),
    /**
     * The word was typed as a part of an e-mail address ("anna" before the `@`, "site" after it). The learner's
     * events about it come when the field ends, long after the log's own state left the address, so the mark goes
     * with the entry and every event made of it carries the log's address flag (#662). Only the log reads it.
     */
    val address: Boolean = false,
    /**
     * The user undid a capital the keyboard put on [typed] and kept it in lower case: this entry stands for
     * the word as put back, so it is not counted as written in lower case by itself (#679).
     */
    val capitalUndone: Boolean = false,
    /** A word picked from the strip was the one Space would have committed, the keyboard's own choice (#679). */
    val autoPick: Boolean = false,
    /** The word started a sentence (or the field): a capital put on it is the sentence's, never a name's (#679). */
    val startOfSentence: Boolean = false,
    /**
     * The word was left where it was typed, never checked: a late report of the keyboard's own let it pass,
     * and the check after it found it no longer where the keyboard had put it (`word_moved` "check", #763).
     * What happened is not known: it may be a typo, or only the start of a word the user went on typing, so
     * it teaches nothing: neither a word, nor a typo fixed, nor where the finger lands. Its uses of words
     * already learned still count. A word a reported move ended teaches as any other.
     */
    val dropped: Boolean = false,
    /**
     * The word stayed only because a period followed it, as a short form ("עמ.", "обл.", #795): no use of
     * the word without its period, so it teaches no word ("של עמ " is still "של עם" after three "עמ.").
     * Its uses of words already learned still count. So is a word kept for its geresh ("עמ'") and the letters
     * before the quote inside an abbreviation ("צה" of "צה"ל", #873).
     * And a word of an identifier the corrector would split in two ("user_воттак", #986): alone it still is.
     */
    val shortForm: Boolean = false,
    /** The word was never checked, the dictionary was not there: only that can tell whether it is a [shortForm] (#1003). */
    val unread: Unread? = null,
    /**
     * The word already in the text that [typed] was made from by hand ("cat" -> "car"), its letters picked up
     * again; null for a word typed from its first letter. Made from a dictated word, it teaches nothing (#947).
     */
    val pickedUp: String? = null,
    /** The language that answered for the word when several share the page (#980): what is told of its corrections goes there; null: the page's. */
    val by: String? = null,
    /** For a pick: the text glued before the word makes it a piece of a user name or an address, which teaches no word (#1229). */
    val inName: Boolean = false,
)

/**
 * What a word finished while the dictionary loaded was ended by ([mark]), and whether its capital is the user's own or
 * it is a part of an identifier: with the dictionary there, that tells whether it teaches no word ([CommittedWord.shortForm]).
 * [context]: the word before it, which a word cut short is read after ([Corrector.isCutShort], #1055).
 */
data class Unread(
    val mark: String, val ownCapital: Boolean = false, val identifier: Boolean = false,
    /** The words before it, the nearest first, and whether the page was switched just for it: they tell its language (#978). */
    val before: List<String> = emptyList(), val chosen: Boolean = false,
    val context: String? = null,
) {
    /** [typed] is a word of another of the [languages], typed on the page of this one ([WordLanguage.meantIn]). */
    fun onWrongPage(languages: WordLanguage, typed: String, touches: List<Touch?>): Boolean =
        !chosen && languages.meantIn(typed, touches, languages.ofAll(before)) != null

    /** [typed] was kept only for the mark after it, as the check on the spot tells it (#795, #873). */
    fun keptForMark(c: Corrector, typed: String): Boolean = when (mark) {
        "." -> c.keepsAtPeriod(typed, ownCapital)
        "\"" -> c.opensAbbreviation(typed)
        "'", "’" -> c.keepsAtGeresh(typed + mark)
        else -> false
    }

    /** [typed] is a word cut short with a period (#1055), read after [said] as [Corrector.correct] reads it. */
    fun cutShort(c: Corrector, typed: String, touches: List<Touch?>?, said: String?): Boolean =
        mark == "." && c.isCutShort(c.correct(typed, context, touches, said = said))

    /** As [keptForMark], or a part of an identifier that the corrector would split (#986). */
    fun teachesNoWord(c: Corrector, typed: String): Boolean =
        keptForMark(c, typed) || identifier && ' ' in c.correct(typed).autoCorrection.orEmpty()
}

/**
 * Learns from what the user finally sends. The keyboard keeps a journal of the words it put into
 * the editor; when the text is final (the message was sent, the field closed) the journal is
 * compared with the text, word by word:
 * - words that stayed count as the user's words and word pairs, and their letters teach where the
 *   user's finger lands on each key;
 * - a word the user changed by hand to a close one is a typo of theirs ("тв" -> "ты"): remembered,
 *   and it also tells whether auto-correction should have acted (bolder) or should not have (gentler);
 *   a word of one letter, a word completed, or a dictionary word swapped for another is no typo (#475);
 * - a word picked from the suggestions for the typed one is a fix the user chose, unless it only
 *   completes it: a completion counts as a use of the word, never as a fix (#488);
 * - an unknown word kept as typed several times joins the user's dictionary; a word the user edited
 *   a typo into, or put back over a correction, joins once an earlier message confirmed it, and
 *   nothing that does not look like a word joins ([LearnRule], #89);
 * - a short clause typed whole ("see you at home") counts as a phrase of the user's, offered in the
 *   strip once typed often ([learnPhrases], #140).
 * Pure Kotlin: the service feeds it the field text; tests feed it strings.
 */
class FinalEditLearner(private val current: () -> Corrector?) {

    /** The corrector [onLoaded] learns with, whatever language the keys are in; null at any other time. */
    private var justLoaded: Corrector? = null

    private fun corrector(): Corrector? = justLoaded ?: current()

    /** False in private fields: nothing is journaled or learned. */
    var enabled: Boolean = true
        set(value) {
            val was = field
            field = value
            if (!value) {
                journal.clear(); held.clear(); hidden = emptyList()
                // Off already and set again, as when the app restarts the field: what was undone here still stands (#1266).
                if (was) forgetRejected()
            }
        }

    /**
     * The language of a word at the cursor when it is another one than that of the keys, null when it is that or not
     * clear, and the corrector of a language that is kept ready (#979). A word is learned, counted and forgotten in its
     * own language; in that of the keys while its own is not ready.
     */
    var languageOf: (word: String) -> String? = { null }
    var correctorOf: (lang: String) -> Corrector? = { null }

    private fun ownModel(word: String, page: PersonalModel): PersonalModel =
        languageOf(word)?.takeIf { it != page.lang }?.let(correctorOf)?.personal ?: page

    /** Receives what was learned (debug mode): an event name and its fields. */
    var trace: (event: String, fields: List<Pair<String, Any?>>) -> Unit = { _, _ -> }

    /** An event about [word], which holds its text: flagged when the word is a part of an address ([CommittedWord.address], #662). */
    private fun withFlag(word: CommittedWord, fields: List<Pair<String, Any?>>) = LogMask.flagged(fields, word.address)

    /** The language of the words committed now, and whether its dictionary is still loading: its words are then kept for it (#1003). */
    var language: () -> String = { "" }
    var loading: (lang: String) -> Boolean = { false }

    /** The languages that are on, seen from the page of the corrector: a word that waited may have been typed on the wrong one (#978). */
    var languagesFrom: (Corrector) -> WordLanguage? = { null }

    /** Called with each model that changed, to save it. */
    var onModelChanged: (PersonalModel) -> Unit = {}

    /**
     * The names the user writes with a capital, of the language [lang] (#679); null for a language that takes
     * no part. Counted when a message ends ([countCapitals]), never while typing.
     */
    var capitals: (lang: String) -> LearnedCapitals? = { null }

    /** A learned capital changed (counted, or undone): the owner saves what changed soon (#679). */
    var onCapitalsChanged: () -> Unit = {}

    /** The field capitalises words for the user (a name or title field): what it holds says nothing about names (#679). */
    var fieldCapitalizes: Boolean = false

    /** Count a capital right after a comma as a use too: off, the evals measure what it would cost (#679). */
    var countAfterComma: Boolean = false

    /** Where the word committed now was typed, for My typing (#1179): asked once, then kept with the word. Null where nothing is counted. */
    var countsIn: () -> TypingCounts.Mark? = { null }

    /**
     * A word typed (its second argument) that was still in the text when the message ended, as the third: for the counts only.
     * The last one: the keyboard changed it by itself. Told once a word, never while typing.
     */
    var onWordStayed: (TypingCounts.Mark, String, String, Boolean) -> Unit = { _, _, _, _ -> }

    /** [e] stayed as [final]: counted, unless it was typed where nothing counts or tells nothing of the fingers. */
    private fun stayed(e: Entry, final: String, putRight: Boolean, shown: String = final) {
        val mark = e.mark ?: return
        // A letter picked with the lens (#401) was not pressed: such a word tells no slip.
        val told = if (e.word.touches.orEmpty().any { it?.picked == true }) e.typedLower else final
        if (e.word.address || e.word.dropped) return
        val word = Stayed(shown) { onWordStayed(mark, e.typedLower, told, putRight) }
        finishing?.add(word) ?: word.tell()
    }

    /** A word that stayed, as it stands in the text ([shown]), and how it is told ([stayed]). */
    private class Stayed(val shown: String, val tell: () -> Unit)

    /** The words that stayed of the message being finished, while it is ([finish]). */
    private var finishing: ArrayList<Stayed>? = null

    /** The words that stayed as the keyboard was hidden, their text still in the field: told once it ends, those still in it (#1179). */
    private var hidden: List<Stayed> = emptyList()

    /** Tells the words [now] of a message that ended as [finalText], and the [hidden] ones still in it beside them; or keeps them while it [stays]. */
    private fun tellStayed(now: List<Stayed>, finalText: String?, stays: Boolean) {
        val left = finalText?.let { tokens(it) }.orEmpty().toMutableList()
        fun inText(w: Stayed) = tokens(w.shown).let { parts -> parts.isNotEmpty() && parts.map(left::remove).all { it } }
        now.forEach(::inText)
        val all = hidden.filter(::inText) + now
        hidden = if (stays) all.takeLast(MAX_JOURNAL) else emptyList()
        if (!stays) all.forEach { it.tell() }
    }

    /**
     * A journaled word with the model of its language. Only the model is kept, not the corrector:
     * a corrector holds a whole dictionary, and a language switch builds a new one.
     * Without a model ([read] null) it waits for the dictionary of [lang] and keeps its place meanwhile (#1003).
     * [read] is the model of the keys, for what tells of the keys and of the corrections made on them ([page]); [own] that
     * of the language of the word that went in ([model]), [ownTyped] of the word as typed, which an undo puts back (#979).
     */
    private inner class Entry(
        val word: CommittedWord,
        private val read: PersonalModel?,
        /** Where it was typed (#1179): an entry made from another one has that one's, never where the keys are by then. */
        var mark: TypingCounts.Mark?,
        /** Made from a dictated word (#947): it only keeps its place for the undos and merges, and teaches nothing. */
        val dictated: Boolean = false,
        val lang: String = read?.lang.orEmpty(),
        val own: PersonalModel? = read?.let { ownModel(word.committed, it) },
        val ownTyped: PersonalModel? = if (word.typed == word.committed) own else read?.let { ownModel(word.typed, it) },
    ) {
        /** The capitals of the language of the word that went in, and of the word as typed (#1100). */
        val casing: Casing get() = Casing.of(own?.lang ?: lang)
        val typedCasing: Casing get() = Casing.of(ownTyped?.lang ?: lang)

        /** The word that went in, and the word as typed, in the small letters of its own language (#1100). */
        val committedLower: String get() = casing.lower(word.committed)
        val typedLower: String get() = typedCasing.lower(word.typed)

        val waits: Boolean get() = read == null

        /** These only of an entry that no longer [waits]. */
        val page: PersonalModel get() = checkNotNull(read) { "the dictionary is still loading" }

        /** The model of the language that corrected the word, or left it alone: it becomes gentler or bolder (#980). */
        val fixer: PersonalModel get() = answered ?: page
        /** Looked up now, as [own] is: that language may be let go before the field ends. */
        private val answered: PersonalModel? = word.by?.takeIf { read != null && it != read.lang }?.let(correctorOf)?.personal
        val model: PersonalModel get() = checkNotNull(own) { "the dictionary is still loading" }
        val typedModel: PersonalModel get() = checkNotNull(ownTyped) { "the dictionary is still loading" }

        /** The model [final], what the text has in the end for this word, counts in: put back by hand, the word is the typed one. */
        fun modelOf(final: String): PersonalModel = if (word.corrected && final == typedLower) typedModel else model

        // The same model follows layout changes within a field (e.g. switching to one-handed mode).
        val largeKeys = read?.largeKeys == true

        // The final spelling is not known yet. Remember which sources need the dictionary
        // to rule out a word choice, without retaining the dictionary across a switch (#500).
        val dictionarySource = ownTyped?.let(::dictionaryOf)?.inDictionary(word.typed)
    }

    private val journal = ArrayList<Entry>()

    /** The words an undo or a pick of this message added to the user's words, which had them not (#1229). */
    private val addedHere = ArrayList<Pair<String, String>>()

    /** The words taken back in this field ([takeBack]), by language and word; in memory only. */
    private val takenHere = HashMap<Pair<String, String>, Corrector.TakenBack>()

    /** Words an undo added that were edited by hand in one place and still stood alone in another (#1274), by language and word. */
    private val editedHere = HashSet<Pair<String, String>>()

    private fun forgetAdded() {
        addedHere.clear()
        takenHere.clear()
        editedHere.clear()
    }

    /** [word] was just added to [c]'s words; it was none of them before. */
    fun wordAdded(c: Corrector, word: String) {
        // By its language, not the corrector: that one may be dropped and built again before the text ends.
        addedHere += (c.personal?.lang ?: return) to c.casing.lower(word)
    }

    /**
     * An undo or a pick learns at once, before what follows the word is typed. A word of [addedHere] that the finished
     * [text] holds only inside user names, addresses and the like ([CodeToken]) is taken back; not found, it stays.
     * Only the added word is: a fix, a rejected correction and a count of the word kept over its correction, saved
     * before the rest of the name was typed, stay. The text of a hidden keyboard is judged like the last one, so that what is
     * saved is right at every moment; when a later text has the word standing alone, [giveBackWords] brings it back.
     * A word of [editedHere] is taken back also when the text has it no more: its last place is gone.
     */
    private fun takeBackPieces(text: String) {
        for ((lang, word) in addedHere) {
            // Not loaded now: the word stays.
            val c = loaded(lang) ?: continue
            if (isPiece(word, text, c.casing) ?: (lang to word in editedHere)) takeBack(c, word)
        }
    }

    /** Takes [word] out of [c]'s words and puts its row aside for [giveBackWords]: the one way a word is taken back here (#1266). */
    private fun takeBack(c: Corrector, word: String) {
        c.takeBackUserWord(word)?.let { takenHere[(c.personal?.lang ?: return) to word] = it }
    }

    /**
     * Gives back, as they were, the words of [takenHere] that [text] has standing alone. Before anything is learned from the
     * text, so that it is learned as if they had never been away (#1266). A word that was dictated gives nothing back.
     */
    private fun giveBackWords(text: String) {
        for ((key, taken) in takenHere.toList()) {
            val (lang, word) = key
            if (!standsAlone(word, text, taken.casing)) continue
            takenHere.remove(key)
            val c = loaded(lang)
            if (c != null) c.giveBackUserWord(taken) else taken.saved?.let { givenBackElsewhere(lang, it) }
        }
    }

    private fun loaded(lang: String): Corrector? = corrector()?.takeIf { it.personal?.lang == lang } ?: correctorOf(lang)

    /** Whether the user typed [word] standing alone somewhere in [text]: it is a word of theirs there. A dictated one says nothing (#947). */
    private fun standsAlone(word: String, text: String, casing: Casing): Boolean =
        !dictated.holds(word) && isPiece(word, text, casing) == false

    /**
     * Whether the typed word of [entry], edited by hand in its place, still stands alone in another one in [text]: it is the
     * user's own all the same (#1274), whatever it was edited into, and [editedHere] keeps it in mind.
     */
    private fun staysElsewhere(entry: Entry, model: PersonalModel, text: String): Boolean =
        standsAlone(entry.typedLower, text, entry.typedCasing).also { if (it) editedHere += model.lang to entry.typedLower }

    /** Whether [text] has [word] only inside names ([CodeToken]); null when it does not have it at all. */
    private fun isPiece(word: String, text: String, casing: Casing): Boolean? {
        // The whole word wherever it stands, also a hyphenated one, whose parts are words of their own.
        val lower = casing.lower(text)
        val found = generateSequence(lower.indexOf(word)) { lower.indexOf(word, it + 1) }.takeWhile { it >= 0 }
            .map { it until it + word.length }
            .filter { at -> listOfNotNull(lower.getOrNull(at.first - 1), lower.getOrNull(at.last + 1)).none(AutocorrectSession::isWordChar) }
            .toList()
        return if (found.isEmpty()) null else found.all { CodeToken.holds(lower, it) }
    }

    /** The dictated words of this message (#947): they are not typed words, nor fixes of any. */
    private val dictated = DictatedWords()

    /**
     * A message that ended before the dictionary of some of its words was loaded: its [entries], its final [text] and
     * whether its field capitalised; [dictatedAt]: the places of its dictated words (#947), told by the [marks] in
     * words known then. In memory only, a few of them, until that dictionary comes (#1003).
     */
    private class Held(
        var entries: List<Entry>, val text: String, val capitalizes: Boolean, val dictatedAt: Set<Int>, val marks: String = WordMarks.all,
    )

    private val held = ArrayList<Held>()

    val pending: Int get() = journal.size

    /**
     * The dictionary of [lang] finished loading: [c], or null when it cannot be loaded. The words that waited for it get
     * their model, in their places in the journal, and those of messages already ended are learned from now, once.
     * Without a dictionary they are forgotten.
     */
    fun onLoaded(lang: String, c: Corrector?) {
        justLoaded = c
        try {
            waitedFor(lang, c)
        } finally {
            justLoaded = null
        }
    }

    private fun waitedFor(lang: String, c: Corrector?) {
        val model = c?.personal
        fun waited(e: Entry) = e.waits && e.lang == lang
        if (c == null || model == null) {
            journal.removeAll(::waited)
            held.forEach { m -> m.entries = m.entries.filterNot(::waited) }
            held.removeAll { m -> m.entries.none { it.waits } }
            return
        }
        // Read, or null: no word of this language ([settled]).
        fun read(e: Entry): Entry? =
            if (waited(e)) settled(e.word, c)?.let { w ->
                Entry(w, model, e.mark, e.dictated, own = lateModel(w.committed, e.word.unread, c, model), ownTyped = lateModel(w.typed, e.word.unread, c, model))
            }?.also { if (!it.dictated) learnPick(it.word, it.model) } else e
        val read = journal.mapNotNull(::read)
        journal.clear()
        journal += read
        held.removeAll { it.marks != WordMarks.all } // its words are split in other places now
        val changed = LinkedHashSet<PersonalModel>()
        val confirmed = confirmedHere.toList() // of the message being typed now
        for (m in held) {
            confirmedHere.clear()
            val before = m.entries.toHashSet()
            if (before.none(::waited)) continue
            m.entries = m.entries.mapNotNull(::read)
            changed += model // a pick alone changes it too
            m.entries.forEach { if (it !in before && !it.dictated) changed += it.model }
            learnFrom(m.entries, m.entries.filterNotTo(HashSet()) { it in before }, m.text, m.capitalizes, m.dictatedAt, changed)
        }
        confirmedHere.clear()
        confirmedHere += confirmed
        held.removeAll { m -> m.entries.none { it.waits } }
        changed.forEach(onModelChanged)
    }

    /**
     * [ownModel] of a word that waited for the dictionary [c] (#1003): the keys may be in another language by now and the
     * cursor elsewhere, so the words noted before it then tell ([Unread.before]).
     */
    private fun lateModel(word: String, unread: Unread?, c: Corrector, page: PersonalModel): PersonalModel {
        val languages = languagesFrom(c) ?: return page
        val before = languages.ofAll(unread?.before.orEmpty()).firstOrNull { it != null }
        return languages.of(word, before)?.takeIf { it != page.lang }?.let(correctorOf)?.personal ?: page
    }

    /** The words still waiting for a dictionary are forgotten: what was learned was removed in the settings. */
    fun forgetWaiting() {
        journal.removeAll { it.waits }
        held.clear()
        forgetAdded()
    }

    /**
     * [w] with what only the dictionary could tell of it ([CommittedWord.unread]); null when it has a mark the language
     * does not write like a letter ("col·legi" in an English text, #994): such a word is not journaled on the spot either.
     */
    private fun settled(w: CommittedWord, c: Corrector): CommittedWord? {
        val unread = w.unread ?: return w
        if (AutocorrectSession.hasUncheckedMark(w.typed, c.letterMarks)) return null
        val languages = languagesFrom(c)
        val wrongPage = languages?.let { unread.onWrongPage(it, w.typed, w.touches.orEmpty()) } == true
        // A word taught in another language is no word cut short in this one (#979, #1055).
        val cutShort = languages?.taughtIn(w.typed) == null &&
            unread.cutShort(c, w.typed, w.touches, languages?.let { WordsBefore.said(unread.before, it) })
        return w.copy(shortForm = w.shortForm || wrongPage || cutShort || unread.teachesNoWord(c, w.typed), unread = null)
    }

    /** At most [MAX_WAITING] words wait for a dictionary, and [MAX_HELD] messages: the oldest go first. */
    private fun limitWaiting() {
        while (held.size > MAX_HELD) held.removeAt(0)
        while (held.isNotEmpty() && held.sumOf { m -> m.entries.count { it.waits } } + journal.count { it.waits } > MAX_WAITING) held.removeAt(0)
        if (journal.count { it.waits } > MAX_WAITING) journal.removeAt(journal.indexOfFirst { it.waits })
    }

    /**
     * [text] was put in by voice typing (#947): nothing is learned from it, whatever stood there before. Noted
     * also while learning is off: it may be switched on again with the text still in the field.
     */
    fun onDictated(text: String) = dictated.add(text)

    /** Every part of [word] was dictated in this message, or made from a dictated word by hand (#947). */
    fun wasDictated(word: String): Boolean = dictated.holds(word)

    /** Whether an undo that puts [restored] back, [after] entries before the journal's end, takes back an entry made from a dictated word. */
    fun undoneWasDictated(restored: String, after: Int): Boolean =
        journal.dropLast(after.coerceAtLeast(0)).takeLast(restored.split(' ').count { it.isNotEmpty() }).any { it.dictated }

    /** An Undo or Redo changed the field (#947): dictated text that had left it may be in it again. */
    fun onHistoryMoved() = dictated.back()

    /**
     * Where the [word] committed now was typed (#1179): in place of [replaced] words (the last one first), where the first of
     * them was. Nowhere when one of them does not count, or when its letters are not the ones typed for them: a key is never
     * blamed for a letter the keyboard put in.
     */
    private fun markOf(word: CommittedWord, replaced: List<Entry>): TypingCounts.Mark? {
        val own = countsIn() ?: return null
        if (replaced.isEmpty()) return own
        val typed = replaced.asReversed().joinToString("") { letters(it.word.typed) }
        val now = letters(word.typed) // all of them made one, or the first of them changed (#495)
        return replaced.last().mark.takeIf { replaced.none { it.mark == null } && (now.startsWith(typed) || now == letters(replaced.last().word.typed)) }
    }

    private fun letters(text: String): String = text.filter(Char::isLetter).lowercase()

    /** [e]'s mark for [token], a word of it an undo put back (#1179): only when it is a word that was typed. */
    private fun markBack(e: Entry, token: String): TypingCounts.Mark? = e.mark.takeIf { letters(token) in e.word.typed.split(' ').map(::letters) }

    fun onCommitted(word: CommittedWord) {
        if (!enabled) return
        val c = corrector()
        if (c == null) {
            val lang = language()
            if (!loading(lang)) return
            val replaced = List(minOf(word.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }
            val said = replaced.any { it.dictated } || word.pickedUp?.let(dictated::holds) == true
            journal += Entry(word, null, markOf(word, replaced), said, lang)
            if (said) dictated.add(word.committed)
            if (journal.size > MAX_JOURNAL) journal.removeAt(0)
            return limitWaiting()
        }
        val model = c.personal ?: return
        val w = settled(word, c) ?: return
        val replaced = List(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }
        val said = replaced.any { it.dictated } || w.pickedUp?.let(dictated::holds) == true
        val entry = Entry(w, model, markOf(w, replaced), said)
        journal += entry
        if (said) dictated.add(w.committed) else learnPick(w, entry.model)
        if (!said && w.picked && replaced.singleOrNull()?.let { pickedOver(it, w) } == true) {
            // Learned by its count of kept fields: forgotten again if the user fixes it after all ([fix]).
            journal[journal.lastIndex] = Entry(w.copy(undoLearned = true), model, entry.mark)
        }
        if (journal.size > MAX_JOURNAL) journal.removeAt(0)
    }

    /**
     * The user picked [w] for a word already in the text, [w.typed][CommittedWord.typed], the cursor put
     * in it (#385). The pick is learned as a pick is, and it takes the place of that word's entry, where
     * it is in the journal: the journal stays in the text's order, so [finish] lines it up with the text
     * and never takes the pick for a fix by hand. The entry (of a hyphenated word, the entries of its
     * parts, [entriesOf]) must be of the same word and sit at the word's place ([fitsAt]) by
     * [textBefore], the text before the word ([fieldStart]: all of it, from the start of the field). A word this message did not type (an older draft, pasted text) has no
     * such entry, and where the place cannot be told every entry stays as it is: the pick is then
     * learned but not journaled. What the pick taught is saved at once ([onModelChanged]): with no
     * entry, no finished message saves it.
     *
     * What is learned is [fix], (what the corrector checks, the picked word in the same form): of a
     * contraction only the part before the apostrophe ([CursorWord.learnedPick]), as the corrector looks
     * fixes up by what it checks; null learns nothing. The journal keeps the whole word, [w].
     *
     * [head]: for a contraction, the pick in the form typing journals it, its part before the apostrophe
     * ("cna" -> "can" for "cna't" -> "can't"; typing journals only that part, never the ending). With no
     * entry of the whole word, the head's entry at the word's place is replaced by [head].
     */
    fun onReplaced(
        w: CommittedWord, textBefore: CharSequence, fieldStart: Boolean, fix: Pair<String, String>?, head: CommittedWord? = null,
    ) {
        if (!enabled) return
        // A dictated word (#947): what the recognizer misheard is no slip of the finger.
        if (dictated.holds(w.typed)) return dictated.replaced(w.typed, w.committed)
        // One of the user's own words picked: they asked for it once more (#750).
        if (!w.inName) (languageOf(w.committed)?.let(correctorOf) ?: corrector())?.askedAgain(w.committed)
        val model = corrector()?.personal ?: return
        if (fix != null && !w.inName && learnChosen(fix.first, fix.second, model)) onModelChanged(model)
        // Not from the field's start, the text's first word may be cut off. In the journal's form, as the
        // journal's words are compared with it ([agreement]).
        val before = journaledTokens(textBefore.toString()).let { if (fieldStart) it else it.drop(1) }
        for (pick in listOfNotNull(w, head)) {
            val word = tokens(pick.typed)
            for (at in journal.indices) {
                val count = entriesOf(word, at) ?: continue
                if (!fitsAt(at, before, fieldStart)) continue
                // The word as typed picked back over its correction: rejected, as an undo rejects it (#918).
                val fixed = journal[at].takeIf { count == 1 && it.word.corrected && pick.committed.equals(it.word.typed, ignoreCase = true) }
                val added = fixed != null &&
                    rejected(fixed, kept = true, learnedNow = pick.pickLearned, WordSource.PICKED, listOf("restored" to fixed.word.typed, "learned" to null), pick.inName)
                // Learned by its count of kept fields: the entry names it, so [fix] forgets it if the user fixes it after all.
                replaceEntries(at, count, if (added) pick.copy(typed = pick.committed, undoLearned = true) else pick, model)
                return
            }
        }
    }

    /**
     * How many entries from [at] on make up [word], the tokens of a word in the text: one for a word
     * typing journals whole, several for a hyphenated one, whose parts typing journals one by one
     * ("кто-тл" is "кто" and "тл"). Null when the entries there are not the word.
     */
    private fun entriesOf(word: List<String>, at: Int): Int? {
        var n = 0
        for (j in at..journal.lastIndex) {
            val parts = tokens(journal[j].word.committed)
            if (parts.isEmpty() || n + parts.size > word.size || parts != word.subList(n, n + parts.size)) return null
            n += parts.size
            if (n == word.size) return j - at + 1
        }
        return null
    }

    /**
     * The [count] entries from [at] are the word [pick] was picked for: each part of a hyphenated word
     * becomes the pick's part at its place, so the parts line up with the text as picked ones, never as
     * fixes by hand; where the parts do not pair up one by one, the pick takes all their places.
     */
    private fun replaceEntries(at: Int, count: Int, pick: CommittedWord, model: PersonalModel) {
        val typed = WORD.findAll(pick.typed).map { it.value }.toList()
        val picked = WORD.findAll(pick.committed).map { it.value }.toList()
        if (count > 1 && typed.size == count && picked.size == count) {
            // The cursor is in a word typed before: the pick is of the language that word was of.
            for (i in 0 until count) journal[at + i] = journal[at + i].let { Entry(pick.copy(typed = typed[i], committed = picked[i]), model, it.mark.takeIf { _ -> letters(typed[i]) == letters(it.word.typed) }, own = it.own ?: model, ownTyped = it.ownTyped ?: model) }
            return
        }
        repeat(count - 1) { journal.removeAt(at + 1) }
        journal[at] = journal[at].let { Entry(pick, model, it.mark.takeIf { _ -> letters(pick.typed) == letters(it.word.typed) }, own = it.own ?: model, ownTyped = it.ownTyped ?: model) }
    }

    /**
     * The entry [at] is at the place of the word the cursor is in, by [before], the text's words before
     * the word: the journal's words before the entry agree with them ([agreement]) better than at any
     * other place in the journal, so a word typed earlier, with more typed words between it and the
     * cursor, fits better at a later place, and so does a word pasted after the typed ones. With no
     * typed word before it (the journal's first entry, after a draft or at the field's start), neither
     * it nor the entry after it may be among the words before: those are typed words the cursor is past.
     */
    private fun fitsAt(at: Int, before: List<String>, fieldStart: Boolean): Boolean {
        val fit = agreement(at, before, fieldStart)
        if (fit < 0 || (0..journal.size).any { it != at && agreement(it, before, fieldStart) >= fit }) return false
        if (fit > 0) return true
        val words = before.toHashSet()
        return (at..minOf(at + 1, journal.lastIndex)).none { j -> journaledTokens(journal[j].word.committed).any { it in words } }
    }

    /**
     * How well the journal's words before its entry [at] fit [before], the text's words before the
     * word in the journal's form ([journaledTokens]): -1 when they differ (or the text starts,
     * [fieldStart], where the journal has more words), otherwise how many of the last ones agree.
     */
    private fun agreement(at: Int, before: List<String>, fieldStart: Boolean): Int {
        var n = 0
        for (j in at - 1 downTo 0) {
            for (token in journaledTokens(journal[j].word.committed).asReversed()) {
                if (n == before.size) return if (fieldStart) -1 else n
                if (before[before.lastIndex - n] != token) return -1
                n++
            }
        }
        return n
    }

    /** A word picked from the suggestions over another one: a fix the user chose. True when it was learned. */
    private fun learnPick(w: CommittedWord, model: PersonalModel): Boolean =
        w.picked && !w.inName && learnChosen(w.typed, w.committed, model)

    /**
     * [picked] chosen from the suggestions for [typed]: a fix the user chose. True when it was learned.
     * A word that completes [typed] ([pickSkipped], #488) is no fix: it counts only as a use of the word,
     * as every word kept does when the text is final ([keep]).
     */
    private fun learnChosen(typed: String, picked: String, model: PersonalModel): Boolean {
        val casing = Casing.of(model.lang)
        val source = casing.lower(typed)
        val target = casing.lower(picked)
        val c = dictionaryOf(model)
        val skipped = skipFix(model, source, target, c?.inDictionary(source), c)
        if (skipped != null) {
            if (skipped != "not_pair") trace("learn_pick_skipped", listOf("skipped" to skipped))
            return false
        }
        model.learnFix(source, target)
        return true
    }

    /**
     * The user undid an auto-correction, picked the restored word up and tapped [picked] in the strip
     * in its place ([CommittedWord.replaces], #410). Unless [picked] is the correction itself, the
     * correction was rejected, as an undo kept rejects it ([onUndone]): when [picked] is the word as
     * typed, and when it is a third word (whose fix [onCommitted] learns). Returns whether this added
     * the typed word to the user's words ([rejected]).
     */
    private fun pickedOver(undone: Entry, picked: CommittedWord): Boolean {
        val u = undone.word
        if (!u.corrected || picked.committed.lowercase() == u.committed.lowercase()) return false
        val typed = u.typed.lowercase()
        // Only the word as typed counts as the user's word; a third word means the typed one was a typo too.
        val kept = picked.committed.lowercase() == typed
        // The same event as an undo kept: the learner dropped the word the undo took back.
        return rejected(undone, kept, picked.pickLearned, WordSource.PICKED, listOf("restored" to u.typed, "learned" to picked.committed.takeIf { picked.pickLearned }), picked.inName)
    }

    /**
     * The last auto-correction was undone, and the user kept what it restored: the editor has what
     * was typed. [learned] is the word the undo added to the user's words, if it added one. [after]: the
     * journal's last entries that came after the undone correction's and stay as they are, after the words
     * put back (a stray letter after its period, #774). [inName]: the first word put back is a piece of a user name by
     * the text before it; [pieces]: where such pieces stand in [restored], by the whole text (#1266).
     */
    fun onUndone(restored: String, learned: String? = null, after: Int = 0, inName: Boolean = false, pieces: List<IntRange> = emptyList()) {
        if (!enabled) return
        val later = List(after.coerceIn(0, journal.size)) { journal.removeAt(journal.lastIndex) }.asReversed()
        undoneLast(restored, learned, inName, pieces)
        journal += later
    }

    /** [onUndone] with the undone correction's entry the journal's last. */
    private fun undoneLast(restored: String, learned: String?, inName: Boolean, pieces: List<IntRange>) {
        val words = putBack(restored)
        val undone = takeUndone(words.size) ?: return
        if (undone.size > 1) return undoneEach(undone, words, learned, piecesOf(restored, inName, pieces))
        val last = undone.single()
        // Several words put back that are not the journal's last ones: which was corrected is not known here, and the
        // final text tells it. Nor is a word still waiting for its dictionary a correction.
        if (last.waits || words.size > 1 && words.size != typedWords(last.word)) {
            journal += last
            if (journal.takeLast(words.size).any { it.dictated }) words.forEach(dictated::add)
            return
        }
        if (last.dictated) return putBackDictated(last, words)
        // A word put back in other letters than the ones checked (two alphabets, #245) is not counted as kept.
        val kept = restored.lowercase() == last.word.typed.lowercase()
        val addedNow = rejected(last, kept, learned != null, WordSource.UNDO, listOf("restored" to restored, "learned" to learned), inName)
        // Learned by the undo or by its count of kept fields: forgotten again if the user fixes it after all ([fix]).
        val learnedWord = learned ?: last.word.typed.takeIf { addedNow }
        restored.split(' ').filter { it.isNotEmpty() }.forEach { token ->
            val undoLearned = learnedWord != null && token.lowercase() == learnedWord.lowercase()
            // The same word put back: the learner's events about it name the word the correction replaced.
            journal += Entry(CommittedWord(token, token, corrected = false, touches = null, undoLearned = undoLearned, id = last.word.id, address = last.word.address, capitalUndone = capitalUndone(last)), last.page, markBack(last, token), own = last.typedModel)
        }
    }

    /** An undo put back [words] of [undone], made from a dictated word (#947): not corrected again here, and nothing learned. */
    private fun putBackDictated(undone: Entry, words: List<String>) {
        val w = undone.word
        if (w.corrected) rejectedHere += w.typed.lowercase() to w.committed.lowercase()
        for (word in words) {
            journal += Entry(CommittedWord(word, word, corrected = false, touches = null, id = w.id, address = w.address), undone.page, undone.mark, dictated = true, own = undone.typedModel)
            dictated.add(word)
        }
    }

    /**
     * The journal's last entries an undo putting back [count] words takes back: as many as hold that
     * many typed words, a word changed by the word after it and that word (#495), or the words of a late
     * check (#285); else, as always, the last one. Null when the journal is empty.
     */
    private fun takeUndone(count: Int): List<Entry>? {
        if (journal.isEmpty()) return null
        var words = 0
        var entries = 0
        while (entries < journal.size && words < count) {
            words += typedWords(journal[journal.lastIndex - entries].word)
            entries++
        }
        val taken = if (words == count && entries > 1) entries else 1
        return List(taken) { journal.removeAt(journal.lastIndex) }.asReversed()
    }

    /** How many words an undo puts back for [w]: as typed, or the word picked, which stays. */
    private fun typedWords(w: CommittedWord): Int = putBack(if (w.picked) w.committed else w.typed).size

    /** The words of [text] an undo put back, without the marks, digits and emoji between them, which are no entries. */
    private fun putBack(text: String): List<String> = putBackIn(text).map { it.value }

    private fun putBackIn(text: String): List<MatchResult> = patterns.putBack.findAll(text).filter { it.value.any(Char::isLetter) }.toList()

    /**
     * For each word of [putBack], whether it is a piece of a user name ([CodeToken]): by what stands beside it in
     * [restored] and by [pieces]; the first one also by the text before it ([inName], #1229, #1266).
     */
    private fun piecesOf(restored: String, inName: Boolean, pieces: List<IntRange>): List<Boolean> = putBackIn(restored).mapIndexed { i, m ->
        inName && i == 0 || CodeToken.holds(restored, m.range) || pieces.any { m.range.first in it }
    }

    /**
     * An undo put back the [words] of several entries ([takeUndone]): each corrected one is rejected as
     * one undone alone is ([rejected]), with the words put back in its place; each word goes back in the
     * journal as typed, numbered as its entry. [learned]: the word the undo added to the user's words. [inNames]: for each
     * of [words], whether it is a piece of a user name ([piecesOf]).
     */
    private fun undoneEach(undone: List<Entry>, words: List<String>, learned: String?, inNames: List<Boolean>) {
        var at = 0
        for (entry in undone) {
            val back = words.subList(at, at + typedWords(entry.word))
            val piece = inNames.subList(at, at + back.size).any { it }
            at += back.size
            // Not changed by the correction: its entry stays, with all it says (a pick, a short form).
            val text = back.joinToString(" ")
            if (entry.waits || !entry.word.corrected && text == entry.word.committed) {
                journal += entry
                continue
            }
            if (entry.dictated) {
                putBackDictated(entry, back)
                continue
            }
            val learnedHere = learned?.takeIf { it.equals(text, ignoreCase = true) }
            val addedNow = entry.word.corrected && rejected(
                entry, text.equals(entry.word.typed, ignoreCase = true), learnedHere != null, WordSource.UNDO,
                listOf("restored" to text, "learned" to learnedHere), piece,
            )
            val learnedWord = learnedHere ?: entry.word.typed.takeIf { addedNow }
            back.forEach { token ->
                val undoLearned = learnedWord != null && token.equals(learnedWord, ignoreCase = true)
                journal += Entry(CommittedWord(token, token, corrected = false, touches = null, undoLearned = undoLearned, id = entry.word.id, address = entry.word.address, capitalUndone = capitalUndone(entry)), entry.page, markBack(entry, token), own = entry.typedModel)
            }
        }
    }

    /**
     * Corrections the user rejected in this field, typed -> corrected in lower case: not made again
     * until the field closes ([newField], #410). Learned only while learning is on, like everything else.
     */
    private val rejectedHere = HashSet<Pair<String, String>>()

    /** The words, in lower case, whose correction was undone in this field: no other word goes in for them either (#1078). */
    private val undoneHere = HashSet<String>()

    /** The correction of [typed] was undone, and the word then edited: nothing to learn, but typed so again here it stays (#1078). */
    fun takenBack(typed: String) {
        undoneHere += typed.lowercase()
    }

    /** Typed words already counted as kept over a correction in this field: (language, word). */
    private val keptHere = HashSet<Pair<String, String>>()

    // Picks are learned immediately, edits at finish. Neither may confirm the same fix
    // twice in one message, even when the user repeats the word in several places (#501).
    private val confirmedHere = HashSet<Triple<String, String, String>>()

    private fun firstConfirmation(model: PersonalModel, typed: String, final: String): Boolean =
        confirmedHere.add(Triple(model.lang, typed, final))

    /**
     * The keyboard's correction of [typed] to [corrected] was rejected in this field: Space must keep [typed]. After an undo
     * no other word goes in either (#1078); a capital still may.
     */
    fun rejectedHere(typed: String, corrected: String): Boolean {
        val word = typed.lowercase()
        val other = corrected.lowercase()
        return (word to other) in rejectedHere || word != other && word in undoneHere
    }

    /** Another field: the corrections rejected in the last one may be made again, and its dictated words are forgotten. */
    fun newField() {
        forgetAdded()
        forgetRejected()
        dictated.clear()
    }

    fun forgetRejected() {
        rejectedHere.clear()
        undoneHere.clear()
        keptHere.clear()
        confirmedHere.clear()
    }

    /**
     * The correction in [undone] was rejected (undone and kept, or another word picked over it): the
     * keyboard becomes gentler, forgets a habit of that fix, and does not make it again in this field.
     * [kept]: the user kept the word as typed, counted once a field; in the [KEPT_FIELDS_TO_LEARN]th field
     * the word joins the user's words ([source]), so it is no longer corrected at all. Only a word
     * counts: a merge or a dash join put back is several words. Traced as `learn_undo` with [fields].
     * Returns whether the word joined the user's words; it is learned in use, as an undo learns it.
     */
    private fun rejected(
        undone: Entry, kept: Boolean, learnedNow: Boolean, source: WordSource, fields: List<Pair<String, Any?>>, inName: Boolean = false,
    ): Boolean {
        val model = undone.typedModel
        val typed = undone.typedLower
        val corrected = undone.committedLower
        // A piece of a user name teaches nothing (#1229): it is only not corrected again in this field.
        if (inName) {
            rejectedHere += undone.word.typed.lowercase() to undone.word.committed.lowercase()
            if (kept && source == WordSource.UNDO && typed != corrected) undoneHere += undone.word.typed.lowercase()
            trace("learn_undo", withFlag(undone.word, fields + listOf("kept" to null, "added" to null)))
            return false
        }
        if (CapitalUses.capitalAdded(undone.word) && !undone.word.startOfSentence && corrected == typed) undoCapital(undone)
        undone.fixer.learnRejectedCorrection(typed, corrected)
        if (undone.fixer !== undone.page) onModelChanged(undone.fixer)
        // By the plain rules, as [rejectedHere] asks: it knows no language, and both sides are read alike.
        rejectedHere += undone.word.typed.lowercase() to undone.word.committed.lowercase()
        if (kept && source == WordSource.UNDO && typed != corrected) undoneHere += undone.word.typed.lowercase()
        var count: Double? = null
        var added = false
        val keptWord = kept && LearnRule.looksLikeWord(typed)
        // A word of the user's own is asked for each time, not only in the field that makes one theirs (#750).
        if (kept) dictionaryOf(model)?.askedAgain(typed)
        if (keptWord && learnedNow) {
            // The undo or the pick has just added it (confirmed by an earlier message, #89): nothing left to count.
            if (model.keptOverCorrectionCount(typed) > 0) { model.forgetKeptOverCorrection(typed); onModelChanged(model) }
        } else if (keptWord && keptHere.add(model.lang to typed)) {
            val n = model.learnKeptOverCorrection(typed)
            count = n
            val c = dictionaryOf(undone.typedModel)
            if (n >= KEPT_FIELDS_TO_LEARN && c != null) {
                val had = c.isOwnWord(typed)
                added = c.addUserWord(typed, source, inUse = true)
                if (added && !had) wordAdded(c, typed)
                if (added) model.forgetKeptOverCorrection(typed)
            }
            onModelChanged(model)
        }
        trace("learn_undo", withFlag(undone.word, fields + listOf("kept" to count, "added" to added.takeIf { count != null })))
        return added
    }

    /** The capital the keyboard put on this word, and nothing else about it, was undone ([undoCapital]). */
    private fun capitalUndone(e: Entry): Boolean =
        CapitalUses.capitalAdded(e.word) && !e.word.startOfSentence && e.committedLower == e.typedLower

    /** The user undid the capital the keyboard put on [e]'s word: a name it had learned is not put in again by itself (#679). */
    private fun undoCapital(e: Entry) {
        val capitals = capitals(e.model.lang) ?: return
        if (capitals.noteUndone(e.typedLower)) {
            dictionaryOf(e.model)?.capitalsChanged()
            onCapitalsChanged()
        }
    }

    /**
     * The text is final: learn from how it differs from the journal, then forget the journal.
     * [finalText] null means it could not be read; the journal is dropped without learning.
     * [stays]: the text is still in the field (the keyboard was only hidden), and so are its dictated words.
     * [counts] false: the text may have been deleted, not sent, so none of its words counts for My typing (#1179).
     */
    fun finish(finalText: String?, stays: Boolean = false, counts: Boolean = true) {
        if (!counts) { journal.forEach { it.mark = null }; hidden = emptyList() }
        val now = ArrayList<Stayed>()
        finishing = now
        try {
            // With no text to read the words stay as they are.
            if (finalText != null && enabled) giveBackWords(finalText)
            learnFinalText(finalText)
        } finally {
            finishing = null
            tellStayed(now, finalText, stays)
            if (finalText != null && enabled) takeBackPieces(finalText)
            if (!stays) forgetAdded()
            if (!stays) dictated.leave()
            // Sending a message can leave the same editor open, including after a cursor-only pick.
            confirmedHere.clear()
        }
    }

    /**
     * Makes the small letters of a word at its place in [finalText] (#1100): those of the language that very word was typed
     * in, or the word it replaces, by [entries], so that both read alike and "Irak" may stand in two languages in one message.
     * Any other word goes by its own language ([languageOf]) or the page's. [dictatedAt]: words that are none of the typed ones.
     */
    private fun lowerIn(finalText: String, entries: List<Entry>, dictatedAt: Set<Int>): SmallLetters {
        val page = corrector()?.casing ?: Casing.PLAIN
        if (page === Casing.PLAIN && entries.all { it.casing === Casing.PLAIN && it.typedCasing === Casing.PLAIN }) return SmallLetters(PLAIN_LOWER, PLAIN_LOWER)
        val typed = entries.flatMap { e -> WORD.findAll(e.word.committed).map { it.value.lowercase() to e } }
        val words = WORD.findAll(finalText).toList().takeLast(MAX_FINAL_TOKENS)
        val finals = words.mapIndexed { fi, w -> if (fi in dictatedAt) DICTATED else w.value.lowercase() }
        val same = align(typed.map { it.first }, finals)
        val casingAt = HashMap<Int, Casing>()
        for ((ti, fi) in same) casingAt[words[fi].range.first] = typed[ti].second.casing
        // A word edited by hand is learned in the language of the one it stands for ([Entry.modelOf]).
        for ((ti, fi) in replacements(same, typed.size, finals.size)) if (fi !in dictatedAt) {
            casingAt[words[fi].range.first] = typed[ti].second.let { e -> if (e.word.corrected && finals[fi] == e.word.typed.lowercase()) e.typedCasing else e.casing }
        }
        val casing = { word: String, at: Int -> casingAt[at] ?: languageOf(word)?.let(Casing::of) ?: page }
        return SmallLetters({ word, at -> casing(word, at).lower(word) }, { word, at -> casing(word, at).small(word) })
    }

    /** The small letters of a word at its place in a text: [key] to look it up, [text] as it is shown, with its vowel marks (#1292). */
    private class SmallLetters(val key: (String, Int) -> String, val text: (String, Int) -> String)

    private fun learnFinalText(finalText: String?) {
        if (journal.isEmpty()) return
        val entries = journal.filterNot { it.dictated }
        journal.clear()
        if (!enabled || finalText == null) return
        val changed = LinkedHashSet<PersonalModel>()
        // Told now: the dictated words are forgotten when the message ends, a held message still has to know them.
        val dictatedAt = dictated.placesIn(tokensWithContext(finalText, last = MAX_FINAL_TOKENS).map { it.first }).toSet()
        learnFrom(entries, entries.filterNotTo(HashSet()) { it.waits }, finalText, fieldCapitalizes, dictatedAt, changed)
        if (entries.any { it.waits }) {
            held += Held(entries, finalText, fieldCapitalizes, dictatedAt)
            limitWaiting()
        }
        changed.forEach(onModelChanged)
    }

    /**
     * Learns from [entries] and the [finalText] they ended in, of the [due] ones only: the others hold their places,
     * learned from already, or waiting for their dictionary (#1003). [dictatedAt]: the places of the dictated words (#947).
     * Adds the models it [changed].
     */
    private fun learnFrom(
        entries: List<Entry>, due: Set<Entry>, finalText: String, capitalizes: Boolean, dictatedAt: Set<Int>, changed: MutableSet<PersonalModel>,
    ) {
        if (due.isEmpty()) return
        val small = lowerIn(finalText, entries, dictatedAt)
        val lower = small.key
        val typedTokens = ArrayList<Pair<String, Entry>>() // (committed token, its entry)
        for (e in entries) tokens(e.word.committed, e.casing::lower).forEach { typedTokens += it to e }
        val finalWithContext = tokensWithContext(finalText, last = MAX_FINAL_TOKENS, lower)
        // A dictated word (#947) is none of the typed ones, nor what one was changed into, nor the context of one.
        val finalWords = finalWithContext.map { it.first }
        val finalTokens = finalWords.mapIndexed { fi, word -> if (fi in dictatedAt) DICTATED else word }
        if (typedTokens.isEmpty() || finalTokens.isEmpty()) return
        val finalSpans = WORD.findAll(finalText).toList().takeLast(MAX_FINAL_TOKENS)
        // Pieces of user names, addresses and the like (#1229): they keep their places, but teach nothing, nor does a pair with one.
        val inToken = finalSpans.indices.filterTo(HashSet()) { CodeToken.holds(finalText, finalSpans[it].range) }
        /** The context the keyboard asks the corrector with when this word is typed. */
        fun previousOf(fi: Int): String? =
            finalWithContext[fi].second.takeIf { fi - 1 !in dictatedAt && (it == BigramModel.START || fi - 1 !in inToken) }
        /**
         * [previousOf] for a word of [model]: when the word before is one of this message in another language, the last word
         * of its own in the sentence, as the corrector reads it (#978); else that word, as always.
         */
        fun previousIn(model: PersonalModel, fi: Int, modelAt: Map<Int, PersonalModel>): String? {
            val previous = previousOf(fi)
            for (at in fi - 1 downTo maxOf(0, fi - MAX_BACK)) {
                if (previousOf(at + 1).let { it == null || it == BigramModel.START }) break
                val of = modelAt[at] ?: break
                if (of === model) return finalWords[at]
            }
            return previous
        }
        // The tokens are in lower case: each as written in the text, and whether it had a capital, for the events (#336).
        val finalWritten = finalSpans.map { it.value }
        val finalCapital = finalWritten.map(::hasCapital)

        // How often each word was kept before this message: an edit or a revert learns a word only
        // once an earlier message confirmed it (#89), however often this one has it.
        val countsBefore = due.flatMapTo(LinkedHashSet()) { listOf(it.model, it.typedModel) }.associateWith { m -> finalTokens.associateWith(m::wordCount) }
        fun usesBefore(model: PersonalModel, word: String): Double = countsBefore[model]?.get(word) ?: 0.0

        val aligned = align(typedTokens.map { it.first }, finalTokens)
        fun isDue(ti: Int) = typedTokens[ti].second in due
        val matches = aligned.filter { isDue(it.first) && it.second !in inToken }
        if (!capitalizes) countCapitals(finalText, typedTokens, matches, finalWithContext)
        countCompounds(finalText, typedTokens, matches)
        val modelAt = aligned.filter { it.second !in inToken && !typedTokens[it.first].second.waits }.associate { (ti, fi) -> fi to typedTokens[ti].second.model }
        for ((ti, fi) in matches) {
            val entry = typedTokens[ti].second
            val model = entry.model
            keep(entry, finalTokens[fi], finalWritten[fi], previousIn(model, fi, modelAt), model)
            changed += model
            changed += entry.page
        }
        // Each word once, when all of it stayed (a correction may have made two of it). A word completed from the strip is no slip.
        val partsOf = typedTokens.groupingBy { it.second }.eachCount()
        for ((entry, parts) in matches.groupingBy { typedTokens[it.first].second }.eachCount()) {
            if (parts != partsOf[entry]) continue
            val completed = entry.word.picked && pickSkipped(entry.typedLower, entry.committedLower) != null
            stayed(entry, if (completed) entry.typedLower else entry.committedLower.trim(), putRight = entry.word.corrected, shown = entry.committedLower)
        }
        val changedByHand = replacements(aligned, typedTokens.size, finalTokens.size).filter { isDue(it.first) && it.second !in dictatedAt }
        val replaced = changedByHand.filter { it.second !in inToken }
        for ((ti, fi) in replaced) {
            val (token, entry) = typedTokens[ti]
            val final = finalTokens[fi]
            val model = entry.modelOf(final)
            if (fix(entry, token, final, finalText, finalCapital[fi], previousIn(model, fi, modelAt), model, usesBefore(model, final), learnPair = true, tell = partsOf[entry] == 1)) changed += listOf(model, entry.page, entry.fixer)
        }
        // Edited by hand into a piece of a name: that teaches no fix, but the word the undo added was a mistake all the same.
        // Looked for only where it stood, between the words aligned around it ("the_x" is two words there).
        val kept = (matches + replaced).mapTo(HashSet()) { it.first }
        for ((ti, typedWord) in typedTokens.withIndex()) {
            val (token, entry) = typedWord
            val w = entry.word
            if (ti in kept || !isDue(ti) || !w.undoLearned || w.dropped) continue
            val from = aligned.lastOrNull { it.first < ti }?.second ?: -1
            val to = aligned.firstOrNull { it.first > ti }?.second ?: finalTokens.size
            val gap = (from + 1 until to).filter { it in inToken }.map { finalTokens[it] }
            val final = gap.firstOrNull { isClose(entry.typedLower, it) || isClose(token, it) } ?: continue
            val model = entry.modelOf(final)
            if (staysElsewhere(entry, model, finalText)) continue
            dictionaryOf(model)?.let { takeBack(it, entry.typedLower) } // no deletion: nothing for the removed list
        }
        // Deleted and typed again: the typo is gone from the text, its retyped form right after it stayed.
        val handled = (aligned + changedByHand).mapTo(HashSet()) { it.first }
        val finalOf = matches.toMap(HashMap())
        // Give the nearest preceding deletion first claim on a surviving occurrence.
        for (ti in typedTokens.indices.reversed()) {
            if (ti in handled || !isDue(ti)) continue
            val (token, entry) = typedTokens[ti]
            val typed = entry.typedLower
            val retyped = (ti + 1..minOf(ti + MAX_GAP, typedTokens.lastIndex)).firstOrNull { tj ->
                val fi = finalOf[tj] ?: return@firstOrNull false
                val final = finalTokens[fi]
                // A typo fixed by retyping, or a correction reverted by typing the original again.
                val survivor = typedTokens[tj].second
                survivor !== entry && survivor in due && survivor.model === entry.modelOf(final) && (isClose(typed, final) || (entry.word.corrected && final == typed))
            } ?: continue
            val fi = finalOf.remove(retyped) ?: continue
            val final = finalTokens[fi]
            val model = entry.modelOf(final)
            // The retyped word was already counted as kept.
            val uses = usesBefore(model, final)
            if (fix(entry, token, final, finalText, finalCapital[fi], previous = null, model = model, usesBefore = uses, learnPair = false, tell = false)) changed += listOf(model, entry.page, entry.fixer)
        }
        // The words this message typed, by their place in the final text: kept as typed, or a typo fixed by
        // hand (a word rewritten into another may have been pasted).
        val typedAt = HashMap<Int, PersonalModel>()
        // A word dropped unchecked (#763) teaches no phrase either.
        for ((ti, fi) in matches) typedTokens[ti].second.takeIf { !it.word.dropped }?.let { typedAt[fi] = it.model }
        for ((ti, fi) in replaced) if (isClose(typedTokens[ti].first, finalTokens[fi])) typedTokens[ti].second.takeIf { !it.word.dropped }?.let { typedAt[fi] = it.model }
        learnPhrases(finalText, typedAt, changed, small.text)
    }

    /**
     * Learns the short phrases of [finalText] (#140): each clause between punctuation marks of 2 to 5
     * words ([phraseClauses]) whose every word this message typed ([typedAt]: the index of a word of the
     * text, among its last [MAX_FINAL_TOKENS], -> the model of the language it was typed in), all in one
     * language. Text pasted or already in the field, and a phrase picked from the strip, teach nothing.
     * A phrase counts once a message, however often it has it.
     */
    private fun learnPhrases(finalText: String, typedAt: Map<Int, PersonalModel>, changed: MutableSet<PersonalModel>, small: (String, Int) -> String) {
        val words = WORD.findAll(finalText).toList().takeLast(MAX_FINAL_TOKENS)
        if (words.isEmpty() || typedAt.isEmpty()) return
        val wordAt = words.withIndex().associate { it.value.range.first to it.index }
        val learned = HashSet<String>()
        for ((spans, phrase) in phraseClauses(finalText, small)) {
            // Every part of each word ("you-at-home" is "you", "at" and "home"), but the letters after an
            // apostrophe ("don't"): typing never journals those.
            val parts = spans.flatMap { span ->
                listOf(span.first) + (span.first + 1..span.last).filter { at -> at in wordAt && finalText[at - 1] !in APOSTROPHES }
            }
            val models = parts.map { at -> wordAt[at]?.let(typedAt::get) }
            val model = models.firstOrNull() ?: continue
            if (models.any { it !== model } || !learned.add("${model.lang}\t$phrase")) continue
            // A phrase with a word the user deleted is gone as the word is (#831, see [keep]).
            val dictionary = dictionaryOf(model)
            if (tokens(phrase, Casing.of(model.lang)::lower).any { isRemoved(dictionary, it) }) continue
            model.learnPhrase(phrase)
            changed += model
        }
    }

    /**
     * The dictionary of the language of [model] (each language has one model): the live corrector, or the one kept
     * ready, also after a switch to another language (#979). Null while it is not loaded: words are then not added.
     */
    private fun dictionaryOf(model: PersonalModel): Corrector? =
        corrector()?.takeIf { it.personal === model } ?: correctorOf(model.lang)?.takeIf { it.personal === model }

    /**
     * Counts a use of a learned word of a language that is not the one loaded now (the user switched
     * languages before the message was finished): (language, word). Set by the keyboard.
     */
    var usedElsewhere: (lang: String, word: String) -> Unit = { _, _ -> }

    /** Puts the row of a word taken back into the list of its language, which is not loaded now ([giveBackWords]). Set by the keyboard. */
    var givenBackElsewhere: (lang: String, saved: LearnedWord) -> Unit = { _, _ -> }

    /**
     * Hyphenated words and contractions ("кто-то", "don't"): the tokens are only their parts, so a learned compound in the final
     * text is counted on its own. Only an occurrence whose every part lines up ([matches]) with a word
     * typed in this message counts, so text that was already in the field or pasted adds nothing. An
     * occurrence learned as it was put in (a strip pick, an undo) had that use counted then.
     */
    private fun countCompounds(finalText: String, typed: List<Pair<String, Entry>>, matches: List<Pair<Int, Int>>) {
        val words = WORD.findAll(finalText).toList().takeLast(MAX_FINAL_TOKENS)
        if (words.isEmpty()) return
        val tokenAt = words.withIndex().associate { it.value.range.first to it.index }
        val typedOf = matches.associate { (ti, fi) -> fi to ti }
        COMPOUND.findAll(finalText).forEach { m ->
            val first = tokenAt[m.range.first] ?: return@forEach
            val entries = (first until first + tokens(m.value).size).map { fi ->
                typed[typedOf[fi] ?: return@forEach].second
            }
            val compound = Casing.of(entries.first().model.lang).lower(m.value)
            val learnedNow = entries.any { e ->
                (e.word.pickLearned || e.word.undoLearned) && e.committedLower == compound
            }
            if (!learnedNow) noteUsed(entries.first().model, compound)
        }
    }

    /**
     * Counts how the user wrote names in this message (#679, [CapitalUses]): each word at most once, as a
     * capital use or a use in lower case, in the learned capitals of its own language. A word counts only if
     * the message typed it ([matches]). Whether a word is an ordinary word is the dictionary's to say, so its
     * uses before the first capital one are not counted. Runs when the message ends, with the rest of the learning.
     */
    private fun countCapitals(
        finalText: String, typed: List<Pair<String, Entry>>, matches: List<Pair<Int, Int>>,
        withContext: List<Pair<String, String?>>,
    ) {
        // Nothing runs for a language that takes no part (every user today, until the store is wired).
        if (matches.none { (ti, _) -> capitals(typed[ti].second.model.lang) != null }) return
        val spans = WORD.findAll(finalText).toList().takeLast(MAX_FINAL_TOKENS)
        if (spans.size != withContext.size) return
        val typedOf = matches.associate { (ti, fi) -> fi to ti }
        fun entryAt(fi: Int): Entry? = typedOf[fi]?.let { typed[it].second }
        val words = spans.mapIndexed { i, m -> CapitalUses.Word(m.value, m.range, withContext[i].second) }
        val seen = HashSet<Triple<String, String, Boolean>>()
        val touched = LinkedHashSet<Corrector>()
        var anyChanged = false
        for (use in CapitalUses.scan(finalText, words, { fi -> CapitalUses.sourceOf(entryAt(fi)?.word) }, countAfterComma)) {
            // A word dropped unchecked (#763) may be a typo: no name is learned from it. Nor from a short
            // form kept at its period ("Обл.", "Акад.", #795): its capital is the short form's, not a name's.
            val entry = entryAt(use.index)?.takeIf { !it.word.dropped && !it.word.shortForm } ?: continue
            val capitals = capitals(entry.model.lang) ?: continue
            // A name the list keeps only where the user types its capital ("Юля", a slip of "для" in lower case, #785): no row.
            // After a language switch its dictionary is not loaded: nothing can be told of the word, so nothing is counted.
            val dictionary = dictionaryOf(entry.model) ?: continue
            if (dictionary.isCapitalOnly(use.key)) continue
            // An ordinary word never gets a capital of its own, so its uses are not counted at all.
            if (dictionary.isOrdinaryWord(use.key)) continue
            // A name the user deleted on the Learned words page is on the Removed list: it is counted again only once they add or restore it (#811).
            if (!dictionary.mayLearn(use.key)) continue
            if (!seen.add(Triple(entry.model.lang, use.key, use.capital))) continue
            // The model counted no use of the word while it was removed ([keep]): its count is the uses before (#811, #831).
            val lowerBefore = if (use.capital) entry.model.wordCount(use.key).toInt() else 0
            val changed = if (use.capital) capitals.noteCapital(use.key, use.form, use.previous, lowerBefore) else capitals.noteLower(use.key)
            if (!changed) continue
            anyChanged = true
            touched += dictionary
            // Counts and a flag only; the word goes through the mask as in learn_word (an address is masked, #662).
            capitals.row(use.key)?.let { row ->
                trace("learn_capital", withFlag(entry.word, listOf("word" to use.key, "capital" to use.capital, "uses" to row.capitalUses, "lower" to row.lowerUses)))
            }
        }
        touched.forEach(Corrector::capitalsChanged)
        if (anyChanged) onCapitalsChanged()
    }

    /** A use of [word]: counted in the learned words of its own language, that of [model]. */
    private fun noteUsed(model: PersonalModel, word: String) {
        val c = dictionaryOf(model)
        if (c != null) c.noteUsed(word) else usedElsewhere(model.lang, word)
    }

    /**
     * Whether [word] is on the Removed list of [dictionary] and no ordinary word: nothing of it is counted (#831). An
     * ordinary word of the dictionary gets there too, put by the keyboard itself (an undone correction put right by
     * hand, [RemovedReason.FIXED]); its count stops the autocorrection of a rare word, so it is counted as always.
     * Null [dictionary]: nothing can be told of the word.
     */
    private fun isRemoved(dictionary: Corrector?, word: String): Boolean =
        dictionary != null && !dictionary.mayLearn(word) && !dictionary.isOrdinaryWord(word)

    /** A word the user kept: [word] in lower case, [written] as it is in the text. */
    private fun keep(entry: Entry, word: String, written: String, previous: String?, model: PersonalModel) {
        val w = entry.word
        val c = dictionaryOf(model)
        // A drawn-out word ("дааа", "Даняяя") counts as the word it draws out, never as a new one (#346).
        // As written: "ООО" is an abbreviation, "ооо" a drawn-out "о".
        val counted = c?.stretchedBase(written) ?: word
        // A word dropped unchecked (#763) is no use of its own: counted, a typo would be learned at its third.
        if (w.dropped) return noteUsed(model, counted)
        // Kept for its period alone (#795): a short form, no use of the word.
        if (w.shortForm) return noteUsed(model, counted)
        // A word the user deleted (the Removed list, [Corrector.mayLearn]) is gone everywhere until they restore or
        // add it: no use of it is counted, in the model or in the words, nor a pair with it (#831). Nothing is left
        // to take off at Restore, Add or a rename, whatever happened in between (a restart too).
        if (!isRemoved(c, counted)) {
            model.learnWord(previous?.takeIf { !isRemoved(c, it) }, counted)
            // A word learned as it was committed (an undo, the pick that added it) started at one use.
            if (!w.undoLearned && !w.pickLearned) noteUsed(model, counted)
        }
        val typed = entry.typedLower
        if (w.corrected || w.picked || typed != word || c == null) return
        if (c.isKnown(counted)) {
            // The letters landed where the user meant them: learn their touch points. Letters picked with the
            // lens (#401) were not hit by a finger: they teach nothing about where it lands.
            val touches = w.touches
            if (touches != null && touches.size == word.length) {
                word.forEachIndexed { i, ch -> touches[i]?.takeIf { !it.picked }?.let { entry.page.learnTouch(ch, it, entry.largeKeys) } }
            }
        } else if (model.wordCount(counted) >= AUTO_LEARN_COUNT && LearnRule.looksLikeWord(counted) &&
            // A name kept only for the user's own Shift ("Юля", #743) is no word typed in lower case: use
            // teaches nothing, or "юля" would stay for "для" ever after. Added by hand, it counts as any word.
            !c.isCapitalOnly(counted)
        ) {
            c.addUserWord(counted, WordSource.TYPED)
            trace("learn_word", withFlag(w, listOf("word" to counted, "count" to model.wordCount(counted))))
        }
    }

    /**
     * The user replaced [token] (from [entry]) with [final]; returns whether anything was learned.
     * [finalText]: the whole text, where the typed word may still stand in another place (#1274).
     * [finalCapital]: [final] has a capital in the text. [usesBefore]: how often [final] was kept
     * before this message; one edit or revert adds it to the user's words only when an earlier
     * message confirmed it ([LearnRule], #89). [learnPair] false: [final] was already counted as a kept word.
     * [tell]: [final] is all there is of the entry and no other entry's word, so it is told as one that stayed ([stayed], #1179).
     */
    private fun fix(
        entry: Entry, token: String, final: String, finalText: String, finalCapital: Boolean, previous: String?, model: PersonalModel,
        usesBefore: Double, learnPair: Boolean, tell: Boolean,
    ): Boolean {
        val w = entry.word
        if (w.committed.contains(' ') || w.typed.contains(' ')) return false // splits and merges
        // Dropped unchecked (#763): often only the start of the word the user went on typing, never a typo fixed.
        if (w.dropped) return false
        val typed = entry.typedLower
        // The events' words are in lower case: "capital" says one of them had a capital as typed, committed
        // or sent ("Mark" to "Park"), so a log with words never keeps them (DumpScrubber, #336). "n": which
        // word of the log's word events this is.
        val about = listOf("capital" to (finalCapital || hasCapital(w.typed) || hasCapital(w.committed)), "n" to w.id.takeIf { it > 0 })
        if (!isClose(typed, final) && !isClose(token, final)) return false // rewritten, not fixed
        val c = dictionaryOf(model)
        if (learnPair && !isRemoved(c, final)) { // a removed word is not counted (#831, see [keep])
            model.learnWord(previous?.takeIf { !isRemoved(c, it) }, final)
            noteUsed(model, final)
        }
        val confirmed = LearnRule.confirmed(final, usesBefore)
        if (w.corrected && final == typed) {
            // Reverted the keyboard's correction: the typed word was right. A dictionary word is kept
            // as typed at once; an unknown one joins once confirmed.
            entry.fixer.learnRejectedCorrection(typed, token)
            if (tell) stayed(entry, typed, putRight = false)
            val added = c != null && (confirmed || c.isKnown(final)) && c.addUserWord(final, WordSource.UNDO)
            trace("learn_revert", withFlag(w, listOf("typed" to typed, "corrected" to token, "added" to added) + about))
        } else {
            // Only a change that looks like a typo fixed is a habit of the user's, and tells that the
            // keyboard should have been bolder (#475).
            val notTypo = skipFix(model, typed, final, entry.dictionarySource, c)
            if (tell && (notTypo == null || notTypo == "repeated")) stayed(entry, final, putRight = false)
            val missed = notTypo == null && !w.corrected && !w.picked && final in w.heldBack
            if (notTypo == null) {
                model.learnFix(typed, final)
                if (missed) entry.fixer.learnMissedCorrection()
            }
            // The undo that saved the typo was a mistake: the user fixed the word after all, everywhere.
            val forgotten = w.undoLearned && !staysElsewhere(entry, model, finalText) && c?.removeUserWord(typed) == true
            // Nor is a slip in such a name fixed ("Юлч" to "Юля", #743 review): that teaches no lower case either.
            val added = confirmed && c != null && !c.isKnown(final) && !c.isCapitalOnly(final) && c.addUserWord(final, WordSource.EDITED)
            // Edited to a word that is the user's own already (#750).
            if (!added) c?.askedAgain(final)
            trace(
                "learn_fix",
                withFlag(
                    w,
                    listOf(
                        "typed" to typed, "committed" to token, "final" to final, "corrected" to w.corrected,
                        "forgotten" to forgotten, "added" to added, "skipped" to notTypo, "missed" to missed,
                    ) + about,
                ),
            )
        }
        return true
    }

    /**
     * Why the user's change of [typed] into [final] is no typo fixed (#475), or null when it looks like
     * one: [SKIP_ONE_LETTER], a word of one letter, where nothing tells a slip from another word chosen
     * (and a letter typed into a word through the cursor may be journaled as one); [SKIP_COMPLETION], the
     * word completed ("толь" -> "только": a completion missed, not a correction); [SKIP_WORD_CHOICE], a
     * dictionary word changed into another one other than by slips of the finger ("но" -> "не", "ну" ->
     * "н"). After a switch an unknown source still rules out a dictionary swap. If we cannot
     * classify the pair, count the final word alone.
     */
    private fun skipFix(
        model: PersonalModel, typed: String, final: String, dictionarySource: Boolean?, c: Corrector?,
    ): String? = when {
        typed == final || final.isEmpty() || ' ' in typed || ' ' in final -> "not_pair"
        model.isBlocked(typed) || model.isBlocked(final) -> "blocked"
        Corrector.letterCount(typed) <= 1 -> SKIP_ONE_LETTER
        PersonalModel.isCompletion(typed, final) -> SKIP_COMPLETION
        dictionarySource == null || (dictionarySource && c == null) -> "no_dictionary"
        dictionarySource && c != null && c.inDictionary(final) && !isKeySlip(typed, final, c) -> SKIP_WORD_CHOICE
        !firstConfirmation(model, typed, final) -> "repeated"
        else -> null
    }

    /**
     * [final] is [typed] with only slips of the finger: letters on neighbouring keys of [c]'s keyboard
     * ("тв" -> "ты"), or two letters side by side swapped ("от" -> "то").
     */
    private fun isKeySlip(typed: String, final: String, c: Corrector): Boolean {
        if (typed.length != final.length) return false
        val diffs = typed.indices.filter { typed[it] != final[it] }
        val swapped = diffs.size == 2 && diffs[1] == diffs[0] + 1 &&
            typed[diffs[0]] == final[diffs[1]] && typed[diffs[1]] == final[diffs[0]]
        return swapped || diffs.all { c.areNeighbourKeys(typed[it], final[it]) }
    }

    companion object {
        /** Stands for a dictated word (#947) where typed words are looked for: equal to none of them. */
        private const val DICTATED = "\u0000"

        private const val MAX_JOURNAL = 300
        /** Words that wait for a dictionary still loading, and messages that ended with such words (#1003). */
        internal const val MAX_WAITING = 60
        internal const val MAX_HELD = 3
        private const val MAX_FINAL_TOKENS = 600
        private const val MAX_GAP = 3
        /** How many words back the last word of the same language is looked for, as [WordsBefore] does. */
        private const val MAX_BACK = 6
        /** How far back the word before a token is looked for (longer words count as cut off). */
        private const val CONTEXT_WINDOW = 64
        /** An unknown word kept as typed this many times becomes one of the user's words. */
        const val AUTO_LEARN_COUNT = 3.0
        /**
         * A word the user keeps over the keyboard's correction in this many fields joins their words, so
         * it is no longer corrected (#410): an earlier message's use usually confirms it sooner ([LearnRule]),
         * this also counts when the field's text could not be read.
         */
        const val KEPT_FIELDS_TO_LEARN = 3.0

        /** Why a `learn_fix` learned no typo ([skipFix], #475): its `skipped` field, a name. */
        const val SKIP_ONE_LETTER = "one_letter"
        const val SKIP_COMPLETION = "completion"
        const val SKIP_WORD_CHOICE = "word_choice"

        /**
         * Why a word picked from the suggestions for [typed] is learned as no fix (#488), or null when it
         * is learned as one: [SKIP_COMPLETION], [picked] completes [typed] ("на" -> "нас"), whatever the
         * case. The `skipped` field of the `pick` and `cursor_pick` events, a name.
         */
        fun pickSkipped(typed: String, picked: String): String? =
            SKIP_COMPLETION.takeIf { PersonalModel.isCompletion(typed.lowercase(), picked.lowercase()) }

        /** What a word looks like with [marks] inside it ([WordMarks]); made again when they change (#994). */
        private class Patterns(val marks: String) {
            private val escaped = marks.map { "\\x{" + Integer.toHexString(it.code) + "}" }.joinToString("")
            private val part = "[\\p{L}\\p{M}$escaped]+"

            /** A word an undo put back ([putBack]): with the hyphens and apostrophes in it or at its edges. */
            val putBack = Regex("[\\p{L}\\p{M}\\p{N}$escaped'’\"-]+")

            /**
             * Letters and the marks inside words (geresh, stress mark, dagesh); an apostrophe splits
             * words, as it does while typing ("it's" = "it" + "s").
             */
            val word = Regex(part)
            /** A word of several parts joined by hyphens or apostrophes ("кто-то", "don't"). */
            val compound = Regex("$part(?:[-'’]$part)+")
            /** A word (group 1) and what follows it after apostrophes, which typing does not journal. */
            val journaled = Regex("($part)(?:['’]$part)*")
        }

        @Volatile private var made = Patterns(WordMarks.all)
        private val patterns: Patterns
            get() {
                val marks = WordMarks.all
                return made.takeIf { it.marks == marks } ?: Patterns(marks).also { made = it }
            }
        private val WORD: Regex get() = patterns.word
        private val COMPOUND: Regex get() = patterns.compound
        private val JOURNALED: Regex get() = patterns.journaled

        /** The words of [text] in small letters, each made so by [lower]: the plain rules, or those of its language (#1100). */
        internal fun tokens(text: String, lower: (String) -> String = Casing.PLAIN::lower): List<String> = WORD.findAll(text).map { lower(it.value) }.toList()

        /** The small letters of a word at its place in a text, by the plain rules. */
        private val PLAIN_LOWER: (String, Int) -> String = { word, _ -> word.lowercase() }

        /** The place of a word that is not in the text. */
        private const val NOWHERE = -1

        /** A clause ends here: a phrase does not run across one of these (nor does the strip offer it so). */
        private const val CLAUSE_END = ".!?,;:…،؛؟۔\n"

        /** Apostrophes: the letters after one are glued to the word as typed and never journaled ([JOURNALED]). */
        private const val APOSTROPHES = "'’"

        /**
         * The clauses of [text] that can be learned as phrases (#140), each with where its words are in
         * [text] (one range of characters per word): the text between two marks of [CLAUSE_END] (or the start and the end), 2 to 5 words of
         * letters split by single spaces ([PersonalModel.isPhrase]). A "?" or "!" right after the clause
         * stays on its last word, as in the shipped lists ("how are you?"). The capital a sentence starts
         * with is dropped from the first word, so the phrase reads as in the middle of a sentence; a word
         * with more capitals ("NASA") keeps them, and so does every word after the first ("say hi to Anna").
         */
        internal fun phraseClauses(text: String, small: (String, Int) -> String = PLAIN_LOWER): List<Pair<List<IntRange>, String>> {
            val out = ArrayList<Pair<List<IntRange>, String>>()
            var start = 0
            for (end in 0..text.length) {
                if (end < text.length && text[end] !in CLAUSE_END) continue
                val from = start
                start = end + 1
                val body = text.substring(from, end).trim(' ')
                if (body.isEmpty()) continue
                val words = body.split(' ')
                val mark = text.getOrNull(end)?.takeIf { it == '?' || it == '!' || it == '؟' }?.toString().orEmpty()
                var at = from + text.substring(from, end).indexOf(body)
                val first = words[0].let { w -> if (w.drop(1).any(Char::isUpperCase)) w else if (small === PLAIN_LOWER) w.replaceFirstChar(Char::lowercaseChar) else small(w, at) }
                val phrase = (listOf(first) + words.drop(1)).joinToString(" ") + mark
                if (!PersonalModel.isPhrase(phrase)) continue
                val spans = words.map { w -> (at until at + w.length).also { at += w.length + 1 } }
                out += spans to phrase
            }
            return out
        }

        /**
         * The words of [text] as typing journals them, where [onReplaced] lines the text up with the
         * journal: of a word with an apostrophe only its part before the first one ("can't" -> "can",
         * the split [CursorWord] makes), since the letters typed right after an apostrophe are glued to
         * the word and never journaled. Used for both the text and the journal's entries, so the two
         * stay in one form; a hyphen splits words as typing does ("кто-то" -> "кто", "то").
         */
        internal fun journaledTokens(text: String): List<String> = JOURNALED.findAll(text).map { it.groupValues[1].lowercase() }.toList()

        /** [text] has an upper-case or title-case letter. */
        internal fun hasCapital(text: String): Boolean = text.any { it.isUpperCase() || it.isTitleCase() }

        /**
         * The words of [text], each with the context the keyboard would have passed to the corrector
         * when it was typed: [BigramModel.START] after a sentence end, null after a comma or a symbol.
         */
        internal fun tokensWithContext(text: String, last: Int = Int.MAX_VALUE, lower: (String, Int) -> String = PLAIN_LOWER): List<Pair<String, String?>> {
            val words = WORD.findAll(text).toList()
            return words.indices.toList().takeLast(last).map { i ->
                val m = words[i]
                val from = maxOf(0, m.range.first - CONTEXT_WINDOW)
                val previous = AutocorrectSession.previousWordOf(text.substring(from, m.range.first), atFieldStart = from == 0)
                val before = words.getOrNull(i - 1)?.takeIf { it.value == previous }?.range?.first ?: NOWHERE
                lower(m.value, m.range.first) to previous?.let { if (it == BigramModel.START) it else lower(it, before) }
            }
        }

        /** Longest common subsequence of the two token lists: pairs of matching indexes, in order. */
        internal fun align(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
            val n = a.size
            val m = b.size
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
            val out = ArrayList<Pair<Int, Int>>()
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    a[i] == b[j] -> { out += i to j; i++; j++ }
                    dp[i + 1][j] >= dp[i][j + 1] -> i++
                    else -> j++
                }
            }
            return out
        }

        /**
         * Typed tokens and final tokens that sit in the same gap between matches, the same number on
         * both sides: each typed token was replaced by the final token at the same place in the gap.
         * Before the first match, older text may precede the typed words, so only the final tokens
         * right before the match count.
         */
        internal fun replacements(matches: List<Pair<Int, Int>>, typedCount: Int, finalCount: Int): List<Pair<Int, Int>> {
            val out = ArrayList<Pair<Int, Int>>()
            val anchors = listOf(-1 to -1) + matches + listOf(typedCount to finalCount)
            for (k in 0 until anchors.size - 1) {
                val (ta, fa) = anchors[k]
                val (tb, fb) = anchors[k + 1]
                val typedGap = tb - ta - 1
                if (typedGap <= 0 || typedGap > MAX_GAP) continue
                val finalGap = fb - fa - 1
                when {
                    finalGap == typedGap -> for (x in 0 until typedGap) out += (ta + 1 + x) to (fa + 1 + x)
                    k == 0 && finalGap > typedGap -> for (x in 0 until typedGap) out += (ta + 1 + x) to (fb - typedGap + x)
                }
            }
            return out
        }

        /** Close enough to be the same word with a typo: 1 edit for short words, 2 or 3 for longer ones. */
        internal fun isClose(a: String, b: String): Boolean {
            val limit = when (maxOf(a.length, b.length)) {
                in 0..3 -> 1
                in 4..7 -> 2
                else -> 3
            }
            return a != b && editDistance(a, b) <= limit
        }

        /** Optimal-string-alignment distance (insert, delete, substitute, swap neighbours). */
        internal fun editDistance(a: String, b: String): Int {
            val d = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) d[i][0] = i
            for (j in 0..b.length) d[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
                d[i][j] = v
            }
            return d[a.length][b.length]
        }
    }
}
