package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.ArabicLetters
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.ElidedPart
import com.github.dm17ryk.smartaikeyboard.engine.EmojiSearch
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.engine.LearnRule
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.SharedLetters
import com.github.dm17ryk.smartaikeyboard.debug.AddressToken
import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.correctBehind
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import com.github.dm17ryk.smartaikeyboard.engine.WordMarks
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.layout.Accents
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import java.lang.Character.UnicodeScript

/** The editor the keyboard types into (an InputConnection in the app, a fake in tests). */
interface TextTarget {
    /** Show [text] as the word being typed (underlined, still replaceable). */
    fun setComposing(text: CharSequence)
    /** Insert [text], replacing the word being typed if there is one. */
    fun commit(text: CharSequence)
    fun finishComposing()
    fun deleteBefore(count: Int)
    fun textBefore(count: Int): CharSequence?
    /** Up to [count] characters after the cursor; null when the editor cannot tell. */
    fun textAfter(count: Int): CharSequence? = null
    /** Whether text is selected now, read from the editor itself, not from its last selection report. */
    fun hasSelection(): Boolean = false
    /**
     * Whether the editor shows text selected right now, read only where [composeBefore] would read the
     * field anyway: called once a word was found to pick up, and the [composeBefore] that follows uses
     * the same read. False when the editor does not say; true when the read was cut as the editor stopped
     * answering in time (#782, #838): text may be selected then.
     */
    fun selectedNow(): Boolean = false
    /**
     * Whether text is selected now, as the editor says in the read of the text before the cursor the key
     * makes anyway (#838); null when it is not known so: no read is added for it.
     */
    fun selectionShown(): Boolean? = null
    /** Where the keyboard's own edits left the cursor, no read made for it; null when that is not known. */
    fun cursorKept(): Int? = null
    /**
     * Where the editor says its cursor is right now; null when it does not say or text is selected. Read only once a
     * word was found to pick up, as [selectedNow]: the [composeBefore] that follows uses the same read.
     */
    fun cursorNow(): Int? = null
    /**
     * Replace the [count] characters before the cursor with [text] shown as the word being typed:
     * a word already in the field becomes composing text again. Nothing is composing when called.
     */
    fun composeBefore(count: Int, text: CharSequence) {
        deleteBefore(count)
        setComposing(text)
    }
}

/**
 * Typing logic between key presses and the editor, free of Android types.
 *
 * - Letters build the current word as composing text.
 * - Space and punctuation finish the word; the space may auto-correct it.
 * - A comma (and a period, if chosen) typed right after a word gets a space when the next letter
 *   comes, and a picked suggestion a space after it, as [autoSpace] says (#40).
 * - An accidental space inside a word ("пр ивет") is undone when the next word finishes, and a
 *   space or a dash typed for a hyphen ("кто то", "кто–то") becomes the dictionary's hyphen.
 * - The word before the one just finished is read again with the word after it ("th" + "violin" ->
 *   "the violin", [recheckBefore], #495): changed as a correction is, or the change offered on the strip.
 * - Backspace right after an auto-correction restores what was typed; the word is remembered once
 *   the user keeps it, if an earlier message confirmed it ([LearnRule], #89). A correction that came by
 *   itself is given back so only after [UNSEEN_MS]: a Backspace before that only deletes (#1056).
 * - A letter or Backspace right at the end of a word already in the field picks the whole word up
 *   again, so it is suggested for and corrected like a typed word.
 * - The word before the current one (read from the editor) is passed to the corrector as context.
 * - Letters right after a colon that starts a word (":rose") are an emoji code (#42): they are
 *   searched for emoji instead, and never corrected or learned.
 * - An emoticon ("xD", ":D", ":)") is never corrected or glued to the word before it, and [swap]
 *   puts an emoji the user tapped in its place, or a text form in place of an emoji (#288).
 * - A word typed across a language switch is committed in one alphabet when look-alike letters
 *   allow it ("shооt" with Cyrillic "о" -> "shoot", see [ScriptNormalizer], #245).
 */
