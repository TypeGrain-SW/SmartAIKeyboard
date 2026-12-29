package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.feedback.CrashStore
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackOutbox
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.ime.AppLanguages
import com.github.dm17ryk.smartaikeyboard.ime.ArtChoices
import com.github.dm17ryk.smartaikeyboard.ime.ClipStore
import com.github.dm17ryk.smartaikeyboard.ime.ClipPictures
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.ime.StylePanelController
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What the keyboard learns, the debug logs and the debug token must never go into Android backup or
 * device transfer. Both rule files must exclude exactly the folders and prefs file the code uses.
 */
class BackupRulesTest {
    private val privateData = setOf(
        "file:${UserWords.DICT_DIR}",
        "file:${UserWords.PERSONAL_DIR}",
        // How often each long-press option was picked (#120): learned from typing too.
        "sharedpref:${LongPressPicks.FILE}.xml",
        "file:${DebugLog.DIR}",
        "sharedpref:${DebugPrefs.FILE}.xml",
        // The debug install id (#231): a restored or new phone gets its own.
        "sharedpref:${InstallId.FILE}.xml",
        // The on-device model: gigabytes, far over the backup quota.
        "external:${ModelStore.DIR}",
        "file:${ModelStore.DIR}",
        "sharedpref:${ModelStore.PREFS}.xml",
        // Which apps the user types in, with the language used in each (#147).
        "sharedpref:${AppLanguages.FILE}.xml",
        // Which apps the user drew picture art in, with the width and code block used in each (#217).
        "sharedpref:${ArtChoices.FILE}.xml",
        // The user's own background photo (#163).
        "file:${BackdropPhoto.DIR}",
        // Crash reports waiting to be offered (#171): stay on the phone until reported or dismissed.
        "file:${CrashStore.DIR}",
        // The crash relay's consent and automatic sending (#248): a restored or new phone asks again.
        "sharedpref:${RelayPrefs.FILE}.xml",
        // Copied texts (#22).
        "file:${ClipStore.DIR}",
        "file:${ClipPictures.DIR}",
        // Feedback messages waiting to be sent, and the form's random id (#278).
        "file:${FeedbackOutbox.DIR}",
        "sharedpref:${FeedbackPrefs.FILE}.xml",
        // The recent own instructions typed in Fix & style (#328).
        "sharedpref:${StylePanelController.OWN_PREFS}.xml",
        // The release updater's state (#335, #363): this phone's last check, the version it found and
        // whether it takes beta builds. Only builds with the updater write it; a new phone starts afresh.
        "sharedpref:${SettingsReset.RELEASE_UPDATES_FILE}.xml",
        // The user's Never suggest words (#45): their own word list, kept on the phone like the saved
        // words; it goes only into the backup file the user makes.
        "sharedpref:${NeverSuggest.FILE}.xml",
        // The consents for voice typing (#53): a restored or new phone asks again.
        "sharedpref:${VoicePrefs.FILE}.xml",
        // The move to the new application id (#456): its backup, which holds the words, and its state.
        "file:${SettingsReset.APP_MOVE_DIR}",
        "sharedpref:${SettingsReset.APP_MOVE_FILE}.xml",
        // The user's own key sounds (#542): sounds they recorded, kept on the phone like the photo.
        "file:${UserPacks.DIR}",
        // The personal store (#719): the learned words and the personal model as one database, with
        // the files SQLite keeps beside it. Copies set aside go to no_backup, never backed up.
    ) + PersonalStore.FILE_SUFFIXES.map { "database:${PersonalStore.NAME}$it" }

    @Test
    fun `backup rules for Android 11 and older exclude the private data`() {
        assertEquals(privateData, excludes(parse("backup_rules.xml")))
    }

    @Test
    fun `cloud backup on Android 12 and newer excludes the private data`() {
        assertEquals(privateData, excludes(parse("data_extraction_rules.xml").child("cloud-backup")))
    }

    @Test
    fun `device transfer on Android 12 and newer excludes the private data`() {
        assertEquals(privateData, excludes(parse("data_extraction_rules.xml").child("device-transfer")))
    }

    @Test
    fun `the manifest points at both rule files`() {
        val app = parse("AndroidManifest.xml", dir = "").child("application")
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
    }

    private fun parse(name: String, dir: String = "res/xml/"): Element {
        val file = listOf("src/main/$dir$name", "app/src/main/$dir$name").map(::File).firstOrNull { it.exists() }
            ?: error("$name not found from ${File(".").absolutePath}")
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) // no DTDs, no external entities
        }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    private fun Element.child(tag: String): Element = getElementsByTagName(tag).item(0) as Element

    private fun excludes(section: Element): Set<String> {
        val nodes = section.getElementsByTagName("exclude")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .map { "${it.getAttribute("domain")}:${it.getAttribute("path")}" }
            .toSet()
    }
}
