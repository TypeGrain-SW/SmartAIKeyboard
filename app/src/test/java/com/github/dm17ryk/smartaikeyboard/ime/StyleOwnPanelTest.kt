package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The Fix & style panel's own instruction (#328): "Your own" in the style menu, the one-line field typed
 * on the keys, the run with the same text and To language as the styles, and the recent instructions,
 * kept only where the keyboard may remember things.
 */
@RunWith(RobolectricTestRunner::class)
class StyleOwnPanelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = context.getSharedPreferences(StylePanelController.PREFS, Context.MODE_PRIVATE)
    private val ownPrefs get() = context.getSharedPreferences(StylePanelController.OWN_PREFS, Context.MODE_PRIVATE)

    @Before
    fun clean() {
        prefs.edit().clear().commit()
        ownPrefs.edit().clear().commit()
    }

    @Test
    fun yourOwnIsFirstInTheStyleMenuAndOpensTheField() {
        val host = PanelHost()
        val panel = open(host)

        pickOwn(panel)

        assertEquals("✎ ${context.getString(R.string.style_own)}  ▾", styleButton(panel).text.toString())
        // No recent instruction yet: the keys come up at once to type one.
        assertEquals(1, host.typingStarts)
        assertTrue(panel.searching)
        assertTrue(panel.canGoBack)
    }

    @Test
    fun aTypedInstructionRunsOnTheTextAndCanBeInserted() {
        val host = PanelHost()
        val engine = FakeEngine(answer = "Short and polite.")
        val panel = open(host, engine)
        pickOwn(panel)

        "make it shorter".forEach { panel.type(it.toString()) }
        panel.doneTyping()

        assertEquals(1, host.typingStops)
        assertEquals(listOf(Run("make it shorter", null, TEXT)), engine.ownRuns)
        assertTrue(engine.styleRuns.isEmpty())
        assertTrue("the answer is not shown", "Short and polite." in texts(panel))
        // Nothing changes in the field until Insert.
        assertTrue(host.field.written.isEmpty())
        click(panel, "Replace the text with the answer")
        assertEquals(listOf("Short and polite."), host.field.written)
    }

    @Test
    fun theToLanguageGoesWithTheInstruction() {
        val engine = FakeEngine(answer = "Kurz.")
        val panel = open(PanelHost(), engine)
        val german = StylePanelLogic.targets(listOf("en")).indexOfFirst { it.code == "de" }
        panel.view.onMenuButton(StylePanelView.Menu.LANGUAGE)
        panel.view.menu.onPick(german)
        pickOwn(panel)

        "make it shorter".forEach { panel.type(it.toString()) }
        panel.doneTyping()

        assertEquals("German", engine.ownRuns.single().into)
    }

    @Test
    fun aDoneRunKeepsTheInstructionAmongTheRecentOnes() {
        val panel = open(PanelHost(), FakeEngine(answer = "ok"))
        pickOwn(panel)
        "turn into a haiku".forEach { panel.type(it.toString()) }
        panel.doneTyping()

        assertEquals(listOf("turn into a haiku"), RecentInstructions.parse(ownPrefs.getString(StylePanelController.KEY_OWN_RECENT, null)))
        assertNotNull("no chip for the recent instruction", find(panel, useDescription("turn into a haiku")))
    }

    @Test
    fun nothingIsKeptWhereTheKeyboardMayNotRemember() {
        // Incognito, or a field that asks for no learning: Host.remembers is false.
        val engine = FakeEngine(answer = "ok")
        val panel = open(PanelHost(remembers = false), engine)
        pickOwn(panel)
        "turn into a haiku".forEach { panel.type(it.toString()) }
        panel.doneTyping()

        assertEquals(1, engine.ownRuns.size)
        assertNull(ownPrefs.getString(StylePanelController.KEY_OWN_RECENT, null))
        assertNull(find(panel, useDescription("turn into a haiku")))
    }

    @Test
    fun aRecentInstructionRunsWithOneTapAndCanBeDeleted() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, RecentInstructions.format(listOf("make it polite", "explain like to a child"))).commit()
        val host = PanelHost()
        val engine = FakeEngine(answer = "ok")
        val panel = open(host, engine)
        pickOwn(panel)
        // Recent ones to tap: the field waits for a tap instead of bringing up the keys.
        assertEquals(0, host.typingStarts)

        click(panel, useDescription("explain like to a child"))
        assertEquals("explain like to a child", engine.ownRuns.single().instruction)

        click(panel, forgetDescription("make it polite"))
        assertEquals(listOf("explain like to a child"), RecentInstructions.parse(ownPrefs.getString(StylePanelController.KEY_OWN_RECENT, null)))
        assertNull(find(panel, useDescription("make it polite")))
    }

    @Test
    fun backWhileTypingPutsTheInstructionBack() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, "make it polite").commit()
        val host = PanelHost()
        val engine = FakeEngine(answer = "ok")
        val panel = open(host, engine)
        pickOwn(panel)
        click(panel, context.getString(R.string.style_own_field_desc))
        assertEquals(1, host.typingStarts)
        "never mind".forEach { panel.type(it.toString()) }

        assertTrue(panel.back())

        assertEquals(1, host.typingStops)
        assertFalse(panel.searching)
        assertTrue(engine.ownRuns.isEmpty())
        assertTrue("the hint is not back", context.getString(R.string.style_own_hint) in texts(panel))
    }

    @Test
    fun aReadyStyleAfterwardsLeavesYourOwn() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, "make it polite").commit()
        val engine = FakeEngine(answer = "ok")
        val panel = open(PanelHost(), engine)
        pickOwn(panel)

        panel.view.onMenuButton(StylePanelView.Menu.STYLE)
        panel.view.menu.onPick(StyleMenu.rows().indexOf(StyleMenu.Row.Item(Style.FORMAL)))
        panel.view.onAction()

        assertEquals("Formal  ▾", styleButton(panel).text.toString())
        assertEquals(listOf(Style.FORMAL), engine.styleRuns)
        assertTrue(engine.ownRuns.isEmpty())
        assertNull(find(panel, context.getString(R.string.style_own_field_desc)))
    }

    @Test
    fun aStyleAnswerIsNotInsertedUnderYourOwn() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, "make it polite").commit()
        val panel = open(PanelHost(), FakeEngine(answer = "Formal answer."))
        panel.view.onAction()
        assertTrue(find(panel, "Replace the text with the answer")!!.isEnabled)

        pickOwn(panel)

        assertFalse("Insert still offers the style's answer", find(panel, "Replace the text with the answer")!!.isEnabled)
        assertFalse("Formal answer." in texts(panel))
    }

    @Test
    fun aStyleAnswerIsNotInsertedUnderYourOwnWithNoRecentOnes() {
        // No recent instruction: the keys come up at once, and the style's answer must still go.
        val host = PanelHost()
        val panel = open(host, FakeEngine(answer = "Formal answer."))
        panel.view.onAction()
        assertTrue(find(panel, "Replace the text with the answer")!!.isEnabled)

        pickOwn(panel)
        panel.back()

        assertFalse("Insert still offers the style's answer", find(panel, "Replace the text with the answer")!!.isEnabled)
        assertFalse("Formal answer." in texts(panel))
    }

    @Test
    fun aStyleAnswerOnItsWayIsStoppedWhenYourOwnIsPicked() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, "make it polite").commit()
        // Answers nothing: the style's run is still going when "Your own" is picked.
        val engine = FakeEngine()
        val panel = open(PanelHost(), engine)
        panel.view.onAction()
        val stopsBefore = engine.stops

        pickOwn(panel)

        assertTrue("the style's run was not stopped", engine.stops > stopsBefore)
        assertFalse(find(panel, "Replace the text with the answer")!!.isEnabled)
    }

    @Test
    fun anInstructionTypedInIncognitoIsNotKeptAfterIt() {
        val host = PanelHost(remembers = false)
        val engine = FakeEngine(answer = "ok")
        val panel = open(host, engine)
        pickOwn(panel)
        "turn into a haiku".forEach { panel.type(it.toString()) }
        // Incognito ends before Done: the instruction was still typed in it.
        host.remembers = true
        panel.doneTyping()

        assertEquals(1, engine.ownRuns.size)
        assertNull(ownPrefs.getString(StylePanelController.KEY_OWN_RECENT, null))
        assertNull(find(panel, useDescription("turn into a haiku")))
    }

    @Test
    fun aChipDeletedWhileItRunsStaysDeleted() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, "make it polite").commit()
        val engine = FakeEngine()
        val panel = open(PanelHost(), engine)
        pickOwn(panel)
        click(panel, useDescription("make it polite"))

        click(panel, forgetDescription("make it polite"))
        engine.finish("ok")

        assertEquals(emptyList<String>(), RecentInstructions.parse(ownPrefs.getString(StylePanelController.KEY_OWN_RECENT, null)))
        assertNull(find(panel, useDescription("make it polite")))
    }

    @Test
    fun anEmptiedInstructionTakesItsAnswerAway() {
        val engine = FakeEngine(answer = "Short.")
        val panel = open(PanelHost(), engine)
        pickOwn(panel)
        "make it shorter".forEach { panel.type(it.toString()) }
        panel.doneTyping()
        assertTrue(find(panel, "Replace the text with the answer")!!.isEnabled)

        click(panel, context.getString(R.string.style_own_field_desc))
        repeat("make it shorter".length) { panel.backspace() }
        panel.doneTyping()

        assertFalse("Insert still offers the old answer", find(panel, "Replace the text with the answer")!!.isEnabled)
        assertFalse("Short." in texts(panel))
        assertEquals(1, engine.ownRuns.size)
    }

    @Test
    fun anOwnAnswerIsLoggedAsOwnNotAsTheStyleBefore() {
        // Read through Debug mode's log, which the Play build does not have (#180).
        org.junit.Assume.assumeTrue(com.github.dm17ryk.smartaikeyboard.Distribution.DEBUG_MODE)
        DebugLog.setEnabled(context, true)
        try {
            val host = PanelHost()
            val panel = open(host, FakeEngine(answer = "Short."))
            panel.view.onMenuButton(StylePanelView.Menu.STYLE)
            panel.view.menu.onPick(StyleMenu.rows().indexOf(StyleMenu.Row.Item(Style.FORMAL)))
            pickOwn(panel)
            "make it shorter".forEach { panel.type(it.toString()) }
            panel.doneTyping()

            click(panel, "Replace the text with the answer")

            val result = DebugLog.recentEvents().map(::JSONObject).last { it.getString("e") == "llm_result" }
            assertEquals(StylePanelController.OWN, result.getString("style"))
        } finally {
            DebugLog.setEnabled(context, false)
        }
    }

    @Test
    fun yourOwnIsTheStyleNextTime() {
        ownPrefs.edit().putString(StylePanelController.KEY_OWN_RECENT, "make it polite").commit()
        val first = open(PanelHost())
        pickOwn(first)

        val again = open(PanelHost())

        assertEquals("✎ ${context.getString(R.string.style_own)}  ▾", styleButton(again).text.toString())
        assertNotNull(find(again, context.getString(R.string.style_own_field_desc)))
    }

    // ------------------------------------------------------------------ helpers

    private fun open(host: PanelHost, engine: FakeEngine = FakeEngine()) =
        StylePanelController(context, host, engine).also { it.open(listOf("en")) }

    private fun pickOwn(panel: StylePanelController) {
        panel.view.onMenuButton(StylePanelView.Menu.STYLE)
        panel.view.menu.onPick(StyleMenu.rows().indexOf(StyleMenu.Row.Own))
    }

    private fun texts(panel: StylePanelController) =
        descendants(panel.view).filterIsInstance<TextView>().filter { shown(it, panel.view) }.map { it.text.toString() }.toList()

    private fun find(panel: StylePanelController, description: String): View? =
        descendants(panel.view).firstOrNull { shown(it, panel.view) && it.contentDescription?.toString() == description }

    private fun click(panel: StylePanelController, description: String) {
        val view = find(panel, description) ?: error("no view \"$description\" in ${descendants(panel.view).mapNotNull { it.contentDescription }.toList()}")
        view.performClick()
    }

    /** Visible inside [root] (the panel is not in a window here, so View.isShown is always false). */
    private fun shown(view: View, root: View): Boolean {
        var v: View? = view
        while (v != null) {
            if (v.visibility != View.VISIBLE) return false
            if (v === root) return true
            v = v.parent as? View
        }
        return false
    }

    private fun styleButton(panel: StylePanelController) = descendants(panel.view).filterIsInstance<TextView>()
        .first { it.contentDescription?.startsWith(context.getString(R.string.style_style_desc)) == true }

    private fun useDescription(instruction: String) = context.getString(R.string.style_own_recent_desc, instruction)
    private fun forgetDescription(instruction: String) = context.getString(R.string.style_own_forget_desc, instruction)

    private data class Run(val instruction: String, val into: String?, val text: String)

    /** Answers every run with [answer] at once, when given; records what was asked. */
    private class FakeEngine(private val answer: String? = null) : StyleEngine {
        override val model = ModelEntry.DEFAULT
        override val modelReady = true
        private var generation = 0
        val ownRuns = mutableListOf<Run>()
        val styleRuns = mutableListOf<Style>()

        override fun isCurrent(run: Int) = run == generation

        override fun start(style: Style, into: String?, text: String, listener: LlmClient.Listener, tool: String?): Int? {
            styleRuns += style
            return answer(listener)
        }

        override fun startOwn(instruction: String, into: String?, text: String, listener: LlmClient.Listener): Int? {
            ownRuns += Run(instruction, into, text)
            return answer(listener)
        }

        /** The latest run's listener, to answer later a run started with no [answer]. */
        var held: LlmClient.Listener? = null

        fun finish(text: String) {
            held?.onPiece(text)
            held?.onDone(null, false, false)
        }

        private fun answer(listener: LlmClient.Listener): Int {
            held = listener
            val run = ++generation
            answer?.let {
                listener.onPiece(it)
                listener.onDone(null, false, false)
            }
            return run
        }

        var stops = 0

        override fun stop() {
            stops++
            generation++
        }

        override fun status(callback: (LlmClient.Status) -> Unit) = Unit
        override fun keyboardHidden() = Unit
        override fun destroy() = Unit
    }

    /**
     * A field holding [TEXT], with the cursor at its end but while a selection set is there (a write selects
     * its place first, #842); [written] is what was committed into it, the text itself stays.
     */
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
        val field = Field(context)
        var typingStarts = 0
        var typingStops = 0
        override val inputConnection: InputConnection = field
        override val selStart = TEXT.length
        override val selEnd = TEXT.length
        override val multiLine = false

        override fun finishWord() = Unit
        override fun openAiSettings() = Unit
        override fun feedback(v: View) = Unit
        override fun close() = Unit
        override fun report(result: AiResult) = Unit
        override fun startTyping() {
            typingStarts++
        }
        override fun stopTyping() {
            typingStops++
        }
    }

    private companion object {
        const val TEXT = "I can not come to the meeting tomorrow because I am sick."
    }
}
