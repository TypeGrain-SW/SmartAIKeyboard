package com.github.dm17ryk.smartaikeyboard.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A report of a bad AI result (#676): what it says, and that the result's text goes only when switched on. */
class AiReportTest {
    private val id = "f1e2d3c4-b5a6-4789-8abc-def012345678"
    private val mid = "0f8fad5b-d9cb-469f-a165-70867728950e"
    private val device = FeedbackDevice("1.4.0 (build 10400)", "samsung SM-S938B", "16 (API 36)")
    private val result = AiResult.of("Fix & style (Pirate)", "Arr, ye scurvy dog!", mayShareText = true)

    @Test
    fun `a report with everything has exactly the form's fields, and the text in its message`() {
        val report = AiReport(result, AiProblem.OFFENSIVE, comment = "Not for my boss.", addText = true)
        assertEquals(
            "{\"schema\":1,\"messageId\":\"$mid\",\"kind\":\"bug\",\"title\":\"AI result (offensive): Fix & style (Pirate)\"," +
                "\"text\":\"Tool: Fix & style (Pirate)\\nProblem: offensive\\n\\nComment:\\nNot for my boss.\\n\\n" +
                "Result:\\nArr, ye scurvy dog!\"," +
                "\"contact\":\"@me\"," +
                "\"device\":{\"build\":\"1.4.0 (build 10400)\",\"model\":\"samsung SM-S938B\",\"android\":\"16 (API 36)\"}," +
                "\"installId\":\"$id\"}",
            FeedbackPayload.json(report.message("@me", device)!!, id, mid),
        )
    }

    @Test
    fun `the text is off by default and then nowhere in the message`() {
        val report = AiReport(result, AiProblem.WRONG)
        assertFalse(report.addText)
        assertEquals(
            "{\"schema\":1,\"messageId\":\"$mid\",\"kind\":\"bug\",\"title\":\"AI result (wrong): Fix & style (Pirate)\"," +
                "\"text\":\"Tool: Fix & style (Pirate)\\nProblem: wrong\",\"installId\":\"$id\"}",
            FeedbackPayload.json(report.message("", null)!!, id, mid),
        )
    }

    @Test
    fun `a private result keeps no text, so even the switch cannot send it`() {
        val private = AiResult.of("Fix & style (Fix errors)", "my secret", mayShareText = false)
        assertNull(private.text)
        val sent = AiReport(private, AiProblem.OTHER, addText = true).message("", null)!!
        assertFalse(sent.text.contains("secret"))
        assertFalse(sent.text.contains("Result:"))
    }

    @Test
    fun `without a problem chosen there is nothing to send`() {
        assertNull(AiReport(result, comment = "Hm", addText = true).message("", device))
    }

    @Test
    fun `the text shown is the text sent, cleaned and cut the same way`() {
        val long = "a‮b\r\n" + "x".repeat(AiResult.MAX_TEXT_CHARS * 2)
        val shown = AiResult.of("Translate (in Russian)", long, mayShareText = true).text!!
        assertEquals(AiResult.MAX_TEXT_CHARS, shown.length)
        assertTrue(shown.startsWith("ab\nx"))
        val report = AiReport(
            AiResult.of("Translate (in Russian)", long, mayShareText = true), AiProblem.WRONG,
            comment = "c".repeat(AiReport.MAX_COMMENT_CHARS), addText = true,
        )
        // The longest report still fits the relay's limit: the preview never shows more than what goes.
        val sent = FeedbackPayload.clean(report.message("", null)!!)
        assertTrue(sent.text.endsWith("Result:\n$shown"))
        assertTrue(sent.text.length < FeedbackPayload.MAX_TEXT_CHARS)
    }

    @Test
    fun `the text is offered only when nothing private was seen from the start of the run to the report`() {
        assertEquals("ok", AiRun("Draw me", remembers = true).result("ok", remembers = true).text)
        assertNull(AiRun("Draw me", remembers = false).result("ok", remembers = true).text)
        assertNull(AiRun("Draw me", remembers = true).result("ok", remembers = false).text)
        // Incognito on when the run ended, off again before the tap.
        val run = AiRun("Draw me", remembers = true)
        run.check(remembers = false)
        run.check(remembers = true)
        assertNull(run.result("ok", remembers = true).text)
    }

    @Test
    fun `a cut at the limit never leaves half an emoji`() {
        val head = "x".repeat(AiResult.MAX_TEXT_CHARS - 1)
        val shown = AiResult.of("Draw me", "$head😀 and more", mayShareText = true).text!!
        assertEquals(head, shown)
        // One place earlier the pair fits, and stays whole.
        val fits = "x".repeat(AiResult.MAX_TEXT_CHARS - 2) + "😀"
        assertEquals(fits, AiResult.of("Draw me", "$fits and more", mayShareText = true).text)
        // What the form shows is what the message carries, also there.
        val sent = FeedbackPayload.clean(AiReport(AiResult.of("Draw me", "$head😀", mayShareText = true), AiProblem.WRONG, addText = true).message("", null)!!)
        assertTrue(sent.text.endsWith("Result:\n$head"))
    }

    @Test
    fun `an empty result offers no text`() {
        assertNull(AiResult.of("Draw me", "  \n", mayShareText = true).text)
    }
}
