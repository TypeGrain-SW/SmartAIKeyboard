package com.github.dm17ryk.smartaikeyboard.ime

/**
 * A word typed again in place of its correction was meant (#918), so it stays. An undo tells the same, but is gone once
 * something is typed after the correction; this holds for the corrections made before, by the text the word being typed is
 * made over.
 *
 * Inside one field this holds for as long as the field does, also when the app restarts it (some apps do after every key).
 * Carried to another field of the same app it holds for [TYPED_AGAIN_MS] (#1230). What was typed privately (a field that
 * learns nothing) holds in that field only. A correction being deleted as the app restarts is known only while the word in
 * progress can still be that retyping: not once the field was emptied (a send), nor for a word that has nothing to do
 * with it. In memory only.
 */
internal class TypedAgain(private val clock: () -> Long) {
    /** What was put in for a word, and until when that is told where it was carried to; null: in its own field, for good. */
    private class Kept(val auto: String, val private: Boolean, var until: Long? = null)

    /**
     * The word being typed as the app restarted the field: [typed] so far, made [over] a correction or new (null), so a
     * word put together again after the restart is not taken for one typed on to the end of another.
     */
    private class Pending(val typed: String, val over: String?, val hadOtherText: Boolean)

    /** The field learns nothing: what is typed in it is forgotten as it is left. */
    var isPrivate = false

    private val corrections = HashMap<String, Kept>()
    private val meant = HashMap<String, Kept>()
    private var app: String? = null
    /** The word in the text that the word being typed is made from, letters deleted from its end, all of them too. */
    private var over: String? = null
    /** [over] of the word whose last letter Backspace has just taken, for the word typed next in its place. */
    private var erased: String? = null
    /** Whether other text stood beside the [erased] word, so an emptied field later is the app's doing, not the deleting. */
    private var erasedBesideText = false
    private var pending: Pending? = null

    /** The text a restarted field is told by: only then is it worth reading. */
    val carriesOver: Boolean get() = over != null || erased != null || pending != null

    /** The keyboard put [auto] in for [typed]. */
    fun corrected(typed: String, auto: String) = remember(corrections, typed, auto)

    /** Whether [typed] is to stay where [auto] would go in for it. Asks only: [confirmed] tells it did stay. */
    fun keeps(typed: String, auto: String): Boolean {
        val word = typed.lowercase()
        val other = auto.lowercase()
        // Typed again once, it holds for every other word, as after an undo (#1078); a capital still may go in.
        if (word != other && meant[word]?.let(::holds) == true) return true
        return over?.lowercase() == other && corrections[word]?.let { it.auto == other && holds(it) } == true
    }

    /** [typed] stayed as [keeps] said. */
    fun confirmed(typed: String) = remember(meant, typed, typed)

    private fun remember(into: HashMap<String, Kept>, typed: String, auto: String) {
        val word = typed.lowercase()
        // Typed privately, what was typed openly stays as it was: it must not go with the private field.
        if (isPrivate && into[word]?.private == false) return
        into[word] = Kept(auto.lowercase(), isPrivate)
    }

    /** A word begins: [existing] is the one before the cursor it is picked up from, null for a new word. */
    fun begins(existing: String?) {
        val carried = pending
        over = if (existing == null) erased ?: carried?.takeIf { it.typed.isEmpty() }?.over
        else if (carried?.typed == existing) carried.over else existing
        erased = null
        pending = null
    }

    /** Backspace took the last letter of the word being typed; [otherText] says whether anything else is in the field. */
    fun erasedAll(otherText: () -> Boolean) {
        erased = over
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
            typed.isNotEmpty() -> pending = Pending(typed, over, false)
            erased != null -> pending = Pending("", erased, erasedBesideText)
        }
        val saved = pending ?: return
        if (before == null) return
        val emptied = before.isEmpty() && after.isNullOrEmpty() && (saved.typed.isNotEmpty() || saved.hadOtherText)
        if (emptied || !before.endsWith(saved.typed) || saved.over != null && !retypes(saved.typed, saved.over)) pending = null
    }

    /** The app emptied the field: nothing of the message that went is being typed again. */
    fun fieldEmptied() {
        erased = null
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
    fun dropPrivate() {
        corrections.values.removeAll { it.private }
        meant.values.removeAll { it.private }
    }

    /** A field of [app] starts: another app's words stay its own. */
    fun fieldOf(app: String?) {
        if (app == null || app != this.app) forget()
        this.app = app
    }

    /** What was typed is forgotten, all of it. */
    fun forget() {
        corrections.clear()
        meant.clear()
        pending = null
    }

    private fun carry() {
        val until = clock() + TYPED_AGAIN_MS
        for (kept in corrections.values + meant.values) if (kept.until == null) kept.until = until
    }

    private fun holds(kept: Kept): Boolean = kept.until.let { it == null || clock() < it }

    /** [typed], so far, may be [over] being deleted, or a word corrected into [over] being typed again. */
    private fun retypes(typed: String, over: String): Boolean = over.startsWith(typed, ignoreCase = true) ||
        corrections.any { (word, kept) -> word.startsWith(typed.lowercase()) && kept.auto == over.lowercase() }

    companion object {
        /** How long a word typed again in place of its correction is left alone where it was carried to (#1230). */
        const val TYPED_AGAIN_MS = 5 * 60_000L
    }
}