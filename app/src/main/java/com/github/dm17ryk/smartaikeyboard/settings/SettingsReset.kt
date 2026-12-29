package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.about.ChangeLog
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.ime.AppLanguages
import com.github.dm17ryk.smartaikeyboard.ime.ArtChoices
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelController
import com.github.dm17ryk.smartaikeyboard.ime.TranslatePanelController
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.translate.MlKitStart
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs

/**
 * Restore defaults (#61): every keyboard setting goes back to its default, while the languages, the
 * user's words and other data, and the privacy choices stay.
 *
 * Every SharedPreferences file of the app is classified here, in [files]; SettingsResetTest scans the
 * sources and fails on a file that is not, so a new file has to be classified too. A setting goes back to
 * its default by having its key removed: every getter reads its default for a missing key. Files on disk
 * are never touched: the saved and learned words, the clipboard history, crash reports, the background
 * photo, downloaded fonts, models and translation packs all stay.
 *
 * The keys are removed one by one, not cleared, so the preference listeners hear each one: the running
 * keyboard follows the clipboard keep time and the key sounds at once, and reads the rest (the look, the
 * typing settings, one-handed mode, the pinned tools) the next time it shows (onStartInputView). The
 * panels read their choices each time they open.
 */
object SettingsReset {

    /**
     * The release updates' file (#335, UpdatePrefs.FILE): named here because the updater is not in
     * the Play build (#180), while this list is in every build.
     */
    const val RELEASE_UPDATES_FILE = "release_updates"

    /** Its Beta versions switch (UpdatePrefs.betas): the move to the new application id takes it along (#456). */
    const val RELEASE_UPDATES_BETAS = "betas"

    /**
     * The move to the new application id's file (#456, MovePrefs.FILE): named here for the same
     * reason, the move is not in the Play build.
     */
    const val APP_MOVE_FILE = "app_move"

    /** The folder under files/ of the move's backup (AppMove.MOVE_DIR), left out of Android's backup. */
    const val APP_MOVE_DIR = "move"

    /** What Restore defaults does to one SharedPreferences file. */
    sealed interface Policy {
        /** The keys, out of the [keys] stored now, that are removed so that they read their defaults. */
        fun toRemove(keys: Set<String>): Set<String>
    }

    /** Settings: every key goes back to its default, except [keep] and the keys starting with one of [keepPrefixes]. */
    data class Reset(val keep: Set<String> = emptySet(), val keepPrefixes: Set<String> = emptySet()) : Policy {
        override fun toRemove(keys: Set<String>): Set<String> =
            keys.filterTo(mutableSetOf()) { key -> key !in keep && keepPrefixes.none { key.startsWith(it) } }
    }

    /** Not settings: the file stays as it is, for the reason in [why]. */
    data class Keep(val why: String) : Policy {
        override fun toRemove(keys: Set<String>): Set<String> = emptySet()
    }

