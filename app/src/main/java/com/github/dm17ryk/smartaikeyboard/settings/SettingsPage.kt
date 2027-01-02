package com.github.dm17ryk.smartaikeyboard.settings

import android.view.View
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle

/**
 * The settings categories, in the order the home list shows them. [preview] says whether the live
 * keyboard stays pinned to the page (pages that change how the keyboard looks or feels);
 * [previewOnTop] pins it above the page instead of under it (#161), where small details show best.
 * A page with a [parent] is opened from that page, not from the home list, and Back returns to it.
 */
enum class SettingsPage(
    val glyph: String,
    /** The title from the app's strings, translated. */
    @StringRes val titleRes: Int,
    /** The home list's description from the app's strings, translated. */
    @StringRes val descriptionRes: Int,
    val preview: Boolean,
    val previewOnTop: Boolean = false,
    val parent: SettingsPage? = null,
) {
    THEMES("🎨", R.string.page_themes, R.string.page_themes_desc, true),
    BACKGROUND("🖼️", R.string.page_background, R.string.page_background_desc, true),
    KEYS("⌨️", R.string.page_keys, R.string.page_keys_desc, true, previewOnTop = true),
    LIGHTS("💡", R.string.page_lights, R.string.page_lights_desc, true, previewOnTop = true),
    VIBRATION("🔊", R.string.page_vibration, R.string.page_vibration_desc, true),
    /** Which languages are on the keyboard, in which order and on which layouts (#476). */
    LANGUAGES("🌐", R.string.page_languages, R.string.page_languages_desc, false),
    TYPING("✍️", R.string.page_typing, R.string.page_typing_desc, true),
    AUTOCORRECT("✅", R.string.page_autocorrect, R.string.page_autocorrect_desc, false),
    /** Voice typing (#53): the engine, the microphone, going online, and what this phone has for each language. */
    VOICE("🎤", R.string.page_voice, R.string.page_voice_desc, false),
    DICTIONARY("📖", R.string.page_dictionary, R.string.page_dictionary_desc, false),
    /** Settings and words to a file the user keeps, and back (#58). */
    BACKUP("💾", R.string.backup_title, R.string.backup_desc, false),
    AI("🧠", R.string.page_ai, R.string.page_ai_desc, false),
    HELP("💬", R.string.page_help, R.string.page_help_desc, false),
    DEBUG("🐞", R.string.page_debug, R.string.page_debug_desc, false),
    OPEN_SOURCE("🤝", R.string.page_open_source, R.string.page_open_source_desc, false),
    ABOUT("ℹ️", R.string.page_about, R.string.page_about_desc, false),
    WHATS_NEW("🆕", R.string.page_whats_new, R.string.page_whats_new_desc, false, parent = ABOUT),
    TEST_GUIDE("🧪", R.string.page_test_guide, R.string.page_test_guide_desc, false, parent = ABOUT),
    /**
     * Which tools are on the toolbar, and their order (#24): the same pins as the tools panel's touch
     * and hold. Opened from Typing's Toolbar section.
     */
    TOOLBAR_BUTTONS("🧰", R.string.toolbar_buttons_title, R.string.toolbar_buttons_desc, false, parent = TYPING),
    /** One language (#476), [LanguagesUi.open]: its switch and its layout; opened from Languages. */
    LANGUAGE("🌐", R.string.page_language, R.string.page_language_desc, false, parent = LANGUAGES),
    /** What voice typing does with the microphone (#948), before Android's own question; from Voice typing or the keyboard. */
    VOICE_CONSENT("🎤", R.string.voice_consent_title, R.string.voice_consent_desc, false, parent = VOICE),
    LEARNED_WORDS("📝", R.string.page_learned_words, R.string.page_learned_words_desc, false, parent = DICTIONARY),
    /** The words the keyboard never offers, puts in or learns, in any language (#45); opened from Dictionary & learning. */
    NEVER_SUGGEST("🚫", R.string.never_suggest_title, R.string.never_suggest_desc, false, parent = DICTIONARY),
    /** The person's own numbers (#1179), made and kept on the phone; opened from Dictionary & learning. */
    MY_TYPING("📊", R.string.my_typing_title, R.string.my_typing_desc, false, parent = DICTIONARY),
    /** The models the keyboard can run (#327): the default, the user's own, which one is used; opened from On-device AI. */
    MODELS("🧩", R.string.page_models, R.string.page_models_desc, false, parent = AI),
    /** One catalogue model's page (#327): its files, license and link; opened from Models. */
    MODEL("📦", R.string.page_model, R.string.page_model_desc, false, parent = MODELS),
    /** Downloads running and the models on this phone (#327); opened from Models' top bar. */
    DOWNLOADS("⬇️", R.string.page_downloads, R.string.page_downloads_desc, false, parent = MODELS),
    /** How a friend makes a GitHub token for Debug mode (#307), opened from the Debug page. */
    TOKEN_GUIDE("🔑", R.string.page_token_guide, R.string.page_token_guide_desc, false, parent = DEBUG),
    /** How to help the keyboard (#260), opened from Help & feedback; the first start asks for it in the wizard ([WIZARD]). */
    HELP_US("🌱", R.string.help_us_title, R.string.page_help_us_desc, false, parent = HELP),
    /**
     * The first start's wizard (#1180): its pages one after another ([WizardUi.page]). Opened by itself on a fresh
     * install ([FirstWizard]), and from About; never from a link ([linkable]). It shows the live keyboard on one page only.
     */
    WIZARD("🚀", R.string.wizard_title, R.string.wizard_desc, false, parent = ABOUT),
    /** The tutorial (#114): the main tricks and privacy, opened from About. */
    TUTORIAL("🎓", R.string.tutorial_title, R.string.tutorial_desc, false, parent = ABOUT),
    /** The emoticons and their emoji, both ways (#288), opened from Help & feedback. */
    EMOTICONS("🙂", R.string.emoticons_title, R.string.emoticons_row_desc, false, parent = HELP),
    /**
     * The feedback form (#278): opened for its kind from the feedback rows of Help & feedback and of
     * the first-run step; Back returns to the page it was opened from.
     */
    FEEDBACK("✉️", R.string.feedback_form_title, R.string.page_feedback_desc, false, parent = HELP),
    /**
     * The user's own key sounds (#542), opened from Sound & vibration: make them from a recording or a
     * sound file, and rename, edit or delete them. The live keyboard below plays them.
     */
    MY_SOUNDS("🎙️", R.string.my_sounds_title, R.string.my_sounds_desc, true, parent = VIBRATION),
    /**
     * Which part of a file or a recording the user's own key sounds are cut from (#702), opened from My sounds
     * with a sound at hand; never from a link ([linkable]). Without the live keyboard: the waveform has its room.
     */
    SOUND_PART("✂️", R.string.part_title, R.string.part_desc, false, parent = MY_SOUNDS),
    /**
     * The sounds cut from it (#702), to be corrected by hand and saved; as [SOUND_PART], never from a link and without
     * the live keyboard. Back goes to the part of a file, or to My sounds, where the sounds wait.
     */
    SOUND_CUT("🎚️", R.string.my_sounds_new, R.string.cut_desc, false, parent = MY_SOUNDS);

    /**
     * Whether this build has the page: Debug and its token guide are only in builds with Debug mode,
     * never in the Play build (#180), where they cannot be opened by name or from the home list.
     */
    val available: Boolean get() = Distribution.DEBUG_MODE || (this != DEBUG && parent != DEBUG)

    /**
     * Whether a link (the intent's page name) may open this page. The wizard (#1180) opens
     * only by itself or from About, a sound's part (#702) only with a sound, and a language's page (#476) only with a language; restoring the screen one was on still brings it back.
     */
    val linkable: Boolean get() = this != WIZARD && this != SOUND_PART && this != SOUND_CUT && this != LANGUAGE

    companion object {
        fun byName(name: String?): SettingsPage? = entries.firstOrNull { it.name == name && it.available }

        /** The categories of the home list. */
        val home: List<SettingsPage> get() = entries.filter { it.parent == null && it.available }
    }
}

