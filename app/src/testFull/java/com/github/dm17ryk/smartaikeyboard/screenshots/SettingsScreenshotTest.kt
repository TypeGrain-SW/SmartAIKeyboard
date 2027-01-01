package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.about.Installers
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.LogRun
import com.github.dm17ryk.smartaikeyboard.debug.LogSendStatus
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.CrashInfo
import com.github.dm17ryk.smartaikeyboard.feedback.CrashKind
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.LlmProtocol
import com.github.dm17ryk.smartaikeyboard.llm.LlmService
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import com.github.dm17ryk.smartaikeyboard.move.AppMove
import com.github.dm17ryk.smartaikeyboard.move.MoveRole
import com.github.dm17ryk.smartaikeyboard.settings.FeedbackDraft
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.Highlight
import com.github.dm17ryk.smartaikeyboard.settings.LanguagesUi
import com.github.dm17ryk.smartaikeyboard.settings.MySounds
import com.github.dm17ryk.smartaikeyboard.settings.BandsView
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import android.os.SystemClock
import android.view.MotionEvent
import java.util.concurrent.Executor
import com.github.dm17ryk.smartaikeyboard.settings.HomeCardPrefs
import com.github.dm17ryk.smartaikeyboard.settings.NameWork
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.settings.News
import com.github.dm17ryk.smartaikeyboard.settings.Tip
import com.github.dm17ryk.smartaikeyboard.settings.Usage
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.dm17ryk.smartaikeyboard.update.ReleaseAsset
import com.github.dm17ryk.smartaikeyboard.update.UpdateOffer
import com.github.dm17ryk.smartaikeyboard.update.UpdatePrefs
import com.github.dm17ryk.smartaikeyboard.update.Version
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.NameRules
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.ime.BuiltInLanguages
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.CatalogResult
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackCatalog
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.catalog.HttpResponse
import com.github.dm17ryk.smartaikeyboard.llm.download.NetworkRule
import com.github.dm17ryk.smartaikeyboard.packs.PackStore
import com.github.dm17ryk.smartaikeyboard.settings.LanguagePackWork
import java.util.Locale
import org.junit.After
import org.junit.Before

/**
 * A page of Settings in an image; [crash] keeps a crash first, so home shows its card. [highlight]
 * opens Settings the way the first-run step's Turn it on does: at a setting, pointed out. [atEnd] shows
 * the page scrolled to its end; [at] scrolls it so the heading just above the text [at] is at the top.
 * [mode] is the keyboard's Light / Dark / AMOLED mode, saved before the page opens.
 */
