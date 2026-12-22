package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs

// The settings home's "Did you know?" tip and announcement cards (#181): what they say, which one is shown,
// and which were closed. Everything ships in the app and is worked out on the phone; nothing is sent.

/**
 * What the phone knows about how the keyboard was used, to tell which tips are still news (#181): the
 * names of the features used ([events], FeatureUse's counts for the test guide: names only, never text
 * typed), the typing settings ever stored ([typingKeys]), and two of the look's choices. Never what was typed.
 */
data class Usage(
    val events: Set<String> = emptySet(),
    val typingKeys: Set<String> = emptySet(),
    /** The letters on the keys were made bigger or smaller, or the large keys layout is on. */
    val lettersResized: Boolean = false,
    /** A skin was put on at some point (the style keeps its id). */
    val skinPicked: Boolean = false,
) {
    fun usedAny(vararg names: String): Boolean = names.any { it in events }

    companion object {
        /** This phone's usage, read from its settings and FeatureUse. */
        fun read(context: Context): Usage {
            FeatureUse.init(context)
            val style = StylePrefs.load(context)
            return Usage(
                events = usesForTests ?: FeatureUse.snapshot().keys,
                typingKeys = TypingPrefs(context).storedKeys,
                lettersResized = style.legendPct != KeyboardStyle().legendPct || style.largeKeysLayout,
                skinPicked = style.skin.isNotEmpty(),
            )
        }

        /**
         * The feature names to use in place of FeatureUse's, for the screenshot tests: FeatureUse lives as
         * long as the test JVM, so other tests' uses would change which tip an image shows.
         */
        @Volatile
        internal var usesForTests: Set<String>? = null
    }
}

/**
 * A "Did you know?" tip (#181): one short line about a feature, with Show me opening [page] at the setting
 * labelled [targetRes] (the label's own string, so it is found in every language; 0: just the page). [tried] says from the
 * phone's [Usage] whether the feature was used or its setting changed; a tried feature's tip is never shown.
 * [id] is kept with a closed tip: never change it. The order here is the order tips are offered in.
 */
enum class Tip(
    val id: String,
    val glyph: String,
    @StringRes val text: Int,
    val page: SettingsPage,
    @StringRes val targetRes: Int = 0,
    val tried: (Usage) -> Boolean,
) {
    ONE_HANDED(
        "one_handed", "✋", R.string.tip_one_handed, SettingsPage.TYPING, targetRes = R.string.typing_one_handed_section,
        // The side is stored the first time one-handed mode is turned on, from the tool or Settings.
        tried = { it.usedAny("tool_one_handed") || TypingPrefs.KEY_ONE_HANDED_SIDE in it.typingKeys },
    ),
    CLIPBOARD(
        "clipboard", "📋", R.string.tip_clipboard, SettingsPage.TYPING, targetRes = R.string.typing_clipboard_history,
        tried = {
            it.usedAny("tool_clipboard", "clip_history_paste") ||
                TypingPrefs.KEY_CLIPBOARD in it.typingKeys || TypingPrefs.KEY_CLIPBOARD_KEEP in it.typingKeys
        },
    ),
    TRANSLATE(
        "translate", "🌐", R.string.tip_translate, SettingsPage.AI, targetRes = R.string.packs_title,
        tried = { it.usedAny("tool_translate", "translate", "translate_download") },
    ),
    LETTER_SIZE(
        "letter_size", "🔠", R.string.tip_letter_size, SettingsPage.KEYS, targetRes = R.string.look_letter_size,
        tried = { it.lettersResized },
    ),
    SKINS(
        "skins", "🎭", R.string.tip_skins, SettingsPage.KEYS, targetRes = R.string.skins_heading,
        tried = { it.skinPicked },
    ),
    INCOGNITO(
        "incognito", "🕶️", R.string.tip_incognito, SettingsPage.TYPING, targetRes = R.string.tool_incognito,
        tried = { it.usedAny("tool_incognito") || TypingPrefs.KEY_INCOGNITO in it.typingKeys },
    ),
    BACKUP(
        "backup", "💾", R.string.tip_backup, SettingsPage.BACKUP,
        tried = { it.usedAny("backup_saved", "backup_restored") },
    );

    /** The label of the setting Show me points out, as its page shows it; null: the page alone. */
    fun targetLabel(context: Context): String? = if (targetRes != 0) context.getString(targetRes) else null

    companion object {
        /**
         * The tip to show: the first, in [tips]' order, that was neither [closed] nor [tried][Tip.tried];
         * null when none is left. The same usage gives the same tip, so it stays put from visit to visit
         * until it is closed or its feature is used.
         */
        fun choose(usage: Usage, closed: Set<String>, tips: List<Tip> = entries): Tip? =
            tips.firstOrNull { it.id !in closed && it.page.available && !it.tried(usage) }
    }
}

/**
 * An announcement shipped with the app (#181): something new, with a picture of keys in [skin] (drawn by
 * the keyboard's own keycaps), and a button ([action]) that opens [page] at the setting labelled
 * [targetRes]. [id] is kept with a closed announcement: never change it. Newest first.
 */
enum class News(
    val id: String,
    @StringRes val title: Int,
    @StringRes val text: Int,
    @StringRes val action: Int,
    val page: SettingsPage,
    @StringRes val targetRes: Int = 0,
    val skin: String,
) {
    /** The new key sounds (#529). */
    SOUND_PACKS(
        "sound_packs_529", R.string.news_sounds_title, R.string.news_sounds_text, R.string.news_sounds_action,
        SettingsPage.VIBRATION, targetRes = R.string.sound_heading, skin = "carved_stone",
    );

    fun targetLabel(context: Context): String? = if (targetRes != 0) context.getString(targetRes) else null

    companion object {
        /** The announcement to show: the newest not [closed]; null when every one was closed. */
        fun choose(closed: Set<String>, all: List<News> = entries): News? = all.firstOrNull { it.id !in closed }
    }
}

/**
 * Which tips and announcements were closed on this phone (#181), or followed (Show me, an announcement's
 * button): a closed card never comes back. Not a setting: Restore defaults keeps it.
 */
class HomeCardPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    val closedTips: Set<String> get() = closed(TIP)
    val closedNews: Set<String> get() = closed(NEWS)

    fun closeTip(id: String) = close(TIP, id)
    fun closeNews(id: String) = close(NEWS, id)

    private fun closed(prefix: String): Set<String> =
        prefs.all.keys.filter { it.startsWith(prefix) }.mapTo(mutableSetOf()) { it.removePrefix(prefix) }

    private fun close(prefix: String, id: String) = prefs.edit().putBoolean(prefix + id, true).apply()

    companion object {
        const val FILE = "home_cards"
        private const val TIP = "tip_closed:"
        private const val NEWS = "news_closed:"
    }
}
