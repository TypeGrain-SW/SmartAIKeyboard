package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Where a learned word came from and why one was removed, in the page's language (#759). */
@RunWith(RobolectricTestRunner::class)
class WordSourceLabelsTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        PersonalData.resetForTest()
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun letGo() = PersonalData.resetForTest()

    @Test
    fun `the saved codes are the ones the files keep`() {
        assertEquals(listOf("typed", "edited", "undo", "picked", "hand", "ai", "unknown", "name"), WordSource.entries.map { it.code })
        assertEquals(listOf("deleted", "edited", "fixed", "cleanup", "review"), RemovedReason.entries.map { it.code })
        WordSource.entries.forEach { assertEquals(it, WordSource.byCode(it.code)) }
        RemovedReason.entries.forEach { assertEquals(it, RemovedReason.byCode(it.code)) }
    }

    @Test
    fun `every source and reason has its own label in Russian and Hebrew, none of them English`() {
        val english = englishLabels()
        for (lang in listOf("ru", "iw")) {
            val ctx = inLanguage(lang)
            val labels = WordSource.entries.map { it.label(ctx) } + RemovedReason.entries.map { it.label(ctx) }
            assertTrue(lang, labels.none { it.isBlank() })
            assertEquals("$lang: each its own", labels.size, labels.toSet().size)
            assertTrue("$lang: ${labels.filter { it in english }}", labels.none { it in english })
        }
    }

    @Test
    @Config(qualifiers = "ru")
    fun `the page in Russian shows no English source or reason`() = pageShowsNoEnglish()

    @Test
    @Config(qualifiers = "iw")
    fun `the page in Hebrew shows no English source or reason`() = pageShowsNoEnglish()

    // ------------------------------------------------------------------ helpers

    /** A word of each kept source and a removed one: the page shows each in its own language. */
    private fun pageShowsNoEnglish() {
        val english = englishLabels()
        writeWords("en", listOf("zorbly" to "typed", "qwimp" to "hand", "flombiw" to "undo"))
        withPage { activity ->
            pickAction(activity, "zorbly", activity.getString(R.string.learned_delete))
            PersonalData.of(app).await()
            idle()
            val shown = texts(activity).joinToString("\n")
            assertTrue(shown, shown.contains(WordSource.HAND.label(activity)))
            assertTrue(shown, shown.contains(WordSource.UNDO.label(activity)))
            assertTrue("the removed word's reason", shown.contains(RemovedReason.DELETED.label(activity)))
            val left = english.filter { shown.contains(it) }
            assertTrue("English labels on the page: $left", left.isEmpty())
            val descriptions = descendants(activity.window.decorView).mapNotNull { it.contentDescription?.toString() }.toList()
            assertFalse(descriptions.toString(), descriptions.any { d -> english.any { d.contains(it) } })
        }
    }

    private fun englishLabels(): Set<String> {
        val en = inLanguage("en")
        return (WordSource.entries.map { it.label(en) } + RemovedReason.entries.map { it.label(en) }).toSet()
    }

    private fun inLanguage(lang: String): Context =
        app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) })

    /** A word list as the store's older file keeps it: word, source code, uses, added, last used, kept. */
    private fun writeWords(lang: String, words: List<Pair<String, String>>) =
        File(File(app.filesDir, UserWords.DICT_DIR), "$lang.txt").apply {
            parentFile!!.mkdirs()
            writeText("learned-words v1\n" + words.joinToString("") { (w, source) -> "w\t$w\t$source\t3\t1\t2\t0\n" })
        }

    private fun withPage(check: (Activity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.LEARNED_WORDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            PersonalData.of(app).await()
            idle()
            check(activity)
        }
        idle()
    }

    /** Taps the row of [word] (its description begins with it) and picks [action] in its list of actions. */
    private fun pickAction(activity: Activity, word: String, action: String) {
        descendants(activity.window.decorView).first { it.contentDescription?.startsWith("$word.") == true }.performClick()
        idle()
        val items = (ShadowDialog.getLatestDialog() as AlertDialog).listView
        val at = (0 until items.adapter.count).single { items.adapter.getItem(it).toString() == action }
        items.performItemClick(items.adapter.getView(at, null, items), at, items.adapter.getItemId(at))
        idle()
    }

    private fun texts(activity: Activity) =
        descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
}