enum class SettingsScreen(
    val id: String,
    val page: SettingsPage?,
    val crash: Boolean = false,
    val highlight: Highlight? = null,
    val atEnd: Boolean = false,
    val at: String? = null,
    val mode: ThemeMode? = null,
    /** A model of the user's own is added and chosen first (#327). */
    val ownModel: Boolean = false,
    /** The catalogue's state for the picture (#327): a saved list, a model's page, downloads. */
    val catalog: CatalogShot? = null,
    /** A newer release was found by an earlier check (#335): About shows it with its notes. */
    val updateOffer: Boolean = false,
    /** The model process answers status as a phone with an NPU, the model loaded on it ([fakeModelService]). */
    val modelService: Boolean = false,
    /** As [at], for a text from the app's strings: in the language the page is shown in. */
    @StringRes val atRes: Int = 0,
    /** Send logs now sent three logs earlier (#368): its line under the button says so. */
    val logsSent: Boolean = false,
    /** Debug mode is on (#85): home shows Done and Send logs under its try field. */
    val debugMode: Boolean = false,
    /** A few Never suggest words (#45) are on the list, in English, Russian and Hebrew. */
    val neverSuggestWords: Boolean = false,
    /** The keyboard's look, saved before the page opens (instead of [mode]'s). */
    val style: KeyboardStyle? = null,
    /** The build is the bridge (#456): home offers the move to the new app at its top. */
    val moveCard: Boolean = false,
    /** The sign kept on the currency key (#41), saved before the page opens; null is Automatic. */
    val currencyKey: String? = null,
    /** Obtainium installed the build (#457): About says it updates it, in place of the updater. */
    val obtainium: Boolean = false,
    /** My sounds' state (#542): a saved pack in use, or sounds just cut from a recording. */
    val mySounds: MySoundsShot? = null,
    /** Choosing the part of a sound (#702): the file just opened, or two places cut out of it. */
    val soundPart: SoundPartShot? = null,
    /** The sounds being cut by hand (#702). */
    val soundCut: SoundCutShot? = null,
    /** Which languages are on, and which one is open (#476). */
    val languages: LanguagesShot? = null,
    /** Home keeps its tip and announcement cards (#181); every other image has them closed. */
    val homeCards: Boolean = false,
    /** The phone in Russian: the page's own strings translated (its image is named "..._ru"). */
    val russian: Boolean = false,
    /** Learned words with a few learned words and the names the keyboard offers with a capital (#811). */
    val learnedNames: Boolean = false,
    /** My typing (#1179) with numbers made up ([MyTypingShot]). */
    val myTyping: Boolean = false,
) {
    HOME("home", null),
    /** Home with an announcement (the new key sounds) and a tip ("Did you know?") above the categories (#181). */
    HOME_CARDS("home_cards", null, homeCards = true),
    /** Home in Debug mode: Done and Send logs under "Try typing here" (#85). */
    HOME_DEBUG("home_debug", null, debugMode = true),
    CRASH_CARD("crash_card", null, crash = true),
    /** Home in the old id's last version, the bridge (#456): the move's card, Move now. */
    MOVE_CARD("move_card", null, moveCard = true),
    HELP("help", SettingsPage.HELP),
    ABOUT("about", SettingsPage.ABOUT),
    /** About with a new version to install (#335): its card under the build info. */
    ABOUT_UPDATE("about_update", SettingsPage.ABOUT, updateOffer = true),
    /** About of a build Obtainium installed (#457): Installed from Obtainium, and Updates says Obtainium updates it. */
    ABOUT_OBTAINIUM("about_obtainium", SettingsPage.ABOUT, obtainium = true),
    /** The first-run step, "Help make Typegrain better" (#260). */
    HELP_US("help_us", SettingsPage.HELP_US),
    /** Help & feedback with "Send crash reports automatically" pointed out. */
    SPOTLIGHT("spotlight_crash_auto_send", null, highlight = Highlight.CRASH_AUTO_SEND),
    /** The emoticon table, both ways (#288). */
    EMOTICONS("emoticons", SettingsPage.EMOTICONS),
    /** Its end: emoji to text, with the kaomoji. */
    EMOTICONS_END("emoticons_end", SettingsPage.EMOTICONS, atEnd = true),
    /** The feedback form (#278), new and empty, a bug chosen. */
    FEEDBACK("feedback", SettingsPage.FEEDBACK),
    /** Backup and restore (#58): save, restore, and what never goes in the file. */
    BACKUP("backup", SettingsPage.BACKUP),
    /** Themes, with the live keyboard under the page: its hints as the keyboard draws them, also in Hebrew. */
    THEMES("themes", SettingsPage.THEMES),
    /**
     * Themes in Russian (#775), at Vintage, whose first name is the longest ("Мята и золото"): the
     * collections' titles and the themes' names, also at the largest font.
     */
    THEMES_RU("themes_ru", SettingsPage.THEMES, russian = true, atRes = R.string.theme_collection_vintage),
    /** The same place in the other languages (#775): Hebrew, also at the largest font. */
    THEMES_NAMES("themes_names", SettingsPage.THEMES, atRes = R.string.theme_collection_vintage),
    /** Debug: what it records, where it goes, how to stop, and the way to the token guide (#307). */
    DEBUG("debug", SettingsPage.DEBUG),
    /** Debug's log buttons with the last send's result right under Send logs now (#368). */
    DEBUG_LOGS_SENT("debug_logs_sent", SettingsPage.DEBUG, at = "How to stop", logsSent = true),
    /** The token guide (#307): its top, the form's steps with their pictures, and its end. */
    TOKEN_GUIDE("token_guide", SettingsPage.TOKEN_GUIDE),
    TOKEN_GUIDE_FORM("token_guide_form", SettingsPage.TOKEN_GUIDE, at = "Check the owner and the expiry"),
    TOKEN_GUIDE_GENERATE("token_guide_generate", SettingsPage.TOKEN_GUIDE, at = "Check the permission and generate"),
    TOKEN_GUIDE_END("token_guide_end", SettingsPage.TOKEN_GUIDE, atEnd = true),
    /** Themes with the mode forced (#311): every card and the keyboard show that side, whatever the phone says. */
    THEMES_LIGHT("themes_mode_light", SettingsPage.THEMES, mode = ThemeMode.LIGHT),
    THEMES_DARK("themes_mode_dark", SettingsPage.THEMES, mode = ThemeMode.DARK),
    THEMES_AMOLED("themes_mode_amoled", SettingsPage.THEMES, mode = ThemeMode.AMOLED),
    /**
     * Models (#327): the catalogue from a saved list, the default (not downloaded), For this phone, a
     * small model of the user's own in use, and the list with greyed models.
     */
    MODELS("models", SettingsPage.MODELS, ownModel = true, catalog = CatalogShot.LIST),
    /** The end of Models' list: a model too big for the phone and one without a chat template, greyed. */
    MODELS_LIST("models_list", SettingsPage.MODELS, ownModel = true, atEnd = true, catalog = CatalogShot.LIST),
    /** Models with the Filters row open at Org, one maker chosen. */
    MODELS_FILTERS("models_filters", SettingsPage.MODELS, ownModel = true, catalog = CatalogShot.FILTERS),
    /** A model's page: its files, one on the phone and one downloading. */
    MODEL("model", SettingsPage.MODEL, catalog = CatalogShot.MODEL),
    /** Downloads: one running with its speed, one failed, one finished, then the models on the phone. */
    DOWNLOADS("downloads", SettingsPage.DOWNLOADS, ownModel = true, catalog = CatalogShot.DOWNLOADS),
    /**
     * Models' Your models (#341): the catalogue model of the user's own, in use, titled by its repository
     * with the name in its file under it.
     */
    MODELS_YOURS("models_yours", SettingsPage.MODELS, atRes = R.string.models_add_own, ownModel = true, catalog = CatalogShot.LIST),
    /**
     * On-device AI (#341) with that model in use: its Model section, where it last ran (a model process
     * that loaded it on the NPU), Change model and Try it.
     */
    AI("ai", SettingsPage.AI, ownModel = true, modelService = true),
    /**
     * Keys & look's font gallery (#324), as with Play services: each built-in font's card in its own
     * font, the cloud fonts' cards with the placeholder while their previews are on the way.
     */
    KEYS_FONTS("keys_fonts", SettingsPage.KEYS, atRes = R.string.look_font_heading),
    /** Typing, with the live keyboard: its switches, the long-press option picked most first among them (#120). */
    TYPING("typing", SettingsPage.TYPING),
    TYPING_CLIPBOARD("typing_clipboard", SettingsPage.TYPING, atRes = R.string.typing_clipboard_history),
    TYPING_CLIPBOARD_RU("typing_clipboard_ru", SettingsPage.TYPING, atRes = R.string.typing_clipboard_history, russian = true),
    /** Typing's switches for the comma and period keys beside the space bar (#119), with the live keyboard. */
    TYPING_SPACE_KEYS("typing_space_keys", SettingsPage.TYPING, atRes = R.string.comma_key_switch),
    /** Typing's long-press settings (#39): the option picked most first, then the Long-press time slider and its note. */
    TYPING_LONG_PRESS("typing_long_press", SettingsPage.TYPING, atRes = R.string.long_press_by_use),
    /** Typing's Automatic space switches (#40): after a comma, after a period, after a picked suggestion, and their note. */
    TYPING_AUTO_SPACE("typing_auto_space", SettingsPage.TYPING, atRes = R.string.auto_space_comma),
    /** Typing's Currency key (#41), Automatic: each keyboard language with the sign it picks. */
    TYPING_CURRENCY("typing_currency", SettingsPage.TYPING, atRes = R.string.currency_key_section),
    /** Typing's Currency key with € kept (#41): the row of signs to pick from. */
    TYPING_CURRENCY_ONE("typing_currency_one", SettingsPage.TYPING, atRes = R.string.currency_key_section, currencyKey = "€"),
    /**
     * Keys & look's Size section, with the live keyboard: the Large keys for low vision and Number row
     * switches (#386, #387), then the Keyboard height slider with Responsive keys under it (#25).
     */
    KEYS_SIZE("keys_size", SettingsPage.KEYS, atRes = R.string.low_vision_switch),
    /**
     * Keys & look's lens mode settings (#401): its note, how far above the finger the lens is, and
     * Speak the key in focus with its note; in English, Hebrew and Russian.
     */
    KEYS_LENS("keys_lens", SettingsPage.KEYS, atRes = R.string.lens_heading),
    KEYS_LENS_RU("keys_lens_ru", SettingsPage.KEYS, atRes = R.string.lens_heading, russian = true),
    /** Settings in Russian (#604): the home list, Keys & look at Realism, and Typing, every label from the strings. */
    HOME_RU("home_ru", null, russian = true),
    KEYS_REALISM_RU("keys_realism_ru", SettingsPage.KEYS, atRes = R.string.look_keycaps, russian = true),
    TYPING_RU("typing_ru", SettingsPage.TYPING, russian = true),
    /** The keyboard's mode (#1123), a choice for the screen upright and one for sideways; the same in Russian. */
    TYPING_MODE("typing_mode", SettingsPage.TYPING, atRes = R.string.typing_mode_section),
    TYPING_MODE_RU("typing_mode_ru", SettingsPage.TYPING, atRes = R.string.typing_mode_section, russian = true),
    /** Typing's start language and one-handed rows, in Russian (#604): the translated enum labels and the note. */
    TYPING_LANG_RU("typing_lang_ru", SettingsPage.TYPING, atRes = R.string.currency_key_section, russian = true),
    /** The top of Keys & look, in Russian (#604): the theme and case rows with translated names. */
    KEYS_RU("keys_ru", SettingsPage.KEYS, russian = true),
    /** Keys & look's fonts, in Russian (#604): the font weights and categories with translated names. */
    KEYS_FONTS_RU("keys_fonts_ru", SettingsPage.KEYS, atRes = R.string.look_font_heading, russian = true),
    /** Dictionary & learning: the saved words, and the way to Never suggest with its count (#45). */
    DICTIONARY("dictionary", SettingsPage.DICTIONARY, neverSuggestWords = true),
    /** Never suggest (#45): the list, a word in each language, each with its Remove button. */
    NEVER_SUGGEST("never_suggest", SettingsPage.NEVER_SUGGEST, neverSuggestWords = true),
    /** Learned words (#811): a few words, then the Names section, with a name an undo stopped; the page in English or Russian, or Hebrew over English names. */
    LEARNED_NAMES("learned_names", SettingsPage.LEARNED_WORDS, learnedNames = true, atRes = R.string.learned_names_section),
    LEARNED_NAMES_RU("learned_names_ru", SettingsPage.LEARNED_WORDS, learnedNames = true, atRes = R.string.learned_names_section, russian = true),
    /** My typing (#1179): the top, and the keys missed most; in English, Russian or Hebrew, and before anything was typed. */
    MY_TYPING("my_typing", SettingsPage.MY_TYPING, myTyping = true),
    MY_TYPING_RU("my_typing_ru", SettingsPage.MY_TYPING, myTyping = true, russian = true),
    MY_TYPING_KEYS("my_typing_keys", SettingsPage.MY_TYPING, myTyping = true, atEnd = true),
    MY_TYPING_KEYS_RU("my_typing_keys_ru", SettingsPage.MY_TYPING, myTyping = true, atEnd = true, russian = true),
    MY_TYPING_EMPTY("my_typing_empty", SettingsPage.MY_TYPING),
    /**
     * Keys & look with Antique chosen, tuned to 30% rounding on a taller wall (#434), with the live keyboard:
     * Rim color and Rim finish under the shape's sliders, a copper worn rim picked (#435).
     */
    KEYS_ROUND(
        "keys_round", SettingsPage.KEYS, atRes = R.string.look_section_realism,
        style = KeyboardStyle(shape = KeyShape.ANTIQUE, cornerPct = 30, depthPct = 80, rimColor = RimColor.COPPER, rimFinish = RimFinish.WORN),
    ),
    /** Keys & look's Key letters (#487): the six letter styles as cards, Dial picked, with the live keyboard. */
    KEYS_LETTERS("keys_letters", SettingsPage.KEYS, atRes = R.string.letters_heading, style = KeyboardStyle(letterStyle = LetterStyle.DIAL)),
    /** Keys & look's Skins (#494): the cards, Space mission worn, and its decorations and background switches. */
    KEYS_SKINS("keys_skins", SettingsPage.KEYS, atRes = R.string.skins_heading, style = KeyboardStyle().withSkin(Skins.byId("space_mission")!!)),
    /**
     * Keys & look's Skins at the six New Year cards (#535), Red and gold baubles worn: each card's letters in the
     * colors the keyboard gives its letter keys (red, blue, the night's scattered colors), not its punctuation's.
     */
    KEYS_SKINS_NEWYEAR(
        "keys_skins_newyear", SettingsPage.KEYS, atRes = R.string.skin_newyear_red_gold,
        style = KeyboardStyle().withSkin(Skins.byId("newyear_red_gold")!!),
    ),
    /**
     * Keys & look's Accents under a worn skin (#623), Space mission with both switches on: they are on offer, with
     * no note against them, and the live keyboard's letters take the spectrum and its Shift and Delete the skin's orange.
     */
    KEYS_SKIN_ACCENTS(
        "keys_skin_accents", SettingsPage.KEYS, atRes = R.string.look_section_accents,
        style = KeyboardStyle(glowLegends = true, accentKeys = true).withSkin(Skins.byId("space_mission")!!),
    ),
    /**
     * Sound & vibration's Sound (#529): Follow the skin first, chosen, saying what the skin worn (Hazard lab)
     * plays, then every pack, the volume and the try-it row.
     */
    SOUND("sound", SettingsPage.VIBRATION, style = KeyboardStyle().withSkin(Skins.byId("hazard_lab")!!)),
    /**
     * My sounds (#542): Your sounds with a saved pack in use and its buttons, then Make new sounds: how to
     * record, the Length row, Record and Pick a file, and what is kept.
     */
    MY_SOUNDS("my_sounds", SettingsPage.MY_SOUNDS, mySounds = MySoundsShot.PACKS),
    /** My sounds with sounds cut but not saved yet (#702): they wait there, to go on with or to drop. */
    MY_SOUNDS_DRAFT("my_sounds_draft", SettingsPage.MY_SOUNDS, mySounds = MySoundsShot.DRAFT),
    /** My sounds in Russian: every length of a sound reads in full (#711), and the button for a sound or a video. */
    MY_SOUNDS_RU("my_sounds_ru", SettingsPage.MY_SOUNDS, mySounds = MySoundsShot.PACKS, russian = true),
    /**
     * Choosing the part of a 4:32 file (#702): the whole of it in the strip, the waveform with the part between its
     * two edges, the play marker, the times, Keep and Cut out, how much is used, and Cut automatically.
     */
    SOUND_PART("sound_part", SettingsPage.MY_SOUNDS, soundPart = SoundPartShot.OPENED),
    SOUND_PART_RU("sound_part_ru", SettingsPage.MY_SOUNDS, soundPart = SoundPartShot.OPENED, russian = true),
    /** The same with two places cut out, hatched, and Undo on offer. */
    SOUND_PART_CUT("sound_part_cut", SettingsPage.MY_SOUNDS, soundPart = SoundPartShot.CUT_OUT),
    SOUND_PART_CUT_RU("sound_part_cut_ru", SettingsPage.MY_SOUNDS, soundPart = SoundPartShot.CUT_OUT, russian = true),
    /**
     * The sounds cut from a recording (#702): each a band in its keys' color with its number and their sign, one picked
     * with its two edges, its times and keys, Split, Join, Delete and Add, and which sounds take turns.
     */
    SOUND_CUT("sound_cut", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.FOUND),
    SOUND_CUT_RU("sound_cut_ru", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.FOUND, russian = true),
    /** An edge being dragged, close up: its time, and the quiet spot it went to. */
    SOUND_CUT_DRAG_RU("sound_cut_drag_ru", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.DRAGGED, russian = true),
    /** Cut by hand from nothing: two sounds added, the edges around the next. */
    SOUND_CUT_HAND("sound_cut_hand", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.BY_HAND),
    SOUND_CUT_HAND_RU("sound_cut_hand_ru", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.BY_HAND, russian = true),
    /** A stray click left out (#696): its grey band with a cross, and its line to hear it and take it back. */
    SOUND_CUT_LEFT("sound_cut_left", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.LEFT_OUT),
    SOUND_CUT_LEFT_RU("sound_cut_left_ru", SettingsPage.MY_SOUNDS, soundCut = SoundCutShot.LEFT_OUT, russian = true),
    /**
     * Toolbar buttons (#24) with nothing saved: the five default tools on the bar, each with its arrows
     * and switch, the bar full, then the first tools that are only in the tools panel.
     */
    TOOLBAR_BUTTONS("toolbar_buttons", SettingsPage.TOOLBAR_BUTTONS),
    /** Its end: the rest of the tools, the note on narrow windows and Reset to default. */
    TOOLBAR_BUTTONS_END("toolbar_buttons_end", SettingsPage.TOOLBAR_BUTTONS, atEnd = true),
    /** Languages (#476) as everybody has them: the three bundled ones, all on. */
    LANGUAGES("languages", SettingsPage.LANGUAGES, languages = LanguagesShot.ALL),
    LANGUAGES_RU("languages_ru", SettingsPage.LANGUAGES, languages = LanguagesShot.ALL, russian = true),
    /** Only one language on: its switch cannot be moved, and the page says why; the others are turned off. */
    LANGUAGES_ONE("languages_one", SettingsPage.LANGUAGES, languages = LanguagesShot.ONE),
    /** English and Spanish on (#981): the switch for one page of languages with the same letters. */
    LANGUAGES_SHARED("languages_shared", SettingsPage.LANGUAGES, languages = LanguagesShot.SHARED),
    LANGUAGES_SHARED_RU("languages_shared_ru", SettingsPage.LANGUAGES, languages = LanguagesShot.SHARED, russian = true),
    /** English's own page: its five layouts, AZERTY picked and drawn. */
    LANGUAGE("language", SettingsPage.LANGUAGES, languages = LanguagesShot.LAYOUTS),
    LANGUAGE_RU("language_ru", SettingsPage.LANGUAGES, languages = LanguagesShot.LAYOUTS, russian = true),
    /** The end of Languages with a catalogue (#955): an update, a language to download, one on its way, one that failed. */
    LANGUAGE_PACKS("language_packs", SettingsPage.LANGUAGES, languages = LanguagesShot.PACKS, atEnd = true),
    /** The same page before the list was asked for. */
    LANGUAGE_PACKS_ASK("language_packs_ask", SettingsPage.LANGUAGES, languages = LanguagesShot.PACKS_ASK, atEnd = true),
}

