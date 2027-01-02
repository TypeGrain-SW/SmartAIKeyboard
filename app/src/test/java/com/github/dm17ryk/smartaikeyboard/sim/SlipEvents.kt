package com.github.dm17ryk.smartaikeyboard.sim

/**
 * How [SlipFit] treats every event the app writes to the Debug-mode log (#250). `SlipEventsTest`
 * reads the event names from the app's sources and fails when one is missing here, so a new event
 * is never ignored by accident.
 *
 * | event | use | what it means for the walk |
 * |---|---|---|
 * | `key` | KEY | a key press: see [keyUse] |
 * | `word` | CLAIM | a word finished; a correction of it is a claim, except one that only gives a name its capitals (`capitalized`, #370: no letter changed, no slip). With `late`, a word finished while the corrector loaded and checked once it came (#285): the word's first event counted it, so only a correction made then is claimed, like a `contraction`'s |
 * | `name_lowered` | IGNORED | a name's capitals taken back because a letter came right after its period ("I.e" -> "i.e", #370): case only, no letter slip |
 * | `address_kept` | TAKE_BACK | a word corrected at a period or colon put back as typed because the text went on as an address or a link ("name." + "x@", "http:" + "/", #411): the claim of its number is taken back |
 * | `address_dropped` | CHANGE | the correction an `address_kept` took back is back (#774): the letters after the period were deleted again, or they were one stray Cyrillic or Hebrew letter ("щачем.ю" -> "зачем.ю"); the claim of its number counts again |
 * | `contraction` | CLAIM | a correction made only when the ending after an apostrophe came ("o'm" to "i'm"): claims "o" to "i" |
 * | `merge` | CLAIM | two typed parts joined: a space in the word; also takes back the corrections of the earlier parts |
 * | `pick` | CLAIM | a suggestion tapped for the word being typed; the word ends |
 * | `undo` | TAKE_BACK | the latest correction or merge of that word, soon after it |
 * | `pick_up` | TAKE_BACK | as `undo`; the cursor went back into a finished word, so the word being typed is dropped; with `undone`, the text an undo put back: the undone word leaves the learner's journal |
 * | `learn_undo` | TAKE_BACK | the learner dropped the word the last undo took back: no finished-text event names that claim |
 * | `learn_revert` | TAKE_BACK | the typed word put back in the finished text, at any time later; each one names a different claim (see [SlipFit]) |
 * | `learn_fix` | CHANGE | the word edited in the finished text: its claim becomes the final word (or a new claim); each one names a different claim |
 * | `field` | RESET | another field |
 * | `text` | RESET | the field's text read when it is hidden, finished or sent; the learner checks and empties its journal right after, so it also closes the claims before it (see [SlipFit]) |
 * | `log_start` | IGNORED | the first line of every file; which files make one log is [TypistFitter.readLogs]'s call (a file cut at the size limit goes on in the next, even mid-word) |
 * | `clip_paste`, `clip_history_paste` | RESET | text pasted where the word was being typed |
 * | `image_clip` | IGNORED | copied picture dimensions and size, no edit |
 * | `clip_times`, `clip_saved` | IGNORED | how long a new copy took to read, show and save (#1079), no edit |
 * | `clip_chip_settings` | IGNORED | when the newest copy leaves the bar above the keys was changed in Settings (#706): the text is not touched |
 * | `cursor_pick` | RESET | a candidate tapped for a word the cursor was put in (#385): a finished word replaced between keys, not a word being typed |
 * | `emoji`, `phrase` | RESET | the word being typed replaced by an emoji or finished as a phrase: not a spelling fix |
 * | `wrong_letters` | RESET | the word being typed on the wrong letters replaced by the one meant in another language (#908), and the letters changed: not a slip |
 * | `emoji_code` | RESET | an emoji tapped for the code being typed (":rose"): the code, colon included, becomes the emoji; codes are never corrected, so it is not a spelling fix |
 * | `emoticon` | RESET | an emoticon offered its emoji or an emoji its text form (#288), or one was tapped or undone: emoticons are not words, so the word being typed (the "D" of ":D") is dropped, not judged |
 * | `emoji_after`, `keys_back`, `translate`, `picture_art`, `draw_me` | RESET | text put in or panels used between keys |
 * | `keys_empty` | RESET | the keys were shown empty after a show and were built again (#286): what came before was typed blind |
 * | `tool_*` | RESET | a toolbar tool used (style, translate, clipboard...; `tool_fix_errors` and `tool_punctuation` run a fix at once, #289): it may change the text |
 * | `undo_menu` | RESET | an editing action chosen between keys (#517) |
 * | `undo_tap`, `redo_tap` | RESET | the toolbar's Undo or Redo (#367) took back or put back an edit between keys; Undo right after a correction also logs the session's `undo` |
 * | `quick_fix`, `quick_fix_undo` | RESET | a one-tap fix ended (#289), its answer maybe put in place of the text, or an undo put the text back |
 * | `voice` | RESET | voice typing listened, or ended (#947): dictated text may stand where the word was being typed |
 * | `text_check_apply` | RESET | the spelling and punctuation check's fixes put in between keys (#126) |
 * | `text_check`, `text_check_list`, `text_check_ignore`, `text_check_pack` | IGNORED | the check found something, its list opened, its findings were ignored, or its rules failed to load (#126): the text is not touched |
 * | `word_lost` | RESET | the word being typed was no longer right before the cursor when a key came (#392): the app took it (its Send emptied the field) or the cursor moved, the reports of that still on their way; it is left as it is and the key starts afresh. Logged after that key, so its letter goes with the word dropped, as for `pick_up` |
 * | `word_moved` | RESET | the word being typed was left as it is (#763): a report put the cursor elsewhere ("report"), or, after late reports were let pass, the check before a key or after a pause found it gone from before the cursor ("check"); a key's letter then starts afresh, as after `word_lost` |
 * | `llm_result` | RESET | what was done with a Fix & style answer (#327): inserted, added, undone, run again or closed |
 * | `undo_kept` | IGNORED | an undo kept: the `undo` already took its claim back (`learn_undo` follows when the learner had the word) |
 * | `space_after_punct`, `punct_glue`, `dash_join` | IGNORED | spaces and dashes the keyboard fixed: not letter slips |
 * | `split_back` | IGNORED | a dictionary word split in two by the word after it ("атак" + "вообще" -> "а так", #190), or weighed and kept: a missed space, not a letter slip |
 * | `recheck` | IGNORED | the word before the last one read again with the word after it (#495): changed ("auto"), offered on the strip, the offer tapped, or a change the user rejected here. It changes a word already finished, never the one being typed, and its typed word was counted by its own `word` event. As after a `split_back`, the `undo` of a change names the text of two words, which matches no claim |
 * | `colon_unglue` | IGNORED | a letter right after a colon gives back the spaces the colon took ("so :rose"): spaces only, logged after the key of that letter, which stays the first of the word |
 * | `learn_pick_skipped` | IGNORED | why a pick taught no typo (#502). The pick itself already accounts for the text change. |
 * | `learn_word`, `learn_capital`, `suggest`, `cursor_word` | IGNORED | what the keyboard learned or offered, not what was typed (`learn_word` still marks the learner's check, see [SlipFit]; `cursor_word`: candidates for a word the cursor was put in, #385) |
 * | `gap`, `slow_key` | IGNORED | timing, counted by [TypistFitter]; the steps of a slow key and the phone's state on the first one (#292: `wait`, `ic_read`, `commit`, `session`, `suggest`, `draw`, `log`, `rest`, `ic_reads`, `ic_writes`, `ic_max`, `thermal`, `powerSave`, `importance`, `foreground`) are app health, not typing |
 * | `art_taller` | IGNORED | the picture-art panel's Taller switch: the keyboard grows or shrinks, the text is not touched (the art itself goes in as `picture_art`) |
 * | `skin_pick`, `skin_geometry` | IGNORED | gallery selection and keycap spacing change only the appearance of the keyboard (#516) |
 * | `keyboard_resize` | IGNORED | the toolbar's grabber was dragged to a new height (#25): the keys change size, the text is not touched |
 * | `keyboard_mode` | IGNORED | another keyboard mode was chosen (#1123): the keys move, the text is not touched |
 * | `stall`, `llm_run`, `llm_end`, `llm_unload`, `llm_load`, `llm_fallback`, `mlkit_start`, `translate_download`, `llm_error`, `translate_failed`, `translate_download_failed` | IGNORED | app health and tools |
 * | `catalog_refresh`, `model_download` | IGNORED | the models catalogue fetched and model files downloaded (#327): outside typing |
 * | `language_pack` | IGNORED | what is wrong with a language pack that was downloaded or installed (#945): outside typing |
 * | `style_own` | IGNORED | the Fix & style panel ran the user's own instruction (#328): its answer is only shown; Insert or Add puts it in later, with the panel in place of the keys |
 * | `entrance_stall` | IGNORED | the keyboard's entrance animation had to be ended (#286), with the animator's and the keys' window's state (#331): app health, the keys are in place after it |
 * | `update_check`, `update_install` | IGNORED | a release build asked GitHub for a newer version, or downloaded, checked and installed one (#335): app health, outside typing |
 * | `picture_art_failed`, `font_download_failed`, `font_read_failed`, `backdrop_work_failed`, `backdrop_photo_failed`, `skin_card_failed` | IGNORED | failures outside typing |
 * | `settings_*` | IGNORED | a Settings page opened, outside any text field |
 * | `backup_saved`, `backup_restored` | IGNORED | a backup file saved or restored in Settings (#58), outside any text field; after a restore the keyboard reads its words again |
 * | `home_tip_show`, `home_tip_close`, `home_news_open`, `home_news_close` | IGNORED | a tip or announcement card on the Settings home followed or closed (#181), outside any text field |
 * | `app_move` | IGNORED | the move to the new application id (#456): its steps in the old app, and the backup taken in the new one, outside any text field |
 * | `log_upload` | IGNORED | the logs sent through the crash relay (#336): counts only, outside typing |
 * | `corrector_ready` | IGNORED | the language's corrector finished loading, and how long it took (#285; `ms` 0: swapped back in at once), whether another language stays loaded for a switch back (`spare`) and the heap's limit in MB (`heapMb`, #625): app health; the late checks of the words typed meanwhile are their own `word` events |
 * | `word_deferred` | IGNORED | a word finished while the corrector loaded could not be checked once it came (#641): it stays as typed, as its own `word` event said |
 * | `long_press_first` | IGNORED | a long press showed the key's options with the one picked most first (#120): only that, the option typed goes in as its `key` |
 * | `lens` | IGNORED | a hold of the lens key ended (#401), typed or cancelled: the key it typed goes in as its own `key`, without a landing |
 *
 * Below Debug mode the log has no letters (#336, DumpScrubber): a key is its class (`letter`, `space`,
 * `delete`, ...; [keyUse] reads them) with a letter key's `row`, and a correction, pick or finished-text
 * edit carries its `slip` kind and `slipAt` position instead of its words. [SlipFit] reads such events
 * too; what it cannot tell without the letters is in its own notes.
 */
