package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow

/**
 * A setting the settings search (#60) finds. The page draws [label] and [about] from the same strings, and the
 * search finds the setting on its page by [label], so a renamed one is renamed here too.
 *
 * SettingsIndexTest builds every page and fails when a switch, slider, choice, row or button on it is not here:
 * a new setting is added to [SettingsIndex] with it.
 */
class SearchEntry internal constructor(
    /** Its page; null for the home list itself. */
    val page: SettingsPage?,
    /** Its label as the page shows it; 0 for the page itself, or with [plain]. */
    @StringRes val label: Int = 0,
    /** The note under it. */
    @StringRes val about: Int = 0,
    /** Other words people look for it by, each a list in the app's language. */
    val words: List<Int> = emptyList(),
    /** What the page points out while the setting itself is not shown: the switch or choice that brings it. */
    @StringRes val within: Int = 0,
    /** A label that has no string: Debug mode's pages are for testers and stay English. */
    val plain: String? = null,
    /** What the page puts into [about]. */
    val aboutArg: ((Context) -> Any)? = null,
    /** Whether this build, on this device, shows it at all. */
    val shown: (Context) -> Boolean = { true },
) {
    /** The page itself, not a setting on it. */
    val wholePage: Boolean get() = label == 0 && plain == null

    fun title(ctx: Context): String = plain ?: ctx.getString(if (label != 0) label else page!!.titleRes)
}

internal object SettingsIndex {

    /** Everything the search can find in this build on this device. */
    fun entries(ctx: Context): List<SearchEntry> = (pages() + SETTINGS + Distribution.searchEntries).filter { it.shown(ctx) }

    /** Every page a link may open. A model's page needs its model, and the feedback form the relay. */
    private fun pages(): List<SearchEntry> = SettingsPage.entries
        .filter { it.available && it.linkable && it != SettingsPage.MODEL }
        .map { page ->
            SearchEntry(page, about = page.descriptionRes, words = pageWords(page), shown = { page != SettingsPage.FEEDBACK || FeedbackRelay.available })
        }

    private fun pageWords(page: SettingsPage): List<Int> = when (page) {
        SettingsPage.THEMES -> listOf(R.string.search_words_theme)
        SettingsPage.BACKGROUND -> listOf(R.string.search_words_background)
        SettingsPage.KEYS -> listOf(R.string.search_words_skins, R.string.search_words_size)
        SettingsPage.LIGHTS -> listOf(R.string.search_words_lights)
        SettingsPage.VOICE, SettingsPage.VOICE_CONSENT -> listOf(R.string.search_words_voice)
        SettingsPage.VIBRATION -> listOf(R.string.search_words_sound, R.string.search_words_vibration)
        SettingsPage.LANGUAGES -> listOf(R.string.search_words_languages)
        SettingsPage.AUTOCORRECT -> listOf(R.string.search_words_autocorrect, R.string.search_words_suggestions)
        SettingsPage.DICTIONARY, SettingsPage.LEARNED_WORDS -> listOf(R.string.search_words_learning)
        SettingsPage.MY_TYPING -> listOf(R.string.search_words_my_typing)
        SettingsPage.NEVER_SUGGEST -> listOf(R.string.search_words_suggestions, R.string.search_words_rude)
        SettingsPage.BACKUP -> listOf(R.string.search_words_backup)
        SettingsPage.AI -> listOf(R.string.search_words_ai)
        SettingsPage.MODELS -> listOf(R.string.search_words_ai, R.string.search_words_downloads)
        SettingsPage.DOWNLOADS -> listOf(R.string.search_words_downloads)
        SettingsPage.HELP, SettingsPage.FEEDBACK -> listOf(R.string.search_words_feedback, R.string.search_words_help)
        SettingsPage.HELP_US -> listOf(R.string.search_words_logs)
        SettingsPage.OPEN_SOURCE -> listOf(R.string.search_words_legal)
        SettingsPage.ABOUT, SettingsPage.WHATS_NEW -> listOf(R.string.search_words_about)
        SettingsPage.TUTORIAL -> listOf(R.string.search_words_help, R.string.search_words_start)
        SettingsPage.TOOLBAR_BUTTONS -> listOf(R.string.search_words_toolbar)
        SettingsPage.EMOTICONS -> listOf(R.string.search_words_emoji)
        SettingsPage.MY_SOUNDS -> listOf(R.string.search_words_own_sounds, R.string.search_words_sound)
        else -> emptyList()
    }

