package com.github.dm17ryk.smartaikeyboard.feedback

import com.github.dm17ryk.smartaikeyboard.llm.ModelKeeper
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView

/**
 * Takes every word out of a crash dump (#248) before it is kept or leaves the phone, in any mode:
 * a dump never holds what was typed.
 *
 * - A debug event keeps its time, its name and only the fields [FIELDS] lists for that event, each
 *   only when its value has the field's [Kind]. A field not listed, or an event not listed, is
 *   dropped by default: a new field never slips into a dump. A pressed key becomes its class
 *   ([keyClass]), as a run of letter keys spells words.
 * - An app log line is kept only when one of the app's own tags ([OWN_TAGS]) wrote it, and its
 *   message only when it is one of the app's fixed texts; any other message becomes [REMOVED]. Of
 *   an error it keeps the class and the frames, never the message, which can quote any text.
 *
 * The same allowlist makes the debug logs that leave the phone through the crash relay (#336):
 * "Anonymous typing stats" are events through [event] ([Mode.ANON]); "Also send corrected words" adds,
 * through [Mode.WORDS], the words of a correction, an undo, a learned word taken back or fixed, and a
 * picked suggestion ([WORD_FIELDS]), each only when it is a common word of the language's own
 * dictionary ([CommonWords]).
 *
 * Pure logic, so it is tested on the JVM; it reads JSON with its own small reader, as org.json is
 * not there in JVM tests.
 */
object DumpScrubber {
    /** What a kept field's value must be; any other value is dropped. */
    enum class Kind {
        /** A JSON number. */
        NUMBER,
        /** true or false. */
        BOOLEAN,
        /** A short name the app chose from a known set, such as an enum name or a language code. */
        NAME,
        /** A pressed key: kept as its class only ([keyClass]). */
        KEY,
        /** A list: kept as its number of items only. */
        COUNT,
        /** A short list of word lengths, such as the parts of a merged word: dropped unless all are. */
        LENGTHS,
        /** The app's own version, `1.2.3 (build 10203)` (CrashCatcher.version): nothing else passes. */
        VERSION,
    }

    /** What a debug log keeps of the words (#336). */
    enum class Mode {
        /** No words at all: "Anonymous typing stats", and every crash dump. */
        ANON,
        /** [ANON] plus the words of [WORD_FIELDS], common dictionary words only: "Also send corrected words". */
        WORDS,
    }

    /** Whether [word] (lower case, letters only) is a common word of [lang]'s built-in dictionary. */
    fun interface CommonWords {
        fun isCommon(lang: String, word: String): Boolean

        companion object {
            /** No word is common: every word becomes its length. */
            val NONE = CommonWords { _, _ -> false }
        }
    }

    /** How a word field of [WORD_FIELDS] is kept. */
    enum class WordKind {
        /** A word, or words split by spaces: each kept only when common, else its length. */
        WORD,
        /** A list of words, each as [WORD]. */
        WORDS,
        /** The corrector's candidates, `[[word, kind, score, cost], ...]`: the first [MAX_CANDIDATES], each word as [WORD]. */
        CANDIDATES,
    }

    private val N = Kind.NUMBER
    private val B = Kind.BOOLEAN
    private val ID = Kind.NAME

    /** The keyboard language, added to every trace of the typing session and the learner. */
    private val LANG = "lang" to ID