internal object SlipEvents {

    enum class Use {
        /** Says nothing about what was meant to be typed. */
        IGNORED,
        /** A key press ([keyUse]). */
        KEY,
        /** The text around the word changed without keys: the word being typed and a Delete run under way are dropped, not judged. */
        RESET,
        /** A typed word and what it became: counted when its log ends, unless taken back. */
        CLAIM,
        /** Takes a claim back: not a slip. */
        TAKE_BACK,
        /** Changes what a claim became. */
        CHANGE,
    }

    val EVENTS: Map<String, Use> = buildMap {
        put("key", Use.KEY)
        listOf("word", "contraction", "merge", "pick").forEach { put(it, Use.CLAIM) }
        listOf("undo", "pick_up", "learn_undo", "learn_revert", "address_kept").forEach { put(it, Use.TAKE_BACK) }
        listOf("learn_fix", "address_dropped").forEach { put(it, Use.CHANGE) }
        listOf(
            "field", "text", "voice", "clip_paste", "clip_history_paste", "emoji", "emoji_code", "emoticon", "phrase", "wrong_letters",
            "emoji_after", "keys_back", "keys_empty", "translate", "picture_art", "draw_me",
            "quick_fix", "quick_fix_undo", "llm_result", "undo_menu", "undo_tap", "redo_tap", "cursor_pick", "word_lost", "word_moved",
            "text_check_apply",
            // The editor stopped answering in time (#782): the next keys type plain, the word is not checked.
            "read_cut",
        ).forEach { put(it, Use.RESET) }
        listOf(
            "log_start", "undo_kept", "space_after_punct", "punct_glue", "colon_unglue", "dash_join", "split_back", "recheck", "learn_word", "learn_capital", "learn_pick_skipped", "suggest", "cursor_word",
            "skin_pick", "skin_geometry",
            "gap", "slow_key", "art_taller", "keyboard_resize", "keyboard_mode", "stall", "entrance_stall", "llm_run", "llm_end", "llm_unload", "llm_load", "llm_fallback", "mlkit_start", "translate_download", "llm_error", "translate_failed", "translate_download_failed",
            "style_own", "log_upload", "update_check", "update_install",
            "picture_art_failed", "font_download_failed", "font_read_failed", "backdrop_work_failed", "backdrop_photo_failed", "skin_card_failed",
            "catalog_refresh", "model_download", "language_pack", "corrector_ready", "word_deferred", "backup_saved", "backup_restored", "app_move", "long_press_first",
            "name_lowered", "image_clip", "clip_times", "clip_saved", "clip_chip_settings", "lens", "text_check", "text_check_list", "text_check_ignore", "text_check_pack",
            "home_tip_show", "home_tip_close", "home_news_open", "home_news_close",
        ).forEach { put(it, Use.IGNORED) }
    }

