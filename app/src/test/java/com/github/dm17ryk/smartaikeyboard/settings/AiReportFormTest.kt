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
import com.github.dm17ryk.smartaikeyboard.feedback.AiProblem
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
import org.junit.Assert.assertNotEquals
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
        // A send still under way would end in the next test and drop that test's report there (#814).
        idleUntil("the last send to end") { !FeedbackDraft.sending }
        CrashRelay.urlForTests = null
        FeedbackRelay.senderForTests = null
        FeedbackDraft.leaveReport(FeedbackDraft.report?.result)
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
        idleUntil("the report sent") { sent.isNotEmpty() && !FeedbackDraft.sending }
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
        idleUntil("the report sent") { sent.isNotEmpty() && !FeedbackDraft.sending }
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
    fun `Back returns to the app typed in, a half-written message stays`() {
        FeedbackDraft.title = "Half written"
        onForm(result) { form ->
            form.activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(form.activity.isFinishing)
        }
        assertNull(FeedbackDraft.report)
        assertEquals("Half written", FeedbackDraft.title)
    }

    @Test
    fun `the text is dropped when the screen closes, not when the phone turns or the app goes to the back`() {
        AiReportOpener.open(app, result)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, shadowOf(app as Application).nextStartedActivity).setup()
        FeedbackDraft.editReport { it.copy(comment = "Rude", addText = true) }
        controller.recreate() // the phone turns
        assertEquals("Rude", FeedbackDraft.report?.comment)
        controller.pause().stop() // Home, or Open on GitHub
        assertEquals(result, FeedbackDraft.report?.result)
        controller.get().finish() // a swipe from the recents finishes it too
        controller.destroy()
        assertNull(FeedbackDraft.report)
    }

    @Test
    fun `a try that did not go is forgotten with its text`() {
        FeedbackDraft.startReport(result)
        FeedbackDraft.editReport { it.copy(problem = AiProblem.WRONG, addText = true) }
        val device = FeedbackRelay.device(app)
        val message = FeedbackDraft.reportMessage(device)!!
        val first = FeedbackDraft.messageIdFor(message, "form-1") { "id-1" }
        FeedbackDraft.leaveReport(result)
        assertNotEquals("the message is still kept", first, FeedbackDraft.messageIdFor(message, "form-1") { "id-2" })
    }

    @Test
    fun `left during a send, the report goes when the send ends, also a failed one`() {
        FeedbackDraft.startReport(result)
        FeedbackDraft.beginSend()
        FeedbackDraft.leaveReport(result)
        FeedbackDraft.finishSend(null, "not sent", uncertain = true)
        assertNull(FeedbackDraft.report)
    }

    @Test
    fun `after the send nothing holds the page that showed the text`() {
        for (leftDuringSend in listOf(false, true)) {
            val page = Any()
            var told = 0
            FeedbackDraft.startReport(result)
            FeedbackDraft.observe(page) { told++ }
            FeedbackDraft.beginSend()
            if (leftDuringSend) FeedbackDraft.leaveReport(result)
            FeedbackDraft.finishSend("Thank you!" to "sent", null)
            assertEquals("the page on screen hears the outcome", 1, told)
            assertFalse(FeedbackDraft.isCurrent(page))
            assertNull(FeedbackDraft.report)
        }
    }

    @Test
    fun `an older screen closing late does not drop the report of a newer one`() {
        val newer = AiResult.of("Draw me", "text", mayShareText = true)
        FeedbackDraft.startReport(newer)
        FeedbackDraft.leaveReport(result)
        assertEquals(newer, FeedbackDraft.report?.result)
    }
    @Test
    fun `the intent to the form carries nothing of the result`() {
        AiReportOpener.open(app, result)
        val intent = shadowOf(app as Application).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, intent.component!!.className)
        assertEquals(setOf(SettingsActivity.EXTRA_PAGE, SettingsActivity.EXTRA_BACK_TO_APP), intent.extras!!.keySet())
    }

    @Test
    fun `without the relay GitHub's form gets the tool and the reason, never the text`() {
        CrashRelay.urlForTests = ""
        browserAndGithubApp()
        onForm(result) { form ->
            assertNull("the text is offered", form.textSwitch())
            form.openGithub()
            assertNull("opened before a problem was chosen", form.started())
            assertTrue(app.getString(R.string.ai_report_choose) in form.texts())

            form.click(R.string.ai_report_offensive)
            form.openGithub()
            assertGithubForm(form.started()!!)
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `Open on GitHub on the relay's form carries the same`() {
        browserAndGithubApp()
        onForm(result) { form ->
            form.textSwitch()!!.performClick()
            form.type(R.string.ai_report_comment_hint, "Rude")
            form.click(R.string.ai_report_offensive)
            form.openGithub()
            assertGithubForm(form.started()!!)
        }
        assertTrue(sent.isEmpty())
    }

    /** The bug form in the browser (the GitHub app would drop it), with the tool and the reason only. */
    private fun assertGithubForm(intent: Intent) {
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("com.example.browser", intent.`package`)
        val url = intent.data!!
        assertTrue("$url", "$url".startsWith("https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new?template=bug.yml"))
        assertEquals(setOf("template", "title", "what", "build", "device"), url.queryParameterNames)
        assertEquals("AI result (offensive): Fix & style (Pirate)", url.getQueryParameter("title"))
        assertEquals("Tool: Fix & style (Pirate)\nProblem: offensive", url.getQueryParameter("what"))
        assertFalse("$url", "scurvy" in "$url" || "Rude" in "$url")
    }

    private fun browserAndGithubApp() {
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

        fun openGithub() {
            val title = activity.getString(R.string.feedback_form_open_github)
            views().first { it.contentDescription?.startsWith(title) == true }.performClick()
            idle()
        }

        fun started(): Intent? = shadowOf(activity).nextStartedActivity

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
