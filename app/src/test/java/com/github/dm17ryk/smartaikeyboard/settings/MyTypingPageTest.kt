package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog

/** The page My typing (#1179): empty, with numbers, with learning off, and its Delete. */
@RunWith(RobolectricTestRunner::class)
class MyTypingPageTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val place = TouchPlace("en", "qwerty", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), cased = true, tablet = false, sideways = false)

    private fun type(presses: Int, misses: Int, at: TouchPlace = place) {
        val counts = TypingCounts.of(app)
        var t = 0L
        repeat(presses) {
            t += 250
            counts.press(at, "et"[it % 2], Touch(0f, 0f), t)
        }
        repeat(misses) { counts.word(counts.mark(at), "rnd", "end", true) }
    }

    private fun withPage(check: (SettingsActivity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { c ->
            val a = c.setup().get()
            settle()
            check(a)
        }
    }

    private fun settle() {
        idle()
        TypingCounts.of(app).await()
        idle()
    }

    private fun texts(a: SettingsActivity) = descendants(a.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
    private fun delete(a: SettingsActivity) = descendants(a.window.decorView).filterIsInstance<Button>().single { it.text.toString() == a.getString(R.string.my_typing_delete) }

    @Test
    fun `with no presses it says so, and there is nothing to delete`() = withPage { a ->
        assertTrue(a.getString(R.string.my_typing_empty) in texts(a))
        assertFalse(delete(a).isEnabled)
    }

    @Test
    fun `with too few presses it gives no number`() {
        type(150, 5)
        withPage { a ->
            val texts = texts(a)
            assertTrue(a.getString(R.string.my_typing_empty) in texts)
            assertTrue(texts.none { '%' in it })
            assertTrue(delete(a).isEnabled)
        }
    }

    @Test
    fun `it names the key missed and the way, for the eye and for a screen reader`() {
        type(400, 10)
        withPage { a ->
            val line = a.getString(R.string.my_typing_key, "e", "10", "210", "r", a.getString(R.string.my_typing_right))
            assertTrue(texts(a).toString(), line in texts(a))
            val map = descendants(a.window.decorView).filterIsInstance<LayoutPreview>().single()
            assertTrue(map.contentDescription.contains(line))
            assertTrue(a.getString(R.string.my_typing_words, "10", "10") in texts(a))
            assertTrue(a.getString(R.string.my_typing_speed, "200", "300") in texts(a))
        }
    }

    @Test
    fun `with learning off it says that nothing new is counted`() {
        TypingPrefs(app).learnFromTyping = false
        withPage { a -> assertTrue(a.getString(R.string.my_typing_learning_off) in texts(a)) }
    }

    @Test
    fun `delete asks first, then the numbers are gone`() {
        type(400, 10)
        withPage { a ->
            delete(a).performClick()
            idle()
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            settle()
            settle()
            assertTrue(a.getString(R.string.my_typing_empty) in texts(a))
            assertEquals(false, delete(a).isEnabled)
        }
    }

    private fun labels(a: SettingsActivity) = descendants(a.window.decorView).filterIsInstance<LayoutPreview>().single().let { map ->
        (LayoutPreview::class.java.getDeclaredField("marked").apply { isAccessible = true }.get(map) as List<*>).flatMap { it as List<*> }.joinToString("")
    }

    @Test
    fun `the keys have the letters the keyboard draws - small ones, or capitals by the setting of the keys' look`() {
        type(400, 10)
        withPage { a -> assertEquals("qwertyuiopasdfghjklzxcvbnm", labels(a)) }
        StylePrefs.save(app, StylePrefs.load(app).copy(uppercaseLegends = true))
        withPage { a -> assertEquals("QWERTYUIOPASDFGHJKLZXCVBNM", labels(a)) }
    }

    @Test
    fun `letters without capitals on the keyboard have none on the page`() {
        val ka = TouchPlace("ka", "georgian-qwerty", listOf("ქწერტყუიოპ", "ასდფგჰჯკლ", "ზხცვბნმ"), cased = false, tablet = false, sideways = false)
        StylePrefs.save(app, StylePrefs.load(app).copy(uppercaseLegends = true))
        var t = 0L
        repeat(400) { t += 250; TypingCounts.of(app).press(ka, "ქწ"[it % 2], Touch(0f, 0f), t) }
        withPage { a -> assertEquals(ka.rows.joinToString(""), labels(a)) }
    }
}
