package com.github.dm17ryk.smartaikeyboard.ime

/** A picture's original copy time survives unpinning, which restarts the card's expiry clock. */
data class ClipImage(
    val id: String, val mime: String, val width: Int, val height: Int, val bytes: Long, val copiedAt: Long,
) {
    val filename get() = "$id.${extensions.getValue(mime)}"

    companion object {
        val extensions = mapOf("image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp", "image/gif" to "gif")
        const val MAX_BYTES = 10L * 1024 * 1024
        const val TOTAL_BYTES = 50L * 1024 * 1024
        private val validId = Regex("[0-9a-f]{32}")

        fun decode(fields: List<String>): ClipImage? {
            if (fields.size != 6) return null
            val (id, mime, width, height, bytes) = fields
            if (!validId.matches(id) || mime !in extensions) return null
            return ClipImage(
                id, mime, width.toIntOrNull()?.takeIf { it > 0 } ?: return null,
                height.toIntOrNull()?.takeIf { it > 0 } ?: return null,
                bytes.toLongOrNull()?.takeIf { it in 1..MAX_BYTES } ?: return null,
                fields[5].toLongOrNull() ?: return null,
            )
        }
    }
}

/** Text cards are identified by their text, picture cards by their private file ID. */
data class ClipItem(val text: String, val at: Long, val pinned: Boolean = false, val image: ClipImage? = null) {
    fun sameCard(other: ClipItem) = text == other.text && image?.id == other.image?.id
}

/** How long an unpinned copy stays in the clipboard history. Pinned copies stay until removed. */
enum class ClipKeep(val title: String, val ms: Long) {
    MIN_15("15 min", 15L * 60 * 1000),
    HOUR_1("1 hour", 60L * 60 * 1000),
    HOURS_6("6 hours", 6L * 60 * 60 * 1000);