    /**
     * The fields kept, per event; every other field is dropped. Word-bearing fields (typed,
     * committed, candidates, text, context, word, shown words, phrase, emoji, punctuation, the
     * app's package name) are never listed.
     */
    val FIELDS: Map<String, Map<String, Kind>> = mapOf(
        // row: which row a letter key is in (debug.WordFree, #336), never which letter.
        "key" to mapOf(
            "k" to Kind.KEY, "mode" to ID, "dx" to N, "dy" to N, "hold" to N, "row" to ID,
            "large" to B, "stretched" to B,
        ),
        // Where a slow key's time went, and the phone's state on the first one (#292): numbers and names only.
        "slow_key" to mapOf(
            "k" to Kind.KEY, "ms" to N, "wait" to N,
            "ic_read" to N, "commit" to N, "session" to N, "suggest" to N, "draw" to N, "log" to N, "rest" to N,
            "ic_reads" to N, "ic_writes" to N, "ic_max" to N,
            "thermal" to ID, "powerSave" to B, "importance" to N, "foreground" to B,
        ),
        "keys_back" to mapOf("shown" to ID, "panelOpen" to B, "typing" to B),
        "keyboard_resize" to mapOf("from" to N, "pct" to N),
        "clip_paste" to mapOf("chars" to N),
        "image_clip" to mapOf("width" to N, "height" to N, "bytes" to N),
        // How long a new copy took (#1079), in ms: read off the main thread, shown on it, saved off it.
        "clip_times" to mapOf("read" to N, "show" to N),
        "clip_saved" to mapOf("ms" to N),
        // The toolbar's Undo and Redo (#367): what was taken back (history, correction, none) and the steps left; never text.
        "undo_menu" to mapOf("item" to ID),
        "undo_tap" to mapOf("what" to ID, "undo" to N, "redo" to N),
        "redo_tap" to mapOf("what" to ID, "undo" to N, "redo" to N),
        "clip_history_paste" to mapOf("chars" to N, "pinned" to B),
        "field" to mapOf("inputType" to N, "imeOptions" to N, "restarting" to B),
        "text" to mapOf("why" to ID),
        "emoji" to mapOf(LANG),
        "emoji_after" to mapOf(LANG),
        "suggest" to mapOf("fragment" to B, LANG),
        "phrase" to mapOf(LANG),
        // A suggestion picked (#336): the typed word's length and how far the pick is from it. n: the
        // word's number, which the learner's events about it carry too (AutocorrectSession.takeWordId).
        // skipped: why the pick was learned as no fix, a name (a completion, #488).
        "pick" to mapOf("len" to N, "edits" to N, "slip" to ID, "slipAt" to N, "n" to N, "skipped" to ID, LANG),
        // Candidates shown for the word the cursor was put in (#385): where the cursor was in it (start,
        // middle, end), the word's length, and whether the middle one is a correction; never the words.
        "cursor_word" to mapOf("at" to ID, "len" to N, "corrected" to B, LANG),
        // One of them picked: as "pick", the word's length and how far the pick is from it.
        "cursor_pick" to mapOf("at" to ID, "len" to N, "edits" to N, "slip" to ID, "slipAt" to N, "n" to N, "skipped" to ID, LANG),
        "emoticon" to mapOf("direction" to ID, "taken" to B, "undone" to B, LANG),
        // A key's long-press options shown in another order (#120): only that it happened, never the key or the options.
        "long_press_first" to emptyMap(),
        "picture_art" to mapOf("action" to ID, "mode" to ID, "width" to N, "codeBlock" to B, "chars" to N),
        "picture_art_failed" to mapOf("error" to ID),
        "draw_me" to mapOf("action" to ID, "found" to ID, "mode" to ID, "width" to N, "codeBlock" to B, "chars" to N),
        "llm_run" to mapOf(
            "tool" to ID, "style" to ID, "translate" to B, "chars" to N,
            "thermal" to ID, "threads" to N, "maxTokens" to N,
        ),
        "llm_end" to mapOf("tool" to ID, "outcome" to ID, "thermal" to ID, "tokens" to N, "ms" to N),
        "llm_unload" to mapOf("thermal" to ID),
        // A model load (#645): why (ModelKeeper.Why: first, ctx, idle, retry...), how long, how, whether it
        // failed, and the free memory above the low-memory threshold (MB in steps of 256, ModelKeeper.headroomMb).
        "llm_load" to mapOf("why" to ID, "ms" to N, "ctx" to N, "threads" to N, "failed" to B, "headroom" to N),
        // The own instruction of #328: its length only, never its words.
        "style_own" to mapOf("chars" to N, "recent" to B, "translate" to B),
        "quick_fix" to mapOf("tool" to ID, "outcome" to ID, LANG),
        "quick_fix_undo" to mapOf("outcome" to ID),
        // The spelling and punctuation check (#126): counts and rule ids, never the text.
        "text_check" to mapOf("found" to N, "rules" to Kind.COUNT, LANG, "ms" to N),
        "text_check_list" to mapOf("shown" to N, "found" to N, "opened" to B),
        "text_check_apply" to mapOf("rule" to ID, "count" to N, "outcome" to ID),
        "text_check_ignore" to mapOf("count" to N),
        "text_check_pack" to mapOf(LANG, "error" to ID),
        "translate" to mapOf("engine" to ID, "from" to ID, "to" to ID, "chars" to N),
        "translate_download" to mapOf("wifiOnly" to B, "from" to ID),
        "font_download_failed" to mapOf("font" to ID, "weight" to N, "status" to N, "error" to ID),
        "font_read_failed" to mapOf("font" to ID, "error" to ID),
        "gap" to mapOf("dx" to N, "dy" to N),
        // A hold of the lens key (#401): how it ended (typed, outside, home), how long and how many keys it passed; never the key.
        "lens" to mapOf("outcome" to ID, "ms" to N, "moves" to N),
        "backdrop_work_failed" to mapOf("error" to ID),
        "backdrop_photo_failed" to mapOf("error" to ID),
        "stall" to mapOf("ms" to N),
        // The editor did not answer one key's reads in time (#782): what waited (a key's class, "pick",
        // "report", ...), how long its reads took, how many reached the editor and were refused, the pause.
        "read_cut" to mapOf("kind" to ID, "ms" to N, "reads" to N, "refused" to N, "pause" to N),
        // An entrance ended by its safety net (#286), and why it may not have ended by itself (#331).
        "entrance_stall" to mapOf(
            "phase" to ID, "keys" to N, "started" to B, "running" to B, "attached" to B, "shown" to B,
            "windowVisible" to B, "scale" to N, "firstFrameMs" to N, "frames" to N, "lateMs" to N,
            // Frames that came while it waited, and entrances played: stalls per show (#544).
            "vsyncs" to N, "played" to N,
        ),
        "space_after_punct" to mapOf(LANG),
        "pick_up" to mapOf("undone" to B, LANG),
        "undo_kept" to mapOf(LANG),
        "punct_glue" to mapOf("spaces" to N, LANG),
        "undo" to mapOf("len" to N, "edits" to N, LANG),
        // len: the typed word's length; edits: from typed to committed; candidates: how many (#336).
        "word" to mapOf(
            "len" to N, "edits" to N, "corrected" to B, "why" to ID, "checked" to B, "known" to B,
            "typedScore" to N, "candidates" to Kind.COUNT, "ms" to N,
            // The kind of slip a correction fixed and where in the word (debug.WordFree, #336).
            "slip" to ID, "slipAt" to N, "n" to N, LANG,
            // Put in as a proper noun, with its capitals (#370): a flag, never the word.
            "capitalized" to B,
            // Of those, a person's name that is also a word, put in after a cue ("пришла Роза", #643): a flag.
            "nameCue" to B,
            // A word finished while the corrector loaded, checked once it came (#285): fixed, kept, changed.
            "late" to ID,
        ),
        // A word finished while the corrector loaded that could not be checked once it came (#641): its length only.
        "word_deferred" to mapOf("len" to N, "n" to N, LANG),
        // That word's capitals taken back: a letter came right after its period ("i.e.", #370).
        "name_lowered" to mapOf("n" to N, LANG),
        // The word being typed was gone from before the cursor when a key came (the app's Send, #392): its length only.
        "word_lost" to mapOf("len" to N),
        // The word being typed was left as it is: a report, or the check after late ones, put the cursor
        // elsewhere (#763). Its length, the keyboard's selections still to be reported, and which found it.
        "word_moved" to mapOf("len" to N, "open" to N, "how" to ID),
        // That word's correction taken back: it was part of an address or a link ("nmae.x@", #411).
        "address_kept" to mapOf("n" to N, LANG),
        // That correction back after all: the letters after the period deleted, or one stray letter (#774).
        "address_dropped" to mapOf("n" to N, "how" to ID, LANG),
        // How long the keyboard typed without the language's corrector, and whether one came (#285);
        // whether another language stays loaded for a switch back, and the heap's limit in MB (#625).
        "corrector_ready" to mapOf("ms" to N, "found" to B, "spare" to B, "ready" to N, "heapMb" to N, LANG),
        "contraction" to mapOf("len" to N, "slip" to ID, "slipAt" to N, "n" to N, LANG),
        "merge" to mapOf("lens" to Kind.LENGTHS, "slip" to ID, "slipAt" to N, "n" to N, LANG),
        "dash_join" to mapOf("n" to N, LANG),
        // A dictionary word split in two by the word after it (#190): its lead, made or why not (margin, rejected).
        "split_back" to mapOf("lead" to N, "made" to B, "why" to ID, "n" to N, LANG),
        // The word before the last one read again with the word after it (#495): its lead and the next
        // word's part of it, how it went (auto, offer, tap, rejected), its number (n, when made) and the
        // earlier word's (of); as a word event, the typed length and how far the word went.
        "recheck" to mapOf(
            "lead" to N, "evidence" to N, "made" to B, "how" to ID, "n" to N, "of" to N,
            "len" to N, "edits" to N, "slip" to ID, "slipAt" to N, LANG,
        ),
        // kept: in how many fields the typed word was kept over a correction; added: that made it one of the user's words (#410).
        "learn_undo" to mapOf("kept" to N, "added" to B, LANG),
        "learn_word" to mapOf("count" to N, LANG),
        // A name written with a capital in the middle of a sentence, counted (#679): which kind of use, how many of each so far.
        "learn_capital" to mapOf("capital" to B, "uses" to N, "lower" to N, LANG),
        "learn_pick_skipped" to mapOf("skipped" to ID, LANG),
        // added: the word joined the user's words (#89: only once an earlier message confirmed it).
        "learn_revert" to mapOf("added" to B, "len" to N, "n" to N, LANG),
        // skipped: why the edit was learned as no typo, a name (#475).
        "learn_fix" to mapOf(
            "corrected" to B, "forgotten" to B, "added" to B, "skipped" to ID, "missed" to B, "len" to N, "slip" to ID, "slipAt" to N, "n" to N, LANG,
        ),
        // The app version the file was written by: it is sent with the file, perhaps after an update.
        "log_start" to mapOf("maker" to ID, "android" to N, "app" to Kind.VERSION, "forModel" to B),
        "log_upload" to mapOf("files" to N, "sent" to N, "dropped" to N, "stop" to ID),
    )

