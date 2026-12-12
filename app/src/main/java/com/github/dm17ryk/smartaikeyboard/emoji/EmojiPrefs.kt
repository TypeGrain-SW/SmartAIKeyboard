package com.github.dm17ryk.smartaikeyboard.emoji

import android.content.Context

/** Recently used emoji and the skin tone last chosen for each emoji, kept across sessions. */
class EmojiPrefs(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Most recent first. */
    var recent: List<String> = decodeRecent(prefs.getString(RECENT, null))
        private set

    private val tones: MutableMap<String, String> = decodeTones(prefs.getString(TONES, null)).toMutableMap()

    /** False in private fields and in incognito (#36): emoji typed there do not join the recent ones. */
    var keepRecent = true

    fun use(emoji: String) {
        if (!keepRecent) return
        recent = pushRecent(recent, emoji, MAX_RECENT)
        prefs.edit().putString(RECENT, recent.joinToString(" ")).apply()
    }

    /** The variant to type for [emoji]: the skin tone chosen last time, or the plain emoji. */
    fun toned(emoji: Emoji): String = tones[emoji.base]?.takeIf { it in emoji.variants } ?: emoji.base

    fun chooseTone(base: String, variant: String) {
        if (variant == base) tones.remove(base) else tones[base] = variant
        prefs.edit().putString(TONES, encodeTones(tones)).apply()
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
