package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.view.inputmethod.InputConnection
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.AiRun
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Edit
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Pick
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Scope
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.OwnPrompt
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy
import com.github.dm17ryk.smartaikeyboard.settings.label
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.ui.OldPhoneIcons
import com.github.dm17ryk.smartaikeyboard.ui.StylePanelView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * Runs the Fix & style panel (#127, #133): reads the selection or the whole field, runs the chosen
 * style on the on-device model, streams the answer into the panel, and puts it into the field (Insert
 * replaces the text, Add goes after it, Undo takes the last one back). Everything runs on the phone.
 * A hot phone (#148, ThermalPolicy) slows the model down or pauses it. The answer language and the style
 * are chosen in two drop-down menus (#207, [StylePanelMenus]). "Your own" (#328) runs the user's own
 * instruction instead of a style ([OwnPrompt]), on the same text and into the same language; the recent
 * instructions are offered as chips and kept only where the keyboard may remember things.
 */
class StylePanelController(
    private val context: Context,
    private val host: Host,
    /** The model runs, shared in code with the one-tap tools (#289). */
    private val runner: StyleEngine = StyleRunner(context),
) {

    /** What the panel needs from the keyboard service. */
    interface Host {
        val inputConnection: InputConnection?
        /** The selection as the editor last reported it (absolute; -1 when unknown). */
        val selStart: Int
        val selEnd: Int
        /** The selection as the editor last reported it, with no edit sent since; null when not so ([RewriteEdit.write]). */
        val reportedSelection: IntRange? get() = null
        /** Whether the field takes line breaks ([RewriteEdit.isMultiLine]); a poem goes on one line otherwise. */
        val multiLine: Boolean
        /** Ends the word being typed, so the field holds plain text. */
        fun finishWord()
        /** Opens Settings → On-device AI (the model is not downloaded yet). */
        fun openAiSettings()
        fun feedback(v: View)
        fun close()
        /** Shows the keys with the menus' search line above them; until [stopTyping], keys type the search. */
        fun startTyping()
        /** Puts the panel back in place of the keys, as it was. */
        fun stopTyping()
        /**
         * Whether the keyboard may keep things for this field (Incognito.rememberAllowed): false in
         * incognito and in a field that asks for no learning. The recent own instructions (#328) are
         * kept only then.
         */
        val remembers: Boolean
        /** Opens the report of a bad AI result (#676). */
        fun report(result: AiResult)
        /** Runs [block], one tap on the field's text, within a tap's read limit ([ReadLimit.TAP_LIMIT_MS], #808): its reads wait for the app no longer than that in all. */
        fun <T> limited(block: () -> T): T = block()
    }

    private class Applied(val edit: Edit, val original: String, val scopeBefore: Scope)

    /** The model of the answer on screen: its format cleans the answer, its name is shown (#327). */
    private var model = runner.model
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    /** The recent own instructions (#328): words the user typed, so a file of their own, left out of backups. */
    private val ownPrefs = context.getSharedPreferences(OWN_PREFS, Context.MODE_PRIVATE)

    private var targets = listOf(StylePanelLogic.SAME_LANGUAGE)
    private var target = 0
    private var style = Style.DEFAULT
    private var scope: Scope? = null
    private var answer = ""
    /** The model writes an answer now; the main button shows Stop. */
    var running = false
        private set
    private var applied: Applied? = null

    /** "Your own" is chosen (#328): the panel runs [instruction], not [style]. */
    private var own = false
    /** The user's own instruction, as typed; kept only in memory, and only while the panel is open. */
    private var instruction = ""
    /** The keys type [instruction] now, through [inputBar]; [typedBefore] comes back on Cancel. */
    private var typingOwn = false
    private var typedBefore = ""
    /** The instruction about to run came from a recent chip: for the log. */
    private var fromRecent = false
    /**
     * [instruction] was typed, all or in part, where the keyboard may not remember (incognito, a no-learning
     * field): it never joins the recent ones, also when it runs after that ends. [privateBefore] comes back
     * with [typedBefore] on Cancel.
     */
    private var instructionPrivate = false
    private var privateBefore = false
    /** Recent instructions deleted while the current run goes on: its end must not bring them back. */
    private var forgottenDuringRun = emptyList<String>()
    /** The recent own instructions, newest first ([RecentInstructions]). */
    private var recent = emptyList<String>()

    val view = StylePanelView(context).also { v ->
        v.onAbc = { host.close() }
        v.onAction = { if (running) stop(context.getString(R.string.panel_stopped)) else run() }
        v.onInsert = { host.limited { put("insert") { s, text -> RewriteEdit.insert(s, text) } } }
        v.onAdd = { host.limited { put("add") { s, text -> RewriteEdit.add(s, text) } } }
        v.onUndo = { host.limited { undo() } }
        v.onOwnField = { startOwnTyping() }
        v.onRecent = { i -> recent.getOrNull(i)?.let { runRecent(it) } }
        v.onForgetRecent = { i -> recent.getOrNull(i)?.let { forgetRecent(it) } }
        v.onReport = { report() }
        v.feedback = { host.feedback(it) }
    }

    /** The language and style drop-downs (#207). */
    private val menus = StylePanelMenus(context, view, object : StylePanelMenus.Host {
        override fun startTyping() = host.startTyping()
        override fun stopTyping() = host.stopTyping()
        override fun feedback(v: View) = host.feedback(v)
    }).also { m ->
        m.currentTarget = { targets[target] }
        m.currentStyle = { style }
        m.currentOwn = { own }
        m.onTarget = { t -> chooseTarget(t) }
        m.onStyle = { s -> chooseStyle(s) }
        m.onOwn = { chooseOwn() }
    }

    /**
     * The line the menus' search and the own instruction (#328) are typed into, over the suggestions while
     * the keys type it. Its buttons serve the one being typed.
     */
    val inputBar = menus.inputBar.also { bar ->
        val searchCancel = bar.onCancel
        val searchDone = bar.onDone
        val searchMatch = bar.onMatch
        bar.onCancel = { if (typingOwn) cancelOwnTyping() else searchCancel() }
        bar.onDone = { if (typingOwn) doneOwnTyping() else searchDone() }
        bar.onMatch = { i -> if (!typingOwn) searchMatch(i) }
    }

    /** The keys type into the language search (see [StylePanelMenus]) or the own instruction. */
    val searching get() = typingOwn || menus.searching

    fun type(text: String) = if (typingOwn) editInstruction { it + text } else menus.type(text)
    fun backspace() = if (typingOwn) editInstruction { TranslateLogic.backspace(it) } else menus.backspace()
    fun deleteWord() = if (typingOwn) editInstruction { TranslateLogic.deleteWord(it) } else menus.deleteWord()
    fun doneTyping() = if (typingOwn) doneOwnTyping() else menus.doneTyping()

    /** Whether the own instruction being typed starts a sentence, for the keys' Shift: only when it is empty. */
    fun startsSentence() = typingOwn && instruction.isBlank()

    /** Back: ends the typing or the search, or closes an open menu; false when there was none. */
    fun back(): Boolean {
        if (typingOwn) {
            cancelOwnTyping()
            return true
        }
        return menus.back()
    }

    /** Whether Back has something to close here: the typing, the search or an open menu. */
    val canGoBack get() = typingOwn || menus.searching || view.openMenu != null

    /** Called each time the panel opens: [keyboardCodes] are the keyboard's languages ("en", "ru"…). */
    fun open(keyboardCodes: List<String>) {
        targets = StylePanelLogic.targets(keyboardCodes)
        menus.targets = targets
        menus.close()
        // Saved as the code; older versions saved the English name.
        val saved = prefs.getString(KEY_TARGET, null)
        target = targets.indexOfFirst { it.code == saved || (it.code != null && it.language == saved) }.coerceAtLeast(0)
        val savedName = prefs.getString(KEY_STYLE, null)
        val savedStyle = Style.entries.firstOrNull { it.name == savedName } ?: Style.DEFAULT
        style = StyleMenu.styleAfterTarget(savedStyle, targets[target].code)
        // "Your own" comes back chosen, with an empty field: the instruction itself is never saved.
        own = savedName == OWN
        typingOwn = false
        instruction = ""
        instructionPrivate = false
        recent = RecentInstructions.parse(ownPrefs.getString(KEY_OWN_RECENT, null))
        showChoices()
        answer = ""
        applied = null
        // The word being typed stays open: it ends when an answer goes into the field (#940).
        host.limited { readScope() }
        model = runner.model
        view.showStatus(
            if (runner.modelReady) context.getString(R.string.panel_style_runs, model.displayName)
            else context.getString(R.string.panel_style_get_model, actionLabel())
        )
        refresh()
    }

    /** The panel is going away: stop a running style, close the menus. */
    fun close() {
        if (running) stop(null)
        // An answer left on screen unused (Debug mode only, #327).
        if (answer.isNotEmpty() && !answerUsed) logAction("close")
        answerUsed = true
        // The keyboard puts its keys back itself; the instruction being typed is dropped.
        if (typingOwn) {
            typingOwn = false
            instruction = typedBefore
            instructionPrivate = privateBefore
        }
        menus.close()
    }

    /** The answer on screen was inserted, added, replaced or closed: recorded once (#327). */
    private var answerUsed = false
    /** What made the answer on screen, for its `llm_result`: a style's name, or [OWN] for an own instruction. */
    private var answerStyle = ""
    /** The run that made the answer, for a report of it (#676). */
    private var answerRun: AiRun? = null

    /**
     * Debug mode only (#327): what the user did with an answer (insert, add, regenerate, undo, close),
     * which model wrote it, the style and the languages; never the text.
     */
    private fun logAction(action: String) {
        DebugLog.event(
            "llm_result", "action" to action, "model" to model.id, "sha" to model.shaPrefix,
            "quant" to model.quantisation, "style" to answerStyle, "into" to promptTarget(scope?.text),
            "from" to StylePanelLogic.guessLanguage(scope?.text),
        )
    }

    /** The keyboard hid: on a hot phone the model is unloaded now, so it holds no memory or power (#645). */
    fun keyboardHidden() {
        close()
        runner.keyboardHidden()
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        view.applyTheme(theme, keys)
        menus.inputBar.applyTheme(theme)
    }

    fun destroy() {
        close()
        runner.destroy()
    }

    private fun readScope() {
        scope = null
        val field = RewriteEdit.pickable(readField())
        if (field == null) {
            view.showAnswer(context.getString(R.string.panel_style_unreadable), hint = true)
            return
        }
        when (val pick = RewriteEdit.pick(field)) {
            is Pick.Ok -> {
                scope = pick.scope
                view.showAnswer(pick.scope.text, hint = true)
            }
            Pick.Empty -> view.showAnswer(context.getString(R.string.panel_style_empty), hint = true)
            Pick.TooLong -> view.showAnswer(context.getString(R.string.panel_too_long, RewriteEdit.MAX_CHARS), hint = true)
        }
    }

    /** The field around the cursor, [window] characters on each side (more when checking a long answer). */
    private fun readField(window: Int = RewriteEdit.WINDOW): RewriteEdit.Field? =
        RewriteEdit.read(host.inputConnection, host.selStart, host.selEnd, window, host.reportedSelection != null)

    /** Another answer language: a slang that does not write it gives way to the default style (#207). */
    private fun chooseTarget(chosen: StylePanelLogic.Target) {
        target = targets.indexOf(chosen).coerceAtLeast(0)
        style = StyleMenu.styleAfterTarget(style, targets[target].code)
        saveChoices()
        rerunIfShown()
    }

    /** A pick only selects; the main button runs it. A slang brings its own answer language (#207). */
    private fun chooseStyle(chosen: Style) {
        own = false
        style = chosen
        val code = StyleMenu.targetAfterStyle(chosen, targets[target].code)
        if (code != targets[target].code) {
            target = targets.indexOfFirst { it.code == code }.takeIf { it >= 0 } ?: target
        }
        saveChoices()
        rerunIfShown()
    }

    private fun saveChoices() {
        prefs.edit().putString(KEY_TARGET, targets[target].code).putString(KEY_STYLE, if (own) OWN else style.name).apply()
        showChoices()
    }

    /**
     * The two drop-down buttons: "Same language ▾" or "🇷🇺 Русский ▾", and "Fix errors ▾" or "✎ Your own ▾";
     * for "Your own" also its field and the recent instructions (#328).
     */
    private fun showChoices() {
        val t = targets[target]
        val language = t.code?.let { "${OldPhoneIcons.shown(TranslateLogic.flag(it))} ${t.label}" } ?: context.getString(R.string.ai_lang_same)
        val styleLabel = if (own) "✎ ${context.getString(R.string.style_own)}" else StylePanelLogic.chipLabel(style, style.label(context))
        view.setChoices(language, styleLabel)
        showOwn()
    }

    private fun showOwn() = view.showOwn(instruction.takeIf { own }, recent)

    /**
     * The language the prompt asks for (null: a rewrite in the text's language); see [StylePanelLogic.promptTarget].
     * An own instruction answers in the To language as chosen.
     */
    private fun promptTarget(text: String?): String? =
        if (own) targets[target].language
        else StylePanelLogic.promptTarget(style, targets[target], StylePanelLogic.guessLanguage(text))

    // ------------------------------------------------------------------ your own instruction (#328)

    /** "Your own" picked: its field shows; with no recent instruction to tap, the keys come up to type one. */
    private fun chooseOwn() {
        own = true
        saveChoices()
        if (instruction.isNotBlank()) {
            rerunIfShown()
            return
        }
        // Nothing to run yet: the last style's answer, or the one on its way, goes, so Insert cannot
        // put it in under "Your own".
        dropAnswer()
        if (recent.isEmpty()) startOwnTyping()
    }

    /** Stops a run on its way and clears the answer: the text shows again, and Insert has nothing to put in. */
    private fun dropAnswer() {
        if (running) stop(null)
        answer = ""
        scope?.let { view.showAnswer(it.text, hint = true) }
        refresh()
    }

    /** The keys type the instruction, on the line over them; the field is not touched. */
    private fun startOwnTyping() {
        if (typingOwn) return
        menus.close()
        typingOwn = true
        typedBefore = instruction
        privateBefore = instructionPrivate
        if (!host.remembers) instructionPrivate = true
        inputBar.showInstruction(instruction)
        host.startTyping()
    }

    private fun editInstruction(change: (String) -> String) {
        if (!typingOwn) return
        if (!host.remembers) instructionPrivate = true
        // One line: Enter runs it, so a line break never gets here.
        instruction = change(instruction).take(OwnPrompt.MAX_CHARS)
        inputBar.showInstruction(instruction)
    }

    /** Done or Enter: back to the panel, and the instruction runs. */
    private fun doneOwnTyping() {
        if (!typingOwn) return
        typingOwn = false
        instruction = OwnPrompt.clean(instruction)
        host.stopTyping()
        showOwn()
        // An emptied instruction replaced the one the answer was made with: that answer goes too.
        if (instruction.isNotEmpty()) run() else dropAnswer()
    }

    /** Cancel or Back: back to the panel with the instruction as it was. */
    private fun cancelOwnTyping() {
        if (!typingOwn) return
        typingOwn = false
        instruction = typedBefore
        instructionPrivate = privateBefore
        host.stopTyping()
        showOwn()
        refresh()
    }

    /** A recent instruction tapped: it runs at once. */
    private fun runRecent(chosen: String) {
        instruction = chosen
        // Already among the recent ones: it was kept where the keyboard could remember.
        instructionPrivate = false
        fromRecent = true
        showOwn()
        run()
    }

    private fun forgetRecent(chosen: String) {
        recent = RecentInstructions.forget(recent, chosen)
        if (running) forgottenDuringRun = forgottenDuringRun + chosen
        ownPrefs.edit().putString(KEY_OWN_RECENT, RecentInstructions.format(recent)).apply()
        showOwn()
    }

    /** After an answer: the instruction joins the recent ones, unless the keyboard may not keep it. */
    private fun rememberInstruction(used: String) {
        recent = RecentInstructions.remember(recent, used)
        ownPrefs.edit().putString(KEY_OWN_RECENT, RecentInstructions.format(recent)).apply()
        showOwn()
    }

    /** With an answer on screen (or on its way), a new choice runs at once, so answers are easy to compare. */
    private fun rerunIfShown() {
        // "Your own" with no instruction yet waits for one: a new language does not bring up the keys.
        val waiting = own && instruction.isBlank()
        if (!waiting && (running || answer.isNotEmpty())) run() else refresh()
    }

    private fun run() {
        // No usable text when the panel opened (empty, or too long): the user may have selected a part since.
        if (scope == null) host.limited { readScope() }
        val chosen = style
        // Only this run came from a recent chip, also when it stops before it starts.
        val tappedRecent = fromRecent
        fromRecent = false
        // "Your own" with nothing typed yet: the keys come up to type it.
        val ownInstruction = if (own) instruction.takeIf { it.isNotBlank() } ?: return startOwnTyping() else null
        val text = scope?.text ?: return
        if (!runner.modelReady) {
            host.openAiSettings()
            return
        }
        if (running) stop(null)
        if (answer.isNotEmpty() && !answerUsed) logAction("regenerate")
        val into = promptTarget(text)
        // Incognito when the run began counts too: switching it off meanwhile keeps the instruction unsaved.
        // So does incognito while it was typed.
        val mayRemember = host.remembers && !(ownInstruction != null && instructionPrivate)
        // Running before the start: when the model process cannot be reached, the runner ends the run
        // (onError) before start returns, and nothing after it may show the panel running again.
        val previous = answer
        val previousModel = model
        model = runner.model
        answerUsed = false
        val previousStyle = answerStyle
        val previousRun = answerRun
        answerStyle = if (ownInstruction != null) OWN else chosen.name
        answerRun = AiRun(StylePanelLogic.reportName(chosen.takeIf { ownInstruction == null }, into), mayRemember)
        answer = ""
        forgottenDuringRun = emptyList()
        running = true
        view.showAnswer("")
        view.showStatus(context.getString(R.string.panel_starting))
        refresh()
        // The runner sees only the latest run's callbacks: a stopped one is never shown here.
        var run = 0
        val listener = object : LlmClient.Listener {
            override fun onLoading() = view.showStatus(context.getString(R.string.panel_loading_model))

            override fun onLoaded(device: String, millis: Long) = view.showStatus(StylePanelLogic.onPhone(device, model.displayName, context.getString(R.string.panel_on_phone)))

            override fun onPiece(text: String) {
                answer += text
                view.showAnswer(model.format.clean(answer))
            }

            /**
             * [slowed] is what the service applied, not this panel's reading before the model loaded. An
             * answer [cutOff] at its length limit stays on screen to check before Insert, with a note.
             */
            override fun onDone(stats: NativeLlm.Stats?, slowed: Boolean, cutOff: Boolean) {
                running = false
                answerRun?.check(host.remembers)
                // A chip deleted while this ran stays deleted.
                val forgotten = forgottenDuringRun.any { ownInstruction != null && RecentInstructions.same(it, ownInstruction) }
                if (ownInstruction != null && mayRemember && host.remembers && !forgotten) rememberInstruction(ownInstruction)
                refresh()
                runner.status { s ->
                    if (!runner.isCurrent(run)) return@status
                    val seconds = stats?.let { " · %.1f s".format((it.promptMs + it.outputMs) / 1000.0) }.orEmpty()
                    val warm = if (slowed) " · " + context.getString(R.string.panel_warm) else ""
                    val cut = if (cutOff) " · " + context.getString(R.string.panel_cut_off) else ""
                    // A playful style or slang (#150): a small model knows it poorly, so say so.
                    val funNote = if (ownInstruction == null && chosen.forFun) "${context.getString(R.string.fun_note)} · " else ""
                    view.showStatus(funNote + StylePanelLogic.onPhone(s.loadedDevice, model.displayName, context.getString(R.string.panel_on_phone)) + seconds + warm + cut)
                }
            }

            override fun onError(message: String) = failed(message)

            /** The service flags a heat stop (LlmProtocol.KEY_HOT); the panel chooses the words. */
            override fun onHot() = failed(context.getString(R.string.ai_error_hot))

            private fun failed(message: String) {
                running = false
                view.showStatus(message)
                refresh()
            }
        }
        val started = if (ownInstruction != null) {
            // Debug mode: that an own instruction ran, and its length, never its words.
            DebugLog.event("style_own", "chars" to ownInstruction.length, "recent" to tappedRecent, "translate" to (into != null))
            runner.startOwn(ownInstruction, into, text, listener)
        } else {
            runner.start(chosen, into, text, listener)
        }
        if (started == null) {
            // Too hot to start: nothing runs, and the listener hears nothing. The panel shows what it
            // showed before, and a new target or style must still show its own button label.
            running = false
            answer = previous
            model = previousModel
            answerStyle = previousStyle
            answerRun = previousRun
            if (previous.isEmpty()) view.showAnswer(text, hint = true) else view.showAnswer(model.format.clean(previous))
            view.showStatus(context.getString(R.string.ai_error_hot))
            refresh()
            return
        }
        run = started    }

    /** Stops the running style; [note] replaces the status line when given. */
    private fun stop(note: String?) {
        runner.stop()
        running = false
        note?.let { view.showStatus(it) }
        refresh()
    }

    private fun put(action: String, make: (Scope, String) -> Edit) {
        val s = scope ?: return
        // A poem keeps its line breaks and indents (#282), unless the field has one line.
        val text = RewriteEdit.forField(model.format.clean(answer), host.multiLine)
        if (text.isEmpty() || running) return
        // The field may have changed since the panel read it (a paste from the toolbar, another app):
        // write only over the text the answer was made from.
        val field = readField(RewriteEdit.windowFor(s.text.length))
        if (field == null || !RewriteEdit.stillHolds(field, s)) {
            answer = ""
            applied = null
            readScope()
            view.showStatus(context.getString(R.string.panel_pick_again))
            refresh()
            return
        }
        val edit = make(s, text)
        // A second Insert of the same answer changes nothing; keep the undo record of the first.
        if (RewriteEdit.changesNothing(s, edit)) {
            view.showStatus(context.getString(R.string.panel_already_inserted))
            return
        }
        val ic = host.inputConnection ?: return
        if (!write(ic, field, edit)) {
            // The editor does not show the text there (#842): nothing is written, and the answer stays
            // on the panel for another Insert or Add.
            view.showStatus(context.getString(R.string.panel_nothing_put))
            refresh()
            return
        }
        logAction(action)
        answerUsed = true
        applied = Applied(edit, RewriteEdit.replaced(s, edit), s)
        // After Insert the answer is the text the next style works on (if it is not too long for one);
        // after Add the text stays.
        if (edit.start != edit.end) {
            scope = Scope(edit.start, edit.start + edit.replacement.length, edit.replacement)
                .takeIf { edit.replacement.length <= RewriteEdit.MAX_CHARS }
        }
        view.showStatus(context.getString(if (edit.start == edit.end) R.string.panel_added_after else R.string.panel_inserted))
        refresh()
    }

    private fun undo() {
        val last = applied ?: return
        applied = null
        val field = readField(RewriteEdit.windowFor(last.edit.replacement.length))
        val ic = host.inputConnection
        if (field == null || ic == null || !RewriteEdit.canUndo(field, last.edit) || !write(ic, field, RewriteEdit.undo(last.edit, last.original))) {
            view.showStatus(context.getString(R.string.panel_no_undo))
        } else {
            logAction("undo")
            scope = last.scopeBefore
            view.showStatus(context.getString(R.string.panel_undone))
        }
        refresh()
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

    private fun refresh() {
        val hasAnswer = model.format.clean(answer).isNotBlank()
        view.setActions(
            running = running,
            actionLabel = actionLabel(),
            canApply = scope != null && hasAnswer,
            canUndo = applied != null,
        )
        view.setReportable(hasAnswer && !running)
    }

    /** Report this result (#676): the answer on screen, its text only where it may be offered. */
    private fun report() {
        val text = model.format.clean(answer)
        if (running || text.isBlank()) return
        answerRun?.let { host.report(it.result(text, host.remembers)) }
    }

    private fun actionLabel() =
        context.getString(
            if (own) R.string.style_own_action else when (style.action(translating = promptTarget(scope?.text) != null)) {
                Style.Action.TRANSLATE -> R.string.undo_menu_translate
                Style.Action.FIX -> R.string.style_fix_button
                Style.Action.REWRITE -> R.string.undo_menu_rewrite
            },
        )

    companion object {
        /** The panel's last target language and style; Restore defaults keeps the language (see SettingsReset). */
        const val PREFS = "style_panel"
        const val KEY_TARGET = "target"
        const val KEY_STYLE = "style"
        /**
         * The recent own instructions (#328), one per line, in a file of their own: left out of backups
         * (backup_rules.xml), and kept by Restore defaults, as Translate's recent pairs are.
         */
        const val OWN_PREFS = "own_instructions"
        const val KEY_OWN_RECENT = "recent"
        /** [KEY_STYLE] when "Your own" is chosen. */
        const val OWN = "OWN"
    }
}
