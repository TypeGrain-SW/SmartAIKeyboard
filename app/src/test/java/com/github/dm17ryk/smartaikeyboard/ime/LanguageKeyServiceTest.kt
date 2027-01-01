package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        if (::keyboard.isInitialized) {
            val loads = own("correctors") as CorrectorRepository
            keyboard.close()
            // A dictionary still loading asks for the packs, and would keep this test's folder of them for the next test.
            for (name in listOf("worker", "background")) assertTrue(name, executor(loads, name).awaitTermination(60, TimeUnit.SECONDS))
        }
        TestPacks.clear(ctx)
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

    // ------------------------------------------------------------------ one page for several languages (#981)

    /** Spanish on QWERTY, after the three bundled languages. */
    private fun spanish() {
        TestPacks.install(ctx, "es")
        assertTrue(languages.setOn("es", true))
        assertTrue(languages.setLayout("es", "qwerty"))
    }

    /** The long press of [key] on the page shown. */
    private fun options(key: String): List<String> {
        val pages = own("languages") as List<*>
        val page = pages[own("currentLangIndex") as Int] as KeyboardLanguage
        return page.spec.letterRows.flatMap { it.keys }.single { it.label == key }.options
    }

    /** The second long-press letter of the key [key] as it is drawn, after the sign in its corner. */
    private fun drawnSecond(key: String): String? = (own("dyn") as DynamicKeyboardView).run {
        assertTrue(showLensOver(key, 1))
        lensForTests.focusedExtra.also { closeLens() }
    }

    @Test
    fun `the language key does not step between languages of one page`() {
        spanish()
        assertEquals("on another page: after those of the next switches (#979)", listOf("he", "ru", "en", "es"), KeyboardLanguage.readyOrder(languages.pages(), 1))
        assertEquals("on this page: each word is read in it too (#980)", listOf("en", "es", "he", "ru"), KeyboardLanguage.readyOrder(languages.pages(), 0))
        start("en")
        assertEquals(listOf("he", "ru", "en"), List(3) { press(SpecialKey.LANG_NEXT) })
        assertEquals(Triple("Русский", "English", "עברית"), peek())
        assertEquals(listOf("/", "ñ"), options("n"))
        assertEquals("the drawn key has Spanish first", "ó", drawnSecond("o"))
        languages.sharedPage = false
        show()
        assertEquals(listOf("he", "ru", "es", "en"), List(4) { press(SpecialKey.LANG_NEXT) })
        assertEquals(listOf("/"), options("n"))
        assertEquals("the accents alone", "ò", drawnSecond("o"))
    }

    @Test
    fun `a field that opens in a language of the page opens on it, in its first language`() {
        spanish()
        start("es")
        assertEquals("en", language())
        languages.setOrder(listOf("ru", "es", "he", "en"))
        show()
        assertEquals("the page goes by the first in the user's order", "es", language())
        assertEquals("Español", peek().second)
    }

    @Test
    fun `a language removed while the keyboard runs takes its letters along`() {
        spanish()
        start("en")
        assertEquals(listOf("/", "ñ"), options("n"))
        assertTrue(LanguagePacks.store(ctx).remove("es"))
        show()
        assertEquals("en", language())
        assertEquals(listOf("/"), options("n"))
        assertEquals("ò", drawnSecond("o"))
    }

    @Test
    fun `the first language of a page turned off leaves the page to the next`() {
        spanish()
        start("ru")
        assertEquals(listOf("en"), List(1) { press(SpecialKey.LANG_NEXT) })
        languages.setOn("en", false)
        show()
        assertEquals("es", language())
        assertEquals("q", firstLetter())
        assertEquals(listOf("he", "ru", "es"), List(3) { press(SpecialKey.LANG_NEXT) })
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

    private fun executor(of: CorrectorRepository, name: String): ExecutorService =
        CorrectorRepository::class.java.getDeclaredField(name).apply { isAccessible = true }.get(of) as ExecutorService

    private companion object {
        const val AZERTY_SLIP = "wzre"
        const val AZERTY_WORD = "were"
        const val QWERTY_WORD = "ware"
    }
}