/** The languages (#476) as an image shows them. */
enum class LanguagesShot {
    ALL, ONE, LAYOUTS, SHARED, PACKS, PACKS_ASK;

    fun prepare(app: Context) {
        clear(app)
        if (this == SHARED) {
            val spanish = LanguageManifest(1, 1, "es", 1, "Español", "Spanish", script = "Latn")
            LanguagesUi.packs = { listOf(PackSource(File("none"), spanish)) }
            LanguagesUi.languages(app).run {
                setOn("es", true)
                setOn("he", false)
                setOrder(listOf("en", "es", "ru"))
            }
        }
        val languages = KeyboardLanguages(app)
        if (this == ONE) listOf("he", "ru").forEach { languages.setOn(it, false) }
        if (this == LAYOUTS) languages.setLayout("en", "azerty")
        if (this == PACKS || this == PACKS_ASK) LanguagesUi.work = packs(app)
    }

    /** The app's own work over a network that gives the list and no pack; its thread is the caller's. */
    private fun packs(app: Context): LanguagePackWork {
        fun entry(id: String, name: String, english: String, size: Long) =
            CatalogEntry(id, 1, 1, name, english, size, "0".repeat(64), listOf("https://packs.example/$id.zip"))
        val list = listOf(
            entry("ru", "Русский", "Russian", 3_400_000), entry("de", "Deutsch", "German", 2_900_000),
            entry("uk", "Українська", "Ukrainian", 3_100_000), entry("fr", "Français", "French", 640_000),
        )
        val tasks = ArrayDeque<Runnable>()
        val store = PackStore(
            File(app.cacheDir, "packs-shot"),
            { request ->
                if (request.url.endsWith(".zip")) throw IOException("no answer")
                HttpResponse(200, emptyMap(), ByteArray(1).inputStream())
            },
            "https://packs.example/catalog.json", { NetworkRule.Decision.GO }, { 1L shl 40 },
            readCatalog = { _, _, _ -> CatalogResult.Ok(PackCatalog(1, list)) },
        )
        val work = LanguagePackWork(app, store, on = true) { tasks += it }
        if (this == PACKS_ASK) return work
        work.check()
        tasks.removeFirst().run()
        idle()
        work.download(list[3])
        tasks.removeFirst().run()
        idle()
        work.download(list[2])
        work.job("uk")!!.done = 1_300_000
        return work
    }

