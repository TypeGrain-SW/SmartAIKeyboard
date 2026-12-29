package com.github.dm17ryk.smartaikeyboard.ime

import android.app.Application
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The Translate and Fix & style panels outlive the input view, but not the phone's language (#185): opened
 * again after the language changed, while the keyboard's service lives on, they are in the new one.
 */
@RunWith(RobolectricTestRunner::class)
class PanelLanguageServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var keyboard: KeyboardHarness? = null

    @After
    fun tearDown() {
        keyboard?.close()
    }

    @Test
    fun `both panels follow the phone's language, and stay as they are while it stays`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        val harness = KeyboardHarness(Look.LIGHT).also { keyboard = it }
        harness.start("en")
        // What InputMethodService.doStartInput sets: the harness has no system to do it.
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        InputMethodService::class.java.getDeclaredField("mInputEditorInfo").apply { isAccessible = true }.set(harness.service, info)
        for ((open, panel) in listOf("openTranslate" to "translatePanel", "openStyle" to "stylePanel")) {
            val english = opened(harness, open, panel)
            assertTrue(labels(english).contains(insertLabel(panel)))

            harness.service.onCreateInputView()
            idle()
            assertSame("$panel was built again in the same language", english, opened(harness, open, panel))

            val before = insertLabel(panel)
            RuntimeEnvironment.setQualifiers("+ru")
            harness.service.onCreateInputView()
            idle()
            val russian = opened(harness, open, panel)
            assertNotSame(english, russian)
            assertTrue("$panel: ${labels(russian)}", labels(russian).contains(insertLabel(panel)))
            assertEquals("$panel kept an English label", false, labels(russian).contains(before))

            RuntimeEnvironment.setQualifiers("+en")
            harness.service.onCreateInputView()
            idle()
        }
    }

    private fun insertLabel(panel: String) = app.getString(if (panel == "stylePanel") R.string.style_insert else R.string.translate_use)

    private fun opened(harness: KeyboardHarness, open: String, panel: String): Any {
        LlmKeyboardService::class.java.declaredMethods.first { it.name == open && it.parameterCount == 0 }
            .apply { isAccessible = true }.invoke(harness.service)
        idle()
        return LlmKeyboardService::class.java.getDeclaredField(panel).apply { isAccessible = true }.get(harness.service)!!
    }

    private fun labels(controller: Any): List<String> {
        val view = controller.javaClass.getDeclaredField("view").apply { isAccessible = true }.get(controller) as android.view.View
        return descendants(view).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    }
}
