package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.ClipData
import android.content.ClipboardManager
import android.inputmethodservice.InputMethodService
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UndoMenuScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    @Test fun single() = toolbar(false)
    @Test fun badge() = toolbar(true)

    private fun toolbar(redo: Boolean) {
        applyScreen(Device.PHONE, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            keyboard.toolbar.setUndoRedo(canUndo = true, canRedo = redo)
            idle()
            val name = if (redo) "badge" else "single"
            keyboard.toolbar.captureRoboImage("keyboard/undo_menu/$name.png", screenshotOptions)
        }
    }

    @Test fun selection() = menu("ru", Look.DARK, "selection_ru_dark", "Добрый вечер", true)
    @Test fun word() = menu("en", Look.LIGHT, "word_en_light", "evening")
    @Test fun rtl() = menu("he", Look.RTL, "word_he_rtl", "ערב")

    private fun menu(language: String, look: Look, name: String, text: String, select: Boolean = false) {
        applyScreen(Device.PHONE, look)
        if (language == "ru") RuntimeEnvironment.setQualifiers("+ru")
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            val editor = EditText(keyboard.window).apply {
                setText(text)
                setSelection(if (select) 0 else text.length, text.length)
            }
            InputMethodService::class.java.getDeclaredField("mStartedInputConnection").apply {
                isAccessible = true
                set(keyboard.service, editor.onCreateInputConnection(EditorInfo()))
            }
            keyboard.service.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("", text))
            idle()
            val undo = keyboard.toolbar.run { getChildAt(childCount - 1) }
            assertTrue(undo.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            idle()
            keyboard.capturePopup(undo, "keyboard/undo_menu/$name")
        }
    }
}
