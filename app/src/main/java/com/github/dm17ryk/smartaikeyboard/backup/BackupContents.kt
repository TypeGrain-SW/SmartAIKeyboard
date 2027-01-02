package com.github.dm17ryk.smartaikeyboard.backup

import com.github.dm17ryk.smartaikeyboard.about.ChangeLog
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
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
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HomeCardPrefs
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.translate.MlKitStart
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import java.io.BufferedReader
import java.io.StringReader

/** What a backup does with one SharedPreferences file (#58). */
sealed interface BackupPolicy

/**
 * In the backup: the [keys], with their types. A restore writes them and removes those the backup
 * does not have (they read their defaults); [stays] are this phone's own, never in the file and never
 * changed by a restore, each with why. Keys in neither, unknown to this version, are left as they are.
 */
data class Include(val keys: Map<String, PrefType>, val stays: Map<String, String> = emptyMap()) : BackupPolicy

/** Never in the backup, and never changed by a restore, for the reason in [why]. */
data class Leave(val why: String) : BackupPolicy

/**
 * What goes in a backup and what never does (#58), and the restore, all or nothing.
 *
 * Every SharedPreferences file of the app is classified in [files], as SettingsReset classifies them
 * (BackupContentsTest checks both lists hold the same files, and SettingsResetTest checks those are all
 * the files the code opens). Of the rest, only the saved words and what was learned from typing go in,
 * read from their owner, the personal store (PersonalData, #736), in the text formats the word files
 * had ([WordTexts]). Never: the clipboard history (text and pictures), the background photo
 * (a personal picture, and large), crash reports, debug logs, the feedback outbox, downloaded models,
 * fonts and language packs (large, and downloaded again), caches. These follow the Android auto-backup
 * rules (backup_rules.xml), with one difference made on purpose: the words and what was learned, kept
 * out of the cloud backup, go into this file, which the user makes, keeps and opens themselves.
 */
object BackupContents {
    private val STRING = PrefType.STRING
    private val BOOLEAN = PrefType.BOOLEAN
    private val INT = PrefType.INT

    /** The photo is not in the backup: its color and version describe this phone's photo. */
    private val PHOTO_KEYS = mapOf(
        KeyboardStyle.PHOTO_TINT to "the average color of this phone's own photo, which is not in the backup",
        KeyboardStyle.PHOTO_REV to "which photo this phone has, which is not in the backup",
    )

