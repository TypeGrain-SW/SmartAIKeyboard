package com.github.dm17ryk.smartaikeyboard.ime

/**
 * A word typed again in place of its correction was meant (#918), so it stays. An undo tells the same, but is gone once
 * something is typed after the correction; this holds for the corrections made before, by the text the word being typed is
 * made over.
 *
 * Inside one field this holds for as long as the field does, also when the app restarts it (some apps do after every key).
 * Carried to another field of the same app it holds for [TYPED_AGAIN_MS] (#1230). What is typed privately (a field that
 * learns nothing) is kept apart: it holds in that field only and leaves what was typed openly as it was. A correction being deleted as the app restarts is known only while the word in
 * progress can still be that retyping: not once the field was emptied (a send), nor for a word that has nothing to do
 * with it. In memory only.
 */
internal class TypedAgain(private val wordOpen: () -> Boolean = { false }, private val clock: () -> Long) {
    /** What was put in for a word, and until when that is told where it was carried to; null: in its own field, for good. */
    private class Kept(val auto: String, var until: Long? = null)

    /** By the word typed: the [corrections] of it, and whether it was typed again and so [meant]. */
    private class Memory {
        val corrections = HashMap<String, Kept>()
        val meant = HashMap<String, Kept>()

        fun clear() {
            corrections.clear()
            meant.clear()
        }
    }

    /**
     * The word being typed as the app restarted the field: [typed] so far, made [over] a correction or new (null), so a
     * word put together again after the restart is not taken for one typed on to the end of another.
     */
    private class Pending(val typed: String, val over: String?, val hadOtherText: Boolean, val at: String?)

    /** The field learns nothing: what is typed in it is forgotten as it is left. */
    var isPrivate = false

    private val open = Memory()
    private val private = Memory()
    private var app: String? = null
    /** The word in the text that the word being typed is made from, letters deleted from its end, all of them too. */
    private var over: String? = null
    /** [over] of the word whose last letter Backspace has just taken, for the word typed next in its place. */
    private var erased: String? = null
    /** Whether other text stood beside the [erased] word, so an emptied field later is the app's doing, not the deleting. */
    private var erasedBesideText = false
    /** The text before the place of the [erased] word: a word begun elsewhere is not that word typed again. */
    private var erasedAt: String? = null
    private var pending: Pending? = null

    /** The text a restarted field is told by: only then is it worth reading. */
    val carriesOver: Boolean get() = over != null || erased != null || pending != null

    /** The keyboard put [auto] in for [typed]. */
    fun corrected(typed: String, auto: String) = remember(memory().corrections, typed, auto)

    /** Whether [typed] is to stay where [auto] would go in for it. Asks only: [confirmed] tells it did stay. */
    fun keeps(typed: String, auto: String): Boolean {
        val word = typed.lowercase()
        val other = auto.lowercase()
        // Typed again once, it holds for every other word, as after an undo (#1078); a capital still may go in.
        if (word != other && listOf(open, private).any { held(it.meant, word) != null }) return true
        return over?.lowercase() == other && listOf(open, private).any { held(it.corrections, word)?.auto == other }
    }

    /** [typed] stayed as [keeps] said. */
    fun confirmed(typed: String) = remember(memory().meant, typed, typed)

    private fun memory(): Memory = if (isPrivate) private else open

    private fun remember(into: HashMap<String, Kept>, typed: String, auto: String) {
        into[typed.lowercase()] = Kept(auto.lowercase())
    }

    /**
     * A word begins: [existing] is the one before the cursor it is picked up from, null for a new word; [at] reads the
     * text before its place. The service does not tell of every cursor move, so the place itself is compared.
     */
    fun begins(existing: String?, at: () -> String? = { null }) {
        val carried = pending
        val here = if (erased == null && carried == null) null else at()
        fun same(place: String?) = place == null || here == null || place == here // unreadable tells nothing
        over = if (existing == null) erased?.takeIf { same(erasedAt) } ?: carried?.takeIf { it.typed.isEmpty() && same(it.at) }?.over
        else if (carried?.typed == existing && same(carried.at)) carried.over else existing
        erased = null
        pending = null
    }

    /** Backspace took the last letter of the word being typed, [at] now before the cursor; [otherText] says whether anything else is in the field. */
    fun erasedAll(at: String? = null, otherText: () -> Boolean) {
        erased = over
        erasedAt = at
        erasedBesideText = over != null && otherText()
    }
    /** The word being typed is finished or left. What a restart carried over waits on. */
    fun wordEnded() {
        over = null
        erased = null
    }

    /**
     * The app restarts the field, [typed] being composed; [before] and [after] are the text around the cursor, null when
     * not read. Called before the word is ended.
     */
    fun restarted(typed: String, before: String?, after: String?) {
        when {
            typed.isNotEmpty() -> pending = Pending(typed, over, false, before?.takeIf { it.endsWith(typed) }?.dropLast(typed.length)?.takeLast(PLACE))
            erased != null -> pending = Pending("", erased, erasedBesideText, erasedAt)
        }
        val saved = pending ?: return
        if (before == null) return
        val emptied = before.isEmpty() && after.isNullOrEmpty() && (saved.typed.isNotEmpty() || saved.hadOtherText)
        if (emptied || !before.endsWith(saved.typed) || saved.over != null && !retypes(saved.typed, saved.over)) pending = null
    }

    /**
     * Something other than Backspace, a restart or the word's letters happened: nothing is being typed again. Not while
     * a word is open ([wordOpen]): that one may be the retyping and is still to be judged (a paste right after it, a
     * language switch that leaves it open), so any caller may call this at any time.
     */
    fun end() {
        if (wordOpen()) return
        wordEnded()
        pending = null
    }

    /** Another field starts. */
    fun fieldStarted() {
        dropPrivate()
        carry()
        wordEnded()
        pending = null
    }

    /** What was typed privately goes: its field is left, or learns again. */
    fun dropPrivate() = private.clear()

    /** A field of [app] starts: another app's words stay its own. */
    fun fieldOf(app: String?) {
        if (app == null || app != this.app) forget()
        this.app = app
    }

    /** What was typed is forgotten, all of it. */
    fun forget() {
        open.clear()
        private.clear()
        pending = null
    }

    private fun carry() {
        val until = clock() + TYPED_AGAIN_MS
        for (kept in open.corrections.values + open.meant.values) if (kept.until == null) kept.until = until
    }

    /** What [map] has for [word]; an entry over its time goes as it is met. */
    private fun held(map: HashMap<String, Kept>, word: String): Kept? {
        val kept = map[word] ?: return null
        if (kept.until.let { it == null || clock() < it }) return kept
        map.remove(word)
        return null
    }

    /** [typed], so far, may be [over] being deleted, or a word corrected into [over] being typed again. */
    private fun retypes(typed: String, over: String): Boolean = over.startsWith(typed, ignoreCase = true) ||
        listOf(open, private).any { memory ->
            memory.corrections.any { (word, kept) -> word.startsWith(typed.lowercase()) && kept.auto == over.lowercase() }
        }

    companion object {
        /** How long a word typed again in place of its correction is left alone where it was carried to (#1230). */
        const val TYPED_AGAIN_MS = 5 * 60_000L
        /** How much text before a word tells its place. */
        const val PLACE = 32
    }
}