    /** Candidates kept per word event at [Mode.WORDS]. */
    const val MAX_CANDIDATES = 3

    private val W = WordKind.WORD

    /**
     * [Mode.WORDS] (#336): the word fields kept, only in the events where the engine acted or the
     * user disagreed with it: a correction made ([actedOn]), an undo, a learned word taken back or
     * fixed, a suggestion picked. Never kept: context words, field text, the strip's shown words,
     * the clipboard, phrases, the app's package name; nor any word of an event with a capital in a
     * word the user typed or kept, or with the learner's `capital` flag (its words are logged in lower
     * case).
     */
    val WORD_FIELDS: Map<String, Map<String, WordKind>> = mapOf(
        "word" to mapOf("typed" to W, "committed" to W, "candidates" to WordKind.CANDIDATES),
        "contraction" to mapOf("typed" to W, "committed" to W),
        "merge" to mapOf("parts" to WordKind.WORDS, "merged" to W),
        "split_back" to mapOf("typed" to W, "split" to W),
        "recheck" to mapOf("typed" to W, "committed" to W),
        "undo" to mapOf("committed" to W, "restored" to W),
        "learn_undo" to mapOf("restored" to W, "learned" to W),
        "learn_revert" to mapOf("typed" to W, "corrected" to W),
        "learn_fix" to mapOf("typed" to W, "committed" to W, "final" to W),
        "pick" to mapOf("typed" to W, "picked" to W),
        "cursor_pick" to mapOf("typed" to W, "picked" to W),
    )

