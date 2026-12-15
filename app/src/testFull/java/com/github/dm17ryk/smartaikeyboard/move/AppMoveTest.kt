package com.github.dm17ryk.smartaikeyboard.move

import android.app.Activity
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HelpStep
import com.github.dm17ryk.smartaikeyboard.settings.LogsOffer
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.settings.UserWords
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * The move to the new application id on Android's side (#456): the bridge alone shows the move, its
 * backup goes through its own content address and comes back whole with the phone's own settings,
 * the new app refuses anyone but the old app signed with a pinned key, and asks to remove the old app
 * once per start. The tests run as the new id.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppMoveTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val old = BuildConfig.OLD_APP_ID
    private val ours = Signature(byteArrayOf(1, 2, 3, 4))
    private val theirs = Signature(byteArrayOf(9, 8, 7, 6))
    private val oldAddress = Uri.parse("content://$old${AppMove.AUTHORITY_SUFFIX}/move/typegrain-move.zip")

    @Before
    fun setUp() {
        wipe()
        AppMove.pinsForTests = setOf(sha256(ours))
        AppMove.resetStartForTests()
    }

    @After
    fun tearDown() {
        AppMove.roleForTests = null
        AppMove.pinsForTests = null
        AppMove.resetStartForTests()
        shadowOf(app.packageManager).deletePackage(old)
        wipe()
    }

    // ------------------------------------------------------------------ which build shows the move

    @Test
    fun `the new app's home page has no move`() {
        assertEquals(MoveRole.NEW, AppMove.role)
        assertEquals(BuildConfig.NEW_APP_ID, app.packageName)
        assertFalse(AppMove.isBridge)
        assertFalse(app.getString(R.string.move_title) in homeTexts())
    }

    @Test
    fun `the bridge's home page offers the move`() {
        AppMove.roleForTests = MoveRole.BRIDGE
        val texts = homeTexts()
        assertTrue(texts.toString(), app.getString(R.string.move_title) in texts)
        assertTrue(app.getString(R.string.move_button) in texts)
    }

    private fun homeTexts(): List<String> {
        FirstRunHelp.step(app).markShown()
        return Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java)).use { controller ->
            val activity = controller.setup().get()
            descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        }
    }

    // ------------------------------------------------------------------ the backup's round trip

    @Test
    fun `the move's backup goes through its content address and comes back whole, with this phone's settings`() {
        Robolectric.buildContentProvider(MoveFileProvider::class.java).create()
        fillPhone()
        val id = InstallId.of(app).getOrCreate()

        val uri = AppMove.writeBackup(app)
        assertEquals(ContentResolver.SCHEME_CONTENT, uri.scheme)
        assertEquals(app.packageName + AppMove.AUTHORITY_SUFFIX, uri.authority)
        // The provider serves that one file, nothing else.
        assertThrows(FileNotFoundException::class.java) {
            app.contentResolver.openInputStream(uri.buildUpon().path("shared_prefs/debug.xml").build())
        }

        wipe(backupToo = false)
        // The new app's own first start: a fresh install, so both first-run steps wait (#260, #455).
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
        }
        AppMove.takeOver(app, uri)

        assertEquals(setOf("literally", "блин"), NeverSuggest(app).words().toSet())
        assertEquals("STRONG", prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
        assertTrue(UserWords.load(app.filesDir, "en") { null }.toText().contains("hello"))
        assertEquals(id, InstallId.of(app).current())
        assertTrue(RelayPrefs(app).consent)
        assertEquals(true, prefs(DebugPrefs.FILE).getBoolean(DebugPrefs.KEY_ENABLED, false))
        // The old app's answers come along: neither first-run step is offered again.
        assertEquals(HelpStep.State.DONE, FirstRunPrefs(app).state)
        assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
        assertTrue(prefs(SettingsReset.RELEASE_UPDATES_FILE).getBoolean(SettingsReset.RELEASE_UPDATES_BETAS, false))
        // The tokens never go along.
        assertNull(prefs(DebugPrefs.FILE).getString("token", null))
        assertEquals(old, MovePrefs(app).movedFrom)
    }

    // ------------------------------------------------------------------ who may hand a backup over

    @Test
    fun `a foreign package is refused`() {
        installOld(ours)
        assertEquals(SenderVerdict.WRONG_PACKAGE, AppMove.checkSender(app, "com.example.other", oldAddress))
        assertEquals(SenderVerdict.WRONG_PACKAGE, AppMove.checkSender(app, null, oldAddress))
    }

    @Test
    fun `the old id signed with another key is refused`() {
        installOld(theirs)
        assertEquals(SenderVerdict.WRONG_CERT, AppMove.checkSender(app, old, oldAddress))
    }

    @Test
    fun `the old app signed with a pinned key is taken from its own address only`() {
        installOld(ours)
        assertEquals(SenderVerdict.OK, AppMove.checkSender(app, old, oldAddress))
        val ownAddress = Uri.parse("content://${app.packageName}${AppMove.AUTHORITY_SUFFIX}/move/typegrain-move.zip")
        assertEquals(SenderVerdict.WRONG_SOURCE, AppMove.checkSender(app, old, ownAddress))
        assertEquals(SenderVerdict.WRONG_SOURCE, AppMove.checkSender(app, old, null))
    }

    @Test
    fun `nothing is taken without the old app or without pins`() {
        assertEquals(SenderVerdict.NOT_INSTALLED, AppMove.checkSender(app, old, oldAddress))
        installOld(ours)
        AppMove.pinsForTests = emptySet()
        assertEquals(SenderVerdict.NO_PINS, AppMove.checkSender(app, old, oldAddress))
    }

    @Test
    fun `a refused hand-off changes nothing`() {
        installOld(ours)
        NeverSuggest(app).add("mine")
        val intent = Intent(app, MoveInActivity::class.java).setDataAndType(oldAddress, "application/zip")
        val activity = Robolectric.buildActivity(MoveInActivity::class.java, intent).setup().get()
        idleMain()
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        assertEquals(setOf("mine"), NeverSuggest(app).words().toSet())
        assertNull(MovePrefs(app).movedFrom)
    }

    // ------------------------------------------------------------------ the request to remove the old app

    @Test
    fun `after a move the new app asks once per start to remove the old one, while it is installed`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        installOld(ours)
        // No move yet: no request.
        AppMove.onSettingsResumed(activity)
        assertNull(shadowOf(activity).nextStartedActivity)

        MovePrefs(app).markMoved(old, 1L)
        AppMove.onSettingsResumed(activity)
        val asked = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_DELETE, asked.action)
        assertEquals("package:$old", asked.dataString)

        // Once per start.
        AppMove.onSettingsResumed(activity)
        assertNull(shadowOf(activity).nextStartedActivity)

        // The next start asks again; with the old app gone, never.
        AppMove.resetStartForTests()
        AppMove.onSettingsResumed(activity)
        assertEquals(Intent.ACTION_DELETE, shadowOf(activity).nextStartedActivity.action)
        AppMove.resetStartForTests()
        shadowOf(app.packageManager).deletePackage(old)
        AppMove.onSettingsResumed(activity)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    // ------------------------------------------------------------------ helpers

    /** The old app, signed with [signature], with its move provider. */
    private fun installOld(signature: Signature) {
        val signing = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signing).setSignatures(arrayOf(signature))
        shadowOf(signing).setPastSigningCertificates(arrayOf(signature))
        val info = PackageInfo().apply {
            packageName = old
            applicationInfo = ApplicationInfo().apply { packageName = old }
            signingInfo = signing
            @Suppress("DEPRECATION")
            signatures = arrayOf(signature)
            providers = arrayOf(
                ProviderInfo().apply {
                    authority = old + AppMove.AUTHORITY_SUFFIX
                    packageName = old
                    name = MoveFileProvider::class.java.name
                    applicationInfo = this@apply.applicationInfo
                },
            )
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    /** Words, settings, and this phone's own settings and a token, which must not move. */
    private fun fillPhone() {
        listOf("literally", "блин").forEach { NeverSuggest(app).add(it) }
        prefs(TypingPrefs.FILE).edit().putString(TypingPrefs.KEY_AUTOCORRECT, "STRONG").commit()
        UserWords.save(app.filesDir, "en", LearnedWords.parse("learned-words v1\nw\thello\tt\t3\t1\t2\t0\n"))
        RelayPrefs(app).consent = true
        prefs(DebugPrefs.FILE).edit().putBoolean(DebugPrefs.KEY_ENABLED, true).putString("token", "ghp_secret_token").commit()
        FirstRunPrefs(app).apply {
            state = HelpStep.State.DONE
            logsOffer = LogsOffer.State.DONE
        }
        prefs(SettingsReset.RELEASE_UPDATES_FILE).edit().putBoolean(SettingsReset.RELEASE_UPDATES_BETAS, true).commit()
    }

    private fun prefs(file: String) = app.getSharedPreferences(file, Context.MODE_PRIVATE)

    /** This phone's settings and words gone; with [backupToo], the move's backup too. */
    private fun wipe(backupToo: Boolean = true) {
        BackupContents.files.keys.forEach { prefs(it).edit().clear().commit() }
        listOf("userdict", "personal").forEach { File(app.filesDir, it).deleteRecursively() }
        if (backupToo) File(app.filesDir, AppMove.MOVE_DIR).deleteRecursively()
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    private fun sha256(signature: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
}