    val files: Map<String, BackupPolicy> = mapOf(
        // The look and feel: every key the style stores (all strings), but the photo's own.
        StylePrefs.FILE to Include(
            keys = (KeyboardStyle().toMap().keys - PHOTO_KEYS.keys).associateWith { STRING },
            stays = PHOTO_KEYS,
        ),
        // The sound (#529) and, for backups made before it, the profile it replaced (read when no sound is stored).
        SoundPrefs.FILE to Include(
            mapOf(
                SoundPrefs.KEY_PACK to STRING, SoundPrefs.KEY_PROFILE to STRING,
                SoundPrefs.KEY_VOLUME to INT, SoundPrefs.KEY_MUTE_SILENT to BOOLEAN,
            ),
        ),
        // The pinned tools and the version of their format, which go together (Tools.migrate).
        LlmKeyboardService.TOOL_PREFS to Include(
            mapOf(LlmKeyboardService.KEY_PINNED to STRING, LlmKeyboardService.KEY_PINS_VERSION to INT),
        ),
        TypingPrefs.FILE to Include(
            keys = mapOf(
                TypingPrefs.KEY_AUTOCORRECT to STRING,
                TypingPrefs.KEY_LEARN to BOOLEAN,
                TypingPrefs.KEY_PERSONAL to BOOLEAN,
                TypingPrefs.KEY_CAPITALIZE_NAMES to BOOLEAN,
                TypingPrefs.KEY_EMOJI to BOOLEAN,
                TypingPrefs.KEY_EMOTICONS to BOOLEAN,
                TypingPrefs.KEY_LONG_PRESS_BY_USE to BOOLEAN,
                TypingPrefs.KEY_TEXT_CHECK to STRING,
                TypingPrefs.KEY_SPACE_AFTER_COMMA to BOOLEAN,
                TypingPrefs.KEY_SPACE_AFTER_PERIOD to BOOLEAN,
                TypingPrefs.KEY_SPACE_AFTER_PICK to BOOLEAN,
                TypingPrefs.KEY_CURRENCY_KEY to STRING,
                TypingPrefs.KEY_START_LANGUAGE to STRING,
                TypingPrefs.KEY_FIXED_LANGUAGE to STRING,
                // A language or layout the other phone does not have is skipped there (KeyboardLanguages).
                TypingPrefs.KEY_LANGUAGES to STRING,
                TypingPrefs.KEY_LANGUAGE_LAYOUTS to STRING,
                TypingPrefs.KEY_SHARED_PAGE to BOOLEAN,
                TypingPrefs.KEY_MODE_UPRIGHT to STRING,
                TypingPrefs.KEY_MODE_SIDEWAYS to STRING,
                TypingPrefs.KEY_ONE_HANDED to STRING,
                TypingPrefs.KEY_ONE_HANDED_SIDE to STRING,
                TypingPrefs.KEY_CLIPBOARD to BOOLEAN,
                TypingPrefs.KEY_CLIP_CHIP to BOOLEAN,
                TypingPrefs.KEY_CLIP_PASTES to STRING,
                TypingPrefs.KEY_CLIP_TIME to STRING,
                TypingPrefs.KEY_CLIPBOARD_KEEP to STRING,
                TypingPrefs.KEY_GROUP_TOOLS to BOOLEAN,
                TypingPrefs.KEY_SEPARATE_REDO to BOOLEAN,
                TypingPrefs.KEY_MIC_ABOVE_KEYS to BOOLEAN,
                TypingPrefs.KEY_LENS_MODE to BOOLEAN,
            ),
            stays = mapOf(
                TypingPrefs.KEY_INCOGNITO to "incognito is a mode of the moment: a restore neither starts nor ends it",
                TypingPrefs.KEY_INCOGNITO_ENDED_AT to "when incognito last ended on this phone, for its clipboard",
                TypingPrefs.KEY_DICTIONARY_CHANGED_AT to "this phone's stamp of the last change to the words: a restore sets it anew",
                TypingPrefs.KEY_OFFER_RUDE_WORDS to "for adults (#907): each phone asks the age of who turns it on",
            ),
        ),
        StylePanelController.PREFS to Include(
            mapOf(StylePanelController.KEY_TARGET to STRING, StylePanelController.KEY_STYLE to STRING),
        ),
        TranslatePanelController.PREFS to Include(
            keys = mapOf(
                TranslatePanelController.KEY_PAIR to STRING,
                TranslatePanelController.KEY_RECENT to STRING,
                TranslatePanelController.KEY_ENGINE to STRING,
                TranslatePanelController.KEY_WIFI_ONLY to BOOLEAN,
            ),
            stays = mapOf(MlKitStart.KEY_EVER to "whether ML Kit ever ran on this phone; restored, it would start ML Kit there unasked"),
        ),
        EmojiPrefs.FILE to Include(mapOf(EmojiPrefs.RECENT to STRING, EmojiPrefs.TONES to STRING)),
        // The user's Never suggest words (#45), one per line: the user's own list, kept out of Android backup.
        // An older version reads only KEY_WORDS and skips the words as written (#1110), a key it does not know.
        NeverSuggest.FILE to Include(mapOf(NeverSuggest.KEY_WORDS to STRING, NeverSuggest.KEY_WRITTEN to STRING)),
        StylePanelController.OWN_PREFS to Leave("instructions typed in Fix & style: private text, also kept out of Android backup"),
        ArtChoices.FILE to Leave("picture art's choices per app name the apps used; kept out of Android backup"),
        AppLanguages.FILE to Leave("the language of each app names the apps used; kept out of Android backup"),
        LongPressPicks.FILE to Leave("how often each long-press option was picked on this phone (#120): learned, kept out of Android backup"),
        VoicePrefs.FILE to Leave("the consents for voice typing (#53): each phone asks for its own"),
        ModelStore.PREFS to Leave("the models on this phone, their downloads and the Hugging Face token"),
        DebugPrefs.FILE to Leave("Debug mode and its GitHub token"),
        InstallId.FILE to Leave("the random id of this phone's logs"),
        ChangeLog.FILE to Leave("when this phone got each change note, and the test guide's marks"),
        FeatureUse.FILE to Leave("how often each feature was used on this phone, for the test guide"),
        CrashPrefs.FILE to Leave("this phone's crash reports and whether they are offered"),
        RelayPrefs.FILE to Leave("consents to send crash reports and typing logs: each phone asks for its own"),
        FirstRunPrefs.FILE to Leave("whether this phone showed the first-run help"),
        HomeCardPrefs.FILE to Leave("the tips and announcements closed on this phone's settings home (#181)"),
        FeedbackPrefs.FILE to Leave("the feedback form's random id"),
        // UpdatePrefs.FILE, named in main: the updater is not in the Play build (#180).
        SettingsReset.RELEASE_UPDATES_FILE to Leave("this phone's update checks and which builds it takes"),
        // Named in main too: the move is not in the Play build (#180).
        SettingsReset.APP_MOVE_FILE to Leave("where the move to the new application id stands on this phone (#456)"),
    )