    /** The settings, page by page, in the order each page shows them. */
    private val SETTINGS: List<SearchEntry> = buildList {
        on(null) {
            add(R.string.home_enable_keyboard, words = R.string.search_words_start)
            add(R.string.home_switch_keyboard, words = R.string.search_words_start)
            add(R.string.home_guides, R.string.home_guides_desc, R.string.search_words_help)
            add(R.string.home_restore_button, R.string.home_restore_note, R.string.search_words_reset)
        }
        on(SettingsPage.THEMES) {
            add(R.string.look_mode_heading, R.string.look_mode_note, R.string.search_words_theme)
            add(R.string.icon_follows_enter_switch, R.string.icon_follows_enter_note, R.string.search_words_icon)
        }
        on(SettingsPage.BACKGROUND) {
            add(R.string.backdrop_match_button, R.string.backdrop_match_note, R.string.search_words_background, within = R.string.common_materials)
            add(R.string.common_materials, words = R.string.search_words_background)
            add(R.string.backdrop_section_moods, words = R.string.search_words_background)
            add(R.string.backdrop_section_photo, R.string.backdrop_photo_pick_note, R.string.search_words_background)
            add(R.string.backdrop_choose_photo, words = R.string.search_words_background, within = R.string.backdrop_section_photo)
            add(R.string.backdrop_zoom, words = R.string.search_words_background, within = R.string.backdrop_section_photo)
            add(R.string.backdrop_dim, words = R.string.search_words_background, within = R.string.backdrop_section_photo)
            add(R.string.backdrop_blur, words = R.string.search_words_background, within = R.string.backdrop_section_photo)
        }
        on(SettingsPage.KEYS) {
            add(R.string.skins_heading, R.string.skins_note, R.string.search_words_skins)
            add(R.string.skins_decor, words = R.string.search_words_skins, within = R.string.skins_heading)
            add(R.string.skins_deck, words = R.string.search_words_skins, within = R.string.skins_heading)
            add(R.string.look_section_key_shape, words = R.string.search_words_shape)
            add(R.string.look_corner_rounding, words = R.string.search_words_shape)
            add(R.string.look_depth, words = R.string.search_words_shape)
            add(R.string.look_reset_shape, words = R.string.search_words_reset)
            add(R.string.rim_color_heading, R.string.rim_note, R.string.search_words_shape, within = R.string.look_section_key_shape)
            add(R.string.rim_finish_heading, R.string.rim_note, R.string.search_words_shape, within = R.string.look_section_key_shape)
            add(R.string.look_keycaps, words = R.string.search_words_shape)
            add(R.string.look_entrance, R.string.look_entrance_note)
            add(R.string.look_case_heading, R.string.look_case_note, R.string.search_words_shape)
            add(R.string.look_accent_keys, words = R.string.search_words_theme)
            add(R.string.look_glow_letters, words = R.string.search_words_lights)
            add(R.string.low_vision_switch, R.string.low_vision_switch_note, R.string.search_words_low_vision)
            add(R.string.number_row_switch, R.string.number_row_note, R.string.search_words_digits)
            add(R.string.resize_height_slider, words = R.string.search_words_size)
            add(R.string.responsive_keys_switch, R.string.responsive_keys_note, R.string.search_words_size)
            add(R.string.look_key_width, words = R.string.search_words_size)
            add(R.string.look_letter_size, words = R.string.search_words_size)
            add(R.string.look_key_gap, words = R.string.search_words_size)
            add(R.string.look_row_gap, words = R.string.search_words_size)
            add(R.string.look_space_below, R.string.look_space_below_note, R.string.search_words_size)
            add(R.string.look_key_spring)
            add(R.string.look_suggestion_size, R.string.look_suggestion_size_note, R.string.search_words_size)
            add(R.string.lens_heading, R.string.lens_note, R.string.search_words_low_vision)
            add(R.string.lens_offset_slider, R.string.lens_offset_note, R.string.search_words_low_vision)
            add(R.string.lens_hold_slider, R.string.lens_hold_note, R.string.search_words_low_vision)
            add(R.string.lens_speech_switch, R.string.lens_speech_note, R.string.search_words_low_vision)
            add(R.string.look_font_heading, words = R.string.search_words_font)
            add(R.string.fonts_weight_heading, words = R.string.search_words_font)
            add(R.string.look_corner_hints)
            add(R.string.look_capital_letters, words = R.string.search_words_capitals)
            add(R.string.look_blank_keys, R.string.look_blank_keys_note, R.string.search_words_blank)
            add(R.string.letters_heading, R.string.letters_note, R.string.search_words_font)
        }
        on(SettingsPage.LIGHTS) {
            add(R.string.lights_backlight_brightness, R.string.lights_backlight_note, R.string.search_words_lights)
            add(R.string.lights_function_legends, R.string.lights_function_note, R.string.search_words_lights)
            add(R.string.lights_section_rgb, words = R.string.search_words_lights)
            add(R.string.lights_light_brightness, words = R.string.search_words_lights)
            // Shown only for an effect that moves.
            add(R.string.lights_effect_speed, words = R.string.search_words_lights, within = R.string.lights_section_rgb)
            add(R.string.lights_reflections, R.string.lights_reflections_note, R.string.search_words_lights)
            add(R.string.lights_reflection_strength, words = R.string.search_words_lights)
            add(R.string.lights_color_pressed, words = R.string.search_words_lights)
            add(R.string.lights_pressed_color_heading, words = R.string.search_words_lights)
            add(R.string.lights_use_accent, words = R.string.search_words_lights)
            add(R.string.lights_use_app_color, words = R.string.search_words_lights)
            add(R.string.lights_keep_shift, words = R.string.search_words_capitals)
        }
        on(SettingsPage.VIBRATION) {
            add(R.string.sound_heading, words = R.string.search_words_sound)
            add(R.string.sound_volume, words = R.string.search_words_sound)
            add(R.string.sound_mute_silent, R.string.sound_mute_silent_note, R.string.search_words_sound)
            add(R.string.sound_try_it, words = R.string.search_words_sound)
            add(R.string.vibration_title, R.string.vibration_note, R.string.search_words_vibration)
            add(R.string.vibration_release, words = R.string.search_words_vibration)
            add(R.string.vibration_space_own, R.string.vibration_space_note, R.string.search_words_vibration)
            add(R.string.vibration_space, words = R.string.search_words_vibration, within = R.string.vibration_space_own)
            add(R.string.vibration_tick_cursor, R.string.vibration_tick_cursor_note, R.string.search_words_vibration)
            add(R.string.vibration_tick_delete, R.string.vibration_tick_delete_note, R.string.search_words_vibration)
        }
        on(SettingsPage.LANGUAGES) {
            add(R.string.languages_on, R.string.languages_intro, R.string.search_words_languages)
            add(R.string.languages_shared, R.string.languages_shared_note, R.string.search_words_languages, within = R.string.languages_on)
            // Each language has its own page: the list is where it is opened from.
            add(R.string.language_layout_section, words = R.string.search_words_languages, within = R.string.languages_on)
            add(R.string.language_packs_more, words = R.string.search_words_languages, within = R.string.languages_on)
            // Gone once the list is there.
            add(R.string.language_packs_ask, words = R.string.search_words_languages, within = R.string.languages_on)
        }
        on(SettingsPage.TYPING) {
            add(R.string.typing_auto_caps, words = R.string.search_words_capitals)
            add(R.string.capitalize_names, R.string.capitalize_names_note, R.string.search_words_capitals)
            add(R.string.typing_double_space, words = R.string.search_words_punctuation)
            add(R.string.typing_space_cursor, words = R.string.search_words_cursor)
            add(R.string.faster_delete, R.string.faster_delete_note, R.string.search_words_delete)
            add(R.string.typing_key_preview, words = R.string.search_words_long_press)
            add(R.string.long_press_by_use, R.string.long_press_by_use_note, R.string.search_words_long_press)
            add(R.string.long_press_time, R.string.long_press_time_note, R.string.search_words_long_press)
            add(R.string.comma_key_switch, R.string.space_keys_note, R.string.search_words_punctuation)
            add(R.string.period_key_switch, R.string.space_keys_note, R.string.search_words_punctuation)
            add(R.string.tablet_keys_switch, R.string.tablet_keys_note, R.string.search_words_cursor, shown = { KeyboardWindow.area(it).tablet })
            // The three switches say only "After a comma": the heading says what comes there.
            add(R.string.auto_space_comma, R.string.auto_space_section, R.string.search_words_punctuation)
            add(R.string.auto_space_period, R.string.auto_space_section, R.string.search_words_punctuation)
            add(R.string.auto_space_pick, R.string.auto_space_section, R.string.search_words_suggestions)
            add(R.string.currency_key_section, R.string.currency_key_note, R.string.search_words_currency)
            add(R.string.typing_language_section, R.string.typing_language_note, R.string.search_words_languages)
            add(R.string.typing_mode_section, R.string.typing_mode_note, R.string.search_words_mode)
            add(R.string.typing_mode_upright, R.string.typing_mode_section, R.string.search_words_mode)
            add(R.string.typing_mode_sideways, R.string.typing_mode_section, R.string.search_words_mode)
            add(R.string.tool_incognito, R.string.typing_incognito_note, R.string.search_words_private)
            add(R.string.tool_clipboard, R.string.typing_clipboard_note, R.string.search_words_clipboard)
            add(R.string.typing_clipboard_history, R.string.typing_clipboard_note, R.string.search_words_clipboard)
            add(R.string.clip_chip_switch, R.string.clip_chip_note, R.string.search_words_clipboard)
            add(R.string.clip_chip_pastes, words = R.string.search_words_clipboard, within = R.string.clip_chip_switch)
            add(R.string.clip_chip_time, words = R.string.search_words_clipboard, within = R.string.clip_chip_switch)
            add(R.string.typing_group_tools, R.string.typing_group_tools_note, R.string.search_words_toolbar)
            add(R.string.separate_redo, words = R.string.search_words_toolbar)
        }
        on(SettingsPage.TOOLBAR_BUTTONS) {
            add(R.string.toolbar_buttons_reset, words = R.string.search_words_toolbar)
        }
        on(SettingsPage.AUTOCORRECT) {
            add(R.string.typing_autocorrect_section, R.string.typing_autocorrect_note, R.string.search_words_autocorrect)
            add(R.string.typing_personal, R.string.typing_personal_note, R.string.search_words_suggestions)
            add(R.string.typing_emoji, R.string.typing_emoji_note, R.string.search_words_emoji)
            add(R.string.emoticons_switch, R.string.emoticons_switch_note, R.string.search_words_emoji)
            add(R.string.rude_words_switch, R.string.rude_words_note, R.string.search_words_rude)
            add(R.string.text_check_title, R.string.text_check_note, R.string.search_words_autocorrect)
        }
        on(SettingsPage.VOICE) {
            add(R.string.voice_engine_section, words = R.string.search_words_voice)
            add(R.string.voice_engine_phone, words = R.string.search_words_voice)
            add(R.string.voice_engine_own, R.string.voice_own_note, R.string.search_words_voice)
            add(R.string.voice_models_section, words = R.string.search_words_voice)
            // "Retry" when the list did not come.
            add(R.string.voice_models_ask, words = R.string.search_words_voice, within = R.string.voice_models_section)
            add(R.string.voice_microphone_section, words = R.string.search_words_voice)
            add(R.string.voice_above_keys, R.string.voice_above_keys_note, R.string.search_words_voice)
            add(R.string.voice_only_phone, R.string.voice_only_phone_note, R.string.search_words_voice)
            add(R.string.voice_languages_section, R.string.voice_languages_note, R.string.search_words_voice)
        }
        on(SettingsPage.DICTIONARY) {
            add(R.string.dict_learn_switch, R.string.dict_learn_note, R.string.search_words_learning)
            add(R.string.dict_forget_button, R.string.dict_forget_note, R.string.search_words_reset)
        }
        on(SettingsPage.LEARNED_WORDS) {
            add(R.string.learned_add_button, words = R.string.search_words_learning)
            add(R.string.learned_removed_section, R.string.learned_removed_note, R.string.search_words_learning)
        }
        on(SettingsPage.NEVER_SUGGEST) {
            add(R.string.never_suggest_add, R.string.never_suggest_intro, R.string.search_words_suggestions)
        }
        on(SettingsPage.MY_TYPING) {
            add(R.string.my_typing_delete, R.string.my_typing_delete_note, R.string.search_words_my_typing)
        }
        on(SettingsPage.BACKUP) {
            add(R.string.backup_save, R.string.backup_save_note, R.string.search_words_backup)
            add(R.string.backup_restore, R.string.backup_restore_note, R.string.search_words_backup)
        }
        on(SettingsPage.AI) {
            add(R.string.ai_change_model, R.string.ai_change_model_desc, R.string.search_words_ai)
            add(R.string.ai_try_it, words = R.string.search_words_ai)
            add(R.string.ai_style, words = R.string.search_words_ai)
            add(R.string.ai_language, words = R.string.search_words_ai)
            add(R.string.ai_run_on, words = R.string.search_words_ai)
            add(R.string.packs_title, R.string.packs_about, R.string.search_words_translate, aboutArg = { TranslateLogic.PACK_MB })
            add(R.string.packs_wifi_only, words = R.string.search_words_translate)
        }
        on(SettingsPage.MODELS) {
            add(R.string.models_add_own, words = R.string.search_words_ai)
            add(R.string.models_filters, words = R.string.search_words_ai)
            add(R.string.models_reset, words = R.string.search_words_ai)
        }
        on(SettingsPage.DOWNLOADS) {
            add(R.string.downloads_mobile_data, R.string.downloads_mobile_data_note, R.string.search_words_downloads)
            add(R.string.downloads_token_title, R.string.downloads_token_note, R.string.search_words_downloads)
        }
        on(SettingsPage.ABOUT) {
            add(R.string.wizard_again, R.string.wizard_desc, R.string.search_words_first_steps)
        }
        on(SettingsPage.HELP) {
            add(R.string.feedback_bug, R.string.feedback_bug_desc_form, R.string.search_words_feedback)
            add(R.string.feedback_feature, R.string.feedback_feature_desc, R.string.search_words_feedback)
            add(R.string.feedback_idea, R.string.feedback_idea_desc_form, R.string.search_words_feedback)
            add(R.string.feedback_question, R.string.feedback_question_desc_form, R.string.search_words_feedback)
            add(R.string.help_all_pages, R.string.help_all_pages_desc, R.string.search_words_help)
            add(R.string.logs_stats_switch, R.string.logs_stats_note, R.string.search_words_logs)
            add(R.string.logs_words_switch, R.string.logs_words_note, R.string.search_words_logs, within = R.string.logs_stats_switch)
            add(R.string.crash_settings_offer, R.string.crash_settings_note, R.string.search_words_logs, aboutArg = { it.getString(R.string.app_name) })
            add(R.string.crash_relay_auto_switch, words = R.string.search_words_logs, shown = { CrashRelay.available })
            add(R.string.help_us_privacy, R.string.help_privacy_desc, R.string.search_words_legal)
            add(R.string.help_terms, R.string.help_terms_desc, R.string.search_words_legal)
        }
        on(SettingsPage.MY_SOUNDS) {
            add(R.string.my_sounds_length, words = R.string.search_words_own_sounds)
            add(R.string.my_sounds_record, R.string.my_sounds_how, R.string.search_words_own_sounds)
            add(R.string.my_sounds_pick_file, R.string.my_sounds_how, R.string.search_words_own_sounds)
        }
    }

