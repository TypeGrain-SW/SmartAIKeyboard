package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.button.MaterialButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import java.util.Locale
import java.io.File
import org.junit.After
import com.github.dm17ryk.smartaikeyboard.store.PersonalData

/** The Never suggest list (#45): how it is kept, its page, and the quick way in from the learned words. */
@RunWith(RobolectricTestRunner::class)
class NeverSuggestSettingsTest {
    @After
    fun letGo() = PersonalData.resetForTest()

    private val app: Context = ApplicationProvider.getApplicationContext()

    // ------------------------------------------------------------ the list on the phone

    @Test
    fun `words are kept once, in any case, and survive a new instance`() {
        val list = NeverSuggest(app)
        assertTrue(list.add("Literally"))
        assertFalse("the same word in another case", list.add("LITERALLY"))
        assertTrue(list.add("Типа"))
        assertTrue(list.add("כאילו"))
        assertFalse("not one word", list.add("two words"))
        assertFalse(list.add("  "))

        val again = NeverSuggest(app)
        assertEquals("as they were written (#1110)", listOf("Literally", "Типа", "כאילו"), again.words(Locale.ENGLISH))
        assertTrue("LiTeRaLlY" in again)
        assertTrue("ТИПА" in again.blocked())
        assertEquals(3, again.blocked().size)

        assertTrue("removed in any case", again.remove("ТИПА"))
        assertFalse(again.remove("missing"))
        assertEquals(listOf("Literally", "כאילו"), NeverSuggest(app).words(Locale.ENGLISH))
    }

    @Test
    fun `a word is saved without the punctuation around it, and punctuation alone is refused`() {
        val list = NeverSuggest(app)
        assertTrue(list.add("damn!"))
        assertEquals(listOf("damn"), list.words())
        assertTrue("damn" in list.blocked())
        assertEquals(NeverSuggest.Refusal.ALREADY, list.refusal("«Damn»"))
        assertEquals(NeverSuggest.Refusal.NO_LETTERS, list.refusal("!!!"))
        assertFalse(list.add("!!!"))
        assertEquals(NeverSuggest.Refusal.TOO_LONG, list.refusal("x".repeat(BlockedWords.MAX_WORD_LENGTH + 1)))
        assertEquals(NeverSuggest.Refusal.NOT_ONE_WORD, list.refusal("two words"))
    }

    @Test
    fun `the list stops at its cap, so a backup can always hold it`() {
        val prefs = app.getSharedPreferences(NeverSuggest.FILE, Context.MODE_PRIVATE)
        // Full by count.
        val many = (1..NeverSuggest.MAX_WORDS).map { "w$it" }
        prefs.edit().putString(NeverSuggest.KEY_WORDS, NeverSuggest.format(many)).commit()
        assertEquals(NeverSuggest.Refusal.FULL, NeverSuggest(app).refusal("another"))
        assertFalse(NeverSuggest(app).add("another"))
        assertEquals(NeverSuggest.MAX_WORDS, NeverSuggest(app).blocked().size)

        // Full by length: the longest words fill the text before the count.
        val longest = BlockedWords.MAX_WORD_LENGTH
        val fits = (1..NeverSuggest.MAX_CHARS / (longest + 1)).map { "x".repeat(longest - 5) + it.toString().padStart(5, '0') }
        val saved = NeverSuggest.format(fits)
        assertTrue("fewer words than the count cap", fits.size < NeverSuggest.MAX_WORDS)
        prefs.edit().putString(NeverSuggest.KEY_WORDS, saved).commit()
        assertEquals(NeverSuggest.Refusal.FULL, NeverSuggest(app).refusal("y".repeat(longest)))
        assertTrue("the saved text stays under the backup's limit", saved.length <= BackupFile.Limits().stringChars)
    }

    @Test
    fun `an empty list leaves no key, a hand-edited file is cleaned when read`() {
        val prefs = app.getSharedPreferences(NeverSuggest.FILE, Context.MODE_PRIVATE)
        NeverSuggest(app).add("x1")
        NeverSuggest(app).remove("x1")
        assertFalse(prefs.contains(NeverSuggest.KEY_WORDS))

        prefs.edit().putString(NeverSuggest.KEY_WORDS, "Damn\n\ntwo words\ndamn\nБлин ").commit()
        assertEquals(setOf("damn", "блин"), NeverSuggest(app).words().toSet())
    }

    // ------------------------------------------------------------ the page

    @Test
    fun `a word is added on the page and removed again`() {
        withPage(SettingsPage.NEVER_SUGGEST) { activity ->
            assertTrue(texts(activity).contains(activity.getString(R.string.never_suggest_empty)))

            buttons(activity).single { it.text == activity.getString(R.string.never_suggest_add) }.performClick()
            idle()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val field = descendants(dialog.window!!.decorView).filterIsInstance<EditText>().single()

            // Two words: the dialog stays open and says why.
            field.setText("two words")
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertTrue(dialog.isShowing)
            assertEquals(activity.getString(R.string.never_suggest_not_one_word), field.error?.toString())

            // Punctuation alone, or too long: each says its own reason.
            field.setText("?!")
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertTrue(dialog.isShowing)
            assertEquals(activity.getString(R.string.never_suggest_no_letters), field.error?.toString())
            field.setText("x".repeat(BlockedWords.MAX_WORD_LENGTH + 1))
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertTrue(dialog.isShowing)
            assertEquals(activity.getString(R.string.never_suggest_too_long, BlockedWords.MAX_WORD_LENGTH), field.error?.toString())

            field.setText("Literally!")
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertFalse(dialog.isShowing)
            assertEquals(listOf("Literally"), NeverSuggest(app).words())
            assertTrue(texts(activity).contains("Literally"))
            assertFalse(texts(activity).contains(activity.getString(R.string.never_suggest_empty)))

            val remove = buttons(activity).single {
                it.contentDescription == activity.getString(R.string.never_suggest_remove_desc, "Literally")
            }
            remove.performClick()
            idle()
            assertEquals(emptyList<String>(), NeverSuggest(app).words())
            assertFalse(texts(activity).contains("Literally"))
            assertTrue(texts(activity).contains(activity.getString(R.string.never_suggest_empty)))
        }
    }

