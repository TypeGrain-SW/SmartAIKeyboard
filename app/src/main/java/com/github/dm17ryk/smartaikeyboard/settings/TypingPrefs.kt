package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.AutoSpace
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardModes
import com.github.dm17ryk.smartaikeyboard.ime.OneHanded
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ime.ScreenTurn
import com.github.dm17ryk.smartaikeyboard.layout.SplitLayout
import com.github.dm17ryk.smartaikeyboard.ime.ClipKeep
import com.github.dm17ryk.smartaikeyboard.ime.ClipPastes
import com.github.dm17ryk.smartaikeyboard.ime.ClipTime
import com.github.dm17ryk.smartaikeyboard.ime.StartLanguage
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey

/** How boldly the keyboard replaces what was typed. */
enum class AutocorrectStrength(@StringRes val titleRes: Int, @StringRes val descriptionRes: Int, val boldness: Double) {
    OFF(R.string.autocorrect_off, R.string.autocorrect_off_desc, 0.0),
    GENTLE(R.string.autocorrect_gentle, R.string.autocorrect_gentle_desc, -1.5),
    NORMAL(R.string.autocorrect_normal, R.string.autocorrect_normal_desc, 0.0),
    STRONG(R.string.autocorrect_strong, R.string.autocorrect_strong_desc, 1.5);

