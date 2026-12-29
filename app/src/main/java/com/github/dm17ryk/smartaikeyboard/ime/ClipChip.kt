package com.github.dm17ryk.smartaikeyboard.ime

import android.content.res.Resources
import com.github.dm17ryk.smartaikeyboard.R

enum class ClipPastes(val count: Int?) {
    ONE(1), TWO(2), THREE(3), FIVE(5), NEVER(null),
}

enum class ClipTime(val ms: Long) {
    SEC_30(30_000), MIN_1(60_000), MIN_5(300_000), MIN_15(900_000), HOUR_1(3_600_000),
}

/**
 * The last copied text, offered as a chip in the toolbar while nothing is being typed; one tap
 * pastes it. Pure logic, so it can be tested without Android: what the chip says, and how long a
 * copy stays on offer.
 */
object ClipChip {
    /** The chip shows at most this many characters of the copied text. */
    const val MAX_LABEL = 40
    /** Shown instead of text the copying app marked as sensitive (a password, a code). */
    const val HIDDEN = "••••••"
    /** Only this many characters of a copy are looked at, so a huge copy costs no time on the main thread. */
    const val SCAN_CHARS = 200

    /** The newest copy only. A card can be pasted before the toolbar has room for the chip. */
    data class Progress(
        val key: String,
        val firstShown: Long? = null,
        val pastes: Int = 0,
        // Unpinning restarts a text card's retention clock, without making a new copy.
        val unpinnedAt: Long? = null,
    ) {
        fun matches(card: ClipItem): Boolean {
            val copiedAt = key.substringBefore(':').toLongOrNull() ?: return false
            if (card.image != null) return card.image.copiedAt == copiedAt
            return card.at == (unpinnedAt ?: copiedAt) && key == ClipHistory.eventKey(copiedAt, card.text.length)
        }

        fun shown(now: Long) = if (firstShown == null) copy(firstShown = now) else this

        fun pasted() = copy(pastes = pastes + 1)

        /** History runs from the copy, the chip from first display. Zero ends the offer. */
        fun remaining(
            now: Long,
            copiedAt: Long,
            keepMs: Long?,
            time: ClipTime = ClipTime.MIN_1,
            limit: ClipPastes = ClipPastes.ONE,
        ): Long {
            if (limit.count != null && pastes >= limit.count) return 0
            val start = firstShown ?: now
            if (now < copiedAt || now < start) return 0
            val history = keepMs?.let { it - (now - copiedAt) } ?: Long.MAX_VALUE
            return minOf(history, time.ms - (now - start)).coerceAtLeast(0)
        }
    }

    fun isFresh(copiedAt: Long, now: Long, windowMs: Long): Boolean =
        now >= copiedAt && now - copiedAt < windowMs

    /**
     * Whether the copy with [key] may be offered: not when the user deleted or cleared its card, or
     * reached either limit ([dismissedKey], #405). A new copy ([copied]), even of the
     * same text, is offered again.
     */
    fun offered(key: String?, dismissedKey: String?, copied: Boolean): Boolean =
        copied || key == null || key != dismissedKey

    /**
     * Whether a copy [length] characters long may be offered (#405): with the clipboard history on, not
     * one too long for the history to keep ([ClipHistory.MAX_CHARS]). The clipboard panel has no card
     * for it, so the chip would offer a copy the user cannot see or delete there. With the history off
     * there is no panel to agree with, and the chip has its own limits.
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
    fun describe(text: CharSequence, sensitive: Boolean, words: Resources): String {
        if (sensitive) return words.getString(R.string.clip_chip_hidden_desc)
        val chars = Character.codePointCount(text, 0, text.length)
        return words.getQuantityString(R.plurals.clip_chip_desc, chars, chars)
    }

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