    fun show(activity: SettingsActivity) {
        if (this != LAYOUTS) return
        LanguagesUi.open = "en"
        activity.open(SettingsPage.LANGUAGE)
        idle()
    }

    companion object {
        fun clear(app: Context) {
            LanguagesUi.open = null
            LanguagesUi.packs = null
            LanguagesUi.work = null
            app.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit()
                .remove(TypingPrefs.KEY_LANGUAGES).remove(TypingPrefs.KEY_LANGUAGE_LAYOUTS).commit()
        }
    }
}

/** The sounds being cut by hand (#702), as an image shows them. */
enum class SoundCutShot {
    FOUND, DRAGGED, BY_HAND, LEFT_OUT;

    fun show(activity: SettingsActivity) {
        val x = recording()
        // A click before the first tap, much shorter and softer than they are (#696).
        if (this == LEFT_OUT) for (i in 0 until RATE * 8 / 1000) x[(0.12 * RATE).toInt() + i] += if (i % 2 == 0) 0.03f else -0.03f
        val pcm = Pcm(x, RATE)
        MySounds.showForTests(if (this == BY_HAND) SoundDraft.uncut(pcm, filtered = true) else SoundDraft.ofFiltered(pcm))
        val cuts = checkNotNull(MySounds.cuts)
        val s = { v: Double -> (v * RATE).toInt() }
        when (this) {
            FOUND, DRAGGED, LEFT_OUT -> {
                cuts.pick(3)
                cuts.marker = s(2.61)
            }
            BY_HAND -> {
                cuts.step(cuts.draft.added(Cut(s(0.32), s(0.75)), PieceGroup.LETTERS).added(Cut(s(0.99), s(1.36)), PieceGroup.LETTERS), -1)
                cuts.pickFree(s(1.78))
                cuts.marker = s(1.8)
            }
        }
        if (this == DRAGGED) cuts.track.show(s(1.9), s(2.0))
        activity.open(SettingsPage.SOUND_CUT)
        idle()
        if (this == DRAGGED) drag(activity)
    }

    /** A finger on the flag of the picked sound's end, moved to between its two halves, not lifted. */
    private fun drag(activity: SettingsActivity) {
        val v = descendants(activity.window.decorView).filterIsInstance<BandsView>().first()
        val dp = activity.resources.displayMetrics.density
        val w = checkNotNull(MySounds.cuts).track.shown
        fun x(at: Int) = 30 * dp + (at - w.start).toFloat() / w.length * (v.width - 60 * dp)
        val end = checkNotNull(MySounds.cuts).edges!!.end
        val now = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to end, MotionEvent.ACTION_MOVE to (2.8 * RATE).toInt(), MotionEvent.ACTION_MOVE to (2.6 * RATE).toInt())) {
            MotionEvent.obtain(now, now, action, x(at) + 14 * dp, v.height - 10 * dp, 0).also { v.dispatchTouchEvent(it); it.recycle() }
        }
        idle()
    }

    private companion object {
        const val RATE = 8000

        /** Nine taps that die away, the fourth and fifth too close for a pause between them; always the same. */
        fun recording(): FloatArray {
            val x = FloatArray((6.2 * RATE).toInt())
            val r = java.util.Random(5)
            for (i in x.indices) x[i] = (r.nextGaussian() * 0.0008).toFloat()
            for ((t, amp, fade) in listOf(
                Triple(0.35, 0.8, 0.045), Triple(1.02, 0.9, 0.035), Triple(1.62, 0.62, 0.05), Triple(2.3, 0.95, 0.055), Triple(2.62, 0.7, 0.045),
                Triple(3.35, 0.8, 0.035), Triple(3.98, 0.5, 0.06), Triple(4.75, 0.85, 0.05), Triple(5.45, 0.75, 0.055),
            )) {
                val at = (t * RATE).toInt()
                for (i in 0 until (fade * 7 * RATE).toInt()) x[at + i] += (amp * kotlin.math.exp(-i / (fade * RATE)) * (r.nextDouble() * 2 - 1)).toFloat()
            }
            return x
        }
    }
}

/** The part of a sound being chosen (#702), as an image shows it. */
enum class SoundPartShot {
    OPENED, CUT_OUT;

    fun show(activity: SettingsActivity) {
        MySounds.reader = Executor { it.run() }
        val x = file()
        val part = MySounds.partForTests(MemorySource(x, RATE), x.size, if (this == OPENED) "Holiday.mp4" else "Desk taps.m4a")
        val s = { v: Double -> (v * RATE).toInt() }
        part.history.step(part.edit.withStart(s(12.4)).withEnd(s(47.9)))
        part.marker = s(27.3)
        if (this == CUT_OUT) {
            part.history.step(part.edit.keep())
            for ((a, b) in listOf(19.5 to 24.6, 36.2 to 41.0)) {
                part.history.step(part.edit.withEnd(s(b)).withStart(s(a)))
                part.history.step(checkNotNull(part.edit.cutOut()))
            }
            part.marker = s(31.0)
            part.track.showAll(part.edit.frame)
        }
        activity.open(SettingsPage.SOUND_PART)
        idle()
    }

    private companion object {
        const val RATE = 8000

        /** 4:32 of sounds of different strength with pauses, made up: always the same. */
        fun file(): FloatArray {
            val x = FloatArray(272 * RATE)
            val r = java.util.Random(7)
            var t = 1.2
            while (t < 270) {
                val amp = (0.35 + 0.6 * kotlin.math.abs(kotlin.math.sin(t / 23))) * (0.5 + 0.5 * r.nextDouble())
                val fade = 0.12 + 0.5 * r.nextDouble()
                val at = (t * RATE).toInt()
                for (i in 0 until minOf((fade * 6 * RATE).toInt(), x.size - at)) {
                    x[at + i] += (amp * kotlin.math.exp(-i / (fade * RATE)) * (r.nextDouble() * 2 - 1)).toFloat()
                }
                t += 0.5 + 2.2 * r.nextDouble() + if (r.nextDouble() < 0.12) 4.0 else 0.0
            }
            return x
        }
    }
}

/** What My sounds (#542) shows in an image. */
enum class MySoundsShot {
    PACKS, DRAFT;

    fun prepare(app: Context) {
        when (this) {
            PACKS -> {
                val root = UserPacks.root(app).apply { mkdirs() }
                val pieces = SoundDraft.of(recording()).pieces.map { it.samples to it.group }
                val pack = checkNotNull(UserPacks.write(root, UserPacks.newId(root), "Desk", OwnSoundSignals.RATE, pieces))
                SoundPrefs(app).choice = pack.id
            }
            DRAFT -> MySounds.showForTests(SoundDraft.of(recording()))
        }
    }

    companion object {
        /** Forgets My sounds' state and packs, so the next image starts without them. */
        fun clear(app: Context) {
            MySounds.reset()
            UserPacks.root(app).deleteRecursively()
        }

        /** Six taps of different strength and length over a quiet hiss, made up: always the same. */
        private fun recording(): Pcm {
            val x = OwnSoundSignals.noise(2.4, rms = 0.002f)
            listOf(0.5f, 0.8f, 0.35f, 0.6f, 0.7f, 0.9f).forEachIndexed { i, amp ->
                val at = 200 + 360 * i
                OwnSoundSignals.click(x, at, amp, seed = i.toLong())
                // The key's body: a short low thud under the click.
                OwnSoundSignals.burst(x, at, 60 + 20 * (i % 3), amp * 0.25f, 160.0 + 40 * i)
            }
            return Pcm(x, OwnSoundSignals.RATE)
        }
    }
}

data class SettingsCase(val screen: SettingsScreen, val device: Device, val look: Look) {
    /** The image, under app/src/test/screenshots. */
    val image: String get() = "settings/${screen.id}/${device.id}_${look.id}"

    override fun toString() = image
}