    /**
     * A word event keeps its words only when it was corrected, a split by the next word (#190) or a
     * word read again with it (#495) only when it was made; the other events of [WORD_FIELDS] always.
     */
    private fun actedOn(name: String, fields: Map<String, JsonLine.Value>): Boolean = when (name) {
        "word" -> (fields["corrected"] as? JsonLine.Value.Raw)?.token == "true"
        "split_back", "recheck" -> (fields["made"] as? JsonLine.Value.Raw)?.token == "true"
        else -> true
    }

    /** The tags the app's own code logs under; a line under any other tag is dropped. */
    val OWN_TAGS = setOf(
        "ChangeLog", "ClipStore", "CorrectorRepository", "CrashCatcher", "CrashRelay", "DebugLog",
        "DebugSync", "KeySounds", "LateTasks", "LlmKeyboardService", "LogSharing", "OpenSource", "RelayLogs", "TokenStore",
        "TypegrainLlm",
    )

    /** The classes a key is reported as, besides the names of the keyboard's own keys. */
    private val KEY_CLASSES = setOf("letter", "digit", "space", "delete", "shift", "enter", "symbol")

    /**
     * The field a key event gives its key's class in when its `k` is hidden (a star, #45): the class
     * the event's `k` is reported as. A real "*" key has no such field and stays a symbol.
     */
    const val KEY_CLASS_FIELD = "kc"

    /** The classes [KEY_CLASS_FIELD] may give: a hidden key types a letter or a digit. */
    private val HIDDEN_KEY_CLASSES = setOf("letter", "digit")

    private val SPECIAL_KEYS = DynamicKeyboardView.SpecialKey.entries.associate { it.name to specialClass(it) }

    private fun specialClass(key: DynamicKeyboardView.SpecialKey): String = when (key) {
        DynamicKeyboardView.SpecialKey.SPACE -> "space"
        DynamicKeyboardView.SpecialKey.SHIFT -> "shift"
        DynamicKeyboardView.SpecialKey.ENTER -> "enter"
        DynamicKeyboardView.SpecialKey.DELETE, DynamicKeyboardView.SpecialKey.DELETE_WORD,
        DynamicKeyboardView.SpecialKey.DELETE_FORWARD, DynamicKeyboardView.SpecialKey.SELECT_WORDS,
        DynamicKeyboardView.SpecialKey.SELECT_SENTENCES, DynamicKeyboardView.SpecialKey.DELETE_SENTENCE,
        DynamicKeyboardView.SpecialKey.DELETE_WORD_FORWARD, DynamicKeyboardView.SpecialKey.DELETE_SENTENCE_FORWARD -> "delete"
        else -> key.name
    }

    /**
     * What a key event's `k` becomes: letter, digit, space, enter or symbol for a key that types
     * text; space, delete, shift or enter for those keys; the name of any other key of the
     * keyboard's own (LANG, MODE_NUM, EMOJI, ...). A class already given stays as it is.
     */
    fun keyClass(k: String): String = when {
        k in KEY_CLASSES -> k
        k in SPECIAL_KEYS -> SPECIAL_KEYS.getValue(k)
        k == " " -> "space"
        k == "\n" -> "enter"
        k.isNotEmpty() && k.all(Char::isLetter) -> "letter"
        k.isNotEmpty() && k.all(Char::isDigit) -> "digit"
        else -> "symbol"
    }

    /** [lines] of debug events with their words taken out; a line that is not an event is dropped. */
    fun events(lines: List<String>): List<String> = lines.mapNotNull(::event)

