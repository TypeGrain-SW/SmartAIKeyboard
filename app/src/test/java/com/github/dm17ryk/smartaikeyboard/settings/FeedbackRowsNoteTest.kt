package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The note above the feedback rows on Help make Typegrain better (#432) says what the rows do in this
 * build: with the crash relay they open the private form and need no GitHub account; without it they
 * open GitHub, which needs one. The note never says one thing while the rows do the other.
 */
@RunWith(RobolectricTestRunner::class)
class FeedbackRowsNoteTest {

    @After
    fun clear() {
        CrashRelay.urlForTests = null
    }

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private fun string(id: Int) = app.getString(id)

    /** Every text shown on Help make Typegrain better, in a build with or without the relay. */
    private fun shownOnStep(relay: Boolean): List<String> {
        CrashRelay.urlForTests = if (relay) "https://crash-relay.invalid/v1/crash" else ""
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP_US.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            return descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }
                .map { it.text.toString() }.toList()
        }
    }

    @Test
    fun `each target has its own note`() {
        assertEquals(R.string.feedback_rows_note_form, FeedbackTarget.of(relayAvailable = true).rowsNote)
        assertEquals(R.string.feedback_rows_note_github, FeedbackTarget.of(relayAvailable = false).rowsNote)
    }

    @Test
    fun `with the relay the note says no GitHub account is needed, and the rows open the form`() {
        val shown = shownOnStep(relay = true)
        assertTrue(string(R.string.feedback_rows_note_form) in shown)
        assertFalse(string(R.string.feedback_rows_note_github) in shown)
        assertTrue(string(R.string.feedback_bug_desc_form) in shown)
        assertFalse(string(R.string.feedback_bug_desc) in shown)
    }

    @Test
    fun `without the relay the note says the rows open GitHub, and they do`() {
        val shown = shownOnStep(relay = false)
        assertTrue(string(R.string.feedback_rows_note_github) in shown)
        assertFalse(string(R.string.feedback_rows_note_form) in shown)
        assertTrue(string(R.string.feedback_bug_desc) in shown)
        assertFalse(string(R.string.feedback_bug_desc_form) in shown)
    }

    @Test
    @Config(qualifiers = "ru")
    fun `in Russian the two notes differ too`() = assertNotesDiffer()

    @Test
    @Config(qualifiers = "iw")
    fun `in Hebrew the two notes differ too`() = assertNotesDiffer()

    /** Each language has both notes, translated (not the English fallback), and they are not the same text. */
    private fun assertNotesDiffer() {
        val english = app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.ENGLISH) })
        for (target in FeedbackTarget.entries) {
            assertFalse("${target.name} note is not translated", string(target.rowsNote) == english.getString(target.rowsNote))
        }
        assertFalse(string(FeedbackTarget.FORM.rowsNote) == string(FeedbackTarget.GITHUB.rowsNote))
    }
}