    companion object {
        val DEFAULT = NORMAL

        /** Unknown or missing values fall back to [DEFAULT]. */
        fun byName(name: String?): AutocorrectStrength = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** The spelling and punctuation check (#126): off, or suggestions on a chip that change nothing until tapped. */
enum class TextCheckMode {
    OFF, SUGGEST;

    companion object {
        val DEFAULT = SUGGEST

        /** Unknown or missing values fall back to [DEFAULT]. */
        fun byName(name: String?): TextCheckMode = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Typing-engine settings, shared by the settings screen and the keyboard service. Stored in the
 * "typing" SharedPreferences file, apart from the look ([com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs]).
 */
class TypingPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var autocorrect: AutocorrectStrength
        get() = AutocorrectStrength.byName(prefs.getString(KEY_AUTOCORRECT, null))
        set(v) = prefs.edit().putString(KEY_AUTOCORRECT, v.name).apply()

    /** Learn the user's words, phrases, typos and touch positions, on the phone only. */
    var learnFromTyping: Boolean
        get() = prefs.getBoolean(KEY_LEARN, true)
        set(v) = prefs.edit().putBoolean(KEY_LEARN, v).apply()

    /** Suggest from what was learned, not only from the built-in dictionary. */
    var personalSuggestions: Boolean
        get() = prefs.getBoolean(KEY_PERSONAL, true)
        set(v) = prefs.edit().putBoolean(KEY_PERSONAL, v).apply()

    /** Offer an emoji for the word being typed or just typed (#42). */
    var emojiSuggestions: Boolean
        get() = prefs.getBoolean(KEY_EMOJI, true)
        set(v) = prefs.edit().putBoolean(KEY_EMOJI, v).apply()

    /** Typed emoticons offer their emoji, and an emoji put in offers its emoticon (#288). */
    var emoticons: Boolean
        get() = prefs.getBoolean(KEY_EMOTICONS, true)
        set(v) = prefs.edit().putBoolean(KEY_EMOTICONS, v).apply()

    /**
     * Names typed in lower case get their capital letter: countries, cities, companies, people's
     * names ("paris" -> "Paris", #370). On by default; off leaves every word in the case typed.
     */
    var capitalizeNames: Boolean
        get() = prefs.getBoolean(KEY_CAPITALIZE_NAMES, true)
        set(v) = prefs.edit().putBoolean(KEY_CAPITALIZE_NAMES, v).apply()

    /**
     * Offer swearing and slurs like any other word (#907). Off by default, and only an adult turns it on:
     * the switch asks for the age first ([askAdult]).
     */
    var offerRudeWords: Boolean
        get() = prefs.getBoolean(KEY_OFFER_RUDE_WORDS, false)
        set(v) = prefs.edit().putBoolean(KEY_OFFER_RUDE_WORDS, v).apply()

    /**
     * A long press puts the option picked most on that key first, over the key (#120). Off by
     * default: the keys keep the order their layout gives, which is what the corner hints show.
     */
    var longPressByUse: Boolean
        get() = prefs.getBoolean(KEY_LONG_PRESS_BY_USE, false)
        set(v) = prefs.edit().putBoolean(KEY_LONG_PRESS_BY_USE, v).apply()

    /** The spelling and punctuation check (#126); [TextCheckMode.SUGGEST] by default. */
    var textCheck: TextCheckMode
        get() = TextCheckMode.byName(prefs.getString(KEY_TEXT_CHECK, null))
        set(v) = prefs.edit().putString(KEY_TEXT_CHECK, v.name).apply()

    /** A space after a comma, ; ! and ? typed right after a word (#40, [AutoSpace.afterComma]). On by default. */
    var spaceAfterComma: Boolean
        get() = prefs.getBoolean(KEY_SPACE_AFTER_COMMA, AutoSpace().afterComma)
        set(v) = prefs.edit().putBoolean(KEY_SPACE_AFTER_COMMA, v).apply()

    /** A space after a period typed right after a word (#40, [AutoSpace.afterPeriod]). Off by default. */
    var spaceAfterPeriod: Boolean
        get() = prefs.getBoolean(KEY_SPACE_AFTER_PERIOD, AutoSpace().afterPeriod)
        set(v) = prefs.edit().putBoolean(KEY_SPACE_AFTER_PERIOD, v).apply()

    /** A space after a picked suggestion (#40, [AutoSpace.afterPick]). On by default. */
    var spaceAfterPick: Boolean
        get() = prefs.getBoolean(KEY_SPACE_AFTER_PICK, AutoSpace().afterPick)
        set(v) = prefs.edit().putBoolean(KEY_SPACE_AFTER_PICK, v).apply()

    /** The three automatic space switches together, as the keyboard reads them each time it shows. */
    val autoSpace: AutoSpace
        get() = AutoSpace(afterComma = spaceAfterComma, afterPeriod = spaceAfterPeriod, afterPick = spaceAfterPick)

    /**
     * The sign kept on the 123 page's currency key (#41), one of [CurrencyKey.CHOICES]; null (the
     * default, and any value this version does not offer) is Automatic: the keyboard language picks it.
     */
    var currencyKey: String?
        get() = prefs.getString(KEY_CURRENCY_KEY, null)?.takeIf { it in CurrencyKey.CHOICES }
        set(v) = prefs.edit().putString(KEY_CURRENCY_KEY, v?.takeIf { it in CurrencyKey.CHOICES } ?: CURRENCY_AUTOMATIC).apply()

    /** The language the keyboard opens in (#147). */
    var startLanguage: StartLanguage
        get() = StartLanguage.byName(prefs.getString(KEY_START_LANGUAGE, null))
        set(v) = prefs.edit().putString(KEY_START_LANGUAGE, v.name).apply()

    /** The language code [StartLanguage.FIXED] opens in ("en"); null until one is picked. */
    var fixedLanguage: String?
        get() = prefs.getString(KEY_FIXED_LANGUAGE, null)
        set(v) = prefs.edit().putString(KEY_FIXED_LANGUAGE, v).apply()

    /** The ids of the languages that are on, in order ("en,ru"), and the layouts picked ("en=azerty"): KeyboardLanguages' (#476), null until set. */
    var languages: String?
        get() = prefs.getString(KEY_LANGUAGES, null)
        set(v) = prefs.edit().putString(KEY_LANGUAGES, v).apply()

    var languageLayouts: String?
        get() = prefs.getString(KEY_LANGUAGE_LAYOUTS, null)
        set(v) = prefs.edit().putString(KEY_LANGUAGE_LAYOUTS, v).apply()

    /** One letter page for languages with the same letters, with the long-press letters of all of them (#981). */
    var sharedPage: Boolean
        get() = prefs.getBoolean(KEY_SHARED_PAGE, true)
        set(v) = prefs.edit().putBoolean(KEY_SHARED_PAGE, v).apply()

    var clipChip: Boolean
        get() = prefs.getBoolean(KEY_CLIP_CHIP, true)
        set(value) = prefs.edit().putBoolean(KEY_CLIP_CHIP, value).apply()

    var clipPastes: ClipPastes
        get() = prefs.getString(KEY_CLIP_PASTES, null).let { name ->
            ClipPastes.entries.firstOrNull { it.name == name } ?: ClipPastes.ONE
        }
        set(value) = prefs.edit().putString(KEY_CLIP_PASTES, value.name).apply()

    var clipTime: ClipTime
        get() = prefs.getString(KEY_CLIP_TIME, null).let { name ->
            ClipTime.entries.firstOrNull { it.name == name } ?: ClipTime.MIN_1
        }
        set(value) = prefs.edit().putString(KEY_CLIP_TIME, value.name).apply()

    /** Keep a history of copied texts for the clipboard panel (#22). */
    var clipboardHistory: Boolean
        get() = prefs.getBoolean(KEY_CLIPBOARD, true)
        set(v) = prefs.edit().putBoolean(KEY_CLIPBOARD, v).apply()

    /** How long an unpinned copy stays in the clipboard history. */
    var clipboardKeep: ClipKeep
        get() = ClipKeep.byName(prefs.getString(KEY_CLIPBOARD_KEEP, null))
        set(v) = prefs.edit().putString(KEY_CLIPBOARD_KEEP, v.name).apply()

    /**
     * Incognito (#36): nothing typed is learned or remembered and new copies are not kept in the
     * clipboard history, in every field. Off by default; switched from the toolbar or the Typing page.
     */
    var incognito: Boolean
        get() = prefs.getBoolean(KEY_INCOGNITO, false)
        set(v) {
            val ending = !v && prefs.getBoolean(KEY_INCOGNITO, false)
            prefs.edit().putBoolean(KEY_INCOGNITO, v).apply {
                if (ending) putLong(KEY_INCOGNITO_ENDED_AT, System.currentTimeMillis())
            }.apply()
        }

    /**
     * When incognito was last switched off (epoch ms, 0 = never). A copy made before then was made in
     * incognito, or before it, and is never kept, even when the keyboard first sees it later (#36).
     */
    val incognitoEndedAt: Long
        get() = prefs.getLong(KEY_INCOGNITO_ENDED_AT, 0L)

    /**
     * Lens mode for low vision (#401): a touch on the keys moves a focus shown enlarged in a lens above the
     * finger, and lifting types the key in focus. Off by default; switched with the Lens tool.
     */
    var lensMode: Boolean
        get() = prefs.getBoolean(KEY_LENS_MODE, false)
        set(v) = prefs.edit().putBoolean(KEY_LENS_MODE, v).apply()

    /** Keep the tools behind the toolbar's grid button (#160); off shows the pinned tools all the time. */
    var groupTools: Boolean
        get() = prefs.getBoolean(KEY_GROUP_TOOLS, true)
        set(v) = prefs.edit().putBoolean(KEY_GROUP_TOOLS, v).apply()

    var separateRedo: Boolean
        get() = prefs.getBoolean(KEY_SEPARATE_REDO, false)
        set(v) = prefs.edit().putBoolean(KEY_SEPARATE_REDO, v).apply()

    /**
     * When the saved words last changed in the settings (a word removed, everything forgotten;
     * epoch ms, 0 = never). The keyboard drops what it holds in memory and reloads when it changes.
     */
    var dictionaryChangedAt: Long
        get() = prefs.getLong(KEY_DICTIONARY_CHANGED_AT, 0L)
        set(v) = prefs.edit().putLong(KEY_DICTIONARY_CHANGED_AT, v).apply()

    fun markDictionaryChanged() { dictionaryChangedAt = System.currentTimeMillis() }

    /**
     * The keyboard's mode for one [turn] of the screen (#1123), as chosen: whether it can be shown is
     * [KeyboardModes.shown]. Until one is chosen, the one-handed setting of before ([KEY_ONE_HANDED]) holds.
     */
    fun keyboardMode(turn: ScreenTurn): KeyboardMode =
        KeyboardModes.parse(prefs.getString(modeKey(turn), null), prefs.getString(KEY_ONE_HANDED, null))

    /** Keeps [mode] for [turn]; a one-handed mode also remembers its side. */
    fun setKeyboardMode(turn: ScreenTurn, mode: KeyboardMode) {
        val edit = prefs.edit().putString(modeKey(turn), KeyboardModes.format(mode))
        if (mode.side != OneHandedMode.OFF) edit.putString(KEY_ONE_HANDED_SIDE, OneHanded.format(mode.side))
        edit.apply()
    }

    /** The split keyboard's gap and doubled middle letters (#1123), the same for both turns of the screen. */
    var split: SplitLayout.Choice
        get() = SplitLayout.Choice(
            prefs.getInt(KEY_SPLIT_GAP, SplitLayout.DEFAULT_GAP_PCT).coerceIn(SplitLayout.GAP_RANGE),
            prefs.getBoolean(KEY_SPLIT_DOUBLE, true),
        )
        set(v) = prefs.edit().putInt(KEY_SPLIT_GAP, v.gapPct).putBoolean(KEY_SPLIT_DOUBLE, v.doubleMiddle).apply()

    private fun modeKey(turn: ScreenTurn) = when (turn) {
        ScreenTurn.UPRIGHT -> KEY_MODE_UPRIGHT
        ScreenTurn.SIDEWAYS -> KEY_MODE_SIDEWAYS
    }

    /** The keys stored so far: a setting never changed has none (the settings home's tips, #181). */
    val storedKeys: Set<String>
        get() = prefs.all.keys.toSet()

    /** The side one-handed mode used last, where the tool turns it on again. */
    val oneHandedSide: OneHandedMode
        get() = OneHanded.parseSide(prefs.getString(KEY_ONE_HANDED_SIDE, null))

    companion object {
        const val FILE = "typing"
        const val KEY_AUTOCORRECT = "autocorrect"
        const val KEY_LEARN = "learn_from_typing"
        const val KEY_PERSONAL = "personal_suggestions"
        const val KEY_EMOJI = "emoji_suggestions"
        const val KEY_EMOTICONS = "emoticons"
        const val KEY_LONG_PRESS_BY_USE = "long_press_by_use"
        const val KEY_CURRENCY_KEY = "currency_key"
        /** [KEY_CURRENCY_KEY]'s value for Automatic. */
        const val CURRENCY_AUTOMATIC = "auto"
        const val KEY_CAPITALIZE_NAMES = "capitalize_names"
        const val KEY_OFFER_RUDE_WORDS = "offer_rude_words"
        const val KEY_TEXT_CHECK = "text_check"
        const val KEY_SPACE_AFTER_COMMA = "space_after_comma"
        const val KEY_SPACE_AFTER_PERIOD = "space_after_period"
        const val KEY_SPACE_AFTER_PICK = "space_after_pick"
        const val KEY_DICTIONARY_CHANGED_AT = "dictionary_changed_at"
        const val KEY_START_LANGUAGE = "start_language"
        const val KEY_FIXED_LANGUAGE = "fixed_language"
        const val KEY_LANGUAGES = "languages"
        const val KEY_LANGUAGE_LAYOUTS = "language_layouts"
        const val KEY_SHARED_PAGE = "shared_letter_page"
        const val KEY_MODE_UPRIGHT = "keyboard_mode_upright"
        const val KEY_MODE_SIDEWAYS = "keyboard_mode_sideways"
        const val KEY_SPLIT_GAP = "split_gap"
        const val KEY_SPLIT_DOUBLE = "split_double_middle"
        /** The one-handed setting of before the modes (#1123), for both turns: only read, until a mode is chosen. */
        const val KEY_ONE_HANDED = "one_handed"
        const val KEY_ONE_HANDED_SIDE = "one_handed_side"
        const val KEY_CLIP_CHIP = "clip_chip"
        const val KEY_CLIP_PASTES = "clip_pastes"
        const val KEY_CLIP_TIME = "clip_time"
        const val KEY_CLIPBOARD = "clipboard_history"
        const val KEY_CLIPBOARD_KEEP = "clipboard_keep"
        const val KEY_GROUP_TOOLS = "group_tools"
        const val KEY_SEPARATE_REDO = "separate_redo"
        const val KEY_INCOGNITO = "incognito"
        const val KEY_LENS_MODE = "lens_mode"
        /** When incognito was last switched off; Restore defaults keeps it (see SettingsReset). */
        const val KEY_INCOGNITO_ENDED_AT = "incognito_ended_at"
    }
}