/** Settings on phones and tablets, upright and turned, in split screen, light, dark, Hebrew and a large font (#261). */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenshotTest(private val case: SettingsCase) {
    /** Robolectric is no arm64 device: these pages are those of one that can run the model (#1126). */
    @Before
    fun aDeviceThatRunsTheModel() {
        NativeLlm.obstacleSource = { null }
    }

    @After
    fun theRealDevice() {
        NativeLlm.obstacleSource = null
    }


    @get:Rule
    val relay = RelayShown()

    @get:Rule
    val fontPreviews = FontPreviewsPending()

    @get:Rule
    val updates = UpdatesShown()

    @get:Rule
    val decks = DecksAtOnce()

    @Test
    fun settings() {
        applyScreen(case.device, case.look)
        if (case.screen.russian) {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
        val app = ApplicationProvider.getApplicationContext<Context>()
        // The first-run step must not take over the page an image is meant to show.
        FirstRunHelp.step(app).markShown()
        if (case.screen.crash) CrashCatcher.store(app).save(CRASH)
        case.screen.mode?.let { StylePrefs.save(app, KeyboardStyle(themeMode = it)) }
        case.screen.style?.let { StylePrefs.save(app, it) }
        case.screen.currencyKey?.let { TypingPrefs(app).currencyKey = it }
        CatalogScreens.prepare(app, case.screen.catalog)
        if (case.screen.ownModel) addOwnModel(app)
        if (case.screen.updateOffer) UpdatePrefs(app).offer = UPDATE
        if (case.screen.modelService) fakeModelService(app as Application)
        if (case.screen.logsSent) DebugPrefs(app).logStatus = "12:00 " + LogSendStatus.of(app.resources, LogRun(3, 0, null), 3)
        if (case.screen.debugMode) DebugPrefs(app).enabled = true
        if (case.screen.neverSuggestWords) NEVER_SUGGEST_WORDS.forEach { NeverSuggest(app).add(it) }
        if (case.screen.myTyping) MyTypingShot.prepare(app, case)
        case.screen.mySounds?.prepare(app)
        case.screen.languages?.prepare(app)
        val nameExecutor = NameWork.executor
        val nameOpen = NameWork.open
        if (case.screen.learnedNames) {
            LearnedNamesShot.prepare(app, case.screen.russian)
            NameWork.executor = Executor { it.run() } // the page's own thread, here the caller's: the image waits for no thread
        }
        // The form's draft lives as long as the process: each image starts from a new, empty one.
        FeedbackDraft.startWith(FeedbackKind.BUG)
        FeedbackDraft.clearMessage()
        val intent = Intent(app, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, case.screen.page?.name)
            .putExtra(SettingsActivity.EXTRA_HIGHLIGHT, case.screen.highlight?.key)
        // Destroyed after the image, also when it or a check fails (ActivityController is AutoCloseable).
        if (case.screen.moveCard) AppMove.roleForTests = MoveRole.BRIDGE
        if (case.screen.obtainium) InstallSource.forTests = Installers("dev.imranr.obtainium", "dev.imranr.obtainium")
        // The home's cards (#181) are closed in every image but their own, which shows a phone that has
        // used no feature yet (not the features other tests in this JVM used).
        Usage.usesForTests = emptySet()
        if (!case.screen.homeCards) {
            val cards = HomeCardPrefs(app)
            Tip.entries.forEach { cards.closeTip(it.id) }
            News.entries.forEach { cards.closeNews(it.id) }
        }
        try {
            Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
                draw(controller.setup().get())
            }
        } finally {
            AppMove.roleForTests = null
            InstallSource.forTests = null
            MySoundsShot.clear(app)
            if (case.screen.languages != null) LanguagesShot.clear(app)
            if (case.screen.learnedNames) PersonalData.resetForTest()
            NameWork.executor = nameExecutor
            NameWork.open = nameOpen
            Usage.usesForTests = null
            TypingCounts.dayForTests = null
        }
        idle()
        CatalogScreens.clear()
        app.getSharedPreferences(NeverSuggest.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun draw(activity: SettingsActivity) {
        idle()
        if (case.screen.page == SettingsPage.DICTIONARY) {
            // The learned words' summary is counted on the personal data's thread (#736): the page as the
            // user sees it once the owner has answered, never its loading line.
            PersonalData.of(activity).await()
            val loading = activity.getString(R.string.learned_loading)
            idleUntil("the learned words' summary") {
                descendants(activity.window.decorView).none { it is TextView && it.text.toString() == loading }
            }
        }
        if (case.screen.learnedNames) {
            // The words, then the names (asked after them, on the owner's thread): the page once both are in.
            repeat(2) {
                PersonalData.of(activity).await()
                idle()
            }
        }
        if (case.screen.page == SettingsPage.MY_TYPING) {
            TypingCounts.of(activity).await()
            idle()
        }
        case.screen.soundPart?.show(activity)
        case.screen.soundCut?.show(activity)
        case.screen.languages?.show(activity)
        if (case.screen.crash) {
            // The card is drawn once the kept crashes are read, off the main thread.
            idleUntil("the crash card") {
                descendants(activity.window.decorView).any { it is TextView && it.isShown && it.text.contains("stopped unexpectedly") }
            }
        }
        case.screen.highlight?.let { highlight ->
            // The scroll to the setting and the ring's pulses end within a few seconds, ring fully drawn.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(SPOTLIGHT_SETTLE_S))
            val label = activity.getString(highlight.label)
            val ringed = descendants(activity.window.decorView).any { it is CompoundButton && it.text == label && it.foreground != null }
            assertTrue("${case.image}: \"$label\" is not pointed out", ringed)
        }
        val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
        if (case.screen.atEnd) {
            // Not Int.MAX_VALUE: ScrollView's clamp adds it to its height and overflows.
            scroll.scrollTo(0, (scroll.getChildAt(0).height - scroll.height).coerceAtLeast(0))
            idle()
        }
        val at = case.screen.at ?: case.screen.atRes.takeIf { it != 0 }?.let(activity::getString)
        at?.let { text ->
            // A section heading shows its text in capitals.
            val target = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text == text || it.text == text.uppercase() }
            val page = scroll.getChildAt(0) as ViewGroup
            val index = page.indexOfChild(target)
            if (index >= 0) {
                // The step's section heading sits just above its title: it shows too.
                val above = page.getChildAt((index - 1).coerceAtLeast(0))
                scroll.scrollTo(0, above.top)
            } else {
                // A text inside a section (a card's name): its card at the top, with a little room above it.
                val box = android.graphics.Rect()
                target.getDrawingRect(box)
                page.offsetDescendantRectToMyCoords(target, box)
                // The Names heading is the first child of its section, not a card's name: its own top.
                val card = if (case.screen.learnedNames) box.height() else (target.parent as? android.view.View)?.height ?: 0
                // A tenth of the screen above the card.
                scroll.scrollTo(0, (box.bottom - card - scroll.height / 10).coerceAtLeast(0))
            }
            idle()
        }
        capture(activity, case.image)

        // The header (back arrow and page title) and the page; not the live keyboard, which is the
        // keyboard's own, left to right.
        val back = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.contentDescription == activity.getString(R.string.activity_back) }
        val header = back.parent as View
        if (back.isShown) {
            // It points to the side it sits at, the way Back goes (#274): right on a right-to-left screen.
            val atRight = back.left + back.width / 2 > header.width / 2
            assertEquals("${case.image}: the back arrow points away from its side", if (atRight) "→" else "←", back.text.toString())
        }
        val mirrored = LayoutChecks.rightToLeft(header) + LayoutChecks.rightToLeft(scroll)
        // The live keyboard beside the page keeps its own direction: "[" stays "[" on a Hebrew page
        // (#296 review). Hidden on a page without it, so it adds nothing there.
        val screen = scroll.parent as ViewGroup
        val keyboard = (0 until screen.childCount).map { screen.getChildAt(it) }
            .filter { it !== header && it !== scroll }
            .flatMap { LayoutChecks.keyboardText(it) }

        // After the image: the check scrolls the page.
        val density = activity.resources.displayMetrics.density
        // Rows clear of their chevrons (#271); a page at a readable width, centred, on a tablet (#270).
        val widths = LayoutChecks.chevronGaps(scroll, density) + LayoutChecks.pageWidth(scroll, case.device.tablet, density)
        val helpUs = if (case.screen == SettingsScreen.HELP_US) helpUsChecks(activity, scroll) else emptyList()
        val problems = mirrored + keyboard + widths + LayoutChecks.page(scroll, density) + helpUs
        assertEquals("layout problems in ${case.image}", emptyList<String>(), problems)
    }

    /**
     * The first-run step: every text reads in full, none cut short with an ellipsis (#275); on a phone,
     * either way up, the pictures' captions take at most two lines (#276).
     */
    private fun helpUsChecks(activity: SettingsActivity, scroll: ScrollView): List<String> {
        val inFull = LayoutChecks.ellipsized(scroll)
        if (case.device.tablet || case.look.fontScale != 1f) return inFull
        val captions = listOf(R.string.help_us_step_stops, R.string.help_us_step_report, R.string.help_us_step_fixed).map(activity::getString)
        return inFull + LayoutChecks.lines(scroll, captions, HELP_US_CAPTION_LINES)
    }

    companion object {
        /** A crash as the card shows it: made up, at a fixed time. */
        private val CRASH = CrashInfo(
            kind = CrashKind.JAVA,
            time = 1_767_268_800_000L, // 2026-01-01 12:00 UTC
            version = "1.0.0 (build 10000)",
            device = "Example phone, Android 15 (API 35)",
            process = "app",
            title = "IllegalStateException",
            trace = "java.lang.IllegalStateException\n\tat com.example.Example.run(Example.kt:1)",
            dump = "memory: 120 MB",
        )

        private const val SPOTLIGHT_SETTLE_S = 6L

        /** Never suggest words (#45) as a user might add them: filler words in each language. */
        private val NEVER_SUGGEST_WORDS = listOf("literally", "типа", "כאילו")

        /** A newer release as a check finds it (#335): above the test build's 0.1.0-dev. */
        private val UPDATE = UpdateOffer(
            version = Version(0, 2, 0),
            tag = "v0.2.0",
            notes = "## What's Changed\n* Release builds find, check and install new versions\n* Beta versions on About",
            apk = ReleaseAsset(1, "Typegrain-0.2.0.apk", 52_000_000),
            checksum = ReleaseAsset(2, "Typegrain-0.2.0.apk.sha256sum", 85),
        )

        /**
         * A small model as the user would download it from the catalogue, chosen: titled by its
         * repository, with the name its file gives as a detail (#341). Its file has the model's full
         * size but is sparse: no disk space is taken for the image.
         */
        private fun addOwnModel(app: Context) {
            val registry = ModelRegistry(app)
            val sha = "5e".repeat(32)
            val entry = ModelEntry(
                id = ModelEntry.userId(sha), name = "Smollm2 360M 8k Lc100K Mix1 Ep2", fileName = "${ModelEntry.userId(sha)}.gguf",
                sizeBytes = 386_404_992L, quantisation = "Q8_0", contextLength = 8192, architecture = "llama",
                source = "https://huggingface.co/HuggingFaceTB/SmolLM2-360M-Instruct-GGUF/resolve/" +
                    "${"3a".repeat(20)}/smollm2-360m-instruct-q8_0.gguf",
                sha256 = sha, format = ChatFormat.CHATML,
            )
            registry.userDir.mkdirs()
            val path = registry.file(entry).toPath()
            Files.deleteIfExists(path)
            Files.newByteChannel(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SPARSE).use { ch ->
                ch.position(entry.sizeBytes - 1)
                ch.write(ByteBuffer.wrap(byteArrayOf(0)))
            }
            registry.add(entry)
            registry.choose(entry.id)
        }

        /**
         * The model process (LlmService), as a phone with an NPU reports it, with the model in use loaded
         * on it: Robolectric otherwise connects the page to a service with no binder.
         */
        private fun fakeModelService(app: Application) {
            val service = Messenger(Handler(Looper.getMainLooper()) { msg ->
                if (msg.what == LlmProtocol.STATUS) {
                    msg.replyTo.send(Message.obtain(null, LlmProtocol.STATUS_REPLY, msg.arg1, 0).apply {
                        data = Bundle().apply {
                            putBoolean(LlmProtocol.KEY_AVAILABLE, true)
                            putString(LlmProtocol.KEY_DEVICES, "HTP0\tHexagon NPU\nGPUOpenCL\tAdreno GPU\nCPU\tCPU")
                            putString(LlmProtocol.KEY_DEVICE, "HTP0")
                        }
                    })
                }
                true
            })
            shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), service.binder)
        }

        /** The first-run step: phone and small tablet both ways (#275), the large tablet turned. */
        private val HELP_US_DEVICES = listOf(Device.PHONE, Device.PHONE_LAND, Device.TABLET7, Device.TABLET7_LAND, Device.TABLET10_LAND)
        private val HELP_US_LOOKS = listOf(Look.LIGHT, Look.DARK, Look.RTL)

        /** The small tablet with a large font, both ways: longer text, as in a longer language, still reads in full (#275). */
        private val HELP_US_LARGE_FONT = listOf(Device.TABLET7, Device.TABLET7_LAND)

        /** A picture's caption on the first-run step takes at most this many lines on a phone (#276). */
        private const val HELP_US_CAPTION_LINES = 2

        /** The feedback form: the phone, light, dark and Hebrew. */
        private val FEEDBACK_LOOKS = listOf(Look.LIGHT, Look.DARK, Look.RTL)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<SettingsCase> {
            // Home in full: every device and every look.
            val home = Device.ALL.flatMap { d -> Look.ALL.map { SettingsCase(SettingsScreen.HOME, d, it) } }
            val helpUs = HELP_US_DEVICES.flatMap { d -> HELP_US_LOOKS.map { SettingsCase(SettingsScreen.HELP_US, d, it) } } +
                HELP_US_LARGE_FONT.map { SettingsCase(SettingsScreen.HELP_US, it, Look.LARGE_FONT) }
            val spotlight = Look.LIGHT_DARK.map { SettingsCase(SettingsScreen.SPOTLIGHT, Device.PHONE, it) }
            val emoticons = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.EMOTICONS, Device.PHONE, it) } +
                listOf(Look.LIGHT, Look.RTL).map { SettingsCase(SettingsScreen.EMOTICONS_END, Device.PHONE, it) }
            val feedback = FEEDBACK_LOOKS.map { SettingsCase(SettingsScreen.FEEDBACK, Device.PHONE, it) }
            // A page with the live keyboard, English and Hebrew: its "[ ]" and "( )" hints are not mirrored.
            val themes = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.THEMES, Device.PHONE, it) } +
                // Each forced mode on a phone of the other brightness (#311); AMOLED also right to left.
                SettingsCase(SettingsScreen.THEMES_LIGHT, Device.PHONE, Look.DARK) +
                SettingsCase(SettingsScreen.THEMES_DARK, Device.PHONE, Look.LIGHT) +
                listOf(Look.LIGHT, Look.RTL).map { SettingsCase(SettingsScreen.THEMES_AMOLED, Device.PHONE, it) } +
                // The names in Russian and Hebrew (#775), also at the largest font: each fits its card.
                listOf(Look.LIGHT, Look.LARGEST_FONT).map { SettingsCase(SettingsScreen.THEMES_RU, Device.PHONE, it) } +
                listOf(Look.RTL, Look.RTL_LARGEST_FONT).map { SettingsCase(SettingsScreen.THEMES_NAMES, Device.PHONE, it) }
            // Debug and the token guide's top get the usual set below, and Hebrew; the guide's pictures
            // further down: the phone, light, dark and Hebrew (#307).
            val debugRtl = listOf(SettingsScreen.DEBUG, SettingsScreen.TOKEN_GUIDE).map { SettingsCase(it, Device.PHONE, Look.RTL) }
            val guideSteps = listOf(SettingsScreen.TOKEN_GUIDE_FORM, SettingsScreen.TOKEN_GUIDE_GENERATE, SettingsScreen.TOKEN_GUIDE_END)
                .flatMap { s -> listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(s, Device.PHONE, it) } }
            // Models, its Filters row, a model's page and Downloads (#327), and On-device AI with the
            // model in use (#341): the phone, light, dark and Hebrew.
            val catalogScreens = listOf(
                SettingsScreen.MODELS, SettingsScreen.MODELS_LIST, SettingsScreen.MODELS_FILTERS, SettingsScreen.MODEL, SettingsScreen.DOWNLOADS,
                SettingsScreen.MODELS_YOURS, SettingsScreen.AI,
            )
            val models = catalogScreens.flatMap { s -> listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(s, Device.PHONE, it) } }
            // The font gallery: the phone, light, dark and Hebrew (#324).
            val fonts = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.KEYS_FONTS, Device.PHONE, it) }
            // Typing's comma and period switches (#119): the phone, light and Hebrew.
            val spaceKeys = listOf(Look.LIGHT, Look.RTL).map { SettingsCase(SettingsScreen.TYPING_SPACE_KEYS, Device.PHONE, it) }
            // Typing's Long-press time slider (#39): the phone, light, dark and Hebrew, whose caption and note are translated.
            val longPress = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.TYPING_LONG_PRESS, Device.PHONE, it) }
            // Typing's Automatic space switches (#40): the phone, light, dark and Hebrew, whose labels and note are translated.
            val autoSpace = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.TYPING_AUTO_SPACE, Device.PHONE, it) }
            // Typing's Currency key (#41): Automatic on the phone, light, dark and Hebrew; one sign kept, light and Hebrew.
            val currency = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.TYPING_CURRENCY, Device.PHONE, it) } +
                listOf(Look.LIGHT, Look.RTL).map { SettingsCase(SettingsScreen.TYPING_CURRENCY_ONE, Device.PHONE, it) }
            // Keys & look's low vision and number row switches (#387): the phone, light, dark and Hebrew.
            val size = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.KEYS_SIZE, Device.PHONE, it) }
            // Keys & look's lens mode settings (#401): the phone, light, Hebrew, and Russian.
            val lens = listOf(Look.LIGHT, Look.RTL).map { SettingsCase(SettingsScreen.KEYS_LENS, Device.PHONE, it) } +
                SettingsCase(SettingsScreen.KEYS_LENS_RU, Device.PHONE, Look.LIGHT)
            // Typing's Keyboard mode (#1123): the phone, light, dark and Hebrew, and Russian.
            val mode = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.TYPING_MODE, Device.PHONE, it) } +
                SettingsCase(SettingsScreen.TYPING_MODE_RU, Device.PHONE, Look.LIGHT)
            // Settings in Russian (#604): the phone, light.
            val russian = listOf(SettingsScreen.HOME_RU, SettingsScreen.KEYS_REALISM_RU, SettingsScreen.TYPING_RU, SettingsScreen.KEYS_RU, SettingsScreen.KEYS_FONTS_RU, SettingsScreen.TYPING_LANG_RU)
                .map { SettingsCase(it, Device.PHONE, Look.LIGHT) }
            // Keys & look with a round shape (#434, #435): the phone, light, dark and Hebrew, whose rim names are translated.
            val round = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.KEYS_ROUND, Device.PHONE, it) }
            val learnedNames = listOf(Look.LIGHT, Look.DARK, Look.RTL, Look.RTL_DARK).map { SettingsCase(SettingsScreen.LEARNED_NAMES, Device.PHONE, it) } +
                (Look.LIGHT_DARK + Look.LARGEST_FONT).map { SettingsCase(SettingsScreen.LEARNED_NAMES_RU, Device.PHONE, it) }
            // Keys & look's Key letters (#487): the phone, light, dark and Hebrew, whose style names are translated.
            val letters = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.KEYS_LETTERS, Device.PHONE, it) }
            // Keys & look's Skins (#494) and its Accents under a skin (#623): the phone, light, dark and Hebrew.
            val skins = listOf(SettingsScreen.KEYS_SKINS, SettingsScreen.KEYS_SKINS_NEWYEAR, SettingsScreen.KEYS_SKIN_ACCENTS)
                .flatMap { s -> listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(s, Device.PHONE, it) } }
            // Sound & vibration's Sound, Follow the skin or any pack (#529): the phone, light, dark and Hebrew.
            val sound = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.SOUND, Device.PHONE, it) }
            // My sounds (#542), its packs and sounds just cut: the phone, light, dark and Hebrew.
            val mySounds = listOf(SettingsScreen.MY_SOUNDS, SettingsScreen.MY_SOUNDS_DRAFT, SettingsScreen.SOUND_PART, SettingsScreen.SOUND_PART_CUT, SettingsScreen.SOUND_CUT, SettingsScreen.SOUND_CUT_HAND, SettingsScreen.SOUND_CUT_LEFT)
                .flatMap { s -> listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(s, Device.PHONE, it) } }
            // A new version on About (#335): the phone, light, dark and Hebrew.
            val update = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.ABOUT_UPDATE, Device.PHONE, it) }
            // About of a build Obtainium installed (#457): the phone, light, dark and Hebrew, whose line is translated.
            val obtainium = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.ABOUT_OBTAINIUM, Device.PHONE, it) }
            // Typing (#120): the phone, light, dark and Hebrew, whose note is translated.
            val clipboard = listOf(Look.LIGHT, Look.DARK, Look.RTL).map {
                SettingsCase(SettingsScreen.TYPING_CLIPBOARD, Device.PHONE, it)
            } + SettingsCase(SettingsScreen.TYPING_CLIPBOARD_RU, Device.PHONE, Look.LIGHT)
            val typing = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.TYPING, Device.PHONE, it) }
            // The send's result under Send logs now (#368): the phone, light, dark and Hebrew, whose count is translated.
            val logsSent = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.DEBUG_LOGS_SENT, Device.PHONE, it) }
            // Home in Debug mode, Done and Send logs under the try field (#85): the phone, light, dark and Hebrew.
            val homeDebug = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.HOME_DEBUG, Device.PHONE, it) }
            // Dictionary & learning and Never suggest (#45): the phone, light, dark and Hebrew.
            // The bridge's move card (#456): the phone, light, dark and Hebrew.
            val move = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.MOVE_CARD, Device.PHONE, it) }
            val neverSuggest = listOf(SettingsScreen.DICTIONARY, SettingsScreen.NEVER_SUGGEST)
                .flatMap { s -> listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(s, Device.PHONE, it) } }
            // My typing (#1179): the phone and a tablet sideways, light and dark, in English, Hebrew and Russian.
            val myTyping = listOf(Device.PHONE, Device.TABLET10_LAND).flatMap { d ->
                listOf(SettingsScreen.MY_TYPING, SettingsScreen.MY_TYPING_KEYS).flatMap { s ->
                    listOf(Look.LIGHT, Look.DARK, Look.RTL, Look.RTL_DARK).map { SettingsCase(s, d, it) }
                } + listOf(SettingsScreen.MY_TYPING_RU, SettingsScreen.MY_TYPING_KEYS_RU).flatMap { s -> Look.LIGHT_DARK.map { SettingsCase(s, d, it) } }
            } + listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.MY_TYPING_EMPTY, Device.PHONE, it) } +
                SettingsCase(SettingsScreen.MY_TYPING_RU, Device.PHONE, Look.LARGEST_FONT)
            val own = setOf(
                SettingsScreen.MY_TYPING, SettingsScreen.MY_TYPING_RU, SettingsScreen.MY_TYPING_KEYS, SettingsScreen.MY_TYPING_KEYS_RU, SettingsScreen.MY_TYPING_EMPTY,
                SettingsScreen.DICTIONARY, SettingsScreen.NEVER_SUGGEST,
                SettingsScreen.DEBUG_LOGS_SENT, SettingsScreen.HOME_DEBUG,
                SettingsScreen.MODELS, SettingsScreen.MODELS_LIST, SettingsScreen.MODELS_FILTERS, SettingsScreen.MODEL, SettingsScreen.DOWNLOADS,
                SettingsScreen.MODELS_YOURS, SettingsScreen.AI, SettingsScreen.ABOUT_UPDATE, SettingsScreen.ABOUT_OBTAINIUM,
                SettingsScreen.HOME, SettingsScreen.HELP_US, SettingsScreen.SPOTLIGHT,
                SettingsScreen.EMOTICONS, SettingsScreen.EMOTICONS_END, SettingsScreen.FEEDBACK,
                SettingsScreen.THEMES, SettingsScreen.THEMES_RU, SettingsScreen.THEMES_NAMES, SettingsScreen.THEMES_LIGHT, SettingsScreen.THEMES_DARK, SettingsScreen.THEMES_AMOLED,
                SettingsScreen.TOKEN_GUIDE_FORM, SettingsScreen.TOKEN_GUIDE_GENERATE, SettingsScreen.TOKEN_GUIDE_END,
                SettingsScreen.KEYS_FONTS, SettingsScreen.TYPING, SettingsScreen.TYPING_SPACE_KEYS, SettingsScreen.TYPING_LONG_PRESS, SettingsScreen.TYPING_AUTO_SPACE, SettingsScreen.BACKUP,
                SettingsScreen.KEYS_SIZE, SettingsScreen.KEYS_ROUND, SettingsScreen.KEYS_LETTERS, SettingsScreen.KEYS_SKINS, SettingsScreen.KEYS_SKINS_NEWYEAR, SettingsScreen.KEYS_SKIN_ACCENTS, SettingsScreen.MOVE_CARD,
                SettingsScreen.TYPING_CLIPBOARD, SettingsScreen.TYPING_CLIPBOARD_RU, SettingsScreen.TYPING_MODE, SettingsScreen.TYPING_MODE_RU,
                SettingsScreen.TYPING_CURRENCY, SettingsScreen.TYPING_CURRENCY_ONE, SettingsScreen.SOUND,
                SettingsScreen.MY_SOUNDS, SettingsScreen.MY_SOUNDS_DRAFT, SettingsScreen.MY_SOUNDS_RU,
                SettingsScreen.SOUND_PART, SettingsScreen.SOUND_PART_RU, SettingsScreen.SOUND_PART_CUT, SettingsScreen.SOUND_PART_CUT_RU,
                SettingsScreen.SOUND_CUT, SettingsScreen.SOUND_CUT_RU, SettingsScreen.SOUND_CUT_DRAG_RU, SettingsScreen.SOUND_CUT_HAND, SettingsScreen.SOUND_CUT_HAND_RU,
                SettingsScreen.SOUND_CUT_LEFT, SettingsScreen.SOUND_CUT_LEFT_RU,
                SettingsScreen.TOOLBAR_BUTTONS, SettingsScreen.TOOLBAR_BUTTONS_END,
                SettingsScreen.KEYS_LENS, SettingsScreen.KEYS_LENS_RU, SettingsScreen.HOME_RU, SettingsScreen.KEYS_REALISM_RU, SettingsScreen.TYPING_RU,
                SettingsScreen.KEYS_RU, SettingsScreen.KEYS_FONTS_RU, SettingsScreen.TYPING_LANG_RU, SettingsScreen.HOME_CARDS,
                SettingsScreen.LEARNED_NAMES, SettingsScreen.LEARNED_NAMES_RU,
            ) + SettingsScreen.entries.filter { it.languages != null }
            // Languages and one language (#476): the phone, light, dark, Hebrew and the largest font, both ways, and a tablet.
            val looks = listOf(Look.LIGHT, Look.DARK, Look.RTL, Look.LARGEST_FONT, Look.RTL_LARGEST_FONT)
            val languages = listOf(SettingsScreen.LANGUAGES, SettingsScreen.LANGUAGE).flatMap { s ->
                looks.map { SettingsCase(s, Device.PHONE, it) } + SettingsCase(s, Device.TABLET10, Look.LIGHT)
            } + listOf(SettingsScreen.LANGUAGES_RU, SettingsScreen.LANGUAGE_RU).flatMap { s ->
                listOf(Look.LIGHT, Look.LARGEST_FONT).map { SettingsCase(s, Device.PHONE, it) }
            } + listOf(SettingsScreen.LANGUAGES_ONE, SettingsScreen.LANGUAGES_SHARED, SettingsScreen.LANGUAGE_PACKS_ASK).flatMap { s ->
                listOf(Look.LIGHT, Look.RTL).map { SettingsCase(s, Device.PHONE, it) }
            } + SettingsCase(SettingsScreen.LANGUAGES_SHARED_RU, Device.PHONE, Look.LIGHT) + looks.map { SettingsCase(SettingsScreen.LANGUAGE_PACKS, Device.PHONE, it) }
            // Toolbar buttons (#24), its top and its end: the phone, light, dark and Hebrew.
            val toolbarButtons = listOf(SettingsScreen.TOOLBAR_BUTTONS, SettingsScreen.TOOLBAR_BUTTONS_END)
                .flatMap { s -> listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(s, Device.PHONE, it) } }
            // The home's tip and announcement cards (#181): the phone, light, dark and Hebrew, whose texts are translated.
            val homeCards = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.HOME_CARDS, Device.PHONE, it) }
            // Backup and restore (#58): the phone, light, dark and Hebrew.
            val backup = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { SettingsCase(SettingsScreen.BACKUP, Device.PHONE, it) }
            val rest = SettingsScreen.entries.filter { it !in own }
                .flatMap { s -> Device.FEW.flatMap { d -> Look.LIGHT_DARK.map { SettingsCase(s, d, it) } } }
            // Help & feedback in Hebrew: a page of English and Hebrew rows under the back arrow (#269, #274).
            val helpRtl = listOf(SettingsCase(SettingsScreen.HELP, Device.PHONE, Look.RTL))
            return home + myTyping + rest + helpRtl + helpUs + spotlight + emoticons + feedback + themes + debugRtl + guideSteps + models + fonts + update + obtainium + typing + mode + clipboard + spaceKeys + longPress + autoSpace + backup + size + round + letters + skins + logsSent + homeDebug + neverSuggest + currency + move + sound + toolbarButtons + lens + russian + learnedNames + homeCards + mySounds + languages +
                listOf(SettingsScreen.MY_SOUNDS_RU, SettingsScreen.SOUND_PART_RU, SettingsScreen.SOUND_PART_CUT_RU, SettingsScreen.SOUND_CUT_RU, SettingsScreen.SOUND_CUT_DRAG_RU, SettingsScreen.SOUND_CUT_HAND_RU, SettingsScreen.SOUND_CUT_LEFT_RU).map { SettingsCase(it, Device.PHONE, Look.LIGHT) }
        }
    }
}