    /**
     * One debug event's JSON line with only its allowed fields, or null when it cannot be read. At
     * [Mode.WORDS], the fields of [WORD_FIELDS] keep the words [common] calls common, and the length
     * of any other word, as a number.
     */
    fun event(line: String, mode: Mode = Mode.ANON, common: CommonWords = CommonWords.NONE): String? {
        val fields = JsonLine.read(line) ?: return null
        val name = (fields["e"] as? JsonLine.Value.Text)?.text ?: return null
        if (!EVENT_NAME.matches(name)) return null
        val allowed = FIELDS[name].orEmpty()
        val wordFields = if (mode == Mode.WORDS && actedOn(name, fields)) WORD_FIELDS[name].orEmpty() else emptyMap()
        val lang = (fields["lang"] as? JsonLine.Value.Text)?.text?.takeIf { NAME.matches(it) }
        // A capital in a word the user typed or kept, or the learner's flag for one its lower-case words had
        // ("Mark" edited to "Park" is logged "mark", "park"): every word of the event is sent as its
        // length, the candidates' too (the corrector may give "mark" for "Mrak").
        // A flag that is not plainly false counts as true.
        val flagged = fields["capital"]?.let { (it as? JsonLine.Value.Raw)?.token != "false" } == true
        val capital = wordFields.any { (key, kind) -> fields[key]?.let { capitalIn(kind, it) } == true }
        val words = if (flagged || capital) CommonWords.NONE else common
        // A hidden key's class, given beside its star (#45).
        val givenClass = (fields[KEY_CLASS_FIELD] as? JsonLine.Value.Text)?.text?.takeIf { it in HIDDEN_KEY_CLASSES }
        return buildString {
            append('{')
            (fields["t"] as? JsonLine.Value.Raw)?.takeIf { NUMBER.matches(it.token) }?.let { append("\"t\":").append(it.token).append(',') }
            append("\"e\":\"").append(name).append('"')
            fields.forEach { (key, value) ->
                val kept = wordFields[key]?.let { keepWords(it, value, lang, words) }
                    ?: givenClass?.takeIf { allowed[key] == Kind.KEY }?.let { "\"$it\"" }
                    ?: allowed[key]?.let { keep(it, value) }
                    ?: return@forEach
                append(",\"").append(key).append("\":").append(kept)
            }
            append('}')
        }
    }

    /** [value] of a word field as it is written in the log, or null when it is not of [kind]. */
    private fun keepWords(kind: WordKind, value: JsonLine.Value, lang: String?, common: CommonWords): String? = when (kind) {
        WordKind.WORD -> word(value, lang, common)
        WordKind.WORDS -> (value as? JsonLine.Value.Items)?.items?.mapNotNull { word(it, lang, common) }?.joinToString(",", "[", "]")
        WordKind.CANDIDATES -> (value as? JsonLine.Value.Items)?.items?.take(MAX_CANDIDATES)?.mapNotNull { candidate(it, lang, common) }
            ?.joinToString(",", "[", "]")
    }

    /** One candidate, `[word, kind, score, cost]`, with its word as [word] and the rest as names and numbers. */
    private fun candidate(value: JsonLine.Value, lang: String?, common: CommonWords): String? {
        val parts = (value as? JsonLine.Value.Items)?.items ?: return null
        val text = parts.firstOrNull()?.let { word(it, lang, common) } ?: return null
        val rest = parts.drop(1).map { keep(Kind.NAME, it) ?: keep(Kind.NUMBER, it) ?: "null" }
        return (listOf(text) + rest).joinToString(",", "[", "]")
    }

    /**
     * A word field's text: each space-separated word kept only when it is lower case, letters only
     * (no digit, @, dot or slash: no number, address or link) and common in [lang]; any other word
     * becomes its length, a number. A word with a capital letter is never kept: it may be a name, and
     * the log does not say whether it began a sentence. A number already there (a length) stays.
     */
    private fun word(value: JsonLine.Value, lang: String?, common: CommonWords): String? = when (value) {
        is JsonLine.Value.Raw -> value.token.takeIf { LENGTH.matches(it) }
        is JsonLine.Value.Text -> value.text.split(' ').map { oneWord(it, lang, common) }
            .let { if (it.size == 1) it[0] else it.joinToString(",", "[", "]") }
        // Several words as a line scrubbed before leaves them ("a lot": ["a","lot"]): each item is
        // checked again, as one word or a length; anything else drops the whole field.
        is JsonLine.Value.Items -> value.items.takeIf { it.isNotEmpty() }?.map { item ->
            when (item) {
                is JsonLine.Value.Raw -> item.token.takeIf { LENGTH.matches(it) } ?: return null
                is JsonLine.Value.Text -> item.text.takeIf { ' ' !in it }?.let { oneWord(it, lang, common) } ?: return null
                else -> return null
            }
        }?.joinToString(",", "[", "]")
        else -> null
    }

    /**
     * A word the user typed or kept, in [value] (a word field of [kind]), has an upper-case or
     * title-case letter. Not the candidates: they are the dictionary's words, written as it has them.
     */
    private fun capitalIn(kind: WordKind, value: JsonLine.Value): Boolean = when (kind) {
        WordKind.WORD, WordKind.WORDS -> hasCapital(value)
        WordKind.CANDIDATES -> false
    }

    /** [value] is text, or a list of texts, with an upper-case or title-case letter. */
    private fun hasCapital(value: JsonLine.Value): Boolean = when (value) {
        is JsonLine.Value.Text -> value.text.any { it.isUpperCase() || it.isTitleCase() }
        is JsonLine.Value.Items -> value.items.any(::hasCapital)
        else -> false
    }

    /** One word ([word]): kept when lower-case letters only and common in [lang], otherwise its length. */
    private fun oneWord(w: String, lang: String?, common: CommonWords): String =
        if (lang != null && w.length <= MAX_WORD && WORD_SHAPE.matches(w) && w.none(Char::isUpperCase) && w.none(Char::isTitleCase) &&
            common.isCommon(lang, w)
        ) "\"$w\"" else w.length.toString()

