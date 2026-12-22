package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** "Report this result" on the keyboard (#676): when it is there, and what it hands to the form. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Draw me draws the emoji for real
class AiReportButtonTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val action = context.getString(R.string.ai_report_action)

    // ---- Fix & style

    @Test
    fun `Fix and style offers it only while a whole answer is on screen`() {
        val host = PanelHost()
        val engine = FakeEngine()
        val panel = open(host, engine)
        assertFalse(offered(panel.view))

        panel.view.onAction()
        engine.piece("Half an ans")
        assertFalse("offered while the model writes", offered(panel.view))

        engine.done()
        assertTrue(offered(panel.view))
        assertTrue("the tap alone reports", host.reports.isEmpty())
    }

    @Test
    fun `it hands over the style and the answer, never the text it was made from`() {
        val host = PanelHost()
        val panel = open(host, FakeEngine("Arr!"))
        pick(panel, StyleMenu.Row.Item(Style.PIRATE))
        panel.view.onAction()
        report(panel.view)

        val result = host.reports.single()
        assertEquals("Fix & style (Pirate)", result.tool)
        assertEquals("Arr!", result.text)
        assertTrue("the field was changed", host.field.written.isEmpty())
    }

    @Test
    fun `an own instruction is named without its words`() {
        val host = PanelHost()
        val panel = open(host, FakeEngine("Short."))
        pick(panel, StyleMenu.Row.Own)
        "tell my boss".forEach { panel.type(it.toString()) }
        panel.doneTyping()
        report(panel.view)

        assertEquals("Fix & style (Your own)", host.reports.single().tool)
        assertEquals("Short.", host.reports.single().text)
    }

    @Test
    fun `in incognito or a private field the report has no text, also when it was on only for a while`() {
        val private = PanelHost(remembers = false)
        val panel = open(private, FakeEngine("Fixed."))
        panel.view.onAction()
        report(panel.view)
        private.remembers = true // incognito off again, the same answer on screen
        report(panel.view)
        assertEquals(listOf(null, null), private.reports.map { it.text })

        val later = PanelHost()
        val second = open(later, FakeEngine("Fixed."))
        second.view.onAction()
        later.remembers = false
        report(second.view)
        assertNull(later.reports.single().text)
    }

    // ---- the one-tap fixes

    @Test
    fun `a one-tap fix can be reported while the field holds it`() {
        val host = ToolHost()
        val tools = QuickFixController(context, host, FakeEngine("This is a test"))
        assertNull(tools.reportable(TEXT))

        tools.tap(Tool.FIX_ERRORS, "en")
        assertEquals("Fix errors", tools.reportable("This is a test")!!.tool)
        assertEquals("This is a test", tools.reportable("So. This is a test!")!!.text)
        assertNull("the fix is gone from the field", tools.reportable("Something else"))

        tools.fieldChanged()
        assertNull(tools.reportable("This is a test"))
    }

    @Test
    fun `a one-tap fix in incognito has no text to report`() {
        val host = ToolHost(remembers = false)
        val tools = QuickFixController(context, host, FakeEngine("This is a test"))
        tools.tap(Tool.PUNCTUATION, "en")
        host.remembers = true
        assertNull(tools.reportable(null)!!.text)
    }

    // ---- Draw me

    @Test
    fun `Draw me reports the emoji it chose, not the words typed, and nothing for a typed emoji`() {
        val host = ArtHost()
        val panel = PictureArtPanelController(context, host)
        panel.draw("draw me a rose", typed = true, app = "com.example.notes", remember = true, useModel = false)
        report(panel.view)
        assertEquals("Draw me", host.reports.single().tool)
        assertFalse(host.reports.single().text!!.contains("rose"))

        panel.stopRemembering() // incognito switched on
        report(panel.view)
        assertNull(host.reports.last().text)

        panel.draw("🌹", typed = true, app = null, remember = true, useModel = false)
        assertFalse(offered(panel.view))
    }

    // ---- helpers

    private fun open(host: PanelHost, engine: FakeEngine): StylePanelController {
        context.getSharedPreferences(StylePanelController.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(StylePanelController.OWN_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        return StylePanelController(context, host, engine).also { it.open(listOf("en")) }
    }

    private fun pick(panel: StylePanelController, row: StyleMenu.Row) {
        panel.view.onMenuButton(StylePanelView.Menu.STYLE)
        panel.view.menu.onPick(StyleMenu.rows().indexOf(row))
    }

    private fun button(view: View) = descendants(view).single { it.contentDescription?.toString() == action }
    private fun offered(view: View) = button(view).visibility == View.VISIBLE
    private fun report(view: View) {
        assertTrue("not offered", offered(view))
        button(view).performClick()
    }

    /** Writes [answer] at once, or what [piece] and [done] say. */
    private class FakeEngine(private val answer: String? = null) : StyleEngine {
        override val model = ModelEntry.DEFAULT
        override val modelReady = true
        private var generation = 0
        private var listener: LlmClient.Listener? = null

        fun piece(text: String) = listener!!.onPiece(text)
        fun done() = listener!!.onDone(null, false, false)

        override fun isCurrent(run: Int) = run == generation

        override fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String?): Int? {
            this.listener = listener
            val run = ++generation
            answer?.let { piece(it); done() }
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

    private class Field(context: Context) : BaseInputConnection(View(context), false) {
        val written = mutableListOf<String>()
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = TEXT.takeLast(n)
        override fun getSelectedText(flags: Int): CharSequence? = null
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            written += text.toString()
            return true
        }
    }

    private inner class PanelHost(override var remembers: Boolean = true) : StylePanelController.Host {
        val reports = mutableListOf<AiResult>()
        val field = Field(context)
        override val inputConnection: InputConnection = field
        override val selStart = TEXT.length
        override val selEnd = TEXT.length
        override val multiLine = false
        override fun finishWord() = Unit
        override fun openAiSettings() = Unit
        override fun feedback(v: View) = Unit
        override fun close() = Unit
        override fun startTyping() = Unit
        override fun stopTyping() = Unit
        override fun report(result: AiResult) {
            reports += result
        }
    }

    private inner class ToolHost(override var remembers: Boolean = true) : QuickFixController.Host {
        override val inputConnection: InputConnection = Field(context)
        override val selStart = TEXT.length
        override val selEnd = TEXT.length
        override val multiLine = false
        override fun finishWord() = Unit
        override fun openAiSettings() = Unit
        override fun showNotice(text: String?, description: String?) = Unit
        override fun runningChanged(tool: Tool?) = Unit
    }

    private inner class ArtHost : PictureArtPanelController.Host {
        val reports = mutableListOf<AiResult>()
        override val inputConnection: InputConnection = Field(context)
        override fun finishWord() = Unit
        override fun pickPicture() = Unit
        override fun emojiHint(word: String): String? = null
        override fun feedback(v: View) = Unit
        override fun setTaller(on: Boolean) = Unit
        override fun close() = Unit
        override fun report(result: AiResult) {
            reports += result
        }
    }

    private companion object {
        const val TEXT = "Ths is a tset"
    }
}
