package com.github.dm17ryk.smartaikeyboard.settings

import android.view.View
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle

/**
 * The settings categories, in the order the home list shows them. [preview] says whether the live
 * keyboard stays pinned to the page (pages that change how the keyboard looks or feels);
 * [previewOnTop] pins it above the page instead of under it (#161), where small details show best.
 * A page with a [parent] is opened from that page, not from the home list, and Back returns to it.
 */
enum class SettingsPage(
    val glyph: String,
    val title: String,
    val description: String,
    val preview: Boolean,
    val previewOnTop: Boolean = false,
    val parent: SettingsPage? = null,
    /** The title from the app's strings, translated (0: [title], in English, as most pages so far). */
    @StringRes val titleRes: Int = 0,
    /** The home list's description from the app's strings, translated (0: [description], in English). */
    @StringRes val descriptionRes: Int = 0,
) {
    THEMES("🎨", "Themes", "Light, dark or AMOLED mode, and color themes in collections", true),
    BACKGROUND("🖼️", "Background", "Wood, metal, moods or your own photo behind the keys", true),
    KEYS("⌨️", "Keys & look", "Key shape, mechanical keycaps, case, size and letters", true, previewOnTop = true),
    /** The user's own stickers, cut out of their pictures (#541). */
    STICKERS(
        "✂️", "My stickers", "Cut anything out of your own pictures: an emblem, a pet, a face", false,
        titleRes = R.string.sticker_page_title, descriptionRes = R.string.sticker_page_desc,
    ),
    LIGHTS("💡", "Lights", "Backlight, lighting effects, reflections and the pressed key", true, previewOnTop = true),
    VIBRATION("🔊", "Sound & vibration", "Key sounds, and how strongly the keys vibrate", true),
    TYPING("✍️", "Typing", "Capitals, double-space period, cursor control, key preview", true),
    AUTOCORRECT("✅", "Autocorrect & suggestions", "How boldly typos are fixed, personal suggestions", false),
    DICTIONARY("📖", "Dictionary & learning", "Your saved words, learning from your typing", false),
    /** Settings and words to a file the user keeps, and back (#58). */
    BACKUP(
        "💾", "Backup and restore", "Save your settings and words to a file, or bring them back", false,
        titleRes = R.string.backup_title, descriptionRes = R.string.backup_desc,
    ),
    AI("🧠", "On-device AI", "Language model on the phone: download it, try styles and translation", false),
    HELP("💬", "Help & feedback", "Report a bug, ask for a feature, share an idea, read the help", false),
    DEBUG("🐞", "Debug", "Debug mode, logs and development updates", false),
    OPEN_SOURCE("🤝", "Open source", "The data, libraries and fonts in the app, with their licenses", false),
    ABOUT("ℹ️", "About", "Version, licenses, privacy policy", false),
    WHATS_NEW("🆕", "What's new", "Every change, by day, newest first", false, parent = ABOUT),
    TEST_GUIDE("🧪", "Test guide", "What to try in this build, untried first", false, parent = ABOUT),
    /**
     * Which tools are on the toolbar, and their order (#24): the same pins as the tools panel's touch
     * and hold. Opened from Typing's Toolbar section.
     */
    TOOLBAR_BUTTONS(
        "🧰", "Toolbar buttons", "Which tools are on the bar above the keys, and their order", false, parent = TYPING,
        titleRes = R.string.toolbar_buttons_title, descriptionRes = R.string.toolbar_buttons_desc,
    ),
    LEARNED_WORDS("📝", "Learned words", "See, edit and delete the words the keyboard learned", false, parent = DICTIONARY),
    /** The words the keyboard never offers, puts in or learns, in any language (#45); opened from Dictionary & learning. */
    NEVER_SUGGEST(
        "🚫", "Never suggest", "Words the keyboard never offers or puts in for you", false, parent = DICTIONARY,
        titleRes = R.string.never_suggest_title, descriptionRes = R.string.never_suggest_desc,
    ),
    /** The models the keyboard can run (#327): the default, the user's own, which one is used; opened from On-device AI. */
    MODELS("🧩", "Models", "The default model, your own, and which one the panel uses", false, parent = AI),
    /** One catalogue model's page (#327): its files, license and link; opened from Models. */
    MODEL("📦", "Model", "A model's files, license and page on Hugging Face", false, parent = MODELS),
    /** Downloads running and the models on this phone (#327); opened from Models' top bar. */
    DOWNLOADS("⬇️", "Downloads", "Models downloading, and the ones on this phone", false, parent = MODELS),
    /** How a friend makes a GitHub token for Debug mode (#307), opened from the Debug page. */
    TOKEN_GUIDE("🔑", "Get a GitHub token", "Step by step, with pictures of GitHub's pages", false, parent = DEBUG),
    /** The first-run step (#260): opened once by itself after setup, and from Help & feedback. */
    HELP_US(
        "🌱", "Help make Typegrain better", "Crash reports and feedback", false, parent = HELP,
        titleRes = R.string.help_us_title,
    ),
    /**
     * The typing logs' first-run step (#455): opened only by itself, right after the help step
     * ([LogsOffer]); never from a link ([linkable]) or a list. Back goes home ([backFrom]).
     */
    LOGS_STEP(
        "📊", "Typing logs", "Anonymous typing stats and corrected words, offered once", false, parent = HELP_US,
        titleRes = R.string.logs_section,
    ),
    /** The emoticons and their emoji, both ways (#288), opened from Help & feedback. */
    EMOTICONS(
        "🙂", "Emoticons ↔ emoji", "Type :) to get 🙂, or put in 🙂 to get :)", false, parent = HELP,
        titleRes = R.string.emoticons_title,
    ),
    /**
     * The feedback form (#278): opened for its kind from the feedback rows of Help & feedback and of
     * the first-run step; Back returns to the page it was opened from.
     */
    FEEDBACK(
        "✉️", "Send feedback", "A bug, a feature, an idea or a question, sent privately", false, parent = HELP,
        titleRes = R.string.feedback_form_title,
    ),
    /**
     * The user's own key sounds (#542), opened from Sound & vibration: make them from a recording or a
     * sound file, and rename, edit or delete them. The live keyboard below plays them.
     */
    MY_SOUNDS(
        "🎙️", "My sounds", "Record or pick your own key sounds", true, parent = VIBRATION,
        titleRes = R.string.my_sounds_title, descriptionRes = R.string.my_sounds_desc,
    );

    /**
     * Whether this build has the page: Debug and its token guide are only in builds with Debug mode,
     * never in the Play build (#180), where they cannot be opened by name or from the home list.
     */
    val available: Boolean get() = Distribution.DEBUG_MODE || (this != DEBUG && parent != DEBUG)

    /**
     * Whether a link (the intent's page name) may open this page. The typing logs' step (#455) opens
     * only by itself, during first run; restoring the screen it was on still brings it back.
     */
    val linkable: Boolean get() = this != LOGS_STEP

    companion object {
        fun byName(name: String?): SettingsPage? = entries.firstOrNull { it.name == name && it.available }

        /** The categories of the home list. */
        val home: List<SettingsPage> get() = entries.filter { it.parent == null && it.available }
    }
}