    /** The value as it is written in the dump, or null when it is not of [kind]. */
    private fun keep(kind: Kind, value: JsonLine.Value): String? = when (kind) {
        Kind.NUMBER -> (value as? JsonLine.Value.Raw)?.token?.takeIf { NUMBER.matches(it) }
        Kind.BOOLEAN -> (value as? JsonLine.Value.Raw)?.token?.takeIf { it == "true" || it == "false" }
        Kind.NAME -> (value as? JsonLine.Value.Text)?.text?.takeIf { NAME.matches(it) }?.let { "\"$it\"" }
        Kind.KEY -> (value as? JsonLine.Value.Text)?.text?.let { "\"${keyClass(it)}\"" }
        // A count already made (a line scrubbed before) stays as it is.
        Kind.COUNT -> (value as? JsonLine.Value.Items)?.items?.size?.toString() ?: (value as? JsonLine.Value.Raw)?.token?.takeIf { COUNT_TOKEN.matches(it) }
        Kind.LENGTHS -> (value as? JsonLine.Value.Items)?.items?.takeIf { it.size <= MAX_LENGTHS }
            ?.map { (it as? JsonLine.Value.Raw)?.token?.takeIf(LENGTH::matches) ?: return null }?.joinToString(",", "[", "]")
        Kind.VERSION -> (value as? JsonLine.Value.Text)?.text?.takeIf { APP_VERSION.matches(it) }?.let { "\"$it\"" }
    }

    /**
     * [lines] of the app's log (`logcat` threadtime), failing closed: only a line with a full header
     * and one of the app's own tags is kept, and of its message only what the app provably wrote.
     *
     * - The first line of an entry keeps its message only when it is one of the app's fixed texts
     *   ([TEMPLATES]) or an error's class; any other message becomes [REMOVED]. The tail of the log
     *   can start inside a message, so its first line is held to the same rule.
     * - The next lines of the same entry are kept only after a kept error class: the frames, `... N
     *   more`, and of a `Caused by:` only its class. The line right after a fixed text may be that
     *   error's class. Anything else in an entry is the rest of a message and is dropped.
     */
    fun log(lines: List<String>): List<String> {
        val out = mutableListOf<String>()
        var entry: String? = null
        var state = EntryState.SKIP
        for (line in lines) {
            val m = LOG_LINE.matchEntire(line)
            if (m == null) {
                entry = null
                continue
            }
            val (head, time, pid, tid, tag, message) = m.destructured
            val key = "$time $pid $tid $tag"
            val first = key != entry
            entry = key
            if (tag.trim() !in OWN_TAGS) {
                state = EntryState.SKIP
                continue
            }
            val (kept, next) = if (first) entryStart(message) else entryLine(message, state)
            state = next
            if (kept != null) out.add("$head$kept")
        }
        return out
    }

    /** Where an entry is: what its next lines may keep. */
    private enum class EntryState {
        /** After a fixed text: the next line may be its error's class. */
        MESSAGE,
        /** After a kept error class: its frames and causes. */
        FRAMES,
        /** Nothing more of this entry is kept. */
        SKIP,
    }

    /** What is kept of an entry's first [message], and the state of its next lines. */
    private fun entryStart(message: String): Pair<String, EntryState> {
        ERROR.matchEntire(message)?.let { return it.groupValues[1] + it.groupValues[2] to EntryState.FRAMES }
        if (TEMPLATES.any { it.matches(message) }) return message to EntryState.MESSAGE
        return REMOVED to EntryState.SKIP
    }

    /** What is kept of a later [message] of an entry in [state], and the state after it. */
    private fun entryLine(message: String, state: EntryState): Pair<String?, EntryState> = when (state) {
        EntryState.SKIP -> null to EntryState.SKIP
        EntryState.MESSAGE -> ERROR.matchEntire(message)
            ?.takeIf { it.groupValues[1].isBlank() }
            ?.let { it.groupValues[1] + it.groupValues[2] to EntryState.FRAMES }
            ?: (null to EntryState.SKIP)
        EntryState.FRAMES -> when {
            FRAME.matches(message) || MORE.matches(message) -> message to EntryState.FRAMES
            else -> ERROR.matchEntire(message)
                ?.takeIf { it.groupValues[1].isNotBlank() }
                ?.let { it.groupValues[1] + it.groupValues[2] to EntryState.FRAMES }
                // the rest of the error's message: dropped, its frames may still follow
                ?: (null to EntryState.FRAMES)
        }
    }

