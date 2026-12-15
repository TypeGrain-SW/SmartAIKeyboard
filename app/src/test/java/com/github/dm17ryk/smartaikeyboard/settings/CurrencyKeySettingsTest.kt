package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.button.MaterialButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Settings > Typing > Currency key (#41): Automatic at first, each keyboard language with the sign it
 * picks; One sign keeps a sign for every language, and Automatic again forgets it. The 123 page has one
 * currency key, and the phone's locale data gives each language a country.
 */
@RunWith(RobolectricTestRunner::class)
class CurrencyKeySettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `automatic at first, one sign keeps the sign picked, automatic again forgets it`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            fun button(text: String) = descendants(activity.window.decorView).filterIsInstance<MaterialButton>().single { it.text == text }
            fun texts() = descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
            val automatic = button(activity.getString(R.string.currency_key_automatic))
            val oneSign = button(activity.getString(R.string.currency_key_fixed))
            val euro = button("€")

            assertTrue("automatic at first", automatic.isChecked)
            assertNull(TypingPrefs(app).currencyKey)
            assertFalse("the signs are hidden while automatic", euro.isShown)
            // The note names each keyboard language with the sign it picks on this (en-US) phone.
            val note = texts().single { it.startsWith(activity.getString(R.string.currency_key_automatic_note, "").substringBefore(":")) }
            for ((name, sign) in listOf("English" to "$", "Русский" to "₽", "עברית" to "₪")) {
                assertTrue("$name $sign in \"$note\"", note.contains(Regex("$name\\W* \\Q$sign\\E")))
            }

            oneSign.performClick()
            idle()
            assertTrue("the signs show", euro.isShown)
            assertEquals("the sign shown picked is kept: the phone's own, the dollar", "$", TypingPrefs(app).currencyKey)
            assertTrue(texts().contains(activity.getString(R.string.currency_key_fixed_note)))

            euro.performClick()
            idle()
            assertEquals("€", TypingPrefs(app).currencyKey)

            automatic.performClick()
            idle()
            assertNull("automatic again", TypingPrefs(app).currencyKey)
            assertEquals(View.GONE, (euro.parent as View).visibility)
        }
        idle()
    }

    @Test
    fun `a page opened with a sign kept shows it picked`() {
        FirstRunHelp.step(app).markShown()
        TypingPrefs(app).currencyKey = "₪"
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val buttons = descendants(activity.window.decorView).filterIsInstance<MaterialButton>().toList()
            assertTrue(buttons.single { it.text == activity.getString(R.string.currency_key_fixed) }.isChecked)
            val shekel = buttons.single { it.text == "₪" }
            assertTrue(shekel.isShown && shekel.isChecked)
        }
        idle()
    }

    @Test
    fun `the setting keeps only the signs it offers, anything else is automatic`() {
        val prefs = TypingPrefs(app)
        assertNull("automatic by default", prefs.currencyKey)
        for (sign in CurrencyKey.CHOICES) {
            prefs.currencyKey = sign
            assertEquals(sign, prefs.currencyKey)
        }
        prefs.currencyKey = null
        assertNull(prefs.currencyKey)
        app.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().putString(TypingPrefs.KEY_CURRENCY_KEY, "₴").commit()
        assertNull("a sign this version does not offer", prefs.currencyKey)
    }

    @Test
    fun `the phone's locale data gives each language its country`() {
        assertEquals("RU", CurrencyKey.likelyCountry("ru"))
        assertEquals("IL", CurrencyKey.likelyCountry("he"))
        assertEquals("US", CurrencyKey.likelyCountry("en"))
        assertEquals("JP", CurrencyKey.likelyCountry("ja"))
        // On this (en-US) phone each language gets its own sign, not the fallback by accident.
        assertEquals("$", CurrencyKey.sign(app, null, "en"))
        assertEquals("₽", CurrencyKey.sign(app, null, "ru"))
        assertEquals("₪", CurrencyKey.sign(app, null, "he"))
        // Every language the keyboard has, now and later, gets one sign the key can show.
        for (language in KeyboardLanguage.all(app)) {
            val sign = CurrencyKey.sign(app, null, language.code)
            assertEquals("${language.code}: \"$sign\" is one sign", 1, sign.codePointCount(0, sign.length))
        }
    }

    @Test
    fun `the 123 page has one currency key, and every sign stays on its long press`() {
        val digits = KeyboardLoader.load(app, R.xml.digits)
        val currency = digits.rows.flatMap { it.keys }.filter { it.currency }
        assertEquals(1, currency.size)
        val key = currency.single()
        for (sign in CurrencyKey.CHOICES) {
            val shown = CurrencyKey.applyTo(digits, sign).rows.flatMap { it.keys }.single { it.currency }
            assertEquals(sign, shown.label)
            assertEquals(sign, shown.options.first())
            assertTrue("$sign: every sign kept", shown.options.containsAll(listOf(key.label) + key.options))
        }
    }
}
