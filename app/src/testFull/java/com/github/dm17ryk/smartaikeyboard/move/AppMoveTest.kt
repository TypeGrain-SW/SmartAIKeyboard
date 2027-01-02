package com.github.dm17ryk.smartaikeyboard.move

import android.app.Activity
import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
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
import com.github.dm17ryk.smartaikeyboard.settings.WizardUi
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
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
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
    private val oldAddress = Uri.parse("content://$old${AppMove.AUTHORITY_SUFFIX}/typegrain-move.zip")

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
        AppMove.beforeRestoreForTests = null
        FirstRunHelp.keyboardEnabledForTests = null
        WizardUi.listOpened = false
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

    @Test
    fun `Move now waits while the new app may still read the last backup`() {
        AppMove.roleForTests = MoveRole.BRIDGE
        val prefs = MovePrefs(app)
        prefs.status = MoveStatus(MoveStatus.Kind.HANDING_OVER)
        prefs.handOverAt = System.currentTimeMillis()
        assertTrue(AppMove.handOverPending(app))
        assertFalse("no new start under the new app's feet", AppMove.start(app))
        assertFalse(moveButtonEnabled())

        // The wait ran out: the hand-over is settled when Settings comes back, and Move now is free again.
        prefs.handOverAt = System.currentTimeMillis() - MoveHandOver.ANSWER_WAIT_MS
        assertFalse(AppMove.handOverPending(app))
        assertTrue(moveButtonEnabled())
        assertEquals(MoveStatus.Kind.NOT_TAKEN, prefs.status?.kind)
    }

    private fun moveButtonEnabled(): Boolean {
        FirstRunHelp.step(app).markShown()
        return Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java)).use { controller ->
            val activity = controller.setup().get()
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .single { it.text.toString() == app.getString(R.string.move_button) }.isEnabled
        }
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
        assertTrue(learnedWords().contains("hello"))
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
    fun `a hand-off from another app changes nothing`() {
        handOff(backupWithWords())
        val activity = moveIn(caller = "com.example.other")
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        assertTrue(NeverSuggest(app).words().isEmpty())
        assertNull(MovePrefs(app).movedFrom)
    }

    // ------------------------------------------------------------------ the new app takes the hand-off

    @Test
    fun `the new app takes the old app's hand-off and answers RESULT_OK`() {
        handOff(backupWithWords())
        val activity = moveIn(caller = old)
        assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
        assertEquals(setOf("literally", "блин"), NeverSuggest(app).words().toSet())
        assertEquals("STRONG", prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
        assertEquals(old, MovePrefs(app).movedFrom)
    }

    @Test
    fun `after a move the list of keyboards says what to tap`() {
        handOff(backupWithWords())
        FirstRunHelp.keyboardEnabledForTests = false
        ShadowToast.reset()
        moveIn(caller = old)
        val started = generateSequence { shadowOf(app as Application).nextStartedActivity }.toList()
        assertTrue("no list of keyboards", started.any { it.action == Settings.ACTION_INPUT_METHOD_SETTINGS })
        assertTrue("nothing about the move", ShadowToast.showedToast(app.getString(R.string.move_done)))
        // Said after the move's own words, so it is still up while the list is looked at.
        assertEquals(app.getString(R.string.keyboard_list_switch), ShadowToast.getTextOfLatestToast())
        assertTrue("the screens of this app say it too", WizardUi.listOpened)
    }

    @Test
    fun `Back while the backup is restored waits, and the answer is still RESULT_OK`() {
        handOff(backupWithWords())
        // Hold the restore's thread, so the screen is caught while it restores.
        val hold = CountDownLatch(1)
        MoveInActivity.work.execute { hold.await(10, TimeUnit.SECONDS) }
        try {
            val activity = startMoveIn(caller = old)
            assertTrue(activity.working)

            // Back by button or gesture: both go through the dispatcher.
            activity.onBackPressedDispatcher.onBackPressed()
            assertFalse("Back does not leave while restoring", activity.isFinishing)

            hold.countDown()
            awaitMain { activity.isFinishing }
            assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
            assertEquals(old, MovePrefs(app).movedFrom)
            assertFalse("Back is free again once it answered", activity.working)
        } finally {
            hold.countDown()
        }
    }

    @Test
    fun `a restore that does not answer in time is answered RESULT_CANCELED once`() {
        handOff(backupWithWords())
        val hold = CountDownLatch(1)
        MoveInActivity.work.execute { hold.await(10, TimeUnit.SECONDS) }
        try {
            val activity = startMoveIn(caller = old)
            assertTrue(activity.working)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MoveInActivity.WATCHDOG_MS / 2))
            assertFalse("still waiting halfway", activity.isFinishing)

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MoveInActivity.WATCHDOG_MS / 2))
            assertTrue("the watchdog ends the screen", activity.isFinishing)
            assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
            assertFalse(activity.working)

            assertEquals(app.getString(R.string.move_in_failed), ShadowToast.getTextOfLatestToast())

            // The restore then finishes: its answer is not sent again over the watchdog's, and no screen
            // opens from the background; only the "moved" toast says the words arrived.
            hold.countDown()
            awaitMain { ShadowToast.getTextOfLatestToast() == app.getString(R.string.move_done) }
            assertEquals(old, MovePrefs(app).movedFrom)
            assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
            assertNull("no activity started", shadowOf(app as Application).nextStartedActivity)
        } finally {
            hold.countDown()
        }
    }

    @Test
    fun `a backup that cannot be read changes nothing and answers RESULT_CANCELED`() {
        handOff(backupWithWords())
        AppMove.backupFile(app).writeText("not a zip")
        val activity = moveIn(caller = old)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        assertTrue(NeverSuggest(app).words().isEmpty())
        assertNull(prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
        assertNull(MovePrefs(app).movedFrom)
    }

    @Test
    fun `the new app never takes a second move`() {
        handOff(backupWithWords())
        MovePrefs(app).markMoved(old, 1L)
        val activity = moveIn(caller = old)
        assertEquals(AppMove.RESULT_ALREADY_MOVED, shadowOf(activity).resultCode)
        assertNull(prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
    }

    @Test
    fun `the new app never replaces words of its own`() {
        handOff(backupWithWords())
        NeverSuggest(app).add("mine")
        val activity = moveIn(caller = old)
        assertEquals(AppMove.RESULT_IN_USE, shadowOf(activity).resultCode)
        assertEquals(setOf("mine"), NeverSuggest(app).words().toSet())
        assertNull(prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
        assertNull(MovePrefs(app).movedFrom)
    }

    @Test
    fun `a word learned while the backup is read is never replaced`() {
        handOff(backupWithWords())
        // The first check has passed; the keyboard learns a word before the restore starts.
        AppMove.beforeRestoreForTests = {
            PersonalData.of(app).editWords("en", { it.add("mine", WordSource.TYPED, 3L) }) {} // on the owner's thread, before the restore
        }
        val activity = moveIn(caller = old)
        assertEquals(AppMove.RESULT_IN_USE, shadowOf(activity).resultCode)
        val words = learnedWords()
        assertTrue(words.contains("mine"))
        assertFalse(words.contains("hello"))
        assertNull(prefs(TypingPrefs.FILE).getString(TypingPrefs.KEY_AUTOCORRECT, null))
        assertNull(MovePrefs(app).movedFrom)
    }

    @Test
    fun `the new app never answers RESULT_OK while its personal data cannot be read (#736)`() {
        handOff(backupWithWords())
        PersonalStore.of(app).failingReads = 1 // which languages it has: so whether it has words of its own
        val activity = moveIn(caller = old)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        assertTrue(NeverSuggest(app).words().isEmpty())
        assertNull(MovePrefs(app).movedFrom)
    }

    @Test
    fun `the move's backup is never made without the words it could not read (#736)`() {
        PersonalData.of(app).editWords("en", { it.add("mine", WordSource.TYPED, 3L) }) {}
        PersonalData.of(app).await()
        PersonalStore.of(app).failingReads = 1
        assertThrows(java.io.IOException::class.java) { AppBackupStore.collect(app, move = true) }
    }

    @Test
    fun `a move over a store that cannot be used stops in a cold process, and the card says why in its own words (#751)`() {
        // A newer version's database: nothing has opened the store yet, the move's backup is the first.
        app.getDatabasePath(PersonalStore.NAME).apply { parentFile!!.mkdirs() }.let { db ->
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(db, null).use { it.version = 99 }
        }
        val activity = readyBridge()
        AppMove.handOverIfReady(activity)
        awaitMain { MovePrefs(app).status != null }
        assertEquals(MoveStatus(MoveStatus.Kind.WORDS_UNREADABLE), MovePrefs(app).status)
        assertNull("nothing handed over", shadowOf(activity).nextStartedActivityForResult)
        assertFalse(AppMove.backupFile(app).exists())
        val reason = app.getString(R.string.move_failed, app.getString(R.string.move_failed_words_unreadable))
        assertEquals(reason, AppMove.statusText(app))
    }

    // ------------------------------------------------------------------ the bridge's hand-over

    @Test
    fun `the hand-over waits for the new app's answer, and the backup is deleted after it`() {
        val activity = readyBridge()
        AppMove.handOverIfReady(activity)
        awaitMain { MovePrefs(app).status != null }

        assertEquals(MoveStatus.Kind.HANDING_OVER, MovePrefs(app).status?.kind)
        assertFalse(MovePrefs(app).requested)
        assertTrue(AppMove.backupFile(app).isFile)
        val started = shadowOf(activity).nextStartedActivityForResult
        assertEquals(AppMove.REQUEST_HAND_OVER, started.requestCode)
        assertEquals(BuildConfig.NEW_APP_ID, started.intent.component?.packageName)
        assertTrue(started.intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(app.getString(R.string.move_handing_over), AppMove.statusText(app))

        assertTrue(AppMove.onActivityResult(app, AppMove.REQUEST_HAND_OVER, Activity.RESULT_OK))
        assertEquals(MoveStatus.Kind.HANDED_OVER, MovePrefs(app).status?.kind)
        assertFalse("the words in plain text are gone", AppMove.backupFile(app).exists())
        assertEquals(app.getString(R.string.move_handed_over), AppMove.statusText(app))
    }

    @Test
    fun `a hand-over the new app did not take says so, and Move now makes a new backup`() {
        val activity = readyBridge()
        AppMove.handOverIfReady(activity)
        awaitMain { MovePrefs(app).status != null }

        AppMove.onActivityResult(app, AppMove.REQUEST_HAND_OVER, Activity.RESULT_CANCELED)
        assertEquals(MoveStatus.Kind.NOT_TAKEN, MovePrefs(app).status?.kind)
        assertFalse(AppMove.backupFile(app).exists())
        val notTaken = app.getString(R.string.move_failed, app.getString(R.string.move_failed_not_taken))
        assertEquals(notTaken, AppMove.statusText(app))

        // Move now again (fetchAndInstall finds the new app in): a new backup, a new hand-over.
        MovePrefs(app).requested = true
        MovePrefs(app).status = null
        AppMove.handOverIfReady(activity)
        awaitMain { MovePrefs(app).status != null }
        assertEquals(MoveStatus.Kind.HANDING_OVER, MovePrefs(app).status?.kind)
        assertTrue(AppMove.backupFile(app).isFile)

        // No answer yet (the bridge's process was stopped): back on the screen, the new app may still be
        // reading the backup, so it stays until the answer, or until the wait is over.
        AppMove.onSettingsResumed(activity)
        assertEquals(MoveStatus.Kind.HANDING_OVER, MovePrefs(app).status?.kind)
        assertTrue("still there for the new app to read", AppMove.backupFile(app).isFile)
        val startedAt = MovePrefs(app).handOverAt
        assertTrue(startedAt > 0L)
        AppMove.settleHandOver(app, now = startedAt + MoveHandOver.ANSWER_WAIT_MS - 1)
        assertTrue(AppMove.backupFile(app).isFile)
        AppMove.settleHandOver(app, now = startedAt + MoveHandOver.ANSWER_WAIT_MS)
        assertEquals(MoveStatus.Kind.NOT_TAKEN, MovePrefs(app).status?.kind)
        assertFalse(AppMove.backupFile(app).exists())

        // An answer after the wait still counts: a late RESULT_OK is never lost.
        AppMove.onActivityResult(app, AppMove.REQUEST_HAND_OVER, Activity.RESULT_OK)
        assertEquals(MoveStatus.Kind.HANDED_OVER, MovePrefs(app).status?.kind)

        AppMove.onActivityResult(app, AppMove.REQUEST_HAND_OVER, AppMove.RESULT_ALREADY_MOVED)
        assertEquals(app.getString(R.string.move_already_moved), AppMove.statusText(app))
        AppMove.onActivityResult(app, AppMove.REQUEST_HAND_OVER, AppMove.RESULT_IN_USE)
        assertEquals(app.getString(R.string.move_new_app_in_use), AppMove.statusText(app))
        assertFalse("another request is not the move's", AppMove.onActivityResult(app, 1, Activity.RESULT_OK))
    }

    @Test
    fun `a failed hand-over stops and does not try again by itself`() {
        val activity = readyBridge()
        // The backup cannot be written: a file where its folder goes.
        File(app.filesDir, AppMove.MOVE_DIR).writeText("in the way")
        AppMove.handOverIfReady(activity)
        awaitMain { MovePrefs(app).status != null }

        assertEquals(MoveStatus.Kind.HAND_OVER_FAILED, MovePrefs(app).status?.kind)
        assertFalse(MovePrefs(app).requested)
        assertNull(shadowOf(activity).nextStartedActivityForResult)

        // What the card's watcher does after every change: nothing more happens.
        AppMove.handOverIfReady(activity)
        idleMain()
        Thread.sleep(50)
        idleMain()
        assertNull(shadowOf(activity).nextStartedActivityForResult)
        assertEquals(MoveStatus.Kind.HAND_OVER_FAILED, MovePrefs(app).status?.kind)
    }

    @Test
    fun `a hand-over Android refuses shows on the card and leaves no backup`() {
        val activity = readyBridge(Robolectric.buildActivity(RefusingActivity::class.java).setup().get())
        AppMove.handOverIfReady(activity)
        awaitMain { MovePrefs(app).status != null }

        assertEquals(MoveStatus(MoveStatus.Kind.HAND_OVER_FAILED, "not allowed"), MovePrefs(app).status)
        assertFalse(MovePrefs(app).requested)
        assertFalse(AppMove.backupFile(app).exists())
        // The exception's English text is kept for the log, never put in the card's translated sentence (#751).
        assertEquals(app.getString(R.string.move_failed, app.getString(R.string.move_failed_hand_over)), AppMove.statusText(app))
    }

    @Test
    fun `nothing is handed to a new app signed with another key, and the card says why`() {
        AppMove.roleForTests = MoveRole.BRIDGE
        installNew(theirs)
        MovePrefs(app).requested = true
        // Android 7 to 8.1 cannot read the downloaded file's signer: it installed, then fails this check.
        AppMove.installResult(app, success = true, message = "")
        assertEquals(MoveStatus.Kind.WRONG_SIGNER, MovePrefs(app).status?.kind)
        assertFalse(MovePrefs(app).requested)
        val reason = app.getString(R.string.move_failed, app.getString(R.string.move_failed_signer))
        assertEquals(reason, AppMove.statusText(app))

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        MovePrefs(app).requested = true
        AppMove.handOverIfReady(activity)
        idleMain()
        Thread.sleep(50)
        idleMain()
        assertNull(shadowOf(activity).nextStartedActivityForResult)
        assertFalse(AppMove.backupFile(app).exists())

        installNew(ours)
        AppMove.installResult(app, success = true, message = "")
        assertNull("signed with a pinned key: the hand-over follows", MovePrefs(app).status)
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

    /** Android refuses to start the new app's screen. */
    class RefusingActivity : Activity() {
        override fun startActivityForResult(intent: Intent, requestCode: Int) = throw SecurityException("not allowed")
    }

    /** The bridge with Move now tapped and the new app (this test app) in, signed with a pinned key. */
    private fun readyBridge(activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()): Activity {
        AppMove.roleForTests = MoveRole.BRIDGE
        installNew(ours)
        MovePrefs(app).requested = true
        return activity
    }

    /** This test app, which runs as the new id, signed with [signature]. */
    private fun installNew(signature: Signature) {
        val signing = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signing).setSignatures(arrayOf(signature))
        shadowOf(signing).setPastSigningCertificates(arrayOf(signature))
        val parts = PackageManager.GET_ACTIVITIES or PackageManager.GET_PROVIDERS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
        val info = app.packageManager.getPackageInfo(app.packageName, parts).apply {
            signingInfo = signing
            @Suppress("DEPRECATION")
            signatures = arrayOf(signature)
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    /** The bridge's move backup of the words and settings of [fillPhone], then this phone emptied. */
    private fun backupWithWords(): File {
        fillPhone()
        AppMove.writeBackup(app)
        wipe(backupToo = false)
        return AppMove.backupFile(app)
    }

    /** The old app, signed with a pinned key, serving [backup] at its own address. */
    private fun handOff(backup: File) {
        assertTrue(backup.isFile)
        installOld(ours)
        Robolectric.buildContentProvider(MoveFileProvider::class.java)
            .create(ProviderInfo().apply { authority = old + AppMove.AUTHORITY_SUFFIX })
    }

    /** The new app's MoveInActivity started for a result by [caller], run until it ends. */
    private fun moveIn(caller: String): Activity {
        val activity = startMoveIn(caller)
        awaitMain { activity.isFinishing }
        return activity
    }

    /** The new app's MoveInActivity started for a result by [caller], just created. */
    private fun startMoveIn(caller: String): MoveInActivity {
        val intent = Intent(app, MoveInActivity::class.java).setDataAndType(oldAddress, "application/zip")
        val controller = Robolectric.buildActivity(MoveInActivity::class.java, intent)
        shadowOf(controller.get()).setCallingPackage(caller)
        return controller.setup().get()
    }

    /** Runs the main looper until [done], for work that hops to a worker thread and back. */
    private fun awaitMain(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            assertTrue("timed out", System.currentTimeMillis() < until)
            idleMain()
            Thread.sleep(5)
        }
        idleMain()
    }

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
        // A word list a build before the store wrote: the personal data takes it in.
        PersonalData.textFileOf(app.filesDir, "en", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("learned-words v1\nw\thello\tt\t3\t1\t2\t0\n") }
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
        PersonalData.wipeForTest(app)
        if (backupToo) File(app.filesDir, AppMove.MOVE_DIR).deleteRecursively()
    }

    /** The English learned words as the personal data holds them (#736). */
    private fun learnedWords(): String = PersonalData.of(app).getBlocking("en").words.toText()

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    private fun sha256(signature: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
}
