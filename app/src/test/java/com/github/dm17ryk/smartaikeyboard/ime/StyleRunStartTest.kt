package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A run that ends before it starts (#289 review): when the model process cannot be reached, the
 * runner reports the error inside its start, before it returns. The one-tap tool and the Fix & style
 * panel must then end not running, with the error shown, and never be marked running again.
 */
@RunWith(RobolectricTestRunner::class)
class StyleRunStartTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun toolEndsWhenTheRunFailsInsideItsStart() {
        val host = ToolHost(TEXT)
        val tools = QuickFixController(context, host, FakeEngine(fail = ERROR))

        tools.tap(Tool.FIX_ERRORS, "en")

        assertNull("the tool still runs", tools.running)
        assertNull("the button is still highlighted", host.runningLog.last())
        assertEquals(context.getString(R.string.quick_fix_failed), host.notice)
        assertEquals("the whole message is not read out", ERROR, host.description)
    }

    @Test
    fun toolEndsWhenThePhoneIsTooHotToStart() {
        val host = ToolHost(TEXT)
        val tools = QuickFixController(context, host, FakeEngine(hot = true))

        tools.tap(Tool.PUNCTUATION, "en")

        assertNull("the tool still runs", tools.running)
        assertNull("the button is still highlighted", host.runningLog.last())
        assertEquals(context.getString(R.string.quick_fix_hot), host.notice)
        assertEquals("the whole message is not read out", ThermalPolicy.HOT_MESSAGE, host.description)
    }

    @Test
    fun panelEndsWhenTheRunFailsInsideItsStart() {
        val panel = StylePanelController(context, PanelHost(TEXT), FakeEngine(fail = ERROR))
        panel.open(listOf("en"))

        panel.view.onAction()

        assertFalse("the panel still runs", panel.running)
        val texts = descendants(panel.view).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue("the error is not shown: $texts", ERROR in texts)
        assertFalse("the main button still says Stop: $texts", "Stop" in texts)
    }

    @Test
    fun panelEndsWhenThePhoneIsTooHotToStart() {
        val panel = StylePanelController(context, PanelHost(TEXT), FakeEngine(hot = true))
        panel.open(listOf("en"))

        panel.view.onAction()

        assertFalse("the panel still runs", panel.running)
        val texts = descendants(panel.view).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue("the heat note is not shown: $texts", ThermalPolicy.HOT_MESSAGE in texts)
        assertTrue("the text is not shown again: $texts", TEXT in texts)
    }

    /** TalkBack reads the "too long" notice with its number, not "%1\$d". */
    @Test
    fun tooLongNoticeIsReadWithItsLimit() {
        val host = ToolHost("a".repeat(RewriteEdit.MAX_CHARS + 10))
        val tools = QuickFixController(context, host, FakeEngine())

        tools.tap(Tool.FIX_ERRORS, "en")

        val expected = context.getString(R.string.quick_fix_too_long, RewriteEdit.MAX_CHARS)
        assertEquals(expected, host.notice)
        assertEquals(expected, host.description)
        assertTrue(host.description.orEmpty().contains(RewriteEdit.MAX_CHARS.toString()))
        assertFalse(host.description.orEmpty().contains("%"))
    }

    /**
     * #290 review: an answer cut off at its length limit (a warm phone's 256 tokens) leaves the text as
     * it was, and the notice says it was too long to fix in one go.
     */
    @Test
    fun toolLeavesTheTextWhenTheAnswerIsCutOff() {
        val host = ToolHost(TEXT)
        val tools = QuickFixController(context, host, FakeEngine(answer = "This is", cutOff = true))

        tools.tap(Tool.FIX_ERRORS, "en")

        assertNull("the tool still runs", tools.running)
        assertEquals("the text was replaced", emptyList<String>(), host.field.written)
        assertEquals(context.getString(R.string.quick_fix_cut_off), host.notice)
    }

    /** The same answer, whole: it replaces the text, and the notice offers Undo. */
    @Test
    fun toolReplacesTheTextWithAWholeAnswer() {
        val host = ToolHost(TEXT)
        val tools = QuickFixController(context, host, FakeEngine(answer = "This is a test", cutOff = false))

        tools.tap(Tool.FIX_ERRORS, "en")

        assertEquals(listOf("This is a test"), host.field.written)
        assertEquals(context.getString(R.string.quick_fix_done), host.notice)
    }

    /**
     * A model run that fails inside [start] ([fail]), that a hot phone refuses ([hot]), or that writes
     * [answer] and ends at once, [cutOff] at its length limit or not.
     */
    private class FakeEngine(
        private val fail: String? = null,
        private val hot: Boolean = false,
        private val answer: String? = null,
        private val cutOff: Boolean = false,
    ) : StyleEngine {
        override val model = ModelEntry.DEFAULT
        override val modelReady = true
        private var generation = 0

        override fun isCurrent(run: Int) = run == generation

        override fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String?): Int? {
            val run = ++generation
            if (hot) return null
            // As LlmClient does when the model process died before the request reached it.
            fail?.let { listener.onError(it) }
            answer?.let {
                listener.onPiece(it)
                listener.onDone(null, false, cutOff)
            }
            return run
        }

        override fun startOwn(instruction: String, into: String?, text: String, listener: LlmClient.Listener): Int? =
            start(Style.DEFAULT, into, text, listener, null)

        override fun stop() {
            generation++
        }

        override fun status(callback: (LlmClient.Status) -> Unit) = Unit
        override fun keyboardHidden() = Unit
        override fun destroy() = Unit
    }

    /**
     * A field holding [text], with the cursor at its end but while a selection set is there (a write selects
     * its place first, #842); [written] is what was committed into it, the text itself stays.
     */
    private class Field(context: Context, private val text: String) : BaseInputConnection(View(context), false) {
        val written = mutableListOf<String>()
        private var selection = text.length..text.length
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = text.substring(0, selection.first).takeLast(n)
        override fun getSelectedText(flags: Int): CharSequence? = text.substring(selection.first, selection.last).ifEmpty { null }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = text.substring(selection.last).take(n)
        override fun setSelection(start: Int, end: Int): Boolean {
            selection = minOf(start, end)..maxOf(start, end)
            return true
        }
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            written += text.toString()
            selection = this.text.length..this.text.length
            return true
        }
    }

    private inner class ToolHost(text: String) : QuickFixController.Host {
        val field = Field(context, text)
        override val inputConnection: InputConnection = field
        override val selStart = text.length
        override val selEnd = text.length
        override val multiLine = false
        val runningLog = mutableListOf<Tool?>()
        var notice: String? = null
        var description: String? = null

        override fun finishWord() = Unit
        override fun openAiSettings() = Unit

        override fun showNotice(text: String?, description: String?) {
            notice = text
            this.description = description
        }

        override fun runningChanged(tool: Tool?) {
            runningLog += tool
        }

        override val remembers = true
    }

    private inner class PanelHost(text: String) : StylePanelController.Host {
        override val inputConnection: InputConnection = Field(context, text)
        override val selStart = text.length
        override val selEnd = text.length
        override val multiLine = false
        override val remembers = true

        override fun finishWord() = Unit
        override fun openAiSettings() = Unit
        override fun feedback(v: View) = Unit
        override fun close() = Unit
        override fun startTyping() = Unit
        override fun stopTyping() = Unit
        override fun report(result: AiResult) = Unit
    }

    private companion object {
        const val TEXT = "Ths is a tset"
        const val ERROR = "The model process stopped"
    }
}
