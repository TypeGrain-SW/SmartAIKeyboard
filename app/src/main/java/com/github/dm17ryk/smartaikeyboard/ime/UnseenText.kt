package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel

/**
 * What the debug log may tell of a field on a phone where voice typing was used (#53): only what was typed there by hand, as
 * any other text may have been dictated, and what was dictated is in no log. The text of a field that held some when it was
 * opened is not logged at all ([holds]); elsewhere, and in the events of every field, each word that was not typed in the
 * field is stars ([text], [shown]): one may be pasted, also by the app's own menu, which the keyboard does not see. Until
 * voice typing was used nothing is looked at and everything stays as it is.
 */
internal class UnseenText {
    /** The field holds, or held, text that nobody saw being typed. */
    var holds = false
        private set

    private var watches = false

    /** The words typed by hand in this field, in small letters, and those of the field before: what is learned of it may come late. */
    private var typed = HashSet<String>()
    private var typedBefore: Set<String> = emptySet()

    /** Another field starts; [watches]: voice typing was used on this phone; [holdsText]: whether it is not empty, asked only then. */
    fun fieldStarted(watches: Boolean, holdsText: () -> Boolean) {
        typedBefore = typed
        typed = HashSet()
        this.watches = watches
        holds = false
        if (watches && holdsText()) hold()
    }

    /**
     * The field goes on with [text] around the cursor, null when that is not known: put in by the app or by Undo, or of another
     * field that looks the same. [typing]: the word being typed.
     */
    fun goesOn(typing: String = "", text: () -> String?) {
        if (!watches || holds) return
        if (text()?.let { all(parts(it), typed + parts(typing)) } != true) hold()
    }

    /** Text nobody typed is in the field from now on. */
    fun hold() {
        watches = true
        holds = true
    }

    /** The field is empty: what comes now is seen. */
    fun emptied() {
        holds = false
    }

    /** A word typed by hand ended, by a key or not; [began]: the word of the field it was made from. */
    fun typed(word: String, began: String?) {
        if (watches && isTyped(began)) note(listOf(word))
    }

    /**
     * [committed] is in the text for [typed]. A word just typed was told of before this ([typed]), so one that is not known by now
     * was in the field already, corrected or joined only later.
     */
    fun finished(typed: String, committed: String) {
        if (watches && all(parts(typed), this.typed)) note(listOf(committed))
    }

    /** [fields] of [event] as the log may have them. [began]: the word of the field that the word being typed was made from, null for a new one. */
    fun shown(event: String, fields: List<Pair<String, Any?>>, began: String?): List<Pair<String, Any?>> {
        if (!watches) return fields
        val isLearned = event.startsWith("learn_")
        val texts = fields.associate { it }
        val source = SOURCES.flatMap { parts(texts[it]) }
        val isShown = when {
            isLearned -> all(source, typed + typedBefore)
            // Checked late, long after another word began.
            event in OF_THE_WORD && "late" !in texts -> source.isEmpty() || isTyped(began)
            // Any other tells of words that are in the field already, a new one too until it is said otherwise here.
            else -> all(if (isTyped(began)) before(event, texts) ?: source else source, typed)
        }
        // Not what was only offered.
        if (isShown && !isLearned && event != "suggest") {
            note((if (texts["made"] == false) listOf("typed") else RESULTS).flatMap { parts(texts[it]) })
        }
        return fields.map { (name, value) ->
            val isHidden = when (name) {
                in DebugLog.WORD_FIELDS -> !isShown
                in DebugLog.CONTEXT_FIELDS -> value != BigramModel.START && !all(parts(value), typed)
                else -> false
            }
            name to if (isHidden) stars(value) else value
        }
    }

    /**
     * [text] of the field with stars for what was not typed in it by hand; [typing], the word being typed, made from [began],
     * was. An address with such a part is all stars: what is left of it would not be known for one.
     */
    fun text(text: String?, typing: String, began: String?): String? {
        if (!watches || text == null) return text
        val known = if (isTyped(began)) typed + parts(typing) else typed
        return CHUNK.replace(text) { chunk ->
            if ('@' in chunk.value && !all(parts(chunk.value), known)) stars(chunk.value).toString()
            else PART.replace(chunk.value) { if (all(parts(it.value), known)) it.value else stars(it.value).toString() }
        }
    }

    /** The words before the one being typed in an [event] made of both, where that one comes last; null for any other event. */
    private fun before(event: String, texts: Map<String, Any?>): List<String>? = when (event) {
        "merge" -> (texts["parts"] as? List<*>)?.dropLast(1)?.let(::parts)
        "dash_join" -> beforeLast(AutocorrectSession.WRONG_DASHES, texts["typed"])
        // What was typed after the apostrophe may be nothing: "dogs'".
        "contraction" -> beforeLast(AutocorrectSession.APOSTROPHES, texts["typed"])
        else -> null
    }

    private fun beforeLast(marks: String, value: Any?): List<String>? {
        val at = (value as? String)?.indexOfLast { it in marks } ?: -1
        return if (at < 0) null else parts((value as String).take(at))
    }

    private fun isTyped(began: String?) = began == null || all(parts(began), typed)

    private fun note(words: List<String>) = words.flatMapTo(typed) { parts(it) }

    private fun all(parts: List<String>, of: Set<String>) = parts.all { it in of }

    /** The runs of letters and digits in the texts of [value], in small letters; none of digits alone, which the log never shows ([DebugLog]). */
    private fun parts(value: Any?): List<String> = when (value) {
        is CharSequence -> PART.findAll(value).map { it.value.lowercase() }.filterNot(DIGITS::matches).toList()
        is Iterable<*> -> value.flatMap(::parts)
        else -> emptyList()
    }

    private fun stars(value: Any?): Any? = when (value) {
        is CharSequence -> "*".repeat(value.length)
        is Iterable<*> -> value.map(::stars)
        else -> value
    }

    private companion object {
        val PART = Regex("[\\p{L}\\p{M}\\p{N}]+")
        val DIGITS = Regex("\\p{N}+")
        val CHUNK = Regex("\\S+")

        /** The fields that hold what was in the text before, not what the keyboard made of it. */
        val SOURCES = listOf("parts", "typed", "word", "final", "restored")

        /** What is in the text after an event, and was typed or chosen by hand. */
        val RESULTS = listOf("parts", "typed", "unmixed", "committed", "merged", "joined", "split", "picked", "phrase", "restored")

        /** Events about the word being typed alone. */
        val OF_THE_WORD = setOf("word", "suggest", "pick", "phrase", "emoji", "emoji_code")
    }
}
