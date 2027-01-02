package com.github.dm17ryk.smartaikeyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.LogSendRefusal
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HelpStep
import com.github.dm17ryk.smartaikeyboard.settings.LogsOffer
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.refusalLinks
import com.github.dm17ryk.smartaikeyboard.settings.TutorialStep
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The Google Play build (#180): no Debug mode, no dev self-update (#338) and no release updater (#335),
 * not hidden but left out; the "Help make Typegrain better" typing logs (#336) stay. Runs in
 * testPlayUnitTest, against the play build type's own code.
 */
@RunWith(RobolectricTestRunner::class)
class PlayBuildTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun relay() {
        // A build with the crash relay, as the Play release is; this address never resolves.
        CrashRelay.urlForTests = "https://crash-relay.invalid/v1/crash"
        FirstRunHelp.step(app).markShown()
        AgeGate.answer(app, oldEnough = true) // the age question (#451) has its own tests
    }

    @After
    fun clear() {
        CrashRelay.urlForTests = null
    }

    @Test
    fun `this is the Play build, with no release updates`() {
        assertFalse(Distribution.DEBUG_MODE)
        assertFalse(BuildConfig.RELEASE_UPDATES)
        assertFalse(BuildConfig.DEBUG)
    }

    @Test
    fun `the Play build asks for no package permission`() {
        // Neither installs nor removes apps (#335, #456): tools/check_play_build.py checks the APK too.
        @Suppress("DEPRECATION")
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertTrue("no permission read: $asked", Manifest.permission.INTERNET in asked)
        assertFalse(Manifest.permission.REQUEST_INSTALL_PACKAGES in asked)
        assertFalse(Manifest.permission.REQUEST_DELETE_PACKAGES in asked)
    }

    @Test
    fun `the Play build does not look for Obtainium`() {
        // Only the full build stays out of Obtainium's way (#457); Play updates the Play build.
        val queried = MergedManifest.queriedPackages()
        assertTrue("no queries read from ${MergedManifest.file()}", "androidx.test.services" in queried)
        assertEquals(emptyList<String>(), queried.filter { it.startsWith("dev.imranr.obtainium") })
    }

    @Test
    fun `Debug mode's code and the updaters are not in the build`() {
        val full = AppSources.roots.single { it.invariantSeparatorsPath.endsWith("src/full/java") }
        val names = full.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "Distribution.kt" }.flatMap { file ->
            val pkg = file.parentFile!!.relativeTo(full).invariantSeparatorsPath.replace('/', '.')
            val declared = DECLARATION.findAll(file.readText()).map { it.groupValues[1] }
            (declared + (file.nameWithoutExtension + "Kt")).map { "$pkg.$it" }
        }.toList()
        assertTrue("no class found in $full", names.any { it.endsWith(".DebugSync") } && names.any { it.endsWith(".ReleaseUpdates") })
        val present = names.filter { name -> runCatching { Class.forName(name, false, javaClass.classLoader) }.isSuccess }
        assertEquals(emptyList<String>(), present)
        // Own speech recognition can be tried in debug builds only (#998): here is its empty stand-in.
        val row = "com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeechReport"
        assertTrue(runCatching { Class.forName(row, false, javaClass.classLoader) }.isFailure)
    }

    @Test
    fun `the Debug pages cannot be opened, not even by name`() {
        assertFalse(SettingsPage.DEBUG in SettingsPage.home)
        assertFalse(SettingsPage.DEBUG.available)
        assertFalse(SettingsPage.TOKEN_GUIDE.available)
        assertNull(SettingsPage.byName(SettingsPage.DEBUG.name))
        assertNull(SettingsPage.byName(SettingsPage.TOKEN_GUIDE.name))
        assertEquals(SettingsPage.ABOUT, SettingsPage.home.last())
    }

    @Test
    fun `Backup and restore is in the Play build`() {
        // A normal user feature (#58): only Debug mode's pages are left out.
        assertTrue(SettingsPage.BACKUP in SettingsPage.home)
        assertEquals(SettingsPage.BACKUP, SettingsPage.byName(SettingsPage.BACKUP.name))
        assertTrue(app.getString(R.string.backup_title) in shown(null))
    }

    @Test
    fun `Debug mode stays off, even with its old setting on`() {
        app.getSharedPreferences(DebugPrefs.FILE, Context.MODE_PRIVATE).edit().putBoolean("enabled", true).commit()
        assertFalse(DebugPrefs(app).enabled)
        DebugLog.setEnabled(app, true)
        assertFalse(DebugPrefs(app).enabled)
        assertTrue(DebugLog.recentEvents().isEmpty())
        DebugLog.setEnabled(app, false)
    }

    @Test
    fun `the typing logs still record, at the anonymous and the words level, never the full log`() {
        val relay = RelayPrefs(app)
        app.getSharedPreferences(DebugPrefs.FILE, Context.MODE_PRIVATE).edit().putBoolean("enabled", true).commit()
        assertTrue(RelayLogs.available)
        assertNull(RelayLogs.level(app))

        relay.logsAutoSend = true
        relay.logsStatsConsent = LogChoice.STATS_CONSENT_VERSION
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        relay.logsWords = true
        // Turned on before its consent named every case (#437): lengths only until agreed again.
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        assertTrue(RelayLogs.needsWordsConsent(app))
        // Its words logs wait on the phone (kept, so not deleted), unsent; Turn off Debug mode does not say they go on.
        assertTrue(LogLevel.WORDS in RelayLogs.keptLevels(app))
        assertFalse(LogLevel.WORDS in RelayLogs.sentLevels(app))
        assertFalse(RelayLogs.wordsSent(app))
        RelayLogs.setWords(app, true)
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, relay.logsWordsConsent)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        assertFalse(RelayLogs.needsWordsConsent(app))
        assertTrue(LogLevel.WORDS in RelayLogs.keptLevels(app))
        assertTrue(LogLevel.WORDS in RelayLogs.sentLevels(app))
        assertTrue(RelayLogs.wordsSent(app))
        assertFalse(LogLevel.FULL in RelayLogs.keptLevels(app))
        assertFalse(LogLevel.FULL in RelayLogs.sentLevels(app))
        assertFalse(RelayLogs.needsFullConsent(app))
    }

    @Test
    fun `the home page has no Debug row`() {
        val texts = shown(null)
        assertTrue("the home page did not open: $texts", app.getString(SettingsPage.ABOUT.titleRes) in texts)
        assertFalse(app.getString(SettingsPage.DEBUG.titleRes) in texts)
        assertFalse(app.getString(SettingsPage.DEBUG.descriptionRes) in texts)
    }

    @Test
    fun `a link to the Debug page opens the home page`() {
        val texts = shown(SettingsPage.DEBUG.name)
        assertTrue(app.getString(SettingsPage.ABOUT.titleRes) in texts)
        assertFalse(app.getString(SettingsPage.DEBUG.descriptionRes) in texts)
    }

    @Test
    fun `what Send logs refuses (#1304) never leads to Debug mode, and asks nothing about it`() {
        DebugPrefs(app).enabled = true
        Robolectric.buildActivity(SettingsActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            idle()
            assertNull(Distribution.debugModeSwitch)
            assertFalse(Distribution.askLogConsent(activity, asker = this, agreed = { error("agreed") }, notNow = { error("refused") }))
            val links = LogSendRefusal.entries.flatMap { activity.refusalLinks(it) }.map { it.label }.distinct()
            assertEquals(listOf(app.getString(R.string.open_page, app.getString(R.string.page_help))), links)
        }
    }

    @Test
    fun `About has no Check for updates`() {
        val texts = shown(SettingsPage.ABOUT.name)
        assertTrue("About did not open: $texts", "LICENSES" in texts)
        assertFalse(app.getString(R.string.updates_check) in texts)
        assertFalse(app.getString(R.string.updates_title) in texts)
    }

    @Test
    fun `Help has no Debug row, and its crash card offers the typing logs`() {
        val texts = shown(SettingsPage.HELP.name)
        assertTrue("Help did not open: $texts", "FEEDBACK" in texts)
        assertFalse(app.getString(SettingsPage.DEBUG.titleRes) in texts)
        assertFalse(app.getString(SettingsPage.DEBUG.descriptionRes) in texts)
        assertTrue(app.getString(R.string.logs_stats_switch) in texts)
        assertTrue(app.getString(R.string.logs_words_switch) in texts)
    }

    @Test
    fun `the first start's wizard (#1180) turns on crash reports and typing logs with one tap, and nothing about Debug mode`() {
        // An old install whose first-run steps still waited: the wizard opens on its help page.
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
            tutorial = TutorialStep.State.DONE
        }
        FirstRunHelp.keyboardReadyForTests = true
        try {
            wizardHelpPage()
        } finally {
            FirstRunHelp.keyboardReadyForTests = null
        }
        val relay = RelayPrefs(app)
        assertTrue(relay.autoSend)
        assertTrue(relay.logsAutoSend)
        assertTrue(relay.logsWords)
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, relay.logsWordsConsent)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        assertFalse(LogLevel.FULL in RelayLogs.sentLevels(app))
        assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
    }

    /** The wizard's help page: what it says, then the agree button. */
    private fun wizardHelpPage() {
        Robolectric.buildActivity(SettingsActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            idle()
            activity.onWindowFocusChanged(true)
            idle()
            val texts = descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
            assertTrue("no help page: $texts", app.getString(R.string.wizard_help_intro) in texts)
            assertFalse(texts.any { "Debug" in it })
            assertNull(RelayLogs.level(app))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            val agree = app.getString(R.string.wizard_help_agree, com.github.dm17ryk.smartaikeyboard.feedback.AgeRule.MIN_AGE)
            descendants(activity.window.decorView).filterIsInstance<Button>().first { it.text.toString() == agree }.performClick()
            idle()
        }
        idle()
    }

    /** The texts of the Settings page [page] opens (null: the home page). */
    private fun shown(page: String?): List<String> {
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        }
    }

    private companion object {
        /** A top-level class, object or interface of a source file. */
        val DECLARATION = Regex("""(?m)^(?:(?:internal|private|data|enum|sealed|abstract|open|fun)\s+)*(?:class|object|interface)\s+(\w+)""")
    }
}
