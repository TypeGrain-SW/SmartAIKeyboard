package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.AppSources
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.ime.AppLanguages
import com.github.dm17ryk.smartaikeyboard.ime.ArtChoices
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.ime.StartLanguage
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelController
import com.github.dm17ryk.smartaikeyboard.ime.TranslatePanelController
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.translate.MlKitStart
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Restore defaults (#61): settings go back to their defaults, the languages, the user's data and the
 * privacy choices stay, and every SharedPreferences file of the app is classified.
 */
class SettingsResetTest {

    @Test
    fun `every SharedPreferences file in the code is classified, and only those`() {
        assertEquals(usedFiles(), SettingsReset.files.keys)
    }

    @Test
    fun `nothing stores settings outside the classified SharedPreferences files`() {
        val other = sources().filterValues { text -> UNCLASSIFIED_STORES.any { it in text } }.keys.map { it.name }
        assertTrue("classify these in SettingsReset: $other", other.isEmpty())
    }

    @Test
    fun `the look goes back to its defaults, the kept photo's color and version stay`() {
        val tint = 0xFF336699.toInt()
        val custom = KeyboardStyle(
            shape = KeyShape.entries.first { it != KeyboardStyle().shape }, heightPct = 120, hapticPct = 10, mechanical = true, photoTint = tint, photoRev = 7L,
        )
        val left = restored(StylePrefs.FILE, custom.toMap())
        assertEquals(KeyboardStyle(photoTint = tint, photoRev = 7L), KeyboardStyle.fromMap(left))
    }

    @Test
    fun `typing settings go back to their defaults, the languages and privacy choices stay`() {
        val kept = mapOf(
            TypingPrefs.KEY_START_LANGUAGE to StartLanguage.FIXED.name,
            TypingPrefs.KEY_FIXED_LANGUAGE to "he",
            TypingPrefs.KEY_LANGUAGES to "ru,en",
            TypingPrefs.KEY_LANGUAGE_LAYOUTS to "en=azerty",
            TypingPrefs.KEY_SHARED_PAGE to "false",
            TypingPrefs.KEY_LEARN to "false",
            TypingPrefs.KEY_CLIPBOARD to "false",
            TypingPrefs.KEY_CLIPBOARD_KEEP to "MIN_15",
            TypingPrefs.KEY_DICTIONARY_CHANGED_AT to "1700000000000",
            TypingPrefs.KEY_INCOGNITO to "true",
            TypingPrefs.KEY_INCOGNITO_ENDED_AT to "1700000000001",
        )
        val settings = mapOf(
            TypingPrefs.KEY_AUTOCORRECT to AutocorrectStrength.STRONG.name,
            TypingPrefs.KEY_PERSONAL to "false",
            TypingPrefs.KEY_CAPITALIZE_NAMES to "false",
            // Rude words (#907): off again.
            TypingPrefs.KEY_OFFER_RUDE_WORDS to "true",
            TypingPrefs.KEY_EMOJI to "false",
            TypingPrefs.KEY_EMOTICONS to "false",
            TypingPrefs.KEY_LONG_PRESS_BY_USE to "true",
            // The spelling and punctuation check (#126).
            TypingPrefs.KEY_TEXT_CHECK to TextCheckMode.OFF.name,
            // The automatic spaces (#40).
            TypingPrefs.KEY_SPACE_AFTER_COMMA to "false",
            TypingPrefs.KEY_SPACE_AFTER_PERIOD to "true",
            TypingPrefs.KEY_SPACE_AFTER_PICK to "false",
            TypingPrefs.KEY_CURRENCY_KEY to "€",
            TypingPrefs.KEY_GROUP_TOOLS to "false",
            TypingPrefs.KEY_SEPARATE_REDO to "true",
            // Lens mode (#401) goes off with the rest.
            TypingPrefs.KEY_LENS_MODE to "true",
            TypingPrefs.KEY_MODE_UPRIGHT to "STANDARD",
            TypingPrefs.KEY_MODE_SIDEWAYS to "ONE_HANDED_LEFT",
            TypingPrefs.KEY_SPLIT_GAP to "40",
            TypingPrefs.KEY_SPLIT_DOUBLE to "false",
            TypingPrefs.KEY_ONE_HANDED to "left",
            TypingPrefs.KEY_ONE_HANDED_SIDE to "left",
        )
        assertEquals(kept, restored(TypingPrefs.FILE, kept + settings))
    }

    @Test
    fun `sound, the pinned tools and the panels' last choices go back, their languages stay`() {
        assertEquals(emptyMap<String, String>(), restored(SoundPrefs.FILE, mapOf(SoundPrefs.KEY_PROFILE to "x", SoundPrefs.KEY_VOLUME to "5")))
        assertEquals(
            mapOf(LlmKeyboardService.KEY_PINS_VERSION to "2"),
            restored(
                LlmKeyboardService.TOOL_PREFS,
                mapOf(LlmKeyboardService.KEY_PINNED to "STYLE", LlmKeyboardService.KEY_PINS_VERSION to "2"),
            ),
        )
        assertEquals(
            mapOf(StylePanelController.KEY_TARGET to "ru"),
            restored(StylePanelController.PREFS, mapOf(StylePanelController.KEY_TARGET to "ru", StylePanelController.KEY_STYLE to "FORMAL")),
        )
        // "Your own" goes back to the default style; the recent own instructions (#328) stay, as Translate's recent pairs do.
        assertEquals(emptyMap<String, String>(), restored(StylePanelController.PREFS, mapOf(StylePanelController.KEY_STYLE to StylePanelController.OWN)))
        val instructions = mapOf(StylePanelController.KEY_OWN_RECENT to "make it shorter")
        assertEquals(instructions, restored(StylePanelController.OWN_PREFS, instructions))
        val translateKept = mapOf(
            TranslatePanelController.KEY_PAIR to "en>he",
            TranslatePanelController.KEY_RECENT to "he,ru",
            MlKitStart.KEY_EVER to "true",
        )
        val translateSettings = mapOf(TranslatePanelController.KEY_ENGINE to "AI", TranslatePanelController.KEY_WIFI_ONLY to "false")
        assertEquals(translateKept, restored(TranslatePanelController.PREFS, translateKept + translateSettings))
    }

    @Test
    fun `picture art keeps each app's width and code block, and its look goes back to the default`() {
        val saved = HashMap<String, String>()
        val before = artChoices(saved)
        before.rememberForApp("com.chat", ArtChoices.PerApp(60, codeBlock = true))
        before.rememberLook(ArtChoices.Look(PictureArt.Mode.entries.last(), invert = true, contrast = PictureArt.CONTRASTS.last(), taller = true))

        val after = artChoices(HashMap(restored(ArtChoices.FILE, saved)))
        assertEquals(ArtChoices.PerApp(60, codeBlock = true), after.forApp("com.chat"))
        assertEquals(ArtChoices.Look(), after.look())
    }

    @Test
    fun `data files are kept whole`() {
        val keys = setOf("last", "app:com.chat", "recent", "tones", "download_x", "verified_x", "enabled", "offer", "consent", "auto_send")
        listOf(AppLanguages.FILE, EmojiPrefs.FILE, LongPressPicks.FILE, ModelStore.PREFS, DebugPrefs.FILE, CrashPrefs.FILE, RelayPrefs.FILE).forEach { file ->
            assertEquals(file, emptySet<String>(), SettingsReset.files.getValue(file).toRemove(keys))
        }
    }

    /** What is left of [stored] in [file] after Restore defaults. */
    private fun restored(file: String, stored: Map<String, String>): Map<String, String> =
        stored - SettingsReset.files.getValue(file).toRemove(stored.keys)

    private fun artChoices(saved: MutableMap<String, String>) = ArtChoices(object : ArtChoices.Store {
        override fun get(key: String): String? = saved[key]
        override fun put(key: String, value: String) { saved[key] = value }
    })

    /** Every file name passed to getSharedPreferences in the app's sources, resolved through constants. */
    private fun usedFiles(): Set<String> {
        val all = sources()
        // These open the classified files themselves: Restore defaults, and the backup file (#58), whose
        // list BackupContentsTest holds to the same files.
        val calls = all.filterKeys { it.name != "SettingsReset.kt" && it.name != "AppBackupStore.kt" }
            .flatMap { (_, text) -> CALL.findAll(text).map { resolve(it.groupValues[1], text, all.values) }.toList() }
        assertTrue("no getSharedPreferences call found", calls.isNotEmpty())
        return calls.toSet()
    }

    /** A string literal, or a constant (CONST or Owner.CONST) followed to its string value. */
    private fun resolve(arg: String, text: String, all: Collection<String>): String {
        if (arg.startsWith('"')) return arg.trim('"')
        val owner = arg.substringBeforeLast('.', "")
        val name = arg.substringAfterLast('.')
        val home = if (owner.isEmpty()) text else all.firstOrNull { Regex("""\b(class|object)\s+$owner\b""").containsMatchIn(it) }
            ?: error("$owner not found for $arg")
        val value = Regex("""const val $name\s*=\s*("[^"]*"|[A-Za-z_][\w.]*)""").find(home)?.groupValues?.get(1)
            ?: error("cannot resolve $arg: use a string constant (const val) as the file name")
        return resolve(value, home, all)
    }

    /** Every build's sources (#180): the release updates' file is opened in src/full only. */
    private fun sources(): Map<File, String> = AppSources.files().associateWith { it.readText() }

    private companion object {
        val CALL = Regex("""getSharedPreferences\(\s*("[^"]*"|[A-Za-z_][\w.]*)""")
        /** Other places settings could be kept; a new one must be classified in SettingsReset first. */
        val UNCLASSIFIED_STORES = listOf("getDefaultSharedPreferences", "PreferenceManager", "DataStore", "dataStore")
    }
}
