package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchTable
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Which fields count for My typing (#1179), typed through the keyboard: only those it learns in. */
@RunWith(RobolectricTestRunner::class)
class TypingCountsServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var counts: TypingCounts

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("ru")
        service = keyboard.service
        counts = TypingCounts.of(service)
    }

    @After
    fun tearDown() = keyboard.close()

    private fun open(inputType: Int = InputType.TYPE_CLASS_TEXT, imeOptions: Int = 0) {
        val field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply { this.inputType = inputType; this.imeOptions = imeOptions }
        val connection = object : BaseInputConnection(field, true) { override fun getEditable() = field.text }
        serviceField("mStartedInputConnection", connection)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
        idleUntil("the Russian dictionary") {
            val f = LlmKeyboardService::class.java.getDeclaredField("correctors").apply { isAccessible = true }
            (f.get(service) as CorrectorRepository).get("ru") != null
        }
    }

    private fun type(text: String) {
        for (c in text) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            val event = if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
            else DynamicKeyboardView.KeyEvent(text = c.toString(), touch = Touch(0.1f, 0f), upAt = SystemClock.uptimeMillis())
            val m = LlmKeyboardService::class.java.declaredMethods.first { it.name == "timedKey" && it.parameterCount == 1 }
            m.isAccessible = true
            m.invoke(service, event)
            idle()
        }
    }

    private fun tables(): List<TouchTable> {
        var all: Map<String, List<TouchTable>>? = null
        val done = CountDownLatch(1)
        counts.read { all = it; done.countDown() }
        assertTrue(done.await(20, TimeUnit.SECONDS))
        return all!!.values.flatten()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    @Test
    fun `an ordinary field counts its presses, capitals too`() {
        open()
        type("Дом ")
        val t = tables().single()
        assertEquals("ru", t.place.lang)
        assertEquals(setOf('д', 'о', 'м'), t.keys.keys)
        assertEquals(1.0, t.spaces, 0.0)
        assertEquals(false, t.place.sideways)
    }

    @Test
    fun `password, e-mail, web address and private fields count nothing`() {
        val text = InputType.TYPE_CLASS_TEXT
        for (variation in listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
        )) {
            open(text or variation)
            type("дом ")
            assertTrue("variation $variation", tables().isEmpty())
        }
        open(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        type("дом ")
        assertTrue(tables().isEmpty())
    }

    @Test
    fun `incognito counts nothing, also later in the same field`() {
        val prefs = TypingPrefs(service)
        prefs.incognito = true
        open()
        type("дом ")
        prefs.incognito = false
        idle()
        type("дом ")
        assertTrue(tables().isEmpty())
    }

    @Test
    fun `nothing is counted with learning off`() {
        TypingPrefs(service).learnFromTyping = false
        open()
        type("дом ")
        assertTrue(tables().isEmpty())
    }

    @Test
    fun `forget everything learned deletes the counts`() {
        open()
        type("дом ")
        assertTrue(tables().isNotEmpty())
        val done = CountDownLatch(1)
        PersonalData.of(service).forgetAll { done.countDown() }
        assertTrue(done.await(30, TimeUnit.SECONDS))
        assertTrue(tables().isEmpty())
    }
}