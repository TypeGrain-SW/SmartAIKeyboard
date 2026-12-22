package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.view.View
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackOutbox
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackResult
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackSender
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The report of a bad AI result on the feedback form (#676): nothing goes before Send, and its text only when switched on. */
@RunWith(RobolectricTestRunner::class)
class AiReportFormTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val sent = CopyOnWriteArrayList<String>()
    private val result = AiResult.of("Fix & style (Pirate)", RESULT_TEXT, mayShareText = true)

    @Before
    fun fakeRelay() {
        // Never the real relay: the address does not resolve, and the messages go to this list.
        CrashRelay.urlForTests = "https://crash-relay.invalid/v1/crash"
        FeedbackRelay.senderForTests = FeedbackSender { json -> sent += json; FeedbackResult.Sent }
        FirstRunHelp.step(app).markShown()
    }

    @After
    fun clear() {
        CrashRelay.urlForTests = null
        FeedbackRelay.senderForTests = null
        FeedbackDraft.dropReport()
        FeedbackDraft.clearMessage()
        FeedbackDraft.startWith(FeedbackKind.BUG)
    }

    @Test
    fun `nothing is sent or kept before Send, and then exactly what the form showed`() = onForm(result) { form ->
        form.click(R.string.ai_report_offensive)
        form.type(R.string.ai_report_comment_hint, "Rude")
        val preview = form.preview()!!
        settle()
        assertTrue("sent before the tap on Send: $sent", sent.isEmpty())
        assertTrue("kept before the tap on Send", outbox().isEmpty())
        val shown = preview.findViewById<TextView>(android.R.id.message)!!.text.toString()

        preview.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idleUntil("the report sent") { sent.isNotEmpty() && !FeedbackDraft.sending }

        val json = JSONObject(sent.single())
        assertEquals(setOf("schema", "messageId", "kind", "title", "text", "device", "installId"), json.keys().asSequence().toSet())
        assertEquals("bug", json.getString("kind"))
        assertEquals("AI result (offensive): Fix & style (Pirate)", json.getString("title"))
        assertEquals("Tool: Fix & style (Pirate)\nProblem: offensive\n\nComment:\nRude", json.getString("text"))
        assertTrue(json.getString("text") in shown)
        assertFalse(RESULT_TEXT in sent.single())
        assertNull("the text stays in memory after the send", FeedbackDraft.report)
    }

    @Test
    fun `the text is hidden and off at first, then shown exactly and sent once switched on`() = onForm(result) { form ->
        val switch = form.textSwitch()!!
        assertFalse(switch.isChecked)
        assertFalse(RESULT_TEXT in form.texts())

        switch.performClick()
        idle()
        assertTrue(RESULT_TEXT in form.texts())
        form.click(R.string.ai_report_wrong)
        form.preview()!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idleUntil("the report sent") { sent.isNotEmpty() }
        assertTrue(JSONObject(sent.single()).getString("text").endsWith("Result:\n$RESULT_TEXT"))
    }

    @Test
    fun `switched on and off again the text does not go`() = onForm(result) { form ->
        form.textSwitch()!!.performClick()
        form.textSwitch()!!.performClick()
        idle()
        assertFalse(RESULT_TEXT in form.texts())
        form.click(R.string.ai_report_other)
        form.preview()!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idleUntil("the report sent") { sent.isNotEmpty() }
        assertFalse(RESULT_TEXT in sent.single())
    }

    @Test
    fun `a private result has no text switch, only a line that says why`() =
        onForm(AiResult.of("Fix errors", RESULT_TEXT, mayShareText = false)) { form ->
            assertNull(form.textSwitch())
            assertTrue(app.getString(R.string.ai_report_text_private) in form.texts())
            assertFalse(RESULT_TEXT in form.texts())
        }

    @Test
    fun `Preview asks what is wrong first`() = onForm(result) { form ->
        assertNull(form.preview())
        assertTrue(app.getString(R.string.ai_report_choose) in form.texts())
        form.click(R.string.ai_report_other)
        assertFalse(app.getString(R.string.ai_report_choose) in form.texts())
        assertNotNull(form.preview())
    }

    /** The form asks no age today (#451 is for switches that send by themselves), and a report is a message of the form. */
    @Test
    fun `as the rest of the form, a report needs no age answer`() {
        assertEquals(AgeState.UNANSWERED, AgeGate.state(app))
        onForm(result) { form ->
            form.click(R.string.ai_report_wrong)
            assertNotNull(form.preview())
        }
    }

    @Test
    fun `Back returns to the app typed in and drops the text, a half-written message stays`() {
        FeedbackDraft.title = "Half written"
        onForm(result) { form ->
            form.activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(form.activity.isFinishing)
            assertNull(FeedbackDraft.report)
            assertEquals("Half written", FeedbackDraft.title)
        }
    }

    @Test
    fun `the intent to the form carries nothing of the result`() {
        AiReportOpener.open(app, result)
        val intent = shadowOf(app as Application).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, intent.component!!.className)
        assertEquals(setOf(SettingsActivity.EXTRA_PAGE, SettingsActivity.EXTRA_BACK_TO_APP), intent.extras!!.keySet())
    }

    @Test
    fun `a build without the relay opens GitHub's bug form without the text`() {
        CrashRelay.urlForTests = ""
        AiReportOpener.open(app, result)
        val intent = shadowOf(app as Application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        val url = intent.dataString!!
        assertTrue(url, url.startsWith("https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new?template=bug.yml"))
        assertEquals(setOf("template", "build", "device"), intent.data!!.queryParameterNames)
        assertFalse("scurvy" in url || "Pirate" in url)
        assertNull(FeedbackDraft.report)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `without the relay the form opens in the browser, not in the GitHub app, which would drop it`() {
        CrashRelay.urlForTests = ""
        val packages = shadowOf(app.packageManager)
        listOf("com.example.browser" to null, "com.github.android" to "github.com").forEach { (name, host) ->
            val activity = ComponentName(name, "$name.Main")
            packages.addActivityIfNotPresent(activity)
            packages.addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
                host?.let { addDataAuthority(it, null) }
            })
        }
        AiReportOpener.open(app, result)
        assertEquals("com.example.browser", shadowOf(app as Application).nextStartedActivity.`package`)
    }

    // ---- helpers

    private fun outbox() = File(app.filesDir, FeedbackOutbox.DIR).listFiles().orEmpty().filter { it.isFile }

    /** Waits until the sending thread has done all it was asked so far. */
    private fun settle() {
        var done = false
        FeedbackRelay.pending(app) { done = true }
        idleUntil("the sending thread") { done }
    }

    private fun onForm(result: AiResult, test: (Form) -> Unit) {
        AiReportOpener.open(app, result)
        val intent = shadowOf(app as Application).nextStartedActivity
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            test(Form(activity))
        }
    }

    private class Form(val activity: SettingsActivity) {
        private fun views() = descendants(activity.window.decorView).filter { it.isShown }
        fun texts() = views().filterIsInstance<TextView>().map { it.text.toString() }.toList()
        private fun labelled(text: Int): View = views().filterIsInstance<TextView>().first { it.text.toString() == activity.getString(text) }

        fun click(label: Int) {
            labelled(label).performClick()
            idle()
        }

        fun type(hint: Int, text: String) {
            views().filterIsInstance<EditText>().first { it.hint?.toString() == activity.getString(hint) || fieldHint(it) == activity.getString(hint) }
                .setText(text)
        }

        private fun fieldHint(edit: EditText): String? {
            var v: View? = edit
            while (v != null && v !is com.google.android.material.textfield.TextInputLayout) v = v.parent as? View
            return (v as? com.google.android.material.textfield.TextInputLayout)?.hint?.toString()
        }

        fun textSwitch() = views().filterIsInstance<CompoundButton>()
            .firstOrNull { it.text.toString() == activity.getString(R.string.ai_report_text_switch) }

        /** Taps Preview: the dialog, or null when the form asks for something first. */
        fun preview(): AlertDialog? {
            ShadowDialog.reset()
            click(R.string.feedback_form_preview)
            return ShadowDialog.getLatestDialog() as? AlertDialog
        }
    }

    private companion object {
        const val RESULT_TEXT = "Arr, ye scurvy dog!"
    }
}
