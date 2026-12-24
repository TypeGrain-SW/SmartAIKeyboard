package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The Learned words page on the personal data's owner (#736): it never waits for the owner on the main
 * thread, also with a language of 20,000 words, and a deletion says what it came to.
 */
@RunWith(RobolectricTestRunner::class)
class LearnedWordsPageTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        PersonalData.resetForTest()
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun letGo() = PersonalData.resetForTest()

    @Test
    fun `a language of 20,000 words opens at once, and the main thread never waits for the owner`() {
        val many = (0 until MANY).map(::wordOf)
        writeWords("en", many)
        // The owner is busy: the page must open and say it is loading, not wait.
        val gate = CountDownLatch(1)
        val finished = AtomicBoolean(false)
        PersonalData.of(app).with("ru", { gate.await(GATE_S, TimeUnit.SECONDS); finished.set(true) }) {}
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            assertFalse("the page did not wait for the owner", finished.get())
            assertTrue(texts(activity).contains(activity.getString(R.string.learned_loading)))

            gate.countDown()
            PersonalData.of(app).await()
            idle()
            val texts = texts(activity)
            assertFalse(texts.contains(activity.getString(R.string.learned_loading)))
            assertTrue(texts.toString().take(500), texts.contains(activity.getString(R.string.learned_showing, 200, MANY)))
            assertTrue("the language with words is shown first", texts.any { it.endsWith("($MANY)") })
            assertEquals(200, wordRows(activity).size)
        }
        idle()
    }

    @Test
    fun `a word deleted leaves the list and says so`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            assertEquals(activity.getString(R.string.learned_deleted), ShadowToast.getTextOfLatestToast())
            assertEquals(listOf("qwimp"), wordRows(activity))
            assertTrue("on the Removed list", texts(activity).contains("zorbly"))
            assertFalse("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a deletion the store could not make yet leaves the list and says the rest is cleaned up later`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            PersonalStore.of(app).failingDeletions = 1 // kept in the pending list, made at the next start
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            assertEquals(activity.getString(R.string.learned_deleted_pending), ShadowToast.getTextOfLatestToast())
            assertEquals("durably decided: it leaves the list for Removed", listOf("qwimp"), wordRows(activity))
            assertTrue(texts(activity).contains("zorbly"))
            assertFalse("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a deletion neither made nor kept says so, and the word stays in the list`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            // The pending list cannot be written (a folder stands where it goes), and the store fails the deletion.
            val pending = File(app.noBackupFilesDir, PersonalStore.PENDING_NAME).apply { mkdirs() }
            File(pending, "x").writeText("")
            PersonalStore.of(app).failingDeletions = 1
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            assertEquals(activity.getString(R.string.learned_delete_failed), ShadowToast.getTextOfLatestToast())
            assertEquals(listOf("qwimp", "zorbly"), wordRows(activity).sorted())
            assertTrue("zorbly" in PersonalData.of(app).getBlocking("en").words)
            pending.deleteRecursively()
        }
    }

    @Test
    fun `a removed word comes back with Restore`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            val restore = descendants(activity.window.decorView)
                .first { it.contentDescription?.toString() == activity.getString(R.string.learned_restore_desc, "zorbly") }
            restore.performClick()
            PersonalData.of(app).await()
            idle()
            assertEquals(listOf("qwimp", "zorbly"), wordRows(activity).sorted())
            assertTrue("zorbly" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    @Test
    fun `a word added and a word edited show in the list, and the dialogs close`() {
        writeWords("en", listOf("zorbly"))
        withPage { activity ->
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            val add = submit("quokka")
            assertFalse("closed once added", add.isShowing)
            assertEquals(listOf("quokka", "zorbly"), wordRows(activity).sorted())

            pickAction(activity, "zorbly", activity.getString(R.string.learned_edit))
            val edit = submit("zorblix")
            assertFalse("closed once changed", edit.isShowing)
            assertEquals(listOf("quokka", "zorblix"), wordRows(activity).sorted())
            assertTrue("zorblix" in PersonalData.of(app).getBlocking("en").words)
        }
    }

    /** "alot" learned by use is a known misspelling that is put right; added by hand it is the user's own (#753). */
    @Test
    fun `adding by hand a word learned by use makes it the user's own, saved`() {
        writeWords("en", listOf("alot"))
        withPage { activity ->
            assertEquals(WordSource.UNKNOWN, PersonalData.of(app).getBlocking("en").words.get("alot")!!.source)
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            val add = submit("alot")
            assertFalse("closed: not refused as already learned", add.isShowing)
            assertEquals(WordSource.HAND, PersonalData.of(app).getBlocking("en").words.get("alot")!!.source)
            assertEquals("in the store", WordSource.HAND, PersonalStore.of(app).loadWords("en")!!.get("alot")!!.source)
        }
    }

    @Test
    fun `the owner's answer after the activity was made again touches nothing of the old one`() {
        writeWords("en", listOf("zorbly"))
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
            idle()
            // The owner is busy while the word goes in; the phone turns meanwhile.
            val gate = CountDownLatch(1)
            PersonalData.of(app).with("ru", { gate.await(GATE_S, TimeUnit.SECONDS) }) {}
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            descendants(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().first().setText("quokka")
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            controller.recreate()
            idle()

            // A phone keeps a dialog of a destroyed activity "showing" (its window leaked, not dismissed):
            // dismissing it then throws "not attached to window manager". So the old dialog is left alone.
            val positive = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            val showing = dialog.isShowing
            gate.countDown()
            PersonalData.of(app).await()
            idle() // the answer reaches the gone activity's dialog here: nothing may throw
            assertFalse("the old dialog's button is left as it was", positive.isEnabled)
            assertEquals("the old dialog is neither dismissed nor shown again", showing, dialog.isShowing)
            val again = controller.get()
            PersonalData.of(app).await()
            idle()
            assertTrue("quokka" in PersonalData.of(app).getBlocking("en").words)
            assertTrue(again !== activity)
        }
        idle()
    }

    @Test
    fun `a change that fails after the activity was made again still says so, through the app (#751)`() {
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            // The owner is busy while the change waits; the phone turns meanwhile.
            val gate = CountDownLatch(1)
            PersonalData.of(app).with("ru", { gate.await(GATE_S, TimeUnit.SECONDS) }) {}
            var heard = false
            editLearnedWords(activity, "en", { throw IllegalStateException("made up") }) { heard = true }
            controller.recreate()
            idle()
            gate.countDown()
            PersonalData.of(app).await()
            idle()
            assertEquals(app.getString(R.string.learned_change_failed), ShadowToast.getTextOfLatestToast())
            assertFalse("the gone page is not answered", heard)
        }
        idle()
    }

    @Test
    fun `the Dictionary page shows the counts when it opens, not only when Settings comes back (#751)`() {
        writeWords("en", listOf("zorbly", "qwimp"))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.DICTIONARY.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get() // the first start: Settings runs no page's onStart
            idle()
            PersonalData.of(app).await()
            idle()
            val texts = texts(activity)
            assertFalse("the counts came", texts.contains(activity.getString(R.string.learned_loading)))
            assertTrue(texts.toString().take(500), texts.any { it.endsWith(" 2") })
        }
        idle()
    }

    // ------------------------------------------------------------------ helpers

    /** Types [word] in the latest dialog and taps its action, then waits for the owner. */
    private fun submit(word: String): AlertDialog {
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        descendants(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().first().setText(word)
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        PersonalData.of(app).await()
        idle()
        return dialog
    }

    /** A word list a build before the store wrote: the owner takes it in. */
    private fun writeWords(lang: String, words: List<String>) =
        File(File(app.filesDir, UserWords.DICT_DIR), "$lang.txt").apply {
            parentFile!!.mkdirs()
            writeText("learned-words v1\n" + words.joinToString("") { "w\t$it\tt\t3\t1\t2\t0\n" })
        }

    private fun wordOf(i: Int): String {
        var n = i
        val word = StringBuilder("qx")
        repeat(4) {
            word.append('a' + n % 26)
            n /= 26
        }
        return word.toString()
    }

    private fun pageIntent() =
        Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.LEARNED_WORDS.name)

    private fun withPage(check: (Activity) -> Unit) {
        Robolectric.buildActivity(SettingsActivity::class.java, pageIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            check(activity)
        }
        idle()
    }

    /** Taps the row of [word] and picks [action] in its list of actions. */
    private fun pickAction(activity: Activity, word: String, action: String) {
        val row = descendants(activity.window.decorView).first { it.contentDescription?.startsWith("$word.") == true }
        row.performClick()
        idle()
        val items = (ShadowDialog.getLatestDialog() as AlertDialog).listView
        val at = (0 until items.adapter.count).single { items.adapter.getItem(it).toString() == action }
        items.performItemClick(items.adapter.getView(at, null, items), at, items.adapter.getItemId(at))
        idle()
    }

    /** The words of the rows shown in the list (a row's description begins with its word). */
    private fun wordRows(activity: Activity): List<String> = descendants(activity.window.decorView)
        .mapNotNull { it.contentDescription?.toString() }
        .filter { it.endsWith(TAP_SUFFIX) }
        .map { it.substringBefore('.') }
        .toList()

    private fun texts(activity: Activity) = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()

    private companion object {
        const val MANY = 20_000
        const val GATE_S = 30L
        const val TAP_SUFFIX = "Tap for actions."
    }
}
