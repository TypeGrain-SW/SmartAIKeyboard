package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The search on the settings home (#60): what it finds, and the way there and back. */
@RunWith(RobolectricTestRunner::class)
class SettingsSearchTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private fun found(typed: String): List<SearchEntry> = SettingsLookup(app).find(typed).map { it.entry }

    private fun assertFinds(typed: String, label: Int, top: Int = 5) {
        val labels = found(typed).map { it.title(app) }
        assertTrue("\"$typed\" does not find \"${app.getString(label)}\" among its first $top: ${labels.take(8)}", app.getString(label) in labels.take(top))
    }

    @Test
    fun `other words, forms and small slips find a setting`() {
        for (typed in listOf("vibration", "VIBRATION", "haptics", "buzz", "vibrate", "vibr", "vibartion")) assertFinds(typed, R.string.vibration_title, top = 8)
        assertFinds("one-handed mode", R.string.typing_mode_section)
        assertFinds("one hand", R.string.typing_mode_section)
        assertFinds("copy", R.string.typing_clipboard_history, top = 8)
        assertFinds("dark", R.string.look_mode_heading)
        assertFinds("wifi", R.string.packs_wifi_only, top = 8)
        assertFinds("digits", R.string.number_row_switch)
        for (typed in listOf("first steps", "getting started")) assertFinds(typed, R.string.wizard_again)
        // The page's name narrows down.
        assertFinds("typing comma", R.string.comma_key_switch)
    }

    @Test
    @Config(qualifiers = "ru")
    fun `it searches in Russian`() {
        for (typed in listOf("вибрация", "вибрацию", "Виброотклик", "жужжание", "вибрцаия")) assertFinds(typed, R.string.vibration_title, top = 8)
        assertFinds("одной рукой", R.string.typing_mode_section)
        assertFinds("темная", R.string.look_mode_heading)
        assertFinds("тёмная", R.string.look_mode_heading)
        assertFinds("шрифты", R.string.look_font_heading)
        assertFinds("первые шаги", R.string.wizard_again)
        assertFinds("начало работы", R.string.wizard_again)
    }

    @Test
    @Config(qualifiers = "iw")
    fun `it searches in Hebrew`() {
        for (typed in listOf("רטט", "הרטט", "זמזום", "ויברציה")) assertFinds(typed, R.string.vibration_title, top = 8)
        assertFinds("יד אחת", R.string.typing_mode_section)
        assertFinds("גופן", R.string.look_font_heading)
        assertFinds("צעדים ראשונים", R.string.wizard_again)
        assertFinds("תחילת העבודה", R.string.wizard_again)
    }

    @Test
    fun `no result shows a place left open in its text`() {
        val all = SettingsIndex.entries(app).mapNotNull { e -> SettingsLookup(app, listOf(e)).find(e.title(app)).singleOrNull() }
        assertTrue(all.size > 100)
        assertEquals(emptyList<String>(), all.map { it.title + it.about }.filter { Regex("%\\d?\\$?[sd]").containsMatchIn(it) })
    }

    @Test
    fun `nothing is found for a word no setting has`() {
        assertEquals(emptyList<SearchEntry>(), found("xylophone"))
        assertEquals(emptyList<SearchEntry>(), found("vibration xylophone"))
        assertEquals(emptyList<SearchEntry>(), found("  … "))
    }

    @Test
    fun `a page's name finds the page, not all it holds`() {
        val found = found("lights")
        assertTrue(found.first().wholePage && found.first().page == SettingsPage.LIGHTS)
    }

    private fun views(a: SettingsActivity) = descendants(a.window.decorView).filter { it.isShown }
    private fun texts(a: SettingsActivity) = views(a).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun field(a: SettingsActivity) = views(a).filterIsInstance<EditText>().first { it.hint == app.getString(R.string.search_hint) }
    private fun back(a: SettingsActivity) { a.onBackPressedDispatcher.onBackPressed(); idle() }
    private fun type(a: SettingsActivity, text: String) { field(a).setText(text); idle() }
    private fun home(check: (SettingsActivity) -> Unit) {
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java).use { c -> val a = c.setup().get(); idle(); check(a) }
    }

    @After
    fun animationsOnAgain() = systemAnimations(true)

    @Test
    fun `with animations on the ring fades too, and leaves what was there`() = home { a ->
        a.openFound(SettingsIndex.entries(a).single { it.label == R.string.help_all_pages })
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8))
        val row = descendants(a.window.decorView).single { it.getTag(R.id.spotlight) != null }
        assertTrue("the row lost its touch ripple", row.isClickable && row.foreground is RippleDrawable)
    }

    @Test
    fun `a tap opens the page at the setting, and Back returns to the results with the word kept`() = home { a ->
        systemAnimations(false)
        type(a, "buzz")
        assertFalse("the list still shows", app.getString(R.string.home_restore_button) in texts(a))
        val title = app.getString(R.string.page_vibration) + " › " + app.getString(R.string.vibration_title)
        val row = generateSequence<View>(views(a).filterIsInstance<TextView>().first { it.text.toString() == title }) { it.parent as? View }.first { it.isClickable }
        assertEquals(Button::class.java.name, row.createAccessibilityNodeInfo().className)
        row.performClick()
        idle()
        assertTrue(app.getString(R.string.vibration_release) in texts(a))
        val marked = descendants(a.window.decorView).single { it.getTag(R.id.spotlight) != null }
        assertNotNull(marked.foreground)
        // Only for a moment.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8))
        assertEquals(null, marked.foreground)
        back(a)
        assertEquals("buzz", field(a).text.toString())
        assertTrue(title in texts(a))
        back(a)
        assertEquals("", field(a).text.toString())
        assertTrue(app.getString(R.string.home_restore_button) in texts(a))
        assertFalse("Back leaves Settings now", a.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun `a setting on the home list itself is shown there, and Back returns to the results`() = home { a ->
        type(a, "defaults")
        a.openFound(SettingsIndex.entries(a).single { it.label == R.string.home_restore_button })
        idle()
        assertTrue(app.getString(R.string.home_restore_button) in texts(a))
        back(a)
        assertEquals("defaults", field(a).text.toString())
    }

    @Test
    fun `the page a result opened leads on, and back the same way`() = home { a ->
        type(a, "autocorrect")
        a.openFound(SettingsIndex.entries(a).single { it.wholePage && it.page == SettingsPage.LEARNED_WORDS })
        idle()
        // Not to Dictionary, its parent, which was never open.
        back(a)
        assertEquals("autocorrect", field(a).text.toString())
        a.openFound(SettingsIndex.entries(a).single { it.wholePage && it.page == SettingsPage.DICTIONARY })
        a.open(SettingsPage.LEARNED_WORDS)
        idle()
        back(a)
        assertTrue(app.getString(R.string.dict_forget_button) in texts(a))
        back(a)
        assertEquals("autocorrect", field(a).text.toString())
    }

    @Test
    fun `the number of results is read out, and one line says when there are none`() = home { a ->
        type(a, "buzz")
        val n = found("buzz").size
        val count = views(a).filterIsInstance<TextView>().single { it.text.toString() == app.resources.getQuantityString(R.plurals.search_found, n, n) }
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, count.accessibilityLiveRegion)
        type(a, "xylophone")
        assertEquals(app.getString(R.string.search_nothing), count.text.toString())
        assertTrue(count.isShown)
    }

    @Test
    fun `the cross empties the field and brings the list back`() = home { a ->
        val cross = descendants(a.window.decorView).single { it.contentDescription == app.getString(R.string.search_clear) }
        assertFalse(cross.isVisible)
        type(a, "buzz")
        cross.performClick()
        idle()
        assertTrue(app.getString(R.string.home_restore_button) in texts(a))
    }

    @Test
    fun `what is typed is not learned, kept or logged`() {
        FirstRunHelp.step(app).markShown()
        val saved = Bundle()
        Robolectric.buildActivity(SettingsActivity::class.java).use { c ->
            val a = c.setup().get()
            idle()
            type(a, "secretword")
            assertTrue(field(a).imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
            c.saveInstanceState(saved)
        }
        val parcel = android.os.Parcel.obtain()
        parcel.writeBundle(saved)
        val bytes = parcel.marshall()
        parcel.recycle()
        assertFalse("saved with the screen", "secretword" in String(bytes, Charsets.UTF_16LE) || "secretword" in String(bytes.drop(1).toByteArray(), Charsets.UTF_16LE) || "secretword" in String(bytes))
        val kept = app.dataDir.walkTopDown().filter { it.isFile && "secretword" in it.readText() }.toList()
        assertEquals("written to a file", emptyList<java.io.File>(), kept)
    }

    @Test
    fun `turning the phone keeps the word and its results`() {
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java).use { c ->
            c.setup(); idle()
            type(c.get(), "buzz")
            c.recreate(); idle()
            assertEquals("buzz", field(c.get()).text.toString())
        }
    }
}
