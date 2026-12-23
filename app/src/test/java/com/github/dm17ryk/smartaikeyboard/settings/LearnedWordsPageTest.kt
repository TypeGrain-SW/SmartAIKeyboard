package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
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

    // ------------------------------------------------------------------ helpers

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