class AutocorrectSession(
    private val target: TextTarget,
    private val currentCorrector: () -> Corrector?,
) {
    /**
     * The language the word being typed, or the one just finished, was typed in, when the keys are in another
     * one by now ([languageSwitched], #964): its [lang], the alphabet of its keys, and its corrector, asked for
     * each time and never kept (it holds a whole dictionary, which may go when memory is short, #625).
     */
    private class TypedIn(val lang: String, val script: UnicodeScript?, val corrector: () -> Corrector?)

    private var typedIn: TypedIn? = null

    /**
     * The languages that are on, seen from the page on the screen, to tell the language of each word (#978); null
     * with one language, or when they are not known: every word then is in the language of the keys.
     */
    var languages: () -> WordLanguage? = { null }

    /** The languages with the letters of this page whose words are at hand (#980); null with fewer than two: the page's corrector answers alone. */
    var shared: () -> SharedLetters? = { null }

    /** The [reading] of the word that is being finished: the words before it are joined, split and read again by the language that leads there. */
    private var leading: SharedLetters.Reading? = null
    private fun mayPutIn(text: String, typed: List<String>) = leading?.mayPutIn(text, typed) != false

    /** [shared] after what stands [around] the word, to correct it with; null as there, and behind an elided part ("l'", #1051), which is of the page's language. [chosen]: see [pageChosen]. */
    fun reading(around: WordBefore, chosen: Boolean = pageChosen): SharedLetters.Reading? =
        if (typedIn != null || elided != null) null else shared()?.reading(around.word, around.cue, around.sentence, around.words, chosen, around.sentenceLangs)

    /** The corrector of a language while it is kept ready (#976): the user's words are added to the one of their own language (#979). */
    var correctorOf: (lang: String) -> Corrector? = { null }

    /**
     * The language of [word], at the cursor or just finished, when it is another one than that of the keys (#979): its
     * letters, the lists and the words before it tell ([WordLanguage.of]). Null: that of the keys, also when it is not clear.
     */
    fun languageOf(word: String): String? =
        languagesNow()?.let { l -> l.of(word, around.langs.firstOrNull { it != null })?.takeIf { it != l.page } }

    /** [languages] for the word being typed: not for one of another page than the one on the screen ([typedIn]). */
    private fun languagesNow(): WordLanguage? = if (typedIn == null) languages() else null

    /** The language the word was typed in while the keys are in another one ([languageSwitched]); null otherwise. */
    val typedInLanguage: String? get() = typedIn?.lang

    /** The corrector of the word being typed: the keys' language's, or that of the language it was typed in (#964). */
    fun corrector(): Corrector? = typedIn.let { if (it != null) it.corrector() else currentCorrector() }

    /** False in password, e-mail, URL and similar fields: type exactly what was pressed. */
    var correctionEnabled: Boolean = true

    /** False in private (incognito) fields: nothing typed there is learned or remembered. */
    var learningEnabled: Boolean = true
        set(value) {
            typedAgain.isPrivate = !value
            if (value && !field) typedAgain.dropPrivate() // what was typed privately holds nowhere else (#1230)
            field = value
            // What waits for the dictionary is still checked, but never learned, also when this is on again later (#1003).
            if (!value) waiting.forEach { it.learn = false }
            if (!value) typedAt = null
        }

    /**
     * False when the user turned autocorrect off: words are never replaced, suggestions still show. Also false
     * in a language without a word list (#965): nearly every word is new there, and would become one the user typed before.
     */
    var autoCorrectEnabled: Boolean = true
        get() = field && corrector()?.hasDictionary != false

    /**
     * The editor stopped answering in time (#782, ReadLimit): the reads of this key give null, which
     * says nothing about the text. The word is put in as typed, and nothing is changed by what was not read.
     */
    var readsCut: () -> Boolean = { false }

    /** Where a space is added by itself (#40): after a comma, a period, a picked suggestion. */
    var autoSpace: AutoSpace = AutoSpace()

    /**
     * A period was just typed after a word and gets its space with the next letter ([AutoSpace.afterPeriod]):
     * the next letter starts a sentence, though the editor does not show the space yet.
     */
    val spaceDueAfterPeriod: Boolean get() = spaceDue && dueMark == AutoSpace.PERIOD

    /**
     * The alphabet of the letters on the keys; null when unknown. A word in another alphabet is not
     * picked up again, and a tie between two alphabets in one word goes to this one (#245).
     */
    var script: UnicodeScript? = null

    /**
     * Why there is no corrector to check a word with, for the debug log ("loading" while the
     * language's dictionary loads, #245).
     */
    var whyNoCorrector: () -> String = { "noCorrector" }

    /** Receives every decision (debug mode): an event name and its fields. */
    var trace: (event: String, fields: List<Pair<String, Any?>>) -> Unit = { _, _ -> }

    /** Called whenever the word being typed changes (empty string = no word). */
    var onWordChanged: (String) -> Unit = {}

    /**
     * Every word the keyboard put into the editor, for learning from what the user keeps or fixes. A
     * word finished while the corrector loaded is reported once it is checked ([onCorrectorReady]).
     */
    var onCommitted: (CommittedWord) -> Unit = {}

    /** A word typed by hand ends, however it does, before anything else is told of it; [began]: the word of the field it was made from. */
    var onTyped: (typed: String, began: String?) -> Unit = { _, _ -> }

    /** Where a word typed now counts for My typing (#1179); null where nothing is counted. Asked once a word, as it begins. */
    var countsIn: () -> TypingCounts.Mark? = { null }

    /**
     * Where the word being typed, or the last one, was begun ([countsIn]); during [onCommitted] that of the word reported. It
     * goes with the word: another page, field or dictionary that comes before the word is done does not change it. Null for a word picked up again: its letters may be the keyboard's.
     */
    var typedAt: TypingCounts.Mark? = null
        private set

    /** The last word number given ([takeWordId]). */
    private var lastWordId = 0

    /**
     * The number of the next word put into the editor: its event logs it as `n`, and so do the
     * learner's events about it ([CommittedWord.id]), so a log without words still tells which word
     * they name (#336). A running count from 1 that starts again after [MAX_WORD_ID]: only a number,
     * no more than the count of word events in the log already says.
     */
    fun takeWordId(): Int {
        lastWordId = lastWordId % MAX_WORD_ID + 1
        return lastWordId
    }

    /**
     * The last auto-correction was undone and the user kept what it restored: [restored] is what
     * they had typed, [learned] the word this added to the user's words (null if none). [after]: how
     * many journal entries came after the correction's and stay as they are (the stray letter of #774).
     */
    var onUndone: (restored: String, learned: String?, after: Int) -> Unit = { _, _, _ -> }

    /** While [onUndone] runs: what was put back is a piece of a user name by the text before it, which teaches no word (#1229). */
    var undoneInName = false
        private set

    /** While [onUndone] runs: where the pieces of user names stand in the text it is told, whose words have lost the marks between them (#1266). */
    var undonePieces: List<IntRange> = emptyList()
        private set

    /** An undo or a pick added [String] to the words of the [Corrector], which had it not: taken back if it turns out a piece (#1229). */
    var onWordAdded: (Corrector, String) -> Unit = { _, _ -> }

    /**
     * Whether the user rejected the correction of typed to corrected in this field (FinalEditLearner.rejectedHere,
     * #410): Space then keeps the typed word, though the strip may still offer the correction.
     */
    var rejectedHere: (typed: String, corrected: String) -> Boolean = { _, _ -> false }

    /**
     * The correction of [typed] was undone and the word then edited or deleted (FinalEditLearner.takenBack, #1078): nothing is
     * learned from it, but typed so again in this field it stays.
     */
    var onTakenBack: (typed: String) -> Unit = {}

    /** Whether this word of the field was dictated (FinalEditLearner.wasDictated, #947): what the user makes of it is never saved. */
    var wasDictated: (word: String) -> Boolean = { false }

    /** The word being typed was dictated, or is made from a dictated word: its letters tell nothing of the keys touched (#947). */
    val madeFromDictated: Boolean get() = pickedUp?.let(wasDictated) == true

    /** The same of the correction whose undo put [restored] back, [after] journal entries ago ([onUndone]). */
    var undoneWasDictated: (restored: String, after: Int) -> Boolean = { _, _ -> false }

    /**
     * What Backspace right after an edit puts back. [swap]: the edit was an emoticon and its emoji
     * swapped (#288), not a correction: its undo is logged with these fields and nothing is learned.
     * [whole]: what the toolbar's Undo takes back instead, when a late check (#285) changed a word
     * before the last: all the words from that one on, put back as typed (#381). [byBackspace]: false
     * when only [whole] is to be taken back (the last word was not changed), so Backspace deletes as
     * it always does. [tail]: the mark that ended the edit's words and made it ("of the violin." after
     * a re-check, #495), after both [committed] and [original]: put back with them, never learned.
     * [entriesAfter]: not null for a correction that came back after a stray letter ([strayLetter], #774):
     * how many journal entries came after its own (the letter's, 0 or 1), which an undo kept leaves as they are.
     * [journaled]: of a late correction, the words of [original] that have a journal entry, a space between them and
     * none of the marks around them. A word never checked for its marks (#994) or typed where nothing is learned has
     * none. Only these entries are taken back, and none when it is empty. [lastJournaled]: the last word has one (#1003).
     * [unasked]: when ([clock]) a correction came by itself, of a word the user had already left: a late check
     * once the corrector came, or the word before the last read again. Null for one the user's key made of its own word.
     */
    private data class Undo(
        val committed: String,
        val original: String,
        val learnWord: String?,
        /** The word a split by the next word took apart (#414): once taken back it is not split again in this field. */
        val unsplit: String? = null,
        val swap: List<Pair<String, Any?>>? = null,
        val whole: Undo? = null,
        val byBackspace: Boolean = true,
        val tail: String = "",
        val entriesAfter: Int? = null,
        val journaled: String? = null,
        val lastJournaled: Boolean = true,
        val unasked: Long? = null,
        /** Of a word behind an elided part, which has no journal entry ([undoneBehind], #1051). */
        val behind: Boolean = false,
        /** Of a prefix put right ([fixPrefix], #1168): what [prefixesKept] gets once it is taken back. */
        val prefix: List<String> = emptyList(),
        /** What Backspace takes back while it is too soon for this one ([unasked]): the correction the user's key made of its own word. */
        val own: Undo? = null,
    )

    /** The undo of a re-check the last word just made (#495), until the mark that ended it is in ([onSeparator]). */
    private var recheckMade: Undo? = null

    /**
     * Text an undo put back, waiting to be kept (learned) or edited (not): right before the cursor, or, with
     * [entriesAfter] ([Undo.entriesAfter]), before the stray letter and the mark after it, which a letter
     * typed next does not edit: it keeps the undo (#774). [journaled]: its words that have a journal entry
     * ([Undo.journaled]); [lastJournaled]: the last one has.
     */
    private data class Restored(
        val text: String, val learnWord: String?, val entriesAfter: Int? = null, val journaled: String = text, val lastJournaled: Boolean = true,
        val inName: Boolean = false,
        /** Where the pieces of names stand in [journaled] ([undonePieces]). */
        val pieces: List<IntRange> = emptyList(),
    )
    private var restored: Restored? = null
    /**
     * The word being typed was picked up from text an undo had just restored: once committed, it
     * takes the undone correction's place in the journal.
     */
    private var replacesUndone = false

    /**
     * A finished word followed by exactly one space: what was typed (in one alphabet, as checked) and
     * what ended up in the editor. [asTyped]: the very letters typed, in the alphabets they were typed
     * in, which an undo of its correction puts back (#381). [late]: it was finished while the corrector
     * loaded, and waits to be checked ([checkLate], #285). [spaceTouch]: where the space press after it
     * landed on the space bar, null when not known; kept for the merge (#304), which does not use it yet.
     * [identifier]: it was glued to an identifier before it ("user_какты"), so it is never split (#190).
     * [entryStart]: the words before it in its journal entry, when it ends one that holds more than it
     * (the word after a split, #190): a split or merge of it takes that whole entry's place, so it keeps them.
     * For the re-check by the word after it (#495, [recheckBefore]): [result], what the corrector gave
     * for it after the word [scoredAfter], or after [said] when that is in another language (#978); [touches] and [id], its journal entry's; [locked], the user
     * typed it back (picked it up again, or over an undone correction), so it is never changed or offered.
     */
    private data class Previous(
        val typed: String,
        val committed: String,
        val late: Late? = null,
        val asTyped: String = typed,
        val spaceTouch: Touch? = null,
        val identifier: Boolean = false,
        val entryStart: EntryStart? = null,
        val result: Corrector.Result? = null,
        val scoredAfter: String? = null,
        val touches: List<Touch?>? = null,
        val id: Int = 0,
        val locked: Boolean = false,
        /** Its capital, if any, is not one the user's Shift typed (#414). */
        val keyboardCapital: Boolean = false,
        val said: String? = null,
        /** Of several languages with the same letters, the one that answered for the word (#980). */
        val lang: String? = null,
    ) {
        /** The word this one is read after when [before] stands before it: the last word of its own language, as when it was finished. */
        fun readAfter(before: String?): String? = if (said != null && before == scoredAfter) said else before
    }

    /**
     * A reading of the word before the last one that the word after it speaks for, not by enough to put
     * it in (#495): offered on the strip until the next key. [earlier] is that word as the text has it,
     * [after] the text from it to the cursor (the space, the last word and what ended it); [typed],
     * [touches] and [of] are the earlier word's as journaled; [last], the last word's journal entry.
     */
    private data class RecheckOffer(
        val earlier: String,
        val fix: String,
        val after: String,
        val typed: String,
        val touches: List<Touch?>?,
        val of: Int,
        val last: CommittedWord?,
        val fields: List<Pair<String, Any?>>,
        val startOfSentence: Boolean = false,
        /** The language [fix] is in, when the word was typed on the wrong letters ([offerOtherLetters]). */
        val letters: String? = null,
        /** Only the prefix before the word is another one ([PrefixSlip]): the word's own journal entry stays. */
        val prefix: Boolean = false,
    )
    private var recheckOffer: RecheckOffer? = null

    /**
     * A single letter and a hyphen left before a word of another script, [typed] ("נ-"), with a letter that is no
     * prefix of its language: [meant] is what it was meant to be ("ה-"), put in or offered once the word is
     * finished (#1168). [clear]: it may go in by itself.
     */
    private class PrefixSlip(val typed: String, val meant: String, val clear: Boolean)
    private var prefixSlip: PrefixSlip? = null
    /** The prefixes the user took back in this field, each with its word as typed and as put in, in lower case ("נ-update"): put in no more. */
    private val prefixesKept = HashSet<String>()

    /** The words, in lower case, whose split by the next word was taken back in this field (#414). */
    private val unsplitHere = HashSet<String>()
    /** The prefixes put right in this field, as [prefixesKept] has them, to the text before each: deleted and typed again there, it was meant (#918). */
    private val prefixesMade = HashMap<String, String>()

    /**
     * The [PrefixSlip] of the word being typed, before a letter of the page just switched to, [next], ends it. Only
     * inside a line, after a word, a number or a comma: at the start of one, or after a colon, a letter and a
     * hyphen may mark an item of a list ("א-", "ג-"). A letter that numbers items is only offered anywhere.
     */
    private fun prefixSlipBefore(next: String): PrefixSlip? {
        val typed = currentWord
        if (!correctionEnabled || typed.length != 2 || typed[1] != '-' || attached || beforeLetters || inAddress || inIdentifier) return null
        if (next.firstOrNull()?.let(::isLatin) != true) return null
        val meant = typedIn?.corrector()?.prefixMeant(typed[0], touches.firstOrNull()) ?: return null
        val before = target.textBefore(typed.length + 2)?.toString() ?: return null
        if (before.length != typed.length + 2 || !before.endsWith(" $typed") || !(before[0].isLetterOrDigit() || before[0] == ',')) return null
        return PrefixSlip(typed, "${meant.prefix}-", meant.clear && typed[0] !in LIST_LETTERS)
    }

    /**
     * The word after the prefix of [slip] is finished, with [trailing] put in after it and [mark] still to come: the prefix
     * is put right now, or, while words wait for the corrector, after their check ([checkLate]), so one undo has both.
     */
    private fun settlePrefix(slip: PrefixSlip, trailing: String, mark: String, id: Int) {
        val last = waiting.lastOrNull()
        if (last != null) last.prefix = WaitingPrefix(slip, trailing, mark) else fixPrefix(slip, trailing, "", id)
        // The strip asked for its words before: now it may offer the prefix.
        if (recheckOffer != null) onWordChanged("")
    }

    /**
     * Puts the prefix meant in place of the wrong one of [slip], before the word that ends right before [trailing] and
     * [mark] at the cursor, or offers it: when it is not clear, or with autocorrect off. Backspace then takes back the prefix, the
     * word's own correction and [trailing]. The user had left the prefix before the word, so a Backspace too soon to have
     * seen it changed takes back the word's correction alone, or only deletes (#1056). Returns whether the text changed;
     * its length never does.
     */
    private fun fixPrefix(slip: PrefixSlip, trailing: String, mark: String, id: Int): Boolean {
        val end = trailing + mark
        val before = target.textBefore(CONTEXT_CHARS)?.toString()?.takeIf { it.endsWith(end) } ?: return false
        // The whole word, also one with an apostrophe, which was finished in two parts.
        val body = before.dropLast(end.length)
        val last = body.takeLastWhile { !it.isWhitespace() }
        // Corrected into two words ("alot" to "a lot"), it starts where its correction does (#1191).
        val fixedAt = undo?.takeIf { it.byBackspace && it.swap == null && it.committed.length > end.length && before.endsWith(it.committed) }
            ?.let { before.length - it.committed.length }
        val token = if (last.startsWith(slip.typed) || fixedAt == null) last
        else body.take(fixedAt).takeLastWhile { !it.isWhitespace() } + body.drop(fixedAt)
        val out = token.removePrefix(slip.typed)
        if (out == token || out.length < 2 || !out.all { isLatin(it) || it == '-' || it == ' ' || it in APOSTROPHES } || target.hasSelection()) return false
        // The correction of the word, or of its part before or behind an apostrophe.
        val own = undo?.takeIf { it.byBackspace && it.swap == null && it.committed.length > end.length && (out + end).endsWith(it.committed) }
        val back = if (own != null) (out + end).dropLast(own.committed.length) + own.original else out + mark
        val names = listOf(slip.typed + if (own != null) back else out, slip.typed + out).map { it.lowercase() }
        if (names.any { it in prefixesKept }) return false
        val shown = token + end
        val place = target.textBefore(CONTEXT_CHARS + shown.length)?.toString()?.dropLast(shown.length) ?: return false
        if (names.any { prefixesMade[it] == place }) {
            prefixesKept += names
            return false
        }
        val made = slip.clear && autoCorrectEnabled
        if (!made && (end != " " || recheckOffer != null)) return false
        trace("recheck", listOf("typed" to slip.typed, "committed" to slip.meant, "of" to id, "len" to slip.typed.length,
            "made" to made, "how" to if (made) "auto" else "offer"))
        if (!made) {
            recheckOffer = RecheckOffer(token, slip.meant + out, end, out, touches = null, of = id, last = null, fields = emptyList(), prefix = true)
            return false
        }
        target.deleteBefore(shown.length)
        target.commit(slip.meant + out + end)
        names.forEach { prefixesMade[it] = place }
        // The journal has the word alone, without its prefix; a word that was not corrected keeps its entry as it is.
        undo = Undo(slip.meant + out + end, slip.typed + back, learnWord = own?.learnWord, byBackspace = mark.isEmpty(),
            journaled = own?.let { it.journaled ?: it.original }.orEmpty(), lastJournaled = own?.lastJournaled == true,
            unasked = clock(), prefix = names, own = own?.takeIf { it.unasked == null })
        return true
    }
    /**
     * The word being typed began as a word already in the field, picked up again ([pickUpWord]): the
     * user typed it back, so the word after it never re-checks it (#495). That word, as the field had it
     * ([CommittedWord.pickedUp]); null when the word being typed is a new one.
     */
    private var pickedUp: String? = null

    /** As [pickedUp], of the word begun last, also once it is finished: what the log tells of it asks for this ([UnseenText]). */
    var began: String? = null
        private set

    /**
     * The first letter of the word being typed got its capital from auto caps, not from the user's
     * Shift, at the start of a sentence (#605); a word picked up again has no such letter. A field
     * that capitalises every word (CAP_WORDS) gets one after "e.g. " too, where no sentence starts:
     * that capital does not count. See [Corrector.correct].
     */
    var autoCapital = false
        private set

    /**
     * The first letter of the word being typed is a capital the user's own Shift put in (#743): not
     * one auto caps gave it (for a sentence, or for every word of a field that asks for that), and not
     * a word picked up again, whose capital's source is not known, unless it is the word just finished
     * with such a capital ([ownCapitalWord]). Caps Lock types all the letters in
     * capitals: such a word is an acronym to the corrector, never this. See [Corrector.correct].
     */
    var ownCapital = false
        private set

    /**
     * The word just finished, as put in, when the user's own Shift typed its first letter ([ownCapital])
     * and that letter is still its first: picked up again by Backspace ("Юля", Backspace twice, "я"), all
     * of it or the start of it, it keeps that capital (#743). Any other word, pick or move forgets it.
     */
    private var ownCapitalWord: String? = null

    /** Where the word being typed starts in the field, as the keyboard's edits left it; null when that is not known. */
    private var wordStart: Int? = null

    /**
     * The last word left or finished: its letters as [typed], [start] of it in the field and where each letter was
     * [touches]d. Picked up again there, the letters that did not change get their touches back ([touchesBack], #971).
     * A word [dropped] as typed (a report, a tap) also gets back who typed its capital ([autoCapital], [ownCapital]).
     */
    private class LeftWord(
        val typed: String, val start: Int, val touches: List<Touch?>, val dropped: Boolean, val autoCapital: Boolean, val ownCapital: Boolean,
    )
    private var leftWord: LeftWord? = null

    /** The word being typed ends here, before its letters are cleared ([leftWord]). */
    private fun noteLeft(dropped: Boolean) {
        val start = wordStart
        wordStart = null
        leftWord = if (start == null || touches.size != word.length) null
            else LeftWord(currentWord, start, touches.toList(), dropped, autoCapital, ownCapital)
    }

    /**
     * The touches of the letters of [existing], picked up right before the cursor (#971): those of [leftWord] when it
     * starts at the same place, for the letters from its start and from its end that are still the ones typed. Null for
     * every other letter: nothing is guessed.
     */
    private fun touchesBack(existing: String): List<Touch?> {
        val back = arrayOfNulls<Touch>(existing.length)
        val left = leftWord ?: return back.asList()
        val same = existing.commonPrefixWith(left.typed, ignoreCase = true).length
        val fromEnd = minOf(existing.commonSuffixWith(left.typed, ignoreCase = true).length, minOf(existing.length, left.typed.length) - same)
        // The place is asked for only where there is something to give back.
        if (same + fromEnd == 0 || target.cursorNow()?.minus(existing.length) != left.start) return back.asList()
        for (i in 0 until same) back[i] = left.touches[i]
        for (i in 1..fromEnd) back[existing.length - i] = left.touches[left.typed.length - i]
        if (left.dropped && same > 0) {
            autoCapital = left.autoCapital
            ownCapital = left.ownCapital
        }
        return back.asList()
    }

    /**
     * Text the user did not type is going in (a paste, dictated words), or the field was emptied (the app sent it): letters found
     * where the last word stood are not the ones typed there, so they get no touches of it (#1006).
     */
    fun forgetLeftWord() {
        leftWord = null
    }

    /** A word left or finished may still get its touches back ([forgetLeftWord]). */
    val hasLeftWord: Boolean get() = leftWord != null

    /** What was done to a prefix in this field is still known ([forgetPrefixes]). */
    val remembersPrefixes: Boolean get() = prefixesKept.isNotEmpty() || prefixesMade.isNotEmpty()

    /** The app emptied the field (its Send): a prefix in the next message is not one the user typed again (#1191). */
    fun forgetPrefixes() {
        prefixesKept.clear()
        prefixesMade.clear()
    }

    /** Another field: a word at the same place there is another word. */
    fun fieldStarted() {
        leftWord = null
        wordStart = null
        undoneBehind.clear()
        unsplitHere.clear()
        forgetPrefixes()
        typedAgain.fieldStarted()
    }

    /** A field of [app] starts: what was typed again holds in it only when it is the app it was typed in (#1230). */
    fun fieldOf(app: String?) = typedAgain.fieldOf(app)

    /** The app restarted the field: [reset], but a correction the user is deleting to type its word again is still known (#1230). */
    fun restarted() {
        val read = typedAgain.carriesOver
        typedAgain.restarted(currentWord, if (read) target.textBefore(ADDRESS_LOOKBACK)?.toString() else null, if (read) target.textAfter(1)?.toString() else null)
        leaveWord()
    }

    /** The field holds something beside the cursor. */
    /** The text before the place of a word [length] long that ends at the cursor ([TypedAgain.PLACE]). */
    private fun placeBefore(length: Int): String? = target.textBefore(TypedAgain.PLACE + length)?.dropLast(length)?.toString()

    private fun otherText(): Boolean = target.textBefore(1)?.isNotEmpty() == true || target.textAfter(1)?.isNotEmpty() == true

    /** Something typed again may still be carried over, so an emptied field is worth telling of ([fieldEmptied]). */
    val carriesOver: Boolean get() = typedAgain.carriesOver

    /** The app emptied the field (its Send): what was being typed again went with it (#1230). */
    fun fieldEmptied() = typedAgain.end()
    /**
     * Whether a sentence starts at the cursor as auto caps asked for sentences sees it
     * ([sentenceStartsAfter]): not after "e.g. " or "Wait... ", whatever the field asks for.
     */
    private fun sentenceStartsAtCursor(): Boolean {
        val before = target.textBefore(CONTEXT_CHARS)?.toString() ?: return false
        return sentenceStartsAfter(before, before.length < CONTEXT_CHARS) == true
    }

    /** The words of a journal entry before its last word: as typed and as put in (see [Previous.entryStart]). */
    private data class EntryStart(val typed: String, val committed: String, val startOfSentence: Boolean = false)

    /**
     * What a word finished without a corrector is checked with once one is there (#285). [identifier]:
     * it was part of an identifier, so it is never written as a name ([inIdentifier], #370). [cue]:
     * the word a name was read after ([WordBefore.cue], #643). [mark]: what ended it, for a short form ([Unread]).
     */
    private class Late(
        val context: String?,
        val cue: String?,
        val touches: List<Touch?>,
        val id: Int,
        val identifier: Boolean,
        val autoCapital: Boolean,
        val ownCapital: Boolean,
        val pickedUp: String?,
        val mark: String,
        /** [WordBefore.words], and whether the page was chosen for it ([pageChosen]): they tell its language once the lists are there (#978). */
        val before: List<String>,
        val chosen: Boolean,
    ) {
        val unread: Unread get() = Unread(mark, ownCapital, identifier, before, chosen, context)
    }

    /**
     * A word finished while the corrector loaded ([Previous.late]), or after one that was, not checked yet
     * (#641). [entry]: a word put in after one that waits (a pick, a part of an address) is reported for learning
     * after it, in the text's order. [learn]: false once the field was private, in between too ([learningEnabled]).
     * [around]: what stood before it, which tells its language ([languageOf], #979). [typedAt]: where it was typed (#1179).
     */
    private class Waiting(val word: Previous, val entry: CommittedWord?, var learn: Boolean, val around: WordBefore, val typedAt: TypingCounts.Mark?) {
        /** The wrong prefix before the word (#1168): put right after the check, if no word was typed after it, so one undo has both. */
        var prefix: WaitingPrefix? = null
    }

    /** A wrong prefix whose word waits for its check, and what ended the word ([settlePrefix]). */
    private class WaitingPrefix(val slip: PrefixSlip, val trailing: String, val mark: String)

    /** The words to check once the corrector is there ([checkLate]), in the order typed; at most [MAX_WAITING]. */
    private var waiting: List<Waiting> = emptyList()

    private val word = StringBuilder()
    /** Where each letter of [word] was touched; null for letters that came without a touch. */
    private val touches = ArrayList<Touch?>()
    /** Up to two previous words, each followed by exactly one space, with nothing else typed since. */
    private var previousWords: List<Previous> = emptyList()
    private var undo: Undo? = null

    /**
     * True while the late check (#285) writes its corrections into the editor, whichever way it was
     * reached (the corrector came, or a word was finished once it was there): its edits are a step of
     * their own, never the key's under way. For the tests that follow each edit (#381).
     */
    var writingLate = false
        private set

    /** The time in ms, for how long ago a correction came by itself ([Undo.unasked]). A test moves its own. */
    var clock: () -> Long = { System.nanoTime() / NANOS_PER_MS }

    /** The word [finishWord] just committed, what was typed and what went in; null when it committed none so. */
    private var lastFinished: Previous? = null

    /**
     * The word finished right before a wrong dash just typed ("кое–"), while the next word is typed: a
     * join of the two puts it back as typed ([joinWrongDash], #381). Gone at any other key or move.
     */
    private var wordBeforeDash: Previous? = null

    /**
     * A word finished by an apostrophe, whose correction waits for the rest of the word: "o'm" is
     * "i'm", but "o'clock" and "y'all" are words of their own (see [finishContraction]). Also a word
     * ended by a plain quote, put back as typed if a letter follows ([restoreBeforeInnerQuote]).
     */
    private class Head(val typed: String, val corrected: String, val apostrophe: String, val asTyped: String = typed, val startOfSentence: Boolean = false)
    private var head: Head? = null

    /**
     * A word just corrected and ended by a period or a colon ("i" -> "I.", "nmae" -> "name."), until
     * the next key: a letter, digit or identifier character right after the period, or a slash right
     * after the colon, makes the text an abbreviation, an address or a link ("i.e.", "youtube.com",
     * "nmae.x@host", "htpp://"), and the word goes back to what was typed ([restoreBeforeMark], #370,
     * #411). So do words just joined at a period ("не т" -> "нет.", "at e" -> "ate."): "не т.е." and
     * "at e.g." are an abbreviation after a word (#377). [typed]: the text put back. [mark]: the period
     * or colon. [id]: its `word` or `merge` event's `n`. [journal]: what the learner's journal then
     * holds in place of the correction's entry: the word as typed, or each word of the text put back.
     * [entry]: the correction's own entry, which the journal holds again when the correction comes back
     * ([KeptAtMark], #774).
     */
    private class CorrectedAtMark(
        val typed: String,
        val committed: String,
        val mark: String,
        val id: Int,
        val entry: CommittedWord,
        val journal: List<CommittedWord> = listOf(CommittedWord(typed, typed, corrected = false, touches = null, replaces = 1, id = id)),
    )
    private var correctedAtMark: CorrectedAtMark? = null

    /**
     * A word corrected at its period and put back as typed because a letter came right after the period
     * ([restoreBeforeMark]), while the word after the period is still being typed, nothing else between
     * (#774): "зачем." + "ю" is "щачем.ю". The correction comes back ([correctionBack]) when that word is
     * deleted back to the period, or ends as one stray Cyrillic or Hebrew letter ([strayLetter]): no
     * address or file name is that. Any other key, a move, a tap, a pick or another field ends it.
     * [at]: the correction. [undo]: what an undo took back right before the letter came.
     */
    private class KeptAtMark(val at: CorrectedAtMark, val undo: Undo?)
    private var keptAtMark: KeptAtMark? = null

    /** The entry [finishWord] just gave the learner's journal for the word it finished; null when it gave none. */
    private var lastEntry: CommittedWord? = null

    /**
     * The word being typed is glued to the text before it as part of an identifier, a user name, an
     * address or a path ("visit.|london", "www.|paris", "123|paris", "user_|paris", "@|paris",
     * "photos/|paris"): never written as a proper noun (#370). See [gluedToIdentifier].
     */
    private var inIdentifier = false

    /**
     * The word being typed is inside an e-mail address or a link: the text glued before it, up to the
     * last space, has an "@", a "://" or a period between letters ("name.|part", "x@|gmail",
     * "http://|host", "www.|site"). Such a word is never corrected (#411). See [isAddressHead].
     */
    private var inAddress = false
    /**
     * Of [inAddress], the word being typed is in an e-mail address: the text glued before it is one by the debug log's rule
     * ([AddressToken.isAddress]: "anna@|site", not "@|name", "www.|site" or "e.|g"). Its `word` event carries the log's address
     * flag, which tells the keyboard the field holds an address (#742).
     */
    private var inEmail = false
    /** The word being typed is in an e-mail address by the text before it ([inEmail]), whoever put that text there (#742). */
    val wordInEmail: Boolean get() = inEmail

    /**
     * Whether the text before the cursor, back to the white space, is an e-mail address ([AddressToken.isAddress]): a word begun
     * here goes on with it (#742). The read is the one the word's start makes ([headBefore]).
     */
    fun cursorInEmail(): Boolean = headBefore(0)?.let(AddressToken::isAddress) == true
    /**
     * The word being typed was begun while the editor's reads were cut (#782): what stands before it
     * ([inAddress], [attached], [inIdentifier]) was not read, so it goes in as typed.
     */
    private var begunUnread = false
    /**
     * The word being typed continues letters already in the editor ("an" + "ything"): only part of
     * the word is known, so it is neither corrected nor merged.
     */
    private var attached = false
    /**
     * The elided part of the language that the word being typed is [attached] to ("l'" of "l'homme", #1051): its letters
     * are a word to correct like any other. Null behind any other apostrophe ("didn't", "o'clock"). Like every word behind
     * an apostrophe it is not journaled (FinalEditLearner), nor joined with the words around it.
     */
    var elided: ElidedPart? = null
        private set
    /** The word being typed is only a part of one, which nothing can be told of. */
    private val fragment: Boolean get() = attached && elided == null
    /** The corrections behind an elided part that were undone in this field (#410): these words have no journal entry to tell. */
    private val undoneBehind = HashSet<Pair<String, String>>()

    /** The words typed again in place of their corrections (#918, #1230). */
    private val typedAgain = TypedAgain({ word.isNotEmpty() }) { typedAgainClock() }

    /** What the minutes of a word typed again are counted by (#1230): the keyboard's clock goes on in deep sleep. */
    var typedAgainClock: () -> Long = { clock() }
    /** The word being typed is all there is, by the text around it: no part of an address, an identifier or a longer word (#908). */
    val wordStandsAlone: Boolean get() = !inAddress && !inIdentifier && !attached && !beforeLetters && !begunUnread
    /**
     * The word being typed went in right before letters already in the editor, the cursor put in front
     * of a word ("|ривет" + "п"): only part of a word, so it is not journaled when the cursor leaves it
     * ([reset], #475). A space or punctuation typed after it makes it a word of its own.
     */
    private var beforeLetters = false
    /**
     * A comma (or ; ! ?), or a period when [AutoSpace.afterPeriod] is on, was just typed right after a
     * word: a letter now gets a space first. [dueMark]: that mark.
     */
    private var spaceDue = false
    private var dueMark = ""
    /**
     * A short form with its period ("кв.", #795) was just picked: a period typed right after it is that
     * period, already written, and goes nowhere ("кв. ." never). Only while the text before the cursor
     * still ends in the pick ([pickedText]): a period typed elsewhere after a tap, a cursor key, an emoji
     * or in an emptied field is a period.
     */
    private var periodPicked = false
    /** What the last pick wrote: the suggestion and the space after it. */
    private var pickedText = ""
    /**
     * Spaces the colon or semicolon just typed ([gluedMark]) took from before it ("итак :" -> "итак:").
     * A letter right after a colon gives them back: "итак :rose" is an emoji code (#42), not
     * "итак:rose". So does whatever makes the mark the start of an emoticon (#288): "ok :)", "ok ;-)".
     */
    private var colonTook = 0
    private var gluedMark = ""
    /**
     * The word being typed is an emoji code, as seen the last time it changed with the cursor still
     * after it. [reset] runs after the cursor has moved, when the editor can no longer tell.
     */
    private var typingCode = false
    /** Likewise: the word being typed ends an emoticon ("xD", #288), so [reset] does not learn it either. */
    private var typingSmiley = false

    /** Notes what the word being typed is ([typingCode], [typingSmiley]) while the cursor is still after it. */
    private fun noteWordKind() {
        typingCode = emojiCodeAt() != null
        typingSmiley = correctionEnabled && typingEmoticon()
    }

    val currentWord: String get() = word.toString()

    /** The word being typed continues letters already in the editor: [currentWord] is only part of it. */
    val continuesText: Boolean get() = word.isNotEmpty() && attached

    /** A copy of where each letter of the current word was touched (the corrector's input with it). */
    fun currentTouches(): List<Touch?> = touches.toList()

    /**
     * True while the keyboard relies on the cursor staying where it left it: a backspace may still
     * undo the last correction, or the next word may still be merged with the previous ones.
     */
    val hasPendingEdit: Boolean get() =
        undo != null || previousWords.isNotEmpty() || waiting.isNotEmpty() || spaceDue || head != null || restored != null || colonTook > 0 ||
            recheckOffer != null || prefixSlip != null

    /**
     * The fix offered for the word before the last one (#495): that word as the text has it, and the
     * word offered for it. Null when there is none; any key, move or pick ends it.
     */
    val recheckOffered: Pair<String, String>? get() = recheckOffer?.takeIf { word.isEmpty() }?.let { it.earlier to it.fix }

    /** The language of the word in [recheckOffered], when that is the last word typed, on the wrong letters (#982). */
    val offeredLetters: String? get() = recheckOffer?.takeIf { word.isEmpty() }?.letters

    /**
     * The word [typed], just finished with a space, was typed on the wrong letters and meant [meant] in the
     * language [lang] (#982): it is offered as the fix of an earlier word is ([recheckOffered]), and ends as that
     * does. Space changed nothing for it. False, with nothing offered, when another fix is, or the word is not
     * the last one in the text any more, or the cursor moved since [moves] ([cursorMoves]) was read, at that space.
     */
    fun offerOtherLetters(typed: String, meant: String, lang: String, moves: Int = cursorMoves): Boolean {
        val last = lastFinished ?: return false
        if (moves != cursorMoves) return false
        if (word.isNotEmpty() || recheckOffer != null || last.asTyped != typed || target.hasSelection()) return false
        val offer = RecheckOffer(last.committed, meant, " ", last.typed, touches = null, of = last.id, last = null, fields = emptyList(), letters = lang)
        if (!stands(offer)) return false
        recheckOffer = offer
        return true
    }

    /** Counts the times the cursor was moved: what was asked before a move is not for the word at the new place. */
    var cursorMoves = 0
        private set

    /** Whether the text before the cursor still is what [offer] is for, a word of its own. */
    private fun stands(offer: RecheckOffer): Boolean {
        val expected = offer.earlier + offer.after
        val before = target.textBefore(expected.length + 1)?.toString() ?: return false
        val glued = before.getOrNull(before.length - expected.length - 1)
        return before.endsWith(expected) && (glued == null || endsWord(glued))
    }

    /**
     * The fix offered for the word before the last one ([recheckOffered]) was tapped: it takes that word's
     * place, when the text from it to the cursor is still as the offer left it. Learned as a suggestion
     * picked for that word is, and the word is not re-checked again. False, with nothing changed, when
     * there is no offer, the text changed, or text is selected: the fix, committed, would replace the
     * selection too, though the editor has not reported it yet.
     */
    fun takeRecheckOffer(): Boolean {
        val o = recheckOffer ?: return false
        recheckOffer = null
        if (word.isNotEmpty() || target.hasSelection()) return false
        if (!stands(o)) return false
        keepRestored()
        correctedAtMark = null
        target.deleteBefore(o.earlier.length + o.after.length)
        target.commit(o.fix + o.after)
        if (!wasDictated(o.typed)) askedAgain(o.fix, o.letters)
        val id = takeWordId()
        if (o.prefix) {
            // The word after the prefix is in the journal as it is; a prefix teaches nothing (#1168).
            trace("recheck", listOf("typed" to o.earlier, "committed" to o.fix, "of" to o.of, "len" to o.earlier.length, "made" to true, "how" to "tap", "n" to id))
        } else if (o.letters != null) {
            // The letters typed were no word of this language: their entry goes, and nothing is learned (#908).
            commitJoined(
                CommittedWord(o.typed, o.fix, corrected = false, touches = null, replaces = if (waiting.isEmpty()) 1 else 0, id = id, dropped = true),
                parts = 1, Previous(o.typed, o.fix, asTyped = o.fix),
            )
        } else {
            trace("recheck", o.fields + listOf("made" to true, "how" to "tap", "n" to id))
            // In the journal, the pick takes the earlier word's place, with the last word's entry after it again.
            val replaces = if (o.last != null) 2 else 1
            onCommitted(CommittedWord(o.typed, o.fix, corrected = false, touches = o.touches, picked = true, replaces = replaces, id = id,
                startOfSentence = o.startOfSentence))
            o.last?.let(onCommitted)
        }
        previousWords = emptyList()
        undo = null
        head = null
        return true
    }

    /**
     * The letters of the emoji code being typed (":rose" -> "rose", #42), or null when the word being
     * typed is not one (see [EmojiSearch.codeBefore]). A code is never corrected or learned.
     */
    val emojiCode: String? get() = emojiCodeAt()?.query

    private fun emojiCodeAt(): EmojiSearch.Code? {
        if (word.isEmpty() || !correctionEnabled) return null
        val want = word.length + 2 // the colon and the character before it
        val before = target.textBefore(want) ?: return null
        val code = EmojiSearch.codeBefore(before, fieldStart = before.length < want) ?: return null
        return code.takeIf { it.query == currentWord }
    }

    /** The cursor moved away from where the keyboard left it: forget the undo and the previous words. */
    fun onCursorMoved() {
        typedAgain.end()
        cursorMoves++
        keepRestored()
        leaveWaiting()
        // "I." elsewhere in the text is not the word just corrected: a letter there must not restore it.
        correctedAtMark = null
        keptAtMark = null
        spaceDue = false
        periodPicked = false
        colonTook = 0
        undo = null
        head = null
        previousWords = emptyList()
        wordBeforeDash = null
        recheckOffer = null
        prefixSlip = null // a word typed elsewhere is not the one behind that prefix (#1191)
        // A word picked up after the move may be another one written the same way (#743 review).
        ownCapitalWord = null
        // Backspace no longer brings the ended word back: a word picked at the cursor is in the keys' language (#964).
        if (word.isEmpty()) typedIn = null
    }

    /**
     * The word before the one being typed, read from the editor: [BigramModel.START] after a sentence
     * end or at the start of the field, null when it cannot be told (digits, symbols, long words cut off).
     */
    fun contextWord(): String? = wordBefore().word

    /**
     * The word before the one being typed ([contextWord]) and the word a person's name is read after
     * ([cueWordOf], #643), from one read of the editor.
     */
    fun wordBefore(): WordBefore {
        val typed = currentWord
        val before = target.textBefore(CONTEXT_CHARS + typed.length)?.toString() ?: return WordBefore.NONE
        if (!before.endsWith(typed)) return WordBefore.NONE
        val atFieldStart = before.length < CONTEXT_CHARS + typed.length
        val text = before.substring(0, before.length - typed.length)
        return wordBefore(text, atFieldStart).also { around = it }
    }

    /** What stands before a word that [text] goes up to. */
    private fun wordBefore(text: String, atFieldStart: Boolean): WordBefore {
        val word = previousWordOf(text, atFieldStart)
        val languages = languagesNow()
        val sentence = if (languages != null) WordsBefore.of(text, atFieldStart) else emptyList()
        val said = languages?.let { WordsBefore.said(sentence, it) }
        val words = if (languages != null || corrector() == null) WordsBefore.all(text, atFieldStart) else emptyList()
        return WordBefore(word, word ?: cueWordOf(text, atFieldStart), said, languages?.ofAll(words).orEmpty(), words, sentence, languages?.ofAll(sentence).orEmpty())
    }

    /** [wordBefore] as last read: the text before the word being typed stays while it is typed. */
    private var around = WordBefore.NONE

    /** The page was switched since the last word: whoever switches looks at the page, so the next word is meant on it (#978). */
    private var pageChosen = false

    /** The language [typed], the word at the cursor, was meant in when it was typed on the wrong page ([WordLanguage.meantIn]). */
    private fun meantIn(typed: String, touches: List<Touch?>, before: WordBefore): String? =
        if (!pageChosen && !attached && before.langs.isNotEmpty()) languagesNow()?.meantIn(typed, touches, before.langs) else null

    /** The language with the same letters that the user taught [typed] to (#979): it stays as typed here too. */
    private fun taughtIn(typed: String): String? = if (attached) null else languagesNow()?.taughtIn(typed)

    /** [p] still waits for its check, and is of another language: typed on the wrong page (#978), or taught there (#979). */
    private fun waitsElsewhere(p: Previous): Boolean {
        val late = p.late?.takeIf { waiting.any { it.word === p } } ?: return false
        return languagesNow()?.let { late.unread.onWrongPage(it, p.asTyped, late.touches) || it.taughtIn(p.asTyped) != null } == true
    }

    /**
     * The word before the one being typed ([word], see [contextWord]) and the word a name cue is read from ([cue]).
     * [said]: the last word in the language of the keys, when [word] is in another one (#978); [langs]: the languages of
     * [words], the words before, the nearest first, also of an earlier sentence; [sentence]: only those of this one, with [sentenceLangs].
     */
    data class WordBefore(
        val word: String?, val cue: String?, val said: String? = null, val langs: List<String?> = emptyList(),
        val words: List<String> = emptyList(), val sentence: List<String> = emptyList(), val sentenceLangs: List<String?> = emptyList(),
    ) {
        companion object { val NONE = WordBefore(null, null) }
    }

    /** [autoCapital]: auto caps, not the user's Shift, capitalised [text] (see [autoCapital]). */
    fun onLetter(text: String, touch: Touch? = null, autoCapital: Boolean = false) {
        // Typed on after a language switch: what was typed before it stays as it is (#964, #245).
        if (typedIn != null && word.isNotEmpty()) {
            val slip = prefixSlipBefore(text)
            reset()
            prefixSlip = slip
        }
        // A letter after the stray letter's mark starts another word: the word put back stays (#774).
        if (restored?.entriesAfter != null) keepRestored()
        periodPicked = false
        // A period that gets its space (#40) ends a sentence: the letter is not glued to it, so the word
        // before it is no address to put back as typed.
        if (word.isEmpty()) keptAtMark = null
        if (word.isEmpty() && !spaceDue) restoreBeforeMark(text, letter = true)
        correctedAtMark = null
        undo = null
        recheckOffer = null
        // ";P" is a smiley, ";Peter" after "ok ;" is not: a letter unglues a semicolon only when it makes
        // a whole emoticon; a nose ("-" of ";-)") when it may start one.
        val mark = gluedMark + text
        val ungluing = gluedMark == ":" ||
            if (text.any { it.isLetter() }) Emoticons.isEmoticon(mark) else Emoticons.startsEmoticon(mark)
        if (ungluing && unglueMark()) spaceDue = false
        colonTook = 0
        if (spaceDue && word.isEmpty()) {
            target.commit(" ")
            trace("space_after_punct", emptyList())
        }
        spaceDue = false
        val fresh = word.isEmpty()
        val picked = if (fresh) pickUpWord() else 0
        if (fresh) typedAt = if (picked == 0) countsIn() else null
        if (fresh) begunUnread = readsCut()
        if (fresh && picked == 0) {
            this.autoCapital = autoCapital && sentenceStartsAtCursor()
            ownCapital = !autoCapital && text.firstOrNull()?.isUpperCase() == true
        }
        editRestored() // a letter typed onto restored text edits it: nothing is learned from the undo
        if (word.isEmpty()) {
            val inQuoted = text.firstOrNull()?.let { it in HEBREW_LETTERS } == true && afterInnerQuote()
            restoreBeforeInnerQuote(inQuoted)
            attached = target.textBefore(1)?.lastOrNull()?.let { isWordChar(it) || it in APOSTROPHES } == true || inQuoted
            elided = if (attached && !inQuoted) elidedBefore() else null
            if (attached) noWordAtMark()
        }
        word.append(text)
        repeat(text.length) { touches.add(if (text.length == 1) touch else null) }
        if (picked > 0) target.composeBefore(picked, word) else target.setComposing(word)
        wordStart = target.cursorKept()?.minus(word.length)
        noteWordKind()
        // Left unfinished ([reset]), it is learned by what stands before it: the cursor may be elsewhere by then (#979).
        if (fresh && learningEnabled && (corrector() == null || languagesNow() != null)) wordBefore()
        onWordChanged(currentWord)
    }

    /** The elided part right before the cursor ([elided]); null in a language that has none. */
    private fun elidedBefore(): ElidedPart? {
        val parts = corrector()?.elidedParts?.takeIf { it.isNotEmpty() } ?: return null
        val asked = CONTEXT_CHARS + ElidedPart.READ
        val before = target.textBefore(asked)?.toString() ?: return null
        val part = ElidedPart.endOf(before, atFieldStart = before.length < asked, parts) ?: return null
        return ElidedPart(part, previousWordOf(before.dropLast(part.length + 1), atFieldStart = before.length < asked))
    }

    /**
     * Whether the cursor is right after a plain quote that follows a Hebrew letter: a Hebrew letter typed there is
     * inside one word ("ק" + quote + "מ"), an abbreviation, and is never checked alone (#873).
     */
    private fun afterInnerQuote(): Boolean {
        val before = target.textBefore(2) ?: return false
        return before.length == 2 && before[1] == '"' && before[0] in HEBREW_LETTERS
    }

    /**
     * A letter right after a plain quote shows that the quote was inside a word ("הרמב" + quote + "ם", [inQuoted]):
     * the letters before it, corrected at the quote as if the word ended there, go back as typed. Corrected or
     * not, they were no word of their own, so they teach none (#873).
     */
    private fun restoreBeforeInnerQuote(inQuoted: Boolean) {
        val cut = head?.takeIf { it.apostrophe == "\"" } ?: return
        head = null
        val wrong = cut.corrected + cut.apostrophe
        if (!inQuoted || target.textBefore(wrong.length)?.toString() != wrong) return
        if (cut.corrected != cut.asTyped) {
            // Replaced where it stands, not deleted and typed again: in an editor that ignores deletes the word would be there twice.
            target.composeBefore(wrong.length, cut.asTyped + cut.apostrophe)
            target.finishComposing()
        }
        onCommitted(CommittedWord(cut.typed, cut.typed, corrected = false, touches = null, replaces = 1, id = takeWordId(),
            startOfSentence = cut.startOfSentence, shortForm = true))
        previousWords = emptyList()
    }

    /**
     * The letters of the word right before the cursor, when that whole word can be typed on: nothing
     * but whitespace or punctuation after the cursor, the word not cut off at the start of what the
     * editor returned, and no apostrophe or digit glued before it ("o'clock" is left to [head]).
     * A word with no letter of the keys' alphabet ([script]) stays where it is: the first key after a
     * language switch does not carry it into the new language (#245).
     */
    private fun wordAtCursor(textAfter: CharSequence?): String? {
        if (!correctionEnabled) return null
        val after = textAfter ?: return null // cannot tell: maybe the middle of a word
        if (after.isNotEmpty() && !endsWord(after[0])) return null
        val before = target.textBefore(MAX_PICKED_UP + 1)?.toString() ?: return null
        val letters = before.takeLastWhile(::isWordChar)
        if (letters.isEmpty() || letters.length > MAX_PICKED_UP) return null
        val glued = before.getOrNull(before.length - letters.length - 1)
        if (glued != null && (glued in APOSTROPHES || glued.isDigit())) return null
        if (!hasLetterOfScript(letters)) return null
        return letters
    }

    /** [text] has a letter of the keys' alphabet, or that alphabet is not known. */
    private fun hasLetterOfScript(text: String): Boolean {
        val keys = script ?: return true
        return text.any { it.isLetter() && UnicodeScript.of(it.code) == keys }
    }

    /**
     * The keys go from the language [from] to [to] (#964), called before [script] follows. The word being typed
     * stays open, to be checked in its own language, with [correctorOf] it, when Space, punctuation or Enter
     * ends it; back in that language it goes on as before. A letter typed first ends it as typed and goes on with
     * it in the new language (#245), so nothing changes at the switch. A word that cannot be checked then ends now.
     */
    fun languageSwitched(from: String, to: String, correctorOf: (String) -> Corrector?) {
        typedAgain.end()
        pageChosen = true
        val lang = typedIn?.lang ?: from
        if (!correctionEnabled || correctorOf(lang) == null) return reset()
        if (word.isEmpty()) {
            // The word just finished stays what it was in its own language: Backspace takes its fix back, and back on
            // its page the next word is joined with it, or read after it, as if nothing had happened (#978).
            val (words, fix, own) = Triple(previousWords, undo, typedIn)
            reset()
            previousWords = words
            undo = fix
            typedIn = own
            if (words.isEmpty() && fix == null) { typedIn = null; return }
        } else if (attached) return reset()
        typedIn = if (lang == to) null else typedIn ?: TypedIn(lang, script) { correctorOf(lang) }
    }

    /**
     * Text pasted right after the word being typed ends it with [mark], a space or punctuation (#964): it is
     * checked as before that key. The paste goes in after it, so Backspace then deletes from the paste.
     */
    fun endedByPaste(mark: String) {
        typedAgain.end()
        keepRestored()
        finishWord("", next = mark)
        reset()
    }

    /**
     * [word] as the corrector should see it: in one alphabet when look-alike letters allow it (#245).
     * A fragment ([continuesText]) is only part of a word, so it is left as it is.
     */
    fun unmixed(word: String): String = if (fragment) word else ScriptNormalizer.normalize(word, typedIn.let { if (it != null) it.script else script })

    /**
     * Starts the word being typed with the word right before the cursor ([wordAtCursor]); its letters
     * have no touches but those known from typing them there ([touchesBack]). Returns how many characters of the editor it took, 0 when there is none.
     * The caller turns them into composing text. Every word starts here, typed or picked up
     * (Backspace into a word), so this also sets [inIdentifier] and [inAddress] from the text before it.
     * [checkSelection]: none is picked up when the editor shows text selected ([TextTarget.selectedNow]).
     */
    private fun pickUpWord(checkSelection: Boolean = false, typing: Boolean = true): Int {
        if (typedIn != null) {
            // A new word, in the keys' language: it is not joined with the words before the switch (#964).
            typedIn = null
            previousWords = emptyList()
            wordBeforeDash = null
        }
        replacesUndone = false
        autoCapital = false
        ownCapital = false
        // Read once: whether a word is picked up, and whether the new one goes in before letters.
        val after = if (correctionEnabled) target.textAfter(1) else null
        beforeLetters = after?.firstOrNull()?.let(::isWordChar) == true
        val existing = wordAtCursor(after)?.takeUnless { checkSelection && target.selectedNow() }
        // Backspace took only letters off its end, so the first is still the one Shift typed.
        ownCapital = !existing.isNullOrEmpty() && ownCapitalWord?.startsWith(existing) == true
        // Not when nothing is picked up: the Backspace that takes the space after the word comes first.
        if (existing != null) ownCapitalWord = null
        inIdentifier = gluedToIdentifier(existing?.length ?: 0)
        val head = headBefore(existing?.length ?: 0)
        inAddress = head != null && isAddressHead(head)
        inEmail = head != null && AddressToken.isAddress(head)
        pickedUp = existing
        began = existing
        // A Backspace that picks up no word begins none.
        if (typing || existing != null) typedAgain.begins(existing) { placeBefore(existing?.length ?: 0) }
        if (existing == null) return 0
        // Typed again: it waits anew once finished (#641).
        if (waiting.lastOrNull()?.word?.committed == existing) waiting = waiting.dropLast(1)
        word.append(existing)
        touches.addAll(touchesBack(existing))
        attached = false
        elided = null
        replacesUndone = restored?.lastJournaled == true
        editRestored()
        trace("pick_up", listOf("word" to existing, "undone" to replacesUndone))
        return existing.length
    }

    /** How many journal entries the word being committed replaces (see [replacesUndone]); clears it. */
    private fun takeReplaces(): Int = (if (replacesUndone) 1 else 0).also { replacesUndone = false }

    /** The text an undo restored is edited: it teaches nothing, but the word it was is not corrected again here ([onTakenBack]). */
    private fun editRestored() {
        restored?.learnWord?.let(onTakenBack)
        restored = null
    }

    /** The text an undo restored is kept: learn the word now, when that confirms it (see [onUndone], [learnConfirmed]). */
    private fun keepRestored() {
        val r = restored ?: return
        restored = null
        val entered = r.journaled.isNotEmpty()
        val teaches = learningEnabled && !r.inName && !(entered && undoneWasDictated(r.journaled, r.entriesAfter ?: 0))
        val learned = r.learnWord?.takeIf { teaches && learnConfirmed(it, WordSource.UNDO) }
        // Where nothing may be learned, the undo still holds for the user's word while this corrector lasts (#753). For a piece
        // of a name only in this field ([onTakenBack]): the word alone, in another one, is put right as ever (#1266).
        if (!teaches) r.learnWord?.let { if (r.inName) onTakenBack(it) else corrector()?.keepWhileHere(it) }
        trace("undo_kept", listOf("restored" to r.text, "learned" to learned))
        if (entered) {
            undoneInName = r.inName
            undonePieces = r.pieces
            onUndone(r.journaled, learned, r.entriesAfter ?: 0)
            undoneInName = false
            undonePieces = emptyList()
        }
    }

    /** The corrector of the language of [word], the keys' own while that one is not at hand. */
    private fun dictionaryOf(word: String): Corrector? = languageOf(word)?.let(correctorOf) ?: corrector()

    /**
     * The user tapped [word] to put it in, of [lang] when that is told: one of their own words is asked for again
     * (#750), where anything may be learned.
     */
    fun askedAgain(word: String, lang: String? = null) {
        if (correctionEnabled && learningEnabled) (if (lang != null) correctorOf(lang) else dictionaryOf(word))?.askedAgain(word)
    }

    /**
     * The user insists on [word] as it is put in (an undo kept, the typed word picked). A word the
     * dictionary knows is kept as typed at once ("usa" left alone after "USA" was undone). An
     * unknown word joins the user's words only when it looks like a word and was kept in an earlier
     * message too ([LearnRule], #89): one such event is not enough, the user may fix the word right
     * after, or it may be key mashing. Returns whether it was added.
     */
    private fun learnConfirmed(word: String, source: WordSource): Boolean {
        val c = dictionaryOf(word) ?: return false
        val usesBefore = c.personal?.wordCount(c.casing.lower(word)) ?: 0.0
        val had = c.isOwnWord(word) // in any of its spellings (a geresh)
        if (!c.isKnown(word) && !LearnRule.confirmed(word, usesBefore) || !c.addUserWord(word, source, inUse = true)) return false
        if (!had) onWordAdded(c, word)
        return true
    }

    /**
     * Whether [word], right before the cursor with [tail] after it, is glued to what stands before it into a user name
     * or an address ([CodeToken]). What follows it is not typed yet: the finished text tells of that.
     */
    private fun inName(word: String, tail: String = ""): Boolean {
        val before = target.textBefore(ADDRESS_LOOKBACK + word.length + tail.length)?.toString() ?: return false
        if (!before.endsWith(word + tail)) return false
        val start = before.length - word.length - tail.length
        return CodeToken.holds(before, start until start + word.length)
    }

    /**
     * Where the words of [journaled] stand in it that are pieces of names ([CodeToken]) in [original], just put back before
     * the cursor with [tail] after it. [journaled] is [original], or some of its words with only a space between them.
     */
    private fun piecesIn(original: String, tail: String, journaled: String): List<IntRange> {
        val put = original + tail
        val before = target.textBefore(ADDRESS_LOOKBACK + put.length)?.toString()?.takeIf { it.endsWith(put) } ?: return emptyList()
        val start = before.length - put.length
        val pieces = ArrayList<IntRange>()
        var from = 0 // in [original]
        var at = 0 // in [journaled]
        for (word in journaled.split(' ')) {
            val found = if (word.isEmpty()) -1 else original.indexOf(word, from)
            if (found >= 0) {
                from = found + word.length
                if (CodeToken.holds(before, start + found until start + from)) pieces += at until at + word.length
            }
            at += word.length + 1
        }
        return pieces
    }

    /**
     * The user is picking exactly the word being typed from the suggestions ("this is a real word"):
     * adds it to their words when that confirms it ([learnConfirmed]). Never a fragment of a word
     * ([continuesText]), nor in private fields, nor made from a dictated word (#947). Call before [pick]; returns whether it was added.
     */
    fun learnTypedPick(): Boolean {
        if (!correctionEnabled || word.isEmpty() || attached) return false
        // Where nothing may be learned, the pick still holds for the user's word while this corrector lasts (#753).
        if (!learningEnabled || madeFromDictated) return false.also { corrector()?.keepWhileHere(currentWord) }
        return !inName(currentWord) && learnConfirmed(currentWord, WordSource.PICKED)
    }

    /**
     * Where the space presses after the previous words landed ([onSpace]), oldest first; null for one
     * not known. Only kept for now (#304): nothing reads them but the tests.
     */
    internal fun previousSpaceTouches(): List<Touch?> = previousWords.map { it.spaceTouch }

    /**
     * Space. [touch]: where a plain tap landed on the space bar, from its centre, in letter-key widths
     * (#304); null for a press without one (a hold, a hardware key, the tests).
     */
    fun onSpace(touch: Touch? = null) {
        typedAgain.end()
        keepRestored()
        spaceDue = false
        periodPicked = false
        colonTook = 0
        val stray = strayLetter(" ")
        finishWord(" ", spaceTouch = touch)
        stray?.let { strayUndo(it, " ") }
    }

    /**
     * Gives back the spaces the colon or semicolon right before the cursor took ([colonTook]): "ok:"
     * becomes "ok :" again. False when it took none or the cursor is no longer right after it.
     */
    private fun unglueMark(): Boolean {
        if (colonTook == 0 || word.isNotEmpty() || target.textBefore(1)?.toString() != gluedMark) return false
        target.deleteBefore(1)
        target.commit(" ".repeat(colonTook) + gluedMark)
        trace("colon_unglue", listOf("spaces" to colonTook))
        colonTook = 0
        return true
    }

    /** Punctuation, digits, symbols: finish the word, then insert [text]. */
    fun onSeparator(text: String) {
        typedAgain.end()
        keepRestored()
        // The period of a short form just picked ("кв.", #795) is written already: a period typed now is it.
        val pickedPeriod = periodPicked && word.isEmpty() && text == "." && target.textBefore(pickedText.length)?.toString() == pickedText
        periodPicked = false
        if (pickedPeriod) return
        // "YouTube." + "7": a digit or identifier character after the corrected word's period makes it
        // a file or an address ("youtube.7z", "paris.2024"), as a letter there does (#370); "htpp:" +
        // "/" a link (#411).
        if (word.isEmpty()) restoreBeforeMark(text, letter = false)
        val stray = strayLetter(text)
        // "ok :" + ")": the colon was the start of a smiley, so it gets its space back (#288).
        if (Emoticons.startsEmoticon(gluedMark + text)) unglueMark()
        colonTook = 0
        // "ли ." -> "ли.": the space before closing punctuation goes, whoever typed it. A colon or
        // semicolon only takes the space the keyboard added after a word: " :)" stays a smiley.
        // Never in the middle of text: "hello |world" must keep the space between the words.
        val glueable = correctionEnabled && word.isEmpty() && text in CLOSING_PUNCT &&
            (text !in SMILEY_START || previousWords.isNotEmpty()) && cursorAtTextEnd()
        val spaces = if (glueable) spacesToGlue() else 0
        if (spaces > 0) {
            target.deleteBefore(spaces)
            trace("punct_glue", listOf("punct" to text, "spaces" to spaces))
        }
        colonTook = if (text in SMILEY_START) spaces else 0
        gluedMark = if (colonTook > 0) text else ""
        // "צה" before the quote of "צה"ל": the word is not changed to another one ("מה") before the rest is typed (#873).
        val opensAbbreviation = text == "\"" && word.isNotEmpty() && corrector()?.opensAbbreviation(currentWord) == true
        finishWord("", apostrophe = text.takeIf { it.length == 1 && it[0] in APOSTROPHES }, next = text, keepAsTyped = opensAbbreviation)
        target.commit(text)
        // A fix offered for the word before the one this ends (#495) covers the text up to the cursor.
        recheckOffer = recheckOffer?.let { it.copy(after = it.after + text) }
        // A change this mark made to the word before (#495) is taken back with the mark after it: the
        // toolbar's Undo puts back both words, and Backspace the word before when the last was kept.
        // A correction of the last word alone is Backspace's as always: Backspace deletes the mark.
        recheckMade?.takeIf { it === undo }?.let { u ->
            undo = if (u.whole != null) u.copy(whole = u.whole.copy(tail = text)) else u.copy(tail = text)
        }
        recheckMade = null
        stray?.let { strayUndo(it, text) }
        // A wrong dash after the word just finished: the next word may join it ([joinWrongDash]).
        wordBeforeDash = lastFinished?.takeIf { text.length == 1 && text[0] in WRONG_DASHES }
        previousWords = emptyList()
        val before = target.textBefore(2)?.toString()
        spaceDue = correctionEnabled && autoSpace.after(text) && before != null && before.length == 2 && isWordChar(before[0])
        dueMark = text
    }

    /**
     * [emoji] put in from the emoji panel (#940): the word being typed ends there and is checked first, as
     * before Space. What takes its fix back (Backspace right after, the toolbar's Undo) takes the emoji
     * with it, as it takes the space.
     */
    fun onEmoji(emoji: String) {
        typedAgain.end()
        keepRestored()
        spaceDue = false
        periodPicked = false
        colonTook = 0
        gluedMark = ""
        keptAtMark = null
        // Not given as what ends the word: the digit of "1\uFE0F\u20E3" is no part of a name before it ("paris1").
        finishWord(emoji, next = "")
        previousWords = emptyList()
    }

    /**
     * How many spaces (one or two) end the text after a letter, digit or closing mark ("word ",
     * "100% ", "(да)  "), so punctuation can take their place; 0 when nothing should be glued.
     */
    private fun spacesToGlue(): Int {
        val before = target.textBefore(MAX_GLUED_SPACES + 1)?.toString() ?: return 0
        val spaces = before.takeLastWhile { it == ' ' }.length.coerceAtMost(MAX_GLUED_SPACES)
        if (spaces == 0) return 0
        val mark = before.getOrNull(before.length - spaces - 1) ?: return 0
        return if (mark.isLetterOrDigit() || isMark(mark) || mark in GLUE_AFTER) spaces else 0
    }

    /**
     * Nothing but whitespace (or nothing) after the cursor, or the editor cannot tell. Not when it did
     * not answer in time ([readsCut]): the text after the cursor may be a word.
     */
    private fun cursorAtTextEnd(): Boolean {
        val after = target.textAfter(1) ?: return !readsCut()
        return after.isEmpty() || after[0].isWhitespace()
    }

    /**
     * Enter. [splits]: it puts in a new line; false when it runs the field's action (search, send, go)
     * and puts nothing into the text.
     */
    fun onEnter(splits: Boolean = true, sendEnter: () -> Unit) {
        typedAgain.end()
        keepRestored()
        spaceDue = false
        periodPicked = false
        colonTook = 0
        // Letters typed onto the start of a word stay one word with it when nothing comes between them:
        // left as typed and not journaled, as when the cursor leaves them (#898, [reset]).
        if (!splits && beforeLetters && !attached && word.isNotEmpty()) {
            reset()
        } else {
            // The correction comes back; Enter ends every undo, so none is kept for it.
            strayLetter(ENTER)
            finishWord("")
        }
        previousWords = emptyList()
        undo = null
        recheckOffer = null
        if (!splits) leaveWaiting() // the app takes the text now
        sendEnter()
    }

    /**
     * Backspace: a letter of the word being typed, the last correction ([takeBack]), the word before the
     * cursor picked up again ([backspaceIntoWord]), or else [deleteOne]. [selected]: text is selected, as
     * the caller knows without a read; null when only the editor can tell ([TextTarget.hasSelection]).
     */
    fun onBackspace(selected: Boolean? = false, deleteOne: () -> Unit) {
        correctedAtMark = null
        spaceDue = false
        periodPicked = false
        colonTook = 0
        recheckOffer = null
        if (word.isNotEmpty()) {
            // Editing the letters after an apostrophe keeps the waiting correction ("o'mm" -> "o'm").
            word.setLength(word.length - 1)
            if (touches.isNotEmpty()) touches.removeAt(touches.lastIndex)
            target.setComposing(word)
            // The letters after a period that made the word before it an address are all gone (#774).
            if (word.isEmpty()) {
                correctionBack()
                typedAgain.erasedAll(placeBefore(0)) { otherText() }
            }
            noteWordKind()
            onWordChanged(currentWord)
            return
        }
        keptAtMark = null
        wordBeforeDash = null // the dash or the word before it is being deleted
        prefixSlip = null
        // Text selected since the correction, its report late (#838): the selection goes, not the correction,
        // as with the report in, which ends the correction's undo. Also when the caller found it (Shift + Delete).
        val selectedLate = undo != null && (selected == true || selected == false && target.selectionShown() == true)
        // Pressed before the user can have seen the correction: meant for the text as it was, so it only deletes (#1056).
        val unseen = undo?.unasked?.let { clock() - it < UNSEEN_MS } == true
        if (selectedLate) undo = null else if (unseen) undo = undo?.own
        if (takeBack()) return
        if (backspaceIntoWord(if (selectedLate) true else selected)) return
        editRestored() // deleting restored text edits it
        deleteOne()
    }

    /**
     * The last correction, merge or swap can still be taken back as Backspace right after it does
     * ([undoCorrection]): nothing typed or moved since.
     */
    val canTakeBack: Boolean get() = word.isEmpty() && undo != null

    /**
     * What the toolbar's Undo would take back ([undoCorrection]): the text the correction put in, right
     * before the cursor, and the text it replaced. Null when there is none.
     */
    val correctionToTakeBack: Pair<String, String>?
        get() = undo?.takeIf { canTakeBack }?.let { it.whole ?: it }?.let { it.committed + it.tail to it.original + it.tail }

    /** Which edit [correctionToTakeBack] is: each new one is a new object, compared by identity. Null when there is none. */
    val correctionToken: Any?
        get() = undo?.takeIf { canTakeBack }

    /**
     * The toolbar's Undo right after a correction (#367): puts back what was typed, exactly as Backspace
     * right after it would, learning included. The caller has already selected the text the correction
     * put in ([correctionToTakeBack]) and seen it selected, so it is replaced, not deleted before the
     * cursor: an editor that ignores deletes cannot get the typed text next to the corrected one. False,
     * and nothing changed, when there is none.
     */
    fun undoCorrection(logWords: Boolean = true): Boolean {
        if (!canTakeBack) return false
        spaceDue = false
        colonTook = 0
        return takeBack(selected = true, logWords = logWords)
    }

    /**
     * The toolbar's Undo or Redo (#367) is about to replace text around the cursor: the word being typed
     * stays as typed, and text an undo restored is not learned, since it is being taken away again.
     */
    fun textReplaced() {
        typedAgain.end()
        restored = null
        reset()
    }

    /**
     * Puts back what the last correction, merge or swap replaced, if it is still right before the cursor;
     * [selected]: it is selected already, and the original replaces the selection.
     */
    private fun takeBack(selected: Boolean = false, logWords: Boolean = true): Boolean {
        // The toolbar takes back the whole late correction ([Undo.whole]); Backspace only the last word's.
        val u = undo?.let { if (selected) it.whole ?: it else it.takeIf { it.byBackspace } }
        undo = null
        head = null // the apostrophe or text before it is being deleted
        previousWords = emptyList()
        recheckOffer = null
        val shown = u?.let { it.committed + it.tail }
        if (u != null && shown != null && (selected || target.textBefore(shown.length)?.toString() == shown)) {
            if (!selected) target.deleteBefore(shown.length)
            target.commit(u.original + u.tail)
            if (u.swap != null) {
                // An emoticon or emoji put back (#288): no correction was made, so none is taken back.
                if (logWords) trace("emoticon", u.swap + ("taken" to true) + ("undone" to true))
                return true
            }
            if (logWords) trace("undo", listOf(
                "committed" to u.committed, "restored" to u.original, "learnsIfKept" to u.learnWord,
                // Word-free, for "Anonymous typing stats" (#336): the restored length. How far the correction
                // went (edits) is worked out by WordFree.extra, only when the event is recorded.
                "len" to u.original.length,
            ))
            prefixesKept += u.prefix
            u.unsplit?.let { unsplitHere += it.lowercase() }
            (u.own ?: u).takeIf { it.behind }?.let { undoneBehind += it.original.lowercase() to it.committed.trimEnd().lowercase() }
            // Learned only once kept: an edit right away means the typo was not meant. The journal too
            // changes only then: Redo puts the correction back in, and its entry is still there.
            val journaled = u.journaled ?: u.original
            restored = Restored(u.original, u.learnWord, u.entriesAfter, journaled, u.lastJournaled, u.original.substringBefore(' ').let { inName(it, u.original.removePrefix(it) + u.tail) },
                piecesIn(u.original, u.tail, journaled))
            return true
        }
        return false
    }

    /**
     * Backspace at the end of a word already in the field: the word, less its last letter, becomes
     * the word being typed again. False when there is no such word ([wordAtCursor]), and when text is
     * selected ([selected], see [onBackspace]): the selection is what goes, not the last letter of the
     * word before it, which the editor gives as the text before the cursor (#837). A selection the caller
     * does not know of yet (its report late, #838) shows in the read the pick-up makes anyway.
     */
    private fun backspaceIntoWord(selected: Boolean?): Boolean {
        if (selected ?: target.hasSelection()) return false
        val picked = pickUpWord(checkSelection = selected == false, typing = false)
        if (picked == 0) return false
        typedAt = null
        word.setLength(word.length - 1)
        touches.removeAt(touches.lastIndex)
        target.composeBefore(picked, word)
        wordStart = target.cursorKept()?.minus(word.length)
        if (word.isEmpty()) typedAgain.erasedAll(placeBefore(0)) { otherText() }
        noteWordKind()
        onWordChanged(currentWord)
        return true
    }

    /**
     * The user tapped a suggestion: it replaces the word being typed, followed by a space unless
     * [AutoSpace.afterPick] is off (#40). [learned]: this pick added the typed word to the user's words,
     * which counts as its first use. [automatic]: it is the word Space would have committed, the keyboard's own choice.
     */
    fun pick(suggestion: String, learned: Boolean = false, id: Int = takeWordId(), automatic: Boolean = false) {
        typedAgain.end()
        keepRestored()
        keptAtMark = null
        val prefix = prefixSlip
        prefixSlip = null
        val typed = currentWord
        val touched = touches.toList()
        // The word being typed is right before the cursor: what is glued before it is glued to the pick as well (#1229).
        val inName = typed.isNotEmpty() && target.textBefore(ADDRESS_LOOKBACK + typed.length)?.toString()?.let { before ->
            before.endsWith(typed) && CodeToken.holds(before.dropLast(typed.length) + suggestion, before.length - typed.length until before.length - typed.length + suggestion.length)
        } == true
        // One of the user's own words picked: they asked for it once more (#750).
        if (typed.isNotEmpty() && !madeFromDictated && !inName) askedAgain(suggestion)
        // Read before the pick replaces the word: a capital at a sentence start is the sentence's (#679).
        val sentenceStart = correctionEnabled && typed.isNotEmpty() && contextWord() == BigramModel.START
        if (typedIn == null) pageChosen = false
        noteLeft(dropped = false)
        word.setLength(0)
        touches.clear()
        target.commit(suggestion + autoSpace.pickTrailing)
        periodPicked = suggestion.endsWith('.')
        pickedText = suggestion + autoSpace.pickTrailing
        previousWords = emptyList()
        ownCapitalWord = null
        undo = null
        head = null
        recheckOffer = null
        onWordChanged("")
        if (correctionEnabled && typed.isNotEmpty()) {
            val entry = CommittedWord(typed, suggestion, corrected = false, touches = touched, picked = true, replaces = takeReplaces(), pickLearned = learned, id = id, address = inAddress, autoPick = automatic,
                startOfSentence = sentenceStart, pickedUp = pickedUp, inName = inName)
            // The words before it are still to be checked, and are reported before it (#641). An undo of their check
            // leaves the word picked.
            if (waiting.isEmpty()) onCommitted(entry) else addWaiting(Previous(typed, suggestion, asTyped = suggestion), entry)
        }
        pickedUp = null
        // The word picked stays as it is, only the prefix before it changes (#1168).
        if (prefix != null && !inAddress) settlePrefix(prefix, autoSpace.pickTrailing, mark = "", id)
    }

    /**
     * The user tapped the emoji suggested for the word being typed (#42), or a phrase it starts
     * (#140): [text] takes the word's place, followed by a space as after [pick]. Unlike [pick] this is
     * not a spelling fix, so nothing is learned from it.
     */
    fun replaceWord(text: String) {
        typedAgain.end()
        if (typedIn == null) pageChosen = false
        keepRestored()
        keptAtMark = null
        spaceDue = false
        word.setLength(0)
        touches.clear()
        target.commit(text + autoSpace.pickTrailing)
        previousWords = emptyList()
        undo = null
        head = null
        recheckOffer = null
        onWordChanged("")
    }

    /**
     * The user tapped an emoji found for the code being typed (":rose", #42): [emoji] takes the place
     * of the whole code, colon included, followed by a space as after [pick]. Nothing is learned. False,
     * with nothing changed, when the word being typed is not a code.
     */
    fun replaceEmojiCode(emoji: String): Boolean {
        typedAgain.end()
        val code = emojiCodeAt() ?: return false
        keepRestored()
        keptAtMark = null
        spaceDue = false
        replacesUndone = false
        val typed = currentWord
        word.setLength(0)
        touches.clear()
        target.setComposing("")
        target.deleteBefore(code.length - typed.length) // the colon
        target.commit(emoji + autoSpace.pickTrailing)
        trace("emoji_code", listOf("typed" to typed, "emoji" to emoji))
        previousWords = emptyList()
        undo = null
        head = null
        recheckOffer = null
        onWordChanged("")
        return true
    }

    /**
     * The user tapped an emoji offered for the emoticon before the cursor, or a text form offered for
     * the emoji there (#288): [replacement] takes the place of [original], which ends right before
     * [trailing] (a space the keyboard added after an emoji, or nothing) and the cursor. The last
     * letters of an emoticon may be the word being typed (":D", "xD"). Backspace right after puts
     * [original] back. [event]: the `emoticon` event's fields, logged with `taken`. Nothing is learned.
     * False, with nothing changed, when the text before the cursor is no longer [original] + [trailing].
     */
    fun swap(original: String, replacement: String, trailing: String, event: List<Pair<String, Any?>>): Boolean {
        typedAgain.end()
        val typed = currentWord
        val replaced = original + trailing
        if (target.textBefore(replaced.length)?.toString() != replaced) return false
        if (typed.isNotEmpty() && (trailing.isNotEmpty() || typed.length > original.length || !original.endsWith(typed))) return false
        keepRestored()
        keptAtMark = null
        spaceDue = false
        colonTook = 0
        replacesUndone = false
        word.setLength(0)
        touches.clear()
        if (typed.isNotEmpty()) target.setComposing("")
        target.deleteBefore(replaced.length - typed.length)
        target.commit(replacement + trailing)
        trace("emoticon", event + ("taken" to true))
        previousWords = emptyList()
        head = null
        recheckOffer = null
        // The space that was after the emoji is still after it once put back: "❤️ " -> "<3 " -> "❤️ ".
        undo = Undo(replacement + trailing, original + trailing, learnWord = null, swap = event)
        onWordChanged("")
        return true
    }

    /**
     * The word being typed ends an emoticon that starts a word ("xD", the "D" of ":D", #288): it is
     * kept as typed, never corrected or learned.
     */
    private fun typingEmoticon(next: String = ""): Boolean {
        if (word.isEmpty()) return false
        val before = target.textBefore(Emoticons.LOOKBACK)?.toString() ?: return false
        val fieldStart = before.length < Emoticons.LOOKBACK
        // "ok O" + ":" may still become "ok O:)", and "o" + "_" "o_O": its letters stay as typed.
        return Emoticons.emojiBefore(before, fieldStart) != null ||
            next.isNotEmpty() && Emoticons.startsEmoticonBefore(before + next, fieldStart)
    }

    /**
     * The cursor moved or the field changed: forget everything about the current word. The word
     * stays in the editor as typed, so it is reported as committed (for learning) like any other.
     * [dropped]: the word was left unchecked, found by a check no longer where the keyboard put it after
     * a late report let it pass (#763); its entry teaches nothing ([CommittedWord.dropped]).
     */
    fun reset(dropped: Boolean = false) {
        leaveWord(dropped)
        typedAgain.end()
    }

    private fun leaveWord(dropped: Boolean = false) {
        keepRestored()
        leaveWaiting()
        ownCapitalWord = null
        spaceDue = false
        colonTook = 0
        if (word.isNotEmpty()) {
            noteLeft(dropped = true)
            // The cursor has usually moved already: use what was seen while typing.
            val code = typingCode || typingSmiley
            target.finishComposing()
            val typed = currentWord
            onTyped(typed, pickedUp)
            // Letters typed onto the start of a word ([beforeLetters]) are part of it, not a word of their own (#475).
            if (correctionEnabled && !attached && !beforeLetters && !hasUncheckedMark(typed) && !code) {
                onCommitted(CommittedWord(typed, typed, corrected = false, touches = touches.toList(), replaces = takeReplaces(), id = takeWordId(), address = inAddress, dropped = dropped, pickedUp = pickedUp,
                    unread = if (corrector() == null) Unread(mark = "", before = around.words, chosen = pageChosen) else null))
            }
        }
        beforeLetters = false
        replacesUndone = false
        pickedUp = null
        typedAgain.wordEnded()
        word.setLength(0)
        touches.clear()
        previousWords = emptyList()
        undo = null
        head = null
        correctedAtMark = null
        keptAtMark = null
        wordBeforeDash = null
        prefixSlip = null
        recheckOffer = null
        inIdentifier = false
        inAddress = false
        inEmail = false
        begunUnread = false
        typedIn = null
        typedAt = null
        onWordChanged("")
    }

    /**
     * Finishes the word being typed and commits it with [trailing]. [apostrophe]: the word ends at
     * this apostrophe, so its correction waits for what follows ([head]). [next]: the space or
     * punctuation that ends the word, which may make it part of an emoticon still being typed.
     * [spaceTouch]: where the space that ends it landed ([onSpace]), kept with the word ([Previous]).
     */
    private fun finishWord(trailing: String, apostrophe: String? = null, next: String = trailing, spaceTouch: Touch? = null, keepAsTyped: Boolean = false) {
        val prefix = prefixSlip
        prefixSlip = null
        val inLink = inAddress || next.firstOrNull()?.let(AddressToken::isAt) == true
        try {
            finish(trailing, apostrophe, next, spaceTouch, keepAsTyped)
        } finally {
            leading = null // it holds the correctors, which may be let go when memory is low
        }
        if (prefix == null || inLink || keepAsTyped) return
        // The word may go on after its apostrophe ("don't"): its prefix waits for the end of it.
        if (apostrophe != null) prefixSlip = prefix else settlePrefix(prefix, trailing, if (trailing.isEmpty()) next else "", lastWordId)
    }

    private fun finish(trailing: String, apostrophe: String?, next: String, spaceTouch: Touch?, keepAsTyped: Boolean) {
        val dashed = wordBeforeDash
        wordBeforeDash = null
        lastFinished = null
        lastEntry = null
        ownCapitalWord = null
        val pending = head
        head = null
        correctedAtMark = null
        recheckOffer = null
        recheckMade = null
        val madeFrom = pickedUp
        val typedBack = madeFrom != null
        pickedUp = null
        // Glued to an identifier before ("user_paris") or after ("paris123", "paris@"): never a name.
        val identifier = inIdentifier || continuesIdentifier(next)
        inIdentifier = false
        // Inside an address or a link ("name.|part", "host.|com"), or the user part of an e-mail
        // address ("name|@"): typed exactly as pressed (#411).
        val atNext = next.firstOrNull()?.let(AddressToken::isAt) == true
        val inLink = inAddress || atNext
        // Of those, a part of an e-mail address for the debug log (#742): not a link, an abbreviation or a mention's name.
        val inMail = inEmail || atNext
        inAddress = false
        inEmail = false
        val unread = begunUnread
        begunUnread = false
        if (word.isEmpty()) {
            // "dpgs' " -> "dogs' ": nothing after the apostrophe.
            if (pending != null && finishContraction(pending, "", trailing, inLink)) return
            if (trailing.isNotEmpty()) target.commit(trailing)
            previousWords = emptyList()
            undo = null
            return
        }
        val asTyped = currentWord
        onTyped(asTyped, madeFrom)
        val behind = elided?.takeIf { corrector() != null }
        if (pending != null && attached && finishContraction(pending, asTyped, trailing, inLink)) return
        // Acronyms and transliterations ("צה״ל", "צ׳רלי") and letters chosen with a stress mark or
        // dagesh ("за́мок", "בּ") are not in the dictionary: keep them as typed. Not a mark the language writes like
        // a letter ("col·legi", #994). So is an emoji code
        // (":rose", #42) left without picking an emoji, and an emoticon ending in letters ("xD", #288).
        // A key the editor did not answer in time (#782): what it did not read may be anything, so the
        // word goes in as typed.
        // A word begun while they were ([begunUnread]) did not read what stands before it either.
        val cut = readsCut() || unread
        val emoticon = correctionEnabled && typingEmoticon(next)
        val checkable = correctionEnabled && !cut && (!attached || behind != null) && !hasUncheckedMark(asTyped) && emojiCodeAt() == null && !emoticon
        // A hyphen at the start or end ("пред- и пост-", "-то") is the user's: never corrected away (#796).
        // The word may still be a part of a hyphenated word typed with a space beside its hyphen ("кто -то",
        // "как - то", "по- моему"): joined with the words beside it, as typed, never corrected ([hyphenParts]).
        val open = hyphenAtEnd(asTyped)
        val correctable = checkable && !open
        val joinable = checkable && open && !inLink
        // Still journaled as typed, like any word kept, but never checked or changed (#411).
        val address = correctable && inLink
        val around = if (correctable) wordBefore() else WordBefore.NONE
        // Typed on the wrong page (#978): a word of another language is not changed into one of this, and stands apart from it.
        val wrongPage = if (correctable && !address) meantIn(asTyped, touches, around) else null
        val elsewhere = wrongPage ?: if (correctable && !address) taughtIn(asTyped) else null
        val chosen = pageChosen
        if (correctable && typedIn == null) pageChosen = false
        val context = around.word
        // "shооt" typed across a language switch is checked, and committed, as "shoot" (#245).
        val typed = if (correctable) unmixed(asTyped) else asTyped
        val fixedFragment = if (correctionEnabled && !cut && fragment) unmixFragment(asTyped) else null
        val touched = touches.toList()
        val capital = autoCapital
        val own = ownCapital
        val replaces = takeReplaces()
        noteLeft(dropped = false)
        word.setLength(0)
        touches.clear()
        onWordChanged("")
        // Of the languages with these letters, the one of the last words leads (#980).
        val reading = if (correctable && !address && behind == null) corrector()?.let { reading(around, chosen) } else null
        leading = reading
        val c = if (correctable) reading?.lead?.corrector ?: corrector() else null
        // A word left open at a hyphen is only joined: the corrector never reads it on its own.
        val joiner = if (joinable) corrector() else null
        if (!correctable && !joinable) previousWords = emptyList()
        // Words that wait are read here first by the merges: one of another language is none of their parts, as on the spot (#978).
        if (c != null || joiner != null) previousWords = previousWords.drop(previousWords.indexOfLast(::waitsElsewhere) + 1)

        // Nor is one of another language with the same letters joined with a word of this one, nor read again after it (#980).
        // Also when only one of them is ready now, or was then: a word without [Previous.lang] is of the page.
        if (c != null) {
            val lang = reading?.lead?.lang ?: c.personal?.lang
            val page = reading?.page?.lang ?: lang
            previousWords = previousWords.drop(previousWords.indexOfLast { (it.lang ?: page) != lang } + 1)
        }
        val joins = elsewhere == null && reading?.isElsewhere(typed) != true

        // The merges tried first search the dictionary too (#499): their time counts in "ms" as well.
        val started = System.nanoTime()
        // A short form typed with its period stays ("др.", not "до.", #795), also apart from the word
        // before it ("и гр.", not "игр.").
        val shortForm = next == PERIOD && (reading?.keepsAtPeriod(typed, own) ?: c?.keepsAtPeriod(typed, own)) == true
        val merger = c ?: joiner
        if (merger != null && autoCorrectEnabled && !address && !shortForm && joins && mergeAccidentalSpaces(merger, typed, asTyped, trailing, next, own, madeFrom) ||
            c != null && autoCorrectEnabled && !address && joins && joinWrongDash(c, typed, asTyped, trailing, dashed, madeFrom)) {
            checkLate(merger ?: return) // the words before the joined ones
            return
        }

        val answer = reading?.correct(typed, touched, capital, own)
        val result = if (address) null else if (behind != null) c?.correctBehind(behind, typed, touched, capital, own)
            else answer?.result ?: c?.correct(typed, context, touched, capital, around.cue, own, around.said)
        // What its own corrector goes on with: the words of the other languages are for the strip only.
        val answered = answer?.own ?: result
        val ofLead = answer == null || answer.part === reading.lead
        val correctMs = (System.nanoTime() - started) / NANOS_PER_MS
        val named = result?.capitalized == true && !identifier
        // A word cut short with a period stays too, though no list has it ("кож.", not "код.", #1055).
        val cutShort = next == PERIOD && !shortForm && elsewhere == null && answered != null && (answer?.part?.corrector ?: c)?.isCutShort(answered) == true
        val suggested = result?.let { autoCorrection(it, typed, identifier) }
            ?.takeIf { autoCorrectEnabled && !shortForm && !cutShort && !keepAsTyped && elsewhere == null }
        // Not when the correction has an apostrophe of its own: "shell's" is no "she'll's" (#921).
        // Nor behind an elided part, or for one: what follows it is a word of its own (#1051).
        val waits = behind == null && (answer?.part?.corrector ?: c)?.elidedParts?.contains(typed.lowercase()) != true
        if (apostrophe != null && waits && suggested != null && suggested.none { it in APOSTROPHES }) head = Head(typed, suggested, apostrophe, asTyped, startOfSentence = context == BigramModel.START)
        val auto = suggested?.takeIf { apostrophe == null }
        if (auto != null) typedAgain.corrected(typed, auto)
        // It holds for the rest of the field, as after an undo (#1078).
        else if (result?.autoCorrection?.let { typedAgain.keeps(typed, it) } == true) {
            onTakenBack(typed)
            typedAgain.confirmed(typed)
        }
        val out = fixedFragment ?: auto ?: typed
        val id = takeWordId()
        // A part of an e-mail address carries the log's address flag (#742): the keyboard then knows the field holds one. A link,
        // "e.g." or a mention's name does not, though none of them is checked either ("why": "address").
        trace("word", LogMask.flagged(listOf(
            "typed" to asTyped,
            "n" to id,
            // Word-free, for "Anonymous typing stats" (#336): the typed length. The edits to what was
            // committed are worked out by WordFree.extra, only when the event is recorded.
            "len" to asTyped.length,
            // The word in one alphabet, when it was typed in two (#245).
            "unmixed" to (fixedFragment ?: typed).takeIf { it != asTyped },
            "context" to context,
            "committed" to out,
            "corrected" to (auto != null),
            // Put in as a proper noun, with its capitals ("paris" -> "Paris", #370): a flag, never the word.
            "capitalized" to (auto != null && named),
            // Of those, a person's name that is also a word, put in after a cue ("пришла Роза", #643): a flag.
            "nameCue" to (auto != null && named && result?.nameCue == true),
            // The rule that kept the typed word ("margin", "cost", ...), or why it was not checked
            // ("loading", "fragment", ...): a name, never text (#206, #245).
            "why" to (elsewhere?.let { "otherLanguage" } ?: result?.kept?.tag ?: if (result == null) whyUnchecked(asTyped, emoticon, address, cut) else null),
            "checked" to (result != null),
            "known" to result?.typedIsKnown,
            "typedScore" to result?.typedScore,
            "candidates" to result?.candidates()?.map { listOf(it.text, it.kind.name, it.score, it.cost) },
            // Time the space bar waited for the corrector, the merges tried first included (0 when
            // the suggestions already had the word and no merge searched).
            "ms" to correctMs,
        ), address = inMail || AddressToken.isAddress(asTyped)))
        target.commit(out + trailing)
        lastFinished = Previous(typed, out, asTyped = asTyped)
        ownCapitalWord = out.takeIf { own && it.firstOrNull() == asTyped.firstOrNull() }
        // The word before, read again now that this one, kept as typed, shows it was two words (#190).
        // Not when this word goes on as an identifier, a contraction or a hyphenated word.
        val split = if (c != null && autoCorrectEnabled && elsewhere == null && ofLead && auto == null && replaces == 0 && apostrophe == null && !identifier && !address &&
            (next == " " || next in SPLIT_ENDS)) splitBefore(c, typed, out, trailing) else null
        // Finished while the corrector loads: checked, and reported for learning, once it is there (#285).
        // A word of an address is never checked, then or later (#411).
        val late = if (correctable && c == null && !address) Late(context, around.cue, touched, id, identifier, capital, own, madeFrom, mark = next, around.words, chosen) else null
        // On the wrong page it is no word of this language. Kept only for the mark after it: "עמ" of "עמ'" and "צה" before the quote of "צה"ל" teach no word either (#873).
        val keptForMark = shortForm || cutShort || keepAsTyped || wrongPage != null || apostrophe != null && c?.keepsAtGeresh(typed + apostrophe) == true
        val entry = CommittedWord(typed, out, corrected = auto != null, touches = touched, replaces = replaces, id = id,
            heldBack = heldBack(answer?.part?.corrector ?: c, answered), address = inLink || AddressToken.isAddress(asTyped),
            startOfSentence = context == BigramModel.START, shortForm = (keptForMark || identifier && splits(result, typed)) && auto == null, pickedUp = madeFrom, by = answer?.part?.lang)
        // The word before, read again now that this one follows it (#495): changed, or the change offered.
        val recheck = if (split == null && c != null && result != null && elsewhere == null && ofLead && replaces == 0 && apostrophe == null && !identifier &&
            (next == " " || next in SPLIT_ENDS)) recheckBefore(c, out, trailing, entry) else null
        if (split != null) {
            // One entry for both words, in place of the word before's, as a merge's (#190); it keeps the
            // words before that one in its entry, when an earlier split put it there.
            onCommitted(CommittedWord(split.entry.typed + " " + typed, split.entry.committed + " " + out, corrected = true, touches = null,
                replaces = 1, id = split.id, startOfSentence = split.entry.startOfSentence, pickedUp = madeFrom, by = reading?.lead?.lang))
        } else if ((correctable || joinable) && late == null && behind == null) {
            // A word left open at a hyphen too: a join with the words after it takes its entry's place.
            // The word before changed: its entry, still the journal's last, is now the correction.
            if (recheck != null) {
                val e = recheck.earlier
                onCommitted(CommittedWord(e.typed, recheck.fix, corrected = true, touches = e.touches, replaces = 1, id = recheck.id,
                    startOfSentence = e.scoredAfter == BigramModel.START, by = reading?.lead?.lang))
            }
            // After a word that waits for its check, it is reported after it ([addWaiting]).
            if (waiting.isEmpty()) onCommitted(entry)
            lastEntry = entry
        }
        // Undo puts back the word as the field held it, in the alphabets it was typed in (#381): "tеh"
        // with a Russian "е", checked as "teh", comes back as typed, never as a "teh" never there.
        // After a split, the word before as typed, and this word as it is (#190); with the rest of the
        // entry before them as it is, so what is put back is what the journal then holds.
        undo = when {
            split != null -> Undo(split.entry.committed + " " + out + trailing, split.restored + " " + out, learnWord = split.word, unsplit = split.word)
            recheck != null -> recheckUndo(recheck, out, trailing, if (auto != null) Undo(out + trailing, asTyped, learnWord = typed) else null)
            auto != null && behind != null -> Undo(out + trailing, asTyped, learnWord = null, journaled = "", lastJournaled = false, behind = true)
            auto != null -> Undo(out + trailing, asTyped, learnWord = typed)
            else -> null
        }
        recheckMade = undo.takeIf { recheck != null }
        // Ended by a plain quote, which may turn out to be inside the word (#873): its correction is then taken back,
        // and without one its journal entry still becomes one that teaches nothing.
        val journaled = correctable && c != null && !address && !keptForMark
        if (next == "\"" && split == null && recheck == null && (auto != null || journaled && typed.last() in HEBREW_LETTERS)) {
            head = Head(typed, out, next, asTyped, startOfSentence = context == BigramModel.START)
        }
        // A word of an address is never merged with the words before it either; nor the words of a split.
        // A word left open at a hyphen stays there too: for a join ([hyphenParts]), and so a word before it
        // finished while the corrector loaded is still checked once it is there ([checkLate], #796).
        val mergeable = trailing == " " && (correctable || joinable) && !address && behind == null
        val before = when {
            split != null -> emptyList()
            // The word before as it is now, never read again.
            recheck != null -> previousWords.dropLast(1) + recheck.earlier.copy(committed = recheck.fix, result = null, locked = true)
            else -> previousWords
        }
        val finished = Previous(typed, out, late, asTyped, spaceTouch, identifier, entryStart = split?.entry,
            result = answered, scoredAfter = context, touches = touched, id = id, locked = typedBack || replaces > 0 || open, keyboardCapital = !own,
            said = if (answer != null) reading?.saidIn(answer.part) else around.said, lang = answer?.part?.lang)
        // A word of another language is never joined with the next one, nor read again after it.
        previousWords = if (mergeable && elsewhere == null) (before + finished).takeLast(MAX_MERGED - 1) else emptyList()
        if (next in ADDRESS_MARKS && trailing.isEmpty() && auto != null) {
            correctedAtMark = if (behind == null) CorrectedAtMark(typed, out, next, id, entry) else CorrectedAtMark(typed, out, next, id, entry, journal = emptyList())
        }
        if (late != null || waiting.isNotEmpty()) addWaiting(finished, lastEntry)
        // The corrector came while the words before this one were being typed.
        merger?.let(::checkLate)
        // The strip asked for its words before this word went in: now it may offer the fix (#495).
        if (recheckOffer != null) onWordChanged("")
    }

    /**
     * What an undo takes back after [recheck] changed the word before the one just finished, [shown] (that
     * word, [out], and the [trailing] space after it), when [own], its own correction, is not there to
     * undo: Backspace or the toolbar's Undo puts the word before back as it was typed, and that word is
     * learned when kept, as after any correction (#495). With [own], Backspace takes back that one as
     * always, and the toolbar's Undo both words, each as typed, as after a late check (#381).
     */
    private fun recheckUndo(recheck: RecheckDone, out: String, trailing: String, own: Undo?): Undo {
        val e = recheck.earlier
        val changed = recheck.fix + " " + out + trailing
        if (own == null) return Undo(changed, e.asTyped + " " + out, learnWord = e.typed, unasked = clock())
        return own.copy(whole = Undo(changed, e.asTyped + " " + own.original, learnWord = null))
    }

    /**
     * The word before the one just finished ([out], followed by [trailing]), read again now that this one
     * follows it ([Corrector.recheckBack], #495): "th" + "violin" is "the violin". Only the word right
     * before: the message eval found no change further back with word pairs. Never a word the user typed
     * back ([Previous.locked]); one picked or undone is not in [previousWords] at all. Nor a word checked
     * late (#285), one of an identifier or of a split's entry, nor a change the user rejected in this field
     * (#410). From [Corrector.Config.recheckMargin] it is changed in place, as a correction is: returned,
     * for the journal and the undo. From [Corrector.Config.recheckOfferMargin], or with autocorrect off,
     * it is only offered on the strip ([recheckOffered]); [last], this word's journal entry, is kept with
     * the offer. Logged as `recheck`, its `how`: "auto", "offer", "tap" (an offer taken) or "rejected".
     */
    private fun recheckBefore(c: Corrector, out: String, trailing: String, last: CommittedWord): RecheckDone? {
        val p = previousWords.lastOrNull() ?: return null
        if (p.late != null || p.identifier || p.locked || p.entryStart != null) return null
        val result = p.result ?: return null
        val expected = p.committed + " " + out + trailing
        val before = target.textBefore(CONTEXT_CHARS + expected.length)?.toString() ?: return null
        if (!before.endsWith(expected)) return null
        val start = before.length - expected.length
        // A piece of a token glued to the word before it with no space is not a word of its own: "t" of
        // "didn't", "th" of "x-th" or "a/th". Brackets and quotes before a word are no glue: "(th".
        if (before.substring(0, start).takeLastWhile { !it.isWhitespace() }.any { it.isLetterOrDigit() || isMark(it) }) return null
        val context = previousWordOf(before.substring(0, start), atFieldStart = before.length < CONTEXT_CHARS + expected.length)
        val back = c.recheckBack(result, p.committed, p.said ?: p.scoredAfter, p.readAfter(context), out) ?: return null
        // As the `word` event has them: the word as typed, and the word put in (here: or offered) for it.
        val fields = listOf<Pair<String, Any?>>(
            "typed" to p.asTyped, "committed" to back.word, "next" to out, "context" to context,
            "lead" to back.lead, "evidence" to back.evidence, "of" to p.id, "len" to p.asTyped.length,
        )
        if (rejectedHere(p.typed, back.word)) {
            trace("recheck", fields + listOf("made" to false, "how" to "rejected"))
            return null
        }
        if (!back.made || !autoCorrectEnabled || !mayPutIn(back.word, listOf(p.typed))) {
            trace("recheck", fields + listOf("made" to false, "how" to "offer"))
            recheckOffer = RecheckOffer(p.committed, back.word, " " + out + trailing, p.typed, p.touches, p.id, last, fields,
                startOfSentence = p.scoredAfter == BigramModel.START)
            return null
        }
        val id = takeWordId()
        trace("recheck", fields + listOf("made" to true, "how" to "auto", "n" to id))
        target.deleteBefore(expected.length)
        target.commit(back.word + " " + out + trailing)
        return RecheckDone(p, back.word, id)
    }

    /** The word before the last one changed by [recheckBefore]: as it was, the word put in, and the change's number. */
    private class RecheckDone(val earlier: Previous, val fix: String, val id: Int)

    /**
     * Whether the word starting at the cursor, after the [skip] letters picked up before it, is glued
     * to an identifier before it: right after a digit or [IDENTIFIER_GLUE] ("123|paris", "user_|paris",
     * "@|paris", "photos/|paris"), or after a period glued to a letter or digit ("visit.|london").
     * See [inIdentifier].
     */
    private fun gluedToIdentifier(skip: Int): Boolean {
        val before = target.textBefore(skip + 2)?.toString() ?: return false
        val glued = before.getOrNull(before.length - skip - 1) ?: return false
        if (glued.isDigit() || glued in IDENTIFIER_GLUE) return true
        val beforePeriod = before.getOrNull(before.length - skip - 2) ?: return false
        return glued.toString() == PERIOD && beforePeriod.isLetterOrDigit()
    }

    /**
     * The text glued before the word starting at the cursor, after the [skip] letters picked up before it, up to the last
     * whitespace; null when it cannot be read. The word is inside an address or a link when it is an address's start
     * ([isAddressHead], [inAddress]), and in an e-mail address when it is one ([AddressToken.isAddress], [inEmail]).
     */
    private fun headBefore(skip: Int): String? {
        val before = target.textBefore(skip + ADDRESS_LOOKBACK)?.toString() ?: return null
        if (before.length < skip) return null
        return before.substring(0, before.length - skip).takeLastWhile { !it.isWhitespace() }
    }

    /**
     * The corrector's word for [typed] ([result]), less the name's capitals when the word is part of an
     * [identifier] ("visit.london", "paris123", "i18n", #370): the spelling fix stays, but not one that puts a
     * space into it ("user_воттак", #986). Null when nothing is left to change. Used for words checked as they finish,
     * those checked late (#285) and the suggestion strip ([correctionOnSpace]) alike.
     */
    private fun autoCorrection(result: Corrector.Result, typed: String, identifier: Boolean): String? {
        val auto = result.autoCorrection ?: return null
        // Typed while the dictionary loaded, or in another language: "col·legi" is no typo of an English word (#994).
        if (typed.any { it in WordMarks.letters } && hasUncheckedMark(typed)) return null
        // The user rejected this very correction in this field: Space keeps the word (#410).
        if (rejectedHere(typed, auto) || typed.lowercase() to auto.lowercase() in undoneBehind || typedAgain.keeps(typed, auto)) return null
        if (identifier && splits(result, typed)) return null
        if (!result.capitalized || !identifier) return auto
        return withoutNameCapitals(typed, auto, result.casing).takeIf { it != typed }
    }

    /** The corrector would put a space into [typed]; not done in an identifier, where the word then teaches none (#986). */
    private fun splits(result: Corrector.Result?, typed: String): Boolean = ' ' in result?.autoCorrection.orEmpty() && ' ' !in typed

    // Snapshot the actual decision before the model, language or setting changes (#502).
    // A safety veto (name, other script, etc.) is not evidence for lowering the score threshold.
    private fun heldBack(c: Corrector?, result: Corrector.Result?): Set<String> {
        if (!autoCorrectEnabled || c == null || result == null || result.typedIsKnown || result.autoCorrection != null) return emptySet()
        when (result.kept) {
            Corrector.Kept.TYPED, Corrector.Kept.MARGIN, Corrector.Kept.COST, Corrector.Kept.FAR_SLIPS -> Unit
            else -> return emptySet()
        }
        return result.suggestions.asSequence().filter { it.kind == Corrector.Kind.CORRECTION }
            .map { c.casing.lower(it.text) }.filter(c::inDictionary).toSet()
    }

    /**
     * What Space would put in for the word being typed, given the corrector's [result] for it; null
     * to keep it as typed. The suggestion strip's middle word (LlmKeyboardService.renderSuggestions),
     * so it shows what Space commits: a word glued to an identifier before it ("user_paris") gets the
     * spelling fix without the name's capitals ([autoCorrection], #370), and a word inside an address
     * or a link ("visit.paris", "x@gmial") none at all ([inAddress], #411); nor does a word with a hyphen
     * at its start or end ("привет-", [hyphenAtEnd], #796) or one of another language typed on this page ([meantIn], #978).
     */
    fun correctionOnSpace(result: Corrector.Result): String? =
        if (inAddress || hyphenAtEnd(result.typed) || meantIn(currentWord, touches, around) != null || taughtIn(currentWord) != null ||
            // Space leaves such a word unchecked ("של״"): its fix is only offered, never shown as Space's (#1187).
            hasUncheckedMark(result.typed)) null
        else autoCorrection(result, result.typed, inIdentifier)?.takeIf { autoCorrectEnabled }

    /** [next], typed right after a word, continues an identifier ("paris|123", "paris|_", "paris|@"). */
    private fun continuesIdentifier(next: String): Boolean =
        next.firstOrNull()?.let { it.isDigit() || it in IDENTIFIER_GLUE } == true

    /**
     * [committed], the corrector's word for [typed] written as a name, without the name's capitals:
     * the spelling correction stays ("parsi" -> "paris"), and a first capital typed stays ("Youtube").
     * [casing] is of the language the word is from, which may be another one of the page (#1100).
     */
    private fun withoutNameCapitals(typed: String, committed: String, casing: Casing): String {
        val lower = casing.small(committed)
        return if (typed.first().isUpperCase()) lower.replaceFirstChar(casing::upper) else lower
    }

    /**
     * The key [key] typed right after a word corrected at a period or a colon ([correctedAtMark]): a
     * letter ([letter]), digit or identifier character after the period ("I." + "e", "YouTube." + "7",
     * "nmae." + "p", "nmae." + "@"), or a slash after the colon ("htpp:" + "/"), makes the text an
     * abbreviation, a file name, an address or a link, so the word goes back to what was typed (#370,
     * #411). Logged as `name_lowered` when only the name's capitals go, else as `address_kept`.
     */
    private fun restoreBeforeMark(key: String, letter: Boolean) {
        val at = correctedAtMark ?: return
        correctedAtMark = null
        val continues = if (at.mark == PERIOD) letter || continuesIdentifier(key) else key.startsWith(SLASH)
        if (!continues) return
        val shown = at.committed + at.mark
        if (target.textBefore(shown.length)?.toString() != shown) return
        target.deleteBefore(shown.length)
        target.commit(at.typed + at.mark)
        val casing = at.typed.equals(at.committed, ignoreCase = true)
        trace(if (casing) "name_lowered" else "address_kept", listOf("n" to at.id))
        // The text goes on as an address, a link, a file name or an abbreviation: its words carry the mark for the debug log, as
        // the words after the period do (#742).
        at.journal.forEach { onCommitted(it.copy(address = true)) }
        // What the letter starts may still turn out to be no address (#774). Not after a one-letter word:
        // "не т.е" and "at e.g" are the abbreviations of #377, and so are "т.е" and "и.о" typed alone.
        if (letter && !casing && at.mark == PERIOD && at.journal.isNotEmpty() && at.typed.substringAfterLast(' ').length > 1) keptAtMark = KeptAtMark(at, undo)
    }

    /**
     * The word after the period of [keptAtMark] was deleted back to the period: the word before it gets
     * its correction back ("щачем." -> "зачем.", #774), and all is as before the letter came: Backspace or
     * the toolbar's Undo takes the correction back, a letter makes the text an address again. Logged as
     * `address_dropped`, `how` "deleted". Not when the user rejected this correction in the field
     * ([rejectedHere], #410), nor when the text before the cursor is no longer the word put back.
     */
    private fun correctionBack() {
        val k = keptAtMark ?: return
        keptAtMark = null
        val at = k.at
        val shown = at.typed + at.mark
        if (rejectedHere(at.typed, at.committed) || target.textBefore(shown.length)?.toString() != shown) return
        target.deleteBefore(shown.length)
        target.commit(at.committed + at.mark)
        trace("address_dropped", listOf("n" to at.id, "how" to "deleted"))
        onCommitted(at.entry.copy(replaces = at.journal.size))
        correctedAtMark = at
        undo = k.undo
    }

    /**
     * The word after the period of [keptAtMark] is about to be finished by [next]: when it is one Cyrillic
     * or Hebrew letter and [next] is Space, Enter, a comma, "!" or "?", that letter was a slip of the finger
     * next to the period ("щачем.ю" -> "зачем.ю", #774), no domain or file name. The word before the period
     * gets its correction back now; the letter stays, as typed. Never a period after it ("т.е.", "и.о."),
     * never an abbreviation the language knows, never a correction the user rejected in the field
     * ([rejectedHere], #410). Logged as `address_dropped`, `how` "single". Returns what [strayUndo] needs
     * once the word is finished, or null when nothing changed. Ends [keptAtMark] either way.
     */
    private fun strayLetter(next: String): KeptAtMark? {
        val k = keptAtMark ?: return null
        keptAtMark = null
        val at = k.at
        val letter = currentWord.singleOrNull()?.takeIf { it.isLetter() } ?: return null
        if (next !in STRAY_ENDS || UnicodeScript.of(letter.code) !in STRAY_SCRIPTS) return null
        if (rejectedHere(at.typed, at.committed) || corrector()?.spellsAbbreviation(at.typed + at.mark + letter) == true) return null
        val shown = at.typed + at.mark + letter
        if (target.textBefore(shown.length)?.toString() != shown) return null
        target.setComposing("")
        target.deleteBefore(at.typed.length + at.mark.length)
        target.commit(at.committed + at.mark)
        trace("address_dropped", listOf("n" to at.id, "how" to "single"))
        onCommitted(at.entry.copy(replaces = at.journal.size))
        return KeptAtMark(at, null)
    }

    /**
     * After [strayLetter] gave a correction back and the stray letter was finished, followed by [tail]
     * (the space or mark that ended it): the toolbar's Undo takes that correction back again, as one step,
     * and the undo is kept or not as any other: kept, the correction is rejected in the field and the word
     * as typed takes the place of its journal entry, before the letter's ([Undo.entriesAfter]); Redo puts the
     * correction back, its entry still there. Backspace deletes as always: the last word is the letter, not
     * the correction.
     */
    private fun strayUndo(stray: KeptAtMark, tail: String) {
        val at = stray.at
        val after = (lastFinished?.committed ?: return) + tail
        // A word joined at the period ("при вет." -> "привет.") is several words put back, never learned as one.
        undo = Undo(at.committed, at.typed, learnWord = at.entry.typed.takeIf { ' ' !in it }, byBackspace = false,
            tail = at.mark + after, entriesAfter = if (lastEntry != null) 1 else 0)
    }

    /**
     * The corrector finished loading (#285): the words finished without it are checked now
     * ([checkLate]). While a word is being typed they wait until it is finished, so nothing changes
     * under it. Returns how far the cursor moved (the change in the length of the text before it; 0 when
     * the corrections kept the length), or null when the text did not change.
     */
    fun onCorrectorReady(): Int? {
        if (word.isNotEmpty()) return null
        val c = corrector() ?: return null
        return checkLate(c)
    }

    /**
     * Checks the words finished while the corrector loaded ([waiting], #285, #641), each once. They are found
     * from the cursor back in the text before it ([placesOf]), with only marks, digits and spaces between them;
     * a move or another field has let them go ([leaveWaiting]). A correction replaces the word in place, one
     * followed by a space only: a word ended by a mark or an emoji stays as typed, and is learned so (#1003).
     * Backspace right after a corrected last word puts back what was typed, as after any correction. The
     * `word` event of each check carries the word's number and `late`: "fixed", "kept" or "changed" (the
     * text was no longer as committed: the word stays unchecked, `word_deferred`).
     * Returns how far the cursor moved, or null when the text did not change (see [onCorrectorReady]).
     */
    private fun checkLate(c: Corrector): Int? {
        val words = waiting
        if (words.isEmpty()) return null
        waiting = emptyList()
        val asked = words.sumOf { it.word.committed.length + MAX_GAP } + CONTEXT_CHARS
        val before = target.textBefore(asked)?.toString().orEmpty()
        val starts = placesOf(words, before, cut = before.length >= asked)
        val first = words.size - starts.size
        val now = words.map { it.word.copy(late = null) }.toMutableList()
        val entered = BooleanArray(words.size) // which of them the journal gets
        val elsewhere = ArrayList<Previous>() // those of another language, typed on the wrong page (#978)
        fun startOf(i: Int) = starts[i - first]
        fun gapAfter(i: Int) = before.substring(startOf(i) + words[i].word.committed.length, if (i < words.lastIndex) startOf(i + 1) else before.length)
        val typedLast = typedAt
        for ((i, w) in words.withIndex()) {
            val p = w.word
            val late = p.late
            typedAt = w.typedAt
            if (late == null) {
                around = w.around
                entered[i] = report(w)
                continue
            }
            if (i < first) {
                trace("word", listOf(
                    "n" to late.id, "len" to p.typed.length, "corrected" to false,
                    // Still unchecked, for the reason it was then (the corrector is there now).
                    "why" to "loading", "checked" to false, "late" to "changed",
                ))
                report(w)
                continue
            }
            // A mark this language does not write like a letter: neither checked nor learned, as on the spot (#994).
            if (hasUncheckedMark(p.typed, c.letterMarks)) {
                trace("word", listOf(
                    "n" to late.id, "len" to p.typed.length, "corrected" to false,
                    "why" to "marks", "checked" to false, "late" to "kept",
                ))
                continue
            }
            // The word right before it as it is now, corrected or not.
            val joined = i > first && gapAfter(i - 1) == " "
            val context = if (joined) now[i - 1].committed else late.context
            val cue = if (joined) context else late.cue
            // As on the spot (#978), by the text as it is now: the last word of its own language, and whether it is one of this page at all.
            val text = before.substring(0, startOf(first)) + (first until i).joinToString("") { now[it].committed + gapAfter(it) }
            around = wordBefore(text, atFieldStart = before.length < asked) // the learner asks for its language with it ([languageOf])
            val said = around.takeIf { it.word == context }?.said
            val wrongPage = languagesNow()?.let { late.unread.onWrongPage(it, p.asTyped, late.touches) } == true
            val apart = wrongPage || languagesNow()?.taughtIn(p.asTyped) != null
            if (apart) elsewhere += p
            val started = System.nanoTime()
            val reading = reading(around.copy(word = context, cue = cue), late.chosen)
            val answer = reading?.correct(p.typed, late.touches, late.autoCapital, late.ownCapital)
            val result = answer?.own ?: c.correct(p.typed, context, late.touches, late.autoCapital, cue, late.ownCapital, said)
            val correctMs = (System.nanoTime() - started) / NANOS_PER_MS
            val free = gapAfter(i).startsWith(' ') && before.getOrNull(startOf(i) - 1)?.let(::endsWord) != false
            val out = autoCorrection(result, p.typed, late.identifier)?.takeIf { free && !apart && autoCorrectEnabled && it != p.committed }
                ?: p.committed
            val corrected = out != p.committed
            trace("word", listOf(
                "typed" to p.typed,
                "n" to late.id,
                "len" to p.typed.length,
                "context" to context,
                "committed" to out,
                "corrected" to corrected,
                // Written as a name, as when checked on the spot (#370): a flag, never the word.
                "capitalized" to (corrected && result.capitalized && !late.identifier),
                "nameCue" to (corrected && result.nameCue && !late.identifier),
                "why" to if (apart) "otherLanguage" else result.kept?.tag,
                "checked" to true,
                "known" to result.typedIsKnown,
                "typedScore" to result.typedScore,
                "candidates" to result.candidates().map { listOf(it.text, it.kind.name, it.score, it.cost) },
                "ms" to correctMs,
                "late" to if (corrected) "fixed" else "kept",
            ))
            val keptForMark = late.unread.keptForMark(c, p.typed) || late.mark == PERIOD && reading?.keepsAtPeriod(p.typed, late.ownCapital) == true ||
                late.mark == PERIOD && !apart && (answer?.part?.corrector ?: c).isCutShort(result)
            entered[i] = w.learn
            if (w.learn) {
                onCommitted(CommittedWord(p.typed, out, corrected = corrected, touches = late.touches, id = late.id,
                    heldBack = heldBack(answer?.part?.corrector ?: c, result), startOfSentence = context == BigramModel.START, pickedUp = late.pickedUp, by = answer?.part?.lang,
                    shortForm = !corrected && (wrongPage || keptForMark || late.identifier && splits(result, p.typed))))
                // A plain quote may turn out to be inside the word, as when it is checked on the spot (#873).
                if (i == words.lastIndex && late.mark == "\"" && gapAfter(i) == "\"" && !keptForMark && !wrongPage && p.typed.last() in HEBREW_LETTERS) {
                    head = Head(p.typed, out, late.mark, p.asTyped, startOfSentence = context == BigramModel.START)
                }
            }
            now[i] = now[i].copy(committed = out, said = if (answer != null) reading?.saidIn(answer.part) else said, lang = answer?.part?.lang)
        }
        typedAt = typedLast
        // A word of another language is never joined with the next one, nor are the words before it (#978).
        val after = previousWords.indexOfLast { p -> elsewhere.any { it === p } } + 1
        previousWords = previousWords.drop(after).map { p -> words.indexOfFirst { it.word === p }.let { if (it >= 0) now[it] else p } }
        val from = now.indices.firstOrNull { now[it].committed != words[it].word.committed }
            ?: return if (latePrefix(words.last())) 0 else null
        val removed = before.length - startOf(from)
        val replacement = (from..now.lastIndex).joinToString("") { now[it].committed + gapAfter(it) }
        writingLate = true
        try {
            target.deleteBefore(removed)
            target.commit(replacement)
        } finally {
            writingLate = false
        }
        // Backspace puts the last word back as typed when it was corrected now, as after any correction,
        // whether or not the word before it was corrected too: in the alphabets it was typed in (#381),
        // even when it went in as one alphabet while the corrector loaded. The toolbar's Undo takes back
        // all the words from the first one changed, each as typed, whichever of them changed (#381).
        // Only the one space after the last word goes with it: anything else there stays.
        val last = now.last()
        val tail = gapAfter(now.lastIndex)
        val kept = tail.takeIf { it != " " }.orEmpty()
        // The words from [start] on with a journal entry, as typed; none when no word with one was corrected.
        fun journaled(start: Int): String {
            val range = start..now.lastIndex
            if (range.none { entered[it] && now[it].committed != words[it].word.committed }) return ""
            return range.filter { entered[it] }.joinToString(" ") { now[it].asTyped }
        }
        val lastEntered = entered.last()
        val whole = if (from < now.lastIndex) {
            Undo(replacement, (from until now.lastIndex).joinToString("") { now[it].asTyped + gapAfter(it) } + last.asTyped + kept, learnWord = null,
                journaled = journaled(from), lastJournaled = lastEntered)
        } else {
            null
        }
        val lastFixed = last.committed != words.last().word.committed
        val made = undo
        undo = when {
            // The word just finished was corrected on the spot: its own undo stays Backspace's.
            made != null -> if (whole != null) made.copy(whole = whole) else made
            else -> Undo(last.committed + tail, last.asTyped + kept, learnWord = last.typed.takeIf { lastFixed && words.last().learn }, whole = whole,
                byBackspace = lastFixed && tail == " ", journaled = journaled(now.lastIndex), lastJournaled = lastEntered,
                unasked = clock())
        }
        // The mark that ends the word just finished is not in yet: the toolbar's Undo keeps it ([onSeparator]).
        if (whole != null) recheckMade = undo
        latePrefix(words.last())
        return replacement.length - removed
    }

    /** The prefix that waited with the last word, [w], now that it is checked. Not when more was typed after it. Returns whether the text changed. */
    private fun latePrefix(w: Waiting): Boolean {
        val p = w.prefix ?: return false
        writingLate = true
        val made = try { fixPrefix(p.slip, p.trailing, p.mark, w.word.id) } finally { writingLate = false }
        if (recheckOffer != null) onWordChanged("")
        return made
    }
    /**
     * Where the last of [words] start in [before], the text up to the cursor, in their order: from the last word
     * back, for as long as each is still there as committed, with no letters between them. [cut]: the text may
     * go on before [before], so a word at its very start may be only the end of one.
     */
    private fun placesOf(words: List<Waiting>, before: String, cut: Boolean): List<Int> {
        val starts = ArrayList<Int>(words.size)
        var end = before.length
        for (w in words.asReversed()) {
            val text = w.word.committed
            while (!before.startsWith(text, end - text.length)) {
                if (end == 0 || inWord(before, end)) return starts.asReversed()
                end--
            }
            val start = end - text.length
            if (if (start == 0) cut else inWord(before, start)) break
            starts += start
            end = start
        }
        return starts.asReversed()
    }

    /** A letter ends right before [end], its marks included; the marks of an emoji ("❤️", "1️⃣") are of no word. */
    private fun inWord(text: String, end: Int): Boolean {
        var i = end
        while (i > 0 && isMark(text[i - 1])) i--
        return i > 0 && text[i - 1].isLetter()
    }

    /** The words of [waiting] cannot be checked any more (a move, another field): they stay as typed, and are learned so. */
    private fun leaveWaiting() {
        val left = waiting
        waiting = emptyList()
        left.forEach(::report)
    }

    /** [w] goes to the learner: with its own entry, or, never checked, as typed. False when it has none to give. */
    private fun report(w: Waiting): Boolean {
        val p = w.word
        val late = p.late
        if (late != null) trace("word_deferred", listOf("n" to late.id, "len" to p.typed.length))
        if (!w.learn) return false
        val entry = if (late == null) w.entry else CommittedWord(p.typed, p.committed, corrected = false, touches = late.touches, id = late.id,
            startOfSentence = late.context == BigramModel.START, unread = late.unread, pickedUp = late.pickedUp)
        // The learner asks for its language now: by the words before this one, not by those before the word at the cursor.
        val atCursor = around
        val typedLast = typedAt
        typedAt = w.typedAt
        around = w.around.takeIf { late == null || it.langs.isNotEmpty() }
            ?: WordBefore(null, null, null, languagesNow()?.ofAll(w.around.words).orEmpty(), w.around.words)
        entry?.let(onCommitted)
        around = atCursor
        typedAt = typedLast
        return entry != null
    }

    /** [p] waits for its check, or its [entry] for the words before it; the oldest goes when too many do. */
    private fun addWaiting(p: Previous, entry: CommittedWord?, learn: Boolean = learningEnabled) {
        waiting = waiting + Waiting(p, entry, learn, around, typedAt)
        if (waiting.size <= MAX_WAITING) return
        val oldest = waiting.first()
        waiting = waiting.drop(1)
        report(oldest)
    }

    /**
     * The last [parts] words before the cursor became one, [p] with the journal [entry]. None of them that still
     * waited has an entry of its own to replace; words before them that wait are reported first (#641).
     */
    private fun commitJoined(entry: CommittedWord, parts: Int, p: Previous) {
        val joined = waiting.takeLast(parts)
        val learn = joined.all { it.learn }
        if (joined.any { it.typedAt == null }) typedAt = null // one of them does not count, so the word they make does not
        waiting = waiting.dropLast(parts)
        when {
            waiting.isNotEmpty() -> addWaiting(p, entry, learn && learningEnabled)
            learn -> onCommitted(entry)
        }
    }

    /** A letter right after the apostrophe or quote that ended the last word: "don" of "don't" and "צה" of "צה"ל" are no words. */
    private fun noWordAtMark() {
        val last = waiting.lastOrNull() ?: return
        val mark = last.word.late?.mark ?: return
        if (mark != "\"" && !(mark.length == 1 && mark[0] in APOSTROPHES)) return
        waiting = waiting.dropLast(1) + Waiting(last.word.copy(late = null), entry = null, last.learn, last.around, last.typedAt)
    }

    /** [hasUncheckedMark] for the language [word] is typed in; while its dictionary loads, for any on the phone. */
    private fun hasUncheckedMark(word: String): Boolean =
        (word.any(::isMark) || ArabicLetters.isOnlyMarks(word)) && hasUncheckedMark(word, corrector()?.letterMarks ?: WordMarks.letters)

    /** Why a word was committed without the corrector looking at it (the debug log's `why`, #245). */
    private fun whyUnchecked(typed: String, emoticon: Boolean, address: Boolean, cut: Boolean): String = when {
        !correctionEnabled -> "off"
        cut -> "cut"
        fragment -> "fragment"
        hasUncheckedMark(typed) -> "marks"
        emoticon -> "emoticon"
        hyphenAtEnd(typed) -> "hyphen"
        address -> "address"
        else -> whyNoCorrector()
    }

    /**
     * A [fragment] typed onto the letters of a word in another alphabet ("sh" + Russian "о", #245):
     * when the whole word can be put in one alphabet ([ScriptNormalizer]), its letters before the
     * fragment are taken out of the editor and the whole word is returned, to be committed in their
     * place. Null when the text stays as typed.
     */
    private fun unmixFragment(fragment: String): String? {
        // The fragment is still in the editor as composing text, right before the cursor.
        val before = target.textBefore(MAX_PICKED_UP + 1)?.toString() ?: return null
        if (!before.endsWith(fragment)) return null
        val whole = before.takeLastWhile(::isWordChar)
        if (whole.length > MAX_PICKED_UP) return null // the word may be cut off
        val fixed = ScriptNormalizer.normalize(whole, script)
        if (fixed == whole) return null
        target.setComposing("")
        target.deleteBefore(whole.length - fragment.length)
        return fixed
    }

    /**
     * The word after an apostrophe is finished: when it is a contraction ending ("m", "ve", "ll") or
     * nothing ("dogs'"), the word before the apostrophe gets its waiting correction ("o'm" -> "i'm").
     * A longer [rest] is a word of its own ("o'clock"), and both parts stay as typed. [address]: the word goes on into an
     * address or a link ("o'm@site"), so its journal entry carries the mark for the debug log, as every word of one does (#742).
     */
    private fun finishContraction(head: Head, rest: String, trailing: String, address: Boolean): Boolean {
        if (rest.length > CONTRACTION_END_MAX || head.apostrophe == "\"") return false
        val typed = head.typed + head.apostrophe + rest
        if (target.textBefore(typed.length)?.toString() != typed) return false
        // A word the dictionary has with its apostrophe ("ריצ'רד") is left as typed: its head alone ("ריצ") is no word (#761).
        if (corrector()?.isListedWhole(typed) == true) return false
        // A short form typed with a geresh ("רח'", "עמ'") is the abbreviation, not a word one slip away (#873).
        if (corrector()?.keepsAtGeresh(typed) == true) return false
        val fixed = head.corrected + head.apostrophe + rest
        word.setLength(0)
        touches.clear()
        onWordChanged("")
        target.setComposing("")
        target.deleteBefore(head.typed.length + head.apostrophe.length)
        target.commit(fixed + trailing)
        val id = takeWordId()
        trace("contraction", listOf("typed" to typed, "committed" to fixed, "n" to id))
        // Replaces the head's journal entry, which recorded it as typed.
        onCommitted(CommittedWord(head.typed, head.corrected, corrected = true, touches = null, replaces = 1, id = id, address = address,
            startOfSentence = head.startOfSentence))
        // Undo puts back the very letters typed, in the alphabets they were typed in (#381).
        undo = Undo(fixed + trailing, head.asTyped + head.apostrophe + rest, learnWord = head.typed)
        previousWords = emptyList()
        return true
    }

    /**
     * Joins the word being finished with the previous one or two words when the spaces between them
     * were accidents ("пр ивет", "при в ет", "бол шое" with the space hit instead of "ь"). Not a name the
     * list keeps only for a capital typed by hand ([Corrector.isCapitalOnly]) where the user's own Shift
     * ([own]) typed it: "и Юля" is no "июля" (#743).
     */
    private fun mergeAccidentalSpaces(c: Corrector, typed: String, asTyped: String, trailing: String, next: String, own: Boolean, madeFrom: String?): Boolean {
        if (own && typed.drop(1).none(Char::isUpperCase) && c.isCapitalOnly(typed)) return false
        for (n in previousWords.size downTo 1) { // the longest run first
            val parts = previousWords.takeLast(n)
            // A word that ends a split's journal entry (#190) is not merged: the merge would take that whole entry's place.
            if (parts.any { it.entryStart != null }) continue
            // The word being typed is still in the editor as composing text, right before the cursor, as
            // typed: in the alphabets it was typed in (#381), not yet the one it is checked in.
            val expected = parts.joinToString(" ") { it.committed } + " " + asTyped
            val before = target.textBefore(CONTEXT_CHARS + expected.length)?.toString() ?: continue
            if (!before.endsWith(expected)) continue
            // "didn't he": the "t" is glued to an apostrophe, it is not a fragment of "the".
            val start = before.length - expected.length
            if (start > 0 && !before[start - 1].isWhitespace()) continue
            val context = previousWordOf(
                before.substring(0, before.length - expected.length),
                atFieldStart = before.length < CONTEXT_CHARS + expected.length,
            )
            val tokens = parts.map { it.typed } + typed
            // Judge what was typed: "пр ивет" is "привет" even if "пр" was already corrected to "по".
            // And what went in: "ро" corrected to "по", then "ом", is "потом", not "ромом" (#507).
            // With a hyphen at a word's edge, only a hyphenated word the dictionary has ([Corrector.typedHyphenWord]):
            // "кто -то" is "кто-то", "e - mail" is "e-mail"; "hello - hello" and "- hello" stay as typed (#796).
            val merged = (if (tokens.any(::hyphenAtEnd)) hyphenParts(tokens)?.let { c.typedHyphenWord(it, spaceAfter = tokens.size == 2 && !typed.startsWith('-')) }
                else c.tryMerge(tokens, parts[0].readAfter(context), parts.map { it.committed } + typed))
                ?.takeIf { mayPutIn(it, tokens) } ?: continue
            // The user undid this very merge in this field (#410): the words stay apart.
            if (rejectedHere(parts.joinToString(" ") { it.typed } + " " + typed, merged)) continue
            val id = takeWordId()
            trace("merge", listOf("parts" to (parts.map { it.typed } + typed), "context" to context, "merged" to merged, "n" to id))
            target.setComposing("")
            target.deleteBefore(expected.length - asTyped.length)
            target.commit(merged + trailing)
            // Undo puts back the very letters typed, in the alphabets they were typed in (#381).
            undo = Undo(merged + trailing, parts.joinToString(" ") { it.asTyped } + " " + asTyped, learnWord = null)
            // A part still waiting for its check has no entry to replace (#641).
            val entry = CommittedWord(parts.joinToString(" ") { it.typed } + " " + typed, merged, corrected = true, touches = null, replaces = parts.count { p -> waiting.none { it.word === p } }, id = id,
                startOfSentence = context == BigramModel.START, pickedUp = madeFrom, by = leading?.lead?.lang)
            commitJoined(entry, n, Previous(merged, merged, asTyped = parts.joinToString(" ") { it.asTyped } + " " + asTyped))
            previousWords = emptyList()
            // "не т." + "е": the words were an abbreviation after a word, put back if a letter follows (#377).
            if (next == PERIOD && trailing.isEmpty()) {
                val words = parts.map { CommittedWord(it.typed, it.committed, corrected = it.committed != it.typed, touches = null, id = id) } +
                    CommittedWord(typed, asTyped, corrected = false, touches = null, id = id, pickedUp = madeFrom)
                correctedAtMark = CorrectedAtMark(expected, merged, PERIOD, id, entry,
                    journal = listOf(words[0].copy(replaces = 1, startOfSentence = context == BigramModel.START)) + words.drop(1))
            }
            return true
        }
        return false
    }

    /**
     * The dictionary searches [mergeAccidentalSpaces] needs once the word being typed ends, for another thread to run
     * ahead (#1177): [c] keeps what they find, so the key that ends the word does not search on the main thread.
     * [c] is the corrector the word will be read by. The text is not read and nothing is decided here. Null when no
     * merge will be looked for. It stops before the next search once its argument says that nobody waits for it.
     */
    fun mergesAhead(c: Corrector): ((wanted: () -> Boolean) -> Unit)? {
        val asTyped = currentWord
        if (!correctionEnabled || !autoCorrectEnabled || attached || inAddress || asTyped.isEmpty() || hasUncheckedMark(asTyped)) return null
        val typed = unmixed(asTyped)
        val runs = (previousWords.size downTo 1).map(previousWords::takeLast)
            .filter { parts -> parts.none { it.entryStart != null || hyphenAtEnd(it.typed) } }
        if (runs.isEmpty() || hyphenAtEnd(typed)) return null
        return { wanted ->
            // The longest run first, and no further once one is joined, as the merge itself goes.
            runs.firstOrNull { parts ->
                !wanted() || c.tryMerge(parts.map { it.typed } + typed, parts[0].run { said ?: scoredAfter }, parts.map { it.committed } + typed) != null
            }
        }
    }

    /**
     * The word before the one just finished, put in as typed with one space after it (a dictionary word, or one no list has, #414), split in two now that the word after it ([out], typed as [typed], followed by [trailing])
     * shows it was two words (#190): "атак" + "вообще" is "а так вообще" ([Corrector.splitBack]). The
     * word before is read in the context of the word before it, as the corrector reads every word.
     * Logged as `split_back` with the split's lead over the word, when it is made and when it leads
     * but not by enough (`why`: "margin") or the user undid it in this field (`why`: "rejected").
     * Returns what was split, or null when the text stays as it is.
     */
    private fun splitBefore(c: Corrector, typed: String, out: String, trailing: String): SplitDone? {
        val p = previousWords.lastOrNull() ?: return null
        // A word corrected on its own, or checked late, was already judged as it went in. A word glued to an
        // identifier before it ("user_какты", "photos/какты") is a part of that identifier. A word left open at
        // a hyphen ("атак-") is the user's as typed (#796).
        if (p.late != null || p.committed != p.typed || p.identifier || hyphenAtEnd(p.typed)) return null
        val expected = p.committed + " " + out + trailing
        val before = target.textBefore(CONTEXT_CHARS + expected.length)?.toString() ?: return null
        if (!before.endsWith(expected)) return null
        val start = before.length - expected.length
        // "didn't he": "t" glued to an apostrophe is not a word of its own.
        if (start > 0 && !endsWord(before[start - 1])) return null
        val context = previousWordOf(before.substring(0, start), atFieldStart = before.length < CONTEXT_CHARS + expected.length)
        // A word no list has is weighed by what the corrector gave for it, unless the user typed it back or the word before it changed (#414).
        val after = p.readAfter(context)
        val kept = p.result?.takeIf { !p.locked && after == (p.said ?: p.scoredAfter) }
        val s = c.splitBack(p.typed, after, out, kept, p.keyboardCapital)?.takeIf { mayPutIn(it.split, listOf(p.typed)) } ?: return null
        // The journal entry the split takes the place of: the word before's, with the words before it there.
        val earlier = p.entryStart
        val entry = EntryStart(
            listOfNotNull(earlier?.typed, p.typed).joinToString(" "), listOfNotNull(earlier?.committed, s.split).joinToString(" "),
            startOfSentence = earlier?.startOfSentence ?: (context == BigramModel.START),
        )
        // The user undid this very split in this field (#410), the entry as the journal had it: the word stays.
        val rejected = s.made && (p.typed.lowercase() in unsplitHere || rejectedHere(p.typed, s.split) ||
            rejectedHere(entry.typed + " " + typed, entry.committed + " " + out))
        fun log(made: Boolean, why: String?, id: Int?) = trace("split_back", listOf(
            "typed" to p.typed, "split" to s.split, "next" to out, "context" to context, "lead" to s.lead,
            "made" to made, "why" to why, "n" to id,
        ))
        if (!s.made || rejected) {
            if (s.lead > 0) log(made = false, why = if (rejected) "rejected" else "margin", id = null)
            return null
        }
        val id = takeWordId()
        log(made = true, why = null, id = id)
        target.deleteBefore(expected.length)
        target.commit(s.split + " " + out + trailing)
        return SplitDone(entry, listOfNotNull(earlier?.committed, p.asTyped).joinToString(" "), id, p.typed)
    }

    /**
     * A word split by [splitBefore]: the journal [entry] it ends (the words before it there, then the two it
     * became); [restored], what an undo puts in that entry's place (the word as typed after the rest of
     * the entry as it is); and the split's number.
     */
    private class SplitDone(val entry: EntryStart, val restored: String, val id: Int, val word: String)

    /**
     * "кто–то": a dash typed in place of a hyphen (an en or em dash, a minus sign) between the word
     * before and the one being finished, when the dictionary has them as one hyphenated word (#177).
     */
    private fun joinWrongDash(c: Corrector, typed: String, asTyped: String, trailing: String, dashed: Previous?, madeFrom: String?): Boolean {
        // The word being typed is in the editor as composing text, as typed (#381).
        val before = target.textBefore(CONTEXT_CHARS + asTyped.length)?.toString() ?: return false
        if (!before.endsWith(asTyped)) return false
        val head = before.substring(0, before.length - asTyped.length)
        if (head.length < 2 || head.last() !in WRONG_DASHES) return false
        val start = lettersStart(head, head.length - 1)
        // The word may be cut off by the start of what the editor returned.
        if (start == 0 && before.length == CONTEXT_CHARS + asTyped.length) return false
        val first = head.substring(start, head.length - 1)
        if (first.isEmpty()) return false
        val word = c.hyphenWord(listOf(first, typed))?.takeIf { mayPutIn(it, listOf(first, typed)) } ?: return false
        val original = first + head.last() + typed
        // The user undid this very join in this field (#410): the dash stays.
        if (rejectedHere(original, word)) return false
        val id = takeWordId()
        trace("dash_join", listOf("typed" to original, "joined" to word, "n" to id))
        target.setComposing("")
        target.deleteBefore(first.length + 1)
        target.commit(word + trailing)
        // Undo puts back both words as typed, in their alphabets (#381): the one before the dash as it was
        // typed when the keyboard finished it right before the dash ([wordBeforeDash]), else as the field holds it.
        val firstAsTyped = dashed?.takeIf { it.committed == first }?.asTyped ?: first
        undo = Undo(word + trailing, firstAsTyped + head.last() + asTyped, learnWord = null)
        // Replaces the journal entry of the word before the dash; one still waiting for its check has none (#641).
        commitJoined(
            CommittedWord(original, word, corrected = true, touches = null, replaces = if (waiting.isEmpty()) 1 else 0, id = id, pickedUp = madeFrom, by = leading?.lead?.lang),
            parts = if (waiting.lastOrNull()?.word?.committed == first) 1 else 0,
            Previous(word, word, asTyped = firstAsTyped + head.last() + asTyped),
        )
        previousWords = emptyList()
        return true
    }

    companion object {
        private const val CONTEXT_CHARS = 48
        /** The longest word a letter or Backspace picks up again; a longer run may be cut off. */
        private const val MAX_PICKED_UP = 48
        /** The letters that number the items of a Hebrew list, from one to ten: before a hyphen they may be meant (#1168). */
        private const val LIST_LETTERS = "אבגדהוזחטי"

        private fun isLatin(c: Char): Boolean = c.isLetter() && UnicodeScript.of(c.code) == UnicodeScript.LATIN

        /** Dashes typed where a word's hyphen belongs: figure, en and em dash, horizontal bar, minus. */
        internal const val WRONG_DASHES = "‒–—―−"
        /** Words kept for the late check (#641): the seconds a dictionary loads, and few enough to check at once. */
        private const val MAX_WAITING = 20
        /** Characters read for the marks and spaces after each of them. */
        private const val MAX_GAP = 12
        private const val NANOS_PER_MS = 1_000_000L
        /**
         * How long after a correction that came by itself Backspace only deletes (#1056). In the logs one came 0.33 s
         * after it, meant for the slip seen before. Seeing a change nobody asked for, deciding and reaching the key takes
         * well over half a second; keys typed on in rhythm are 0.2 to 0.4 s apart. Longer, and a real undo would be lost.
         */
        internal const val UNSEEN_MS = 700L
        /** Word numbers ([takeWordId]) run from 1 to this, then start again: far more than a journal holds. */
        private const val MAX_WORD_ID = 9999
        /** At most this many tokens are joined into one word. */
        private const val MAX_MERGED = 3
        /** The typewriter apostrophe and the typographic one. */
        internal const val APOSTROPHES = "'’"
        private val HEBREW_LETTERS = 'א'..'ת'
        private const val PERIOD = "."
        private const val SLASH = "/"
        /** Marks a corrected word may end at before an address goes on: "nmae.|x@host", "htpp:|//" (#411). */
        private val ADDRESS_MARKS = setOf(PERIOD, ":")
        /** What Enter is, for the marks a word may end at. */
        private const val ENTER = "\n"
        /**
         * What may end a stray letter after a corrected word's period (#774): never a period, which makes
         * "т.е." and "и.о." of any letters.
         */
        private val STRAY_ENDS = setOf(" ", ENTER, ",", "!", "?")
        /** The alphabets a domain or a file extension is never one letter of (#774). */
        private val STRAY_SCRIPTS = setOf(UnicodeScript.CYRILLIC, UnicodeScript.HEBREW)
        /** How far back the text glued before a word is read to tell whether it is an address (#411). */
        private const val ADDRESS_LOOKBACK = 64
        /** Characters that glue words into an identifier, a user name, an address or a path (#370). */
        private const val IDENTIFIER_GLUE = "_@＠﹫/\\"
        /** The longest contraction ending: "m", "s", "t", "d", "re", "ve", "ll". */
        private const val CONTRACTION_END_MAX = 2
        /** Marks written inside a word in any known language (Hebrew geresh and gershayim): part of a word, like a letter. */
        val WORD_MARKS: String get() = WordMarks.all

        /** A mark inside a word: a [WordMarks] mark (geresh, gershayim) or a combining mark (stress mark, dagesh). */
        internal fun isMark(c: Char): Boolean = c in WordMarks || Accents.isCombiningMark(c)

        /**
         * Whether [word] has a mark that keeps it as typed: any but one of [letterMarks] between two letters
         * ("col·legi", #994). A "·" alone, or at an end of the word, is no letter of it. The vowel marks of Arabic script
         * keep nothing as typed: the word is looked up without them ([ArabicLetters], #1291). With no letter at all they are
         * no word, as a tatweel typed for a dash ([ArabicLetters.isOnlyMarks]).
         */
        internal fun hasUncheckedMark(word: String, letterMarks: String): Boolean = ArabicLetters.isOnlyMarks(word) || word.indices.any { i ->
            isMark(word[i]) && !ArabicLetters.isVowelMark(word[i]) &&
                !(word[i] in letterMarks && word.getOrNull(i - 1)?.let(::isLetterOrVowel) == true && word.getOrNull(i + 1)?.isLetter() == true)
        }

        /** A letter, or a vowel mark of Arabic script on one (#1291). */
        private fun isLetterOrVowel(c: Char): Boolean = c.isLetter() || ArabicLetters.isVowelMark(c)

        /** A character that belongs to a word: a letter or a mark inside a word ([isMark]). */
        internal fun isWordChar(c: Char): Boolean = c.isLetter() || isMark(c)

        /**
         * A word typed with a hyphen at its start or end ("пред-", "-то", "-"): a part of a word the user
         * leaves open, kept as typed. Hyphens inside ("кто-то") are checked as always (#796).
         */
        private fun hyphenAtEnd(word: String): Boolean = word.startsWith('-') || word.endsWith('-')

        /**
         * The parts of a hyphenated word typed as [tokens] with a space beside each hyphen ("кто" "-то",
         * "как" "-" "то", "по-" "моему"): every two tokens meet at one hyphen, and the whole is left open at
         * neither end. Null for any other tokens ("- hello", "кто то-", "при вет-", "кто- -то"), #796.
         */
        private fun hyphenParts(tokens: List<String>): List<String>? {
            val whole = tokens.joinToString("")
            if (hyphenAtEnd(whole) || "--" in whole) return null
            if (tokens.zipWithNext().any { (a, b) -> !a.endsWith('-') && !b.startsWith('-') }) return null
            return whole.split('-')
        }

        /**
         * Whether [head], the text glued right before a word (from the last whitespace on), starts an
         * e-mail address or a link, so the word is part of it (#411): it has an "@" ("name@|gmail") or
         * a "://" ("https://|host"), or a period right after a letter or digit that a letter, digit or
         * the word itself follows, with a letter somewhere before it ("name.|part", "www.|site",
         * "host.com/|path", "e.|g", "т.|е"). Numbers alone are not: "3.|5kg", "1.|Buy". Any alphabet.
         */
        internal fun isAddressHead(head: String): Boolean {
            // Also the fullwidth and the small at sign (#742).
            if (head.any(AddressToken::isAt) || "://" in head) return true
            for (i in 1 until head.length) {
                if (head[i].toString() != PERIOD || !head[i - 1].isLetterOrDigit()) continue
                val after = head.getOrNull(i + 1)
                if ((after == null || after.isLetterOrDigit()) && (0 until i).any { head[it].isLetter() }) return true
            }
            return false
        }

        /** A character that can follow a word's end: whitespace or punctuation, not a letter, digit or apostrophe. */
        private fun endsWord(c: Char): Boolean = !(c.isLetterOrDigit() || isMark(c) || c in APOSTROPHES)
        /** Punctuation that sticks to the word before it. */
        private val CLOSING_PUNCT = setOf(".", ",", "!", "?", ";", ":", "…", "،", "؛", "؟", "۔")
        /**
         * Punctuation that ends a word as a word, so the word before it may be split by it (#190), as
         * after a space: not a colon (an emoji code may follow), a hyphen or an apostrophe.
         */
        private val SPLIT_ENDS = setOf(".", ",", "!", "?", ";", "…", "،", "؛", "؟", "۔")
        /** Closing marks that punctuation sticks to, like a letter: "(да) ." -> "(да)." */
        private val GLUE_AFTER = ")]}»\"'%"
        private const val MAX_GLUED_SPACES = 2
        /** Punctuation that also starts a smiley (":)", ";)"), so a space typed before it stays. */
        private val SMILEY_START = setOf(":", ";")
        private const val SENTENCE_END = ".!?؟۔\n"

        /**
         * The word before an address comma at the end of [text] ("привет, " of "привет, роза"), which a
         * person's name that is also a word is read after (#643); null when [text] ends otherwise.
         * [previousWordOf] gives none there, so the context model never reads across the comma.
         */
        internal fun cueWordOf(text: String, atFieldStart: Boolean): String? {
            val trimmed = text.trimEnd(' ')
            if (!trimmed.endsWith(',') && !trimmed.endsWith('،')) return null
            return previousWordOf(trimmed.dropLast(1), atFieldStart)?.takeIf { it != BigramModel.START }
        }

        /** Last word of [text] (the text before the current word); see [contextWord]. */
        internal fun previousWordOf(text: String, atFieldStart: Boolean): String? {
            val trimmed = text.trimEnd(' ')
            if (trimmed.isEmpty()) return if (atFieldStart) BigramModel.START else null
            // A sentence starts where auto caps starts one (#605), so a word it capitalised is read at
            // a sentence start: also behind the marks of a quote ("Да. \"").
            if (sentenceStartsAfter(text, atFieldStart) == true) return BigramModel.START
            val last = trimmed.last()
            // Every . ! ? ends a sentence here, as in the text the context model learned from: also
            // "Wait... ", "example.com. " and "e.g. ", where auto caps, as Android's, starts none (a
            // period after a word with a period in it). Read at a sentence start, such a word is still
            // corrected as one ("yhe" -> "the"); the capital rule of #605 waits for auto caps anyway.
            if (last in SENTENCE_END) return BigramModel.START
            // The same with emoji after the mark ("Wait... 😀 ", "e.g. 😀 "), as the rule above reads it (#642).
            val beforeEmoji = trimmed.substring(0, skipEmojiBack(trimmed, trimmed.length, atFieldStart)).trimEnd(' ', '\t')
            if (beforeEmoji.isNotEmpty() && beforeEmoji.last() in SENTENCE_END) return BigramModel.START
            // The last letters of an address ("qrnt" of "anna@zorbex.qrnt ") are no word before the next one: no context from it, and none
            // for the log to carry (#662). After the sentence ends above: "me@x.com. " ends a sentence as it always did.
            if (AddressToken.endsWithAddress(trimmed)) return null
            if (!isLetterOrVowel(last)) return null
            val start = lettersStart(trimmed, trimmed.length)
            if (start == 0 && !atFieldStart) return null // the word may be cut off
            return trimmed.substring(start)
        }

        /** Where the letters that end at [end] of [text] start; a mark written like a letter between two of them is one ("cel·la", #994). */
        private fun lettersStart(text: String, end: Int): Int {
            var start = end
            while (start > 0) {
                val c = text[start - 1]
                val mark = start in 2 until end && c in WordMarks.letters && isLetterOrVowel(text[start - 2])
                if (!mark && !isLetterOrVowel(c)) break
                start--
            }
            return start
        }
    }
}