    /**
     * What the move to the new application id carries on top of a backup (#456). The move stays on one
     * phone, from the old app to the new one, so this phone's own settings, which a backup file leaves
     * out, go along: the random id of its logs, the crash report and typing stats switches (the same
     * person turned them on, for the same keyboard), Debug mode on or off, the first-run steps' answers
     * (the help step and the typing logs' step) and Beta versions. Still never: the consents to send
     * words and Debug mode's full log (the new app asks again: words are sent only after a fresh yes in
     * it), the tokens (GitHub, Hugging Face), the models and their downloads, crash reports, logs, and
     * the move's own state. The format stays format 1: these are more settings files, which a restore
     * from a file skips ([schema] does not know them), and only [moveSchema] reads.
     */
    val moveExtras: Map<String, Include> = mapOf(
        InstallId.FILE to Include(mapOf(InstallId.KEY to STRING)),
        RelayPrefs.FILE to Include(
            mapOf(
                RelayPrefs.KEY_CONSENT to BOOLEAN,
                RelayPrefs.KEY_AUTO_SEND to BOOLEAN,
                RelayPrefs.KEY_AUTO_SEND_SINCE to PrefType.LONG,
                RelayPrefs.KEY_LOGS_AUTO_SEND to BOOLEAN,
                RelayPrefs.KEY_LOGS_WORDS to BOOLEAN,
                // The stats' consent goes with their switch (#890): a move from an app that never stored
                // one asks again.
                RelayPrefs.KEY_LOGS_STATS_CONSENT to PrefType.INT,
                // The age question's answer (#451) goes with the switches it guards: the same person
                // answered it, on the same phone. A backup file and Android backup never carry it.
                RelayPrefs.KEY_AGE_ANSWER to STRING,
                RelayPrefs.KEY_AGE_ASKED to PrefType.INT,
                // Not the consents to send words (KEY_LOGS_WORDS_CONSENT) or Debug mode's full log
                // (KEY_LOGS_FULL_CONSENT): the new app asks for them again before it sends any word.
            ),
        ),
        DebugPrefs.FILE to Include(mapOf(DebugPrefs.KEY_ENABLED to BOOLEAN)),
        // Both first-run steps' answers (#260, #455): a friend who moves in is not offered them again.
        FirstRunPrefs.FILE to Include(mapOf(FirstRunPrefs.KEY_HELP_STEP to STRING, FirstRunPrefs.KEY_LOGS_OFFER to STRING, FirstRunPrefs.KEY_TUTORIAL to STRING, FirstRunPrefs.KEY_WIZARD_PAGE to STRING, FirstRunPrefs.KEY_HELP_ASKED to STRING, FirstRunPrefs.KEY_LANGUAGES_DUE to BOOLEAN)),
        SettingsReset.RELEASE_UPDATES_FILE to Include(mapOf(SettingsReset.RELEASE_UPDATES_BETAS to BOOLEAN)),
    )

    /** The settings a backup may hold, by file and key. */
    val schema = BackupSchema { file, key -> (files[file] as? Include)?.keys?.get(key) }

    private val included: Map<String, Include> =
        files.mapNotNull { (file, policy) -> (policy as? Include)?.let { file to it } }.toMap()

    /** What a move carries: a backup's settings and [moveExtras]. */
    private val moved: Map<String, Include> = included + moveExtras

    /** The settings the move's backup may hold (#456): [schema]'s and [moveExtras]. */
    val moveSchema = BackupSchema { file, key -> moved[file]?.keys?.get(key) }

