package com.github.dm17ryk.smartaikeyboard.ime

/** Whether text pasted right after a word being typed ends that word (#964). */
internal object PasteAfterWord {
    /** Marks that end a word whatever follows them. */
    private const val ENDS = ",!?;…،؛؟۔"
    /** Marks that end a word only before a space or at the end of the text: ".com" and ":8080" go on with it. */
    private const val ENDS_BEFORE_SPACE = ".:"

    /**
     * The key that would end the word as [text] does: a space for any white space, or the mark it starts
     * with; null when [text] goes on with the word (letters, digits, "@", "-", ".com").
     */
    fun endingMark(text: CharSequence): String? {
        val first = text.firstOrNull() ?: return null
        return when {
            first.isWhitespace() -> " "
            first in ENDS -> first.toString()
            first in ENDS_BEFORE_SPACE && text.getOrNull(1)?.isWhitespace() != false -> first.toString()
            else -> null
        }
    }
}