    private class OnPage(val page: SettingsPage?, val to: MutableList<SearchEntry>) {
        fun add(@StringRes label: Int, @StringRes about: Int = 0, @StringRes words: Int = 0, @StringRes within: Int = 0, aboutArg: ((Context) -> Any)? = null, shown: (Context) -> Boolean = { true }) {
            to += SearchEntry(page, label, about, if (words == 0) emptyList() else listOf(words), within, aboutArg = aboutArg, shown = shown)
        }
    }

    private fun MutableList<SearchEntry>.on(page: SettingsPage?, settings: OnPage.() -> Unit) = OnPage(page, this).settings()
}

/** One result: its texts in the app's language. */
internal class SearchFound(val entry: SearchEntry, val page: String, val title: String, val about: String)

/** The texts of [entries] in [ctx]'s language, read once, and what is typed looked up in them. Nothing typed is kept here. */
internal class SettingsLookup(ctx: Context, entries: List<SearchEntry> = SettingsIndex.entries(ctx)) {

    private class Line(val found: SearchFound, val words: List<Pair<String, Int>>)

    private val lines = entries.map { e ->
        val page = ctx.getString(e.page?.titleRes ?: R.string.home_settings_section)
        val about = when {
            e.about == 0 -> ""
            e.aboutArg != null -> ctx.getString(e.about, e.aboutArg.invoke(ctx))
            else -> ctx.getString(e.about)
        }
        val found = SearchFound(e, page, e.title(ctx), about)
        val words = searchWords(found.title).map { it to TITLE } + e.words.flatMap { searchWords(ctx.getString(it)) }.map { it to WORDS } +
            searchWords(about).map { it to ABOUT } + searchWords(page).map { it to PAGE }
        Line(found, words.distinct())
    }

    /** The settings that have every word of [typed], the best first; with a slip in a word only when nothing has them as typed. */
    fun find(typed: String): List<SearchFound> {
        val words = typedWords(typed)
        if (words.isEmpty()) return emptyList()
        return find(words, slips = false).ifEmpty { find(words, slips = true) }
    }

    private fun find(typed: List<String>, slips: Boolean): List<SearchFound> = lines.mapNotNull { line ->
        var score = 0
        var own = false
        for (t in typed) {
            var best = 0
            for ((word, weight) in line.words) {
                // One letter alone says too little: only the start of a title's word.
                if (t.length == 1 && weight != TITLE) continue
                val fit = wordFit(t, word, slips)
                if (fit == 0) continue
                best = maxOf(best, fit * weight)
                // The page's name helps to narrow down ("typing comma"), it does not find all its settings by itself.
                own = own || weight != PAGE || line.found.entry.wholePage
            }
            if (best == 0) return@mapNotNull null
            score += best
        }
        if (own) line.found to score else null
    }.sortedByDescending { it.second }.map { it.first }

    private companion object {
        const val TITLE = 20
        const val WORDS = 10
        const val ABOUT = 2
        const val PAGE = 1
    }
}