/** The Learned words page with names (#811): made-up words and names, put in through the owner as the keyboard would. */
object LearnedNamesShot {
    private const val NOW = 1_767_268_800_000L // 2026-01-01 12:00 UTC

    fun prepare(app: Context, russian: Boolean) {
        PersonalData.resetForTest()
        val lang = if (russian) "ru" else "en"
        val words = if (russian) listOf("квокка", "зорбли") else listOf("quokka", "zorbly")
        // Noted one after the other, the latest first on the page: the one an undo stopped is the last.
        val names = if (russian) listOf("марлов" to "Марлов", "вексор" to "Вексор", "зорбекс" to "Зорбекс")
        else listOf("marlowe" to "Marlowe", "vexlor" to "Vexlor", "zorbex" to "Zorbex")
        val saved = CountDownLatch(2)
        PersonalData.of(app).editWords(lang, { w -> words.forEach { w.add(it, WordSource.HAND, NOW) }; true }) { saved.countDown() }
        PersonalData.of(app).editCapitals(lang, { c ->
            names.forEachIndexed { i, (word, form) ->
                repeat(3) { c.noteCapital(word, form) }
                if (i == 0) c.noteUndone(word)
                Thread.sleep(5)
            }
            true
        }) { saved.countDown() }
        check(saved.await(30, TimeUnit.SECONDS)) { "the owner did not save the words and names" }
        PersonalData.of(app).await()
        // The dictionary's say on names, which the page reads to say the keyboard offers them. A screenshot run
        // builds no compiled word lists (build.gradle.kts, lexiconsWanted), so it reads the text of the bundled
        // one, as the app does without the file; nothing is weaker: the names must still be listed as offered.
        val source = BuiltInLanguages.source(app.assets, lang)
        // The missing compiled file is told without an error and is no failure here; any other reason is.
        val lexicon = Languages.lexicon(source, Languages.misspellings(source)) { reason, e -> if (e != null) throw AssertionError(reason, e) }!!
        val rules = NameRules(lexicon, Languages.properNouns(source))
        NameWork.open = { _, asked -> rules.takeIf { asked == lang } }
    }
}
/** My typing (#1179) after some weeks of typing: made-up counts, the same each time. */
object MyTypingShot {
    fun prepare(app: Context, case: SettingsCase) {
        val lang = if (case.screen.russian) "ru" else if (case.look.rtl) "he" else "en"
        val rows = when (lang) {
            "ru" -> listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю")
            "he" -> listOf("קראטוןםפ", "שדגכעיחלךף", "זסבהנמצתץ")
            else -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        }
        // Each: the key meant, the neighbour hit, how often.
        val misses = when (lang) {
            "ru" -> listOf("ап" to 21, "ит" to 14, "ор" to 12, "ек" to 9, "нг" to 6)
            "he" -> listOf("יח" to 21, "וט" to 14, "הנ" to 12, "לח" to 9, "בה" to 6)
            else -> listOf("er" to 21, "io" to 14, "as" to 12, "nb" to 9, "ty" to 6)
        }
        val place = TouchPlace(lang, lang, rows, lang != "he", case.device.tablet, case.device.landscape)
        val letters = rows.joinToString("")
        TypingCounts.dayForTests = 20_454 // 2026-01-01
        val counts = TypingCounts.of(app)
        var at = 1_000L
        // The last letters of the bottom row are typed too seldom to say anything of them.
        repeat(5_200) { i ->
            at += 230
            counts.press(place, letters[i % (letters.length - 2)], Touch(0.05f, 0.1f), at)
        }
        for ((pair, n) in misses) repeat(n) { counts.word(counts.mark(place), "${pair[1]}${pair[1]}", "${pair[0]}${pair[1]}", putRight = true) }
        repeat(940) { counts.word(counts.mark(place), "a", "a", putRight = false) }
        // Once more, sideways: the page offers the choice.
        val turned = place.copy(sideways = !place.sideways)
        repeat(300) { i -> at += 260; counts.press(turned, letters[i % letters.length], Touch(0f, 0f), at) }
        counts.await()
    }
}
