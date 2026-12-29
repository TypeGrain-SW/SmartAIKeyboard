package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Settings > Languages (#476): the languages on the keyboard, their order, and each one's layout. */
@RunWith(RobolectricTestRunner::class)
class LanguagesPageTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun phone() {
        applyScreen(Device.PHONE, Look.LIGHT)
        FirstRunHelp.step(app).markShown()
        clean()
    }

    /** The Hebrew case changes the JVM's default locale: the next test class starts in English again. */
    @After
    fun english() {
        applyScreen(Device.PHONE, Look.LIGHT)
        clean()
    }

    private fun clean() {
        app.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        LanguagesUi.open = null
        LanguagesUi.packs = null
    }

    private fun stored() = LanguagesUi.languages(app).enabled().map { it.id }

    @Test
    fun `the page is on the home list, and three languages leave no empty section and no search`() {
        assertTrue(SettingsPage.LANGUAGES in SettingsPage.home)
        assertEquals(SettingsPage.LANGUAGES, SettingsPage.LANGUAGE.parent)
        assertFalse("a language's page needs a language", SettingsPage.LANGUAGE.linkable)
        withPage { activity ->
            assertEquals(
                listOf(
                    "English. QWERTY. Correction and suggestions",
                    "עברית. Hebrew · Standard. Correction and suggestions",
                    "Русский. Russian · ЙЦУКЕН. Correction and suggestions",
                ),
                rows(activity).map { plain(it.contentDescription) },
            )
            assertEquals(listOf("On, 1 of 3", "On, 2 of 3", "On, 3 of 3"), rows(activity).map { ViewCompat.getStateDescription(it) })
            assertTrue("ON THE KEYBOARD" in texts(activity))
            assertFalse("TURNED OFF" in texts(activity))
            assertTrue(shown(activity).none { it is EditText })
        }
    }

    @Test
    fun `the order changes with the arrows and with a screen reader's actions, without a drag`() {
        withPage { activity ->
            assertEquals(listOf("Move down"), actions(row(activity, "English")))
            assertEquals(listOf("Move up", "Move down"), actions(row(activity, "עברית")))
            assertEquals(listOf("Move up"), actions(row(activity, "Русский")))
            val up = node(row(activity, "Русский")).actionList.single { it.label?.toString() == "Move up" }
            assertTrue(row(activity, "Русский").performAccessibilityAction(up.id, null))
            idle()
            assertEquals(listOf("en", "ru", "he"), stored())
            assertEquals("On, 2 of 3", ViewCompat.getStateDescription(row(activity, "Русский")))
            arrow(row(activity, "English"), "↓").performClick()
            idle()
            assertEquals(listOf("ru", "en", "he"), stored())
            val stuck = arrow(row(activity, "Русский"), "↑")
            assertFalse(stuck.isEnabled)
            stuck.performClick()
            idle()
            assertEquals(listOf("ru", "en", "he"), stored())
            assertEquals("the tap did not open the language", 3, rows(activity).size)
        }
    }

    @Test
    fun `languages go off and on, and the last one stays on, with the reason`() {
        withPage { activity ->
            switch(row(activity, "English")).performClick()
            idle()
            assertEquals(listOf("he", "ru"), stored())
            assertEquals("Off", ViewCompat.getStateDescription(row(activity, "English")))
            assertTrue("TURNED OFF" in texts(activity))
            assertEquals("no place to move to", emptyList<String>(), actions(row(activity, "English")))
            switch(row(activity, "עברית")).performClick()
            idle()
            assertEquals(listOf("ru"), stored())
            assertFalse(switch(row(activity, "Русский")).isEnabled)
            assertTrue("One language always stays on. To turn off Russian, turn on another one first." in texts(activity))
            switch(row(activity, "English")).performClick()
            idle()
            assertEquals("back at the end", listOf("ru", "en"), stored())
            assertTrue(switch(row(activity, "Русский")).isEnabled)
            assertTrue(texts(activity).none { it.startsWith("One language always") })
        }
    }

    @Test
    fun `a row opens the language, whose layout is picked by name and drawn`() {
        withPage { activity ->
            row(activity, "English").performClick()
            idle()
            val preview = shown(activity).filterIsInstance<LayoutPreview>().single()
            assertTrue(preview.contentDescription.toString(), preview.contentDescription.startsWith("The keys: q w e r t y"))
            val names = shown(activity).filterIsInstance<MaterialButton>().map { it.text.toString() }.toList()
            assertEquals(listOf("QWERTY", "QWERTZ", "AZERTY", "Colemak", "Dvorak"), names)
            shown(activity).filterIsInstance<MaterialButton>().single { it.text == "AZERTY" }.performClick()
            idle()
            assertEquals("azerty", KeyboardLanguages(app).enabled().first().layout)
            assertTrue(preview.contentDescription.startsWith("The keys: a z e r t y"))
            activity.onBackPressedDispatcher.onBackPressed()
            idle()
            assertTrue(plain(row(activity, "English").contentDescription).startsWith("English. AZERTY."))
            row(activity, "Русский").performClick()
            idle()
            assertTrue("This language has one layout." in texts(activity))
            assertTrue("ЙЦУКЕН" in texts(activity))
        }
    }

    @Test
    fun `without a language, its page is the list`() {
        withPage { activity ->
            LanguagesUi.open = "xx"
            activity.open(SettingsPage.LANGUAGE)
            idle()
            assertEquals(3, rows(activity).size)
        }
    }

    @Test
    fun `a long list has a search, by the name in either language or the code, and a pack without words says so`() {
        val names = listOf("Deutsch" to "German", "Français" to "French", "Español" to "Spanish", "Italiano" to "Italian", "Polski" to "Polish", "Dansk" to "Danish", "Suomi" to "Finnish")
        val ids = listOf("de", "fr", "es", "it", "pl", "da", "fi")
        LanguagesUi.packs = {
            ids.mapIndexed { i, id ->
                PackSource(File("none"), LanguageManifest(1, 1, id, 1, names[i].first, names[i].second, script = "Latn"))
            }
        }
        withPage { activity ->
            assertEquals(10, rows(activity).size)
            assertEquals("Deutsch. German · QWERTY. Layout only, learns your words", plain(row(activity, "Deutsch").contentDescription))
            val search = shown(activity).filterIsInstance<EditText>().single()
            for ((query, found) in listOf("francais" to "Français", "Finn" to "Suomi", "pl" to "Polski")) {
                search.setText(query)
                idle()
                assertEquals(query, listOf(found), rows(activity).map { it.contentDescription.toString().substringBefore('.') })
            }
            assertFalse("ON THE KEYBOARD" in texts(activity))
            search.setText("Рус")
            idle()
            assertEquals("results are not the order", emptyList<String>(), actions(row(activity, "Русский")))
            search.setText("klingon")
            idle()
            assertEquals(0, rows(activity).size)
            assertTrue("No language matches “klingon”." in texts(activity))
        }
    }

    @Test
    fun `one page for languages with the same letters can be turned off, where it makes a difference`() {
        LanguagesUi.packs = { listOf(PackSource(File("none"), LanguageManifest(1, 1, "es", 1, "Español", "Spanish", script = "Latn"))) }
        fun shared(activity: SettingsActivity) = shown(activity).filterIsInstance<MaterialSwitch>().filter { it.text == app.getString(R.string.languages_shared) }.toList()
        withPage { activity ->
            assertTrue("English is the only one in its letters", shared(activity).isEmpty())
            switch(row(activity, "Español")).performClick()
            idle()
            assertTrue(shared(activity).single().isChecked)
            assertTrue(app.getString(R.string.languages_shared_note) in texts(activity))
            shared(activity).single().performClick()
            idle()
            assertFalse(LanguagesUi.languages(app).sharedPage)
            switch(row(activity, "English")).performClick()
            idle()
            assertTrue(shared(activity).isEmpty())
            switch(row(activity, "English")).performClick()
            idle()
            assertFalse("the choice stays", shared(activity).single().isChecked)
        }
    }

    @Test
    fun `the page speaks Russian and Hebrew`() {
        RuntimeEnvironment.setQualifiers("+ru")
        withPage { activity ->
            assertEquals("Русский. ЙЦУКЕН. Исправления и подсказки", plain(row(activity, "Русский").contentDescription))
            assertEquals("Включён, 1 из 3", ViewCompat.getStateDescription(row(activity, "English")))
        }
        applyScreen(Device.PHONE, Look.RTL)
        withPage { activity ->
            assertEquals("עברית. רגילה. תיקונים והצעות", plain(row(activity, "עברית").contentDescription))
        }
    }

    /** The keyboard was open before; it takes what the page changed when it shows again. */
    @Test
    fun `the keyboard takes the page's changes the next time it shows`() {
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            assertEquals("q", firstLetter(keyboard))
            withPage { activity ->
                switch(row(activity, "עברית")).performClick()
                idle()
                row(activity, "English").performClick()
                idle()
                shown(activity).filterIsInstance<MaterialButton>().single { it.text == "AZERTY" }.performClick()
                idle()
            }
            assertEquals("not while it is hidden", "q", firstLetter(keyboard))
            val field = LlmKeyboardService::class.java.getMethod("getCurrentInputEditorInfo").invoke(keyboard.service) as? android.view.inputmethod.EditorInfo
                ?: android.view.inputmethod.EditorInfo().apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
            keyboard.service.onStartInputView(field, false)
            idle()
            assertEquals("a", firstLetter(keyboard))
            val languages = LlmKeyboardService::class.java.getDeclaredField("languages").apply { isAccessible = true }.get(keyboard.service) as List<*>
            assertEquals(listOf("en", "ru"), languages.map { (it as com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage).id })
        }
    }

    // ------------------------------------------------------------ helpers

    private fun firstLetter(keyboard: KeyboardHarness) = descendants(keyboard.keysContainer).filterIsInstance<TextView>()
        .map { it.text.toString() }.first { it.length == 1 && it[0].isLetter() }.lowercase()

    private fun withPage(check: (SettingsActivity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.LANGUAGES.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
        idle()
    }

    private fun shown(activity: SettingsActivity) = descendants(activity.window.decorView).filter { it.isShown }

    private fun rows(activity: SettingsActivity): List<ViewGroup> = shown(activity).filterIsInstance<ViewGroup>()
        .filter { it.hasOnClickListeners() && descendants(it).any { v -> v is MaterialSwitch } }.toList()

    private fun row(activity: SettingsActivity, name: String): ViewGroup =
        rows(activity).single { it.contentDescription.startsWith("$name.") }

    private fun switch(row: ViewGroup) = descendants(row).filterIsInstance<MaterialSwitch>().single()

    private fun arrow(row: ViewGroup, glyph: String) = descendants(row).filterIsInstance<TextView>().single { it.text == glyph }

    private fun node(view: View) = AccessibilityNodeInfoCompat.wrap(view.createAccessibilityNodeInfo())

    /** The row's own actions, without the click's label. */
    private fun actions(row: View): List<String> =
        node(row).actionList.mapNotNull { it.label?.toString() }.filter { it.startsWith("Move") }

    /** Without the marks that keep a name's direction. */
    private fun plain(text: CharSequence): String = text.filter { it !in "\u200e\u200f\u202a\u202b\u202c" }.toString()

    private fun texts(activity: SettingsActivity) = shown(activity).filterIsInstance<TextView>().map { it.text.toString() }.toList()
}