    /**
     * A whole dump as [CrashDump.format] wrote it, also one kept before this scrubbing: its state
     * lines as they are, its events through [events] and its log lines through [log].
     */
    fun dump(text: String): String {
        if (text.isEmpty()) return text
        val out = mutableListOf<String>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val header = PART.matchEntire(lines[i])
            if (header == null) {
                out.add(lines[i++])
                continue
            }
            val title = header.groupValues[1]
            val part = mutableListOf<String>()
            i++
            while (i < lines.size && lines[i].isNotEmpty() && PART.matchEntire(lines[i]) == null) part.add(lines[i++])
            val kept = if (title == CrashDump.EVENTS_TITLE) events(part) else log(part)
            out.add("$title (${kept.size})")
            out.addAll(kept)
        }
        return out.joinToString("\n")
    }

    private val PART = Regex("(${Regex.escape(CrashDump.EVENTS_TITLE)}|${Regex.escape(CrashDump.LOG_TITLE)}) \\((\\d+)\\)")
    private val EVENT_NAME = Regex("[a-z][a-z0-9_]{0,63}")
    /** A count ([Kind.COUNT]): a small whole number. */
    private val COUNT_TOKEN = Regex("0|[1-9]\\d{0,5}")
    private val NAME = Regex("[A-Za-z][A-Za-z0-9_.-]{0,39}")
    /** [Kind.VERSION]: a version name of digits, letters, dots and dashes, then its build number. */
    private val APP_VERSION = Regex("[0-9][0-9A-Za-z.+-]{0,39} \\(build [0-9]{1,12}\\)|unknown")
    private val NUMBER = Regex("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")
    /** A word's length, what a word not kept becomes. */
    private val LENGTH = Regex("0|[1-9]\\d{0,3}")
    /** Letters, with an apostrophe or a hyphen only between them ("don't", "из-за"). */
    private val WORD_SHAPE = Regex("\\p{L}+(?:['\u2019-]\\p{L}+)*")
    private const val MAX_WORD = 40
    /** The most lengths a [Kind.LENGTHS] list keeps: a merge of more parts than this is dropped. */
    private const val MAX_LENGTHS = 8
    /** `12-11 10:15:30.123  1234  5678 W Tag     : message`, the threadtime format. */
    private val LOG_LINE = Regex("((\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3})\\s+(\\d+)\\s+(\\d+)\\s+[VDIWEFA]\\s+([^:]*?)\\s*: ?)(.*)")
    /** A stack frame, `at a.b.C.m(C.kt:12)`: strict, so the rest of a message cannot pass for one. */
    private val FRAME = Regex(
        "\\s*at (?:[\\w$<>-]+\\.)+[\\w$<>-]+" +
            "\\((?:[\\w$-]+\\.(?:java|kt)(?::\\d+)?|Native Method|Unknown Source(?::\\d+)?|[\\w$]+:\\d+)\\)",
    )
    private val MORE = Regex("\\s*\\.\\.\\. \\d+ more")
    /**
     * An error's first line, `java.io.IOException: message`: the class is kept, the message is not.
     * Only a class named like an error (…Exception, …Error, Throwable) counts.
     */
    private val ERROR = Regex(
        "(\\s*(?:Caused by: |Suppressed: )?)((?:[a-z_$][\\w$]*\\.)+[A-Z][\\w$]*(?:Exception|Error|Throwable))(?::.*)?",
    )

    /** What stands for a log message that is not kept. */
    const val REMOVED = "[message removed]"

    /**
     * The app's own fixed log texts, each the whole message, with only numbers, booleans and ids in
     * them; a message is kept only when one matches. A text with anything else in it (a path, a
     * status sentence, an object) is not listed, so its message becomes [REMOVED]. A test checks
     * every app log call against this list (`LogTemplatesTest`).
     */
    internal val TEMPLATES: List<Regex> = run {
        val n = Placeholder.NUMBER.pattern
        val bool = Placeholder.BOOLEAN.pattern
        val lang = Placeholder.LANGUAGE.pattern
        val error = Placeholder.ERROR_CLASS.pattern
        val thermal = Placeholder.THERMAL.pattern
        val step = Placeholder.CIPHER_STEP.pattern
        val why = Placeholder.MODEL_WHY.pattern
        listOf(
            Regex.escape(REMOVED),
            // ChangeLog, DebugLog, DebugSync, RelayLogs
            "no change notes in this build",
            "cannot read the change notes",
            "cannot write the debug log",
            "cannot mask the recent events",
            "logs not sent",
            "relay consent not saved: a log from before it could not be held back",
            "update check failed",
            // TokenStore
            "Token key not usable \\($error\\); sealing with a new key",
            "Old token keys not deleted: $error",
            "Token keys not listed: $error",
            "Token $step failed: $error",
            // CrashCatcher, CrashRelay
            "crash not recorded",
            "exit records not read",
            "crash report not sent",
            "sent $n crash reports",
            "crash reports not sent at start",
            // ClipStore
            "clipboard history not read; trying again next time",
            "clipboard history not saved",
            // CorrectorRepository
            "request $lang ready=$bool loading=$bool large=$bool rows=$n stretchPct=$n",
            "discard load $lang closed=$bool superseded=$bool gen=$n/$n",
            "cannot load corrector for $lang",
            "cannot load $lang ahead",
            "corrector $lang: $n words, $n learned, $n removed, context $bool, mapped $bool, in heap $bool, in $n ms",
            "no compiled word list to map for $lang",
            "cannot map the compiled word list of $lang; reading it into memory",
            "cannot read the compiled word list of $lang into memory",
            "the compiled word list of $lang was found damaged before; not read again",
            "copied the compiled word list $lang: $n bytes in $n ms",
            "cannot clear the copied word lists",
            "cannot read the language pack of $lang",
            "cannot save the learned words of $lang",
            "cannot read what was learned for $lang",
            "cannot replace the saved model of $lang",
            "cannot save what was learned",
            // LateTasks
            "a task was dropped: its worker has stopped",
            // LlmKeyboardService
            "emoji list not loaded",
            "cannot read the phrase list of $lang",
            "cannot read the emoji list of $lang",
            // TypegrainLlm
            "Stopping request $n: thermal status $thermal",
            "Loaded the model \\($why\\) with $n threads, context $n, in $n ms",
            "Released the model \\($why\\)",
            "The native library cannot set the threads; the model loads again instead",
            "Could not read /proc/cpuinfo",
            "The on-device model libraries are not available",
            // LogSharing, KeySounds
            "log zip not made",
            "key sound $n did not load \\($n\\)",
        ).map { Regex(it) }
    }

    /**
     * What may stand in a [TEMPLATES] text for a value the app put there: only numbers, booleans and
     * ids. [sample] is one value of the kind, for the test that checks the app's log calls.
     */
    internal enum class Placeholder(val pattern: String, val sample: String) {
        NUMBER("-?\\d{1,19}", "12"),
        BOOLEAN("(?:true|false)", "true"),
        /** A keyboard language, `en` or `pt-BR`. */
        LANGUAGE("[a-z]{2,3}(?:[-_][A-Za-z0-9]{2,8})?", "en"),
        /** An error's simple class name, `IOException`. */
        ERROR_CLASS("[A-Z][A-Za-z0-9_$]{0,63}(?:Exception|Error)", "IOException"),
        /** A thermal status as `ThermalPolicy.name` gives it. */
        THERMAL("(?:none|light|moderate|severe|critical|emergency|shutdown|unknown\\(-?\\d{1,19}\\))", "severe"),
        /** What the token store was doing. */
        CIPHER_STEP("(?:encrypt|decrypt)", "encrypt"),
        /** Why the on-device model loaded or was released (#645), as `ModelKeeper.Why.logName` gives it. */
        MODEL_WHY(ModelKeeper.Why.entries.joinToString("|", "(?:", ")") { it.logName }, "idle"),
    }
}

