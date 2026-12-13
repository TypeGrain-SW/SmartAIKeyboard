package com.github.dm17ryk.smartaikeyboard.ime

/**
 * The last copied text, offered as a chip in the toolbar while nothing is being typed; one tap
 * pastes it. Pure logic, so it can be tested without Android: what the chip says, and how long a
 * copy stays on offer.
 */
object ClipChip {
    /** A copy is offered this long after it was made, then the chip goes away. */
    const val FRESH_MS = 60L * 60 * 1000
    /** The chip shows at most this many characters of the copied text. */
    const val MAX_LABEL = 40
    /** Shown instead of text the copying app marked as sensitive (a password, a code). */
    const val HIDDEN = "••••••"
    /** Only this many characters of a copy are looked at, so a huge copy costs no time on the main thread. */
    const val SCAN_CHARS = 200

    /** Whether a copy made at [copiedAt] is still offered at [now] (both in ms), for [windowMs]. */
    fun isFresh(copiedAt: Long, now: Long, windowMs: Long = FRESH_MS): Boolean =
        now >= copiedAt && now - copiedAt < windowMs

    /**
     * How long a copy is offered. With the clipboard history on, never longer than the history keeps
     * it ([keepMs]), so the chip never offers a copy the clipboard panel no longer shows.
     */
    fun window(historyOn: Boolean, keepMs: Long): Long = if (historyOn) minOf(FRESH_MS, keepMs) else FRESH_MS

    /**
     * Whether the copy with [key] may be offered: not when the user deleted or cleared its card, or
     * pasted it from the chip or its card ([dismissedKey], #405). A new copy ([copied]), even of the
     * same text, is offered again.
     */
    fun offered(key: String?, dismissedKey: String?, copied: Boolean): Boolean =
        copied || key == null || key != dismissedKey

    /**
     * Whether a copy [length] characters long may be offered (#405): with the clipboard history on, not
     * one too long for the history to keep ([ClipHistory.MAX_CHARS]). The clipboard panel has no card
     * for it, so the chip would offer a copy the user cannot see or delete there. With the history off
     * there is no panel to agree with, and pasting it hides the chip.
     */
    fun fits(historyOn: Boolean, length: Int): Boolean = !historyOn || length <= ClipHistory.MAX_CHARS

    /**
     * The chip's text: the copied [text] on one line, shortened to [MAX_LABEL] characters, or
     * [HIDDEN] when it is [sensitive]; null when there is nothing worth pasting.
     */
    fun label(text: CharSequence?, sensitive: Boolean): String? {
        if (text == null) return null
        val head = cut(text, SCAN_CHARS)
        val oneLine = head.trim().replace(WHITESPACE, " ")
        if (oneLine.isEmpty()) return null // a copy of only spaces, or one that starts with 200 of them
        if (sensitive) return HIDDEN
        if (oneLine.length <= MAX_LABEL && head.length == text.length) return oneLine
        return cut(oneLine, MAX_LABEL - 1).trimEnd() + "…"
    }

    /**
     * What a screen reader says for the chip (#187): its length, never the copied [text], which may be
     * private and would reach every accessibility service. Not even the length when it is [sensitive].
     * The length counts characters as the clipboard cards do, an emoji as one; one pass, no copy.
     */
    fun describe(text: CharSequence, sensitive: Boolean): String {
        if (sensitive) return "$DESCRIPTION, hidden"
        val chars = Character.codePointCount(text, 0, text.length)
        return "$DESCRIPTION, $chars ${if (chars == 1) "character" else "characters"}"
    }

    private const val DESCRIPTION = "Paste the newest copy"

    /**
     * The first [max] chars of [text] at most, one fewer when the last would be the first half of a
     * surrogate pair: an emoji or another character outside the basic plane is never split in half.
     */
    fun cut(text: CharSequence, max: Int): String {
        if (text.length <= max) return text.toString()
        var end = max.coerceAtLeast(0)
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        return text.subSequence(0, end).toString()
    }

    private val WHITESPACE = Regex("\\s+")
}
