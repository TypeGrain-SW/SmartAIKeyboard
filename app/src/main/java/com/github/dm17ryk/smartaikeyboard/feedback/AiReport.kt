package com.github.dm17ryk.smartaikeyboard.feedback

/** What is wrong with an AI result, as the developer reads it in the report (#676). */
enum class AiProblem(val wire: String) {
    OFFENSIVE("offensive"),
    WRONG("wrong"),
    OTHER("other"),
}

/**
 * An AI result the user may report (#676): the [tool] that made it, in English as the developer reads it
 * ("Fix & style (Pirate)"), and the result's [text], exactly as a report would send it. The text the tool
 * worked on is never here, nor an own instruction. A null [text] is not offered at all; see [of].
 */
class AiResult private constructor(val tool: String, val text: String?) {
    companion object {
        /** With the longest comment and tool name, still inside [FeedbackPayload.MAX_TEXT_CHARS]. */
        const val MAX_TEXT_CHARS = 3000

        /**
         * [mayShareText] is false for a result made or reported in incognito, or in a password or private
         * field: its text is then dropped here, so nothing after this can show or send it.
         */
        fun of(tool: String, text: String, mayShareText: Boolean): AiResult =
            AiResult(tool, if (mayShareText) FeedbackPayload.text(text, MAX_TEXT_CHARS).ifEmpty { null } else null)
    }
}

/**
 * One run of an AI tool in the keyboard (#676): the [tool]'s name for a report, and whether the text of
 * what it writes may be offered. It may not once incognito or a private field was seen (the keyboard then
 * remembers nothing: [remembers] false) at the run's start, at its end or at the tap on Report.
 */
class AiRun(private val tool: String, remembers: Boolean) {
    private var mayShareText = remembers

    /** The run ended, or something else changed: where the keyboard may not remember, the text is out for good. */
    fun check(remembers: Boolean) {
        if (!remembers) mayShareText = false
    }

    /** What the run wrote ([text]), as a result to report now. */
    fun result(text: String, remembers: Boolean): AiResult {
        check(remembers)
        return AiResult.of(tool, text, mayShareText)
    }
}

/**
 * The user's report of [result] as the feedback form holds it (#676). [addText] is off until the user
 * switches it on. It goes as an ordinary bug of the form (#278), so the relay needs no new field.
 */
data class AiReport(
    val result: AiResult,
    val problem: AiProblem? = null,
    val comment: String = "",
    val addText: Boolean = false,
) {
    /** The text that goes with the report: null unless the user switched it on. */
    val sentText: String? get() = result.text.takeIf { addText }

    /** The message to send, or null while no [problem] is chosen. */
    fun message(contact: String, device: FeedbackDevice?): FeedbackMessage? {
        val wrong = problem ?: return null
        val note = FeedbackPayload.text(comment, MAX_COMMENT_CHARS)
        val parts = listOfNotNull(
            about(result.tool, wrong),
            note.takeIf { it.isNotEmpty() }?.let { "Comment:\n$it" },
            sentText?.let { "Result:\n$it" },
        )
        return FeedbackMessage(
            FeedbackKind.BUG, title(result.tool, wrong), parts.joinToString("\n\n"), contact.ifBlank { null }, device,
        )
    }

    companion object {
        const val MAX_COMMENT_CHARS = 1500

        fun title(tool: String, problem: AiProblem) = "AI result (${problem.wire}): $tool"
        fun about(tool: String, problem: AiProblem) = "Tool: $tool\nProblem: ${problem.wire}"
    }
}
