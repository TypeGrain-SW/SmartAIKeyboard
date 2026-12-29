package com.github.dm17ryk.smartaikeyboard.settings

import android.view.inputmethod.EditorInfo
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackDevice
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackPayload
import com.github.dm17ryk.smartaikeyboard.ime.Incognito
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feedback form (#278): where its rows lead, what it sends, and that its fields are never learned from. */
class FeedbackFormTest {
    private val device = FeedbackDevice("1.4.0 (build 10400)", "samsung SM-S938B", "16 (API 36)")

    @After
    fun resetDraft() {
        FeedbackDraft.observe(Any()) {}
        if (FeedbackDraft.sending) FeedbackDraft.finishSend(null, null)
        FeedbackDraft.clearMessage()
        FeedbackDraft.startWith(FeedbackKind.BUG)
    }

    private fun typeMessage() {
        FeedbackDraft.startWith(FeedbackKind.IDEA)
        FeedbackDraft.title = "Dark mode"
        FeedbackDraft.text = "Please."
        FeedbackDraft.contact = "@me"
    }

    @Test
    fun `the expired notice is a count that stays through rebuilds until the form is opened again`() {
        FeedbackDraft.startWith(FeedbackKind.BUG)
        assertEquals(0, FeedbackDraft.expired)
        FeedbackDraft.addExpired(1)
        FeedbackDraft.addExpired(0)
        assertEquals(1, FeedbackDraft.expired)
        // The phone turns: the page is rebuilt from the draft, and the notice is still there.
        FeedbackDraft.addExpired(2)
        assertEquals(3, FeedbackDraft.expired)
        // Opened again from a feedback row: said once, so it goes.
        FeedbackDraft.startWith(FeedbackKind.IDEA)
        assertEquals(0, FeedbackDraft.expired)
    }

    @Test
    fun `while a send is under way no second send starts`() {
        typeMessage()
        assertTrue(FeedbackDraft.beginSend())
        assertTrue(FeedbackDraft.sending)
        // Preview, then Send again on a slow connection: refused until the first outcome is known.
        assertFalse(FeedbackDraft.beginSend())
        assertFalse(FeedbackDraft.beginSend())
        FeedbackDraft.finishSend("Thank you!" to "sent", null)
        assertFalse(FeedbackDraft.sending)
        // The next message can go once the first has its outcome.
        assertTrue(FeedbackDraft.beginSend())
    }

    @Test
    fun `a row tapped during a send does not change the message being sent`() {
        typeMessage()
        FeedbackDraft.beginSend()
        FeedbackDraft.startWith(FeedbackKind.BUG)
        assertEquals(FeedbackKind.IDEA, FeedbackDraft.kind)
        assertEquals("Dark mode", FeedbackDraft.title)
    }

    @Test
    fun `the outcome reaches the page rebuilt after the phone turned, not the old one`() {
        typeMessage()
        val shown = mutableListOf<String>()
        FeedbackDraft.observe(Any()) { shown += "old page" } // the page Send was tapped on
        FeedbackDraft.beginSend()
        FeedbackDraft.observe(Any()) { shown += "new page" } // the phone turns: the form is built again
        // The rebuilt page still sees the message being sent, not an empty form.
        assertTrue(FeedbackDraft.sending)
        assertEquals("Dark mode", FeedbackDraft.title)

        FeedbackDraft.finishSend("Thank you!" to "sent", null)
        assertEquals(listOf("new page"), shown)
        // What the new page shows when it rebuilds: the thank-you, with the form emptied for next time.
        assertEquals("Thank you!" to "sent", FeedbackDraft.result)
        assertEquals("", FeedbackDraft.title)
        assertEquals("", FeedbackDraft.text)
        assertEquals("", FeedbackDraft.contact)
        assertNull(FeedbackDraft.status)
    }

    @Test
    fun `a message kept for later also shows its result on the rebuilt page`() {
        typeMessage()
        var rebuilt = 0
        FeedbackDraft.beginSend()
        FeedbackDraft.observe(Any()) { rebuilt++ }
        FeedbackDraft.finishSend("Kept on your phone" to "goes later", null)
        assertEquals(1, rebuilt)
        assertEquals("Kept on your phone" to "goes later", FeedbackDraft.result)
    }

    @Test
    fun `a refused send keeps the message in the form and says why, on the page on screen`() {
        typeMessage()
        var rebuilt = 0
        FeedbackDraft.beginSend()
        FeedbackDraft.observe(Any()) { rebuilt++ }
        FeedbackDraft.finishSend(null, "refused: title is too long")
        assertEquals(1, rebuilt)
        assertNull(FeedbackDraft.result)
        assertEquals("refused: title is too long", FeedbackDraft.status)
        assertEquals("Dark mode", FeedbackDraft.title)
        assertEquals("Please.", FeedbackDraft.text)
        // Trying again clears the old reason.
        assertTrue(FeedbackDraft.beginSend())
        assertNull(FeedbackDraft.status)
    }

    /** Message ids made in order: id-1, id-2, ... */
    private class Ids {
        var made = 0
        fun next(): String = "id-${++made}"
    }

    /** One Send of the form as it is now: the id it goes with, then the outcome ([result], [uncertain]). */
    private fun sendOnce(ids: Ids, result: Pair<String, String>?, uncertain: Boolean): String {
        val id = FeedbackDraft.messageIdFor(FeedbackDraft.message(device), "form-1", ids::next)
        assertTrue(FeedbackDraft.beginSend())
        FeedbackDraft.finishSend(result, if (result == null) "not sent" else null, uncertain)
        return id
    }

    @Test
    fun `Send again after an unknown outcome reuses the id, so the relay files the message once`() {
        typeMessage()
        val ids = Ids()
        // The relay took it but its answer was lost, and the phone could not keep it (NotQueued).
        val first = sendOnce(ids, null, uncertain = true)
        val second = sendOnce(ids, null, uncertain = true)
        assertEquals(first, second)
        assertEquals(1, ids.made)
        // It goes at last: the same id once more.
        assertEquals(first, sendOnce(ids, "Thank you!" to "sent", uncertain = false))
    }

    @Test
    fun `an edit after an unknown outcome makes a new message with a new id`() {
        typeMessage()
        val ids = Ids()
        val first = sendOnce(ids, null, uncertain = true)
        FeedbackDraft.text = "Please, with a schedule."
        val edited = sendOnce(ids, null, uncertain = true)
        assertFalse(first == edited)
        // A form id that changed (the install's id was reset) is a new message as well.
        assertFalse(edited == FeedbackDraft.messageIdFor(FeedbackDraft.message(device), "form-2", ids::next))
    }

    @Test
    fun `after a known outcome the next send is a new message`() {
        typeMessage()
        val ids = Ids()
        // Refused for good: the relay did not store it, so the same text again is a new message.
        val refused = sendOnce(ids, null, uncertain = false)
        val again = sendOnce(ids, null, uncertain = true)
        assertFalse(refused == again)
        // Sent: the form empties; the same text typed again is another message.
        sendOnce(ids, "Thank you!" to "sent", uncertain = false)
        typeMessage()
        assertFalse(again == sendOnce(ids, null, uncertain = true))
    }

    @Test
    fun `only the page built last is current`() {
        val old = Any()
        val new = Any()
        FeedbackDraft.observe(old) {}
        assertTrue(FeedbackDraft.isCurrent(old))
        FeedbackDraft.observe(new) {} // the phone turns
        assertFalse(FeedbackDraft.isCurrent(old))
        assertTrue(FeedbackDraft.isCurrent(new))
    }

    @Test
    fun `with a relay the rows open the form, without one GitHub as before`() {
        assertEquals(FeedbackTarget.FORM, FeedbackTarget.of(relayAvailable = true))
        assertEquals(FeedbackTarget.GITHUB, FeedbackTarget.of(relayAvailable = false))
    }

    @Test
    fun `the form is a page of Help and feedback, not a category of the home list`() {
        assertEquals(SettingsPage.HELP, SettingsPage.FEEDBACK.parent)
        assertFalse(SettingsPage.FEEDBACK in SettingsPage.home)
        assertEquals(SettingsPage.FEEDBACK, SettingsPage.byName("FEEDBACK"))
    }

    @Test
    fun `Back from the form returns to the page it was opened from`() {
        assertEquals(SettingsPage.HELP, backFrom(SettingsPage.FEEDBACK, stepFromHome = false, feedbackFrom = SettingsPage.HELP))
        assertEquals(SettingsPage.HELP, backFrom(SettingsPage.FEEDBACK, stepFromHome = false, feedbackFrom = null))
        assertEquals(SettingsPage.HELP_US, backFrom(SettingsPage.FEEDBACK, stepFromHome = true, feedbackFrom = SettingsPage.HELP_US))
        assertEquals(SettingsPage.HELP_US, backFrom(SettingsPage.FEEDBACK, stepFromHome = false, feedbackFrom = SettingsPage.HELP_US))
        // From the home list's own Feedback row (#116).
        assertNull(backFrom(SettingsPage.FEEDBACK, stepFromHome = false, feedbackFrom = null, feedbackFromHome = true))
        // The first-run step itself is unchanged.
        assertNull(backFrom(SettingsPage.HELP_US, stepFromHome = true, feedbackFrom = null))
        assertEquals(SettingsPage.HELP, backFrom(SettingsPage.HELP_US, stepFromHome = false, feedbackFrom = null))
        assertNull(backFrom(SettingsPage.THEMES, stepFromHome = false, feedbackFrom = null))
    }

    @Test
    fun `the row tapped preselects the kind and clears an old result, keeping what was typed`() {
        FeedbackDraft.title = "half written"
        FeedbackDraft.result = "Thank you!" to "sent"
        FeedbackDraft.startWith(FeedbackKind.QUESTION)
        assertEquals(FeedbackKind.QUESTION, FeedbackDraft.kind)
        assertNull(FeedbackDraft.result)
        assertEquals("half written", FeedbackDraft.title)
    }

    @Test
    fun `a bug adds the phone details by default, and not when switched off`() {
        assertTrue(FeedbackDraft.addDevice)
        val on = FeedbackDraft.message(FeedbackKind.BUG, "t", "x", "", addDevice = true, device = device)
        assertEquals(device, on.device)
        val off = FeedbackDraft.message(FeedbackKind.BUG, "t", "x", "", addDevice = false, device = device)
        assertNull(off.device)
        assertFalse(FeedbackPayload.json(off, "abcdefgh", FeedbackPayload.newMessageId())!!.contains("device"))
    }

    @Test
    fun `other kinds never add the phone details`() {
        listOf(FeedbackKind.FEATURE, FeedbackKind.IDEA, FeedbackKind.QUESTION).forEach { kind ->
            assertNull(FeedbackDraft.message(kind, "t", "x", "", addDevice = true, device = device).device)
        }
    }

    @Test
    fun `an empty contact is none`() {
        assertNull(FeedbackDraft.message(FeedbackKind.IDEA, "t", "x", "  ", addDevice = true, device = device).contact)
        assertEquals("@me", FeedbackDraft.message(FeedbackKind.IDEA, "t", "x", "@me", addDevice = true, device = device).contact)
    }

    @Test
    fun `after a send the form is empty again, with the switch back on`() {
        FeedbackDraft.title = "t"
        FeedbackDraft.text = "x"
        FeedbackDraft.contact = "c"
        FeedbackDraft.addDevice = false
        FeedbackDraft.clearMessage()
        assertEquals("", FeedbackDraft.title)
        assertEquals("", FeedbackDraft.text)
        assertEquals("", FeedbackDraft.contact)
        assertTrue(FeedbackDraft.addDevice)
    }

    @Test
    fun `the form's fields are never learned from, so Typegrain also pauses its debug log there`() {
        assertTrue(FEEDBACK_FIELD_IME_OPTIONS and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = FEEDBACK_FIELD_IME_OPTIONS, incognito = false))
        val withAction = FEEDBACK_FIELD_IME_OPTIONS or EditorInfo.IME_ACTION_NEXT
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = withAction, incognito = false))
    }
}
