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
import com.github.dm17ryk.smartaikeyboard.translate.AiTranslator
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.translate.Translator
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
        assertNull("the field cannot be read", tools.reportable(null))

        tools.fieldChanged()
        assertNull(tools.reportable("This is a test"))
    }

    @Test
    fun `a one-tap fix in incognito has no text to report`() {
        val host = ToolHost(remembers = false)
        val tools = QuickFixController(context, host, FakeEngine("This is a test"))
        tools.tap(Tool.PUNCTUATION, "en")
        host.remembers = true
        assertNull(tools.reportable("This is a test")!!.text)
    }

    @Test
    fun `an undo or redo of the field takes the report away, whatever the field then holds`() {
        val tools = QuickFixController(context, ToolHost(), FakeEngine("This is a test"))
        tools.tap(Tool.FIX_ERRORS, "en")
        tools.historyMoved()
        assertNull(tools.reportable("This is a test"))
    }

    // ---- Draw me

    @Test
    fun `Draw me reports the emoji the AI model chose, not the words typed`() {
        val host = ArtHost()
        val panel = PictureArtPanelController(context, host) { FakePicker("\uD83C\uDF39") }
        panel.draw("draw me a zzyzx", typed = true, app = "com.example.notes", remember = true, useModel = true)
        report(panel.view)
        assertEquals("Draw me", host.reports.single().tool)
        assertEquals("\uD83C\uDF39", host.reports.single().text)

        panel.stopRemembering() // incognito switched on
        report(panel.view)
        assertNull(host.reports.last().text)
    }

    @Test
    fun `a drawing of our own word table, of the emoji hints or of a typed emoji is no AI result`() {
        val host = ArtHost(hint = "\uD83C\uDF39")
        val panel = PictureArtPanelController(context, host) { FakePicker("\uD83D\uDC31") }
        for (request in listOf("draw me a rose", "draw me a zzyzx", "\uD83C\uDF39")) {
            panel.draw(request, typed = true, app = null, remember = true, useModel = true)
            assertTrue("nothing drawn for $request", descendants(panel.view).any { it.contentDescription == "Copy the art" && it.isEnabled })
            assertFalse(request, offered(panel.view))
        }
    }

    // ---- Translate

    @Test
    fun `Translate reports the AI model's answer under its language, and nothing while it writes`() {
        val host = TranslateHost()
        val ai = FakeTranslator()
        val panel = translate(host, ai)
        assertEquals("Ths is a tset", ai.text)
        ai.listener!!.onPiece("Это те")
        assertFalse("offered while the model writes", offered(panel.view))

        ai.listener!!.onDone("Это тест", "AI")
        report(panel.view)
        assertEquals("Translate (in Russian)", host.reports.single().tool)
        assertEquals("Это тест", host.reports.single().text)
    }

    @Test
    fun `a translation that ended in incognito has no text to report`() {
        val host = TranslateHost()
        val ai = FakeTranslator()
        val panel = translate(host, ai)
        host.remembers = false
        ai.listener!!.onDone("Это тест", "AI")
        host.remembers = true
        report(panel.view)
        assertNull(host.reports.single().text)
    }

    @Test
    fun `an exact encoder's answer is no AI result`() {
        val panel = translate(TranslateHost(), FakeTranslator(), to = "x-morse")
        assertTrue(descendants(panel.view).any { it.contentDescription == "Copy the translation" && it.isEnabled })
        assertFalse(offered(panel.view))
    }
    // ---- helpers

    private fun open(host: PanelHost, engine: FakeEngine): StylePanelController {
        context.getSharedPreferences(StylePanelController.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(StylePanelController.OWN_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        return StylePanelController(context, host, engine).also { it.open(listOf("en")) }
    }

    /** The Translate panel opened on the field's text, from English into [to], on the AI model. */
    private fun translate(host: TranslateHost, ai: FakeTranslator, to: String = "ru"): TranslatePanelController {
        context.getSharedPreferences(TranslatePanelController.PREFS, Context.MODE_PRIVATE).edit().clear()
            .putString(TranslatePanelController.KEY_PAIR, TranslateLogic.format(TranslateLogic.LangPair("en", to)))
            .putString(TranslatePanelController.KEY_ENGINE, TranslateLogic.Engine.AI.name).commit()
        return TranslatePanelController(context, host, ai).also { it.open(listOf("en")) }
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
    internal class FakeEngine(private val answer: String? = null) : StyleEngine {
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

    /** [TEXT], the cursor at its end but while a selection set is there (a write selects its place first, #842); the text stays. */
    private class Field(context: Context) : BaseInputConnection(View(context), false) {
        val written = mutableListOf<String>()
        private var selection = TEXT.length..TEXT.length
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = TEXT.substring(0, selection.first).takeLast(n)
        override fun getSelectedText(flags: Int): CharSequence? = TEXT.substring(selection.first, selection.last).ifEmpty { null }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = TEXT.substring(selection.last).take(n)
        override fun setSelection(start: Int, end: Int): Boolean {
            selection = minOf(start, end)..maxOf(start, end)
            return true
        }
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            written += text.toString()
            selection = TEXT.length..TEXT.length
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

    /** The model that picks an emoji for Draw me: [emoji], at once. */
    private class FakePicker(private val emoji: String) : EmojiPicker {
        override fun ready() = true
        override fun ask(query: String, listener: DrawMeModel.Listener) = listener.onEmoji(emoji)
        override fun cancel() = Unit
        override fun keyboardHidden() = Unit
        override fun close() = Unit
    }

    /** The AI translator: the test ends the run through [listener]. */
    private class FakeTranslator : AiTranslator {
        var text = ""
        var listener: Translator.Listener? = null
        override fun ready() = true
        override fun translate(from: String?, to: String, text: String, listener: Translator.Listener) {
            this.text = text
            this.listener = listener
        }
        override fun cancel() = Unit
        override fun keyboardHidden() = Unit
        override fun close() = Unit
    }

    private inner class TranslateHost(override var remembers: Boolean = true) : TranslatePanelController.Host {
        val reports = mutableListOf<AiResult>()
        override val inputConnection: InputConnection = Field(context)
        override val selStart = TEXT.length
        override val selEnd = TEXT.length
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

    private inner class ArtHost(private val hint: String? = null) : PictureArtPanelController.Host {
        val reports = mutableListOf<AiResult>()
        override val inputConnection: InputConnection = Field(context)
        override fun finishWord() = Unit
        override fun pickPicture() = Unit
        override fun emojiHint(word: String): String? = hint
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
