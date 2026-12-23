package com.github.dm17ryk.smartaikeyboard.ime

/**
 * The learner's window of a field: the text before the cursor, at most a number of characters, and a
 * little after it ([of]). [cutStart] and [cutEnd]: the window may begin or end inside a word, the field
 * going on past it.
 */
class FieldWindow(val text: String, val cutStart: Boolean, val cutEnd: Boolean) {

    /**
     * What the debug log's `text` event shows of the window: a cut end loses its partial word, always. "amn",
     * the end of "damn" cut off, is no word of the user's Never suggest list (#45), which would leave it; and the
     * part of an address a window starts or ends in ("example.com" of "anna@example.com", "anna@exa" of it) has no
     * `@` with something before it, so no mask would know it (#662).
     */
    fun forLog(): String {
        if (!cutStart && !cutEnd) return text
        val start = if (cutStart) text.indexOfFirst(Char::isWhitespace).let { if (it < 0) text.length else it } else 0
        val end = if (cutEnd) text.indexOfLast(Char::isWhitespace) + 1 else text.length
        return if (start < end) text.substring(start, end) else ""
    }

    companion object {
        /** The last [chars] of [before] and the first quarter of that of [after]. */
        fun of(before: CharSequence, after: CharSequence?, chars: Int): FieldWindow {
            val tail = chars / 4
            return FieldWindow(
                before.takeLast(chars).toString() + after?.take(tail)?.toString().orEmpty(),
                cutStart = before.length >= chars,
                cutEnd = after != null && after.length >= tail,
            )
        }
    }
}
