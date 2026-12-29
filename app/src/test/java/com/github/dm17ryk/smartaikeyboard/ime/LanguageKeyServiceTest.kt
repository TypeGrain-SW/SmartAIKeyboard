package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The running keyboard goes by the languages that are on, their order and layouts (#476 step 5). */
@RunWith(RobolectricTestRunner::class)
class LanguageKeyServiceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val languages = KeyboardLanguages(ctx)
    private lateinit var keyboard: KeyboardHarness

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) keyboard.close()
        ctx.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `with nothing stored the language key goes through the languages as before`() {
        start("en")
        assertEquals(listOf("he", "ru", "en"), List(3) { press(SpecialKey.LANG_NEXT) })
        assertEquals(listOf("ru", "he", "en"), List(3) { press(SpecialKey.LANG_PREV) })
        assertEquals(Triple("Русский", "English", "עברית"), peek())
    }

    @Test
    fun `the language key and the names on the space bar follow the user's languages and order`() {
        languages.setOrder(listOf("ru", "en", "he"))
        languages.setOn("he", false)
        start("en")
        assertEquals(listOf("ru", "en"), List(2) { press(SpecialKey.LANG_NEXT) })
        assertEquals(Triple("Русский", "English", "Русский"), peek())
    }

    @Test
    fun `with one language the key stays on it`() {
        languages.setOn("he", false)
        languages.setOn("ru", false)
        start("en")
        assertEquals("en", press(SpecialKey.LANG_NEXT))
        assertEquals("en", press(SpecialKey.LANG_PREV))
    }

    @Test
    fun `a change in the settings reaches a keyboard already made, the next time it shows`() {
        start("en")
        assertEquals("q", firstLetter())
        languages.setLayout("en", "azerty")
        show()
        assertEquals("a", firstLetter())
        assertEquals("en", language())
        languages.setOn("en", false)
        show()
        assertEquals("he", language())
        assertEquals(listOf("ru", "he"), List(2) { press(SpecialKey.LANG_NEXT) })
    }

    @Test
    fun `the corrector knows the keys of the chosen layout`() {
        languages.setLayout("en", "azerty")
        start("en")
        val correctors = own("correctors") as CorrectorRepository
        idleUntil("the English dictionary") { correctors.get("en") != null }
        assertEquals("AZERTY", AZERTY_WORD, correctors.get("en")!!.correct(AZERTY_SLIP).autoCorrection)
        languages.setLayout("en", "qwerty")
        show()
        assertEquals("QWERTY", QWERTY_WORD, correctors.get("en")!!.correct(AZERTY_SLIP).autoCorrection)
    }

    private fun start(language: String) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start(language)
    }

    /** The keyboard shows again on the same field, as after a visit to the settings. */
    private fun show() {
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = "org.example.chat" }
        keyboard.service.onStartInputView(info, true)
        idle()
    }

    /** What the language key does (handleKey leaves without a field to type in, which this keyboard has not). */
    private fun press(key: SpecialKey): String {
        LlmKeyboardService::class.java.getDeclaredMethod("handleLang", Int::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(keyboard.service, if (key == SpecialKey.LANG_PREV) -1 else 1)
        idle()
        return language()
    }

    private fun language(): String =
        LlmKeyboardService::class.java.getDeclaredMethod("currentLangCode").apply { isAccessible = true }.invoke(keyboard.service) as String

    private fun peek() = (own("dyn") as DynamicKeyboardView).langPeekProvider!!.invoke()

    private fun firstLetter(): String = descendants(keyboard.keysContainer).filterIsInstance<TextView>()
        .map { it.text.toString() }.first { it.length == 1 && it[0].isLetter() }.lowercase()

    private fun own(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(keyboard.service)

    private companion object {
        const val AZERTY_SLIP = "wzre"
        const val AZERTY_WORD = "were"
        const val QWERTY_WORD = "ware"
    }
}