    /** The backup of what [store] holds now; with [move], the move's (#456), with [moveExtras] too. */
    fun collect(store: BackupStore, versionCode: Long, versionName: String, now: Long, move: Boolean = false): BackupData {
        val texts = store.wordTexts() // one read of the personal data: the words and the models of one moment
        return BackupData(
            appVersionCode = versionCode,
            appVersionName = versionName,
            createdAt = now,
            settings = (if (move) moved else included).mapValues { (file, policy) ->
                @Suppress("UNCHECKED_CAST")
                store.prefs(file).filter { (key, value) -> policy.keys[key]?.accepts(value) == true } as Map<String, Any>
            }.filterValues { it.isNotEmpty() },
            words = texts.words,
            learned = texts.learned,
        )
    }

    /**
     * Whether [store] has words of its own that a restore would replace (#456): a saved or removed
     * word, anything learned from typing, or a Never suggest word. Settings do not count: a fresh
     * install writes some at its first start.
     */
    fun hasOwnWords(store: BackupStore): Boolean {
        val texts = store.wordTexts()
        return texts.words.values.any { text -> LearnedWords.parse(text).let { it.size + it.removedSize > 0 } } ||
            texts.learned.values.any { text -> text.lineSequence().any { it.startsWith(LEARNED_WORD) || it.startsWith(LEARNED_CAPITAL) } } ||
            !(store.prefs(NeverSuggest.FILE)[NeverSuggest.KEY_WORDS] as? String).isNullOrBlank()
    }

    /** A word line of a learned model's file (PersonalModel.save). */
    private const val LEARNED_WORD = "w\t"

    /** A capitals line of a learned model's file ([LearnedCapitals.save], #679). */
    private const val LEARNED_CAPITAL = "${LearnedCapitals.LINE}\t"

    /**
     * A checked restore of [data], nothing changed yet: each language's words and learned model read
     * with the keyboard's own readers and written anew, so only what they understand reaches the phone.
     * With [move] (#456), the [moveExtras] files are restored too.
     */
    fun plan(data: BackupData, move: Boolean = false): RestorePlan {
        val models = data.learned.mapValues { (lang, text) -> PersonalModel.load(lang, BufferedReader(StringReader(text))) }
        val words = data.words.mapValues { (lang, text) ->
            // A list of the old format (one word per line) takes its counts from the learned model.
            val model = models[lang]
            LearnedWords.parse(text) { word -> model?.wordCount(word)?.takeIf { it > 0.0 } }.toText()
        }
        // The capitals (`k` lines, #679) are read with their own reader and written anew: the model's skips them.
        val learned = models.mapValues { (lang, model) ->
            StringBuilder().also(model::save).also { LearnedCapitals().load(LearnedCapitals.parse(data.learned.getValue(lang))).save(it) }.toString()
        }
        val settings = (if (move) moved else included).keys.associateWith { file -> data.settings[file].orEmpty() }
        return RestorePlan(data, settings, words, learned)
    }

    /**
     * Writes [plan] to [store], all or nothing: what it changes is read first, and put back if any
     * write fails ([BackupProblem.NOT_WRITTEN]). The words and what was learned go in at once, one
     * transaction of the personal store ([BackupStore.replaceWordTexts]). All of it runs as one step of
     * the personal data's owner ([BackupStore.exclusive]): no word learned or deleted between the read
     * and the write is undone by a rollback. A word deleted after the backup was made comes back with it,
     * on purpose: the user asked for what the backup holds. A text file of an older version that could not
     * be taken in does not block it (#751): it stays until the restore is written, which then deletes it,
     * and stays after a rollback ([BackupStore.rollbackTexts]). Words that cannot be read otherwise stop it
     * before anything changes ([BackupProblem.WORDS_UNREADABLE]).
     */
    fun apply(store: BackupStore, plan: RestorePlan) = store.exclusive {
        // The files the plan restores: a backup's, and for a move [moveExtras] too.
        val restored = moved.filterKeys { it in plan.settings }
        val before = Snapshot(
            prefs = restored.keys.associateWith { store.prefs(it) },
            texts = store.rollbackTexts(),
        )
        try {
            store.replaceWordTexts(WordTexts(plan.words, plan.learned))
            restored.forEach { (file, policy) ->
                val current = before.prefs.getValue(file)
                val wanted = wanted(file, policy, plan.settings.getValue(file), current, store)
                val remove = current.keys.filterTo(mutableSetOf()) { it in policy.keys && it !in wanted }
                store.editPrefs(file, remove, wanted)
            }
        } catch (e: Exception) {
            rollBack(store, before)
            throw BackupException(BackupProblem.NOT_WRITTEN, "restore not written", e)
        }
        // Only now, so a rollback never finds a text file gone that its snapshot left out.
        runCatching { store.restored() }
        Unit
    }