    @Test
    fun `a word already on the list is not added twice`() {
        NeverSuggest(app).add("Damn")
        withPage(SettingsPage.NEVER_SUGGEST) { activity ->
            buttons(activity).single { it.text == activity.getString(R.string.never_suggest_add) }.performClick()
            idle()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val field = descendants(dialog.window!!.decorView).filterIsInstance<EditText>().single()
            field.setText("DAMN")
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertTrue(dialog.isShowing)
            assertEquals(activity.getString(R.string.never_suggest_already, "Damn"), field.error?.toString())
            assertEquals(listOf("Damn"), NeverSuggest(app).words())
        }
    }

    @Test
    fun `Dictionary and learning opens the list and says how many words it has, never which`() {
        listOf("damn", "блин").forEach { NeverSuggest(app).add(it) }
        withPage(SettingsPage.DICTIONARY) { activity ->
            val summary = activity.resources.getQuantityString(R.plurals.never_suggest_summary, 2, 2)
            val texts = texts(activity)
            assertTrue(texts.toString(), texts.contains(summary))
            assertFalse(texts.any { "damn" in it || "блин" in it })
        }
    }

    // ------------------------------------------------------------ from the learned words

    @Test
    fun `a learned word is put on the list from its actions and taken off again`() {
        // A text file a build before the store wrote: the personal data takes it in.
        File(File(app.filesDir, UserWords.DICT_DIR), "en.txt").apply { parentFile!!.mkdirs(); writeText("learned-words v1\nw\tzorbly\tt\t3\t1\t2\t0\n") }
        withPage(SettingsPage.LEARNED_WORDS) { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_never_suggest))
            assertTrue("zorbly" in NeverSuggest(app))
            assertTrue("the word stays a learned word", PersonalData.of(app).getBlocking("en").words.get("zorbly") != null)
            val tag = activity.getString(R.string.learned_never_suggested_tag)
            assertTrue(texts(activity).any { tag in it })

            pickAction(activity, "zorbly", activity.getString(R.string.learned_suggest_again))
            assertFalse("zorbly" in NeverSuggest(app))
            assertFalse(texts(activity).any { tag in it })
        }
    }

    @Test
    fun `a learned Turkish word is blocked and offered again by the capitals of Turkish (#1110)`() {
        File(File(app.filesDir, UserWords.DICT_DIR), "tr.txt").apply { parentFile!!.mkdirs(); writeText("learned-words v1\nw\tırak\tt\t3\t1\t2\t0\n") }
        NeverSuggest(app).add("irak")
        withPage(SettingsPage.LEARNED_WORDS) { activity ->
            views(activity).filterIsInstance<TextView>().first { it.text.toString() == "tr (1)" }.performClick()
            idle()
            val tag = activity.getString(R.string.learned_never_suggested_tag)
            assertFalse("another word", texts(activity).any { tag in it })
            pickAction(activity, "ırak", activity.getString(R.string.learned_never_suggest))
            assertTrue(texts(activity).any { tag in it })
            assertEquals(setOf("irak", "ırak"), NeverSuggest(app).words().toSet())
            pickAction(activity, "ırak", activity.getString(R.string.learned_suggest_again))
            assertFalse(texts(activity).any { tag in it })
            assertEquals(listOf("irak"), NeverSuggest(app).words())
        }
        // One saved before stands for ırak too: the same action takes it off.
        app.getSharedPreferences(NeverSuggest.FILE, Context.MODE_PRIVATE).edit().clear().putString(NeverSuggest.KEY_WORDS, "irak").commit()
        withPage(SettingsPage.LEARNED_WORDS) { activity ->
            views(activity).filterIsInstance<TextView>().first { it.text.toString() == "tr (1)" }.performClick()
            idle()
            val tag = activity.getString(R.string.learned_never_suggested_tag)
            assertTrue(texts(activity).any { tag in it })
            pickAction(activity, "ırak", activity.getString(R.string.learned_suggest_again))
            assertFalse(texts(activity).any { tag in it })
            assertEquals(emptyList<String>(), NeverSuggest(app).words())
        }
    }

    /** Taps the row of [word] and picks [action] in its list of actions. */
    private fun pickAction(activity: Activity, word: String, action: String) {
        val row = descendants(activity.window.decorView).first { it.contentDescription?.startsWith("$word.") == true }
        row.performClick()
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val items = dialog.listView
        assertNotNull(items)
        val at = (0 until items.adapter.count).single { items.adapter.getItem(it).toString() == action }
        items.performItemClick(items.adapter.getView(at, null, items), at, items.adapter.getItemId(at))
        idle()
    }

    private fun withPage(page: SettingsPage, check: (Activity) -> Unit) {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            // The pages ask the personal data on its thread (#736): its answer, then the redraw.
            PersonalData.of(app).await()
            idle()
            check(activity)
        }
        idle()
    }

    private fun views(activity: Activity): List<View> = descendants(activity.window.decorView).toList()

    private fun buttons(activity: Activity) = views(activity).filterIsInstance<MaterialButton>()

    private fun texts(activity: Activity) = views(activity).filterIsInstance<TextView>().map { it.text.toString() }
}