/**
 * Where Back goes from [page]: from the wizard opened by itself ([stepFromHome]), the home
 * list; from the feedback form opened on the help page ([feedbackFrom]), back to that page
 * (#278), or opened from the home list itself ([feedbackFromHome], #116), back to that list; else the page's parent (the home list for
 * a page without one).
 */
internal fun backFrom(
    page: SettingsPage?,
    stepFromHome: Boolean,
    feedbackFrom: SettingsPage?,
    feedbackFromHome: Boolean = false,
): SettingsPage? = when {
    page == SettingsPage.FEEDBACK && feedbackFromHome -> null
    page == SettingsPage.WIZARD && stepFromHome -> null
    page == SettingsPage.FEEDBACK && feedbackFrom == SettingsPage.HELP_US -> SettingsPage.HELP_US
    else -> page?.parent
}

/** What a page needs from the settings screen. */
interface SettingsHost {
    val activity: AppCompatActivity
    val style: KeyboardStyle
    /** Saves [newStyle] and redraws the live keyboard. */
    fun update(newStyle: KeyboardStyle)
    /** Opens Android's list of keyboards, and comes back by itself once Typegrain is turned on there (#1180). */
    fun turnKeyboardOn() {}
    /** Opens the system photo picker; a picked photo becomes the background (see BackdropPhoto). */
    fun pickPhoto()
    /** Opens the system file picker; a picked GGUF file is added as a model (ModelImporter, #327). */
    fun pickModelFile()
    /**
     * Opens the system's save dialog for a backup file named [name] (#58, ACTION_CREATE_DOCUMENT, no
     * storage permission); the place picked goes to [BackupFlow.saveTo]. [encrypted]: a file with a
     * password, which is not a zip anyone can open.
     */
    fun saveBackupFile(name: String, encrypted: Boolean) {}
    /** Opens the system file picker for a backup to restore (#58); the file picked goes to [BackupFlow.restoreFrom]. */
    fun openBackupFile() {}
    /** Asks once for the notification permission (Android 13+), so a download shows its progress (#327). */
    fun askForNotifications() {}
    /**
     * Opens the system file picker for a sound or video file (#542, #701, ACTION_OPEN_DOCUMENT, no
     * storage permission); the file picked goes to [MySounds.importFile].
     */
    fun pickSoundFile() {}
    /**
     * Asks for the microphone (#542) when it is not allowed yet, right when the user taps Record, then
     * calls [onResult] with whether it is allowed.
     */
    fun askForMicrophone(onResult: (Boolean) -> Unit) = onResult(false)
    /** Opens [page] (a page of this one, see [SettingsPage.parent]). */
    fun open(page: SettingsPage)
    /** Leaves the wizard (#1180) for good, to where it was opened from. */
    fun closeWizard() {}
    /** Opens the page of [target] and points out its setting ([Highlight], #260). */
    fun openAt(target: Highlight) = openAt(target.page, activity.getString(target.label))
    /**
     * Opens [page] and points out the setting labelled [label] on it ([findSetting]): a tip's Show me
     * (#181). Without a [label], or when the page has no such setting, it just opens the page.
     */
    fun openAt(page: SettingsPage, label: String?)
    /** Opens a result of the settings search (#60) and marks its setting for a moment; Back returns to the results. */
    fun openFound(entry: SearchEntry) {}
    /** Something was typed in the settings search, or it was emptied: Back may have results to leave. */
    fun searchChanged() {}
    /** Reads the saved settings again and rebuilds the page and the live keyboard (after Restore defaults). */
    fun reload()
}