    /**
     * Events logged with a name made at run time: the fixed start of the name. "tool_" also covers the
     * one-tap fixes, `tool_fix_errors` and `tool_punctuation` (#289).
     */
    val PREFIXES: Map<String, Use> = mapOf("tool_" to Use.RESET, "settings_" to Use.IGNORED)

    fun use(event: String): Use? = EVENTS[event] ?: PREFIXES.entries.firstOrNull { event.startsWith(it.key) }?.value

    /** What a key press does to the word being typed. */
    enum class KeyUse {
        /** A letter of the word. */
        LETTER,
        /** Deletes the last letter: a Delete run that may repair a slip. */
        DELETE,
        /** Finishes the word: Space, Enter, punctuation, digits, any key outside the letter mode. */
        END,
        /** Moves away from the word without finishing it (cursor, language, panels): see [Use.RESET]. */
        RESET,
        /** Changes nothing in the text (Shift, the mode keys: the next key tells). */
        NONE,
    }

    /** Every special key of the keyboard (DynamicKeyboardView.SpecialKey), by the name the log writes. */
    val SPECIAL_KEYS: Map<String, KeyUse> = mapOf(
        "SHIFT" to KeyUse.NONE, "MODE_NUM" to KeyUse.NONE, "MODE_SYM" to KeyUse.NONE, "MODE_ALPHA" to KeyUse.NONE,
        "MODE_PAD" to KeyUse.NONE,
        "SPACE" to KeyUse.END, "ENTER" to KeyUse.END,
        "DELETE" to KeyUse.DELETE,
        "HALF_SPACE" to KeyUse.LETTER, // typed and logged as text (#1291)
        "LANG" to KeyUse.RESET, "LANG_PREV" to KeyUse.RESET, "LANG_NEXT" to KeyUse.RESET,
        "CURSOR_LEFT" to KeyUse.RESET, "CURSOR_RIGHT" to KeyUse.RESET, "DELETE_WORD" to KeyUse.RESET,
        "CURSOR_UP" to KeyUse.RESET, "CURSOR_DOWN" to KeyUse.RESET,
        "DELETE_FORWARD" to KeyUse.RESET, "SELECT_WORDS" to KeyUse.RESET, "EMOJI" to KeyUse.RESET,
        "SELECT_SENTENCES" to KeyUse.RESET, "DELETE_SENTENCE" to KeyUse.RESET,
        "DELETE_WORD_FORWARD" to KeyUse.RESET, "DELETE_SENTENCE_FORWARD" to KeyUse.RESET,
    )

    /**
     * The classes a key is logged as without letters (DumpScrubber.keyClass, #336). Every Delete-like
     * key is `delete` there: a Delete Word press reads as one Delete.
     */
    val KEY_CLASSES: Map<String, KeyUse> = mapOf(
        "letter" to KeyUse.LETTER, "delete" to KeyUse.DELETE, "shift" to KeyUse.NONE,
        "space" to KeyUse.END, "enter" to KeyUse.END, "digit" to KeyUse.END, "symbol" to KeyUse.END,
    )

    /** What the key [k] (its text, or a special key's name) pressed in [mode] does. */
    fun keyUse(k: String, mode: String?): KeyUse {
        SPECIAL_KEYS[k]?.let { return it }
        KEY_CLASSES[k]?.let { return if (it == KeyUse.LETTER && mode != "ALPHA") KeyUse.END else it }
        val c = k.singleOrNull()
        return if (mode == "ALPHA" && c != null && c.isLetter()) KeyUse.LETTER else KeyUse.END
    }
}
