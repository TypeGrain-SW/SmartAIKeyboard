package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Edit
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Field
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Pick
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Scope
import com.github.dm17ryk.smartaikeyboard.llm.Style

/**
 * The pure parts of the one-tap Fix errors and Punctuation tools (#289): what a tap runs, what the
 * answer does to the field, and the notice the toolbar shows. [QuickFixController] does the rest.
 */
object QuickFix {

    /**
     * One tap's task: [style] of Fix & style on [scope] (the selection, or else the whole field), for
     * the keyboard's [language] (its code, for the log). Never a translation: the answer stays in the
     * text's own language, so the prompt has no target language.
     */
    data class Request(val tool: Tool, val style: Style, val scope: Scope, val language: String) {
        val targetLanguage: String? get() = null
    }

    /** What a tap does with the field as it is. */
    sealed interface Plan {
        data class Run(val request: Request) : Plan
        /** No outcome to run: the notice says why. */
        data class Stop(val outcome: Outcome) : Plan
    }

    /**
     * The plan for a tap on [tool] (a [Tool.oneTap] tool), with [field] as read around the cursor
     * (null: the editor did not give its text). The text is checked before the model, so an empty
     * field says "type something" even before the model is downloaded, as the Fix & style panel does.
     */
    fun plan(tool: Tool, field: Field?, language: String, modelReady: Boolean): Plan {
        val style = requireNotNull(tool.style) { "$tool is not a one-tap tool" }
        if (field == null) return Plan.Stop(Outcome.UNREADABLE)
        return when (val pick = RewriteEdit.pick(field)) {
            Pick.Empty -> Plan.Stop(Outcome.EMPTY)
            Pick.TooLong -> Plan.Stop(Outcome.TOO_LONG)
            is Pick.Ok ->
                if (modelReady) Plan.Run(Request(tool, style, pick.scope, language)) else Plan.Stop(Outcome.NO_MODEL)
        }
    }

    /** What the model's answer does to the field. */
    sealed interface Result {
        /** [edit] replaces the text; [original] is what an undo puts back. */
        data class Changed(val edit: Edit, val original: String) : Result
        /** The answer is the text as it was: nothing to fix. */
        data object NoChange : Result
        /** An empty answer: the text is left as it is. */
        data object NoAnswer : Result
        /** The answer stopped at its length limit: it is incomplete, so the text is left as it is. */
        data object CutOff : Result
    }

    /**
     * The [answer] (cleaned of the chat format's marks) for [scope]: it replaces the text in place. In a
     * field of one line ([multiLine] false: a search, a chat title, an address bar) its lines are
     * joined, as the Fix & style panel does (#282): a line break there could send the field. An answer
     * [cutOff] at its length limit never replaces anything: with no panel to check it first, it would
     * silently drop the end of the text.
     */
    fun result(scope: Scope, answer: String, multiLine: Boolean, cutOff: Boolean): Result {
        if (cutOff) return Result.CutOff
        val edit = RewriteEdit.insert(scope, RewriteEdit.forField(answer, multiLine))
        return when {
            edit.replacement.isEmpty() -> Result.NoAnswer
            RewriteEdit.changesNothing(scope, edit) -> Result.NoChange
            else -> Result.Changed(edit, scope.text)
        }
    }

    /**
     * How a tap ended (or that it runs), for the notice and the `quick_fix` event. [EDITOR_SLOW] is no
     * tool's: an Undo or Redo tap did nothing, the app being too slow to answer (#808).
     */
    enum class Outcome {
        RUNNING, FIXED, NO_CHANGE, EMPTY, TOO_LONG, NO_MODEL, UNREADABLE, CHANGED_MEANWHILE, NO_ANSWER,
        CUT_OFF, STOPPED, HOT, ERROR, UNDONE, CANNOT_UNDO, EDITOR_SLOW;

        /** The name in the debug log. */
        val logName: String get() = name.lowercase()
    }

    /** What a tap on the notice does. */
    enum class Action {
        /** Stops the running tool, as a second tap on its button does. */
        STOP,
        /** Puts the original text back. */
        UNDO,
        /** Opens Settings, On-device AI, where the model is downloaded. */
        OPEN_MODEL,
        /** Takes the notice away. */
        DISMISS,
    }

    /**
     * A notice: [text] and [description] are string resources (a [description] of 0: the whole message
     * of a HOT or an ERROR end, too long for the toolbar's one line, #883);
     * [millis] is how long it stays, 0 while the tool runs.
     */
    data class Notice(val text: Int, val description: Int, val action: Action, val millis: Long)

    /** How long "Fixed · Undo" stays: the Undo chip of #289. The editor's own undo works after it too. */
    const val UNDO_MS = 5000L
    /** How long the other notices stay. */
    const val NOTE_MS = 3000L

    /** The notice for [outcome] of [tool]. */
    fun notice(tool: Tool, outcome: Outcome): Notice = when (outcome) {
        Outcome.RUNNING -> Notice(
            R.string.quick_fix_running,
            if (tool == Tool.PUNCTUATION) R.string.quick_fix_running_punctuation_desc else R.string.quick_fix_running_fix_desc,
            Action.STOP, 0L,
        )
        Outcome.FIXED -> Notice(R.string.quick_fix_done, R.string.quick_fix_done_desc, Action.UNDO, UNDO_MS)
        Outcome.HOT -> Notice(R.string.quick_fix_hot, 0, Action.DISMISS, NOTE_MS)
        Outcome.ERROR -> Notice(R.string.quick_fix_failed, 0, Action.DISMISS, NOTE_MS)
        Outcome.NO_MODEL -> Notice(R.string.quick_fix_no_model, R.string.quick_fix_no_model_desc, Action.OPEN_MODEL, UNDO_MS)
        else -> {
            val text = when (outcome) {
                Outcome.NO_CHANGE -> if (tool == Tool.PUNCTUATION) R.string.quick_fix_punctuation_ok else R.string.quick_fix_no_errors
                Outcome.EMPTY -> R.string.quick_fix_empty
                Outcome.TOO_LONG -> R.string.quick_fix_too_long
                Outcome.UNREADABLE -> R.string.quick_fix_unreadable
                Outcome.CHANGED_MEANWHILE -> R.string.quick_fix_changed
                Outcome.NO_ANSWER -> R.string.quick_fix_no_answer
                Outcome.CUT_OFF -> R.string.quick_fix_cut_off
                Outcome.STOPPED -> R.string.quick_fix_stopped
                Outcome.UNDONE -> R.string.quick_fix_undone
                Outcome.CANNOT_UNDO -> R.string.quick_fix_cannot_undo
                Outcome.EDITOR_SLOW -> R.string.editor_slow
                else -> error("${outcome.name} has its notice above")
            }
            Notice(text, text, Action.DISMISS, NOTE_MS)
        }
    }
}
