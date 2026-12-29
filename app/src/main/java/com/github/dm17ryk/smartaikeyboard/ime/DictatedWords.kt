package com.github.dm17ryk.smartaikeyboard.ime

/**
 * What was dictated in the message being written (#947), so that nothing is learned from it: the recognizer
 * chose those words, not the user's fingers. In memory only, and forgotten when the message ends. Pure.
 */
internal class DictatedWords {
    /** The words of each segment, in lower case, as [FinalEditLearner.tokens] splits them. */
    private val segments = ArrayList<List<String>>()

    /** Those of texts that left this field, sent or undone: an Undo or Redo may bring them back ([back]). */
    private val gone = ArrayList<List<String>>()

    fun add(text: String) {
        val words = FinalEditLearner.tokens(text)
        if (words.isEmpty()) return
        segments += words
        trim(segments)
    }

    /** Another field: nothing of this one is remembered. */
    fun clear() {
        segments.clear()
        gone.clear()
    }

    /** The text left the field: what is typed next is a new message. */
    fun leave() {
        gone += segments
        trim(gone)
        segments.clear()
    }

    /** An Undo or Redo changed the field: any text that left it may be in it again. */
    fun back() {
        segments.addAll(0, gone)
        trim(segments)
        gone.clear()
    }

    private fun trim(list: ArrayList<List<String>>) {
        while (list.size > MAX_SEGMENTS) list.removeAt(0)
    }

    /** Every word of [word] was dictated in this message. */
    fun holds(word: String): Boolean {
        val words = FinalEditLearner.tokens(word)
        return words.isNotEmpty() && segments.any { segment -> words.all(segment::contains) }
    }

    /** [old], dictated, was replaced by [new] from the strip: that is no typed word either. */
    fun replaced(old: String, new: String) {
        if (holds(old)) add(new)
    }

    /**
     * Where the dictated words are in [text], the words of the finished text: each segment where it stands
     * whole, else those of its words that are left, in their order.
     */
    fun placesIn(text: List<String>): Set<Int> {
        val places = HashSet<Int>()
        for (segment in segments) {
            val whole = (0..text.size - segment.size).firstOrNull { at ->
                segment.indices.all { text[at + it] == segment[it] && at + it !in places }
            }
            if (whole != null) {
                segment.indices.mapTo(places) { whole + it }
            } else {
                val free = text.indices.filter { it !in places }
                FinalEditLearner.align(segment, free.map(text::get)).mapTo(places) { free[it.second] }
            }
        }
        return places
    }

    private companion object {
        const val MAX_SEGMENTS = 200
    }
}