/**
 * Where Back goes from [page]: from the first-run step opened by itself ([stepFromHome]), the home
 * list; from the feedback form opened on the first-run step ([feedbackFrom]), back to the step
 * (#278); from the typing logs' step (#455), the home list; else the page's parent (the home list for
 * a page without one).
 */
internal fun backFrom(page: SettingsPage?, stepFromHome: Boolean, feedbackFrom: SettingsPage?): SettingsPage? = when {
    page == SettingsPage.HELP_US && stepFromHome -> null
    page == SettingsPage.LOGS_STEP -> null
    page == SettingsPage.FEEDBACK && feedbackFrom == SettingsPage.HELP_US -> SettingsPage.HELP_US
    else -> page?.parent
}

/** What a page needs from the settings screen. */
interface SettingsHost {
    val activity: AppCompatActivity
    val style: KeyboardStyle
    /** Saves [newStyle] and redraws the live keyboard. */
    fun update(newStyle: KeyboardStyle)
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
     * Opens the system file picker for a sound file (#542, ACTION_OPEN_DOCUMENT, any audio type, no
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
    /** Opens the page of [target] and points out its setting ([Highlight], #260). */
    fun openAt(target: Highlight) = openAt(target.page, activity.getString(target.label))
    /**
     * Opens [page] and points out the setting labelled [label] on it ([findSetting]): a tip's Show me
     * (#181). Without a [label], or when the page has no such setting, it just opens the page.
     */
    fun openAt(page: SettingsPage, label: String?)
    /** Reads the saved settings again and rebuilds the page and the live keyboard (after Restore defaults). */
    fun reload()
}

/**
 * A built page: its views, how it follows a style change (to re-mark the chosen card, ...), and what
 * it does each time Settings comes back to the screen (look for a new crash, ...). [actions] go in the
 * header, at its end side (Models' Refresh and Downloads, #327).
 */
class PageContent(
    val root: View,
    val onStart: () -> Unit = {},
    val actions: List<View> = emptyList(),
    // Last, so a page can pass it as a trailing lambda: PageContent(root) { style -> ... }.
    val onStyle: (KeyboardStyle) -> Unit = {},
)

/** Builds the body of [page]. */
fun buildPage(page: SettingsPage, host: SettingsHost): PageContent = when (page) {
    SettingsPage.THEMES -> themesPage(host)
    SettingsPage.BACKGROUND -> backgroundPage(host)
    SettingsPage.KEYS -> keysPage(host)
    SettingsPage.STICKERS -> stickersPage(host)
    SettingsPage.LIGHTS -> lightsPage(host)
    SettingsPage.VIBRATION -> vibrationPage(host)
    SettingsPage.TYPING -> typingPage(host)
    SettingsPage.AUTOCORRECT -> autocorrectPage(host)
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
    SettingsPage.MODELS -> modelsPage(host)
    SettingsPage.MODEL -> modelPage(host)
    SettingsPage.DOWNLOADS -> downloadsPage(host)
    SettingsPage.HELP_US -> helpUsPage(host)
    SettingsPage.LOGS_STEP -> logsStepPage(host)
    SettingsPage.EMOTICONS -> emoticonsPage(host)
    SettingsPage.FEEDBACK -> feedbackPage(host)
    SettingsPage.MY_SOUNDS -> mySoundsPage(host)
}
