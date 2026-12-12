package com.github.dm17ryk.smartaikeyboard.emoji

import android.content.Context

/**
 * Recently used emoji and the skin tone last chosen for each emoji, kept across sessions.
 *
 * Read from the stored values, decoded again only when they change: the keyboard keeps one instance
 * for its life, and a restore from a backup file (#58) writes the file under it. A copy kept from
 * before would hide the restored emoji and, on the next use, write the old ones back.
 */
class EmojiPrefs(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // The last stored values read, and what they decode to; null decodes to empty.
    private var recentRaw: String? = null
    private var recentList: List<String> = emptyList()
    private var tonesRaw: String? = null
    private var tonesMap: Map<String, String> = emptyMap()

    /** Most recent first. */
    val recent: List<String>
        get() {
            val raw = prefs.getString(RECENT, null)
            if (raw != recentRaw) {
                recentRaw = raw
                recentList = decodeRecent(raw)
            }
            return recentList
        }

    private val tones: Map<String, String>
        get() {
            val raw = prefs.getString(TONES, null)
            if (raw != tonesRaw) {
                tonesRaw = raw
                tonesMap = decodeTones(raw)
            }
            return tonesMap
        }

    /** False in private fields and in incognito (#36): emoji typed there do not join the recent ones. */
    var keepRecent = true

    fun use(emoji: String) {
        if (!keepRecent) return
        prefs.edit().putString(RECENT, pushRecent(recent, emoji, MAX_RECENT).joinToString(" ")).apply()
    }

    /** The variant to type for [emoji]: the skin tone chosen last time, or the plain emoji. */
    fun toned(emoji: Emoji): String = tones[emoji.base]?.takeIf { it in emoji.variants } ?: emoji.base

    fun chooseTone(base: String, variant: String) {
        val next = tones.toMutableMap().apply { if (variant == base) remove(base) else put(base, variant) }
        prefs.edit().putString(TONES, encodeTones(next)).apply()
    }

    companion object {
        const val FILE = "emoji"
        /** The keys, read by the backup (#58) too. */
        const val RECENT = "recent"
        const val TONES = "tones"
        const val MAX_RECENT = 40

        /** [emoji] moves to the front; the list never holds duplicates or more than [max] items. */
        fun pushRecent(list: List<String>, emoji: String, max: Int): List<String> =
            (listOf(emoji) + list.filter { it != emoji }).take(max)

        // Emoji never contain spaces, tabs or new lines, so these separators are safe.
        fun decodeRecent(s: String?): List<String> = s?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()

        fun encodeTones(map: Map<String, String>): String =
            map.entries.joinToString("\n") { "${it.key}\t${it.value}" }

        fun decodeTones(s: String?): Map<String, String> =
            s?.lineSequence()?.mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) parts[0] to parts[1] else null
            }?.toMap().orEmpty()
    }
}