    /**
     * What [file] gets from the backup. The photo is not in it: a style with the photo behind the keys
     * keeps it on a phone with its own photo (whose color the keys then take), and goes back to no
     * background on a phone without one.
     */
    private fun wanted(file: String, policy: Include, backup: Map<String, Any>, current: Map<String, Any?>, store: BackupStore): Map<String, Any> {
        if (file != StylePrefs.FILE) return backup
        val stays = current.filterKeys { it in policy.stays }.mapValues { it.value?.toString() }
        val style = KeyboardStyle.fromMap(backup.mapValues { it.value.toString() } + stays)
        if (style.backdrop != Backdrop.PHOTO || store.hasPhoto()) return backup
        return style.withBackdrop(Backdrop.NONE).toMap().filterKeys { it in policy.keys }
    }

    /** Puts back what [apply] read before it began; each part on its own, so one failure does not stop the rest. */
    private fun rollBack(store: BackupStore, before: Snapshot) {
        runCatching { store.replaceWordTexts(before.texts) }
        before.prefs.forEach { (file, old) ->
            runCatching {
                val now = store.prefs(file)
                @Suppress("UNCHECKED_CAST")
                store.editPrefs(file, now.keys - old.keys, old.filterValues { it != null } as Map<String, Any>)
            }
        }
    }

    private class Snapshot(val prefs: Map<String, Map<String, Any?>>, val texts: WordTexts)
}

/**
 * Everything learned, in the text formats of a backup, by language: the saved and removed [words]
 * (LearnedWords' text) and the [learned] models (PersonalModel's text).
 */
data class WordTexts(val words: Map<String, String>, val learned: Map<String, String>)

/**
 * A backup checked and ready to restore: [settings] by included file (an empty map: that file's
 * settings go back to their defaults), and the [words] and [learned] texts as this app writes them.
 */
class RestorePlan(
    val data: BackupData,
    val settings: Map<String, Map<String, Any>>,
    val words: Map<String, String>,
    val learned: Map<String, String>,
) {
    /** How many saved words the backup holds, in every language. */
    val wordCount: Int get() = words.values.sumOf { LearnedWords.parse(it).size }
}

/** Where a backup is read from and restored to: the app's settings and personal data (AppBackupStore), or a test's. */
interface BackupStore {
    /** Every key and value in the SharedPreferences [file]. */
    fun prefs(file: String): Map<String, Any?>

    /** Removes [remove] and puts [put] in [file] at once; throws when it could not be written. */
    fun editPrefs(file: String, remove: Set<String>, put: Map<String, Any>)

    /**
     * Everything learned now, every language's words and model. Throws, as [BackupProblem.WORDS_UNREADABLE]
     * for the app's store, when any of it cannot be read.
     */
    fun wordTexts(): WordTexts

    /**
     * What a restore puts back if it fails ([BackupContents.apply]): as [wordTexts], but a text file of an
     * older version that could not be taken in (#751) is left out and stays where it is, so it never
     * blocks a restore. Throws as [wordTexts] for anything else.
     */
    fun rollbackTexts(): WordTexts = wordTexts()

    /**
     * Makes [texts] everything learned, all or nothing: a language missing loses its words or model.
     * Throws when it was not written (nothing changed then). A text file left stays until [restored].
     */
    fun replaceWordTexts(texts: WordTexts)

    /** The restore was written whole: what it replaced may go now (a text file left, #751). Never fails it. */
    fun restored() {}

    /** Whether this phone has its own background photo. */
    fun hasPhoto(): Boolean

    /**
     * Runs [work] as one step of whatever owns the words (the personal data's thread, #736): nothing
     * else reads or writes them in between. A store of its own runs it at once.
     */
    fun <T> exclusive(work: () -> T): T = work()
}
