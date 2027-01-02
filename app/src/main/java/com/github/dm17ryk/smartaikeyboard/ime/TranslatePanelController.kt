package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.view.inputmethod.InputConnection
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.AiRun
import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit.Pick
import com.github.dm17ryk.smartaikeyboard.translate.AiTranslator
import com.github.dm17ryk.smartaikeyboard.translate.EncoderTranslator
import com.github.dm17ryk.smartaikeyboard.translate.FigletFonts
import com.github.dm17ryk.smartaikeyboard.translate.FunTargets
import com.github.dm17ryk.smartaikeyboard.translate.LanguageDetector
import com.github.dm17ryk.smartaikeyboard.translate.LanguageSearch
import com.github.dm17ryk.smartaikeyboard.translate.LlmTranslator
import com.github.dm17ryk.smartaikeyboard.translate.MlKitStart
import com.github.dm17ryk.smartaikeyboard.translate.MlKitTranslator
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.AfterDownload
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.DETECT
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.Engine
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.LangPair
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.MenuItem
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.Route
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.Source
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.TypingEnd
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.Use
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic.Why
import com.github.dm17ryk.smartaikeyboard.translate.TranslatePrefs
import com.github.dm17ryk.smartaikeyboard.translate.Translator
import com.github.dm17ryk.smartaikeyboard.ui.OldPhoneIcons
import com.github.dm17ryk.smartaikeyboard.ui.TranslateInputBar
import com.github.dm17ryk.smartaikeyboard.ui.TranslatePanelView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import java.util.Locale

/**
 * Runs the Translate panel (#149): reads the selection or the whole field (or a text typed with Type),
 * translates it with ML Kit's language packs or the on-device AI model, and shows the answer as it comes.
 * Copy puts the answer on the clipboard; Use puts it in place of the text it came from, and nothing else.
 * Language packs are downloaded from Google only when the user taps Download.
 */
