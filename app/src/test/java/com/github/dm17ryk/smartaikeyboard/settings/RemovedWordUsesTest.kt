package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.ime.CommittedWord
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
import com.github.dm17ryk.smartaikeyboard.ime.FinalEditLearner
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog

/**
 * A word the user deleted is gone everywhere until they restore or add it (#831): the keyboard counts no use of it
 * while it stays on the Removed list, so there is nothing to take off at Restore or Add, and nothing a restart can
 * lose. Each case runs through the keyboard's own repository and learner and the page's own Delete, Restore and Add,
 * in one run and over a restart, and after six uses made while the word was removed it needs the uses of a new word.
 */
@RunWith(RobolectricTestRunner::class)
class RemovedWordUsesTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val realExecutor = NameWork.executor
    private lateinit var repository: CorrectorRepository
    private lateinit var learner: FinalEditLearner
    private var used = 0

    @Before
    fun setUp() {
        PersonalData.resetForTest()
        FirstRunHelp.step(app).markShown()
        NameWork.executor = Executor { it.run() }
    }

    @After
    fun letGo() {
        NameWork.executor = realExecutor
        PersonalData.resetForTest()
    }

    @Test
    fun `a deleted name restored needs the uses of a new name`() = case(Way.RESTORE, name = true, restart = false)

    @Test
    fun `a deleted name restored after a restart needs the uses of a new name`() = case(Way.RESTORE, name = true, restart = true)

    @Test
    fun `a deleted learned word restored needs the uses of a new name`() = case(Way.RESTORE, name = false, restart = false)

    @Test
    fun `a deleted learned word restored after a restart needs the uses of a new name`() = case(Way.RESTORE, name = false, restart = true)

    @Test
    fun `a deleted name added by hand needs the uses of a new name`() = case(Way.ADD, name = true, restart = false)

    @Test
    fun `a deleted name added by hand after a restart needs the uses of a new name`() = case(Way.ADD, name = true, restart = true)

    private enum class Way { RESTORE, ADD }

    private fun case(way: Way, name: Boolean, restart: Boolean) {
        startKeyboard()
        if (name) {
            repeat(NEW_USES) { sendName() }
            assertEquals("a name the keyboard offers", NEW_USES, repository.capitalsOf("en")!!.row(WORD)!!.capitalUses)
        } else {
            assertTrue(repository.get("en")!!.addUserWord(WORD, WordSource.TYPED))
            PersonalData.of(app).await()
        }
        withPage { activity ->
            pickAction(activity, if (name) FORM else WORD, activity.getString(R.string.learned_delete))
            settle()
            assertTrue("on the Removed list", PersonalData.of(app).getBlocking("en").words.isRemoved(WORD))
        }
        // Six uses while the word is removed: nothing of them is counted, in the words, the capitals or the model.
        repeat(BLOCKED_USES) { sendName() }
        val data = PersonalData.of(app).getBlocking("en")
        assertEquals("no use counted in the model", 0.0, data.model.wordCount(WORD), 0.0)
        assertTrue("no row", data.capitals.row(WORD) == null)
        if (restart) {
            PersonalData.resetForTest() // saves, lets go: the next [of] reads what the store kept
            startKeyboard()
            assertEquals("none counted over the restart either", 0.0, PersonalData.of(app).getBlocking("en").model.wordCount(WORD), 0.0)
        }
        withPage { activity ->
            when (way) {
                Way.RESTORE -> descendants(activity.window.decorView)
                    .first { it.contentDescription?.toString() == activity.getString(R.string.learned_restore_desc, WORD) }.performClick()
                Way.ADD -> {
                    descendants(activity.window.decorView).filterIsInstance<TextView>()
                        .first { it.text.toString() == activity.getString(R.string.learned_add_button) }.performClick()
                    idle()
                    submit(WORD)
                }
            }
            settle()
            assertFalse("off the Removed list", PersonalData.of(app).getBlocking("en").words.isRemoved(WORD))
        }
        assertEquals("the new word starts from nothing", 0.0, PersonalData.of(app).getBlocking("en").model.wordCount(WORD), 0.0)
        val capitals = repository.capitalsOf("en")!!
        sendName()
        assertEquals("one use is not enough", null, capitals.offeredFor(WORD, ordinary = false))
        sendName()
        assertEquals("the second use offers it, as for any new name", FORM, capitals.offeredFor(WORD, ordinary = false))
    }

    // ------------------------------------------------------------------ the keyboard

    /** The keyboard on English, with its learner wired as the service wires it. */
    private fun startKeyboard() {
        repository = CorrectorRepository(app)
        repository.configure(strength = 0.0, usePersonal = true, capitalizeNames = true)
        repository.request("en", CorrectorRepository.Keys(TestData.letterRows("en"), TestData.shiftKey("en")))
        val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
        while (repository.get("en") == null && System.currentTimeMillis() < deadline) Thread.sleep(LOAD_POLL_MS)
        assertNotNull("en loaded", repository.get("en"))
        learner = FinalEditLearner { repository.get("en") }.also {
            it.capitals = { lang -> repository.capitalsOf(lang) }
            it.onModelChanged = repository::savePersonal
            it.onCapitalsChanged = { repository.saveCapitals() }
        }
    }

    /** The words a name stands after, one for each message: a name comes after different words, a phrase after the same. */
    private val before = listOf("met", "saw", "with", "for", "to", "of", "about", "near", "by", "from")

    /** A message with the name in the middle, after another word each time. */
    private fun sendName() {
        val text = "then ${before[used++ % before.size]} $FORM today"
        text.split(' ').forEach { learner.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
        learner.finish(text)
    }

    // ------------------------------------------------------------------ the page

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

    private fun settle() {
        repeat(2) {
            PersonalData.of(app).await()
            idle()
        }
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

    /** Types [word] in the latest dialog and taps its action, then waits for the owner. */
    private fun submit(word: String) {
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        descendants(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().first().setText(word)
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        PersonalData.of(app).await()
        idle()
    }

    private companion object {
        const val WORD = "zorbex"
        const val FORM = "Zorbex"
        const val NEW_USES = 2
        const val BLOCKED_USES = 6
        const val LOAD_TIMEOUT_MS = 120_000L
        const val LOAD_POLL_MS = 50L
    }
}
