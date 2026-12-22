package com.github.dm17ryk.smartaikeyboard.ime

import android.app.Application
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.FeedbackDraft
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** "Report this result" in the held Undo's menu (#676), on the real keyboard: a one-tap fix in a real field. */
@RunWith(RobolectricTestRunner::class)
class AiReportServiceTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val action get() = app.getString(R.string.ai_report_action)
    private lateinit var keyboard: KeyboardHarness
    private lateinit var field: EditText

    @Before
    fun fixInTheField() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        val service = keyboard.service
        field = EditText(keyboard.window).apply { setText(TYPED); setSelection(TYPED.length) }
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            packageName = "org.example.chat"
            initialSelStart = TYPED.length
            initialSelEnd = TYPED.length
        }
        ime("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        ime("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        settle()

        // The service's own host, with a model that answers at once.
        val host = Class.forName("${LlmKeyboardService::class.java.name}\$QuickFixHost").declaredConstructors
            .first { it.parameterCount == 1 }.apply { isAccessible = true }.newInstance(service) as QuickFixController.Host
        LlmKeyboardService::class.java.getDeclaredField("quickFix").apply { isAccessible = true }
            .set(service, QuickFixController(service, host, AiReportButtonTest.FakeEngine(FIXED)))
        assertFalse("offered before any fix", action in menu())
        keyboard.quickFix(Tool.FIX_ERRORS)
        assertEquals(FIXED, field.text.toString())
        service.onUpdateSelection(TYPED.length, TYPED.length, field.selectionStart, field.selectionEnd, -1, -1)
        settle()
    }

    @After
    fun close() {
        keyboard.close()
        FeedbackDraft.leaveReport(FeedbackDraft.report?.result)
    }

    @Test
    fun `its row opens the form with the fix, and sends nothing`() {
        assertEquals(action, menu().last())
        row(action).performClick()
        idle()
        val intent = shadowOf(app as Application).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, intent.component!!.className)
        assertEquals(SettingsPage.FEEDBACK.name, intent.getStringExtra(SettingsActivity.EXTRA_PAGE))
        val report = FeedbackDraft.report!!
        assertEquals("Fix errors", report.result.tool)
        assertEquals(FIXED, report.result.text)
        assertFalse(report.addText)
        assertNull(report.sentText)
    }

    @Test
    fun `after the toolbar's Undo it is gone, also when Redo brings the fix back`() {
        keyboard.toolbar.onUndo()
        settle()
        assertEquals(TYPED, field.text.toString())
        assertFalse(action in menu())
        keyboard.toolbar.onRedo()
        settle()
        assertEquals(FIXED, field.text.toString())
        assertFalse(action in menu())
    }

    /** The rows of the held Undo's menu, just opened. */
    private fun menu(): List<String> {
        keyboard.toolbar.dismissMenu()
        val undo = descendants(keyboard.toolbar).first {
            it.contentDescription?.toString() in listOf(R.string.toolbar_undo_desc, R.string.toolbar_undo_none_desc).map(app::getString)
        }
        assertTrue(undo.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        idle()
        return rows().map { it.text.toString() }
    }

    private fun rows() = descendants(shadowOf(app as Application).latestPopupWindow!!.contentView).filterIsInstance<TextView>().toList()
    private fun row(label: String): View = rows().single { it.text.toString() == label }

    private fun ime(name: String, value: Any) =
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(keyboard.service, value)

    /** The reads the keyboard owes the field after an edit are done. */
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private companion object {
        const val TYPED = "Ths is a tset"
        const val FIXED = "This is a test"
    }
}