class TranslatePanelController(
    private val context: Context,
    private val host: Host,
    private val llm: AiTranslator = LlmTranslator(context),
) {

    /** What the panel needs from the keyboard service. */
    interface Host {
        val inputConnection: InputConnection?
        /** The selection as the editor last reported it (absolute; -1 when unknown). */
        val selStart: Int
        val selEnd: Int
        /** The selection as the editor last reported it, with no edit sent since; null when not so ([RewriteEdit.write]). */
        val reportedSelection: IntRange? get() = null
        /** Ends the word being typed, so the field holds plain text. */
        fun finishWord()
        /** Opens Settings → On-device AI (the AI model is not downloaded yet). */
        fun openAiSettings()
        fun feedback(v: View)
        fun close()
        /** Shows the keys with [inputBar] above them; until [stopTyping], keys go to the panel, not the field. */
        fun startTyping()
        /** Puts the panel back in place of the keys, as it was. */
        fun stopTyping()
        /** False in incognito (#36): the language pairs used are not added to the recent ones. */
        val remembers: Boolean
        /** Opens the report of a bad AI result (#676). */
        fun report(result: AiResult)
        /** Runs [block], one tap on the field's text, within a tap's read limit ([ReadLimit.TAP_LIMIT_MS], #808): its reads wait for the app no longer than that in all. */
        fun <T> limited(block: () -> T): T = block()
    }

    /** What the row under the answer does: download packs, or open the AI settings. */
    private enum class RowAction { PACKS, AI_SETTINGS }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mlkit = MlKitTranslator(context)
    /** Runes, Morse, Braille, leet and upside-down text (#150): plain tables, never the AI model. */
    private val encoders = EncoderTranslator(context.getString(R.string.translate_encoder_note))

    init {
        // The ASCII-art banners' fonts (#217): read from the app's assets on first use.
        val assets = context.applicationContext.assets
        FigletFonts.install { path -> assets.open(path).use { it.readBytes().toString(Charsets.ISO_8859_1) } }
    }
    private val detector = LanguageDetector()
    /** The languages ML Kit has packs for. */
    private val fast by lazy { MlKitTranslator.languages() }

    private var keyboardCodes = emptyList<String>()
    private var pair = LangPair(DETECT, "en")
    private var recent = emptyList<LangPair>()
    private var engine = Engine.FAST
    private var wifiOnly = true
    /** The text being translated. Use never changes it: see [applied]. */
    private var source: Source? = null
    /** The field text the last Use wrote (the answer in place of [source]); the next Use replaces it. */
    private var applied: RewriteEdit.Scope? = null
    /** What Detect found in the text; null before, or when it was not sure. */
    private var detected: String? = null
    private var answer = ""
    /** The run that made the answer, for a report of it (#676). Null unless the AI model did. */
    private var answerRun: AiRun? = null
    /** Google's packs made the answer: its badge must stand next to it (#917). */
    private var googleAnswer = false
    /** The answer last put in at the cursor (a typed text), so a second Use does not add it twice. */
    private var insertedAnswer: String? = null
    /** The answer is being written (Stop shows; Copy and Use wait). */
    private var running = false
    /** A detection or translation has started and not ended (done, failed, asked for packs, or explained). */
    private var busy = false
    /** Type stopped an unfinished detection or translation, or the ask for packs: run again if nothing is typed. */
    private var interruptedByTyping = false
    private var active: Translator? = null
    /** Bumped for every run and stop, so the callbacks of an older run are ignored. */
    private var generation = 0
    /** The run that last asked for packs: a finished download acts only while that ask is on screen. */
    private var askingRun = NO_RUN
    private var shown = false
    private var typing = false
    private var typed = ""
    private var downloading = false
    private var missingPacks = emptyList<String>()
    private var rowAction = RowAction.PACKS
    private var menuItems = emptyList<MenuItem>()
    private var menuForFrom = true
    /** The keys type into the menu's search field (#198), through [inputBar], never into the app's field. */
    private var searching = false
    /** What the menu's search field holds. */
    private var query = ""
    /** The languages the search line offers while the query is typed. */
    private var searchMatches = emptyList<String>()

    val view = TranslatePanelView(context).also { v ->
        v.onAbc = { host.close() }
        v.onFrom = { openMenu(forFrom = true) }
        v.onTo = { openMenu(forFrom = false) }
        v.onSwap = { swap() }
        v.onEngine = { toggleEngine() }
        v.onType = { startTyping() }
        v.onCopy = { copy() }
        v.onUse = { host.limited { use() } }
        v.onStop = { stop(context.getString(R.string.panel_stopped)) }
        v.onDownload = { if (rowAction == RowAction.PACKS) download() else host.openAiSettings() }
        v.onWifiOnly = { toggleWifiOnly() }
        v.onReport = { report() }
        v.onMenuPick = { i -> pick(i) }
        v.onMenuClose = { v.hideMenu() }
        v.onMenuSearch = { startSearch() }
        v.onMenuSearchClear = { query = ""; showMenu() }
        v.feedback = { host.feedback(it) }
    }

    val inputBar = TranslateInputBar(context).also { b ->
        b.onCancel = { cancelTyping() }
        b.onDone = { doneTyping() }
        b.onMatch = { i -> pickMatch(i) }
        b.feedback = { host.feedback(it) }
    }

    /** Called each time the panel opens: [keyboardCodes] are the keyboard's languages ("en", "ru"…). */
    fun open(keyboardCodes: List<String>) {
        // ML Kit does not start with the app; the first open of this panel starts it, before any ML Kit call.
        MlKitStart.ensure(context)
        this.keyboardCodes = keyboardCodes.map { it.lowercase(Locale.ROOT) }
        pair = TranslateLogic.parse(prefs.getString(KEY_PAIR, null)) ?: TranslateLogic.defaultPair(this.keyboardCodes)
        recent = TranslateLogic.parseRecent(prefs.getString(KEY_RECENT, null))
        engine = if (prefs.getString(KEY_ENGINE, null) == Engine.AI.name) Engine.AI else Engine.FAST
        wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true)
        shown = true
        typing = false
        searching = false
        interruptedByTyping = false
        detected = null
        answer = ""
        insertedAnswer = null
        view.hideMenu()
        // The word being typed stays open: it ends when an answer goes into the field (#940).
        host.limited { readSource() }
        translate()
    }

    /** The panel is going away (or the keyboard hides): stop a running translation and typing. */
    fun close() {
        shown = false
        typing = false
        searching = false
        interruptedByTyping = false
        stopRun()
        view.hideMenu()
    }

    /** The keyboard hid: on a hot phone the AI model is unloaded now (#148, #645). */
    fun keyboardHidden() {
        close()
        llm.keyboardHidden()
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        view.applyTheme(theme, keys)
        inputBar.applyTheme(theme)
    }

    fun destroy() {
        close()
        mlkit.close()
        llm.close()
        detector.close()
    }

    // ------------------------------------------------------------------ the text

    private fun readSource() {
        source = null
        applied = null
        val field = RewriteEdit.pickable(readField())
        if (field == null) {
            view.showSource(context.getString(R.string.panel_unreadable), hint = true)
            return
        }
        when (val pick = RewriteEdit.pick(field)) {
            is Pick.Ok -> {
                source = Source.FromField(pick.scope)
                view.showSource(pick.scope.text, hint = false)
            }
            Pick.Empty -> view.showSource(context.getString(R.string.panel_no_text), hint = true)
            Pick.TooLong -> view.showSource(context.getString(R.string.panel_too_long, RewriteEdit.MAX_CHARS), hint = true)
        }
    }

    /** The field around the cursor, [window] characters on each side ([RewriteEdit.read]). */
    private fun readField(window: Int = RewriteEdit.WINDOW): RewriteEdit.Field? =
        RewriteEdit.read(host.inputConnection, host.selStart, host.selEnd, window, host.reportedSelection != null)

    // ------------------------------------------------------------------ translating

    /** Translates the text with the current pair; with Detect, finds the text's language first. */
    private fun translate() {
        stopRun()
        answer = ""
        insertedAnswer = null
        view.showDownload(null, wifiOnly = null, downloading = false)
        refresh()
        val src = source
        if (src == null) {
            view.showAnswer("", hint = true)
            view.showStatus("")
            return
        }
        busy = true
        val run = generation
        // An encoder needs no language: with Detect it runs at once, without asking ML Kit.
        if (!TranslateLogic.needsDetect(pair)) return route(run, src, pair.from.takeIf { it != DETECT })
        view.showAnswer("", hint = true)
        view.showStatus(context.getString(R.string.panel_finding_language))
        detector.detect(src.text) { code ->
            if (run != generation) return@detect
            detected = code
            refresh()
            route(run, src, code)
        }
    }

    private fun route(run: Int, src: Source, from: String?) {
        when (val r = TranslateLogic.route(from, pair.to, engine, fast, llm.ready())) {
            Route.Fast -> mlkit.missing(listOf(from!!, pair.to)) { missing ->
                if (run != generation) return@missing
                if (missing.isEmpty()) start(run, mlkit, from, src, "fast") else askDownload(run, from, missing)
            }
            is Route.Missing -> explain(r.why, from)
            Route.Ai, is Route.Encode -> {
                val translator = TranslateLogic.engineFor(r, mlkit, llm, encoders) ?: return
                start(run, translator, from, src, if (r is Route.Encode) "encoder" else "ai")
            }
        }
    }

    private fun start(run: Int, translator: Translator, from: String?, src: Source, engineName: String) {
        DebugLog.event("translate", "engine" to engineName, "from" to (from ?: "unknown"), "to" to pair.to, "chars" to src.text.length)
        // A fan language is the AI model's guess (#150): the status line says so next to the answer.
        val forFun = FunTargets.isFan(pair.to)
        // Incognito when the request began counts too: switching it off mid-run keeps the request private.
        val mayRemember = host.remembers
        answerRun = if (translator === llm) AiRun("${Tool.TRANSLATE.label} (in ${englishName(pair.to)})", mayRemember) else null
        googleAnswer = translator === mlkit
        running = true
        active = translator
        view.showAnswer("", hint = false)
        view.showStatus(context.getString(R.string.panel_translating))
        refresh()
        translator.translate(from, pair.to, src.text, object : Translator.Listener {
            override fun onStatus(text: String) {
                if (run == generation) view.showStatus(text)
            }

            override fun onPiece(answer: String) {
                if (run != generation) return
                this@TranslatePanelController.answer = answer
                view.showAnswer(answer)
            }

            override fun onDone(answer: String, note: String) {
                if (run != generation) return
                running = false
                busy = false
                answerRun?.check(host.remembers)
                this@TranslatePanelController.answer = answer
                view.showAnswer(answer)
                view.showStatus(if (forFun) "${context.getString(R.string.fun_note)} · $note" else note)
                if (mayRemember && host.remembers) {
                    recent = TranslateLogic.remember(recent, pair)
                    prefs.edit().putString(KEY_RECENT, TranslateLogic.formatRecent(recent)).apply()
                }
                refresh()
            }

            override fun onError(message: String) {
                if (run != generation) return
                running = false
                busy = false
                view.showStatus(message)
                refresh()
            }
        })
    }

    /** Stops the running detection and translation; [note] replaces the status line. */
    private fun stop(note: String) {
        stopRun()
        view.showStatus(note)
        refresh()
    }

    private fun stopRun() {
        active?.cancel()
        active = null
        detector.cancel()
        generation++
        running = false
        busy = false
    }

    /** ML Kit has the pair, but its packs are not on the phone: ask before downloading anything. */
    private fun askDownload(run: Int, from: String, missing: List<String>) {
        busy = false
        askingRun = run
        missingPacks = missing
        rowAction = RowAction.PACKS
        val names = missing.joinToString { languageName(context, it) }
        view.showAnswer(
            context.getString(R.string.panel_needs_pack, languageName(context, from), languageName(context, pair.to), names),
            hint = true,
        )
        showDownloadRow()
        view.showStatus(if (downloading) downloadingNote() else context.getString(R.string.panel_download_waiting))
    }

    private fun showDownloadRow() = view.showDownload(
        packsLabel(context, missingPacks), wifiOnly, downloading,
    )

    private fun download() {
        if (downloading || missingPacks.isEmpty()) return
        downloading = true
        val packs = missingPacks
        DebugLog.event("translate_download", "packs" to packs.joinToString(","), "wifiOnly" to wifiOnly)
        showDownloadRow()
        view.showStatus(downloadingNote())
        mlkit.download(packs, wifiOnly) { error ->
            downloading = false
            // Only while the ask for packs is still on screen: after another pair, engine, Stop, Type or
            // close, the panel belongs to a newer run, which this download must not restart or change.
            when (TranslateLogic.afterDownload(askingRun, generation, error)) {
                AfterDownload.TRANSLATE -> translate()
                AfterDownload.SHOW_ERROR -> {
                    showDownloadRow()
                    DebugLog.event("translate_download_failed", "message" to withoutAddresses(error.orEmpty()))
                    view.showStatus(context.getString(R.string.panel_download_failed))
                }
                AfterDownload.IGNORE -> Unit
            }
        }
    }

    private fun downloadingNote() = context.getString(if (wifiOnly) R.string.panel_downloading_wifi else R.string.panel_downloading)

    private fun toggleWifiOnly() {
        wifiOnly = !wifiOnly
        prefs.edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply()
        showDownloadRow()
    }

    /** Nothing can translate this pair now: say what is missing. */
    private fun explain(why: Why, from: String?) {
        busy = false
        val text = when (why) {
            Why.SAME_LANGUAGE ->
                if (pair.from == DETECT) context.getString(R.string.panel_already_in, languageName(context, pair.to))
                else context.getString(R.string.panel_same_language)
            Why.UNKNOWN_SOURCE -> context.getString(R.string.panel_unknown_language)
            Why.AI_MODEL_CHOSEN -> context.getString(R.string.panel_get_ai_or_fast)
            Why.AI_MODEL_FOR_LANGUAGE -> {
                val lacking = listOfNotNull(from, pair.to).filter { it !in fast }.joinToString { languageName(context, it) }
                context.getString(R.string.panel_get_ai_for_language, lacking)
            }
        }
        view.showAnswer(text, hint = true)
        view.showStatus("")
        if (why == Why.AI_MODEL_CHOSEN || why == Why.AI_MODEL_FOR_LANGUAGE) {
            rowAction = RowAction.AI_SETTINGS
            view.showDownload(context.getString(R.string.panel_open_ai), wifiOnly = null, downloading = false)
        }
    }

    // ------------------------------------------------------------------ choosing languages

    private fun openMenu(forFrom: Boolean) {
        if (view.menuOpen && forFrom == menuForFrom) return view.hideMenu()
        menuForFrom = forFrom
        query = ""
        showMenu()
    }

    /** The open menu, as the search field ([query]) filters it. */
    private fun showMenu() {
        menuItems = LanguageSearch.menu(fullMenu(), query) { searchNames(it) }
        val current = if (menuForFrom) pair.from else pair.to
        val selected = menuItems.indexOfFirst {
            (it is MenuItem.Language && it.code == current) || (it == MenuItem.Detect && current == DETECT)
        }
        view.showMenu(context.getString(if (menuForFrom) R.string.translate_from_desc else R.string.translate_to_desc), menuItems.map { menuLabel(it) }, selected, query)
    }

    private fun fullMenu(): List<MenuItem> {
        val all = TranslateLogic.languages(keyboardCodes, fast).sortedBy { languageName(context, it).lowercase() }
        return TranslateLogic.menu(menuForFrom, keyboardCodes, recent, all)
    }

    /** What the search matches a language by: its own name and its English name (and its code); an extra's aliases too. */
    private fun searchNames(code: String) = listOf(name(code), languageName(context, code), englishName(code)).distinct() + TranslateLogic.aliases(code)

    // ------------------------------------------------------------------ searching the menu (#198)

    /** The search field was tapped: the keys come back and type the query into [inputBar]. */
    private fun startSearch() {
        if (typing || searching) return
        // The panel keeps running (a translation goes on) and comes back as it was, menu open.
        searching = true
        showSearch()
        host.startTyping()
    }

    /** The search line: the query and the languages that match it, best first. */
    private fun showSearch() {
        searchMatches = if (query.isBlank()) emptyList()
        else LanguageSearch.menu(fullMenu(), query) { searchNames(it) }
            .filterIsInstance<MenuItem.Language>().map { it.code }.take(MAX_MATCHES)
        inputBar.showSearch(
            query,
            searchMatches.map { "${OldPhoneIcons.shown(TranslateLogic.flag(it))} ${name(it)}" },
            searchMatches.map { menuLabel(MenuItem.Language(it)) },
        )
    }

    private fun typeSearch(edit: (String) -> String) {
        query = edit(query).take(LanguageSearch.MAX_QUERY)
        showSearch()
    }

    /** Done or Enter: back to the menu, filtered by the query; Cancel: back to the whole menu. */
    private fun endSearch(keepQuery: Boolean) {
        searching = false
        if (!keepQuery) query = ""
        host.stopTyping()
        showMenu()
    }

    /** A language of the search line was tapped: it is picked, as in the menu. */
    private fun pickMatch(index: Int) {
        val code = searchMatches.getOrNull(index) ?: return
        if (!searching) return
        searching = false
        query = ""
        host.stopTyping()
        view.hideMenu()
        setPair(if (menuForFrom) TranslateLogic.chooseFrom(pair, code) else TranslateLogic.chooseTo(pair, code))
    }

    private fun pick(index: Int) {
        val item = menuItems.getOrNull(index) ?: return
        view.hideMenu()
        setPair(
            when (item) {
                is MenuItem.Recent -> item.pair
                MenuItem.Detect -> TranslateLogic.chooseFrom(pair, DETECT)
                is MenuItem.Language ->
                    if (menuForFrom) TranslateLogic.chooseFrom(pair, item.code) else TranslateLogic.chooseTo(pair, item.code)
            }
        )
    }

    private fun swap() {
        val next = TranslateLogic.swap(pair, detected)
        if (next == null) {
            view.showStatus(
                if (FunTargets.isExtra(pair.to)) context.getString(R.string.translate_extra_only_to, languageName(context, pair.to))
                else context.getString(R.string.panel_detect_not_found)
            )
            return
        }
        setPair(next)
    }

    /** A new pair: saved for next time, and the text is translated again. */
    private fun setPair(next: LangPair) {
        if (next.from != DETECT) detected = null
        pair = next
        prefs.edit().putString(KEY_PAIR, TranslateLogic.format(next)).apply()
        translate()
    }

    private fun toggleEngine() {
        engine = if (engine == Engine.FAST) Engine.AI else Engine.FAST
        prefs.edit().putString(KEY_ENGINE, engine.name).apply()
        translate()
    }

    // ------------------------------------------------------------------ Type

    private fun startTyping() {
        // A running request, or the ask for packs (with or without a download under way), is stopped here,
        // so it must run again if Type ends with nothing typed (see endTyping()). Run again, the ask belongs
        // to the new run, so Download, or the download already going, ends in a translation as before.
        interruptedByTyping = TranslateLogic.interruptedByTyping(busy, askingRun, generation)
        stopRun()
        view.hideMenu()
        typing = true
        typed = ""
        showTyped()
        host.startTyping()
    }

    /** A key typed while Type is on: [text] goes into the panel's own text, never the field. */
    fun type(text: String) {
        if (searching) return typeSearch { it + text }
        if (!typing || typed.length + text.length > RewriteEdit.MAX_CHARS) return
        typed += text
        showTyped()
    }

    /** The typing line; its button names Google when its packs will translate the text (#917). */
    private fun showTyped() = inputBar.show(typed, pairShort(), TranslateLogic.byGoogle(pair, engine, fast))

    fun backspace() {
        if (searching) return typeSearch { TranslateLogic.backspace(it) }
        typed = TranslateLogic.backspace(typed)
        showTyped()
    }

    fun deleteWord() {
        if (searching) return typeSearch { TranslateLogic.deleteWord(it) }
        typed = TranslateLogic.deleteWord(typed)
        showTyped()
    }

    /** Whether the next letter typed into the panel starts a sentence (for auto caps; never in the search). */
    fun startsSentence(lowerAfterShortForm: ((String, Boolean) -> Boolean)? = null) =
        !searching && TranslateLogic.startsSentence(typed, lowerAfterShortForm)

    /** Translate (or Enter): back to the panel, translating the typed text. In the search: back to the list. */
    fun doneTyping() {
        if (searching) return endSearch(keepQuery = true)
        if (!typing) return
        endTyping(typed.trim())
    }

    private fun cancelTyping() {
        if (searching) return endSearch(keepQuery = false)
        if (!typing) return
        endTyping(null)
    }

    /**
     * Back to the panel: translates [text] (null: Cancel). With nothing typed, a detection or translation
     * that Type stopped runs again, so the panel never waits for an answer that is not coming, nor offers
     * Copy and Use for half an answer.
     */
    private fun endTyping(text: String?) {
        typing = false
        host.stopTyping()
        val interrupted = interruptedByTyping
        interruptedByTyping = false
        when (TranslateLogic.typingEnd(text, interrupted)) {
            TypingEnd.TRANSLATE_TYPED -> {
                val typedText = text.orEmpty()
                source = Source.Typed(typedText)
                applied = null
                view.showSource(typedText, hint = false)
                translate()
            }
            TypingEnd.RESUME -> translate()
            TypingEnd.KEEP -> refresh()
        }
    }

    // ------------------------------------------------------------------ Copy and Use

    private fun copy() {
        val text = RewriteEdit.tidy(answer)
        if (text.isEmpty() || running) return
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Translation", text))
        view.showStatus(context.getString(R.string.panel_copied))
    }

    private fun use() {
        val src = source ?: return
        if (running) return
        val target = TranslateLogic.useTarget(src, applied)
        val field = readField(RewriteEdit.windowFor(maxOf(target.text.length, answer.length)))
        when (val result = TranslateLogic.use(target, field, answer)) {
            Use.Empty -> Unit
            Use.Unchanged -> view.showStatus(context.getString(R.string.panel_already_in_field))
            Use.Gone -> view.showStatus(context.getString(R.string.panel_replaced_nothing))
            is Use.Replace -> {
                val edit = result.edit
                val ic = host.inputConnection ?: return
                // A field read is what made the edit; the editor must show that text there (#842).
                if (field == null || !write(ic, field, edit)) {
                    view.showStatus(context.getString(R.string.panel_replaced_nothing))
                } else {
                    // The answer is now the field's text: a second Use finds it there and changes nothing, and
                    // after another pair or engine Use replaces it. What is translated stays the original text.
                    applied = TranslateLogic.applied(edit)
                    view.showStatus(context.getString(R.string.panel_put_in_field))
                }
            }
            is Use.Insert -> {
                val ic = host.inputConnection ?: return
                if (insertedAnswer == result.text) {
                    view.showStatus(context.getString(R.string.panel_already_in_field))
                } else if (insertAtCursor(ic, result.text, field)) {
                    insertedAnswer = result.text
                    view.showStatus(context.getString(R.string.panel_put_at_cursor))
                } else {
                    view.showStatus(context.getString(R.string.panel_nothing_put_copy))
                }
            }
        }
        refresh()
    }

    /**
     * Ends the word being typed and writes [edit] where [field] has its text, if the editor shows that
     * text there ([RewriteEdit.write], #842); false when not written. The reported selection is taken
     * before the word ends: that edit leaves it unreported, though the cursor stays.
     */
    private fun write(ic: InputConnection, field: RewriteEdit.Field, edit: RewriteEdit.Edit): Boolean {
        val reported = host.reportedSelection
        host.finishWord()
        return RewriteEdit.write(ic, field, edit, reported)
    }

    /**
     * A typed text's answer goes in after the cursor (or the selection), deleting nothing. With nothing
     * selected ([field], read just now) it goes in where the cursor is, wherever a report says it is.
     * After a selection it goes in at the selection's end, if the editor shows the field's text there
     * ([RewriteEdit.write], #842). With the field not read (a slow app), only a selection reported with
     * no edit since tells where; else nothing is written and false comes back.
     */
    private fun insertAtCursor(ic: InputConnection, text: String, field: RewriteEdit.Field?): Boolean {
        val reported = host.reportedSelection
        if (field != null && field.selected.isNotEmpty()) {
            return write(ic, field, RewriteEdit.Edit(field.selEnd, field.selEnd, text))
        }
        if (field == null && reported == null) return false
        host.finishWord()
        ic.beginBatchEdit()
        if (field == null && reported != null && reported.first != reported.last) ic.setSelection(reported.last, reported.last)
        ic.commitText(text, 1)
        ic.endBatchEdit()
        return true
    }

    // ------------------------------------------------------------------ labels

    private fun refresh() {
        view.setPair(fromLabel(), "${OldPhoneIcons.shown(TranslateLogic.flag(pair.to))} ${name(pair.to)}", canSwap = TranslateLogic.swap(pair, detected) != null)
        view.setEngine(
            context.getString(if (engine == Engine.FAST) R.string.translate_fast else R.string.translate_ai),
            context.getString(if (engine == Engine.FAST) R.string.translate_fast_desc else R.string.translate_ai_desc),
        )
        view.setActions(running, canCopy = answer.isNotBlank(), canUse = answer.isNotBlank() && source != null)
        view.setReportable(answerRun != null && answer.isNotBlank() && !running)
        view.setGoogle(googleAnswer && answer.isNotBlank() && !running)
    }

    /** Report this result (#676): the AI model's translation on screen, its text only where it may be offered. */
    private fun report() {
        if (running || answer.isBlank()) return
        answerRun?.let { host.report(it.result(answer, host.remembers)) }
    }

    private fun fromLabel(): String {
        if (pair.from != DETECT) return "${OldPhoneIcons.shown(TranslateLogic.flag(pair.from))} ${name(pair.from)}"
        val found = detected ?: return detectLabel()
        return "$DETECT_ICON ${OldPhoneIcons.shown(TranslateLogic.flag(found))} ${name(found)}"
    }

    private fun menuLabel(item: MenuItem): String = when (item) {
        is MenuItem.Recent -> side(item.pair.from).let { from -> "$from  ${TextCheckList.arrowAfter(from)}  ${side(item.pair.to)}" }
        MenuItem.Detect -> "$DETECT_ICON ${context.getString(R.string.translate_detect_menu)}"
        is MenuItem.Language -> {
            val native = name(item.code)
            val english = languageName(context, item.code)
            val label = if (native.equals(english, ignoreCase = true)) native else "$native · $english"
            val ai = when {
                FunTargets.isEncoder(item.code) -> " · ${context.getString(R.string.translate_menu_exact)}"
                FunTargets.isFan(item.code) -> " · ${context.getString(R.string.translate_menu_ai)} · ${context.getString(R.string.translate_menu_fun)}"
                item.code !in fast -> " · ${context.getString(R.string.translate_menu_ai)}"
                else -> ""
            }
            "${OldPhoneIcons.shown(TranslateLogic.flag(item.code))}  $label$ai"
        }
    }

    private fun detectLabel() = "$DETECT_ICON ${context.getString(R.string.translate_detect)}"

    private fun side(code: String) = if (code == DETECT) detectLabel() else "${OldPhoneIcons.shown(TranslateLogic.flag(code))} ${name(code)}"

    /** "EN → RU" for the typing line. */
    private fun pairShort(): String {
        val from = if (pair.from == DETECT) (detected ?: context.getString(R.string.translate_auto)) else pair.from
        return "${from.uppercase(Locale.ROOT)} ${TextCheckList.arrowAfter(from)} ${extraName(context, pair.to) ?: TranslateLogic.shortName(pair.to)}"
    }

    /** The language's name in that language ("Русский"). */
    private fun name(code: String) = ownName(context, code)

    private fun englishName(code: String) = TranslateLogic.englishName(code)

    companion object {
        /** No run has asked for packs yet (runs count up from 0). */
        private const val NO_RUN = -1
        /** The most languages the search line offers; Done shows them all. */
        private const val MAX_MATCHES = 12
        /** The panel's choices; Restore defaults keeps the language pair and the recent languages (see SettingsReset). */
        const val PREFS = TranslatePrefs.NAME
        const val KEY_PAIR = "pair"
        const val KEY_RECENT = "recent"
        const val KEY_ENGINE = "engine"
        const val KEY_WIFI_ONLY = TranslatePrefs.KEY_WIFI_ONLY
        /** A magnifying glass: Detect. */
        private const val DETECT_ICON = "🔍"
    }
}