    companion object {
        val DEFAULT = HOUR_1
        fun byName(name: String?): ClipKeep = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** See [ClipHistory.action]. */
enum class ClipAction {
    /** Keep the copy as a card. */
    RECORD,
    /** Keep only its [ClipHistory.eventKey], so it is not recorded later in another field. */
    MARK_SEEN,
    /** Keep nothing about it. */
    NONE,
}

/**
 * The clipboard history's rules, pure so they can be tested: a list of [ClipItem]s in, a new list out.
 * A text is kept once; copying it again moves it to the top. Pinned items stay at the top and never
 * expire; the others expire after the chosen [ClipKeep] time, and only the newest [MAX_UNPINNED] are kept.
 */
object ClipHistory {
    /** Unpinned copies kept at most; the oldest go first. */
    const val MAX_UNPINNED = 30
    /**
     * Longer copies are left out of the history; the toolbar chip then offers them only while the
     * history is off ([ClipChip.fits]), so it never offers a copy the panel has no card for (#405).
     */
    const val MAX_CHARS = 20_000

    fun add(items: List<ClipItem>, text: String, at: Long): List<ClipItem> {
        if (text.isBlank() || text.length > MAX_CHARS) return items
        val old = items.firstOrNull { it.text == text }
        val rest = items.filter { it.text != text }
        return cap(listOf(ClipItem(text, at, old?.pinned == true)) + rest)
    }

    fun add(items: List<ClipItem>, image: ClipImage): List<ClipItem> {
        if (image.bytes !in 1..ClipImage.MAX_BYTES || items.any { it.image?.id == image.id }) return items
        val card = ClipItem("", image.copiedAt, image = image)
        val all = listOf(card) + items
        var excess = all.sumOf { it.image?.bytes ?: 0L } - ClipImage.TOTAL_BYTES
        val dropped = mutableSetOf<ClipItem>()
        if (excess > 0) {
            for (old in all.filter { !it.pinned && it.image != null }.sortedBy { it.at }) {
                if (old === card) return items // no room without dropping a pin or a newer copy
                dropped.add(old)
                excess -= checkNotNull(old.image).bytes
                if (excess <= 0) break
            }
        }
        return cap(all.filter { it !in dropped })
    }

    /** Keeps the newest [MAX_UNPINNED] unpinned items; [keep] is never dropped (a card just unpinned). */
    private fun cap(items: List<ClipItem>, keep: ClipItem? = null): List<ClipItem> {
        val unpinned = items.filter { !it.pinned }
        if (unpinned.size <= MAX_UNPINNED) return items
        val kept = unpinned.count { keep?.sameCard(it) == true }
        val dropped = unpinned.filter { keep?.sameCard(it) != true }.sortedByDescending { it.at }
            .drop((MAX_UNPINNED - kept).coerceAtLeast(0)).toSet()
        return items.filter { it !in dropped }
    }

    /**
     * Tells one copy from another without keeping its text: when it was made and how long it is. Two
     * different copies never share both; a clock set back does not hide new copies, as "newer than the
     * last one" would.
     */
    fun eventKey(at: Long, length: Int): String = "$at:$length"

    /**
     * What the history does with a copy the keyboard sees. [timed]: the clip carries the time it was
     * made (Android 8 and later), so [eventKey] tells it apart without its text. [copied]: the
     * clipboard just reported it while the keyboard was shown. [keepable]: not private and not too long.
     *
     * Before Android 8 clips carry no time, and the only way to know a copy seen on opening from one
     * seen before would be to save something taken from its text, which for a private copy could give
     * a short password back. So on those phones the history keeps only copies reported live
     * ([copied]), timed now, and saves nothing for the others: a copy made while the keyboard was
     * hidden does not join the history there (the toolbar chip still offers it, until it is pasted).
     */
    fun action(timed: Boolean, copied: Boolean, keepable: Boolean): ClipAction = when {
        timed -> if (keepable) ClipAction.RECORD else ClipAction.MARK_SEEN
        copied && keepable -> ClipAction.RECORD
        else -> ClipAction.NONE
    }

    /**
     * Pins the card [text] or unpins it ([pinned]); a card already so is left as it is, so the same
     * change made twice (made again after a failed read, [ClipBook]) gives the same result. An
     * unpinned card's clock starts again at [now]: it gets the whole keep time from the unpin, so a
     * card pinned long ago is not dropped the moment it is unpinned. It counts toward [MAX_UNPINNED]
     * again, and the oldest other one goes.
     */
    fun setPin(items: List<ClipItem>, text: String, pinned: Boolean, now: Long) =
        setPin(items, ClipItem(text, now), pinned, now)

    fun setPin(items: List<ClipItem>, card: ClipItem, pinned: Boolean, now: Long): List<ClipItem> {
        if (items.none { it.sameCard(card) && it.pinned != pinned }) return items
        return cap(
            items.map {
                when {
                    !it.sameCard(card) || it.pinned == pinned -> it
                    pinned -> it.copy(pinned = true)
                    else -> it.copy(pinned = false, at = now)
                }
            },
            keep = card,
        )
    }

    /** Pins the card [text], or unpins it when it is pinned; see [setPin]. */
    fun togglePin(items: List<ClipItem>, text: String, now: Long): List<ClipItem> =
        setPin(items, text, items.firstOrNull { it.text == text }?.pinned != true, now)

    fun delete(items: List<ClipItem>, text: String) = delete(items, ClipItem(text, 0))

    fun delete(items: List<ClipItem>, card: ClipItem) = items.filterNot { it.sameCard(card) }

    /** The Clear button: everything that is not pinned goes. */
    fun clear(items: List<ClipItem>): List<ClipItem> = items.filter { it.pinned }

    /** Drops the unpinned items older than [keepMs] at [now]. */
    fun prune(items: List<ClipItem>, now: Long, keepMs: Long): List<ClipItem> =
        items.filter { it.pinned || now - it.at < keepMs }

    /** When the next unpinned item expires, or null when nothing will. */
    fun nextExpiry(items: List<ClipItem>, keepMs: Long): Long? =
        items.filter { !it.pinned }.minOfOrNull { it.at + keepMs }

    /** What the panel shows: pinned items first, then the rest that have not expired, newest first in each. */
    fun visible(items: List<ClipItem>, now: Long, keepMs: Long): List<ClipItem> {
        val kept = prune(items, now, keepMs)
        return kept.filter { it.pinned }.sortedByDescending { it.at } +
            kept.filter { !it.pinned }.sortedByDescending { it.at }
    }

    /** Old text lines stay byte-for-byte the same. Older readers skip the non-numeric picture prefix. */
    fun encode(items: List<ClipItem>): String = buildString {
        for (item in items) {
            val image = item.image
            if (image != null) append('P')
            append(item.at).append('\t').append(if (item.pinned) '1' else '0').append('\t')
            if (image == null) append(escape(item.text)) else with(image) {
                append(id).append('\t').append(mime).append('\t').append(width).append('\t')
                append(height).append('\t').append(bytes).append('\t').append(copiedAt)
            }
            append('\n')
        }
    }

    /** Reads what [encode] wrote; damaged lines are skipped, and a text is kept once (its first line wins). */
    fun decode(saved: String): List<ClipItem> = saved.split('\n').mapNotNull { line ->
        val parts = line.split('\t', limit = 3)
        if (parts.size != 3) return@mapNotNull null
        val at = parts[0].removePrefix("P").toLongOrNull() ?: return@mapNotNull null
        val pinned = when (parts[1]) {
            "1" -> true
            "0" -> false
            else -> return@mapNotNull null
        }
        if (line.startsWith('P')) {
            val image = ClipImage.decode(parts[2].split('\t')) ?: return@mapNotNull null
            ClipItem("", at, pinned, image)
        } else ClipItem(unescape(parts[2]), at, pinned)
    }.distinctBy { it.text to it.image?.id }

    private fun escape(text: String): String = buildString(text.length) {
        for (c in text) when (c) {
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
    }

    private fun unescape(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(text[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}
