package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.QuickFix.Action
import com.github.dm17ryk.smartaikeyboard.ime.QuickFix.Outcome
import com.github.dm17ryk.smartaikeyboard.ime.QuickFix.Plan
import com.github.dm17ryk.smartaikeyboard.ime.QuickFix.Result
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Edit
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Field
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Scope
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.StylePrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-tap Fix errors and Punctuation tools (#289): what a tap runs, and what its answer does. */
class QuickFixTest {

    /** A field holding [text] with the cursor at its end. */
    private fun whole(text: String) = Field(text, "", "", text.length, text.length)

    /** A field holding [text] with [part] selected. */
    private fun selecting(text: String, part: String): Field {
        val start = text.indexOf(part)
        return Field(text.substring(0, start), part, text.substring(start + part.length), start, start + part.length)
    }

    private fun run(plan: Plan): QuickFix.Request = (plan as Plan.Run).request

    /** The field's text after [edit], the field starting at 0 as in these tests. */
    private fun String.after(edit: Edit) = replaceRange(edit.start, edit.end, edit.replacement)

    @Test
    fun `without a selection the whole field is fixed, with the Fix errors task`() {
        val text = "  helo wrld, how ar you  "
        val request = run(QuickFix.plan(Tool.FIX_ERRORS, whole(text), "en", modelReady = true))
        assertEquals(Style.FIX, request.style)
        assertEquals(Tool.FIX_ERRORS, request.tool)
        // The spaces around it are left as they are.
        assertEquals(Scope(2, 23, "helo wrld, how ar you"), request.scope)
    }

    @Test
    fun `with a selection only the selection is fixed, with the Punctuation task`() {
        val text = "First one. привет как дела. Last one."
        val request = run(QuickFix.plan(Tool.PUNCTUATION, selecting(text, "привет как дела"), "ru", modelReady = true))
        assertEquals(Style.PUNCTUATION, request.style)
        assertEquals(Scope(11, 26, "привет как дела"), request.scope)
        // The keyboard's current language goes with the request (for the log).
        assertEquals("ru", request.language)
    }

    @Test
    fun `it never translates - the task keeps the text's language`() {
        for (tool in listOf(Tool.FIX_ERRORS, Tool.PUNCTUATION)) {
            val request = run(QuickFix.plan(tool, whole("שלום מה נשמע"), "he", modelReady = true))
            assertNull(request.targetLanguage)
            val prompt = StylePrompt.user(request.style, request.targetLanguage, request.scope.text)
            assertFalse(prompt, "Translate" in prompt)
            // Exactly the task of Fix & style with Same language picked.
            assertEquals(StylePrompt.user(tool.style!!, null, "שלום מה נשמע"), prompt)
        }
        assertTrue(Style.FIX.task(null).contains("language of the text"))
    }

    @Test
    fun `an empty field says so, also before the model is downloaded`() {
        assertEquals(Plan.Stop(Outcome.EMPTY), QuickFix.plan(Tool.FIX_ERRORS, whole(""), "en", modelReady = false))
        assertEquals(Plan.Stop(Outcome.EMPTY), QuickFix.plan(Tool.FIX_ERRORS, whole("   \n "), "en", modelReady = true))
        assertEquals(Plan.Stop(Outcome.EMPTY), QuickFix.plan(Tool.PUNCTUATION, selecting("a  b", "  "), "en", modelReady = true))
    }

    @Test
    fun `no model, an unreadable field and too much text each stop with their reason`() {
        assertEquals(Plan.Stop(Outcome.NO_MODEL), QuickFix.plan(Tool.FIX_ERRORS, whole("helo"), "en", modelReady = false))
        assertEquals(Plan.Stop(Outcome.UNREADABLE), QuickFix.plan(Tool.FIX_ERRORS, null, "en", modelReady = true))
        val long = "a".repeat(RewriteEdit.MAX_CHARS + 1)
        assertEquals(Plan.Stop(Outcome.TOO_LONG), QuickFix.plan(Tool.PUNCTUATION, whole(long), "en", modelReady = true))
    }

    @Test
    fun `the answer replaces the text in place, and undo restores the original`() {
        val text = "Hi. helo wrld. Bye."
        val request = run(QuickFix.plan(Tool.FIX_ERRORS, selecting(text, "helo wrld."), "en", modelReady = true))
        val result = QuickFix.result(request.scope, "\nHello world.\n", multiLine = true, cutOff = false) as Result.Changed
        val fixed = text.after(result.edit)
        assertEquals("Hi. Hello world. Bye.", fixed)

        // The field holds what the fix put there: undo puts the original back.
        val now = Field(fixed, "", "", fixed.length, fixed.length)
        assertTrue(RewriteEdit.canUndo(now, result.edit))
        assertEquals(text, fixed.after(RewriteEdit.undo(result.edit, result.original)))
    }

    @Test
    fun `an answer that is the text as it was changes nothing`() {
        val scope = Scope(0, 12, "Hello world.")
        assertEquals(Result.NoChange, QuickFix.result(scope, "  Hello world.\n", multiLine = true, cutOff = false))
        assertEquals(Result.NoAnswer, QuickFix.result(scope, " \n ", multiLine = true, cutOff = false))
        assertEquals(Result.NoChange, QuickFix.result(scope, "\nHello world.\n\n", multiLine = false, cutOff = false))
        assertEquals(Result.NoAnswer, QuickFix.result(scope, " \n ", multiLine = false, cutOff = false))
    }

    /** A search, a chat title or an address bar: a line break there could send the field (#282's rule). */
    @Test
    fun `in a field of one line, an answer of several lines goes on one line`() {
        val text = "helo wrld how r u"
        val scope = Scope(0, text.length, text)
        val result = QuickFix.result(scope, "Hello world.\nHow are you?\n", multiLine = false, cutOff = false) as Result.Changed
        assertEquals("Hello world.${RewriteEdit.LINE_JOIN}How are you?", result.edit.replacement)
        assertFalse('\n' in result.edit.replacement)
    }

    /** #290 review: a warm phone gives 256 tokens, fewer than a long text needs; the rest is never dropped. */
    @Test
    fun `an answer cut off at its length limit never replaces the text`() {
        val text = "Ths is a long text with erors that goes on and on"
        val scope = Scope(0, text.length, text)
        assertEquals(Result.CutOff, QuickFix.result(scope, "This is a long text with errors", multiLine = true, cutOff = true))
        assertEquals(Result.CutOff, QuickFix.result(scope, "", multiLine = false, cutOff = true))
        val notice = QuickFix.notice(Tool.FIX_ERRORS, Outcome.CUT_OFF)
        assertEquals(R.string.quick_fix_cut_off, notice.text)
        assertEquals(R.string.quick_fix_cut_off, notice.description)
        assertEquals(Action.DISMISS, notice.action)
    }

    @Test
    fun `in a field of several lines, the answer keeps its line breaks`() {
        val text = "Dear Ann,\nhow r u"
        val scope = Scope(0, text.length, text)
        val result = QuickFix.result(scope, "Dear Ann,\nHow are you?\n", multiLine = true, cutOff = false) as Result.Changed
        assertEquals("Dear Ann,\nHow are you?", result.edit.replacement)
    }

    @Test
    fun `no change says so in the tool's own words`() {
        val fix = QuickFix.notice(Tool.FIX_ERRORS, Outcome.NO_CHANGE)
        assertEquals(R.string.quick_fix_no_errors, fix.text)
        assertEquals(Action.DISMISS, fix.action)
        assertEquals(R.string.quick_fix_punctuation_ok, QuickFix.notice(Tool.PUNCTUATION, Outcome.NO_CHANGE).text)
    }

    @Test
    fun `no model says so and its notice opens the model page`() {
        val notice = QuickFix.notice(Tool.PUNCTUATION, Outcome.NO_MODEL)
        assertEquals(R.string.quick_fix_no_model, notice.text)
        assertEquals(Action.OPEN_MODEL, notice.action)
        assertEquals(R.string.quick_fix_empty, QuickFix.notice(Tool.FIX_ERRORS, Outcome.EMPTY).text)
    }

    @Test
    fun `while it runs the notice stops it, after it the notice undoes it for a few seconds`() {
        val running = QuickFix.notice(Tool.FIX_ERRORS, Outcome.RUNNING)
        assertEquals(Action.STOP, running.action)
        assertEquals(0L, running.millis)
        assertEquals(R.string.quick_fix_running_punctuation_desc, QuickFix.notice(Tool.PUNCTUATION, Outcome.RUNNING).description)
        val fixed = QuickFix.notice(Tool.FIX_ERRORS, Outcome.FIXED)
        assertEquals(Action.UNDO, fixed.action)
        assertEquals(QuickFix.UNDO_MS, fixed.millis)
        // Every notice that is not a running tool's goes away by itself.
        Outcome.entries.filter { it != Outcome.RUNNING }.forEach { assertTrue(it.name, QuickFix.notice(Tool.FIX_ERRORS, it).millis > 0) }
        // The heat and the model's own errors have a short text; their whole message is the description (#883).
        assertEquals(R.string.quick_fix_hot, QuickFix.notice(Tool.FIX_ERRORS, Outcome.HOT).text)
        assertEquals(R.string.quick_fix_failed, QuickFix.notice(Tool.FIX_ERRORS, Outcome.ERROR).text)
        for (o in listOf(Outcome.HOT, Outcome.ERROR)) assertEquals(0, QuickFix.notice(Tool.FIX_ERRORS, o).description)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a tool with a panel is not a one-tap tool`() {
        QuickFix.plan(Tool.STYLE, whole("x"), "en", modelReady = true)
    }
}
