package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.InputConnection
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.AiRun
import com.github.dm17ryk.smartaikeyboard.ime.QuickFix.Action
import com.github.dm17ryk.smartaikeyboard.ime.QuickFix.Outcome
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Edit
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy

/**
 * The one-tap Fix errors and Punctuation tools (#289). A tap runs that task of Fix & style at once on
 * the selection, or else on the whole field, through the same [StyleRunner] as the panel, with no
 * translation. The answer replaces the text in place; a toolbar notice shows "Fixed · Undo" for a
 * few seconds, and the editor's own undo takes it back too. A second tap on the tool, or on its
 * notice, stops it. What a tap does is decided in [QuickFix].
 */
class QuickFixController(
    context: Context,
    private val host: Host,
    private val runner: StyleEngine = StyleRunner(context),
) {

    /** What the tools need from the keyboard service. */
    interface Host {
        val inputConnection: InputConnection?
        /** The selection as the editor last reported it (absolute; -1 when unknown). */
        val selStart: Int
        val selEnd: Int
        /** The selection as the editor last reported it, with no edit sent since; null when not so ([RewriteEdit.write]). */
        val reportedSelection: IntRange? get() = null
        /** Whether the field takes line breaks ([RewriteEdit.isMultiLine]); a fix goes on one line otherwise. */
        val multiLine: Boolean
        /** Ends the word being typed, so the field holds plain text. */
        fun finishWord()
        /** Opens Settings → On-device AI (the model is not downloaded yet). */
        fun openAiSettings()
        /** Shows [text] on the toolbar, read as [description]; null takes the notice away. */
        fun showNotice(text: String?, description: String?)
        /** [tool] runs now (its button is highlighted), or none runs (any more): the tap is over. */
        fun runningChanged(tool: Tool?)
        /** False in incognito and in a private field: a report of the fix (#676) then never offers its text. */
        val remembers: Boolean
        /** Runs [block], one tap on the field's text, within a tap's read limit ([ReadLimit.TAP_LIMIT_MS], #808): its reads wait for the app no longer than that in all. */
        fun <T> limited(block: () -> T): T = block()
    }

    private class Applied(val edit: Edit, val original: String)

    /** The last fix put in the field: the [run] and the [text] it wrote. */
    private class Fixed(val run: AiRun, val text: String)

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val hideNotice = Runnable { clearNotice() }

    /** The tool running now, or null. */
    var running: Tool? = null
        private set
    private var request: QuickFix.Request? = null
    private var answer = ""
    /** The last fix put in the field, while its Undo notice is shown. */
    private var applied: Applied? = null
    /** The last fix, for a report of it (#676): it outlives its notice, until the next tap or field. */
    private var lastFix: Fixed? = null
    /** What a tap on the notice shown now does; null when none is shown. */
    private var noticeAction: Action? = null

    /** A tap on [tool]: stops it when it runs, else runs it in the keyboard's [language] (a code, for the log). */
    fun tap(tool: Tool, language: String) {
        if (running == tool) {
            stop()
            return
        }
        // The other one-tap tool runs: it gives way to this one.
        if (running != null) stopQuietly(notify = false)
        applied = null
        lastFix = null
        // The text first: ending the word refreshes the strip, whose reads would leave the tap's own one
        // no time in a slow app (#808). The word being typed is in the field already.
        val field = host.limited { RewriteEdit.pickable(readField()).also { host.finishWord() } }
        when (val plan = QuickFix.plan(tool, field, language, runner.modelReady)) {
            is QuickFix.Plan.Stop -> end(tool, language, plan.outcome)
            is QuickFix.Plan.Run -> start(plan.request)
        }
    }

    /** The notice was tapped. */
    fun tapNotice() {
        when (noticeAction) {
            Action.STOP -> stop()
            Action.UNDO -> host.limited { undo() }
            Action.OPEN_MODEL -> {
                clearNotice()
                host.openAiSettings()
            }
            Action.DISMISS -> clearNotice()
            null -> Unit
        }
    }

    /**
     * An Undo or Redo tap did nothing: the app did not answer the keyboard in time (#808). The notice
     * says so, unless a tool runs (its notice, with Stop, stays) or a fix's "Fixed · Undo" shows: that
     * Undo is still to be had.
     */
    fun editorSlow() {
        if (running == null && noticeAction != Action.UNDO) show(null, Outcome.EDITOR_SLOW)
    }

    /** The keyboard hid: a running fix stops, the notice goes, and a hot phone unloads the model (#148). */
    fun keyboardHidden() {
        fieldChanged()
        runner.keyboardHidden()
    }

    /** Another field, or a private one: a running fix stops without a word, and the notice goes. */
    fun fieldChanged() {
        if (running != null) stopQuietly()
        applied = null
        lastFix = null
        clearNotice()
    }

    /** The toolbar's Undo or Redo changed the field: the last fix may be gone, so it is no longer offered for a report. */
    fun historyMoved() {
        lastFix = null
    }

    /**
     * The last fix as a result to report (#676), while the field still holds what it wrote. Null when
     * [fieldText] does not, or when the field could not be read ([fieldText] null).
     */
    fun reportable(fieldText: String?): AiResult? {
        val fix = lastFix ?: return null
        if (fieldText == null || fix.text !in fieldText) return null
        return fix.run.result(fix.text, host.remembers)
    }

    fun destroy() {
        fieldChanged()
        runner.destroy()
    }

    private fun start(req: QuickFix.Request) {
        answer = ""
        val run = AiRun(req.tool.label, host.remembers)
        // Running before the start: when the model process cannot be reached, the runner ends the run
        // (onError) before start returns, and nothing after it may mark the tool running again.
        request = req
        running = req.tool
        host.runningChanged(req.tool)
        show(req.tool, Outcome.RUNNING)
        val started = runner.start(req.style, req.targetLanguage, req.scope.text, object : LlmClient.Listener {
            override fun onPiece(text: String) {
                answer += text
            }

            override fun onDone(stats: NativeLlm.Stats?, slowed: Boolean, cutOff: Boolean) = apply(req, run, cutOff)

            override fun onError(message: String) = end(req.tool, req.language, Outcome.ERROR, message)

            override fun onHot() = end(req.tool, req.language, Outcome.HOT, context.getString(R.string.ai_error_hot))
        }, tool = req.tool.name.lowercase())
        // Too hot to start: nothing runs, and the listener hears nothing.
        if (started == null) end(req.tool, req.language, Outcome.HOT, context.getString(R.string.ai_error_hot))    }

    /**
     * The answer came: it replaces the text it was made from, if the field still holds that text and
     * the answer is whole (not [cutOff] at its length limit).
     */
    private fun apply(req: QuickFix.Request, run: AiRun, cutOff: Boolean) {
        val clean = runner.model.format.clean(answer)
        val outcome = when (val result = QuickFix.result(req.scope, clean, host.multiLine, cutOff)) {
            QuickFix.Result.CutOff -> Outcome.CUT_OFF
            QuickFix.Result.NoAnswer -> Outcome.NO_ANSWER
            QuickFix.Result.NoChange -> Outcome.NO_CHANGE
            is QuickFix.Result.Changed -> host.limited {
                // The field may have changed while the model ran (typing, a paste): write only over the
                // text the answer was made from.
                val field = readField(RewriteEdit.windowFor(req.scope.text.length))
                val ic = host.inputConnection
                if (field == null || ic == null || !RewriteEdit.stillHolds(field, req.scope)) {
                    Outcome.CHANGED_MEANWHILE
                } else if (!write(ic, field, result.edit)) {
                    // The editor does not show that text there (#842): nothing is written.
                    Outcome.CHANGED_MEANWHILE
                } else {
                    applied = Applied(result.edit, result.original)
                    run.check(host.remembers)
                    lastFix = Fixed(run, result.edit.replacement)
                    Outcome.FIXED
                }
            }
        }
        end(req.tool, req.language, outcome)
    }

    /** A second tap: the run stops, and the notice says so. */
    private fun stop() {
        val req = request ?: return
        stopQuietly()
        end(req.tool, req.language, Outcome.STOPPED)
    }

    /** Stops the run without a notice; [notify] tells the host, unless another tap follows at once. */
    private fun stopQuietly(notify: Boolean = true) {
        runner.stop()
        request = null
        if (running != null) {
            running = null
            if (notify) host.runningChanged(null)
        }
    }

    /** Puts the original text back, while the field still holds exactly what the fix put there. */
    private fun undo() {
        val last = applied ?: return
        applied = null
        lastFix = null
        val field = readField(RewriteEdit.windowFor(last.edit.replacement.length))
        val ic = host.inputConnection
        val outcome = if (field == null || ic == null || !RewriteEdit.canUndo(field, last.edit)) {
            Outcome.CANNOT_UNDO
        } else if (!write(ic, field, RewriteEdit.undo(last.edit, last.original))) {
            Outcome.CANNOT_UNDO
        } else {
            Outcome.UNDONE
        }
        DebugLog.event("quick_fix_undo", "outcome" to outcome.logName)
        show(null, outcome)
    }

    /** The tap is over: the button goes back, the notice tells how it went, and the log notes it. */
    private fun end(tool: Tool, language: String, outcome: Outcome, message: String? = null) {
        request = null
        running = null
        // Also when it never ran (an empty field, no model): the tap is over either way.
        host.runningChanged(null)
        DebugLog.event("quick_fix", "tool" to tool.name.lowercase(), "outcome" to outcome.logName, "lang" to language)
        show(tool, outcome, message)
    }

    private fun show(tool: Tool?, outcome: Outcome, message: String? = null) {
        val notice = QuickFix.notice(tool ?: Tool.FIX_ERRORS, outcome)
        val text = context.getString(notice.text, RewriteEdit.MAX_CHARS)
        // The same argument: "Too long: select up to 1500 characters" is read out with its number too.
        // A failed run's whole message is read out: the toolbar's one line has only its short form (#883).
        val description = if (notice.description != 0) context.getString(notice.description, RewriteEdit.MAX_CHARS) else message ?: text
        main.removeCallbacks(hideNotice)
        noticeAction = notice.action
        host.showNotice(text, description)
        if (notice.millis > 0) main.postDelayed(hideNotice, notice.millis)
    }

    /** Takes the notice away; with it goes the Undo chip (the editor's own undo stays). */
    private fun clearNotice() {
        main.removeCallbacks(hideNotice)
        if (noticeAction == null) return
        noticeAction = null
        applied = null
        host.showNotice(null, null)
    }

    /**
     * Ends the word being typed and writes [edit] where [field] has its text, if the editor shows that
     * text there ([RewriteEdit.write], #842); false when not written. The reported selection is taken
     * before the word ends: that edit leaves it unreported, though the cursor stays.
     */
    private fun write(ic: InputConnection, field: RewriteEdit.Field, edit: Edit): Boolean {
        val reported = host.reportedSelection
        host.finishWord()
        return RewriteEdit.write(ic, field, edit, reported)
    }

    private fun readField(window: Int = RewriteEdit.WINDOW): RewriteEdit.Field? =
        RewriteEdit.read(host.inputConnection, host.selStart, host.selEnd, window, host.reportedSelection != null)
}