    /** Every SharedPreferences file the app uses, by name, with what Restore defaults does to it. */
    val files: Map<String, Policy> = mapOf(
        // The look and feel: theme, background, keys, lights, vibration, capitals, cursor control...
        // The photo's own color and version describe the kept photo, not a choice: they stay, so the
        // photo gets its matching keys again when it is put back behind them.
        StylePrefs.FILE to Reset(keep = setOf(KeyboardStyle.PHOTO_TINT, KeyboardStyle.PHOTO_REV)),
        SoundPrefs.FILE to Reset(),
        // The pinned tools go back to the defaults; the record that the #289 move of the old default bar
        // was done stays, so a bar the user pins afterwards is never taken for the old defaults.
        LlmKeyboardService.TOOL_PREFS to Reset(keep = setOf(LlmKeyboardService.KEY_PINS_VERSION)),
        TypingPrefs.FILE to Reset(
            keep = setOf(
                // The languages: which are on, on which layouts, and which one a field opens in.
                TypingPrefs.KEY_LANGUAGES,
                TypingPrefs.KEY_LANGUAGE_LAYOUTS,
                TypingPrefs.KEY_SHARED_PAGE,
                TypingPrefs.KEY_START_LANGUAGE,
                TypingPrefs.KEY_FIXED_LANGUAGE,
                // Privacy choices: a reset never makes the keyboard keep more about the user than they allowed.
                TypingPrefs.KEY_LEARN,
                TypingPrefs.KEY_CLIPBOARD,
                TypingPrefs.KEY_CLIPBOARD_KEEP,
                // Incognito (#36) and when it last ended: a reset must not end it, nor let clips copied in it join.
                TypingPrefs.KEY_INCOGNITO,
                TypingPrefs.KEY_INCOGNITO_ENDED_AT,
                // When the saved words last changed: the keyboard reloads them when it moves.
                TypingPrefs.KEY_DICTIONARY_CHANGED_AT,
            ),
        ),
        // The style panel's target language stays; its style goes back to the default.
        StylePanelController.PREFS to Reset(keep = setOf(StylePanelController.KEY_TARGET)),
        StylePanelController.OWN_PREFS to Keep("the recent own instructions of Fix & style (#328), each deleted with its ✕"),
        // The translate languages and whether ML Kit ever ran (it lists the downloaded packs) stay;
        // the engine and "Wi-Fi only" go back to their defaults.
        TranslatePanelController.PREFS to Reset(
            keep = setOf(TranslatePanelController.KEY_PAIR, TranslatePanelController.KEY_RECENT, MlKitStart.KEY_EVER),
        ),
        // Picture to art: the width and code block remembered for each app stay, like each app's language;
        // the look (mode, invert, contrast, the taller keyboard of #236) goes back to its defaults.
        ArtChoices.FILE to Reset(keepPrefixes = setOf(ArtChoices.WIDTH_PREFIX, ArtChoices.CODE_PREFIX)),
        AppLanguages.FILE to Keep("the language last used in each app"),
        EmojiPrefs.FILE to Keep("recent emoji and the skin tone chosen for each"),
        NeverSuggest.FILE to Keep("the user's Never suggest words (#45): their own list, not a setting"),
        LongPressPicks.FILE to Keep("how often each long-press option was picked (#120): learned, cleared by Forget everything learned"),
        // Voice typing (#53): "Only on this phone" goes back on; what the user read and agreed to stays.
        VoicePrefs.FILE to Reset(keep = setOf(VoicePrefs.KEY_DISCLOSURE)),
        ModelStore.PREFS to Keep("which models are downloaded and checked"),
        DebugPrefs.FILE to Keep("debug mode and its token, a tester's tools set on the Debug page"),
        ChangeLog.FILE to Keep("when each change note arrived and which were marked Done in the test guide"),
        FeatureUse.FILE to Keep("how often each feature was used, for the test guide"),
        InstallId.FILE to Keep("the random id that groups this phone's logs, made when Debug mode or Anonymous typing stats is first turned on"),
        CrashPrefs.FILE to Keep("whether crashes are offered (a privacy choice) and which were already handled"),
        RelayPrefs.FILE to Keep("the crash relay consent, whether crashes are sent automatically, and the typing logs switches (privacy choices)"),
        FirstRunPrefs.FILE to Keep("whether the first-run help step was already shown (#260)"),
        HomeCardPrefs.FILE to Keep("the settings home's tips and announcements closed (#181): a closed card never comes back"),
        FeedbackPrefs.FILE to Keep("the feedback form's random id, the relay's per-phone daily limit key (#278)"),
        RELEASE_UPDATES_FILE to Keep("the release updates' last check and version found, and Beta versions: which builds this phone takes (#335)"),
        APP_MOVE_FILE to Keep("where the move to the new application id stands (#456): not a setting"),
    )

    /** Puts every setting back to its default and keeps everything else (see [files]). */
    fun restore(context: Context) {
        files.forEach { (file, policy) ->
            val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            val keys = policy.toRemove(prefs.all.keys)
            if (keys.isEmpty()) return@forEach
            val editor = prefs.edit()
            keys.forEach { editor.remove(it) }
            editor.apply()
        }
    }
}