/**
 * A built page: its views, how it follows a style change (to re-mark the chosen card, ...), and what
 * it does each time Settings comes back to the screen (look for a new crash, ...). [actions] go in the
 * header, at its end side (Models' Refresh and Downloads, #327). [footer] stays at the bottom of the screen while
 * the page scrolls (the wizard's buttons, #1180). [preview] says whether the live keyboard shows, for a page that
 * has it only at times; null goes by [SettingsPage.preview]. [previewLetters] is the language whose letters it shows
 * (#1180); null is English.
 */
class PageContent(
    val root: View,
    val onStart: () -> Unit = {},
    val actions: List<View> = emptyList(),
    val footer: View? = null,
    val preview: Boolean? = null,
    val previewLetters: KeyboardLanguage? = null,
    /** The window has the focus again, also where the screen never left it (two apps side by side). */
    val onFocus: () -> Unit = {},
    // Last, so a page can pass it as a trailing lambda: PageContent(root) { style -> ... }.
    val onStyle: (KeyboardStyle) -> Unit = {},
)

/** Builds the body of [page]. */
fun buildPage(page: SettingsPage, host: SettingsHost): PageContent = when (page) {
    SettingsPage.THEMES -> themesPage(host)
    SettingsPage.BACKGROUND -> backgroundPage(host)
    SettingsPage.KEYS -> keysPage(host)
    SettingsPage.LIGHTS -> lightsPage(host)
    SettingsPage.VIBRATION -> vibrationPage(host)
    SettingsPage.LANGUAGES -> languagesPage(host)
    SettingsPage.LANGUAGE -> languagePage(host)
    SettingsPage.TYPING -> typingPage(host)
    SettingsPage.AUTOCORRECT -> autocorrectPage(host)
    SettingsPage.VOICE -> voicePage(host)
    SettingsPage.VOICE_CONSENT -> voiceConsentPage(host)
    SettingsPage.DICTIONARY -> dictionaryPage(host)
    SettingsPage.BACKUP -> backupPage(host)
    SettingsPage.AI -> aiPage(host)
    SettingsPage.HELP -> helpPage(host)
    // Debug mode's pages live with Debug mode (src/full); the Play build has neither (#180).
    SettingsPage.DEBUG, SettingsPage.TOKEN_GUIDE -> Distribution.debugModePage(page, host)
    SettingsPage.WHATS_NEW -> whatsNewPage(host)
    SettingsPage.TEST_GUIDE -> testGuidePage(host)
    SettingsPage.OPEN_SOURCE -> openSourcePage(host)
    SettingsPage.ABOUT -> aboutPage(host)
    SettingsPage.TOOLBAR_BUTTONS -> toolbarButtonsPage(host)
    SettingsPage.LEARNED_WORDS -> learnedWordsPage(host)
    SettingsPage.NEVER_SUGGEST -> neverSuggestPage(host)
    SettingsPage.MY_TYPING -> myTypingPage(host)
    SettingsPage.MODELS -> modelsPage(host)
    SettingsPage.MODEL -> modelPage(host)
    SettingsPage.DOWNLOADS -> downloadsPage(host)
    SettingsPage.HELP_US -> helpUsPage(host)
    SettingsPage.WIZARD -> wizardPage(host)
    SettingsPage.TUTORIAL -> tutorialPage(host)
    SettingsPage.EMOTICONS -> emoticonsPage(host)
    SettingsPage.FEEDBACK -> feedbackPage(host)
    SettingsPage.MY_SOUNDS -> mySoundsPage(host)
    SettingsPage.SOUND_PART -> soundPartPage(host)
    SettingsPage.SOUND_CUT -> soundCutPage(host)
}