/**
 * Reads one JSON object, as a debug event line is: its top-level fields in order, each a string,
 * a bare token (number, true, false, null) or something nested, which is only skipped.
 */
internal object JsonLine {
    sealed interface Value {
        data class Text(val text: String) : Value
        data class Raw(val token: String) : Value
        /** An array, with its values. */
        data class Items(val items: List<Value>) : Value
        /** An object inside the line: only skipped. */
        data object Nested : Value
    }

    /** The fields of [line], or null when it is not one well-formed JSON object. */
    fun read(line: String): Map<String, Value>? = try {
        Parser(line.trim()).obj()
    } catch (e: IllegalArgumentException) {
        null
    }

    private class Parser(private val s: String) {
        private var i = 0

        fun obj(): Map<String, Value> {
            val fields = LinkedHashMap<String, Value>()
            expect('{')
            skipSpace()
            if (peek() == '}') return fields.also { i++; end() }
            while (true) {
                skipSpace()
                val key = string()
                skipSpace()
                expect(':')
                skipSpace()
                fields[key] = value()
                skipSpace()
                when (next()) {
                    ',' -> continue
                    '}' -> return fields.also { end() }
                    else -> fail()
                }
            }
        }

        private fun value(): Value = when (peek()) {
            '"' -> Value.Text(string())
            '[' -> items()
            '{' -> Value.Nested.also { skipNested() }
            else -> Value.Raw(token())
        }

        private fun items(): Value.Items {
            expect('[')
            val out = mutableListOf<Value>()
            skipSpace()
            if (peek() == ']') return Value.Items(out).also { i++ }
            while (true) {
                skipSpace()
                out.add(value())
                skipSpace()
                when (next()) {
                    ',' -> continue
                    ']' -> return Value.Items(out)
                    else -> fail()
                }
            }
        }

        private fun token(): String {
            val start = i
            while (i < s.length && s[i] !in ",}] \t") i++
            require(i > start)
            return s.substring(start, i)
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                when (val c = next()) {
                    '"' -> return out.toString()
                    '\\' -> out.append(escape())
                    else -> out.append(c)
                }
            }
        }

        private fun escape(): Char = when (val c = next()) {
            '"', '\\', '/' -> c
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                require(i + 4 <= s.length)
                s.substring(i, i + 4).toInt(16).toChar().also { i += 4 }
            }
            else -> fail()
        }

        /** Skips an object or array, with the strings in it. */
        private fun skipNested() {
            var depth = 0
            do {
                when (peek()) {
                    '"' -> { string(); continue }
                    '{', '[' -> depth++
                    '}', ']' -> depth--
                }
                i++
            } while (depth > 0)
        }

        private fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun end() {
            skipSpace()
            require(i == s.length)
        }

        private fun peek(): Char = s.getOrNull(i) ?: fail()
        private fun next(): Char = peek().also { i++ }
        private fun expect(c: Char) = require(next() == c)
        private fun fail(): Nothing = throw IllegalArgumentException("not a JSON object")
    }
}
