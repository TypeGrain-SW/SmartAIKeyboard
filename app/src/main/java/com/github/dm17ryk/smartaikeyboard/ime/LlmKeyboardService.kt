package com.github.dm17ryk.smartaikeyboard.ime

import android.Manifest
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.about.ChangeLog
import com.github.dm17ryk.smartaikeyboard.engine.ArabicLetters
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.EmojiHints
import com.github.dm17ryk.smartaikeyboard.engine.EmojiSearch
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.Phrases
import com.github.dm17ryk.smartaikeyboard.engine.RulePack
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import kotlin.math.abs
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters
import com.github.dm17ryk.smartaikeyboard.engine.correctBehind
import com.github.dm17ryk.smartaikeyboard.ui.AppIconColors
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.recheckOfferLabel
import com.github.dm17ryk.smartaikeyboard.ui.ClipboardPanelView
import com.github.dm17ryk.smartaikeyboard.ui.EditPanelView
import com.github.dm17ryk.smartaikeyboard.ui.VoiceHelp
import com.github.dm17ryk.smartaikeyboard.ui.VoicePanelView
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.ui.EmojiPanelView
import com.github.dm17ryk.smartaikeyboard.ui.HoldPopup
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.NavBarRoom
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import com.github.dm17ryk.smartaikeyboard.ui.ToolsPanelView
import com.github.dm17ryk.smartaikeyboard.emoji.Emoji
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiCatalog
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiGroup
import com.github.dm17ryk.smartaikeyboard.emoji.EmojiPrefs
import com.github.dm17ryk.smartaikeyboard.settings.NeverSuggest
import com.github.dm17ryk.smartaikeyboard.settings.AiReportOpener
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.voiceSize
import com.github.dm17ryk.smartaikeyboard.debug.AddressToken
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.debug.MainThreadWatch
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.debug.WordFree
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.CrashState
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.llm.ThermalPolicy
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import com.github.dm17ryk.smartaikeyboard.settings.TextCheckMode
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.translate.DrawMe
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.voice.AndroidSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.DictatedText
import com.github.dm17ryk.smartaikeyboard.voice.MainVoiceTimer
import com.github.dm17ryk.smartaikeyboard.voice.Recognizer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping
import com.github.dm17ryk.smartaikeyboard.voice.own.Hints
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeechTry
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey

class LlmKeyboardService : InputMethodService() {


    private lateinit var dyn: DynamicKeyboardView
    private val keyboardLanguages by lazy { KeyboardLanguages(this) }
    /** What the settings held when [languages] was read ([reloadLanguages]). */
    private var languagesStored: List<Any?>? = null
    /** The letter pages; languages with the same letters share one, which goes by the first of them (#981). */
    private lateinit var languages: List<KeyboardLanguage>
    private var currentLangIndex: Int = 0
        set(value) {
            field = value
            if (::languages.isInitialized) CrashState.language = currentLangCode() // for a crash dump (#241)
        }

    private var inputRoot: View? = null

    // --- автокоррекция ---
    private lateinit var correctors: CorrectorRepository
    private lateinit var session: AutocorrectSession
    private lateinit var learner: FinalEditLearner
    /** The learner's window of the field as last read (see [takeFieldSnapshot]); null when unknown. */
    private var fieldWindow: FieldWindow? = null
    /** The field's text as last read ([fieldWindow]); null when unknown. */
    private val fieldText: String? get() = fieldWindow?.text
    /** The field [fieldText] was read in (#427); null when none is open. */
    private var fieldKey: FieldKey? = null
    private val snapshotRunnable = Runnable { readLimit.during(SNAPSHOT_KIND) { takeFieldSnapshot() } }
    private var strip: SuggestionStripView? = null

    // --- toolbar and emoji panel ---
    private var toolbar: ToolbarView? = null
    private var emojiPanel: EmojiPanelView? = null
    private var emojiOpen = false
    /** Loaded once off the main thread; null until then. */
    private var emojiGroups: List<EmojiGroup>? = null
    private val emojiPrefs by lazy { EmojiPrefs(this) }
    /** Translate & style (#133); made the first time it opens. */
    private var stylePanel: StylePanelController? = null
    private var styleOpen = false
    /** The Translate panel (#149); made the first time it opens. */
    private var translatePanel: TranslatePanelController? = null

    /** The phone's languages [stylePanel] and [translatePanel] were built in: their labels are read once (#185). */
    private var panelLocales: android.os.LocaleList? = null
    private var translateOpen = false
    /** Type for Translate: the keys are shown, and what they type goes into the panel, not the field. */
    private var translateTyping = false
    /** The Fix & style panel's language search (#207): the keys are shown, and type the search, not the field. */
    private var styleSearching = false
    /** Back went down while a panel had a menu or search to close: its up closes it. Null: Back works as usual. */
    private var backCloses: BackCloses? = null
    /** Every tool as a tile (#24); made the first time it opens. */
    private var toolsPanel: ToolsPanelView? = null
    private var toolsOpen = false
    /** The clipboard history (#22); made the first time it opens. */
    private var clipPanel: ClipboardPanelView? = null
    private var clipOpen = false
    /** The editing panel (#28); made the first time it opens. */
    private var editPanel: EditPanelView? = null
    private var editOpen = false
    /** The listening panel of voice typing (#948); made the first time it opens. */
    private var voicePanel: VoicePanelView? = null
    private var voiceOpen = false
    /** Select on the editing panel: the arrows extend the selection. */
    private var editSelecting = false
    /** Picture to art (#217); made the first time a picked picture comes back. */
    private var artPanel: PictureArtPanelController? = null
    private var artOpen = false
    /** The tool the art panel is open for: Picture to art, or Draw me. */
    private var artTool = Tool.PICTURE_ART
    /** The one-tap Fix errors and Punctuation tools (#289); made the first time one is used. */
    private var quickFix: QuickFixController? = null
    private var pinnedTools = Tools.DEFAULT_PINNED
    /** The keyboard's mode (#1123), one-handed (#30) with the strip of its buttons beside the keys among them. */
    private val layoutModes by lazy {
        KeyboardModeController(this, dyn).also { h ->
            h.feedback = { v -> tapFeedback(v) }
            // Keys on screen are rebuilt for the new width; an open panel just resizes, and the keys follow when it closes.
            h.onChanged = { if (!emojiOpen && !styleOpen && !translateOpen && !toolsOpen && !clipOpen && !editOpen && !artOpen && !voiceOpen) rerender() }
        }
    }
    /**
     * False in password fields: their text never goes to the tools that read it. Fields that only ask for
     * no learning keep them, since every tool runs on the phone (#303, [FieldPrivacy]).
     */
    private var aiAllowed = true
    /** The editor's selection as onUpdateSelection last reported it; the panel rewrites from it. */
    private var selStart = -1
    private var selEnd = -1
    /** True while [selStart] and [selEnd] are where the editor is: no edit was sent since they were reported. */
    private var selectionFresh = false
        set(value) {
            field = value
            selectionKept = false
        }

    /**
     * [selectionFresh] but for finishComposingText sent since, which moves no cursor ([beforeFinishComposing]);
     * for [reportedSelection] only.
     */
    private var selectionKept = false

    /**
     * A selection was reported since the field was last read for the history: a read after the report
     * found where the selection is since, so the history does not take the report's selection (#810).
     */
    private var selectionSinceRead = false

    /**
     * A late report of the keyboard's own edits came since [selStart] and [selEnd] were last set (#763):
     * it may as well have been a tap, so what writes by them reads the selection first ([knowSelection]).
     */
    private var selectionUnsure = false

    /** [selStart] for what writes by it (a rewrite, Translate's Use): read first after a late report; -1 when the editor does not say. */
    private val sureSelStart: Int get() = if (knowSelection()) selStart else -1

    /** [selEnd], as [sureSelStart]. */
    private val sureSelEnd: Int get() = if (knowSelection()) selEnd else -1

    /**
     * [selStart]..[selEnd] while they are where the editor is: reported (or read) with no edit sent since,
     * and no late report after them; null otherwise. A tool's read of the field checks an editor's answer
     * that says otherwise ([RewriteEdit.read]), and its write goes by it when the read back is cut
     * ([RewriteEdit.write], #842). A tap elsewhere not yet reported leaves it old: it is no proof. Ending the
     * word ([selectionKept]) leaves it. Reads nothing.
     */
    private val reportedSelection: IntRange?
        get() = if ((selectionFresh || selectionKept) && !selectionUnsure && selStart >= 0 && selEnd >= 0) {
            minOf(selStart, selEnd)..maxOf(selStart, selEnd)
        } else {
            null
        }

    /**
     * After a late report ([selectionUnsure]): [selStart] and [selEnd] read from the editor, where it is
     * now. True when they are where it is as far as is known; false when it does not say.
     */
    private fun knowSelection(ic: InputConnection? = connection): Boolean {
        if (!selectionUnsure) return true
        val extracted = ic?.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = REPORT_CHARS }, 0) ?: return false
        if (extracted.selectionStart < 0 || extracted.selectionEnd < 0) return false
        selStart = extracted.startOffset + minOf(extracted.selectionStart, extracted.selectionEnd)
        selEnd = extracted.startOffset + maxOf(extracted.selectionStart, extracted.selectionEnd)
        selectionUnsure = false
        selectionFresh = true // read just now: what asks [selectionFresh] next needs no read of its own (#772)
        return true
    }

    /**
     * The editor connection; every edit sent through it makes [selStart] and [selEnd] stale. While a key
     * or a selection report is handled, its reads of the text around the cursor share one read (#345).
     */
    private val connection: InputConnection?
        get() = currentInputConnection?.let {
            EditTrackingConnection(it, keyTiming, cursorText, expected, ::beforeEdit, ::pasteText, readLimit, ::beforeFinishComposing)
        }

    /** The text the editor's Paste puts in, when known; see [pastedText]. */
    private fun pasteText(): String? = pastedText(primaryClip())

    private fun primaryClip() = try {
        clipboard?.primaryClip
    } catch (e: RuntimeException) {
        null // not the active keyboard (SecurityException), or a clip too big to pass over
    }

    /** The field's own undo history (#367), for the toolbar's Undo and Redo; see [EditHistory]. */
    private val history = EditHistory()
    /** False in password fields: their text is never kept, so they have no history. */
    private var historyAllowed = false
    /** A selection report came since the history last read the field: it may hold an edit not yet in a step. */
    private var historyBehind = false
    /** The next selection report ends a step (an edit outside the keys): read the field right after it. */
    private var historyBoundary = false
    /** Undo, Redo or Undo of a correction is sending its edits: they are not new steps. */
    private var applyingHistory = false
    /** The read of the field after this Undo or Redo's edits was cut (#808): it is still due ([readOwed]). */
    private var readBackOwed = false
    /** The slow spell ([ReadLimit.slowSpells]) a tap that did nothing last said so in ([slowTap]); -1 for none. */
    private var slowTapSpell = -1
    /** The field as the keyboard's own edits since the last read leave it (#367); see [ExpectedField]. */
    private val expected = ExpectedField(SystemClock::uptimeMillis)
    /**
     * An address token was typed, pasted or read in this field (#662): while the keyboard's copy of the field is not known (after
     * Backspace, a cursor key, a paste) the log hides what is typed, as it may be inside that address ([addressNow]). Main thread only.
     */
    private var addressInField = false
    private var scannedText: String? = null
    private var scannedHasAddress = false
    /** The field could not be read whole the last time it was read ([noteHistory]): an editor that keeps its text to itself (#742). */
    private var textWithheld = false
    /** The field started with text in it, the app's draft or autofill (#742): text the keyboard did not type. */
    private var outsideText = false
    /**
     * The cursor was put where it is by something else than typing since the last white space typed (#742): a Delete or cursor key,
     * a tap, a paste, an edit of the app's, the start of the field. Typing there may go on with the token the cursor is in.
     */
    private var tokenUnsure = false
    /** The token at the cursor may have a local part: a letter, digit, mark or symbol was typed in it, or [tokenUnsure]. */
    private var tokenLocal = false
    /**
     * The token being typed is in an e-mail address (#742): an at sign was typed after a local part in it, or, typing begun where
     * the cursor was not sure in an editor that keeps its text, the text before the cursor was one ([peekAddress]).
     */
    private var tokenInAddress = false
    /** [text] was put into the field by the keyboard (a paste): when it holds an address, the field held one ([addressInField]). */
    private fun noteAddressText(text: CharSequence) {
        if (AddressToken.hasAddress(text)) addressInField = true
        // Typing right after it goes on with its last token, glued to whatever was before it.
        tokenUnsure = true
        tokenLocal = true
    }
    /**
     * Whether the text an event holds is part of an address: from the copy of the field as the keyboard's own edits leave it. Where
     * that is not known, yes when the field held an address before, no when it never did, so a field without one loses nothing.
     * Once the copy is known again, the field holds an address only when that text does (#742). Where it is not known, also yes
     * in the domain after an at sign typed after a local part; known or not, in a word the text before which is an address, whoever
     * put that text there (a paste through the system menu, autofill, a drop: [AutocorrectSession.wordInEmail]). In an editor that never
     * gives its text whole ([textWithheld]), the field's address hides what is typed only where the cursor is not sure
     * ([tokenUnsure]): what is typed after a white space is a token of its own.
     */
    private fun addressNow(): Boolean {
        val state = expected.state
        // A word the text before which is an address, also where the copy of the field is behind a tap told late (#742). Where the
        // copy is not known, what is hidden as an address tells that the field holds one: its `text` event shows no part of it.
        val inAddress = session.wordInEmail || state == null &&
            (tokenInAddress || if (textWithheld) tokenUnsure && (addressInField || outsideText) else addressInField)
        if (inAddress) addressInField = true
        if (inAddress || state == null) return inAddress
        if (AddressToken.around(state.text, state.selStart, state.selEnd)) {
            addressInField = true
            return true
        }
        if (state.text !== scannedText) {
            scannedText = state.text
            scannedHasAddress = AddressToken.hasAddress(state.text)
        }
        addressInField = scannedHasAddress
        return false
    }

    /**
     * A key that types where the cursor is not sure ([tokenUnsure]), in an editor that keeps its text to itself ([textWithheld]), with
     * Debug mode on: whether it goes on with an address the keyboard did not type (a paste through the system menu, autofill, a drop,
     * the app's draft) is told from the text before the cursor before the key is logged (#742). That text is read for the key anyway,
     * where its word starts ([AutocorrectSession.cursorInEmail]): the key's reads share one ([cursorText]).
     */
    private fun peekAddress(ev: DynamicKeyboardView.KeyEvent) {
        if (ev.text.isNullOrEmpty() || !tokenUnsure || !textWithheld || !DebugLog.enabled || DebugLog.paused) return
        if (expected.state != null || session.currentWord.isNotEmpty() || tokenInAddress) return
        if (session.cursorInEmail()) tokenInAddress = true
    }

    /** What the key [ev] tells of the token at the cursor, once it is logged (#742): see [tokenUnsure], [tokenLocal], [tokenInAddress]. */
    private fun noteKeyToken(ev: DynamicKeyboardView.KeyEvent) {
        val text = ev.text
        val special = ev.special
        when {
            special == SpecialKey.SPACE || special == SpecialKey.ENTER || !text.isNullOrEmpty() && AddressToken.isSpace(text.last()) -> {
                tokenUnsure = false
                tokenLocal = false
                tokenInAddress = false
            }
            !text.isNullOrEmpty() -> if (holdsLocal(text)) tokenLocal = true
            special != null && special !in TOKEN_NEUTRAL_KEYS -> {
                tokenUnsure = true
                tokenLocal = true
            }
        }
    }

    /** Whether [text] has a character a local part can be made of ([AddressToken.isLocalPartChar], [AddressToken.isLocalSymbol]). */
    private fun holdsLocal(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (AddressToken.isLocalPartChar(cp) || AddressToken.isLocalSymbol(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }
    /** A selection report is being handled: its edits (the word being typed kept as it is) are not a key's. */
    private var handlingReport = false
    /**
     * A step ends where the field is now (a word or line just ended, an edit outside the keys, a
     * selection, a field the app may have cleared): the next key reads the field before its first edit
     * if the read due has not run yet, so nothing it types joins what came before or is taken for it.
     */
    private var readOwed = false
    /** A read of the field ([snapshotRunnable]) is posted and has not run yet. */
    private var snapshotPending = false
    /** That read is due right away, not after the pause. */
    private var snapshotSoon = false
    /** The keyboard sent an edit since the history last read the field. */
    private var editedSinceRead = false
    /**
     * A key edited the field while what the keyboard's edits left was not known ([expected]): the
     * history starts afresh from the next read. When unsure, Undo loses its steps, never brings back
     * text the app may have taken (its Send button) while the key was on its way.
     */
    private var historyUnsure = false
    /** The correction Undo would take back ([AutocorrectSession.correctionToken]), and the field right after it; see [bindCorrection]. */
    private var boundCorrection: Any? = null
    private var correctionField: FieldState? = null
    /**
     * The editor's last report (onUpdateSelection's candidates) showed composing text the keyboard did
     * not put there: not where its own edits had left theirs ([expected]) when the report came, or, when
     * that was not known, not as long as the word being typed. Undo writes nothing then, and the history
     * stays as it is. Its edit names the text to replace as composing text ([stepTo]), but an editor that
     * keeps its own (it ignores finishComposingText) may ignore that too, and an editor in another app
     * says yes to both whatever it did: the replacement would go in place of that composing text. It
     * holds until the next report, whatever the keyboard sent since: an edit that changed nothing (Select
     * All of what is selected) gets none (#381).
     */
    private var composingNotOurs = false

    /**
     * [beforeEdit] for finishComposingText: the composing text ends where it is and no cursor moves, so a
     * selection reported with no other edit since is still where the editor is ([selectionKept], #842).
     */
    private fun beforeFinishComposing() {
        val kept = selectionFresh || selectionKept
        beforeEdit()
        selectionKept = kept
    }

    /**
     * Every edit sent through [connection] comes here first: the reported selection is out of date
     * after it. An edit outside the keys (a paste, an emoji, a tool's answer, a picked suggestion) is a
     * step of its own in the history (#367): the field is read before it, if it may have changed since
     * the last read, so the typing before it stays a step apart. It is read again right after it, and
     * before the next key's edit if that comes first: an edit that leaves the cursor where it was (a
     * one-tap fix to a word as long) gets no selection report. It is read before it too when the text
     * the keyboard's edits left selected is not what the editor has selected (the app's Send emptied
     * the field), so a Cut of it is not taken for the keyboard's. A key's edit is handled by [keyEdited].
     */
    private fun beforeEdit() {
        if (historyAllowed && !applyingHistory && !cursorText.active) {
            if (historyBehind || expected.state?.let(::selectionHolds) == false) takeFieldSnapshot()
            history.split()
            historyBoundary = true
            readOwed = true
            // Posted: it runs once the edits sent now (a batch of them) are done.
            scheduleSnapshot()
        } else if (cursorText.active) {
            keyEdited()
        }
        editedSinceRead = true
        selectionFresh = false
        editedSinceReport = true
        editsSent++
        pickedCursor = -1
        cursorWord = null // the text around the cursor changes: the word found there is out of date (#385)
    }

    /**
     * The keyboard sent an edit, or a key event, since the last selection report: the next report is
     * most likely the result of it, not the user moving the cursor (#385).
     */
    private var editedSinceReport = false

    /**
     * Where a pick at the cursor ([pickAtCursor]) put the cursor, with nothing sent since and no report
     * yet; -1 for none. A report of another place is the user's, [editedSinceReport] or not: a pick that
     * leaves the cursor where it was ("bronw|" to "brown|") gets no report, as editors report only a
     * change, so the next one is the user's own move (#385).
     */
    private var pickedCursor = -1

    /** The word the user put the cursor in or next to, with nothing typed since (#385); see [CursorWord]. */
    private var cursorWord: CursorWord? = null

    /** The strip shows candidates for [cursorWord]. */
    private var cursorWordShown = false

    /** The word [cursorWord] the last `cursor_word` event was logged for, so a redraw is not logged again. */
    private var loggedCursorWord: CursorWord? = null

    /**
     * A key sent an edit (#367); a key reads the editor little (#345), so the field is read here only
     * when it is not as the history expects it.
     * - Before the key's first edit, what it read of the text around the cursor is checked against the
     *   field the keyboard's own edits left ([expected]): text that differs was changed by the app (its
     *   Send button cleared it, the user moved the cursor), so the field is read before this key writes.
     * - When a step ends right before this key ([readOwed]) and the read due has not run yet, the field
     *   the key's read agrees with is noted as it is; a key that read nothing yet reads the text before
     *   the cursor for that, once (it is shared with the key's own readers), not the whole field.
     * - With text selected, the selected text is read too: what is on either side of it does not tell
     *   the selected draft from the empty field the app's Send left.
     * - A key that edits while the field is not known (a key event the editor handled its own way, not
     *   read since) starts the history afresh from the next read ([historyUnsure]): when unsure, Undo
     *   loses its steps rather than bring back a message the app sent meanwhile. Delete is let be: it
     *   can only take text away, a field found empty after it starts afresh anyway, and what it takes
     *   is the keyboard's only when the text before the cursor was checked right before it ([checkBeforeDelete]).
     * - At the key's first edit after a read, the selection reported since is what an undo of it gives
     *   back, unless a read since the report found the field (the key's own, or one a moment later), or a
     *   selection of the keyboard's own edits is still to be reported: the one reported may be an older
     *   one of theirs, late (#810). Typing over a selection is a step of its own.
     * - The field is read shortly after, even when the editor reports nothing (an edit that leaves the
     *   cursor where it was), and an edit outside the keys right after reads it first.
     */
    private fun keyEdited(rawDelete: Boolean = false) {
        if (!historyAllowed || applyingHistory) return
        val firstEdit = cursorText.unedited && !handlingReport
        val agrees = if (firstEdit) expected.state?.let(::keyAgrees) else null
        val read = when {
            agrees == false -> takeFieldSnapshot()
            readOwed && agrees == true -> { noteExpected(); true }
            readOwed -> takeFieldSnapshot()
            else -> false
        }
        if (firstEdit && !rawDelete && expected.state == null) historyUnsure = true
        if (!editedSinceRead) {
            // The report may be an older selection of the keyboard's own edits come late (the text an Undo
            // selected to replace), not the user's (#810): not taken when a read since found the field, or
            // while a selection of the keyboard's edits is still to be reported.
            val seen = selectionFresh && selectionSinceRead && !read && expected.openStates == 0
            if (seen) history.selectionSeen(minOf(selStart, selEnd), maxOf(selStart, selEnd))
            history.present?.let { if (it.selStart != it.selEnd) history.endStep() }
        }
        editedSinceRead = true
        historyBehind = true
        if (!snapshotPending) scheduleSnapshot(SNAPSHOT_DELAY_MS)
    }

    /**
     * The field is as the keyboard's edits left it, as the key's own read of it shows: the history
     * notes it so without reading it again (#345). The read due is put off to the pause after the keys.
     */
    private fun noteExpected() {
        val state = expected.state ?: return
        mainHandler.removeCallbacks(snapshotRunnable)
        snapshotPending = false
        noteHistory(state)
    }

    /**
     * Whether the field is [state], what the keyboard's edits left, as far as this key, before its
     * first edit, can tell from what it read around the cursor; see [keyEdited]. Null when it cannot.
     */
    private fun keyAgrees(state: FieldState): Boolean? {
        var sides = cursorText.agrees(state)
        if (sides == null && readOwed) {
            // A read is due and this key read nothing yet (a digit right after a space): the text before
            // the cursor, read once for the whole key (#345), checks the field without reading it whole.
            connection?.getTextBeforeCursor(1, 0)
            sides = cursorText.agrees(state)
        }
        if (sides == false || !selectionHolds(state)) return false
        // The selected text was maybe read just now, both sides with it.
        return sides ?: cursorText.agrees(state)
    }

    /**
     * The text [state] has selected is what the editor has selected now, checked only when there is a
     * selection (#367): a read before or after the cursor does not show it, and with all of it selected,
     * the text on both sides of it is as empty as a field the app emptied. A key's own first read took
     * it with that text when it could ([CursorText.selectedRead]); else it is read here.
     */
    private fun selectionHolds(state: FieldState): Boolean {
        if (state.selStart == state.selEnd) return true
        // A key that read nothing yet (a digit) reads the text around the cursor now, the selection
        // with it, where the editor gives that in one read: the key's own reads after its edit are
        // served from it (#345). Where it does not, nothing more is read here.
        if (cursorText.selectedRead == null && cursorText.unedited) (connection as? EditTrackingConnection)?.readAround()
        val selected = cursorText.selectedRead ?: connection?.getSelectedText(0)?.toString()
        return selected == state.text.substring(state.selStart, state.selEnd)
    }

    /** A word or line ends here (#367): the field is read right after this key, or before the next one's edit. */
    private fun stepEnds() {
        if (!historyAllowed) return
        readOwed = true
        scheduleSnapshot()
    }

    /**
     * Reads the field ([takeFieldSnapshot]) after [delayMs], in place of any read already due; a read
     * due right away stays so (a word just ended is read before the next key, not after the pause).
     */
    private fun scheduleSnapshot(delayMs: Long = 0L) {
        if (delayMs > 0L && snapshotPending && snapshotSoon) return
        mainHandler.removeCallbacks(snapshotRunnable)
        if (delayMs == 0L) mainHandler.post(snapshotRunnable) else mainHandler.postDelayed(snapshotRunnable, delayMs)
        snapshotPending = true
        snapshotSoon = delayMs == 0L
    }

    /** The text around the cursor, read once per key (#345); see [CursorText]. */
    private val cursorText = CursorText { historyAllowed && expected.state?.let { it.selStart != it.selEnd } == true }
        .also { it.lowerAfterShortForm = ::lowerAfterShortForm }

    /** A short form a lower-case word follows (" ~" in the language's list) starts no sentence for auto caps (#801); false while the list is not loaded. */
    private fun lowerAfterShortForm(word: String, ownCapital: Boolean): Boolean =
        currentCorrector()?.lowerFollowsShortForm(word, ownCapital) == true
    /** Where a key's time goes, step by step, in debug mode (#292); see [timedKey]. */
    private val keyTiming = KeyTiming()

    /** The counts of My typing (#1179). */
    private val typingCounts by lazy { TypingCounts.of(this) }
    /**
     * How long a key, a pick or a report waits for the editor (#782), in every mode: past it, reads give
     * null and the readers that would write by them go the safe way ([ReadLimit.refusing]).
     */
    private val readLimit = ReadLimit().also { limit ->
        cursorText.readsRefused = { limit.refusing }
        limit.onCut = { cut ->
            DebugLog.event("read_cut", "kind" to cut.kind, "ms" to cut.ms, "reads" to cut.reads, "refused" to cut.refused, "pause" to cut.pauseMs)
            // What was not read may have moved the word: checked against the field before a key types on it,
            // or after a pause, and dropped when that cannot be told ([settleWord]).
            if (session.currentWord.isNotEmpty()) wordUnsure()
        }
    }
    /** The next slow key carries the phone's state: the first of a field or a show (#292). */
    private var deviceStateDue = true
    /** The word the visible suggestions were computed for; null while they are outdated. */
    private var suggestionsWord: String? = null
    private val suggestionWorker = Executors.newSingleThreadExecutor { r -> Thread(r, "suggestions") }
    private val suggestionGeneration = AtomicInteger()
    private val mainHandler = Handler(Looper.getMainLooper())

    // --- режимы: буквы / 123 / {&=} ---
    private enum class Mode { ALPHA, NUM, SYM, PAD }
    private var mode: Mode = Mode.ALPHA
    /** The digit pad the field asks for (#146): its "123" key opens it; null in text fields. */
    private var padKind: PadKind? = null
    
    @Volatile private var switchingLang = false

    private fun handleLang(step: Int) {
        if (switchingLang)
            return
        switchingLang = true
        try {
            switchLang(step) // внутри уже вызовет renderCurrentLayout(...)
        } finally {
            switchingLang = false
        }
    }

    override fun onCreate() {
        super.onCreate()
        languagesStored = keyboardLanguages.stored()
        languages = keyboardLanguages.pages()
        val sysLang = resources.configuration.locales[0].language
        currentLangIndex = languages.indexOfFirst { page -> page.all.any { it.id.equals(sysLang, true) } }.coerceAtLeast(0)
        dyn = DynamicKeyboardView(this) { ev -> timedKey(ev) }
        dyn.onKeyDown = ::prepareWordEnd
        // The long-press option picked most comes first (#120), counted only where the field may learn.
        dyn.longPressOrder = PickedFirstOrder(
            LongPressPicks.of(this),
            enabled = { typingPrefs.longPressByUse },
            counting = { session.learningEnabled },
        )

        // провайдер подписей языков для бабла на пробеле
        dyn.langPeekProvider = {
            val prev = languages[wrapIndex(currentLangIndex - 1)].nameOrLabel()
            val curr = languages[wrapIndex(currentLangIndex)].nameOrLabel()
            val next = languages[wrapIndex(currentLangIndex + 1)].nameOrLabel()
            Triple(prev, curr, next)
        }

        correctors = CorrectorRepository(this)
        correctors.onLoaded = { lang, loaded, ms ->
            // The keys went to another language meanwhile: only the words left waiting for this one are learned (#1003).
            if (lang == currentLangCode()) correctorLoaded(lang, loaded, ms) else learner.onLoaded(lang, loaded)
        }
        correctors.onLoadedAhead = { lang, loaded -> learner.onLoaded(lang, loaded) }
        session = AutocorrectSession(EditorTarget()) { currentCorrector() }
        session.clock = SystemClock::uptimeMillis
        session.typedAgainClock = SystemClock::elapsedRealtime
        // Right after a language switch its dictionary is still loading: the log says so (#245).
        session.whyNoCorrector = { if (correctors.isLoading(currentLangCode())) "loading" else "noDictionary" }
        // The language of each word, for the words before it and those typed on the wrong page (#978).
        session.languages = { languages.getOrNull(currentLangIndex)?.let { here -> currentCorrector()?.let { wrongLetterLists.languages(here, languages, it, correctors::loaded) } } }
        session.correctorOf = correctors::loaded
        // The other languages with the letters of this page correct and suggest too, while they are kept ready (#980).
        session.shared = { languages.getOrNull(currentLangIndex)?.let { here -> currentCorrector()?.let { wrongLetterLists.shared(here, languages, it, correctors::loaded) } } }
        session.onWordChanged = { showSuggestions(it) }
        session.readsCut = { readLimit.refusing } // the editor stopped answering in time (#782)
        DebugLog.init(this)
        // An entrance that had to be ended: its first frame never came, or it never finished (#286), and
        // what may have held it up: the animator, the keys' window, the animation scale (#331).
        dyn.onEntranceStalled = { stall -> DebugLog.event("entrance_stall", *stall.fields().toTypedArray()) }
        // A keyboard start sends the crashes kept so far, if automatic crash reports are on (#248).
        CrashRelay.sendAtStart(this)
        // ...and the feedback messages that could not go when written (#278).
        FeedbackRelay.sendAtStart(this)
        session.trace = { event, fields -> keyTiming.measure(KeyTiming.Phase.LOG) { logEvent(event, fields) } }
        // A word ended after a language switch teaches the language it was typed in (#964).
        learner = FinalEditLearner { session.corrector() }
        // ...and so does a word of another language (#979): to its own list, while its language is kept ready.
        learner.languageOf = session::languageOf
        learner.correctorOf = correctors::loaded
        // "Also send corrected words" (#336): a word is kept only when the loaded dictionary calls it common.
        DebugLog.commonWords = DumpScrubber.CommonWords { lang, word -> correctors.get(lang)?.isCommon(word) == true }
        // Whether the token at the cursor is an address, for the flag of every event of typed text (#662): from the keyboard's own copy of
        // the field, no read of the editor. It is main thread state; an event logged elsewhere gets no flag.
        DebugLog.addressProbe = { Looper.myLooper() === Looper.getMainLooper() && addressNow() }
        learner.trace = { event, fields -> keyTiming.measure(KeyTiming.Phase.LOG) { logEvent(event, fields) } }
        learner.onModelChanged = { correctors.savePersonal(it) }
        learner.capitals = { lang -> correctors.capitalsOf(lang) }
        learner.onCapitalsChanged = { correctors.saveCapitals() }
        session.countsIn = { if (countsHere()) touchPlace?.let(typingCounts::mark) else null }
        learner.countsIn = { session.typedAt }
        learner.onWordStayed = typingCounts::word
        learner.usedElsewhere = { lang, word -> correctors.noteUsed(lang, word) }
        learner.givenBackElsewhere = correctors::giveBack
        // A word left before its dictionary is loaded waits for it (#1003).
        learner.language = { session.typedInLanguage ?: currentLangCode() }
        learner.loading = correctors::isLoading
        learner.languagesFrom = { c -> languages.firstOrNull { it.id == c.personal?.lang }?.let { wrongLetterLists.languages(it, languages, c, correctors::loaded) } }
        // A word the log hides as a part of an address, also where the session could not read the text before it (an editor that
        // gives no text): the learner's events about it, made when the field ends, are flagged too (#742).
        session.onCommitted = {
            unseen.finished(it.typed, it.committed)
            learner.onCommitted(if (it.address || !addressNow()) it else it.copy(address = true))
        }
        session.onTyped = unseen::typed
        session.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after, session.undoneInName, session.undonePieces) }
        session.onWordAdded = learner::wordAdded
        session.rejectedHere = learner::rejectedHere
        session.onTakenBack = learner::takenBack
        session.wasDictated = learner::wasDictated
        session.undoneWasDictated = learner::undoneWasDictated
        // Before the first dictionary loads, so it never offers one of them (#45).
        applyNeverSuggest()
        requestCorrector()
        suggestionWorker.execute {
            val groups = try {
                EmojiCatalog.load(this)
            } catch (e: java.io.IOException) {
                android.util.Log.w(TAG, "emoji list not loaded", e)
                emptyList()
            }
            // Set here, on the worker, so every emoji code search queued after this task sees it.
            searchCatalog = groups.flatMap { it.emoji }
            mainHandler.post { emojiGroups = groups; emojiPanel?.setGroups(groups) }
            // The change notes new in this build arrive now, before anything is tried (#223).
            ChangeLog.register(this)
        }
        // Copies that expired while the keyboard was not running; the file is read off the main thread.
        ClipStore.preload(this) { if (!destroyed) pruneClipStore() }
        getSharedPreferences(TypingPrefs.FILE, MODE_PRIVATE).apply {
            registerOnSharedPreferenceChangeListener(clipPrefsListener)
            registerOnSharedPreferenceChangeListener(dictionaryPrefsListener)
            registerOnSharedPreferenceChangeListener(incognitoPrefsListener)
        }
        getSharedPreferences(NeverSuggest.FILE, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(neverSuggestListener)
    }

    private var destroyed = false

    /**
     * The user's Never suggest words (#45) to the dictionaries, the learning and the debug log: none of
     * them is offered, put in, learned or written to a log from now on.
     */
    private fun applyNeverSuggest() {
        val words = NeverSuggest(this).blocked()
        correctors.block(words)
        DebugLog.hidden = words
    }

    /**
     * The Never suggest page or a restore (same process) changed the list: the keyboard follows at once,
     * also in a field that stays open, where the strip is worked out again so a word just blocked
     * does not stay on it.
     */
    private val neverSuggestListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (destroyed) return@OnSharedPreferenceChangeListener
        applyNeverSuggest()
        // Only for a field the keyboard is shown on: a connection alone may be left from a field gone.
        if ((windowShown || isInputViewShown) && currentInputConnection != null) showSuggestions(session.currentWord)
    }

    /**
     * The settings screen (same process) changed the history's on/off or keep time: expire by the new
     * time now and wake up for the next expiry, not the one planned under the old time.
     */
    private val clipPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            TypingPrefs.KEY_CLIPBOARD, TypingPrefs.KEY_CLIPBOARD_KEEP -> {
                pruneClipStore()
                if (clipOpen) refreshClipPanel()
            }
            TypingPrefs.KEY_CLIP_CHIP, TypingPrefs.KEY_CLIP_PASTES, TypingPrefs.KEY_CLIP_TIME -> {
                // Only settings, never the copy, its timing, its paste count or its visibility.
                DebugLog.event(
                    "clip_chip_settings", "enabled" to typingPrefs.clipChip,
                    "pasteLimit" to typingPrefs.clipPastes.name, "timeLimit" to typingPrefs.clipTime.name,
                )
            }
            else -> return@OnSharedPreferenceChangeListener
        }
        if (clipViewActive) refreshClipChip()
    }

    override fun onDestroy() {
        destroyed = true
        getSharedPreferences(TypingPrefs.FILE, MODE_PRIVATE).apply {
            unregisterOnSharedPreferenceChangeListener(clipPrefsListener)
            unregisterOnSharedPreferenceChangeListener(dictionaryPrefsListener)
            unregisterOnSharedPreferenceChangeListener(incognitoPrefsListener)
        }
        getSharedPreferences(NeverSuggest.FILE, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(neverSuggestListener)
        MainThreadWatch.update(false)
        watchClipboard(false)
        voiceIfUsed?.fieldGone()
        releaseLensSpeech()
        try {
            // The framework ends the open field here (#400): onFinishInputView and onFinishInput learn
            // from its last text and queue the saves, so the workers and panels must still be alive.
            super.onDestroy()
        } finally {
            // After the field ended: it may have posted some of these.
            mainHandler.removeCallbacks(snapshotRunnable)
            mainHandler.removeCallbacks(settleRunnable)
            mainHandler.removeCallbacks(clipExpiry)
            mainHandler.removeCallbacks(clipPanelExpiry)
            mainHandler.removeCallbacks(clipStoreExpiry)
            mainHandler.removeCallbacks(keysCheck)
            barNotices.destroy()
            // The field's last learning is in (super.onDestroy): saved now, on the personal data's thread.
            typingCounts.save()
            if (::correctors.isInitialized) correctors.saveNow()
            suggestionGeneration.incrementAndGet() // suggestions still on their way are not shown
            suggestionWorker.shutdownNow() // only suggestions and lists read ahead: nothing to keep
            correctors.shutdown() // the saves queued so far are still written
            OwnSpeechTry.onDestroy()
            OwnVoice.release()
            stylePanel?.destroy()
            quickFix?.destroy()
            textCheck?.destroy()
            translatePanel?.destroy()
            artPanel?.destroy()
        }
    }

    /**
     * Memory runs low: of the correctors kept for the other languages (#625, #976) the one used least goes
     * at RUNNING_LOW, all of them at RUNNING_CRITICAL (the keyboard is in use and the phone is short of memory)
     * and from BACKGROUND on (the keyboard's process went to the background). Not when the keyboard only
     * hides (UI_HIDDEN): they stay for the next field.
     */
    // RUNNING_LOW is marked deprecated in the SDK, yet Android 14 and later still send RUNNING_LOW and
    // RUNNING_CRITICAL; only RUNNING_MODERATE, MODERATE and COMPLETE stopped coming.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        OwnVoice.onTrimMemory(level)
        val low = level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        val critical = level != ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        if (low && ::correctors.isInitialized) correctors.memoryLow(critical)
        // The process may be killed next: what was learned is saved now (#736).
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && ::correctors.isInitialized) correctors.saveNow()
    }

    /** Whether the keyboard's window is shown: from onWindowShown until onWindowHidden. */
    private var windowShown = false

    override fun onWindowShown() {
        super.onWindowShown()
        // Android calls this on every show request, also while the keyboard is already shown: a tap in
        // the field, or an app asking for the keyboard again after its field restarted (#331).
        val opening = !windowShown
        windowShown = true
        barNotices.shown()
        dyn.resumeLights()
        // The keycaps snap on each time the keyboard opens (#49), never again while it stays shown: the
        // keys are drawn already, so the entrance would start whenever something else redrew them, or
        // never (#331). It must never hide a panel's views (#200).
        val shows = ensureKeysArea()
        if (opening && KeysArea.canPlayEntrance(shows)) dyn.playEntrance()
        // A while later the keys must be there to see (#286).
        mainHandler.removeCallbacks(keysCheck)
        mainHandler.postDelayed(keysCheck, KEYS_CHECK_MS)
        MainThreadWatch.update(DebugLog.enabled)
        deviceStateDue = true
        clipViewActive = true
        watchClipboard(true)
        openPictureIfWaiting(currentInputEditorInfo)
    }

    /**
     * Handles a key and, in debug mode, notes one that took long enough to hold up the next touch:
     * touches wait on the main thread while a key is handled (autocorrect, field edits). Debug mode
     * also times the key step by step ([KeyTiming]), so a slow key tells which step was slow, and the
     * first slow key of a field or a show tells the phone's state (#292).
     */
    private fun timedKey(ev: DynamicKeyboardView.KeyEvent) {
        // A key sent while another is handled is part of that one's time.
        if (keyTiming.active) return handleKeyEvent(ev)
        correctors.typed()
        val start = SystemClock.uptimeMillis()
        val timed = DebugLog.enabled && !DebugLog.paused
        // A key typed into the translate or style-search panel is no key event of the log: its text is not written (#662).
        val intoPanel = translateTyping || styleSearching
        if (timed) keyTiming.start()
        val outer = keyStartedAt
        if (outer < 0) keyStartedAt = start
        val editsBefore = editsSent
        try {
            handleKeyEvent(ev)
        } finally {
            keyTiming.stop()
            keyStartedAt = outer
        }
        val ms = SystemClock.uptimeMillis() - start
        // Only a key that edited the field: a Shift or ?123 between a tap and the next letter leaves the pause as it was.
        if (editsSent != editsBefore) lastKeyEndedAt = start + ms
        if (ms < SLOW_KEY_MS) return
        val device = if (timed && deviceStateDue) deviceState().also { deviceStateDue = false } else null
        val fields = slowKeyFields(ev, intoPanel, ms, ev.upAt?.let { start - it }, keyTiming.takeIf { timed }, device)
        DebugLog.event("slow_key", *fields.toTypedArray())
    }

    /** When the key being handled started ([timedKey], uptime); -1 outside a key. */
    private var keyStartedAt = -1L

    /** When the last key that edited the field ended ([timedKey], uptime); for [tapCouldHappen]. */
    private var lastKeyEndedAt = Long.MIN_VALUE / 2

    /** The edits sent so far ([beforeEdit]): [timedKey] tells by it a key that edited from one that did not. */
    private var editsSent = 0L

    /** The phone's state for a slow key (#292): throttled, battery saver, the keyboard in the background. */
    private fun deviceState(): SlowKeyReport.DeviceState {
        val power = getSystemService(PowerManager::class.java)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power?.currentThermalStatus?.let(ThermalPolicy::name) else null
        val process = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(process)
        return SlowKeyReport.DeviceState(thermal = thermal, powerSave = power?.isPowerSaveMode, importance = process.importance)
    }

    /**
     * Key events sent through the raw connection (cursor keys, Delete) are timed as edits too (#292),
     * and the text around the cursor is read again after them (#345). They go around [connection], so
     * the undo history (#367) is told here: the field changed, in a way known only for some keys.
     */
    override fun sendDownUpKeyEvents(keyEventCode: Int) {
        editedSinceReport = true
        pickedCursor = -1
        cursorWord = null
        keyEdited(rawDelete = keyEventCode == KeyEvent.KEYCODE_DEL)
        if (keyEventCode == KeyEvent.KEYCODE_DEL) checkBeforeDelete()
        keyEventSent(expected, keyEventCode)
        keyTiming.editorCall(read = false) { super.sendDownUpKeyEvents(keyEventCode) }
        cursorText.unknownEdit()
    }

    /**
     * Right before a Delete key event, from the keys or the editing panel (#381): the editor takes the
     * character before the cursor its own way, so what it took is credited to the keyboard (Undo puts
     * it back) only when the text before the cursor was just read and is what the keyboard knows there
     * ([ExpectedField.beforeDelete]). The app may have put its own text in meanwhile (its draft in place
     * of a sent message, the cursor where it was, with no report); then the field is read first, so the
     * Delete is checked against what the app put in. That read is shared with the key's own (#345).
     */
    private fun checkBeforeDelete() {
        if (!historyAllowed || applyingHistory || !expected.deleteNeedsCheck) return
        if (textBeforeHolds()) return
        takeFieldSnapshot()
        if (expected.deleteNeedsCheck) textBeforeHolds()
    }

    /** Reads the text before the cursor for [checkBeforeDelete]: whether it is what the keyboard knows there. */
    private fun textBeforeHolds(): Boolean {
        val before = connection?.getTextBeforeCursor(CursorText.BEFORE_WINDOW, 0) ?: return false
        return expected.beforeDelete(before, whole = before.length < CursorText.BEFORE_WINDOW)
    }

    override fun onWindowHidden() {
        voiceOutOfSight()
        barNotices.hidden()
        strip?.dismissList()
        toolbar?.dismissMenu()
        clipViewActive = false
        windowShown = false // the next show opens the keyboard again, with its entrance
        cursorWord = null
        session.reset() // the word being typed stays as typed and joins the journal
        takeFieldSnapshot()
        logFieldText("hidden")
        learner.finish(fieldText, stays = true)
        // What was learned is saved now, on the personal data's thread (#736): the app may be killed hidden.
        if (::correctors.isInitialized) correctors.saveNow()
        typingCounts.save()
        RelayLogs.onKeyboardHidden(this)
        // The dev self-update (#338) and the release updater (#335); nothing in the Play build (#180).
        Distribution.onKeyboardHidden(this)
        closeEmoji() // the keyboard comes back with its keys
        closeStyle() // and stops a running style
        stylePanel?.keyboardHidden() // a hot phone also unloads the model (#148)
        quickFix?.keyboardHidden() // a running fix stops too (#289)
        textCheck?.keyboardHidden() // and the text check with its chip (#126)
        closeTranslate()
        translatePanel?.keyboardHidden()
        closeTools()
        dyn.finishEntrance()
        closeClipboard()
        closeEdit()
        closeArt() // the picture is dropped
        artPanel?.keyboardHidden() // a hot phone also unloads the model (#148)
        toolbar?.collapse()
        dyn.pauseLights()
        releaseLensSpeech() // made again when the keyboard shows (#401)
        MainThreadWatch.update(false)
        watchClipboard(false)
        mainHandler.removeCallbacks(clipExpiry) // onStartInputView checks again when it comes back
        toolbar?.offerPictureCopy(null)
        pictureOfferAt = null
        mainHandler.removeCallbacks(keysCheck)
        super.onWindowHidden()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        toolbar?.offerPictureCopy(null)
        // Text from password fields never goes to the model, so the panel closes when the field becomes
        // a password too, even on a restart of the same field. Fields that ask for no learning keep the
        // tools (#303): they run on the phone, and nothing is learned or kept there.
        val noAi = info == null || !FieldPrivacy.of(info).aiTools
        aiAllowed = !noAi
        if (!restarting) { closeEmoji(); closeTools(); closeClipboard(); closeEdit(); closeArt(); toolbar?.collapse(); deviceStateDue = true }
        // Also after the view was built anew in the same field: a real change of field has ended the voice typing by now.
        if (!restarting && !voiceGoesOn) closeVoice()
        if (noAi) closeVoice()
        if (!restarting || noAi) { closeStyle(); closeTranslate(); quickFix?.fieldChanged() }
        // What the text check found was found in the field as it was (#126).
        textCheck?.fieldChanged()
        // Draw me reads the field and may ask the model: it closes too, and its request is cancelled.
        if (noAi && artTool == Tool.DRAW_ME) closeArt()
        // An art panel left open by a restart into a private field remembers nothing from now on.
        if (restarting && !rememberAllowed(info)) artPanel?.stopRemembering()
        toolbar?.setAiVisible(!noAi)
        dyn.onVoice = if (info != null && FieldPrivacy.of(info).voice) ::openVoice else null
        toolbar?.let(::offerBarMic)
        toolbar?.setGrouped(typingPrefs.groupTools)
        toolbar?.setSeparateRedo(typingPrefs.separateRedo)
        reloadPinnedTools()
        // The settings screen may have changed the look since the keys were built, and with the
        // System mode the phone's dark mode may have switched (#46).
        val saved = StylePrefs.loadShown(this)
        val action = info?.let { enterActionOf(it) } ?: EditorInfo.IME_ACTION_UNSPECIFIED
        // A new field (not a restart of the same one) opens in its own language (#147).
        // The languages themselves first: the settings may have turned one off or changed its layout (#476).
        val languagesChanged = reloadLanguages()
        val langChanged = (!restarting && info != null && applyStartLanguage(info)) || languagesChanged
        // A number, phone or date field opens with its digit pad; a text field leaves the pad.
        val pad = info?.let { PadKind.forInputType(it.inputType) }
        val newMode = when {
            restarting && pad == padKind -> mode
            pad != null -> Mode.PAD
            mode == Mode.PAD -> Mode.ALPHA
            else -> mode
        }
        // The settings screen may have changed the keyboard's mode too (read first: || stops early).
        val layoutModeChanged = layoutModes.reload()
        // And the Currency key (#41): a 123 page left open shows the sign it was built with until rebuilt.
        val currencyChanged = newMode == Mode.NUM && builtCurrencySign != currencySign()
        // The keyboard keeps the style as its keys are drawn (a New Year skin's own keys, #535): compared as such.
        if (!saved.drawnAs(dyn.style) || action != dyn.enterAction || langChanged || newMode != mode || pad != padKind || layoutModeChanged ||
            currencyChanged
        ) {
            applyStyle(saved)
            dyn.enterAction = action
            padKind = pad
            mode = newMode
            rerender()
        }
        // After the style: lens mode (#401) and its speech as stored, and the Lens tool showing it.
        applyLensMode()
        toolbar?.setSwitchedOn(switchedOnTools())
        if (toolsOpen) refreshToolsPanel()
        // The pressed-key color may follow the app being typed in (#48); its icon is read only then.
        dyn.appColor = if (saved.lighting.usesAppColor) appIconColors.of(info?.packageName) else null
        // Holding Space and sliding up or down moves between lines only where there are lines (#402).
        dyn.cursorLines = hasLines(info)
        lastSpaceAt = 0L
        ensureKeysArea()
        updateAutoCaps()
        clipViewActive = true
        refreshClipChip()
        // Back from the photo picker (#217): the picture picked for this app opens as art.
        openPictureIfWaiting(info)
    }

    private val appIconColors by lazy { AppIconColors(this) }

    /**
     * Makes sure the area under the toolbar shows the keys, or the panel that is open (#200). Anything
     * else (nothing, or a panel left behind) gets the keys back, and debug mode notes it. Returns what
     * the area shows now.
     */
    private fun ensureKeysArea(): KeysArea.Shows {
        val container = inputRoot?.findViewById<LinearLayout>(R.id.keyboard_container) ?: return KeysArea.Shows.KEYS
        val open = openPanelView()
        val panelOpen = emojiOpen || styleOpen || translateOpen || toolsOpen || clipOpen || editOpen || artOpen || voiceOpen
        val panels = listOfNotNull(emojiPanel, stylePanel?.view, translatePanel?.view, toolsPanel, clipPanel, editPanel, artPanel?.view, voicePanel)
        val children = (0 until container.childCount).map { container.getChildAt(it) }
        val shows = KeysArea.shows(
            children.size,
            openPanelShown = open != null && open in children,
            panelShown = children.any { it in panels },
        )
        if (!KeysArea.needsKeys(panelOpen, shows)) return shows
        DebugLog.event("keys_back", "shown" to shows.name, "panelOpen" to panelOpen, "typing" to translateTyping)
        rerender()
        showSuggestions(session.currentWord)
        return KeysArea.Shows.KEYS
    }

    /** The view of the panel shown in place of the keys, or null while the keys are shown (also for Type). */
    private fun openPanelView(): View? = when {
        emojiOpen -> emojiPanel
        styleOpen -> stylePanel?.view
        translateOpen -> translatePanel?.view
        toolsOpen -> toolsPanel
        clipOpen -> clipPanel
        editOpen -> editPanel
        voiceOpen -> voicePanel
        artOpen -> artPanel?.view
        else -> null
    }

    private val keysCheck = Runnable { checkKeysSeen() }

    /**
     * A while after each show (#286): the keys the area shows must be there to see. An area with no rows,
     * no height or keys left transparent gets its keys built again, and debug mode logs keys_empty with
     * what the area had. A panel shown in place of the keys is not checked; a running entrance is waited for.
     */
    private fun checkKeysSeen() {
        val root = inputRoot ?: return
        if (destroyed || !root.isShown || openPanelView() != null) return
        if (dyn.entrancePlaying) { mainHandler.postDelayed(keysCheck, KEYS_CHECK_MS); return }
        val container = root.findViewById<LinearLayout>(R.id.keyboard_container) ?: return
        val keys = dyn.keyViewsIn(container)
        val hidden = keys.count { it.alpha < 1f || it.visibility != View.VISIBLE }
        val why = KeysArea.emptyReason(container.childCount, container.height, keys.size, hidden) ?: return
        DebugLog.event(
            "keys_empty", "why" to why, "rows" to container.childCount, "height" to container.height,
            "keys" to keys.size, "hidden" to hidden,
        )
        rerender()
        showSuggestions(session.currentWord)
    }

    // ------------------------------------------------------------------ clipboard chip

    private val clipboard: ClipboardManager? by lazy { getSystemService(ClipboardManager::class.java) }
    /** The text the clipboard chip pastes; null when the chip is hidden. */
    private var clipText: CharSequence? = null
    private var clipPicture: ClipImage? = null
    private var pictureOfferAt: Long? = null
    private var clipViewActive = false
    private var clipProgress: ClipChip.Progress? = null
    private var clipCopiedAt = 0L
    /** Only the Android 8+ event key can be persisted. */
    private var clipEventKey: String? = null
    private var clipDismissedKey: String? = null
    /**
     * When a copy was first seen and a short key for it, for phones whose clips carry no time
     * (before Android 8). The key is the length and the first characters, never the whole text.
     */
    private var clipSeenAt = 0L
    private var clipSeenKey: String? = null
    private var clipWatched = false
    /** The last look at the clipboard, drawn again at once while a new one is on its way. */
    private var clipLook: ClipLook? = null
    private val clipReads by lazy {
        ClipReads({ mainHandler.post(it) }, ::inPrivateField, { ClipFound.of(primaryClip()) }) { look ->
            clipLook = look
            val start = SystemClock.uptimeMillis()
            showClip(look, fresh = true)
            if (look.copied) DebugLog.event("clip_times", "read" to look.readMs, "show" to SystemClock.uptimeMillis() - start)
        }
    }
    private fun inPrivateField() = currentInputEditorInfo?.let { !FieldPrivacy.of(it).remembers } == true
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { refreshClipChip(copied = true) }
    /** Hides the chip when its copy grows too old while the keyboard stays open. */
    private val clipExpiry = Runnable {
        hideClipChip()
        showSuggestions(session.currentWord)
    }

    /** Listens for new copies only while the keyboard is on screen, so nothing is read while it is hidden. */
    private fun watchClipboard(on: Boolean) {
        if (on == clipWatched) return
        clipWatched = on
        if (on) {
            clipboard?.addPrimaryClipChangedListener(clipListener)
            refreshClipChip() // catches a copy made between onStartInputView and now
        } else {
            clipboard?.removePrimaryClipChangedListener(clipListener)
        }
    }

    /**
     * Looks at the clipboard again, off the main thread (#1079); [showClip] takes the result. [copied] is
     * true when the clipboard just reported a new copy, even of the same text as before. Until then the
     * last look is drawn by the field and the time of now: masked in a private field, gone when expired.
     */
    private fun refreshClipChip(copied: Boolean = false) {
        if (!copied) clipLook?.let { showClip(it, fresh = false) }
        clipReads.ask(copied, ClipStore.readAhead(this))
    }

    /** As [refreshClipChip], but waits: a tap pastes what is on the clipboard now, before the next key. */
    private fun refreshClipNow() {
        clipReads.ask(copied = false, ClipStore.readAhead(this))
        clipReads.settle()
    }

    /**
     * Updates history independently of whether the toolbar offers the copy. Only a [fresh] look saves
     * anything. After the keyboard is destroyed its copy is still saved, and nothing is shown.
     */
    private fun showClip(look: ClipLook, fresh: Boolean) {
        mainHandler.removeCallbacks(clipExpiry)
        val copied = fresh && look.copied
        val primary = look.found.primary
        val text = primary.text
        val picture = primary.picture?.takeUnless { it.authority == ClipPictures.authority(this) }
        pruneClipStore() // also when the clipboard is empty
        val now = System.currentTimeMillis()
        // Android 8 and later: the clip carries the time it was made.
        val clipTime = look.found.time
        // Before Android 8 the chip times a copy from when the keyboard first saw it (now, for a copy
        // just reported), told apart in memory only by its length and first characters; never saved.
        val seenKey = if (clipTime == null) {
            text?.let { "${it.length}:${it.subSequence(0, minOf(it.length, ClipChip.SCAN_CHARS))}" }
                ?: picture?.let { "picture:${it.hashCode()}" }
        } else null
        if (seenKey != null && (copied || seenKey != clipSeenKey)) { clipSeenKey = seenKey; clipSeenAt = look.askedAt }
        val copiedAt = clipTime ?: clipSeenAt
        // EXTRA_IS_SENSITIVE (Android 13): set by password managers and code generators. In password
        // and private fields the chip is masked too, since copies from older apps carry no such mark.
        val sensitive = primary.sensitive || look.private
        val cleared = fresh && look.cleared // a copy made since has its own look
        val masked = sensitive || inPrivateField()
        // The history (#22) keeps every copy it sees, fresh or not, but never a sensitive one; see
        // ClipHistory.action for phones without clip times.
        val eventKey = if (clipTime != null && (text != null || picture != null)) {
            ClipHistory.eventKey(clipTime, text?.length ?: -1)
        } else null
        if (fresh && text != null) recordClip(text, copiedAt, eventKey, copied, sensitive || cleared)
        val key = eventKey ?: seenKey?.let { ClipHistory.eventKey(copiedAt, text?.length ?: -1) }
        val historyOn = typingPrefs.clipboardHistory
        clipCopiedAt = copiedAt
        clipEventKey = eventKey
        clipProgress = progressFor(key, copied)
        val offered = typingPrefs.clipChip && clipProgress != null
        val label = if (offered && ClipChip.fits(historyOn, text?.length ?: 0)) ClipChip.label(text, masked) else null
        val allowed = historyOn && !sensitive && !cleared &&
            Incognito.keepCopy(copiedAt, typingPrefs.incognito, typingPrefs.incognitoEndedAt)
        pictureOfferAt = copiedAt.takeIf { picture != null && allowed && !masked && offered && clipViewActive }
        if (fresh && picture != null && historyOn && (clipTime != null || copied)) {
            val keep = allowed && ClipChip.isFresh(copiedAt, now, typingPrefs.clipboardKeep.ms)
            ClipStore.capture(this, picture, copiedAt, keep) { image ->
                if (destroyed) return@capture
                DebugLog.event("image_clip", "width" to image.width, "height" to image.height, "bytes" to image.bytes)
                pruneClipStore()
                if (clipOpen) refreshClipPanel()
                // The clipboard may have changed, the chip dismissed or the keyboard closed mid-read.
                if (pictureOfferAt == image.copiedAt) refreshClipChip()
            }
        }
        if (destroyed) return
        if (cleared && historyOn) return hideClipChip()
        clipPicture = pictureOfferAt?.let { at -> ClipStore.items(this).firstOrNull { it.image?.copiedAt == at }?.image }
        clipText = text.takeIf { label != null }
        toolbar?.showClip(label, if (label != null && text != null) ClipChip.describe(text, masked, resources) else null, clipPicture)
        scheduleClipExpiry()
    }

    private fun progressFor(key: String?, copied: Boolean): ClipChip.Progress? {
        if (key == null) return null
        if (copied) {
            clipDismissedKey = null
            if (clipEventKey != null) {
                ClipStore.dismiss(this, null)
                ClipStore.saveChip(this, null)
            }
        }
        val dismissed = if (clipEventKey != null) ClipStore.dismissed(this) else clipDismissedKey
        if (!ClipChip.offered(key, dismissed, copied)) return null
        val saved = if (clipEventKey != null) ClipStore.chip(this) else clipProgress
        val progress = saved?.takeIf { !copied && it.key == key } ?: ClipChip.Progress(key)
        if (remaining(progress, System.currentTimeMillis()) > 0) return progress
        dismissCopy(key)
        return null
    }

    private fun remaining(progress: ClipChip.Progress, now: Long) = progress.remaining(
        now, clipCopiedAt, typingPrefs.clipboardKeep.ms.takeIf { typingPrefs.clipboardHistory },
        typingPrefs.clipTime, typingPrefs.clipPastes,
    )

    private fun rememberChip(progress: ClipChip.Progress) {
        if (progress == clipProgress) return
        clipProgress = progress
        if (clipEventKey != null) ClipStore.saveChip(this, progress)
    }

    /** A notice, suggestions or tools can cover the copy. Only its first appearance starts the clock. */
    private fun scheduleClipExpiry() {
        mainHandler.removeCallbacks(clipExpiry)
        val progress = clipProgress ?: return
        if (destroyed || !clipViewActive || toolbar?.clipSlotVisible != true) return
        if (clipText == null && clipPicture == null) return
        val now = System.currentTimeMillis()
        val left = remaining(progress, now)
        if (left == 0L) return hideClipChip()
        rememberChip(progress.shown(now))
        mainHandler.postDelayed(clipExpiry, left)
    }

    private fun countClipPaste() {
        val progress = clipProgress?.pasted() ?: return
        rememberChip(progress)
        if (remaining(progress, System.currentTimeMillis()) == 0L) hideClipChip()
    }

    private fun dismissCopy(key: String) {
        clipDismissedKey = key
        if (clipEventKey != null) ClipStore.dismiss(this, key)
    }

    private fun hideClipChip() {
        clipProgress?.let { dismissCopy(it.key) }
        clipProgress = null
        clipText = null
        clipPicture = null
        pictureOfferAt = null
        mainHandler.removeCallbacks(clipExpiry)
        toolbar?.showClip(null, null)
    }

    /** Check again before committing: the copy may have changed or expired since drawing. */
    private fun pasteClip() {
        refreshClipNow() // the copy may have changed or expired since the chip was drawn
        val text = clipText ?: return
        pasteToolbarText(text, fromChip = true)
        DebugLog.event("clip_paste", "chars" to text.length)
    }

    private fun pasteToolbarText(text: CharSequence, fromChip: Boolean = false) {
        val ic = connection ?: return
        endWordBeforePaste(ic, text)
        noteAddressText(text)
        if (ic.commitText(text, 1) && fromChip) countClipPaste()
        lastSpaceAt = 0L
        afterPaste(text)
    }

    /**
     * What follows a paste of [text]: Shift, and the strip (a pasted emoji offers its text form, #288).
     * A long one keeps the app busy putting it in, and a read now, however short, waits until it has
     * (#1130). So nothing is read: Shift comes from the pasted text itself, the strip is emptied, and
     * the reads wait for the app's report ([pasteAnswered]), or [LONG_PASTE_WAIT_MS] where none comes.
     */
    private fun afterPaste(text: CharSequence) {
        if (text.length < LONG_PASTE_CHARS) {
            updateAutoCaps()
            emojiInserted()
            return
        }
        autoCapsFrom(text)
        markEmojiInserted()
        clearStrip()
        // The read of the field for Undo, due right after an edit, waits too; a key or an Undo before it
        // reads the field itself, as it does for any read still owed.
        if (snapshotPending) {
            mainHandler.removeCallbacks(snapshotRunnable)
            snapshotPending = false
            scheduleSnapshot(LONG_PASTE_WAIT_MS)
        }
        pasteUnanswered = true
        // Undo is offered at once, as after any paste, though the field with it is not read yet: the tap
        // reads it. Not where the field would be too long for the history.
        val before = history.present?.text
        pasteUndoable = before != null && before.length + text.length < EditHistory.MAX_CHARS
        updateUndoButtons()
        mainHandler.removeCallbacks(pasteWait)
        mainHandler.postDelayed(pasteWait, LONG_PASTE_WAIT_MS)
    }

    /** A long paste the app has not reported yet ([afterPaste]). */
    private var pasteUnanswered = false
    /** Undo can take that paste back once the field is read ([updateUndoButtons]). */
    private var pasteUndoable = false
    private val pasteWait = Runnable { readLimit.during(REPORT_KIND) { updateAutoCaps(); pasteAnswered() } }

    /** The app is done with a long paste: the strip is worked out from the text as it now is. */
    private fun pasteAnswered() {
        if (!pasteUnanswered) return
        forgetPaste()
        showSuggestions(session.currentWord)
    }

    private fun forgetPaste() {
        pasteUnanswered = false
        pasteUndoable = false
        mainHandler.removeCallbacks(pasteWait)
    }

    /** Empties the strip and the toolbar's offers without reading the field. */
    private fun clearStrip() {
        suggestionGeneration.incrementAndGet()
        suggestionsWord = null
        swapOffer = null
        cursorWordShown = false
        recheckShown = false
        loggedStrip = null
        toolbar?.setTyping(false)
        toolbar?.showEmoji(null)
        strip?.showEmoji(null)
        strip?.show(emptyList())
    }

    /**
     * [text] is about to be pasted after the word being typed. Text that ends the word ([PasteAfterWord]) puts
     * its fix in first, as that space or mark typed would (#964); text that goes on with it leaves it as typed.
     */
    private fun endWordBeforePaste(ic: InputConnection, text: CharSequence) {
        val mark = PasteAfterWord.endingMark(text)
        if (mark != null && session.correctionEnabled && !readLimit.plain && session.currentWord.isNotEmpty()) {
            sessionEdit(ic) { dropLostWord(ic); session.endedByPaste(mark) }
        }
        ic.finishComposingText()
        session.reset()
        session.forgetLeftWord()
    }

    /** The action the Enter key performs in this editor, or IME_ACTION_NONE for a plain new line. */
    private fun enterActionOf(info: EditorInfo): Int {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EditorInfo.IME_ACTION_NONE
        return info.imeOptions and EditorInfo.IME_MASK_ACTION
    }

    /** Turns Shift on at the start of a sentence (see [KeyboardStyle.autoCaps]). */
    private fun updateAutoCaps() = autoCapsFrom(null)

    /** [updateAutoCaps], with the text before the cursor known to be the end of [pasted] (#1130): nothing is read. */
    private fun autoCapsFrom(pasted: CharSequence?) {
        val info = currentInputEditorInfo
        val ic = connection
        if (translateTyping) {
            // Typing for Translate: Shift follows the panel's own text, not the field's.
            dyn.setAutoShift(dyn.style.autoCaps && mode == Mode.ALPHA && translatePanel?.startsSentence(::lowerAfterShortForm) == true)
            return
        }
        if (styleSearching) {
            // The style panel's language search: no capitals; its own instruction (#328) starts with one.
            dyn.setAutoShift(dyn.style.autoCaps && mode == Mode.ALPHA && stylePanel?.startsSentence() == true)
            return
        }
        if (info == null || ic == null || !dyn.style.autoCaps || mode != Mode.ALPHA) { dyn.setAutoShift(false); return }
        var modes = info.inputType and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        // Plain text fields that ask for nothing still start sentences with a capital, as on paper.
        if (modes == 0 && allowsCorrection(info)) modes = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        if (modes == 0) { dyn.setAutoShift(false); return }
        if (pasted != null) {
            val tail = pasted.takeLast(CursorText.BEFORE_WINDOW).toString()
            val told = capsModeBefore(tail, whole = false, reqModes = modes, lowerAfterShortForm = ::lowerAfterShortForm)
            if (told != null) dyn.setAutoShift(told != 0)
            return
        }
        val caps = if (session.spaceDueAfterPeriod) capsAfterDueSpace(ic, modes) else ic.getCursorCapsMode(modes)
        // The editor did not answer in time (#782): its 0 says nothing, so Shift stays as it is.
        if (readLimit.refusing) return
        // Two quick spaces ended the sentence by the user's own gesture, after a short form too ("5 тыс. ", #801).
        val ended = doubleSpaceEnded && modes and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0 &&
            ic.getTextBeforeCursor(2, 0)?.toString() == periodAndSpace()
        dyn.setAutoShift(caps != 0 || ended)
    }

    /** The last key was two quick spaces made into a period and a space ([doubleSpacePeriod]); the next key clears it. */
    private var doubleSpaceEnded = false

    /**
     * The caps mode with the space a period still waits for counted as typed (#40, see
     * AutocorrectSession.spaceDueAfterPeriod): the letter that brings it starts a new sentence. When the
     * text cannot tell (none read, or the window read ends in what may be an abbreviation), the editor's
     * own caps mode decides, as with no space due.
     */
    private fun capsAfterDueSpace(ic: InputConnection, modes: Int): Int {
        val before = ic.getTextBeforeCursor(CursorText.BEFORE_WINDOW, 0) ?: return ic.getCursorCapsMode(modes)
        return capsModeBefore("$before ", whole = before.length < CursorText.BEFORE_WINDOW, reqModes = modes, lowerAfterShortForm = ::lowerAfterShortForm)
            ?: ic.getCursorCapsMode(modes)
    }

    /** When the last plain space was typed, for the double-space period. */
    private var lastSpaceAt = 0L

    /** What two quick spaces become: the full stop of the language ("۔" in Urdu, #1291) and a space. */
    private fun periodAndSpace(): String = (ScriptMarks.of(currentLangCode())?.period?.label ?: ".") + " "

    /** Two quick spaces after a word or number: replace the first with a period. */
    private fun doubleSpacePeriod(ic: InputConnection): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val quick = now - lastSpaceAt < DOUBLE_SPACE_MS
        lastSpaceAt = now
        // Passwords, e-mail addresses and URLs keep exactly what was typed (see allowsCorrection).
        if (!quick || !dyn.style.doubleSpacePeriod || !session.correctionEnabled) return false
        val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: return false
        if (before.length < 2 || before[1] != ' ' || !(before[0].isLetterOrDigit() || ArabicLetters.isVowelMark(before[0]))) return false
        lastSpaceAt = 0L
        session.reset()
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        ic.commitText(periodAndSpace(), 1)
        ic.endBatchEdit()
        doubleSpaceEnded = true
        return true
    }

    /** The field has lines for Up and Down to move between (#402). */
    private fun hasLines(info: EditorInfo?): Boolean =
        info != null && RewriteEdit.isMultiLine(info.inputType, isFullscreenMode)

    /** Moves one character or line, keeping the word as typed. Arrow keys don't edit the undo history. */
    private fun moveCursor(ic: InputConnection, keyCode: Int) {
        // A single-line editor can send focus to another field on Up/Down. Leave its word alone too.
        val vertical = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
        if (vertical && !hasLines(currentInputEditorInfo)) return
        ic.finishComposingText()
        session.reset()
        selectionFresh = false // the key events go around [connection]
        sendDownUpKeyEvents(keyCode)
    }

    /**
     * Deletes the word, or with [sentence] the sentence, before the cursor and the spaces after it:
     * one step of a held Delete that sped up (#407). A sentence reads more text before the cursor.
     */
    private fun deleteUnitBefore(ic: InputConnection, sentence: Boolean) {
        knowFieldFirst()
        ic.finishComposingText()
        session.reset()
        val limit = if (sentence) SLIDE_LOOKBACK else WORD_LOOKBACK + CLUSTER_PAD
        val before = ic.getTextBeforeCursor(limit, 0)?.toString().orEmpty()
        val found = if (sentence) TextUnits.sentenceBack(before) else wordDeleteLength(before)
        val count = TextUnits.safeBack(before, found, whole = before.length < limit)
        if (count > 0) ic.deleteSurroundingText(count, 0)
    }

    /**
     * Shift + a held Delete that sped up (#407): the word, or with [sentence] the sentence, after the
     * cursor, with the spaces before it. A selection is deleted as Delete deletes it.
     */
    private fun deleteUnitForward(ic: InputConnection, sentence: Boolean) {
        val limit = if (sentence) SLIDE_LOOKBACK else WORD_LOOKBACK + CLUSTER_PAD
        if (selectedForward(ic, limit)) return deleteBack(ic, selected = true)
        knowFieldFirst()
        ic.finishComposingText()
        session.reset()
        val after = ic.getTextAfterCursor(limit, 0)?.toString().orEmpty()
        val found = if (sentence) TextUnits.sentenceForward(after) else TextUnits.wordForward(after)
        val count = TextUnits.safeForward(after, found, whole = after.length < limit)
        if (count > 0) ic.deleteSurroundingText(0, count)
    }

    /**
     * Before a word or sentence step of Delete (#406, #407): the letters a hold deleted before it went
     * as Delete key events, which leave the field not known to the keyboard ([expected]) until it is
     * read. It is read now, once where a hold moves on from letters or a slide starts (the steps after
     * it are edits the keyboard knows), so the step joins the history instead of starting it afresh
     * ([keyEdited]), and one Undo gives back the whole press. Letter repeats read nothing more; a field
     * the history cannot read whole is not read again.
     */
    private fun knowFieldFirst() {
        if (historyAllowed && !applyingHistory && expected.state == null && history.present != null) takeFieldSnapshot()
    }

    /**
     * Backspace: the letter before the cursor, the selection, or a step back in the word being typed. The
     * word must still be before the cursor, as for a letter ([dropLostWord]): a selection whose report is
     * still on its way is deleted, not the word's last letter (#821).
     *
     * With no word open, text selected right after a word's letters is deleted, not the last of them
     * (#837). Whether text is selected is known without a read: from [selected], the caller's own check,
     * or the last report; else from the field as the keyboard's own edits since leave it ([expected]): an
     * edit that kept the selection (a panel opened, Copy, the app ending the composing text) brings no
     * report, and a held Delete's steps, which go out before their reports come, leave none. Only once a
     * word was lost is the editor asked, as the cursor may be anywhere then.
     */
    private fun deleteBack(ic: InputConnection, selected: Boolean? = null) = sessionEdit(ic) {
        val lost = dropLostWord(ic)
        val selection = selected ?: when {
            lost -> null
            selectionFresh -> selStart != selEnd
            else -> expected.state?.let { it.selStart != it.selEnd } == true
        }
        session.onBackspace(selection) { selectionFresh = false; sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
    }

    /**
     * Shift + Delete (#38): deletes the character after the cursor, a whole emoji or accented letter
     * at once. The word being typed is finished first, so its composing region stays intact; a
     * selection is deleted as Delete deletes it.
     */
    private fun deleteForward(ic: InputConnection) {
        if (selectedForward(ic, CHAR_LOOKAHEAD)) return deleteBack(ic, selected = true)
        ic.finishComposingText()
        session.reset()
        val after = ic.getTextAfterCursor(CHAR_LOOKAHEAD, 0)?.toString().orEmpty()
        val count = forwardDeleteLength(after)
        if (count > 0) ic.deleteSurroundingText(0, count)
    }

    /**
     * Whether text is selected, for Shift + Delete, which then deletes the selection. The editor says, in
     * the read of up to [after] characters after the cursor the key makes anyway (#838): a selection whose
     * report is still on its way counts, with no read added. Where the editor gives no such read (before
     * Android 12), the last report says while no edit was sent since, else the editor is asked.
     *
     * A fresh report that shows text selected where that read shows none (#843): the editor is asked once
     * more, for the selected text, a read under the key's limit as the others. An editor whose first answer
     * is wrong (an old copy, a selection always at 0) still has the selection, and it is deleted; a tap
     * that dropped the selection, its report still on its way, leaves none, and the text after the
     * cursor goes.
     */
    private fun selectedForward(ic: InputConnection, after: Int): Boolean {
        val now = (ic as? EditTrackingConnection)?.selectionNow(after)
        if (selectionFresh && selStart != selEnd) return now != false || !ic.getSelectedText(0).isNullOrEmpty()
        return now ?: if (selectionFresh) false else !ic.getSelectedText(0).isNullOrEmpty()
    }

    /**
     * Where a slide from Delete started (#38, #406): the cursor and the text before it. Set while the
     * slide shows words or sentences selected; null when no slide is on or the cursor position is not known.
     */
    private var slideStart: SlideStart? = null

    /** [whole]: [before] reaches back to the field's start, so its first character is not cut in two. */
    private class SlideStart(val cursor: Int, val before: String, val whole: Boolean) {
        /** How many characters [count] words, or with [sentences] sentences, before [cursor] take. */
        fun length(count: Int, sentences: Boolean): Int = TextUnits.safeBack(
            before,
            if (sentences) TextUnits.sentencesBack(before, count) else wordsDeleteLength(before, count),
            whole,
        )
    }

    /**
     * Shows the [count] words, or with [sentences] the sentences, before the cursor selected while
     * Delete is slid left or up; 0 puts the cursor back. Shows nothing when the cursor position is not
     * known for sure, or text is selected.
     */
    private fun selectSlid(ic: InputConnection, count: Int, sentences: Boolean) {
        if (count == 0 && slideStart == null) return
        val slide = slideStart ?: startSlide(ic) ?: return
        ic.setSelection(slide.cursor - slide.length(count, sentences), slide.cursor)
        if (count == 0) slideStart = null
    }

    /**
     * Finishes the word being typed and notes where the cursor is, for [selectSlid].
     *
     * The report of a tap may still be on its way (#792). While reports of the keyboard's own edits are due, or
     * the last one was late, the selection is read first. With every report in, the text before the cursor,
     * which the slide reads anyway, tells: only where it is not the text before the cursor last reported
     * ([slideFits]) is the selection read, so the usual slide reads nothing more.
     */
    private fun startSlide(ic: InputConnection): SlideStart? {
        // Read before any edit: an edit makes the reported position stale.
        if (!selectionFresh && (selectionUnsure || expected.openStates > 0) && !readSelection(ic)) return null
        if (!selectionFresh || selStart != selEnd || selStart < 0) return null
        val word = session.currentWord
        knowFieldFirst()
        val before = ic.getTextBeforeCursor(SLIDE_LOOKBACK, 0)?.toString() ?: return null
        // Not where the last report has the cursor, or text was selected whose report is late (#821).
        if (!slideFits(before, word, selStart) && (!readSelection(ic) || selStart != selEnd)) return null
        val cursor = selStart
        if (before.length > cursor) return null
        ic.finishComposingText()
        // The user moved the cursor away from the word: it is left as it is and teaches nothing (#763).
        session.reset(dropped = !before.endsWith(word))
        return SlideStart(cursor, before, whole = before.length < SLIDE_LOOKBACK || before.length == cursor).also { slideStart = it }
    }

    /** The selection read from the editor now, whatever was reported; false when it does not say. */
    private fun readSelection(ic: InputConnection): Boolean {
        selectionUnsure = true
        return knowSelection(ic)
    }

    /**
     * Whether [before], the text just read before the cursor, with [word] being typed, can be the text before
     * [cursor], the last one reported. Short of what was asked for, it reaches the field's start, so its length
     * is the cursor. In a longer text it is held against the field as the keyboard knows it; where that is not
     * known, only the time since the last key tells whether a tap can have come ([tapCouldHappen]).
     */
    private fun slideFits(before: String, word: String, cursor: Int): Boolean {
        if (!before.endsWith(word)) return false
        if (before.length < SLIDE_LOOKBACK) return before.length == cursor
        val known = expected.state ?: return !tapCouldHappen()
        return known.selEnd == cursor && known.text.regionMatches(cursor - before.length, before, 0, before.length)
    }

    /**
     * Deletes [count] words, or with [sentences] sentences, before the cursor: the ones a slide from
     * Delete shows selected, or, with no slide shown, one at a time (a held Delete, #407).
     */
    private fun deleteSlid(ic: InputConnection, count: Int, sentences: Boolean) {
        val slide = slideStart
        slideStart = null
        if (slide == null) {
            repeat(count) { deleteUnitBefore(ic, sentences) }
            return
        }
        val length = slide.length(count, sentences)
        ic.beginBatchEdit()
        try {
            ic.setSelection(slide.cursor, slide.cursor)
            if (length > 0) ic.deleteSurroundingText(length, 0)
        } finally {
            ic.endBatchEdit()
        }
    }

    /** Colors the frame around the keys and the suggestion strip; the keys pick it up on the next render. */
    private fun applyStyle(style: KeyboardStyle) {
        dyn.style = style
        inputRoot?.setBackgroundColor(style.theme.deck)
        strip?.applyTheme(
            style.theme, style.deck?.stripFrame, style.longPressMs,
            textScale = style.legendPct / 100f * KeyboardSize.legendScale(style),
            size = style.suggestionSize,
        )
        // The bar's row grows with its words (#27).
        inputRoot?.findViewById<View>(R.id.suggestion_strip)?.let { row ->
            val height = KeyboardSize.toolbarRowPx(style, resources.displayMetrics.density)
            if (row.layoutParams.height != height) row.layoutParams = row.layoutParams.apply { this.height = height }
        }
        toolbar?.applyTheme(style.theme, style.longPressMs, style.legendPct / 100f * KeyboardSize.legendScale(style))
        emojiPanel?.applyTheme(style.theme, style)
        stylePanel?.applyTheme(style.theme, style)
        translatePanel?.applyTheme(style.theme, style)
        toolsPanel?.applyTheme(style.theme, style)
        layoutModes.applyTheme(style.theme)
        clipPanel?.applyTheme(style.theme, style)
        editPanel?.applyTheme(style.theme, style)
        voicePanel?.applyTheme(style.theme, style)
        artPanel?.applyTheme(style.theme, style)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        cancelLens()
        // Another field: the microphone goes off (#947). The same one restarted (some apps do that after every text) goes on.
        val sameField = restarting && FieldKey.of(attribute).let { it != null && it == fieldKey }
        cursorText.fieldStarted()
        if (!sameField || attribute?.imeOptions != voiceOptions || voiceTextChanged()) voiceFieldGone()
        voiceOptions = attribute?.imeOptions
        // Another field: a pause after a slow editor (#782) does not carry over; the same field restarted keeps it.
        if (!restarting) readLimit.fieldStarted()
        emojiJustInserted = false
        justSwapped = false
        cursorWord = null
        editedSinceReport = false
        pickedCursor = -1
        val typing = session.currentWord
        if (restarting) session.restarted() else session.reset()
        startLearnerField(attribute, restarting, typing)
        lateCheckDue = false // the words it was for belong to the field before
        slideStart = null
        languageNoted = false
        selStart = attribute?.initialSelStart ?: -1
        selEnd = attribute?.initialSelEnd ?: -1
        selectionFresh = selStart >= 0
        selectionUnsure = false
        session.correctionEnabled = attribute != null && allowsCorrection(attribute)
        applyTypingPrefs()
        if (!restarting) {
            fieldHadIncognito = false
            fieldDictated = false
        }
        applyLearning(attribute)
        if (sameField) voicePrivacyChanged() // the app may have made it a private one (#947)
        startHistory(attribute, restarting)
        DebugLog.event(
            "field", "app" to attribute?.packageName, "inputType" to attribute?.inputType,
            "imeOptions" to attribute?.imeOptions, "restarting" to restarting,
        )
    }

    /**
     * The learner's view of the field as [info]'s starts (#427). An app that empties its field after
     * Send often restarts the same field's input; the field is then already empty, and the text last
     * read there is the message that was sent, so it is kept: the read due right after the start
     * ([startHistory]) finds the field empty, logs that text as sent and learns from it, once
     * ([takeFieldSnapshot]). Any other field starts with no text: a new one ([onFinishInput] finished
     * the last), or a restart that is another field ([FieldKey]); for that one, what the last field
     * journaled is final as last read there, as when a field closes, and corrections rejected there
     * may be made again (#410). Runs before [applyLearning], which drops the text where learning is off.
     */
    private fun startLearnerField(info: EditorInfo?, restarting: Boolean, typing: String) {
        val key = FieldKey.of(info)
        val sameField = restarting && key != null && key == fieldKey
        fieldKey = key
        session.fieldOf(info?.packageName)
        if (sameField) return unseen.goesOn(typing) { wordsAround() }
        DebugLog.fieldStarted() // an address half typed in the last field does not go on here; a restart of the same field keeps it (#662)
        learner.finish(fieldText)
        learner.newField()
        session.fieldStarted()
        fieldWindow = null
        unseen.fieldStarted(voicePrefs.hasDictated) { maxOf(info?.initialSelStart ?: 0, info?.initialSelEnd ?: 0) > 0 || wordsAround() != "" }
    }

    /** What the debug log may tell of this field's words. */
    private val unseen = UnseenText()

    private fun wordsAround(): String? = readLimit.duringTap(VOICE_KIND) { voiceSpot() }?.words

    /**
     * What this field may learn and keep: never in password and private fields, nor anywhere while
     * incognito is on (#36). Runs for each field, and again when incognito is switched, so a switch
     * applies to the open field at once.
     */
    private fun applyLearning(info: EditorInfo?) {
        if (typingPrefs.incognito) fieldHadIncognito = true
        session.learningEnabled = Incognito.learningAllowed(
            session.correctionEnabled, typingPrefs.learnFromTyping, info?.imeOptions ?: 0, typingPrefs.incognito,
        )
        // A field that had incognito on stays unlogged until the next field: per-word events read the
        // words before the cursor as context, and those may have been typed privately. So does one with
        // dictated text (#947): what was said is in no log.
        DebugLog.paused = !session.learningEnabled || fieldHadIncognito || fieldDictated
        learner.enabled = session.learningEnabled // off also drops the words journaled so far
        // A name or title field capitalises for the user: what it holds says nothing about how names are written (#679).
        learner.fieldCapitalizes = info != null &&
            info.inputType and (InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0
        if (!session.learningEnabled) fieldWindow = null
        emojiPrefs.keepRecent = rememberAllowed(info)
    }

    /** Whether the keyboard may remember anything about [info]'s field apart from learning (see [Incognito.rememberAllowed]). */
    private fun rememberAllowed(info: EditorInfo?): Boolean =
        Incognito.rememberAllowed(privateField = !FieldPrivacy.of(info).remembers, incognito = typingPrefs.incognito)

    /** The switch tools that are on, for the toolbar and the tools panel to highlight. */
    private fun switchedOnTools(): Set<Tool> = Tools.switchedOn(typingPrefs.incognito, typingPrefs.lensMode)

    /**
     * The Lens tool (#401): switches lens mode, and says so on the tools panel or in a short toast. The keys
     * take it at the next touch; nothing is built again.
     */
    private fun switchLens() {
        val on = LensTool.toggle(this)
        applyLensMode()
        toolbar?.setSwitchedOn(switchedOnTools())
        val note = getString(if (on) R.string.lens_tool_on else R.string.lens_tool_off)
        if (toolsOpen) {
            toolsPanel?.showNote(note)
            refreshToolsPanel()
        } else {
            Toast.makeText(this, note, Toast.LENGTH_SHORT).show()
        }
    }

    /** Lens mode (#401) and its speech as stored, given to the keys; speech is let go when it is off. */
    private fun applyLensMode() {
        val on = typingPrefs.lensMode
        dyn.lensMode = on
        if (!on) dyn.closeLens()
        val speaks = on && dyn.style.lensSpeech
        if (speaks) {
            dyn.lensVoice = lensSpeech ?: LensSpeech(
                this,
                language = { currentLangCode() },
                // Never in a password or private field, nor with no field known.
                allowed = { currentInputEditorInfo?.let { FieldPrivacy.of(it).remembers } == true },
            ).also { lensSpeech = it }
        } else {
            dyn.lensVoice = null
            releaseLensSpeech()
        }
    }

    /**
     * The field changed (#401): a finger down in lens mode types nothing when it lifts, its touch is ignored
     * to its end, and nothing waiting to be said is said (the new field may be a password field).
     */
    private fun cancelLens() {
        if (::dyn.isInitialized) dyn.closeLens()
        lensSpeech?.stop()
    }

    /** Lets go of the lens's speech engine (#401): the keyboard hides or speech is off. */
    private fun releaseLensSpeech() {
        lensSpeech?.shutdown()
        lensSpeech = null
        if (::dyn.isInitialized) dyn.lensVoice = null
    }

    /** What says the lens's focus aloud (#401), made when lens mode and its speech are on. */
    private var lensSpeech: LensSpeech? = null

    /** The Incognito tool (#36): switches incognito, and says so on the tools panel or in a short toast. */
    private fun switchIncognito() {
        val on = !typingPrefs.incognito
        typingPrefs.incognito = on
        incognitoChanged() // the listener runs too; applying twice changes nothing
        if (toolsOpen) toolsPanel?.showNote(getString(Incognito.note(on)))
        else Toast.makeText(this, Incognito.note(on), Toast.LENGTH_SHORT).show()
    }

    /** Incognito was switched here or on the settings page: the open field follows at once. */
    private fun incognitoChanged() {
        // The word being typed is left as typed while learning is still as it was, so a word typed in
        // incognito is never learned after the switch is turned off (a second call finds no word).
        session.reset()
        applyLearning(currentInputEditorInfo)
        // The field goes on and learns again: what was undone while it did not holds no longer (#1230).
        if (!typingPrefs.incognito) learner.forgetRejected()
        voicePrivacyChanged()
        voiceIfUsed?.let { showVoice(it.state) }
        if (typingPrefs.incognito) artPanel?.stopRemembering()
        toolbar?.setSwitchedOn(switchedOnTools())
        if (toolsOpen) refreshToolsPanel()
        if (clipOpen) clipPanel?.showNote(clipPanelNote())
    }

    /** The settings page (same process) switched incognito. */
    private val incognitoPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == TypingPrefs.KEY_INCOGNITO && !destroyed) incognitoChanged()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (finishingInput) voiceFieldGone() else voiceOutOfSight()
        clipViewActive = false
        mainHandler.removeCallbacks(clipExpiry)
        pictureOfferAt = null
        strip?.dismissList()
        toolbar?.dismissMenu()
        if (finishingInput) { takeFieldSnapshot(); logFieldText("finish") }
        super.onFinishInputView(finishingInput)
    }

    /**
     * Incognito was on at some time while this field was open (#36): its text may hold what was typed
     * privately, so it is never read whole, logged or learned from, even after incognito is off.
     */
    private var fieldHadIncognito = false

    /**
     * Debug mode: the whole text of the field, to see how everything came out in the end; with Never
     * suggest words, without a word the window cut in two ([FieldWindow.forLog], #45).
     */
    private fun logFieldText(why: String) {
        // Nor where text was that nobody saw being typed: it may have been dictated ([UnseenText]).
        if (!DebugLog.enabled || DebugLog.paused || fieldHadIncognito || unseen.holds) return
        val text = fieldWindow?.forLog()
        // A field that held an address its text no longer shows (a view that drops its text after each commit leaves "com"): all
        // stars, as its parts may be the address's (#742). Only a single word, which is what such a view gives: text of more words
        // is the field's own (a draft, the next message after one with an address), and the log hides any address in it.
        val leftOver = text != null && addressInField && text.isNotBlank() && text.trim().none(AddressToken::isSpace) &&
            !AddressToken.hasAddress(text)
        val shown = if (leftOver && text != null) "*".repeat(text.length) else unseen.text(text, session.currentWord, session.began)
        DebugLog.event("text", "why" to why, "app" to currentInputEditorInfo?.packageName, "text" to shown)
    }

    /**
     * Reads the field's text, so the learner can compare it with what the keyboard typed. When a
     * field with text turns empty, the message was most likely sent: its last text is final.
     * Never in password and private fields. False when a read due was not made: the editor stopped
     * answering in time (#782).
     */
    private fun takeFieldSnapshot(): Boolean {
        mainHandler.removeCallbacks(snapshotRunnable)
        snapshotPending = false
        val learns = session.learningEnabled && !fieldHadIncognito
        if (!learns && !historyAllowed) return true
        val ic = connection ?: return true
        // The editor stopped answering in time (#782): nothing is read now, and the read stays due
        // ([readOwed]) for the next key or report, which read the field anyway; never on a timer of its
        // own, which would hold the main thread again and again while the app is busy.
        if (readLimit.refusing) return false
        // One read serves both: the undo history (#367) wants the whole field, the learner its window of it.
        val before = ic.getTextBeforeCursor(if (historyAllowed) EditHistory.MAX_CHARS else FIELD_TEXT_CHARS, 0)
        val after = if (before == null) null else ic.getTextAfterCursor(if (historyAllowed) EditHistory.MAX_CHARS else FIELD_TEXT_CHARS / 4, 0)
        val state = if (historyAllowed) fieldState(ic, before, after) else null
        // Cut while reading: what was read may be only part of the field, which is no field at all.
        if (readLimit.refusing) return false
        val sent = !expected.mayHaveEmptied // asked before the history starts it again with what was read
        if (historyAllowed) noteHistory(state)
        // Between keys, once for a field: whether a key can read the selection with the text around it in one (#345).
        if (historyAllowed) (ic as? EditTrackingConnection)?.learnSurrounding()
        if (!learns || before == null) return true
        // The field read whole, a selection in it included; else the text on each side of the selection,
        // which is empty with all of it selected: the field is empty only when nothing is selected either.
        val window = state?.let(::learnerWindow) ?: FieldWindow.of(before, after, FIELD_TEXT_CHARS)
        val empty = state?.text?.isBlank() ?: (window.text.isBlank() && selStart == selEnd)
        if (empty) {
            // A pick in pasted text can confirm a fix without a journal entry (#501).
            // End the message even then, but only log sent text for journaled words.
            if (learner.pending > 0) logFieldText("sent")
            learner.finish(fieldText?.takeIf { it.isNotBlank() }, counts = sent)
            unseen.emptied()
        }
        fieldWindow = window
        return true
    }

    override fun onFinishInput() {
        forgetPaste()
        cancelLens()
        voiceFieldGone()
        session.reset() // the word being typed stays as typed and joins the journal
        takeFieldSnapshot()
        learner.finish(fieldText)
        typingCounts.save() // the words of a message end with it, maybe after the keyboard was hidden
        learner.newField()
        session.fieldStarted()
        fieldWindow = null
        fieldKey = null
        // The field is gone, and its history with it (#367).
        historyAllowed = false
        mainHandler.removeCallbacks(snapshotRunnable) // a read put off (#782) is of this field
        snapshotPending = false
        history.clear()
        updateUndoButtons()
        super.onFinishInput()
    }

    // ------------------------------------------------------------------ Undo and Redo (#367)

    /**
     * A field starts: a new one with no history; the same one restarted (the app may have put its own
     * text in) keeps it until its text is seen changed. Password fields keep none. The field is read
     * once it has started, as the state Undo goes back to.
     */
    private fun startHistory(info: EditorInfo?, restarting: Boolean) {
        forgetPaste() // the strip of the field that starts is worked out as it starts
        toolbar?.dismissMenu()
        historyAllowed = info != null && FieldPrivacy.of(info).aiTools
        if (restarting && historyAllowed) history.fieldReplaced() else history.clear()
        historyBehind = false
        historyBoundary = false
        editedSinceRead = false
        historyUnsure = false
        composingNotOurs = false
        expected.fieldStarted()
        wordSure() // a word of the old field is not checked against the new one (#763)
        addressInField = false
        scannedText = null
        scannedHasAddress = false
        // Text before the cursor as the field starts (a draft, autofill) was not typed here (#742); a cursor not told (-1) may have some.
        textWithheld = false
        outsideText = (info?.initialSelEnd ?: 0) != 0
        tokenUnsure = outsideText
        tokenLocal = outsideText
        tokenInAddress = false
        // The field as it starts is what Undo goes back to: read before the first key's edit at the latest.
        readOwed = historyAllowed
        if (historyAllowed) scheduleSnapshot()
        updateUndoButtons()
    }

    /**
     * The field read for the history: its whole text with the selection, or null when it cannot be
     * read whole ([EditHistory.MAX_CHARS] on a side) or the reads disagree. [before] and [after] are the
     * text around the selection. An editor may answer with less than asked for, so they are checked
     * against the editor's whole text from getExtractedText: they must be all of it before and after
     * its selection. Else Undo's offsets could land on other text.
     */
    private fun fieldState(ic: InputConnection, before: CharSequence?, after: CharSequence?): FieldState? {
        if (before == null || after == null) return null
        if (before.length >= EditHistory.MAX_CHARS || after.length >= EditHistory.MAX_CHARS) return null
        val state = extractedState(ic) ?: return null
        if (state.selStart != before.length || state.text.length - state.selEnd != after.length) return null
        if (!state.text.startsWith(before.toString()) || !state.text.endsWith(after.toString())) return null
        return state
    }

    /**
     * The editor's whole text with its selection, in one read (getExtractedText); null when it gives none,
     * or not from the start. Alone, it may be less than the whole field: [fieldState] checks it against the
     * text around the cursor. A tap that knows what the field should hold compares it with that instead.
     */
    private fun extractedState(ic: InputConnection): FieldState? {
        val extracted = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = WHOLE_FIELD_CHARS }, 0) ?: return null
        val text = extracted.text?.toString() ?: return null
        val start = minOf(extracted.selectionStart, extracted.selectionEnd)
        val end = maxOf(extracted.selectionStart, extracted.selectionEnd)
        if (extracted.startOffset != 0 || start < 0 || end > text.length) return null
        return FieldState(text, start, end)
    }

    /**
     * The field holds [text] with [start] to [end] selected, as read now. Undo checks it before it
     * replaces the selection: an editor that did not move the selection would get the text elsewhere.
     * [text] is the whole field as just read, so one read of the editor's text is enough to compare (#808):
     * the text around the cursor could only say again what that read says.
     */
    private fun selected(ic: InputConnection, text: String, start: Int, end: Int): Boolean =
        extractedState(ic) == FieldState(text, start, end)

    /**
     * The field read back after an Undo or Redo was sent, meant to give [planned]: one read of the editor's
     * text when that shows it (#808), else the field read whole ([readField]). Null when it cannot be read.
     */
    private fun readBack(ic: InputConnection, planned: FieldState): FieldState? =
        extractedState(ic)?.takeIf { it == planned } ?: readField(ic)

    /** Reads the whole field for the history; see [fieldState]. */
    private fun readField(ic: InputConnection): FieldState? {
        val before = ic.getTextBeforeCursor(EditHistory.MAX_CHARS, 0)
        val after = if (before == null) null else ic.getTextAfterCursor(EditHistory.MAX_CHARS, 0)
        return fieldState(ic, before, after)
    }

    /**
     * The field as just read goes into the history, checked against what the keyboard's own edits left
     * ([expected]); a field that cannot be read whole has none. A read that was owed ([readOwed]) is
     * where a step ends.
     */
    private fun noteHistory(state: FieldState?) {
        val stepEnds = readOwed
        historyBehind = false
        readOwed = false
        selectionSinceRead = false
        var wentOn = true
        if (historyUnsure) {
            // A key edited a field not known to the keyboard: what is read now is where Undo stops.
            historyUnsure = false
            history.clear()
            wentOn = false
        }
        // A field Delete key events may have left is taken as the keyboard's only when they can explain it.
        if (state == null) {
            history.clear()
            wentOn = false
        } else {
            val known = expected.state
            val made = expected.change.takeIf { known != null }
            if (!history.observe(state, known ?: state.takeIf(expected::explains), stepEnds, made, expected.placementSure, expected.madeInOne)) wentOn = false
        }
        // The history started afresh (the app changed the field, or what the keys did is not known): the
        // correction's Undo, bound to the field as the correction left it, goes with it (#381). The app may
        // put that same text back later; it is not the correction's any more.
        if (!wentOn) correctionField = null
        // An editor that does not give its text: the debug log cannot tell where in it the cursor is (#742, [addressNow]).
        textWithheld = state == null
        expected.read(state)
        editedSinceRead = false
        updateUndoButtons()
    }

    /**
     * Greys out Undo and Redo when there is nothing to take back or put back. Undo of a correction checks
     * the whole field before it writes ([takeBackCorrection]): in a field that cannot be read whole it
     * would do nothing, so it is not offered there.
     */
    private fun updateUndoButtons() {
        toolbar?.setUndoRedo(
            canUndo = historyAllowed && (history.canUndo || pasteUndoable || session.canTakeBack && correctionField != null && history.present != null),
            canRedo = historyAllowed && history.canRedo,
        )
    }

    /**
     * The toolbar's Undo: right after an autocorrection it takes back just the correction, as Delete
     * does (and the typed word may be learned the same way); otherwise the last step of the history.
     */
    private fun undoTap() {
        // The field as read before the move: undo() moves the history's present on at once.
        val what = historyTap { ic -> takeBackCorrection(ic) ?: stepTo(ic, history.present, history.undo()) } ?: return
        // Counts only, never text.
        DebugLog.event("undo_tap", "what" to what, "undo" to history.undoSteps, "redo" to history.redoSteps)
    }

    /**
     * Read only on demand. Password fields never supply a word or selection to the popup. The menu's
     * reads wait for the app no longer than an Undo tap's (#808): a field not read in time offers no
     * Undo of a fix.
     */
    private fun editingActions(): List<HoldPopup.Row> = readLimit.duringTap(HISTORY_KIND) { editingActionsNow() }

    private fun editingActionsNow(): List<HoldPopup.Row> {
        val ic = connection ?: return emptyList()
        val field = if (historyAllowed) readField(ic) else null
        val correction = session.correctionToTakeBack?.takeIf {
            field != null && field == correctionField && session.correctionToken === boundCorrection && !composingNotOurs
        }
        val clip = primaryClip()
        val paste = clip != null && (0 until clip.itemCount).any {
            val item = clip.getItemAt(it)
            !item.text.isNullOrEmpty() || item.uri != null || item.intent != null
        }
        // With the separate Redo button on, Redo already has its own key and is not repeated here.
        val redo = historyAllowed && history.canRedo && !typingPrefs.separateRedo
        val report = quickFix?.reportable(field?.text)
        val menu = UndoMenu(field, redo, paste, correction != null, report != null, Casing.of(currentLangCode()))
        return menu.items.map { item ->
            val title = getString(item.label)
            val label = if (item == UndoItem.UNDO_FIX && correction != null) {
                val (committed, original) = correction
                "$title  ${committed.trim()} → ${original.trim()}"
            } else title
            HoldPopup.Row(label, icon = item.icon) {
                if (item == UndoItem.REPORT) report?.let { reportResult(it) } else chooseEdit(menu, item)
            }
        }
    }

    /** A choice in the Undo menu; all its reads wait for the app no longer than an Undo tap's (#808). */
    private fun chooseEdit(menu: UndoMenu, item: UndoItem) = readLimit.duringTap(HISTORY_KIND) { chooseEditNow(menu, item) }

    private fun chooseEditNow(menu: UndoMenu, item: UndoItem) {
        DebugLog.event("undo_menu", "item" to item.name.lowercase())
        val ic = connection ?: return
        // A field changed since the menu opened drops the choice. Reads mark nothing: only an edit sent
        // through the connection is one for the history. The menu read the field whole, so the editor's
        // text with its selection, in one read, tells it (#808); not read in time, the choice is dropped too.
        val field = menu.field
        if (field != null) {
            val now = extractedState(ic)
            if (now != field) {
                if (now == null && readLimit.refusing) slowTap()
                return
            }
        }
        when (item) {
            UndoItem.REDO -> redoEdit()
            // A stale correction must never fall through to undoing an unrelated edit.
            UndoItem.UNDO_FIX -> historyTap { takeBackCorrection(it, fromMenu = true) ?: "none" }
            UndoItem.SELECT_ALL -> editAction(EditAction.SELECT_ALL)
            UndoItem.COPY -> editAction(EditAction.COPY)
            UndoItem.CUT -> editAction(EditAction.CUT)
            UndoItem.PASTE -> {
                // A dismissed or expired chip does not mean the system clipboard is empty.
                val clip = primaryClip() ?: return
                val text = if (clip.itemCount == 1) clip.getItemAt(0).text else null
                if (!text.isNullOrEmpty()) pasteToolbarText(text) else editAction(EditAction.PASTE)
            }
            UndoItem.REPORT -> Unit // edits nothing: its row opens the report itself
            UndoItem.TRANSLATE -> useTool(Tool.TRANSLATE)
            UndoItem.REWRITE -> useTool(Tool.STYLE)
            UndoItem.SELECT_WORD, UndoItem.CASE -> {
                val range = menu.target ?: return
                if (field == null || composingNotOurs) return
                val start = range.first
                val end = range.last + 1
                ic.beginBatchEdit()
                try {
                    ic.finishComposingText()
                    session.reset()
                    lastSpaceAt = 0L
                    if (!menu.selected && !ic.setSelection(start, end)) return
                    if (item == UndoItem.CASE && selected(ic, field.text, start, end)) {
                        val replacement = menu.nextCase()
                        if (ic.commitText(replacement, 1)) {
                            if (menu.selected) {
                                ic.setSelection(start, start + replacement.length)
                            } else {
                                // Keep the cursor where it was inside the word (ß -> SS can change the length).
                                val cursor = start + (field.selStart - start).coerceIn(0, replacement.length)
                                ic.setSelection(cursor, cursor)
                            }
                        }
                    }
                } finally {
                    ic.endBatchEdit()
                }
            }
        }
    }

    private fun redoEdit() = historyTap { ic -> stepTo(ic, history.present, history.redo()) }

    /** The toolbar's Redo: puts back what Undo took back. */
    private fun redoTap() {
        val what = redoEdit() ?: return
        DebugLog.event("redo_tap", "what" to what, "undo" to history.undoSteps, "redo" to history.redoSteps)
    }

    /**
     * Runs an Undo or Redo tap: the field is read first, so the edits since the last read are a step
     * of their own, then [tap] sends the edits and says what it did, for the log. Null when the field
     * keeps no history or there is no editor.
     *
     * The whole tap waits for the editor [ReadLimit.TAP_LIMIT_MS] and one read at most (#808): its reads
     * are one tap's scope ([ReadLimit.duringTap]), whose cut starts no pause for the keys. Cut before the
     * edits are sent, it sends nothing and leaves the history as it was; a tap that did nothing for that
     * says so on the toolbar ([slowTap]).
     */
    private fun historyTap(tap: (InputConnection) -> String): String? {
        if (!historyAllowed) return null
        val ic = connection ?: return null
        readBackOwed = false
        val what = readLimit.duringTap(HISTORY_KIND) {
            applyingHistory = true
            val what = try {
                when {
                    // The field could not be read (#782): Undo would select text it cannot check. Nothing is done.
                    !takeFieldSnapshot() -> UNREAD
                    composingNotOurs -> "composing"
                    else -> tap(ic)
                }
            } finally {
                applyingHistory = false
            }
            if (what != UNREAD) historyTapDone(what)
            what
        }
        if (what == UNREAD || what == UNCHECKED) slowTap()
        return what
    }

    /**
     * After an Undo or Redo tap that read the field: the field was read back after the edits, so [history]
     * has it, and what the keyboard expects starts there. A read-back the read limit cut ([readBackOwed])
     * leaves the field as the edits were to make it, and the next key or report reads it: should it not be
     * that, the history starts afresh from what it is ([EditHistory.observe]).
     */
    private fun historyTapDone(what: String) {
        if (what in HISTORY_CHANGED) quickFix?.historyMoved()
        editedSinceRead = false
        readOwed = readBackOwed
        expected.read(history.present)
        learnerFollows(history.present)
        lastSpaceAt = 0L
        updateAutoCaps()
        updateUndoButtons()
    }

    /**
     * A user's tap did nothing because the editor did not answer in time (#808): the toolbar says so, once
     * in a slow spell ([ReadLimit.slowSpells]), so taps in a row do not repeat it.
     */
    private fun slowTap() {
        val spell = readLimit.slowSpells
        if (spell == slowTapSpell) return
        slowTapSpell = spell
        quickFixController().editorSlow()
    }

    /**
     * After Undo or Redo the learner's view of the field ([fieldText]) follows what it now holds, so
     * the next read does not take it for a sent message: text an undo took away to an empty field
     * leaves nothing to learn from, and the journal is dropped without the "sent" event. A field whose
     * text comes back selected is not empty.
     */
    private fun learnerFollows(state: FieldState?) {
        if (state?.text?.isNotBlank() == true) {
            learner.onHistoryMoved()
            unseen.goesOn { state.text.toString() }
        }
        if (state == null || !session.learningEnabled || fieldHadIncognito) return
        if (state.text.isBlank()) learner.finish(null)
        fieldWindow = learnerWindow(state)
    }

    /** The learner's window of the field read whole: the text before the selection's end, the selection with it, and a little after. */
    private fun learnerWindow(state: FieldState): FieldWindow =
        FieldWindow.of(state.text.substring(0, state.selEnd), state.text.substring(state.selEnd), FIELD_TEXT_CHARS)

    /**
     * Takes back the autocorrection just made, as Delete right after it; Redo puts it back. The text the
     * correction put in is selected and seen selected before the typed text replaces it, and the result
     * is read back before Redo and the learning count on it. Null when there is no correction to take
     * back here: the tap is then an ordinary undo. [UNCHECKED] when the check was cut (#808).
     */
    private fun takeBackCorrection(ic: InputConnection, fromMenu: Boolean = false): String? {
        val (committed, original) = session.correctionToTakeBack ?: return null
        // Only where it was made: the field just as the correction left it ([bindCorrection]). A tap
        // whose report is still to come may have put the cursor after the same word elsewhere.
        val made = correctionField?.takeIf { session.correctionToken === boundCorrection } ?: return null
        // The field as [historyTap] just read it (#808): reading it again would only take the tap more time.
        val state = history.present ?: return null
        val end = state.selEnd
        val start = end - committed.length
        if (state != made || state.selStart != end || start < 0 || !state.text.startsWith(committed, start)) return null
        ic.setSelection(start, end)
        // Written only with the tap's time left for the read-back: else the field could not be checked after.
        if (!selected(ic, state.text, start, end) || readLimit.refusing) {
            // The editor did not select it, or could not be read (#782): nothing is written, and the cursor
            // goes back where it was (else the next key types over the text). From an editor that answered,
            // the correction is no longer offered and the history starts afresh. One the read limit cut
            // still holds the field as read: only this tap is lost, and the correction stays for the next
            // one, which checks the field again (#810).
            ic.setSelection(end, end)
            if (readLimit.refusing) return UNCHECKED
            session.textReplaced()
            history.clear()
            return "refused"
        }
        var taken = false
        var named = false
        sessionEdit(ic) {
            // The text to replace, named outright; see [stepTo]. An editor that refuses gets nothing written.
            named = ic.setComposingRegion(start, end)
            if (named) taken = session.undoCorrection(logWords = !fromMenu)
            if (!taken) ic.finishComposingText()
        }
        if (!named) {
            session.textReplaced()
            history.clear()
            return "refused"
        }
        val cursor = start + original.length
        val planned = FieldState(state.text.substring(0, start) + original + state.text.substring(end), cursor, cursor)
        val now = if (taken) readBack(ic, planned) else null
        if (taken && now == null && readLimit.refusing) {
            // The read-back was cut (#808): the history takes the correction back as sent, and the field
            // is read again before it goes on ([readBackOwed]).
            readBackOwed = true
            history.undoneOutside(planned, TextChange(start, end, original))
            return "correction"
        }
        if (!taken || now?.text != planned.text) {
            // Not as planned: nothing is learned from it, and the history starts from what the field shows.
            session.textReplaced()
            history.applied(if (taken) now else readField(ic))
            return "mismatch"
        }
        history.undoneOutside(now, TextChange(start, end, original))
        return "correction"
    }

    /**
     * Sends [move], an undo or redo of the history, as one replacement; "none" when there is nothing to
     * move to. [before] is the history's present before the move was taken: the field as read just
     * before ([historyTap]).
     */
    private fun stepTo(ic: InputConnection, before: FieldState?, move: EditHistory.Move?): String {
        if (move == null) return "none"
        // The word being typed stays as typed; text an undo restored is not learned, it goes away again.
        session.textReplaced()
        // Where the selection is now, to put it back if Undo gives up. Not the last reported one: with
        // reports late, that one is in older text, and the next key would go there (#782).
        val was = before?.takeIf { it.text == move.from }
        // The tap's time is up already (the strip, updated for the word let go, read the editor too): nothing
        // more is sent, so no report of it can come late and be taken for a tap (#808).
        if (readLimit.refusing) {
            if (was != null) history.notSent(move, was) else history.clear()
            return UNCHECKED
        }
        val finished = ic.finishComposingText()
        ic.setSelection(move.change.start, move.change.end)
        // Only once the editor shows the text to replace selected: else nothing is sent, and the
        // history, which no longer matches what can be done, starts afresh. The selection goes back
        // where it was, also when the check could not be read (#782): the next key would type over it.
        // Nothing is sent either once the check used up the tap's time (#808): the read-back would be cut.
        if (!finished || !selected(ic, move.from, move.change.start, move.change.end) || readLimit.refusing) {
            if (was != null) ic.setSelection(was.selStart, was.selEnd) else ic.setSelection(selStart, selEnd)
            // A check the read limit cut says nothing against the history: it stays, and only this tap
            // is not made.
            val cut = finished && readLimit.refusing
            if (cut && was != null) history.notSent(move, was) else history.clear()
            return if (cut) UNCHECKED else "refused"
        }
        ic.beginBatchEdit()
        val named = try {
            // The text to replace is named outright, as the composing text: commitText replaces composing
            // text before a selection, and an editor that kept some after finishComposingText would
            // otherwise get that replaced instead. One that says no gets nothing written; an editor in
            // another app always says yes, so composing text it reported is checked first ([composingNotOurs]).
            ic.setComposingRegion(move.change.start, move.change.end).also { named ->
                if (named) {
                    ic.commitText(move.change.text, 1)
                    ic.setSelection(move.target.selStart, move.target.selEnd)
                }
            }
        } finally {
            ic.endBatchEdit()
        }
        if (!named) {
            history.clear()
            return "refused"
        }
        // Read back: an editor that did not follow starts the history afresh from what it shows. A read-back
        // the read limit cut (#808) leaves the move as sent, and the field is read again before the history
        // goes on ([readBackOwed]), so an Undo that worked does not lose the steps before it.
        val now = readBack(ic, move.target)
        if (now == null && readLimit.refusing) readBackOwed = true else history.applied(now)
        return "history"
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // The app answers: a pause after one slow read ends (#782). The report's reads have a limit of their own.
        readLimit.reportArrived()
        readLimit.during(REPORT_KIND) {
            selectionReported(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            if (voiceWrites && voicePlace.reported() == VoicePlace.Look.ANOTHER) voiceFieldGone()
            voiceWords.soon()
            pasteAnswered()
        }
    }

    /** [onUpdateSelection]'s work, its reads limited as a key's are (#782). */
    private fun selectionReported(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        val reported = if (candidatesStart >= 0 && candidatesEnd >= 0 && candidatesStart != candidatesEnd) {
            minOf(candidatesStart, candidatesEnd) to maxOf(candidatesStart, candidatesEnd)
        } else {
            null
        }
        composingNotOurs = reported != null &&
            if (expected.composingKnownNow) reported != expected.composing else reported.second - reported.first != session.currentWord.length
        // The text changed, maybe by the app itself: read it again, once for everything below (#345).
        cursorText.forget()
        val wordOpen = session.currentWord.isNotEmpty()
        // The field found empty with a word in it: the app sent the message (its own Send button). That
        // ends the word, which teaches as before, whatever older state of the keyboard's the report
        // looks like (#763).
        val emptied = wordOpen && newSelStart == 0 && newSelEnd == 0 && fieldEmpty()
        // A selection the keyboard's edits did not make (a tap, the handles, a word selected, the app):
        // its next edit goes there (#381). Or, while a word is typed, a late one they did make (#763),
        // with newer ones still to be reported.
        val open = expected.openStates
        lateConfirmedCursor = -1
        readCursor = null
        val notOurs = expected.selectionReported(newSelStart, newSelEnd, candidatesStart, candidatesEnd, wordOpen && !emptied) {
            ownCursorConfirmed()
        }
        // More reports of the keyboard's own to come (a write's selected range, then its cursor, #834), counted
        // before the report is handled: an edit made while handling it (a tap ending the word) is not one of them.
        val moreDue = expected.openStates > 0
        // One of the keyboard's selections, where the read just found the cursor though its edits left it
        // further on: a tap landed there (#791). Found elsewhere still, the report of the move is to come.
        val movedByRead = expected.lastReport == ExpectedField.Report.NEWEST && newSelStart == newSelEnd && readCursor == newSelEnd
        val movedByOthers = notOurs || movedByRead
        val report = if (emptied || movedByRead) ExpectedField.Report.OTHER else expected.lastReport
        // A late report of the keyboard's own older composing text: that text is still ours (#772).
        if (report == ExpectedField.Report.LATE && expected.lateComposingOurs) composingNotOurs = false
        // A selection past the end of the text: the app changed it, even if the read due finds the same
        // text again (it wrote, then emptied the field): what is read next is where Undo stops (#381).
        if (historyAllowed && expected.changedElsewhere) historyUnsure = true
        // A step of the undo history (#367) ends here when text is selected (a key types over it), the
        // cursor was moved by the user or the app (typing there is a step of its own), or the app may
        // have cleared the field: the next key reads the field first if the read due has not run.
        // Marked once the report is handled: the edits it makes itself (the word being typed kept as it
        // is) are not read for.
        // The text check's findings are of the text that went when the app cleared the field.
        if (newSelStart == 0 && newSelEnd == 0) textCheck?.cursorAtStart()
        val stepEnds = historyAllowed && (newSelStart != newSelEnd || movedByOthers || maybeCleared(newSelStart, newSelEnd))
        handlingReport = true
        try {
            cursorText.during { selectionUpdated(newSelStart, newSelEnd, candidatesEnd, report, open, movedByOthers, emptied) }
        } finally {
            handlingReport = false
        }
        // Read only with the cursor at the very start and a word to forget (#1006): a late report may tell that place too.
        if (newSelStart == 0 && newSelEnd == 0 && session.hasLeftWord && (emptied || fieldEmpty())) session.forgetLeftWord()
        // Not where the user deleted it all: what they type again is meant (#1191).
        if (newSelStart == 0 && newSelEnd == 0 && session.remembersPrefixes && (emptied || movedByOthers && fieldEmpty())) session.forgetPrefixes()
        // The app emptied the field (its Send): a correction being deleted there is not typed again in the next message (#1230).
        if (newSelStart == 0 && newSelEnd == 0 && session.carriesOver && (emptied || movedByOthers && fieldEmpty())) session.fieldEmptied()
        if (stepEnds) readOwed = true
        // A late report of the keyboard's own (#763): the reports of its newer edits are still to come.
        if (report == ExpectedField.Report.LATE) return
        // More reports of the keyboard's own to come ([moreDue]): the next report is most likely theirs, not the
        // user's, and the selection reported is not where it stays. A tap meanwhile still shows: it matches
        // none of them (moved by others).
        if (moreDue) {
            selectionFresh = false
            return
        }
        // Edits made while handling it (finishing the word being typed) move no cursor: the next report is the user's.
        editedSinceReport = false
        pickedCursor = -1
    }

    /** The cursor at the start of a field the history last saw with text: the app may have cleared it (its own Send button). */
    private fun maybeCleared(newSelStart: Int, newSelEnd: Int): Boolean =
        historyAllowed && newSelStart == 0 && newSelEnd == 0 && history.present?.text?.isNotEmpty() == true

    /** Whether the editor holds no text at all right now, as it says. */
    private fun fieldEmpty(): Boolean {
        val ic = connection ?: return false
        return ic.getTextBeforeCursor(1, 0)?.isEmpty() == true && ic.getTextAfterCursor(1, 0)?.isEmpty() == true
    }

    /**
     * [onUpdateSelection]'s work: the session, Shift, the emoji chip and the swap offer follow the cursor.
     * [report]: what [ExpectedField] took the report for; [open]: the keyboard's selections still to be
     * reported before it came. A late one of the keyboard's own (#763) is not where the cursor is: the
     * editor is further on, so it moves nothing, and the reports still to come are the keyboard's; but
     * it may as well be a tap, so the selection is read before anything writes by it ([selectionUnsure]).
     * [movedByOthers]: the field is known, and the report is not of an edit of the keyboard's. [emptied]:
     * the field was found empty with a word in it, the app having sent the message.
     */
    private fun selectionUpdated(
        newSelStart: Int, newSelEnd: Int, candidatesEnd: Int, report: ExpectedField.Report, open: Int,
        movedByOthers: Boolean, emptied: Boolean,
    ) {
        val late = report == ExpectedField.Report.LATE
        selectionSinceRead = true
        // Moved for sure by the user or the app (#763): whatever the keyboard's last edit awaits.
        val moved = report == ExpectedField.Report.OTHER && movedByOthers
        // No edit of the keyboard's own since the last report, or not where a pick at the cursor put it: the
        // user put the cursor here (a tap, a cursor handle), or the app did (#385).
        val pickedElsewhere = pickedCursor >= 0 && (newSelStart != pickedCursor || newSelEnd != pickedCursor)
        val userMoved = moved || (!editedSinceReport || pickedElsewhere) && !awaitingCursor
        if (userMoved && !late) {
            // A tap, or text the keyboard did not type (a paste through the system menu, autofill, a drop): the debug log does not
            // know the token the cursor is in now (#742, [addressNow]).
            tokenUnsure = true
            tokenLocal = true
            tokenInAddress = false
        }
        if (late && lateConfirmedCursor >= 0) {
            // Told late by reading the cursor (#772): where it is is known, read just now.
            selStart = lateConfirmedCursor
            selEnd = lateConfirmedCursor
            selectionFresh = true
            selectionUnsure = false
        } else if (late) {
            selectionFresh = false
            selectionUnsure = true
        } else {
            selStart = newSelStart
            selEnd = newSelEnd
            selectionFresh = true
            selectionUnsure = false
        }
        // Read the text shortly after the changes stop, not on every key; right away after an edit
        // outside the keys or when the app may have cleared the field, so the undo history (#367) ends
        // its step there.
        historyBehind = true
        if (historyBoundary || maybeCleared(newSelStart, newSelEnd)) {
            historyBoundary = false
            scheduleSnapshot()
        } else {
            scheduleSnapshot(SNAPSHOT_DELAY_MS)
        }
        // The user moved the cursor away from the word being typed: keep the word as it is.
        // Wherever the cursor went (a tap, a cursor handle, our own edit), Shift follows the new position.
        updateAutoCaps()
        val composing = session.currentWord.isNotEmpty()
        if (composing && (candidatesEnd < 0 || newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            // A selection of the keyboard's own edits (#763): a late report, or the newest one with its
            // composing text still to be told (an editor that reports it in a second call, or never).
            // The word stays; the next key, or a pause, checks it against the field first ([settleWord]).
            if (report != ExpectedField.Report.OTHER) return wordUnsure()
            // A real move (or the app's Send emptying the field): the word ends there and teaches as it always
            // did. Only a move found by the check ([settleWord]), where what happened is not known, teaches nothing.
            if (!emptied) DebugLog.event("word_moved", "len" to session.currentWord.length, "open" to open, "how" to "report")
            session.reset()
            // Tapped into another word while typing: that word gets its candidates (#385).
            if (noteCursorWord(userMoved, newSelStart, newSelEnd)) showSuggestions(session.currentWord)
            return
        }
        // The pause's check reads where the selection is, if no newer report tells it first (#763).
        if (late) return scheduleSettle()
        // The newest selection, the word composing at the cursor: the editor holds it as the keys left it.
        if (report == ExpectedField.Report.NEWEST) wordSure()
        // Where our own last edit left the cursor; any other position means the user moved it. A report
        // that is surely a move ends what the last edit awaits (#763): a late one let pass before it may
        // have taken the report it waited for.
        if (awaitingCursor) {
            awaitingCursor = false
            expectedCursor = newSelEnd
            if (moved && session.hasPendingEdit) session.onCursorMoved()
            // The corrector came while this report was on its way (#285): the late check runs now, once.
            if (lateCheckDue) {
                lateCheckDue = false
                if (checkLateWords()) showSuggestions(session.currentWord)
            }
        } else if (session.hasPendingEdit && (moved || newSelStart != expectedCursor || newSelEnd != expectedCursor)) {
            session.onCursorMoved()
        }
        // The cursor may have left the word the emoji chip was offered for.
        if (!composing) toolbar?.showEmoji(emojiAfterSpace())
        // Or the emoticon or emoji offered for a swap (#288): the offer follows the text before the cursor.
        // And the word the cursor was put in or next to gets its candidates (#385).
        val cursorWordChanged = !composing && noteCursorWord(userMoved, newSelStart, newSelEnd)
        // The fix offered for the word before the last one ends with the move (#495).
        val recheckEnded = recheckShown && session.recheckOffered == null
        if (!composing && (swapOffer != null || cursorWordChanged || recheckEnded)) showSuggestions("")
    }

    /**
     * Notes the word the cursor is in or next to ([CursorWord]) after the user moved it to [start] -
     * [end]; none after the keyboard's own edit, with a selection, or while a word is typed. Reads the
     * text around the cursor only then, never while typing (#345). True when the strip must follow.
     */
    private fun noteCursorWord(userMoved: Boolean, start: Int, end: Int): Boolean {
        val found = if (userMoved && start == end) findCursorWord() else null
        if (found == cursorWord) return found == null && cursorWordShown // the same word keeps its request
        cursorWord = found
        return true
    }

    /**
     * The word around the cursor, read from the editor ([CursorWord.find]); null where typed words get
     * no suggestions either (password, e-mail, number, "no suggestions" fields), while a word is typed,
     * and while a panel covers the keys.
     */
    private fun findCursorWord(live: Boolean = false): CursorWord? {
        if (!session.correctionEnabled || session.currentWord.isNotEmpty()) return null
        if (emojiOpen || clipOpen || styleOpen || styleSearching || translateOpen || translateTyping || toolsOpen || editOpen || artOpen || voiceOpen) return null
        val ic = connection ?: return null
        val (before, after) = (if (live) liveAroundCursor(ic) else aroundCursor(ic)) ?: return null
        return CursorWord.find(before, before.length < CursorWord.READ_BEFORE, after, after.length < CursorWord.READ_AFTER, session.script,
            session.corrector()?.letterMarks.orEmpty())
    }

    /** The text before and after the cursor, as a selection report's one read gives it (#345). */
    private fun aroundCursor(ic: InputConnection): Pair<CharSequence, CharSequence>? {
        val before = ic.getTextBeforeCursor(CursorWord.READ_BEFORE, 0) ?: return null
        val after = ic.getTextAfterCursor(CursorWord.READ_AFTER, 0) ?: return null
        return before to after
    }

    /**
     * The text before and after the cursor as it is now, asked of the editor, or null when text is
     * selected: the user may have selected text since the last selection report, and the text on both
     * sides of a selection would look like the word it was ([pickAtCursor]). On Android 12 and later one
     * read gives the text and the selection together.
     */
    private fun liveAroundCursor(ic: InputConnection): Pair<CharSequence, CharSequence>? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val around = ic.getSurroundingText(CursorWord.READ_BEFORE, CursorWord.READ_AFTER, 0) ?: return null
            val text = around.text
            val start = around.selectionStart
            if (start < 0 || start != around.selectionEnd || start > text.length) return null
            return text.subSequence(0, start) to text.subSequence(start, text.length)
        }
        if (selectionMaybe(ic)) return null
        return aroundCursor(ic)
    }

    /** Set after a key that changed the text while the session waits on the cursor (see [onUpdateSelection]). */
    private var awaitingCursor = false
    private var expectedCursor = -1

    /** The cursor read for the report being handled, which told it late ([ownCursorConfirmed]); -1 for none. */
    private var lateConfirmedCursor = -1

    /** The cursor [ownCursorConfirmed] read for the report being handled (-1: a selection); null when it read none. */
    private var readCursor: Int? = null

    /**
     * Whether a report of one of the keyboard's older selections, with no word open, is late (#772): only
     * while an edit waits for its report (a correction Backspace takes back, the space after a comma, a
     * word to join, the late check), and only when the editor's cursor, read now, is where the keyboard's
     * edits left it. Read for every such report: an editor that merges its reports may hand over a tap as
     * the next one, so what an earlier read found says nothing about it. A read that finds the cursor
     * elsewhere, where the report says, tells a tap that landed on a place the keyboard's edits left
     * ([readCursor], #791).
     *
     * Asked too for a report the keyboard's edits do not explain, with a word open and the newest of them still to be
     * reported (#971): a selection from before the word (the app's own, the field just started) told late.
     */
    private fun ownCursorConfirmed(): Boolean {
        if (session.currentWord.isEmpty() && !session.hasPendingEdit && !lateCheckDue) return false
        val known = expected.state?.takeIf { it.selStart == it.selEnd } ?: return false
        val ic = connection ?: return false
        val cursor = reportedCursor(ic) ?: return false
        readCursor = cursor
        if (cursor != known.selEnd) return false
        lateConfirmedCursor = known.selEnd
        return true
    }

    /**
     * Runs one session edit as a batch, so the editor reports a single cursor update for it. Every
     * edit that leaves [AutocorrectSession.hasPendingEdit] set has changed the text, so that update comes.
     */
    private fun sessionEdit(ic: InputConnection, edit: () -> Unit) {
        ic.beginBatchEdit()
        // The session's own work (recomposing on Delete, the corrector on Space) has its own step; its
        // editor calls and the suggestions it asks for count as theirs (#292). A word a report let pass
        // is checked against the field first (#763).
        try { keyTiming.measure(KeyTiming.Phase.SESSION) { settleWord(ic, mark = true); edit() } } finally { ic.endBatchEdit() }
        awaitingCursor = session.hasPendingEdit
        bindCorrection()
    }

    /**
     * A correction just made is bound to the field its edits left ([expected]): the toolbar's Undo
     * takes it back only from there (#367), not from the same word elsewhere. Unknown there, none.
     */
    private fun bindCorrection() {
        val token = session.correctionToken
        if (token === boundCorrection) return
        boundCorrection = token
        correctionField = if (token == null) null else expected.state
    }

    override fun onInitializeInterface() {
        super.onInitializeInterface()
        //KeyboardLoader.initialize(this)
    }

    /**
     * Never Android's full-screen text box on a tablet (#1118): turned sideways it still has room for the
     * app and its field above the keys. A phone keeps Android's own choice.
     */
    override fun onEvaluateFullscreenMode(): Boolean =
        !KeyboardWindow.isTablet(resources.configuration) && super.onEvaluateFullscreenMode()

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInputView(): View {
        val view = LayoutInflater.from(this).inflate(R.layout.ime_keyboard, null)
        inputRoot = view
        val container = view.findViewById<LinearLayout>(R.id.keyboard_container)
        val stripFrame = view.findViewById<FrameLayout>(R.id.suggestion_strip)
        val fill = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        val s = SuggestionStripView(this).apply {
            onPick = { item -> onSuggestionPicked(item) }
            onEmoji = { e -> replaceWordWithEmoji(e) }
        }
        strip = s
        pinnedTools = savedPins()
        // The strip sits in the toolbar's row, next to its grid button, while a word is typed (#160).
        val micStays = voiceOpen && toolbar?.showsMic == true
        toolbar = ToolbarView(this).also { t ->
            t.onTools = { if (toolsOpen) closeTools() else openTools() }
            t.onTool = { tool -> useTool(tool) }
            t.setSuggestions(s)
            t.setGrouped(typingPrefs.groupTools)
            t.setPinned(pinnedTools)
            t.setSwitchedOn(switchedOnTools())
            t.setAiVisible(aiAllowed)
            t.onHide = { requestHideSelf(0) }
            t.onClipSlotChanged = ::scheduleClipExpiry
            t.onPasteClip = { pasteClip() }
            t.onPastePicture = {
                val shown = clipPicture
                refreshClipNow()
                if (shown != null && shown == clipPicture) pastePicture(shown)
            }
            t.onOpenClipboard = { openClipboard() }
            t.onEmoji = { e -> addEmojiAfterWord(e) }
            t.onNotice = { barNotices.tap { quickFix?.tapNotice() } }
            t.onCheck = { textCheck?.tapChip() }
            t.setSeparateRedo(typingPrefs.separateRedo)
            t.editingActions = ::editingActions
            t.onUndo = { undoTap() }
            t.onRedo = { redoTap() }
            offerBarMic(t)
            t.feedback = { v -> tapFeedback(v) }
            t.onResize = { dy -> resizeBy(dy) }
            t.onResizeEnd = { dy -> endResize(dy) }
            stripFrame.addView(t, FrameLayout.LayoutParams(fill))
        }
        updateUndoButtons()
        // The old toolbar showed a one-tap tool's progress or notice: that tool stops with it.
        quickFix?.fieldChanged()
        barNotices.barMade()
        textCheck?.fieldChanged() // and the text check's chip (#126)
        // A new input view starts with its keys; the old panel belonged to the old view.
        emojiPanel?.dismiss()
        emojiPanel = null
        emojiOpen = false
        stylePanel?.let { p -> p.close(); (p.inputBar.parent as? android.view.ViewGroup)?.removeView(p.inputBar) }
        styleOpen = false
        styleSearching = false
        translatePanel?.let { p -> p.close(); (p.inputBar.parent as? android.view.ViewGroup)?.removeView(p.inputBar) }
        translateOpen = false
        translateTyping = false
        // These two outlive the input view, but not the phone's language: the next opening builds them anew (#185).
        val locales = resources.configuration.locales
        if (locales != panelLocales) {
            stylePanel?.destroy()
            stylePanel = null
            translatePanel?.destroy()
            translatePanel = null
            panelLocales = locales
        }
        toolsPanel = null
        toolsOpen = false
        clipPanel = null
        clipOpen = false
        editPanel = null
        editOpen = false
        val keepVoice = voiceOpen && (voiceGoesOn || !voiceWords.isEmpty)
        voicePanel = null
        voiceOpen = false
        // The phone turned, or its theme changed: a dictation that goes on gets its panel in the new view.
        // Words still written after its panel was closed need no panel.
        if (!keepVoice && writesOn == null) voiceIfUsed?.cancel()
        // Dropped with the old view: its model client is released too, so no binding is left behind.
        artPanel?.let { it.close(); it.destroy() }
        artPanel = null
        artOpen = false
        // The new area has the keys' height until a panel asks for more (#236).
        keysAreaPx = 0
        areaTaller = false
        previewRoomPx = 0
        // A drag on the old toolbar's grabber ended with it (#25): the stored height stands.
        resizeFromPct = null
        artTallerApplied = false
        watchKeysArea(container)
        // Also after the phone's dark mode switches while the keyboard is shown: the input method
        // service rebuilds its view for the new configuration, so the System mode (#46) follows at once.
        applyStyle(StylePrefs.loadShown(this))
        layoutModes.attach(view as LinearLayout, view.findViewById(R.id.keyboard_body), dyn.style.theme)
        renderCurrentLayout(container)
        showSuggestions(session.currentWord)
        if (keepVoice) {
            showVoicePanelAgain(container)
            if (micStays) toolbar?.keepMic()
        }

        // ВАЖНО: отступ по нижним inset’ам даём ИМЕННО контейнеру клавиш,
        // и не «съедаем» inset’ы (возвращаем их), чтобы система не рисовала поверх «полосу».
        ViewCompat.setOnApplyWindowInsetsListener(container) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            // The case closes above the bar too (#323).
            dyn.applyBottomInset(v, NavBarRoom.under(v, nav.bottom))
            insets // не CONSUMED — прокидываем дальше
        }
        window?.window?.let { NavBarIcons.follow(it, container, { dyn.style.theme.deck }, { dyn.bottomInsetPx }) }

        return view
    }

    /** The sign the 123 page's currency key was last built with (#41); null before the page was built. */
    private var builtCurrencySign: String? = null

    /** The currency key's sign now (#41): the one kept in Typing, or the one the current language picks. */
    private fun currencySign(): String = CurrencyKey.sign(this, typingPrefs.currencyKey, currentLangCode())

    private fun renderCurrentLayout(container: LinearLayout) {
        fitRowsToWindow()
        // The widest the keys may be follows the rows just fitted and the style (#264).
        layoutModes.layOut()
        dyn.casing = Casing.of(currentLangCode())
        // The space bar names the language on every page: a swipe on it switches on 123 and the signs too (#1111).
        languages.getOrNull(currentLangIndex)?.let { dyn.langCode = it.label; dyn.langLabel = it.name.ifBlank { it.label.ifBlank { ".." } } }
        // The marks and digits of Arabic script, on every page of its languages (#1291).
        dyn.scriptMarks = languages.getOrNull(currentLangIndex)?.let { ScriptMarks.of(it.id) }
        when (mode) {
            Mode.ALPHA -> {
                if (languages.isEmpty()) return
                val lang = languages[currentLangIndex]
                val standard = lang.spec
                // The large keys layout (#387) when it is on and fits; the corrector follows its keys.
                val spec = letterSpec(standard)
                useLetterKeys(currentLangCode(), standard, spec)

                // В буквенном режиме: нижний левый — "123", слева в последней строке — обычный Shift
                dyn.bottomModeLabel = "123"
                // In a number, phone or date field "123" goes back to its digit pad.
                dyn.bottomModeToggle = if (padKind != null) SpecialKey.MODE_PAD else SpecialKey.MODE_NUM
                dyn.leftEdgeLabel = null
                dyn.leftEdgeToggle = null
                // The comma and period keys follow their switches here (#119).
                dyn.symbolPage = false

                dyn.buildInto(container, spec)
            }
            Mode.NUM -> {
                // The currency key shows the sign of the Currency key setting (#41), read at each build:
                // the one kept, or the one the current language picks.
                val sign = currencySign()
                builtCurrencySign = sign
                val latin = CurrencyKey.applyTo(KeyboardLoader.load(this, R.xml.digits), sign)
                val spec = languages.getOrNull(currentLangIndex)?.let { ScriptMarks.applyTo(latin, it.spec) } ?: latin

                // В NUM: нижний левый — "ABC", слева в последней строке — "{&=" (включить SYM)
                dyn.bottomModeLabel = "ABC"
                dyn.bottomModeToggle = SpecialKey.MODE_ALPHA
                dyn.leftEdgeLabel = "{&="
                dyn.leftEdgeToggle = SpecialKey.MODE_SYM
                // Always the comma and period keys: where they are when turned off on the letters (#119).
                dyn.symbolPage = true

                dyn.buildInto(container, spec, activeLetterRows())
            }
            Mode.SYM -> {
                val spec = KeyboardLoader.load(this, R.xml.symbols)

                // В SYM: нижний левый — "ABC", слева в последней строке — "123" (вернуться на NUM)
                dyn.bottomModeLabel = "ABC"
                dyn.bottomModeToggle = SpecialKey.MODE_ALPHA
                dyn.leftEdgeLabel = "123"
                dyn.leftEdgeToggle = SpecialKey.MODE_NUM
                dyn.symbolPage = true

                dyn.buildInto(container, spec, activeLetterRows())
            }
            Mode.PAD -> dyn.buildPadInto(container, KeyboardLoader.load(this, (padKind ?: PadKind.NUMBER).layout), activeLetterRows())
        }
        keepPreviewRoom()
    }

    /** The empty room above the keyboard in its window, as large as any page of this input view needed it. */
    private var previewRoomPx = 0

    /**
     * Makes the keyboard's window reach over the app as far as the previews of the top row do (#1137). The room is
     * outside the input view, which keeps its size. Android counts the keyboard from the top of its input area
     * ([onComputeInsets]): the app stays where it is, and touches in the room are the app's. It never shrinks while
     * the keyboard is shown, so that the window keeps its size from page to page.
     */
    private fun keepPreviewRoom(fullscreen: Boolean = isFullscreenMode) {
        val area = window?.window?.decorView?.findViewById<View>(android.R.id.inputArea) ?: return
        val root = inputRoot ?: return
        val strip = root.findViewById<View>(R.id.suggestion_strip)?.layoutParams?.height?.coerceAtLeast(0) ?: 0
        previewRoomPx = maxOf(previewRoomPx, dyn.previewReachPx - root.paddingTop - strip)
        // Android's full-screen text box has the whole screen for its window already.
        val room = if (fullscreen) 0 else previewRoomPx
        val place = area.layoutParams as? android.view.ViewGroup.MarginLayoutParams ?: return
        if (place.topMargin == room) return
        place.topMargin = room
        area.layoutParams = place
    }

    override fun onConfigureWindow(win: android.view.Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        keepPreviewRoom(isFullscreen)
    }

    /** Resolve the letters at the current width even when the field opens directly on a pad. */
    private fun activeLetterRows(): Int {
        // Only large keys with digits can exceed the standard page height. A wide window may still fall back.
        if (!dyn.style.largeKeysLayout || !dyn.style.largeNumberRow) return KeyboardSize.LETTER_PAGE_KEY_ROWS
        val lang = languages.getOrNull(currentLangIndex) ?: return KeyboardSize.LETTER_PAGE_KEY_ROWS
        return letterSpec(lang.spec).rows.size
    }

    /**
     * Fits the rows of keys to the window's height (#263, [KeyboardSize.windowFit]): in a short window
     * (a phone turned sideways, split screen) they get shorter, so the keyboard leaves the app about
     * half of it. Worked out again at every build from the current configuration: a turn of the screen
     * or a new window size makes the system build the input view again (onCreateInputView).
     *
     * The window is the input method's own, which spans the display area it is attached to: in split
     * screen that is still the whole display, not the app's half (the system attaches the keyboard to
     * the app only for a full-screen app). [KeyboardWindow] gives that area, to the settings' photo
     * frame too. No API tells the keyboard the app window's bounds. Held upright, split screen
     * keeps the keys' height and the system's split layout moves the app above the keyboard; on a
     * turned phone the display itself is short, so the rows get shorter there.
     *
     * Around the keys: the paddings, the toolbar row and the case frame ([KeyboardSize.aroundPagePx]).
     * The photo frame in the settings measures the keys with the same fit, so it shows the part of a
     * photo the keyboard shows.
     */
    private fun fitRowsToWindow() {
        val window = KeyboardWindow.area(this)
        dyn.rowFit = KeyboardSize.windowFit(dyn.style, resources.displayMetrics.density, window.rowsPx)
        dyn.usualRowFit = KeyboardSize.usualRowFit(dyn.style, resources.displayMetrics.density, window.rowsPx)
    }

    // ------------------------------------------------------------------ resizing by the grabber (#25)

    /** The height the grabber's drag started from; null while no drag is under way. */
    private var resizeFromPct: Int? = null

    /** The rows' fit when the drag started: the drag maps to a height with it, so the mapping holds still. */
    private var resizeFit = 1f

    /**
     * The grabber is dragged [dyPx] from where it went down (up negative): the keys are built again at the
     * height the finger asks for ([KeyboardSize.heightPctAfterDrag]), each time it passes a whole percent.
     * Like Shift or 123, building the keys brings them back in place of an open panel. Nothing is saved
     * until the release ([endResize]).
     */
    private fun resizeBy(dyPx: Float) {
        val from = resizeFromPct ?: dyn.style.heightPct.also {
            resizeFromPct = it
            resizeFit = dyn.rowFit
        }
        showHeight(KeyboardSize.heightPctAfterDrag(from, dyPx, resources.displayMetrics.density, resizeFit))
    }

    /**
     * The drag ended: released after [dyPx], its height is saved as the Keyboard height setting (within
     * the slider's range); taken back by the system (null), the height it started from comes back.
     */
    private fun endResize(dyPx: Float?) {
        val from = resizeFromPct ?: return
        resizeFromPct = null
        if (dyPx == null) {
            showHeight(from)
            return
        }
        val pct = KeyboardSize.heightPctAfterDrag(from, dyPx, resources.displayMetrics.density, resizeFit)
        showHeight(pct)
        // Over the stored style, not the shown one: that has the theme as the phone's dark mode draws it (#46).
        val stored = StylePrefs.load(this)
        if (stored.heightPct != pct) StylePrefs.save(this, stored.copy(heightPct = pct))
        DebugLog.event("keyboard_resize", "from" to from, "pct" to pct)
    }

    /** Builds the keys again at [pct], unless they are at that height already. */
    private fun showHeight(pct: Int) {
        if (pct == dyn.style.heightPct) return
        dyn.style = dyn.style.copy(heightPct = pct)
        rerender()
    }

    /** The letter layout typed on, for the word-free fields of the debug log (#336); null before the first. */
    private var logLayout: WordFree.Layout? = null

    /**
     * Logs a typing event with its language and, worked out from its words while it is whole, the
     * word-free fields ([WordFree]) that stay when the log drops the words (#336).
     */
    private fun logEvent(event: String, fields: List<Pair<String, Any?>>) {
        // A word of an e-mail address was finished: the field holds one, whatever the keyboard's copy of it says now (#662, [addressNow]).
        // Not a link, "e.g." or a mention's name, which are kept as typed too ("why": "address") but hide nothing after them (#742).
        if (event == "word" && fields.any { it.first == LogMask.AD_FIELD && it.second == true }) addressInField = true
        // Worked out only when something is recorded; the name still counts as a use (DebugLog.event).
        val extra = if (DebugLog.enabled && !DebugLog.paused) WordFree.extra(event, fields.toMap(), logLayout) else emptyList()
        DebugLog.event(event, *(unseen.shown(event, fields, session.began) + extra).toTypedArray(), "lang" to currentLangCode())
    }

    /**
     * One key; its reads of the text around the cursor share one read (#345), and it waits for the editor
     * no longer than [readLimit] lets it (#782).
     */
    private fun handleKeyEvent(ev: DynamicKeyboardView.KeyEvent) =
        readLimit.during(readKind(ev)) { cursorText.during { handleKey(ev) } }

    private fun handleKey(ev: DynamicKeyboardView.KeyEvent) {
        if (translateTyping && typeIntoTranslate(ev)) return
        if (styleSearching && typeIntoStyleSearch(ev)) return
        val ic = connection ?: return
        doubleSpaceEnded = false
        // An at sign typed after a local part: an address begins here (#662, [addressNow]); after white space, a mention (#742).
        if (ev.text?.singleOrNull()?.let(AddressToken::isAt) == true && tokenLocal) {
            tokenInAddress = true
            if (expected.state == null) addressInField = true
        }
        peekAddress(ev)
        keyTiming.measure(KeyTiming.Phase.LOG) {
            // A letter key's row (#336): where it sits, for the log without letters.
            val row = if (DebugLog.enabled && mode == Mode.ALPHA) ev.text?.let { logLayout?.row(it) } else null
            val fields = keyLogFields(ev, mode.name, row, hidesKey(ev), dyn.largeKeysShown, dyn.stretchedRowsShown)
            DebugLog.event("key", *fields.toTypedArray())
        }
        countKey(ev)
        // What the key tells of the token is noted once the key is handled (#742): the word a Space or Enter ends is logged while
        // the key is handled, still as part of the token, so in an editor that gives no text the last word of an address is hidden.
        try {
            typeKey(ic, ev)
        } finally {
            noteKeyToken(ev)
        }
    }

    /** Where the letter keys are now, for the counts of My typing (#1179); null before the first page. */
    private var touchPlace: TouchPlace? = null

    /**
     * Whether this field counts for My typing (#1179): only where the keyboard learns and logs, so never in a password, e-mail, web
     * address or private field, in incognito, with learning off, in dictated text, or in an address typed in any other field.
     */
    private fun countsHere(): Boolean =
        session.learningEnabled && !fieldHadIncognito && !fieldDictated && !tokenInAddress && !session.wordInEmail

    /** Counts the key for My typing (#1179): in memory, a few lookups; the files are written when the keyboard hides. */
    private fun countKey(ev: DynamicKeyboardView.KeyEvent) {
        if (ev.special == SpecialKey.SHIFT) return
        val place = touchPlace
        if (place == null || mode != Mode.ALPHA || !countsHere()) return typingCounts.pause()
        when (ev.special) {
            null -> {
                val letter = ev.text?.let { Casing.of(place.lang).lower(it) }?.singleOrNull()?.takeIf(Char::isLetter)
                val touch = ev.touch
                if (letter == null || touch == null) typingCounts.pause()
                else typingCounts.press(place, letter, touch, ev.upAt ?: SystemClock.uptimeMillis())
            }
            SpecialKey.SPACE -> typingCounts.space(place)
            SpecialKey.DELETE -> typingCounts.delete(SystemClock.uptimeMillis())
            else -> typingCounts.pause()
        }
    }

    /** What the key [ev] does in the field, once it is logged ([handleKey]). */
    private fun typeKey(ic: InputConnection, ev: DynamicKeyboardView.KeyEvent) {
        // A key that types or deletes ends the offer of a just-inserted emoji or a just-made swap (#288).
        val edits = ev.special == null || ev.special in EDIT_KEYS
        // Any key but Shift ends the candidates for the word the cursor was put in (#385).
        if (ev.special != SpecialKey.SHIFT) cursorWord = null
        if (edits) {
            emojiJustInserted = false
            justSwapped = false
        }
        // The next key ends an offer still being worked out after Space (#982).
        val lettersOfKey = lettersAsked
        if (ev.special != SpecialKey.SHIFT) lettersAsked = null
        if (readLimit.plain && typePlain(ic, ev)) return
        when (ev.special) {
            SpecialKey.SHIFT -> Unit
            SpecialKey.LANG,
            SpecialKey.LANG_NEXT -> handleLang(+1)
            SpecialKey.LANG_PREV -> handleLang(-1)
            SpecialKey.SPACE -> {
                val ended = lettersOfKey?.takeIf { it.word == session.currentWord }
                if (!doubleSpacePeriod(ic)) sessionEdit(ic) { dropLostWord(ic); session.onSpace(ev.touch) }
                if (ended != null) offerLettersAfterSpace(ended)
                stepEnds() // a word ends: its undo step closes here (#367)
            }
            SpecialKey.HALF_SPACE -> Unit // its tap comes as text, like a letter's (#1291)
            SpecialKey.CURSOR_LEFT -> moveCursor(ic, KeyEvent.KEYCODE_DPAD_LEFT)
            SpecialKey.CURSOR_RIGHT -> moveCursor(ic, KeyEvent.KEYCODE_DPAD_RIGHT)
            SpecialKey.CURSOR_UP -> moveCursor(ic, KeyEvent.KEYCODE_DPAD_UP)
            SpecialKey.CURSOR_DOWN -> moveCursor(ic, KeyEvent.KEYCODE_DPAD_DOWN)
            SpecialKey.DELETE_WORD -> deleteSlid(ic, ev.count, sentences = false)
            SpecialKey.DELETE_SENTENCE -> deleteSlid(ic, ev.count, sentences = true)
            SpecialKey.SELECT_WORDS -> selectSlid(ic, ev.count, sentences = false)
            SpecialKey.SELECT_SENTENCES -> selectSlid(ic, ev.count, sentences = true)
            SpecialKey.DELETE -> deleteBack(ic)
            SpecialKey.DELETE_FORWARD -> deleteForward(ic)
            SpecialKey.DELETE_WORD_FORWARD -> deleteUnitForward(ic, sentence = false)
            SpecialKey.DELETE_SENTENCE_FORWARD -> deleteUnitForward(ic, sentence = true)
            SpecialKey.ENTER -> {
                lastSpaceAt = 0L
                // Enter may send the message and clear the field: read the final text first. The word must
                // still be before the cursor: else Enter goes in place of a selection still to be reported (#821).
                sessionEdit(ic) { dropLostWord(ic); session.onEnter(splits = !enterRunsAction()) { takeFieldSnapshot(); sendEnter(ic) } }
                stepEnds() // a line ends: its undo step closes here (#367)
            }

            // Новые спецклавиши режимов
            SpecialKey.MODE_NUM -> { mode = Mode.NUM; rerender() }
            SpecialKey.MODE_SYM -> { mode = Mode.SYM; rerender() }
            SpecialKey.MODE_ALPHA -> { mode = Mode.ALPHA; rerender() }
            SpecialKey.MODE_PAD -> { mode = Mode.PAD; rerender() }
            SpecialKey.EMOJI -> keyTiming.measure(KeyTiming.Phase.DRAW) { openEmoji() }

            null -> {
                val out = ev.text ?: return
                lastSpaceAt = 0L
                if (mode == Mode.ALPHA && !languageNoted && isWordPart(out)) { languageNoted = true; rememberLanguage() }
                if (isWordPart(out)) lateCheckBeforeWord(ic)
                sessionEdit(ic) {
                    dropLostWord(ic)
                    if (isWordPart(out)) session.onLetter(out, ev.touch, ev.autoCapital) else session.onSeparator(out)
                }
            }
        }
        // With no word being typed the strip is not refreshed by the session: an emoticon just finished
        // (":)"), or one just deleted or typed on, is seen here (#288).
        // Nor are the candidates for the word the cursor was put in, which any key ends (#385).
        if ((edits || cursorWordShown) && session.currentWord.isEmpty()) showSuggestions("")
        if (ev.special != SpecialKey.SHIFT) keyTiming.measure(KeyTiming.Phase.DRAW) { updateAutoCaps() }
        if (edits) checkAfterKey(ev)
    }

    /**
     * A key while the editor is not read, after it stopped answering in time (#782, [ReadLimit.plain]):
     * typed exactly as pressed, as in a field with no correction. The word being typed is left as it is
     * and teaches nothing: whether it is still where the keyboard put it cannot be checked. Letters,
     * marks, Space, Delete and Enter; false for the other keys, which go their usual way (their reads give
     * null, and they change nothing by what they did not read).
     */
    private fun typePlain(ic: InputConnection, ev: DynamicKeyboardView.KeyEvent): Boolean {
        val text = ev.text
        val typesText = ev.special == null && text != null
        if (!typesText && ev.special !in PLAIN_KEYS) return false
        lastSpaceAt = 0L
        session.reset(dropped = true)
        wordSure()
        when (ev.special) {
            SpecialKey.SPACE -> { ic.commitText(" ", 1); stepEnds() }
            SpecialKey.DELETE -> { selectionFresh = false; sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
            SpecialKey.ENTER -> { sendEnter(ic); stepEnds() }
            else -> ic.commitText(text, 1)
        }
        showSuggestions("")
        return true
    }

    // ------------------------------------------------------------------ the text check (#126)

    /** The spelling and punctuation check; made at the first key that edits. */
    private var textCheck: TextCheckController? = null

    /**
     * A key typed or deleted text: the text check runs after it, soon when it ended a sentence or a
     * few words, else after a pause. Only a timer is set here: nothing is read or checked per key.
     */
    private fun checkAfterKey(ev: DynamicKeyboardView.KeyEvent) {
        val key = when (ev.special) {
            SpecialKey.SPACE -> TextCheckController.Key.WORD_END
            SpecialKey.ENTER -> TextCheckController.Key.SENTENCE_END
            null -> if (ev.text?.lastOrNull()?.let { it in SENTENCE_ENDS } == true) TextCheckController.Key.SENTENCE_END else TextCheckController.Key.TYPED
            else -> TextCheckController.Key.TYPED
        }
        val check = textCheck ?: TextCheckController(this, TextCheckHost(), ::rulePack).also { textCheck = it }
        check.keyHandled(key)
    }

    /** The text check's rules for [lang] (#126): the rules of every language with the language's own. Runs on the check's thread. */
    private fun rulePack(lang: String): RulePack =
        assets.open(RulePack.COMMON).bufferedReader(Charsets.UTF_8).let { RulePack.load(it, languageSource(lang)) }

    /** Where the files of [lang] are read from: its installed pack or the app (#965). */
    private fun languageSource(lang: String): LanguageSource =
        LanguageSources.source(assets, LanguagePacks.store(this).installed(), lang)

    private fun <T : Any> languageCache(read: (lang: String, source: LanguageSource) -> T) =
        LanguageCache({ LanguagePacks.store(this).installed() }, { lang -> BuiltInLanguages.source(assets, lang) }, read)

    private inner class TextCheckHost : TextCheckController.Host {
        private val shared = StyleHost()
        override val inputConnection get() = connection // marks the tracked cursor stale (#188)
        override val selStart get() = sureSelStart
        override val selEnd get() = sureSelEnd
        override val reportedSelection get() = this@LlmKeyboardService.reportedSelection

        /** The setting is on, and the field is one typed with correction (not a password, address or number). */
        override fun checkAllowed(): Boolean {
            val info = currentInputEditorInfo ?: return false
            return typingPrefs.textCheck == TextCheckMode.SUGGEST && allowsCorrection(info) && !translateTyping && !styleSearching
        }

        override fun language() = currentLangCode()

        /** As Shift does (updateAutoCaps): the user's setting, and a field that starts sentences with a capital. */
        override fun capitals(): Boolean {
            val info = currentInputEditorInfo ?: return false
            if (!dyn.style.autoCaps) return false
            val modes = info.inputType and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            return (modes and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0 || (modes == 0 && allowsCorrection(info))
        }

        override fun composingNotOurs() = this@LlmKeyboardService.composingNotOurs

        override fun finishWord() = shared.finishWord()

        override fun showChip(text: String?, description: String?) {
            toolbar?.showCheck(text, description)
        }

        override fun openList(rows: List<HoldPopup.Row>): Boolean = toolbar?.openCheckList(rows) == true

        override fun dismissList() {
            toolbar?.dismissCheckList()
        }
    }

    /**
     * Before a key types on the word being typed, or ends it: the word must still be right before the
     * cursor, as the key reads it (#392). The app may have taken it since the keyboard last heard from
     * the editor: its Send button sent the message and emptied the field, and its report of that
     * ([onUpdateSelection]) is still on its way. The key's edit would put the whole word back, as
     * setComposingText or commitText of it goes in at the cursor once the editor has no composing text.
     * So the word is left as it is and the key starts afresh, as that report would have it; a tap
     * elsewhere still on its way is found the same, and the key types where the cursor went.
     *
     * Only where the key reads the text before the cursor anyway (with correction on, the session reads
     * it for every letter, Space and punctuation): the read is made before the edit instead of after
     * it, and serves the key's readers after it too ([CursorText.composingFound]), so no read is added (#345).
     * True when the word was not there and was left: the cursor is not where the keyboard thought.
     */
    private fun dropLostWord(ic: InputConnection): Boolean {
        val word = session.currentWord
        if (word.isEmpty() || !session.correctionEnabled) return false
        val before = ic.getTextBeforeCursor(word.length, 0)
        if (before == null) {
            dropUnchecked()
            return false
        }
        if (before.endsWith(word)) {
            cursorText.composingFound(word.length)
            return false
        }
        DebugLog.event("word_lost", "len" to word.length)
        session.reset()
        // The cursor is not where the last report put it: what goes by the selection reads it (#821).
        selectionFresh = false
        return true
    }

    /**
     * A check of the word being typed got no answer because the editor stopped answering in time (#782):
     * the app may have taken the word or the cursor moved, so the key does not type on it. The word is
     * left as it is and teaches nothing, and the key starts afresh where the cursor is. An editor that
     * simply gives nothing keeps the word, as before.
     */
    private fun dropUnchecked() {
        if (!readLimit.refusing || session.currentWord.isEmpty()) return
        session.reset(dropped = true)
        wordSure()
    }

    /**
     * A report let the word being typed pass (#763): one of the keyboard's own edits, not showing the
     * word composing at the cursor. Late, as reports come while the phone is busy, or of an editor that
     * tells the composing text in a second report, or never. But a tap the editor reported just as one
     * of them looks the same, so the word is checked against the field ([settleWord]) before a key types
     * on it, and after [SETTLE_MS] if no key comes: a move is let pass that long at most, and nothing is
     * written meanwhile.
     */
    private var wordUnsettled = false

    private val settleRunnable = Runnable {
        val ic = connection ?: return@Runnable
        // As for a report: what the check sends (finishing a word the user moved away from) is not a key's.
        handlingReport = true
        try {
            readLimit.during(SETTLE_KIND) {
                cursorText.during {
                    settleWord(ic, mark = false)
                    settleSelection(ic)
                }
            }
        } finally {
            handlingReport = false
        }
    }

    private fun wordUnsure() {
        wordUnsettled = true
        scheduleSettle()
    }

    /** The check after a pause ([settleRunnable]), [SETTLE_MS] after the last report let pass. */
    private fun scheduleSettle() {
        mainHandler.removeCallbacks(settleRunnable)
        mainHandler.postDelayed(settleRunnable, SETTLE_MS)
    }

    /**
     * After a late report, at the pause's check (#763): the selection read from the editor
     * ([knowSelection]). Not where the keyboard's edits left it ([expected]), it was moved by the user
     * or the app: the word being typed is left as it is, as for a report of the move.
     */
    private fun settleSelection(ic: InputConnection) {
        if (!selectionUnsure || !knowSelection(ic)) return
        val known = expected.state ?: return
        if (selStart == known.selStart && selEnd == known.selEnd) return
        cursorMovedUnreported(ic, keyComing = false, sure = true)
    }

    /**
     * The user or the app moved the cursor, found by a check, not a report (#763): the word being typed
     * is left as it is and teaches nothing, the selection is read where it went, and the next key reads
     * the field first. Found at a pause (no [keyComing]), the word at the cursor gets its candidates.
     */
    private fun cursorMovedUnreported(ic: InputConnection, keyComing: Boolean, sure: Boolean) {
        val word = session.currentWord
        if (word.isNotEmpty()) {
            DebugLog.event("word_moved", "len" to word.length, "open" to expected.openStates, "how" to "check")
            session.reset(dropped = true)
        }
        // Surely moved (not merely a field not known): nothing typed before is undone or merged after it.
        if (sure && session.hasPendingEdit) session.onCursorMoved()
        selectionUnsure = true
        if (!knowSelection(ic)) return
        if (historyAllowed) readOwed = true
        if (!keyComing && noteCursorWord(true, selStart, selEnd)) showSuggestions(session.currentWord)
    }

    /**
     * Whether [typed] is still the word being typed once a word a report let pass is checked against
     * the field ([settleWord]): an edit that replaces it (a pick, the strip's emoji or phrase) is made
     * only then, never at a cursor the user moved (#763).
     */
    private fun stillTyping(ic: InputConnection, typed: String): Boolean {
        settleWord(ic, mark = true)
        return session.currentWord == typed
    }

    private fun wordSure() {
        if (!wordUnsettled) return
        wordUnsettled = false
        mainHandler.removeCallbacks(settleRunnable)
    }

    /**
     * After a report let the word being typed pass ([wordUnsettled]): the word must be right before the
     * cursor, and the cursor where the keyboard's edits left it ([expected]), as the editor says right
     * now. Then, with [mark] (a key is about to type on it), the word is marked composing again where
     * it is: an editor that dropped its composing text (a tap right at the word's end) would otherwise
     * get the next letter's whole word put in at the cursor. Otherwise the user or the app moved the
     * cursor: the word is left as it is, as for a report of the move, and the key types where the cursor
     * went. When that cannot be told (the field not known, an editor that does not say where its cursor
     * is), the word is left too: a missed correction, never a letter in the wrong place.
     */
    private fun settleWord(ic: InputConnection, mark: Boolean) {
        if (!wordUnsettled) return tapInFlight(ic, mark)
        val word = session.currentWord
        if (word.isEmpty()) return wordSure()
        // Where the keyboard's edits left the cursor: also with the text not known, from where a pick-up read it (#858).
        val cursor = expected.cursor?.takeIf { it >= word.length }
        val reported = if (cursor != null) reportedCursor(ic) else null
        val inPlace = cursor != null && reported == cursor &&
            ic.getTextBeforeCursor(word.length, 0)?.toString() == word
        if (inPlace && cursor != null) {
            // The editor said where its cursor is: where the keyboard's edits left it.
            selStart = cursor
            selEnd = cursor
            selectionUnsure = false
        }
        if (inPlace && !mark) return // checked: the key to come marks it
        if (inPlace && cursor != null && ic.setComposingRegion(cursor - word.length, cursor)) {
            // The cursor was found at the region's end: the text this key read stays good (#345).
            cursorText.composingBefore(word.length)
            return wordSure()
        }
        wordSure()
        cursorMovedUnreported(ic, keyComing = mark, sure = reported != null && reported != cursor)
    }

    /**
     * No report let the word pass, but some of the keyboard's own edits are still to be reported
     * ([ExpectedField.openStates]): a tap's report would come only after theirs (#763). Before a key types
     * on the word, the editor's cursor is read; found elsewhere, the word is left as for a report of the
     * move, and the key types where the cursor went. Found in place with the word before it, the word is
     * marked composing again, as [settleWord] does: a tap right at its end may have dropped the composing
     * text. Only a cursor surely elsewhere counts as a move: a field not known, or an editor that does not
     * say where its cursor is, leaves the word as before.
     *
     * With every report of the keyboard's edits in, a tap's may still be on its way all the same (#820),
     * and nothing tells the keyboard of it: an editor that ends its composing text on a tap (web views,
     * likely) took the key's edit of the whole word for an insert at the cursor ("one twoxtwoxq"). The
     * same check is made then, but only when a tap can have come between this key and the last one
     * ([tapCouldHappen]) and only where the keyboard's edits left the word composing: one look after a
     * pause (the cursor, and the text before it where the cursor is the word's end), none in a run of
     * quick keys. The region is marked only where the look finds the word: an app that changed the text
     * meanwhile (offsets moved, a field that formats what is typed) never has it laid over other text.
     */
    private fun tapInFlight(ic: InputConnection, keyComing: Boolean) {
        val word = session.currentWord
        if (!keyComing || word.isEmpty()) return
        // Every report in: only a check after a pause, which leaves the word as before when it gets no answer.
        val afterPause = expected.openStates == 0
        // Where the keyboard's edits left the word: the end of the text they left composing, known to the
        // letter, also when a read in the pause (the history's) found the cursor elsewhere already, a tap
        // whose report is still to come; that read moves the expected state to the tap. With reports
        // outstanding and no such text, the expected cursor. After a pause, nothing is checked without it.
        val composingEnd = expected.composing?.takeIf { (start, end) -> end - start == word.length }?.second
        val cursor = if (afterPause) {
            composingEnd ?: return
        } else {
            composingEnd ?: expected.state?.takeIf { it.selStart == it.selEnd && it.selEnd >= word.length }?.selEnd ?: return
        }
        if (afterPause && !tapCouldHappen()) return
        val reported = reportedCursor(ic)
        if (reported == null) {
            if (!afterPause) dropUnchecked()
            return
        }
        if (reported != cursor) return cursorMovedUnreported(ic, keyComing = true, sure = true)
        if (ic.getTextBeforeCursor(word.length, 0)?.toString() == word && ic.setComposingRegion(cursor - word.length, cursor)) {
            cursorText.composingBefore(word.length)
            return
        }
        // The text before the cursor went unread (#782): the word may no longer be composing, and the
        // next letter would put the whole word in again. It is left as it is. After a pause, with no
        // report outstanding, the key goes on as it would without the check: a slow editor's one read
        // let through is the check's, and the key's own edit (a pick) is still made.
        if (!afterPause) dropUnchecked()
    }

    /**
     * At least [TAP_GAP_MS] passed since the last key or edit of the keyboard (#820): time for a finger
     * to leave the keys, tap the text and come back. Measured from the time the key already took
     * ([keyStartedAt]) and the times of the keys and edits before it, no clock read more; outside a key
     * (a pick on the strip, the corrector come late), the clock is read once. Checked once for a pause:
     * a second look in the same key or pick (a pick that then edits through [sessionEdit]) reads nothing.
     */
    private fun tapCouldHappen(): Boolean {
        val now = if (keyStartedAt >= 0) keyStartedAt else SystemClock.uptimeMillis()
        if (now - maxOf(lastKeyEndedAt, expected.lastSentAt, tapCheckedAt) < TAP_GAP_MS) return false
        tapCheckedAt = now
        return true
    }

    /** When [tapCouldHappen] last let a check through (uptime). */
    private var tapCheckedAt = Long.MIN_VALUE / 2

    private fun rerender() {
        keyTiming.measure(KeyTiming.Phase.DRAW) {
            // Building the keys replaces the emoji or the Translate & style panel; typing for Translate goes on.
            // Keys are also built for reasons nobody asked for (the app gave the field another action, the size,
            // the look): that ends no dictation (#1222). What the user asks for leaves its panel first.
            val keepVoice = voiceOpen && voiceGoesOn
            leavePanels(keepTyping = true)
            val container = inputRoot?.findViewById<LinearLayout>(R.id.keyboard_container) ?: return
            renderCurrentLayout(container)
            if (keepVoice) voicePanel?.let { showInPlaceOfKeys(it) }
        }
    }

    /**
     * The languages as the settings have them now (#476). The one on screen stays when it is still on; else
     * one that was typed on its page (#981), else the first one. True when the keys on screen are another language's or layout's, so they
     * need building again.
     */
    private fun reloadLanguages(): Boolean {
        val stored = keyboardLanguages.stored()
        if (stored == languagesStored) return false
        languagesStored = stored
        val before = languages.getOrNull(currentLangIndex)
        val pages = keyboardLanguages.pages()
        val now = before?.all.orEmpty().firstNotNullOfOrNull { was -> pageOf(was.id, pages) } ?: 0
        // While the language is still the one the words were typed in (#1003).
        if (pages[now] != before) session.reset()
        val wordsChanged = correctors.packsChanged()
        forgetLanguageFiles()
        languages = pages
        currentLangIndex = now
        if (languages[currentLangIndex] == before) {
            keepLanguagesReady()
            // The same keys with other words: only the words are loaded again.
            if (wordsChanged) requestCorrector()
            return false
        }
        requestCorrector()
        return true
    }

    /** The small files of the languages may be other ones now (a pack came, changed or went, #965): what was read of the old ones is let go. */
    private fun forgetLanguageFiles() {
        phrases.clear()
        emojiHints.clear()
        emojiSearches.clear()
        textCheck?.forgetRules()
    }

    private fun switchLang(step: Int) {
        if (languages.isEmpty()) return
        leaveVoicePanel()
        val before = currentLangCode()
        val next = wrapIndex(currentLangIndex + step)
        // The word being typed stays open and is checked in its own language when it ends (#964).
        session.languageSwitched(before, languages[next].id, correctors::loaded)
        currentLangIndex = next
        rememberLanguage()
        // При смене языка остаёмся в текущем режиме ALPHA/NUM/SYM; если ALPHA — меняется язык.
        rerender()
        requestCorrector()
        if (session.currentWord.isNotEmpty()) showSuggestions(session.currentWord)
    }

    // ------------------------------------------------------------------ language per app (#147)

    private val appLanguages by lazy { AppLanguages.of(this) }

    /** A letter was typed in this field: its language is noted once, so an app typed in without a switch is remembered too. */
    private var languageNoted = false

    /** The language on screen is in use: remember it for this app, except in private fields and in incognito. */
    private fun rememberLanguage() {
        val info = currentInputEditorInfo ?: return
        if (!rememberAllowed(info)) return
        appLanguages.remember(info.packageName, currentLangCode())
    }

    /**
     * A new field: switch to the language it should open in (see [StartLanguage]). True when the
     * language changed, so the keys need building again.
     */
    private fun applyStartLanguage(info: EditorInfo): Boolean {
        val code = appLanguages.startLanguage(
            typingPrefs.startLanguage, typingPrefs.fixedLanguage, info.packageName, languages.flatMap { page -> page.all.map { it.id } },
        ) ?: return false
        val index = pageOf(code)
        if (index == null || index == currentLangIndex) return false
        session.reset()
        currentLangIndex = index
        requestCorrector()
        return true
    }

    // ------------------------------------------------------------------ автокоррекция

    /** Language id of the active letter layout ("en", "ru", "he"; [KeyboardLanguage.id]). */
    private fun currentLangCode(): String =
        languages.getOrNull(currentLangIndex)?.id.orEmpty()

    private fun currentCorrector(): Corrector? = correctors.get(currentLangCode())

    /**
     * The language's corrector finished loading after [ms] (#285): the log says how long, and the words
     * finished meanwhile are checked now ([checkLateWords]). While the editor has yet to report the
     * cursor after the last key, they are checked once that report comes ([lateCheckDue]).
     */
    private fun correctorLoaded(lang: String, loaded: Corrector?, ms: Long) {
        // spare: another language stays loaded for a quick switch back; ready: how many are loaded now (#976); heapMb: the heap's limit (#625).
        logEvent("corrector_ready", listOf(
            "ms" to ms, "found" to (loaded != null), "spare" to correctors.hasSpare, "ready" to correctors.readyCount, "heapMb" to correctors.heapLimitMb,
        ))
        // No corrector (#698) because its dictionary could not be read, as when the APK's own file is
        // damaged: typing goes on without corrections; the user is told once per keyboard start, not at
        // every field. A build that ran out of memory or failed otherwise is tried again, untold.
        if (CorrectionsNotice.shouldTell(toldNoCorrections, lang, loaded != null, correctors.failure(lang))) {
            val name = Locale.forLanguageTag(lang).displayLanguage.replaceFirstChar { it.titlecase() }.ifEmpty { lang }
            // A pack's own word list is mended by a new download, the app's by a new install.
            val text = if (lang in KeyboardLanguage.BUNDLED_IDS) R.string.corrections_unavailable else R.string.corrections_unavailable_pack
            Toast.makeText(this, getString(text, name), Toast.LENGTH_LONG).show()
        }
        learner.onLoaded(lang, loaded) // before the late check, whose words come after those already left
        if (awaitingCursor) lateCheckDue = true else checkLateWords()
        showSuggestions(session.currentWord)
    }

    /** The corrector came while the editor had yet to report the cursor: the late check runs after that report. */
    private var lateCheckDue = false

    /**
     * The corrector came after a word was finished, its report still on the way, and the next word
     * begins (#772): the late check runs now, before the letter, if the editor's cursor, read once, is
     * where the keyboard's edits left it. Once the next word is open, the check waits for that word to
     * be finished, and by then the words it was for may be too far back to change. One read, before
     * the letter: a tap may have come since any earlier one.
     */
    private fun lateCheckBeforeWord(ic: InputConnection) {
        if (!lateCheckDue || session.currentWord.isNotEmpty()) return
        val known = expected.state?.takeIf { it.selStart == it.selEnd } ?: return
        if (reportedCursor(ic) != known.selEnd) return
        lateCheckDue = false
        checkLateWords() // the letter's own edit shows the strip next
    }

    /** The languages already told that they type without corrections (#698, [CorrectionsNotice]). */
    private val toldNoCorrections = HashSet<String>()

    /** Checks the words finished while the corrector loaded (AutocorrectSession.onCorrectorReady). True when the text changed. */
    private fun checkLateWords(): Boolean {
        val ic = connection ?: return false
        // A panel works on the text it read when it opened: nothing changes under it (#1003).
        if (panelReadText()) {
            lateCheckDue = true
            return false
        }
        ic.beginBatchEdit()
        // Its fixes go before the word being typed: one a report let pass is checked against the field first (#763).
        val moved = try { settleWord(ic, mark = true); session.onCorrectorReady() } finally { ic.endBatchEdit(); bindCorrection() } ?: return false
        // Our own edit: the cursor update it brings is not the user moving the cursor. A correction that
        // kept the length left the cursor where it was, and editors report only a change, so no update
        // may come: the next one would be the user's own move, which must still end the correction's undo.
        if (moved != 0) awaitingCursor = true
        return true
    }

    /** Fix & style, Translate or Draw me is open, or its line is being typed: it has read the field's text. */
    private fun panelReadText(): Boolean =
        styleOpen || styleSearching || translateOpen || translateTyping || artOpen && artTool == Tool.DRAW_ME

    /** The late check that waited for a panel to close (#1003); with a report still to come, that runs it. */
    private val lateCheckAfterPanel = Runnable {
        if (destroyed || !lateCheckDue || awaitingCursor) return@Runnable
        lateCheckDue = false
        if (checkLateWords()) showSuggestions(session.currentWord)
    }

    private val typingPrefs by lazy { TypingPrefs(this) }

    /** Reads the typing settings, which may have changed in the settings app since the last field. */
    private fun applyTypingPrefs() {
        val strength = typingPrefs.autocorrect
        session.autoCorrectEnabled = strength != AutocorrectStrength.OFF
        session.autoSpace = typingPrefs.autoSpace
        emojiSuggestionsOn = typingPrefs.emojiSuggestions
        emoticonsOn = typingPrefs.emoticons
        correctors.configure(strength.boldness, typingPrefs.personalSuggestions, typingPrefs.capitalizeNames, typingPrefs.offerRudeWords)
        reloadDictionaryIfChanged()
    }

    /** The settings changed the saved words: drop what the keyboard holds and read them again. */
    private fun reloadDictionaryIfChanged() {
        if (correctors.reloadIfChanged(typingPrefs.dictionaryChangedAt)) {
            learner.finish(null, stays = true) // the words journaled so far belong to what was just removed
            learner.forgetWaiting()
            requestCorrector()
        }
    }

    /**
     * The dictionary page (same process) changed the saved words: reload now, so a deleted word is
     * not suggested even in a field that stays open (the page's own search field).
     */
    private val dictionaryPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == TypingPrefs.KEY_DICTIONARY_CHANGED_AT && !destroyed) reloadDictionaryIfChanged()
    }

    private fun requestCorrector() {
        val lang = languages.getOrNull(currentLangIndex) ?: return
        val standard = lang.spec
        val code = currentLangCode()
        // A word in another alphabet is not picked up into this one (#245).
        session.script = ScriptNormalizer.mainScript(standard.letterRows.flatMap { row -> row.keys.map { it.label } })
        useLetterKeys(code, standard, letterSpec(standard))
        keepLanguagesReady()
        // So the main thread never reads the files.
        suggestionWorker.executeOrDrop { emojiHintsFor(code); phrasesFor(code) }
    }

    /** The other languages that are on are loaded when typing pauses (#976), the one the next swipe brings first. */
    private fun keepLanguagesReady() {
        correctors.keepReady(KeyboardLanguage.readyOrder(languages, currentLangIndex)) { id ->
            languages.firstOrNull { it.types(id) }?.let { letterKeys(it.spec, letterSpec(it.spec)) }
        }
    }

    /** The letter page as drawn from its layout file's [standard] page ([DynamicKeyboardView.letterPage], #387). */
    private fun letterSpec(standard: KeyboardSpec): KeyboardSpec = dyn.letterPage(standard)

    /**
     * Tells the corrector of [code] where the letter keys of [shown] are: the standard page's or the
     * large keys layout's (#387), measured against [standard]'s keys, its rows as far apart as they are
     * drawn. It only moves the keys of a loaded corrector, so it is cheap on every build of the page.
     */
    private fun useLetterKeys(code: String, standard: KeyboardSpec, shown: KeyboardSpec) {
        val keys = letterKeys(standard, shown)
        wrongLetterLists.redrawn()
        correctors.wordLanguage = session.typedInLanguage
        correctors.request(code, keys)
        // Where letter keys sit as drawn, large keys included, for the word-free fields of the debug log (#336).
        logLayout = runCatching { WordFree.Layout(keys.letterRows, keys.geometry()) }.getOrNull()
        touchPlace = touchPlaceOf(code, shown, keys.standardKeysAcross)
    }

    /** The place the presses on [shown], the letter page of [code], count in (#1179): the one there is while nothing of it changed. */
    private fun touchPlaceOf(code: String, shown: KeyboardSpec, across: Int?): TouchPlace {
        val area = KeyboardWindow.area(this)
        val place = TouchPlace(
            lang = code,
            layout = languages.firstOrNull { it.id == code }?.layout.orEmpty(),
            rows = shown.letterRows.map { row -> row.keys.mapNotNull { it.label.singleOrNull()?.lowercaseChar() }.joinToString("") }.filter { it.isNotEmpty() },
            cased = shown.cased,
            tablet = area.tablet,
            sideways = area.widthPx > area.heightPx,
            keys = when {
                shown.largeKeys -> TouchPlace.Keys.LARGE
                abs(dyn.rowStretch(shown) - 1.0) > 0.01 -> TouchPlace.Keys.STRETCHED
                else -> TouchPlace.Keys.STANDARD
            },
            standardAcross = across,
        )
        return touchPlace?.takeIf { it == place } ?: place
    }

    /** Where the letter keys of [shown] are, a page drawn from its layout file's [standard] page. */
    private fun letterKeys(standard: KeyboardSpec, shown: KeyboardSpec): CorrectorRepository.Keys {
        val across = if (shown.largeKeys) standard.letterRows.maxOf { it.keys.size } else null
        // Key positions follow the page as drawn: without Shift where letters have no case (#297).
        return CorrectorRepository.Keys(shown.letterRows.map { row -> row.keys.map { it.label } }, shown.cased, across, dyn.rowStretch(shown), dyn.tabletKeys(shown))
    }


    // ------------------------------------------------------------------ phrase suggestions (#140)

    /** Phrase lists per language (its source's phrases, #476), loaded on first use. */
    private val phrases = languageCache { lang, source ->
        try {
            source.open(LanguageEntry.PHRASES)?.use { Phrases.load(it, Casing.of(lang)) } ?: Phrases.EMPTY
        } catch (e: Exception) { // whatever is wrong with a pack's file, typing goes on
            android.util.Log.w(TAG, "cannot read the phrase list of $lang", e)
            Phrases.EMPTY
        }
    }

    private fun phrasesFor(lang: String): Phrases = phrases[lang]

    /**
     * The words of the sentence before [word], the word being typed, read from the editor (see
     * [Phrases.wordsBefore]); null when they cannot be told.
     */
    private fun wordsBeforeTyped(word: String): List<String>? {
        val want = Phrases.CONTEXT_CHARS + word.length
        val before = connection?.getTextBeforeCursor(want, 0)?.toString() ?: return null
        if (!before.endsWith(word)) return null
        return Phrases.wordsBefore(before.dropLast(word.length), cutOff = before.length >= want)
    }

    // ------------------------------------------------------------------ emoji suggestions (#42)

    /** Emoji lists per language (its source's emoji words, #476), loaded on first use. */
    private val emojiHints = languageCache { lang, source ->
        try {
            source.open(LanguageEntry.EMOJI)?.use { EmojiHints.load(it) } ?: EmojiHints.EMPTY
        } catch (e: Exception) { // whatever is wrong with a pack's file, typing goes on
            android.util.Log.w(TAG, "cannot read the emoji list of $lang", e)
            EmojiHints.EMPTY
        }
    }

    /** The user's switch (Settings > Autocorrect > Emoji suggestions), read with the other typing settings. */
    private var emojiSuggestionsOn = true

    private fun emojiHintsFor(lang: String): EmojiHints = emojiHints[lang]

    /** The emoji to offer for [word] in [lang], or null when the switch is off or none fits. */
    private fun emojiFor(lang: String, word: String?): String? =
        if (!emojiSuggestionsOn || word.isNullOrEmpty()) null else emojiHintsFor(lang).lookup(word).firstOrNull()

    /** Every emoji of the list, for code search; written and read on [suggestionWorker] only. */
    @Volatile private var searchCatalog: List<Emoji>? = null

    /** Code search (":rose") per language: the emoji list's names plus that language's emoji words. */
    private val emojiSearches = languageCache { lang, _ -> EmojiSearch(searchCatalog.orEmpty(), emojiHintsFor(lang)) }

    /** Runs on [suggestionWorker]. Built once per language, after the emoji list is read. */
    private fun emojiSearchFor(lang: String): EmojiSearch {
        if (searchCatalog == null) return EmojiSearch(emptyList(), emojiHintsFor(lang)) // not read yet: not kept
        return emojiSearches[lang]
    }

    /**
     * The word being typed is an emoji code (":rose"): the strip offers the emoji found for it
     * instead of spellings. Nothing while the code is too short or emoji suggestions are off.
     */
    private fun showEmojiCode(code: String, generation: Int) {
        val s = strip ?: return
        loggedStrip = null
        if (!emojiSuggestionsOn || code.length < EmojiSearch.MIN_QUERY) {
            s.show(emptyList())
            return
        }
        val lang = currentLangCode()
        suggestionWorker.executeOrDrop {
            if (suggestionGeneration.get() != generation) return@executeOrDrop
            val found = emojiSearchFor(lang).find(code, emojiPrefs.recent)
            mainHandler.post {
                if (suggestionGeneration.get() == generation) renderEmojiCode(code, found)
            }
        }
    }

    /** The best emoji in the middle slot, where the strip's first choice always is; each in the user's skin tone. */
    private fun renderEmojiCode(code: String, found: List<Emoji>) {
        val items = found.map { SuggestionStripView.Item(emojiPrefs.toned(it), emoji = true) }
        val empty = SuggestionStripView.Item("", "")
        val shown = if (items.isEmpty()) emptyList() else listOf(items.getOrNull(1) ?: empty, items[0], items.getOrNull(2) ?: empty)
        strip?.show(shown)
        suggestionsWord = code
        logStrip(code, shown.map { it.text }, auto = null, phrase = null)
    }

    /**
     * The word right before the cursor when exactly one space follows it ("кот |"), or null. A word
     * that may be cut off at the start of what was read is not trusted.
     */
    private fun wordBeforeSpace(): String? {
        val before = connection?.getTextBeforeCursor(WORD_LOOKBACK, 0)?.toString() ?: return null
        if (!before.endsWith(" ") || before.endsWith("  ")) return null
        val text = before.dropLast(1)
        val start = text.indexOfLast { !AutocorrectSession.isWordChar(it) } + 1
        if (start == 0 && before.length >= WORD_LOOKBACK) return null
        // An emoji code left as typed (":rose ") is not a word to add an emoji after.
        if (EmojiSearch.codeBefore(text, fieldStart = before.length < WORD_LOOKBACK) != null) return null
        return text.substring(start).takeIf { it.isNotEmpty() }
    }

    /**
     * The emoji chip for the toolbar: the word just finished by a space has one, no panel is open,
     * and nothing is selected (the emoji would replace the selection instead of following the word).
     */
    private fun emojiAfterSpace(): String? {
        // Not while editing (#28) either: the arrows stop after spaces all the time.
        if (!session.correctionEnabled || session.currentWord.isNotEmpty() || emojiOpen || styleOpen || styleSearching || translateOpen || translateTyping || toolsOpen || editOpen || voiceOpen) return null
        if (!knowSelection() || selStart != selEnd) return null
        return emojiFor(currentLangCode(), wordBeforeSpace())
    }

    /** The strip's emoji was tapped while a word is typed: the emoji takes the word's place. As a pick ([onSuggestionPicked]). */
    private fun replaceWordWithEmoji(emoji: String) = readLimit.during(PICK_KIND) { if (!readLimit.plain) emojiForWord(emoji) }

    private fun emojiForWord(emoji: String) {
        val ic = connection ?: return
        val typed = session.currentWord
        // Only for the word the strip was computed for; letters typed since would be lost.
        if (typed.isEmpty() || suggestionsWord != typed || !stillTyping(ic, typed)) return
        DebugLog.event("emoji", *unseen.shown("emoji", listOf("typed" to typed, "emoji" to emoji), session.began).toTypedArray(), "lang" to currentLangCode())
        lastSpaceAt = 0L
        markEmojiInserted() // its text form may be offered right after (#288)
        sessionEdit(ic) { session.replaceWord(emoji) }
    }

    /** The toolbar's emoji was tapped after a space: the emoji goes after the word, then a space. */
    private fun addEmojiAfterWord(emoji: String) = readLimit.during(EMOJI_KIND) { emojiAfterWord(emoji) }

    private fun emojiAfterWord(emoji: String) {
        // The chip may be older than the text: add it only while the word it was offered for still ends there.
        // The selection is asked from the editor too: the last reported one may be older than the text.
        val selected = connection?.let(::selectionMaybe) ?: false
        if (emojiAfterSpace() != emoji || selected) {
            toolbar?.showEmoji(null)
            return
        }
        DebugLog.event("emoji_after", "emoji" to emoji, "lang" to currentLangCode())
        toolbar?.showEmoji(null)
        commitEmoji("$emoji ")
    }

    // ------------------------------------------------------------------ emoticons and emoji (#288)

    /** The user's switch (Settings > Autocorrect > Emoticons and emoji), read with the other typing settings. */
    private var emoticonsOn = true

    /** What the strip offers now; null when it offers no swap. */
    private var swapOffer: Emoticons.Offer? = null

    /** The debug log's name for the way an offer goes. */
    private val Emoticons.Offer.direction: String get() = if (toEmoji) TO_EMOJI else TO_TEXT

    /**
     * The keyboard just put an emoji in (the emoji panel, the strip, a paste): its text form may be
     * offered while the cursor stays right after it. Any key ends it.
     */
    private var emojiJustInserted = false

    /** A swap was just tapped: its result is not offered back until the next key. */
    private var justSwapped = false

    /**
     * The swap to offer for the text before the cursor ([word]: the word being typed): the emoticon it
     * ends with, or, right after the keyboard put an emoji in, that emoji's text forms. Never with the
     * switch off, in fields without suggestions, or while a panel other than emoji or clipboard is open.
     */
    private fun swapOfferFor(word: String): Emoticons.Offer? {
        if (!emoticonsOn || !session.correctionEnabled || justSwapped) return null
        if (styleOpen || styleSearching || translateOpen || translateTyping || toolsOpen || editOpen || artOpen || voiceOpen) return null
        if (selectionFresh && selStart != selEnd) return null
        val before = connection?.getTextBeforeCursor(Emoticons.READ_BEFORE, 0) ?: return null
        return Emoticons.offerFor(before, fieldStart = before.length < Emoticons.READ_BEFORE, emojiJustPut = emojiJustInserted && word.isEmpty())
    }

    /**
     * Debug mode: a new offer is logged once, with `taken` false, and the emoticon only: the one typed,
     * or the best text form offered for an emoji. The tap logs it taken (see [AutocorrectSession.swap]).
     */
    private fun noteSwapOffer(offer: Emoticons.Offer?) {
        if (offer != null && offer != swapOffer) {
            val emoticon = if (offer.toEmoji) offer.original else offer.choices.first()
            DebugLog.event("emoticon", "emoticon" to emoticon, "direction" to offer.direction, "taken" to false)
        }
        swapOffer = offer
        if (offer == null) emojiJustInserted = false
    }

    /** The best choice in the middle slot, where the strip's first choice always is. */
    private fun renderSwapOffer(word: String, offer: Emoticons.Offer) {
        val items = offer.choices.map { SuggestionStripView.Item(it, label = offer.labelOf(it), replaces = offer.original) }
        val empty = SuggestionStripView.Item("", "")
        val shown = listOf(items.getOrNull(1) ?: empty, items[0], items.getOrNull(2) ?: empty)
        strip?.show(shown)
        suggestionsWord = word
        logStrip(word, shown.map { it.text }, auto = null, phrase = null)
    }

    /** The keyboard put an emoji (or text that may end with one) in: offer its text form (#288). */
    private fun emojiInserted() {
        markEmojiInserted()
        showSuggestions(session.currentWord)
    }

    /** An emoji goes in now: its text form may be offered, also right after a swap (the emoji panel sends no keys). */
    private fun markEmojiInserted() {
        emojiJustInserted = true
        justSwapped = false
    }

    /** A choice of the swap offer was tapped: it takes the place of the emoticon or emoji. */
    private fun pickSwap(item: SuggestionStripView.Item) {
        val offer = swapOffer?.takeIf { it.original == item.replaces } ?: return
        val ic = connection ?: return
        lastSpaceAt = 0L
        val toEmoji = offer.toEmoji
        val event = listOf<Pair<String, Any?>>("emoticon" to (if (toEmoji) offer.original else item.text), "direction" to offer.direction)
        // Set first: the swap refreshes the strip, which must not offer the result back.
        justSwapped = true
        emojiJustInserted = false
        swapOffer = null
        var swapped = false
        // An emoji goes in with a space after it, as the strip's other emoji do; a text form as it is.
        val replacement = if (toEmoji) "${item.text} " else item.text
        sessionEdit(ic) { swapped = session.swap(offer.original, replacement, offer.trailing, event) }
        if (!swapped) {
            justSwapped = false
            showSuggestions(session.currentWord)
            return
        }
        if (toEmoji) emojiPrefs.use(item.text)
    }

    private fun isWordPart(text: String): Boolean =
        text.isNotEmpty() && text.all { it == '-' || AutocorrectSession.isWordChar(it) }

    /** Password, e-mail, URL, number and "no suggestions" fields are typed exactly as pressed. */
    private fun allowsCorrection(info: EditorInfo): Boolean = FieldPrivacy.allowsCorrection(info.inputType)

    /** Suggestions are computed off the main thread; only the newest request is shown. */
    private fun showSuggestions(word: String) {
        keyTiming.measure(KeyTiming.Phase.SUGGEST) { requestSuggestions(word) }
    }

    private fun requestSuggestions(word: String) {
        val generation = suggestionGeneration.incrementAndGet()
        suggestionsWord = null // the visible suggestions are for an older word until the new ones arrive
        endsWith = null
        val endsNext = endKeyDown
        endKeyDown = false
        if (word.isNotEmpty()) lettersAsked = null
        val cursorWordWasShown = cursorWordShown
        cursorWordShown = false
        val s = strip ?: return
        val offer = swapOfferFor(word)
        noteSwapOffer(offer)
        // The toolbar shows the suggestions only while there is a word to suggest for, or an emoticon
        // or emoji to swap (#288), also over the emoji and clipboard panels it was put in from.
        val panelOpen = styleOpen || styleSearching || translateOpen || translateTyping || toolsOpen || editOpen || artOpen || voiceOpen ||
            (offer == null && (emojiOpen || clipOpen))
        // Or once candidates come for the word the cursor was put in (#385): see [renderCursorWord].
        val atCursor = cursorWord?.takeIf { word.isEmpty() && offer == null && !panelOpen && !emojiOpen && !clipOpen && !artOpen }
        // Candidates already shown for it stay in view while they are worked out again.
        val keepCursorWord = atCursor != null && cursorWordWasShown
        // A fix for the word before the last one (#495), right after that word is finished.
        val recheck = session.recheckOffered?.takeIf { word.isEmpty() && offer == null && !panelOpen && !emojiOpen && !clipOpen && !artOpen }
        recheckShown = false
        toolbar?.setTyping(!(panelOpen || !session.correctionEnabled || (word.isEmpty() && offer == null && !keepCursorWord && recheck == null)))
        // A word typed before a language switch gets the suggestions of its own language (#964).
        val typedIn = session.typedInLanguage?.takeIf { word.isNotEmpty() }
        val corrector = if (!session.correctionEnabled) null else if (typedIn != null) session.corrector() else currentCorrector()
        s.showEmoji(null)
        toolbar?.showEmoji(if (word.isEmpty()) emojiAfterSpace() else null)
        val code = if (session.correctionEnabled && word.isNotEmpty() && !panelOpen) session.emojiCode else null
        when {
            !session.correctionEnabled -> { s.show(emptyList()); loggedStrip = null }
            offer != null -> renderSwapOffer(word, offer)
            // A word left open under a panel (#940): the toolbar covers the strip, so nothing is read or worked
            // out for it. Closing the panel asks again.
            panelOpen && word.isNotEmpty() -> { s.show(emptyList()); loggedStrip = null }
            code != null -> showEmojiCode(code, generation)
            corrector == null && correctors.isLoading(currentLangCode()) -> {
                s.showStatus(getString(R.string.dictionary_loading))
                loggedStrip = null
            }
            atCursor != null && corrector != null -> showCursorWord(atCursor, corrector, generation)
            recheck != null -> renderRecheckOffer(recheck.first, recheck.second, session.offeredLetters)
            corrector == null || word.isEmpty() -> { s.show(emptyList()); loggedStrip = null }
            else -> {
                // Read the editor on the main thread.
                val before = session.wordBefore()
                val context = before.word
                val wordsBefore = wordsBeforeTyped(word)
                // The same touches Space will use, so the middle suggestion is what Space commits.
                val touches = session.currentTouches()
                val autoCapital = session.autoCapital
                val ownCapital = session.ownCapital
                val elided = session.elided
                // What Space checks: "shооt" typed across a language switch as "shoot" (#245).
                val checked = session.unmixed(word)
                // A dictated word was not typed on any letters (#947).
                val reading = session.reading(before)
                // Its emoji and phrases are of the language of the last words too (#980).
                val lang = typedIn ?: reading?.lead?.lang ?: currentLangCode()
                // As Space asks it, so Space finds the answer worked out already.
                fun ask() = reading?.correct(checked, touches, autoCapital, ownCapital)?.result
                    ?: corrector.correct(checked, context, touches, autoCapital, before.cue, ownCapital, before.said)
                endsWith = reading?.lead?.corrector ?: corrector
                val asked = if (session.wordStandsAlone && !session.madeFromDictated) languages.getOrNull(currentLangIndex)?.let { wrongLetterLists.asked(it, languages) } else null
                val letters = asked?.let {
                    LettersAsked(word, it, corrector, touches) { ask() }
                }
                lettersAsked = letters
                suggestionWorker.executeOrDrop {
                    if (suggestionGeneration.get() != generation) return@executeOrDrop
                    val result = if (elided != null) corrector.correctBehind(elided, checked, touches, autoCapital, ownCapital)
                        else ask()
                    val emoji = emojiFor(lang, word)
                    // The user's own phrases first (those with a Never suggest word already left out, so a
                    // shipped one can stand in), then the shipped list; never a phrase with one of the
                    // user's Never suggest words (#45).
                    val leading = reading?.lead?.corrector ?: corrector
                    val phrase = wordsBefore?.let { Phrases.complete(listOf(leading.learnedPhrases(), phrasesFor(lang)), it, word, leading.casing) }
                        ?.takeUnless { corrector.blocked.hits(it, leading.casing) }
                    val meant = letters?.meant(result)
                    mainHandler.post {
                        if (suggestionGeneration.get() == generation) renderSuggestions(word, result, emoji, phrase, meant)
                    }
                }
                if (endsNext) searchAhead()
            }
        }
    }

    /** The corrector that will read the word being typed when it ends ([prepareWordEnd]); null with no such word, so it is not kept. */
    private var endsWith: Corrector? = null

    /**
     * A finger went down on a key (#1177): when the key ends the word (Space and Enter, null, or a mark), the searches for
     * a word that a space cut in two start on the suggestions' thread, before the finger is lifted and the key comes.
     * Once for each word, not for each letter: they cost as much as the word's own search.
     */
    private fun prepareWordEnd(text: String?) {
        if (text != null && isWordPart(text)) return
        endKeyDown = true
        searchAhead()
    }

    private fun searchAhead() {
        val searches = session.mergesAhead(endsWith ?: return) ?: return
        val generation = suggestionGeneration.get()
        suggestionWorker.executeOrDrop { searches { suggestionGeneration.get() == generation } }
    }

    /**
     * A finger went down on the key that ends the word, and the key has not come yet. With two thumbs the word's last letter
     * may still be under the other one: it comes when lifted, and the searches then start again, once, for the whole word.
     */
    private var endKeyDown = false

    /** The strip shows the fix offered for the word before the last one ([AutocorrectSession.recheckOffered]). */
    private var recheckShown = false

    /**
     * The fix offered for [earlier], the word before the last one (#495): [fix] in the middle slot, shown
     * as the change it makes; a tap puts it in ([pickRecheck]). The session logged the offer. Or the last word
     * itself, typed on the wrong letters and meant in the language [letters] (#982).
     */
    private fun renderRecheckOffer(earlier: String, fix: String, letters: String?) {
        val empty = SuggestionStripView.Item("", "")
        val item = SuggestionStripView.Item(
            fix, label = recheckOfferLabel(earlier, fix), fixes = earlier, letters = letters,
            description = getString(if (letters != null) R.string.wrong_letters_description else R.string.recheck_offer_description, earlier, fix),
        )
        strip?.showEmoji(null)
        strip?.show(listOf(empty, item, empty))
        suggestionsWord = ""
        recheckShown = true
        loggedStrip = null
    }

    /** The fix offered for the word before the last one was tapped: it takes that word's place (#495). */
    private fun pickRecheck() {
        val ic = connection ?: return
        lastSpaceAt = 0L
        // Read live: text selected since the last selection report would be replaced by the fix too, so the
        // cursor has moved and the offer is gone (the session checks it again, for its own callers).
        if (selectionMaybe(ic)) {
            session.onCursorMoved()
            showSuggestions(session.currentWord)
            return
        }
        val typed = session.recheckOffered?.first.orEmpty()
        val letters = session.offeredLetters
        var taken = false
        sessionEdit(ic) { taken = session.takeRecheckOffer() }
        if (taken && letters != null) changeLetters(letters, typed)
        showSuggestions(session.currentWord)
    }

    /**
     * Middle slot = what space will commit; highlighted when that is a correction. A [phrase] the
     * word starts takes the right slot, or the word [meant] when it was typed on the wrong letters (#908).
     */
    private fun renderSuggestions(word: String, result: Corrector.Result, emoji: String?, phrase: String?, meant: WrongLetters.Offer?) {
        strip?.showEmoji(emoji)
        // What Space commits, so tapping the middle slot does too: "user_paris" stays without capitals (#370).
        val auto = session.correctionOnSpace(result)
        // Space commits the word in one alphabet when it was typed in two (#245).
        val onSpace = auto ?: result.typed
        val others = result.suggestions.map { it.text }.filter { it != onSpace && it != word }.iterator()
        val empty = SuggestionStripView.Item("", "")
        fun nextWord() = if (others.hasNext()) SuggestionStripView.Item(others.next()) else empty
        val left = if (auto != null) {
            SuggestionStripView.Item(word, label = "\u00AB$word\u00BB")
        } else {
            nextWord()
        }
        val right = meant?.let {
            SuggestionStripView.Item(it.text, letters = it.lang, description = getString(R.string.wrong_letters_description, word, it.text))
        } ?: phrase?.let { SuggestionStripView.Item(it, phrase = true) } ?: nextWord()
        val middle = SuggestionStripView.Item(onSpace, highlighted = auto != null)
        // Space's choice leads the strip (#511). Keep the other slots (including a phrase),
        // then the remaining results in the order the corrector supplied them.
        val ranked = buildList {
            add(middle)
            add(left)
            add(right)
            while (others.hasNext()) add(nextWord())
        }
        strip?.show(listOf(left, middle, right), ranked)
        suggestionsWord = word
        logStrip(word, listOf(left.text, middle.text, right.text), auto, phrase)
    }

    /**
     * The strip's words as last logged, so a redraw of the same list is not logged again (#189).
     * Forgotten whenever the strip is cleared, so the same list shown again later is logged again.
     */
    private var loggedStrip: List<String>? = null

    /** Debug mode: what the strip shows for [word], left to right, and what Space takes ([auto]). */
    private fun logStrip(word: String, shown: List<String>, auto: String?, phrase: String?) {
        // Remember only lists really written: not while logging is off or paused (private fields).
        if (!DebugLog.enabled || DebugLog.paused || shown == loggedStrip) return
        loggedStrip = shown
        // The word on its way to a Never suggest word (#45) as stars, and with it every suggestion that
        // would tell what it is: a start of a word of the list, a word that begins with one ("damned"),
        // or a completion of what was typed ("damage" for "dam").
        val hidden = DebugLog.hidden
        val typingBlocked = !hidden.isEmpty && hidden.startsWord(word)
        val typed = if (typingBlocked) BlockedWords.key(word) else ""
        fun tells(text: String) = hidden.startsWord(text) || hidden.beginsWithWord(text) || BlockedWords.key(text).startsWith(typed)
        fun logged(text: String?): String? = if (typingBlocked && !text.isNullOrEmpty() && tells(text)) "*".repeat(text.length) else text
        val words = listOf("word" to logged(word), "shown" to shown.map(::logged), "auto" to logged(auto), "phrase" to logged(phrase))
        DebugLog.event(
            "suggest",
            *unseen.shown("suggest", words, session.began).toTypedArray(),
            "fragment" to session.continuesText,
            "lang" to currentLangCode(),
        )
    }

    // ------------------------------------------------------------------ the word at the cursor (#385)

    /** Candidates for [found], the word the cursor was put in: checked off the main thread, as a typed word is. */
    private fun showCursorWord(found: CursorWord, corrector: Corrector, generation: Int) {
        val before = listOfNotNull(found.context?.takeIf { it != BigramModel.START })
        val reading = session.reading(AutocorrectSession.WordBefore(found.context, found.context, words = before, sentence = before), chosen = false)
        suggestionWorker.execute {
            if (suggestionGeneration.get() != generation) return@execute
            val result = reading?.correct(found.checked)?.result ?: corrector.correct(found.checked, found.context)
            mainHandler.post {
                if (suggestionGeneration.get() == generation && cursorWord === found) renderCursorWord(found, result)
            }
        }
    }

    /**
     * The strip shows [found]'s candidates ([CursorWord.offer]) laid out as for a typed word, and the
     * toolbar shows the strip; with nothing better than the word, the toolbar stays as it is.
     */
    private fun renderCursorWord(found: CursorWord, result: Corrector.Result) {
        val s = strip ?: return
        val offer = found.offer(result, session.autoCorrectEnabled)
        if (offer == null) {
            s.show(emptyList())
            toolbar?.setTyping(false)
            loggedStrip = null
            return
        }
        val items = offer.texts.mapIndexed { i, text ->
            when {
                text == null -> SuggestionStripView.Item("", "")
                // The word itself next to a correction keeps it, quoted as a typed word is.
                text == found.word && offer.corrected -> SuggestionStripView.Item(text, label = "«$text»", atCursor = true)
                else -> SuggestionStripView.Item(text, highlighted = i == 1 && offer.corrected, atCursor = true)
            }
        }
        s.showEmoji(null)
        toolbar?.showEmoji(null)
        val extra = offer.extra.map { SuggestionStripView.Item(it, atCursor = true) }
        s.show(items, listOf(items[1], items[0], items[2]) + extra)
        toolbar?.setTyping(true)
        suggestionsWord = ""
        cursorWordShown = true
        loggedStrip = null
        if (found != loggedCursorWord) {
            loggedCursorWord = found
            // The words as the `suggest` event has them; DumpScrubber keeps only where the cursor was and lengths (#336).
            logEvent("cursor_word", listOf(
                "word" to found.word, "context" to found.context, "shown" to offer.texts.map { it.orEmpty() }, "corrected" to offer.corrected,
                "at" to found.at, "len" to found.word.length,
            ))
        }
    }

    /**
     * A candidate for the word the cursor was put in was tapped: it takes the place of the whole word,
     * the cursor right after it, in one batch (one Undo step, #367), and it is learned as a picked
     * suggestion is; the word it replaced is not. The word itself keeps it as it is. Nothing changes
     * when the text around the cursor is no longer what the candidates were for.
     */
    private fun pickAtCursor(item: SuggestionStripView.Item) {
        val found = cursorWord ?: return
        val ic = connection ?: return
        cursorWord = null
        // Read live: text selected since the last selection report means no word at the cursor now.
        val now = findCursorWord(live = true)
        if (now?.word != found.word || now.before != found.before) {
            showSuggestions(session.currentWord)
            return
        }
        if (item.text == found.word) {
            logEvent("cursor_pick", listOf("typed" to found.word, "picked" to item.text, "len" to found.word.length, "at" to found.at))
            showSuggestions(session.currentWord)
            return
        }
        // "n": the word's number, which the learner's events about it carry too (AutocorrectSession.takeWordId).
        val id = session.takeWordId()
        logEvent("cursor_pick", listOf(
            "typed" to found.word, "picked" to item.text, "len" to found.word.length, "at" to found.at, "n" to id,
            "skipped" to FinalEditLearner.pickSkipped(found.word, item.text),
        ))
        lastSpaceAt = 0L
        session.onCursorMoved() // nothing typed before the cursor is undone or merged after this
        // A short form picked where the word has its period already: no second one ("кв. 7", #795).
        val written = if (now.periodAfter && item.text.endsWith('.')) item.text.dropLast(1) else item.text
        val cursorAfter = if (knowSelection(ic)) selStart - found.before + written.length else -1
        // What stands behind the word may make it a piece of a name ("zorbx-7"), which teaches no word and no fix (#1229).
        val behind = ic.getTextAfterCursor(CursorWord.READ_AFTER, 0)?.toString().orEmpty().drop(now.after)
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(found.before, found.after)
            ic.commitText(written, 1)
        } finally {
            ic.endBatchEdit()
        }
        // The report this brings, if any, is of the cursor after the pick; any other is the user's.
        pickedCursor = cursorAfter
        // Off in private fields and incognito: the learner then journals nothing (applyLearning). The pick
        // takes the replaced word's place in the journal, which follows the text's order; what it teaches
        // is the part the corrector checks ("cna" -> "can" for "can't"), as typing learns it. A contraction
        // typed in this message is journaled as that part alone, so its entry is found by it.
        val inName = CodeToken.holds(now.textBefore + written + behind, now.textBefore.length until now.textBefore.length + written.length)
        learner.onReplaced(
            CommittedWord(found.word, item.text, corrected = false, touches = null, picked = true, id = id,
                autoPick = item.highlighted, startOfSentence = found.context == com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START, inName = inName),
            now.textBefore, now.fieldStart,
            fix = found.learnedPick(item.text), head = found.headPick(item.text, id)?.copy(inName = inName),
        )
        showSuggestions(session.currentWord)
    }

    /**
     * A tap on the strip: waits for the editor no longer than [readLimit] lets it (#782). While the editor
     * is not read ([ReadLimit.plain]) the strip shows nothing to pick, so a tap on what it showed before
     * changes nothing.
     */
    private fun onSuggestionPicked(item: SuggestionStripView.Item) =
        readLimit.during(PICK_KIND) { if (!readLimit.plain) pickSuggestion(item) }

    private fun pickSuggestion(item: SuggestionStripView.Item) {
        if (item.text.isEmpty()) return
        val typed = session.currentWord
        // A tap on suggestions computed for an older word would replace letters typed since.
        if (suggestionsWord != typed) return
        if (item.atCursor) return pickAtCursor(item)
        if (item.replaces != null) return pickSwap(item)
        if (item.fixes != null) return pickRecheck()
        // A word a report let pass is checked against the field first (#763): one the cursor left is not
        // replaced, by a word, an emoji or a phrase, and nothing is put in at the cursor instead.
        val ic = connection ?: return
        if (!stillTyping(ic, typed)) return
        if (item.emoji) {
            // The emoji takes the code's place, colon included; it counts as used, like a tap in the panel.
            lastSpaceAt = 0L
            var replaced = false
            markEmojiInserted() // its text form may be offered right after (#288)
            sessionEdit(ic) { replaced = session.replaceEmojiCode(item.text) }
            if (replaced) emojiPrefs.use(item.text) else emojiJustInserted = false
            return
        }
        if (item.phrase) {
            // Finishing a phrase is not a spelling fix: nothing is learned from it.
            DebugLog.event("phrase", *unseen.shown("phrase", listOf("typed" to typed, "phrase" to item.text), session.began).toTypedArray(), "lang" to currentLangCode())
            lastSpaceAt = 0L
            sessionEdit(ic) { session.replaceWord(item.text) }
            return
        }
        if (item.letters != null) return pickOtherLetters(ic, item.text, item.letters)
        // Choosing exactly what was typed means "this is a real word": stop correcting it, once an
        // earlier message confirmed it (#89).
        val learned = item.text == typed && session.learnTypedPick()
        // Word-free, for "Anonymous typing stats" (#336): the typed length; the edits and the slip are
        // worked out by WordFree.extra (logEvent), only when the event is recorded.
        // "n": the word's number, which the learner's events about it carry too (AutocorrectSession.takeWordId).
        val id = session.takeWordId()
        // "skipped": why the pick is learned as no fix, a name (a completion, #488).
        logEvent("pick", listOf("typed" to typed, "picked" to item.text, "len" to typed.length, "n" to id, "skipped" to FinalEditLearner.pickSkipped(typed, item.text)))
        session.pick(item.text, learned, id, automatic = item.highlighted)
    }

    /** What a word typed on the wrong letters may have been meant as (#908). */
    private val wrongLetterLists by lazy {
        WrongLetterLists(this, keysOf = { letterKeys(it.spec, letterSpec(it.spec)) }, learned = { correctors.learnedWordsOf(it) })
    }

    /**
     * What an offer for [word] is worked out from, on the suggestions' thread, and kept until the next word: Space
     * may come before the answer or after it, and the offer stays after Space (#982).
     */
    private inner class LettersAsked(
        val word: String, private val asked: WrongLetterLists.Asked, private val corrector: Corrector, private val touches: List<Touch?>,
        private val result: () -> Corrector.Result,
    ) {
        /** The answer is there: [offer], or null for none. */
        @Volatile var answered = false
            private set
        @Volatile var offer: WrongLetters.Offer? = null
            private set

        fun meant(result: Corrector.Result = result()): WrongLetters.Offer? {
            if (!answered) {
                offer = WrongLetters.offer(word, asked.here.places, wrongLetterLists.pages(asked), corrector, result, touches, asked.here.touched)
                answered = true
            }
            return offer
        }
    }

    private var lettersAsked: LettersAsked? = null

    /** Space ended [ended]: a word typed on the wrong letters is still offered, until the next key or move (#982). */
    private fun offerLettersAfterSpace(ended: LettersAsked) {
        val moves = session.cursorMoves
        fun offer(meant: WrongLetters.Offer) = session.offerOtherLetters(ended.word, meant.text, meant.lang, moves)
        // The strip is drawn at the end of the key, with the offer when it is known already.
        if (ended.answered) { ended.offer?.let(::offer); return }
        lettersAsked = ended
        suggestionWorker.executeOrDrop {
            val meant = ended.meant() ?: return@executeOrDrop
            mainHandler.post { if (lettersAsked === ended && offer(meant)) showSuggestions("") }
        }
    }

    /** The word typed on the wrong letters goes in as meant, and the letters change to [lang]'s; nothing is learned from it. */
    private fun pickOtherLetters(ic: InputConnection, text: String, lang: String) {
        if (pageOf(lang) == null) return
        lastSpaceAt = 0L
        sessionEdit(ic) { session.replaceWord(text) }
        session.askedAgain(text, lang)
        changeLetters(lang, text)
    }

    /** [word], typed on the wrong letters, is in the text as meant: the letters change to those of [lang]. */
    private fun changeLetters(lang: String, word: String) {
        val index = pageOf(lang) ?: return
        DebugLog.event("wrong_letters", "from" to currentLangCode(), "to" to lang, "len" to word.length)
        switchLang(index - currentLangIndex)
    }

    // ------------------------------------------------------------------ emoji panel

    /** Shows the emoji panel in place of the keys, at the same height. */
    private fun openEmoji() {
        if (inputRoot == null) return
        // The word being typed stays open, as under every panel (#940): closed again, it goes on.
        leavePanels()
        val panel = emojiPanel ?: EmojiPanelView(this, emojiPrefs).also { p ->
            p.onEmoji = { text -> commitEmoji(text) }
            p.onBackspace = { handleKeyEvent(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }
            p.onAbc = { closeEmoji() }
            p.feedback = { v -> tapFeedback(v) }
            p.applyTheme(dyn.style.theme, dyn.style)
            emojiGroups?.let { p.setGroups(it) }
            emojiPanel = p
        }
        // A big keyboard's emoji grow with its keys (#386).
        panel.scale = KeyboardSize.legendScale(dyn.style)
        showInPlaceOfKeys(panel)
        panel.open()
        emojiOpen = true
        markActive()
        showSuggestions(session.currentWord)
    }

    /**
     * Puts [panel] where the keys are, at their height. While the area is (or is about to be) taller for
     * the art panel (#236), its height is not the keys' height: the keys' height measured before is used.
     */
    private fun showInPlaceOfKeys(panel: View, keysPx: Int = 0) {
        val container = inputRoot?.findViewById<LinearLayout>(R.id.keyboard_container) ?: return
        val measured = container.height - container.paddingTop - container.paddingBottom
        val height = if (areaTaller && keysAreaPx > 0) keysAreaPx else measured.takeIf { it > 0 } ?: keysPx
        (panel.parent as? android.view.ViewGroup)?.removeView(panel)
        dyn.finishEntrance() // the keys leave now: no snaps or switch plate left behind the panel
        container.removeAllViews()
        dyn.drawBehindPanel(container) // the current skin's deck, which the emoji and clipboard panels show (#593)
        val fallback = (EMOJI_PANEL_DP * resources.displayMetrics.density).toInt()
        panelAreaPx = if (height > 0) height else fallback
        artTallerApplied = false
        container.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, panelAreaPx))
    }

    // ------------------------------------------------------------------ taller art panel (#236)

    /** The height of the area under the toolbar as the keys take it, as last laid out; 0 before that. */
    private var keysAreaPx = 0
    /** The height the open panel was given in place of the keys ([showInPlaceOfKeys]). */
    private var panelAreaPx = 0
    /** The art panel is set taller than the keys. */
    private var artTallerApplied = false
    /**
     * The area is taller than the keys, or will be at the next layout: its height is not the keys'
     * height until then, so [keysAreaPx] stands for it.
     */
    private var areaTaller = false

    /** Notes the keys' height each time the area is laid out without the taller art panel in it. */
    private fun watchKeysArea(container: LinearLayout) {
        container.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
            val artView = artPanel?.view
            if (artTallerApplied && artView != null && artView.parent === v) return@addOnLayoutChangeListener
            areaTaller = false
            val height = bottom - top - v.paddingTop - v.paddingBottom
            if (height > 0) keysAreaPx = height
        }
    }

    /**
     * Makes the art panel taller, so the whole keyboard takes about 70% of the screen
     * ([KeyboardSize.tallerAreaPx]), or gives it the keys' height again. The keys come back at their own
     * height when the panel closes, as they replace it.
     */
    private fun sizeArtPanel(taller: Boolean) {
        val panel = artPanel?.view ?: return
        val container = panel.parent as? LinearLayout ?: return
        val root = inputRoot ?: return
        val lp = panel.layoutParams ?: return
        val height = if (taller) {
            KeyboardSize.tallerAreaPx(panelAreaPx, resources.displayMetrics.heightPixels, aroundAreaPx(root, container))
        } else {
            panelAreaPx
        }
        artTallerApplied = height > panelAreaPx
        if (artTallerApplied) areaTaller = true
        if (lp.height == height) return
        lp.height = height
        panel.layoutParams = lp
    }

    /** What the keyboard takes besides the area under the toolbar: its paddings and the toolbar's row. */
    private fun aroundAreaPx(root: View, container: View): Int {
        val strip = root.findViewById<View>(R.id.suggestion_strip)?.layoutParams?.height?.coerceAtLeast(0) ?: 0
        return root.paddingTop + root.paddingBottom + strip + container.paddingTop + container.paddingBottom
    }

    /**
     * Marks the open panel as gone (the caller puts the keys or the other panel in its place). Typing for
     * Translate ends too, unless [keepTyping] (the keys are only being rebuilt: Shift, 123, a language).
     */
    private fun leavePanels(keepTyping: Boolean = false) {
        if (emojiOpen) {
            emojiOpen = false
            emojiPanel?.dismiss()
        }
        if (styleOpen) {
            styleOpen = false
            stylePanel?.close()
        }
        if (translateOpen) {
            translateOpen = false
            translatePanel?.close()
        }
        if (translateTyping && !keepTyping) {
            translateTyping = false
            showTranslateBar(false)
            translatePanel?.close()
        }
        if (styleSearching && !keepTyping) {
            styleSearching = false
            showInputBar(stylePanel?.inputBar, false)
            stylePanel?.close()
        }
        toolsOpen = false
        if (clipOpen) {
            clipOpen = false
            mainHandler.removeCallbacks(clipPanelExpiry)
        }
        editOpen = false
        // With [keepTyping] the keys are only built again: a dictation that goes on keeps its panel (#1222).
        if (!keepTyping || !voiceGoesOn) leaveVoicePanel()
        if (artOpen) {
            artOpen = false
            artPanel?.close()
        }
        markActive()
        // After the call that closed it: that one may open another panel, or put its result in.
        if (lateCheckDue) mainHandler.post(lateCheckAfterPanel)
    }

    /** Highlights the toolbar button of the open panel. */
    private fun markActive() {
        val tool = when {
            emojiOpen -> Tool.EMOJI
            styleOpen || styleSearching -> Tool.STYLE
            translateOpen || translateTyping -> Tool.TRANSLATE
            clipOpen -> Tool.CLIPBOARD
            editOpen -> Tool.EDIT
            voiceOpen -> Tool.VOICE
            artOpen -> artTool
            toolsOpen && toolsPanel?.showsModes == true -> Tool.KEYBOARD_MODE
            // A one-tap tool while it runs (#289): its highlighted button stops it.
            else -> quickFix?.running
        }
        toolbar?.setActive(tool, toolsOpen)
    }

    // ------------------------------------------------------------------ tools panel (#24, #80)

    /** Shows every tool as a tile in place of the keys. */
    private fun openTools() {
        if (inputRoot == null) return
        leavePanels()
        val panel = toolsPanel ?: ToolsPanelView(this).also { p ->
            p.onTool = { tool -> useTool(tool) }
            p.onPin = { tool -> pinTool(tool) }
            p.onMode = { mode -> chooseMode(mode) }
            p.onAbc = { closeTools() }
            p.feedback = { v -> tapFeedback(v) }
            p.applyTheme(dyn.style.theme, dyn.style)
            toolsPanel = p
        }
        panel.showTools()
        panel.showNote(getString(R.string.tools_how_to))
        showInPlaceOfKeys(panel)
        toolsOpen = true
        refreshToolsPanel()
        markActive()
        showSuggestions(session.currentWord)
    }

    /** The keyboard's modes (#1123) as tiles, in the tools panel. */
    private fun openModes() {
        openTools()
        val panel = toolsPanel ?: return
        panel.showModes(KeyboardModes.BUILT, layoutModes.mode)
        panel.showNote(getString(if (layoutModes.sideways) R.string.modes_for_sideways else R.string.modes_for_upright))
        markActive()
    }

    /** Back to the keys, laid out in [mode] from now on while the screen is held this way. */
    private fun chooseMode(mode: KeyboardMode) {
        DebugLog.event("keyboard_mode", "mode" to mode.name, "sideways" to layoutModes.sideways)
        layoutModes.choose(mode)
        closeTools()
    }

    private fun closeTools() {
        if (!toolsOpen) return
        rerender()
        showSuggestions(session.currentWord)
    }

    /** The tiles: every tool this field allows, with the pinned ones and the switches that are on marked. */
    private fun refreshToolsPanel() {
        val tools = Tool.entries.filter { !it.notForPasswords || aiAllowed }
        toolsPanel?.setTools(tools, pinnedTools, switchedOnTools(), pinsLeftOut().toSet())
    }

    /** The pinned tools as saved, shared with Settings' Toolbar buttons page (#24): see [PinnedTools.load]. */
    private fun savedPins(): List<Tool> = PinnedTools.load(this)

    /**
     * Restore defaults (#61), or Settings' Toolbar buttons page (#24), may have changed the pinned tools
     * since the toolbar was built.
     */
    private fun reloadPinnedTools() {
        val saved = savedPins()
        if (saved == pinnedTools) return
        pinnedTools = saved
        toolbar?.setPinned(saved)
    }

    /**
     * Pins [tool] to the bar or takes it off, and says so under the tiles. A tool pinned where this window
     * is too narrow to show it (#463) is said to stay in the tools panel, not to be on the bar.
     */
    private fun pinTool(tool: Tool) {
        val next = Tools.toggle(pinnedTools, tool)
        if (next == pinnedTools) {
            toolsPanel?.showNote(getString(R.string.tools_bar_full))
            return
        }
        pinnedTools = next
        PinnedTools.save(this, next)
        toolbar?.setPinned(next)
        val title = tool.title(this)
        val note = when {
            tool !in next -> R.string.tools_off_bar
            tool in pinsLeftOut() -> R.string.tools_pinned_left_out
            else -> R.string.tools_on_bar
        }
        toolsPanel?.showNote(getString(note, title))
        refreshToolsPanel()
    }

    /** The pinned tools the bar has no room for at this window's width (#463): they are in the tools panel. */
    private fun pinsLeftOut(): List<Tool> = toolbar?.pinsLeftOut().orEmpty()

    /**
     * A tool from the bar or the tools panel. A second tap on an open panel's button closes it. The
     * tool row closes too (#160), except for a switch (Incognito, Lens): the row stays, so its new state
     * shows. A one-tap tool (#289) keeps the row while it runs, so a second tap on it stops it.
     */
    private fun useTool(tool: Tool) {
        CrashState.lastTool = tool.name // for a crash dump (#241)
        if (tool !in Tools.SWITCHES && !tool.oneTap) toolbar?.collapse()
        // One event name per tool: the test guide (#223) counts names only, so each tool needs its own.
        DebugLog.event("tool_${tool.name.lowercase()}")
        when (tool) {
            Tool.STYLE -> if (styleOpen || styleSearching) closeStyle() else openStyle()
            Tool.TRANSLATE -> if (translateOpen || translateTyping) closeTranslate() else openTranslate()
            Tool.EMOJI -> if (emojiOpen) closeEmoji() else openEmoji()
            Tool.CLIPBOARD -> if (clipOpen) closeClipboard() else openClipboard()
            Tool.EDIT -> if (editOpen) closeEdit() else openEdit()
            Tool.VOICE -> if (voiceOpen) closeVoice() else openVoice()
            Tool.SETTINGS -> openSettings()
            Tool.LANGUAGE -> {
                // Back to the keys (switchLang rebuilds them, closing any panel), in the next language.
                switchLang(1)
                showSuggestions(session.currentWord)
            }
            Tool.ONE_HANDED -> {
                // Back to the keys, at the new width.
                leaveVoicePanel()
                layoutModes.toggleOneHanded()
                rerender()
                showSuggestions(session.currentWord)
            }
            Tool.KEYBOARD_MODE -> if (toolsOpen && toolsPanel?.showsModes == true) closeTools() else openModes()
            Tool.PICTURE_ART -> if (artOpen && artTool == Tool.PICTURE_ART) dismissArt() else pickPicture()
            Tool.DRAW_ME -> if (artOpen && artTool == Tool.DRAW_ME) closeArt() else drawMe()
            Tool.INCOGNITO -> switchIncognito()
            Tool.LENS -> switchLens()
            Tool.FIX_ERRORS, Tool.PUNCTUATION -> quickFix(tool)
        }
    }

    // ------------------------------------------------------------------ one-tap fixes (#289)

    /**
     * Fix errors or Punctuation at once, on the selection or the whole field, in its own language. As
     * Fix & style, never in a password field (#303: a field that asks for no learning keeps it). Any panel
     * gives way to the keys first: the text under it is about to change.
     */
    private fun quickFix(tool: Tool) {
        val info = currentInputEditorInfo
        if (inputRoot == null || info == null || !FieldPrivacy.of(info).aiTools) return
        val fix = quickFixController()
        if (fix.running != tool && (openPanelView() != null || styleSearching || translateTyping)) {
            if (styleSearching || translateTyping) leavePanels()
            leaveVoicePanel()
            rerender()
            showSuggestions(session.currentWord)
        }
        fix.tap(tool, currentLangCode())
    }

    /** Whose notice the toolbar shows. */
    private val barNotices by lazy { BarNotices(mainHandler) { text, description -> toolbar?.showNotice(text, description) } }

    /** The one-tap tools' controller; made the first time it is needed. */
    private fun quickFixController(): QuickFixController =
        quickFix ?: QuickFixController(this, QuickFixHost()).also { quickFix = it }

    private inner class QuickFixHost : QuickFixController.Host {
        private val shared = StyleHost()
        override val inputConnection get() = connection // marks the tracked cursor stale (#188)
        override val selStart get() = sureSelStart
        override val selEnd get() = sureSelEnd
        override val reportedSelection get() = this@LlmKeyboardService.reportedSelection
        /** The panel's rule (#282): a search or address field never gets a line break. */
        override val multiLine get() = shared.multiLine
        // Ends the word; the session's reset refreshes the bar (onWordChanged → showSuggestions), so the
        // old word's suggestions go.
        override fun finishWord() = shared.finishWord()
        override fun <T> limited(block: () -> T): T = shared.limited(block)
        override fun openAiSettings() = shared.openAiSettings()
        override fun showNotice(text: String?, description: String?) = barNotices.showTools(text, description)

        override fun runningChanged(tool: Tool?) {
            // The row stayed open while the tool ran (see useTool); now that it is over it closes, and the
            // notice shows in the clipboard chip's place.
            if (tool == null) toolbar?.collapse()
            markActive()
        }

        override val remembers get() = shared.remembers
    }

    /** Report this result (#676): the keyboard makes way for the feedback form. Nothing is sent by this tap. */
    private fun reportResult(result: AiResult) {
        requestHideSelf(0)
        AiReportOpener.open(this, result)
    }

    // ------------------------------------------------------------------ picture to art (#217)

    /**
     * Opens the system photo picker through [PicturePickActivity]: a keyboard cannot get an activity's
     * result itself. The picture comes back in memory through [PictureInbox], and the art panel opens
     * when the keyboard is back in this app ([openPictureIfWaiting]).
     */
    private fun pickPicture() {
        val info = currentInputEditorInfo ?: return
        closeArt()
        closeTools()
        PictureInbox.expect(info.packageName)
        DebugLog.event("picture_art", "action" to "pick")
        val intent = Intent(this, PicturePickActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try {
            startActivity(intent)
        } catch (e: RuntimeException) { // no such activity, or the system refused to start it
            DebugLog.event("picture_art_failed", "error" to e.javaClass.simpleName)
            PictureInbox.cancel()
        }
    }

    /** A picture picked for this app is waiting: the art panel opens with it in place of the keys. */
    private fun openPictureIfWaiting(info: EditorInfo?) {
        if (info == null || inputRoot == null) return
        // Already showing it: the window was shown again right after the field started (#237).
        if (artOpen && artTool == Tool.PICTURE_ART) return
        val picture = PictureInbox.take(info.packageName, SystemClock.elapsedRealtime()) ?: return
        // Nothing is remembered for private fields, nor in incognito.
        showArtPanel(Tool.PICTURE_ART).open(picture, info.packageName, remember = rememberAllowed(info))
        showSuggestions(session.currentWord)
    }

    /**
     * "Draw me a rose" (#217): the request typed before the cursor on its line (or the selection) picks an
     * emoji, drawn as art in the art panel. Insert puts the art in place of the request. Never in a password
     * field: the tool reads the field's text, and the on-device model may pick the emoji. A field that asks
     * for no learning keeps it (#303): it runs on the phone, and nothing is remembered there.
     */
    private fun drawMe() {
        val info = currentInputEditorInfo ?: return
        if (inputRoot == null || !FieldPrivacy.of(info).aiTools) return
        // The word being typed stays open until the art goes in (#940).
        val ic = connection ?: return
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        val typed = selected.isBlank()
        val text = if (!typed) selected.takeLast(DrawMe.LOOKBACK)
        else ic.getTextBeforeCursor(DrawMe.LOOKBACK, 0)?.toString().orEmpty().substringAfterLast('\n')
        // Nothing is remembered in incognito (#36), nor in a field that asks for no learning.
        showArtPanel(Tool.DRAW_ME).draw(text, typed, info.packageName, remember = rememberAllowed(info), useModel = aiAllowed)
        showSuggestions(session.currentWord)
    }

    /** The art panel in place of the keys, for [tool]. */
    private fun showArtPanel(tool: Tool): PictureArtPanelController {
        leavePanels()
        val panel = artPanel ?: PictureArtPanelController(this, ArtHost()).also { p ->
            p.applyTheme(dyn.style.theme, dyn.style)
            artPanel = p
        }
        showInPlaceOfKeys(panel.view)
        artOpen = true
        artTool = tool
        markActive()
        return panel
    }

    /** Back to the keys (ABC, the tool again, or the keyboard hiding); the picture is dropped. */
    private fun closeArt() {
        if (!artOpen) return
        rerender()
        showSuggestions(session.currentWord)
    }

    /**
     * The user closed the art panel (ABC, Insert, or the tool again): a picture kept for a field started
     * twice (#237) must not open it again.
     */
    private fun dismissArt() {
        PictureInbox.cancel()
        closeArt()
    }

    private inner class ArtHost : PictureArtPanelController.Host {
        override val inputConnection get() = connection // marks the tracked cursor stale (#188)
        override fun finishWord() = StyleHost().finishWord()
        override fun pickPicture() = this@LlmKeyboardService.pickPicture()
        override fun emojiHint(word: String) = emojiHintsFor(currentLangCode()).lookup(word).firstOrNull()
        override fun feedback(v: View) = tapFeedback(v)
        override fun setTaller(on: Boolean) = sizeArtPanel(on)
        override fun report(result: AiResult) = reportResult(result)
        override fun close() = dismissArt()
    }

    // ------------------------------------------------------------------ clipboard panel (#22)

    /**
     * Keeps a copy in the history, when the history is on; the open panel shows it at once. On
     * Android 8 and later ([eventKey] set) a [sensitive] or too long copy is only marked as seen, so it
     * is not kept later in another field. Before Android 8 (no [eventKey]) only a copy just reported
     * ([copied]) is kept, and nothing is saved about the others ([ClipHistory.action]). Expired copies
     * leave the phone in [pruneClipStore].
     */
    private fun recordClip(text: CharSequence, copiedAt: Long, eventKey: String?, copied: Boolean, sensitive: Boolean) {
        if (!typingPrefs.clipboardHistory) return
        // A copy seen in incognito (#36) is only marked as seen, so it does not join the history later either.
        val keepable = !sensitive && text.length <= ClipHistory.MAX_CHARS &&
            Incognito.keepCopy(copiedAt, typingPrefs.incognito, typingPrefs.incognitoEndedAt)
        when (ClipHistory.action(timed = eventKey != null, copied = copied, keepable = keepable)) {
            ClipAction.NONE -> return
            ClipAction.MARK_SEEN -> {
                if (eventKey != null) ClipStore.skip(this, eventKey)
                return
            }
            ClipAction.RECORD -> if (!ClipStore.record(this, text.toString(), copiedAt, eventKey, copied)) return
        }
        pruneClipStore() // the new copy may be the next to expire
        if (clipOpen) refreshClipPanel()
    }

    /** Drops expired copies from the phone when their time is up, whether or not the panel is open. */
    private val clipStoreExpiry = Runnable { pruneClipStore() }

    /**
     * Removes the expired copies from memory and the history file, and wakes up again for the next
     * one. Runs when the keyboard starts and each time it looks at the clipboard, empty or not; the
     * keyboard service stays alive while it is the chosen keyboard, so the timer runs with the keys
     * shown or hidden.
     */
    private fun pruneClipStore() {
        mainHandler.removeCallbacks(clipStoreExpiry)
        if (destroyed || !typingPrefs.clipboardHistory) return
        val keep = typingPrefs.clipboardKeep.ms
        val now = System.currentTimeMillis()
        ClipStore.prune(this, now, keep)
        val next = ClipHistory.nextExpiry(ClipStore.items(this), keep) ?: return
        mainHandler.postDelayed(clipStoreExpiry, (next - now).coerceAtLeast(MIN_EXPIRY_DELAY_MS))
    }

    /** Takes a card off the open panel when its time is up. */
    private val clipPanelExpiry = Runnable { if (clipOpen) refreshClipPanel() }

    /** Shows the copied texts as cards in place of the keys. */
    private fun openClipboard() {
        if (inputRoot == null) return
        leavePanels()
        val panel = clipPanel ?: ClipboardPanelView(this).also { p ->
            p.onPaste = { item -> pasteFromHistory(item) }
            p.onPin = { item ->
                val now = System.currentTimeMillis()
                // The state the card goes to, not a flip, so making the change again gives the same result.
                changeClips { ClipHistory.setPin(it, item, !item.pinned, now) }
                if (item.pinned && item.image == null) {
                    clipProgress?.takeIf { it.matches(item) }?.let { rememberChip(it.copy(unpinnedAt = now)) }
                }
            }
            p.onDelete = { item ->
                changeClips { ClipHistory.delete(it, item) }
                if (clipProgress?.matches(item) == true) hideClipChip()
                toolbar?.offerPictureCopy(null)
            }
            p.onClear = {
                val cleared = ClipStore.items(this).any { !it.pinned && clipProgress?.matches(it) == true }
                ClipStore.clear(this)
                pruneClipStore()
                refreshClipPanel()
                if (cleared || pictureOfferAt != null && clipPicture == null) hideClipChip()
                toolbar?.offerPictureCopy(null)
                p.showNote(getString(R.string.clip_cleared))
            }
            p.onAbc = { closeClipboard() }
            p.feedback = { v -> tapFeedback(v) }
            p.applyTheme(dyn.style.theme, dyn.style)
            clipPanel = p
        }
        panel.showNote(clipPanelNote())
        showInPlaceOfKeys(panel)
        clipOpen = true
        refreshClipChip() // a copy made while the keyboard was away joins the history now
        refreshClipPanel()
        markActive()
        showSuggestions(session.currentWord)
    }

    /** The clipboard panel's line: how it works, or that new copies are not kept while incognito is on (#36). */
    private fun clipPanelNote(): String =
        getString(if (typingPrefs.incognito && typingPrefs.clipboardHistory) R.string.incognito_clip_note else R.string.clip_how_to)

    /**
     * Back to the keys (ABC, the toolbar button, or the keyboard hiding). [rerender] starts with
     * [leavePanels], which clears [clipOpen], cancels [clipPanelExpiry] and unmarks the button.
     */
    private fun closeClipboard() {
        if (!clipOpen) return
        rerender()
        showSuggestions(session.currentWord)
    }

    private fun changeClips(change: (List<ClipItem>) -> List<ClipItem>) {
        ClipStore.update(this, change)
        pruneClipStore() // a card just unpinned gets its expiry, even after the panel closes
        refreshClipPanel()
    }

    /** The cards: pinned ones first, then the copies that have not expired, newest first. */
    private fun refreshClipPanel() {
        mainHandler.removeCallbacks(clipPanelExpiry)
        val panel = clipPanel ?: return
        if (!typingPrefs.clipboardHistory) {
            panel.setItems(emptyList(), getString(R.string.clip_off))
            return
        }
        val keep = typingPrefs.clipboardKeep.ms
        val now = System.currentTimeMillis()
        ClipStore.prune(this, now, keep) // expired copies leave the phone, not only the panel
        val shown = ClipHistory.visible(ClipStore.items(this), now, keep)
        panel.setItems(shown, getString(R.string.clip_empty))
        // The next card to expire goes when its time is up, even if the panel is left open.
        val nextExpiry = ClipHistory.nextExpiry(shown, keep) ?: return
        mainHandler.postDelayed(clipPanelExpiry, (nextExpiry - now).coerceAtLeast(MIN_EXPIRY_DELAY_MS))
    }

    /**
     * A tap on a card pastes into the field and leaves the panel open. The newest copy shares
     * its paste count with the chip (#706).
     */
    private fun pasteFromHistory(item: ClipItem) {
        item.image?.let { return pastePicture(it) }
        val ic = connection ?: return
        endWordBeforePaste(ic, item.text)
        noteAddressText(item.text)
        if (ic.commitText(item.text, 1) && clipProgress?.matches(item) == true) countClipPaste()
        lastSpaceAt = 0L
        DebugLog.event("clip_history_paste", "chars" to item.text.length, "pinned" to item.pinned)
        afterPaste(item.text)
    }

    private fun pastePicture(image: ClipImage) {
        val info = currentInputEditorInfo ?: return
        val ic = connection ?: return
        toolbar?.offerPictureCopy(null)
        if (ClipPictures.commit(this, image, info, ic)) {
            expected.unknown()
            cursorText.unknownEdit()
            session.reset()
            lastSpaceAt = 0L
            if (image.copiedAt == clipCopiedAt) countClipPaste()
            updateAutoCaps()
        } else {
            toolbar?.offerPictureCopy {
                if (!ClipPictures.copy(this, image)) {
                    Toast.makeText(this, R.string.clip_picture_copy_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ------------------------------------------------------------------ editing panel (#28)

    /** Shows the arrows, Select, Copy, Cut, Paste, Undo and Redo in place of the keys. Select starts off. */
    private fun openEdit() {
        if (inputRoot == null) return
        leavePanels()
        val panel = editPanel ?: EditPanelView(this).also { p ->
            p.onAction = { action -> editAction(action) }
            p.onAbc = { closeEdit() }
            p.feedback = { v -> tapFeedback(v) }
            p.applyTheme(dyn.style.theme, dyn.style)
            editPanel = p
        }
        editSelecting = false
        panel.setSelecting(false)
        showInPlaceOfKeys(panel)
        editOpen = true
        markActive()
        showSuggestions(session.currentWord)
    }

    /** Back to the keys (ABC, the toolbar button, or the keyboard hiding). */
    private fun closeEdit() {
        if (!editOpen) return
        rerender()
        showSuggestions(session.currentWord)
    }

    /**
     * A button of the editing panel. The word being typed is finished first, as it stands. Copy, Cut,
     * Paste and Select all are the editor's own commands; the rest are keys (see [EditKeys]).
     */
    private fun editAction(action: EditAction) {
        val ic = connection ?: return // marks the tracked cursor stale (#188)
        ic.finishComposingText()
        session.reset()
        lastSpaceAt = 0L
        // An arrow, Backspace or a paste puts the cursor where the debug log does not know the token (#742, [addressNow]).
        tokenUnsure = true
        tokenLocal = true
        tokenInAddress = false
        val menu = EditKeys.menuFor(action)
        if (menu != null) {
            if (menu == EditMenu.PASTE) session.forgetLeftWord()
            ic.performContextMenuAction(
                when (menu) {
                    EditMenu.SELECT_ALL -> android.R.id.selectAll
                    EditMenu.COPY -> android.R.id.copy
                    EditMenu.CUT -> android.R.id.cut
                    EditMenu.PASTE -> android.R.id.paste
                }
            )
            // A paste whose text is not known (a picture) may have gone into a field the app had just
            // emptied: the history starts afresh from the read after it (#367), never keeps the sent text.
            if (menu == EditMenu.PASTE && historyAllowed && expected.state == null) historyUnsure = true
        } else {
            EditKeys.keyFor(action, editSelecting)?.let { key ->
                // Backspace is a Delete key event: checked against the text before the cursor first (#381).
                if (key.keyCode == KeyEvent.KEYCODE_DEL && key.meta == 0) checkBeforeDelete()
                sendEditKey(ic, key)
            }
        }
        editSelecting = EditKeys.selectingAfter(action, editSelecting)
        editPanel?.setSelecting(editSelecting)
    }

    /** Sends [key] with its modifiers, as the soft keyboard (see [EditKeys.strokes]). */
    private fun sendEditKey(ic: InputConnection, key: EditKey) {
        val now = SystemClock.uptimeMillis()
        for (s in EditKeys.strokes(key)) {
            ic.sendKeyEvent(
                KeyEvent(
                    now, now, if (s.down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, s.keyCode, 0, s.meta,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                )
            )
        }
    }

    // ------------------------------------------------------------------ Translate & style panel

    /** Shows the Translate & style panel (#133) in place of the keys. */
    private fun openStyle() {
        val info = currentInputEditorInfo
        if (inputRoot == null || info == null || !FieldPrivacy.of(info).aiTools) return
        leavePanels()
        val panel = stylePanel ?: StylePanelController(this, StyleHost()).also { p ->
            p.applyTheme(dyn.style.theme, dyn.style)
            stylePanel = p
        }
        showInPlaceOfKeys(panel.view)
        styleOpen = true
        markActive()
        panel.open(languages.flatMap { page -> page.all.map { it.id } })
        showSuggestions(session.currentWord)
    }

    /** Back to the keys (ABC, the toolbar button, or the keyboard hiding), from the panel or its search. */
    private fun closeStyle() {
        when {
            styleOpen -> rerender()
            styleSearching -> leavePanels()
            else -> return
        }
        showSuggestions(session.currentWord)
    }

    /**
     * The language search of the Fix & style panel (#207), or its own instruction (#328): letters, space,
     * backspace and Enter edit the line, never the field, and are not logged. False for the keys the
     * keyboard keeps handling.
     */
    private fun typeIntoStyleSearch(ev: DynamicKeyboardView.KeyEvent): Boolean {
        val panel = stylePanel ?: return false
        when (ev.special) {
            null -> ev.text?.let { panel.type(it) }
            SpecialKey.SPACE -> panel.type(" ")
            SpecialKey.DELETE -> panel.backspace()
            // A line of a few words: a sentence step of Delete takes a word there (#406, #407).
            SpecialKey.DELETE_WORD, SpecialKey.DELETE_SENTENCE -> repeat(ev.count) { panel.deleteWord() }
            SpecialKey.ENTER -> panel.doneTyping()
            // The line's cursor is always at its end: nothing to delete forward or to select.
            SpecialKey.CURSOR_LEFT, SpecialKey.CURSOR_RIGHT, SpecialKey.CURSOR_UP, SpecialKey.CURSOR_DOWN,
            SpecialKey.EMOJI, SpecialKey.DELETE_FORWARD, SpecialKey.DELETE_WORD_FORWARD,
            SpecialKey.DELETE_SENTENCE_FORWARD, SpecialKey.SELECT_WORDS, SpecialKey.SELECT_SENTENCES -> Unit
            else -> return false
        }
        if (styleSearching) updateAutoCaps()
        return true
    }

    /**
     * Back closes the Fix & style panel's open menu, or ends its search (#207), or closes the art panel's
     * open drop-down list (#236), instead of hiding the keyboard. The down is taken and tracked; the up
     * does the closing, as Android's own Back does.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount == 0) {
            val menu = when {
                toolbar?.menuShowing == true -> BackCloses.UNDO_MENU
                strip?.listShowing == true -> BackCloses.SUGGESTIONS
                (styleOpen || styleSearching) && stylePanel?.canGoBack == true -> BackCloses.STYLE_MENU
                artOpen && artPanel?.canGoBack == true -> BackCloses.ART_MENU
                else -> null
            }
            if (menu != null) {
                backCloses = menu
                event.startTracking()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val menu = backCloses
        if (keyCode == KeyEvent.KEYCODE_BACK && menu != null) {
            backCloses = null
            if (!event.isCanceled) when (menu) {
                BackCloses.UNDO_MENU -> toolbar?.dismissMenu()
                BackCloses.SUGGESTIONS -> strip?.dismissList()
                BackCloses.STYLE_MENU -> stylePanel?.back()
                BackCloses.ART_MENU -> artPanel?.back()
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    /** What the Back key's up closes, after its down was taken. */
    private enum class BackCloses { UNDO_MENU, SUGGESTIONS, STYLE_MENU, ART_MENU }

    private inner class StyleHost : StylePanelController.Host {
        override val inputConnection get() = connection
        override val selStart get() = sureSelStart
        override val selEnd get() = sureSelEnd
        override val reportedSelection get() = this@LlmKeyboardService.reportedSelection
        // Unknown field: keep the line breaks, as before #282.
        override val multiLine get() = currentInputEditorInfo?.let { RewriteEdit.isMultiLine(it.inputType, isFullscreenMode) } ?: true
        override fun finishWord() {
            connection?.finishComposingText()
            session.reset()
            lastSpaceAt = 0L
        }
        // A tap the user waits for: a tap's limit, and a cut starts no pause for the keys (#808).
        override fun <T> limited(block: () -> T): T = readLimit.duringTap(TOOL_KIND, block)
        override fun openAiSettings() {
            requestHideSelf(0)
            startActivity(
                Intent(this@LlmKeyboardService, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.AI.name)
                    // A settings screen left open elsewhere would come back on its own page, not this one.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
        override fun feedback(v: View) = tapFeedback(v)
        override fun close() = closeStyle()
        override fun report(result: AiResult) = reportResult(result)
        // The recent own instructions (#328): never in incognito, nor in a field that asks for no learning.
        override val remembers get() = rememberAllowed(currentInputEditorInfo)

        override fun startTyping() {
            // The panel gives way to the keys and keeps its state (a style may be running); the keys type
            // into its search line or its own instruction.
            styleOpen = false
            styleSearching = true
            showInputBar(stylePanel?.inputBar, true)
            rerender()
            updateAutoCaps()
        }

        override fun stopTyping() {
            val panel = stylePanel ?: return
            styleSearching = false
            showInputBar(panel.inputBar, false)
            showInPlaceOfKeys(panel.view)
            styleOpen = true
            markActive()
        }
    }

    // ------------------------------------------------------------------ Translate panel (#149)

    /** Shows the Translate panel in place of the keys; never in password fields (#303). */
    private fun openTranslate() {
        val info = currentInputEditorInfo
        if (inputRoot == null || info == null || !FieldPrivacy.of(info).aiTools) return
        leavePanels()
        val panel = translatePanel ?: TranslatePanelController(this, TranslateHost()).also { p ->
            p.applyTheme(dyn.style.theme, dyn.style)
            translatePanel = p
        }
        showInPlaceOfKeys(panel.view)
        translateOpen = true
        markActive()
        panel.open(languages.flatMap { page -> page.all.map { it.id } })
        showSuggestions(session.currentWord)
    }

    /** Back to the keys (ABC, the toolbar button, the keyboard hiding), from the panel or from typing. */
    private fun closeTranslate() {
        when {
            translateOpen -> rerender()
            translateTyping -> leavePanels()
            else -> return
        }
        showSuggestions(session.currentWord)
    }

    /** The panel's typing line, over the suggestions while Type is on. */
    private fun showTranslateBar(shown: Boolean) = showInputBar(translatePanel?.inputBar, shown)

    /** A panel's typing line ([bar]), over the suggestions while the keys type into it. */
    private fun showInputBar(bar: View?, shown: Boolean) {
        if (bar == null) return
        if (!shown) {
            bar.visibility = View.GONE
            return
        }
        val frame = inputRoot?.findViewById<FrameLayout>(R.id.suggestion_strip) ?: return
        if (bar.parent !== frame) {
            (bar.parent as? android.view.ViewGroup)?.removeView(bar)
            frame.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        bar.visibility = View.VISIBLE
        bar.bringToFront()
    }

    /**
     * Type for Translate: letters, space, backspace and Enter go into the panel's own text, never the
     * field, and are not logged. False for the keys the keyboard keeps handling (Shift, 123, languages).
     */
    private fun typeIntoTranslate(ev: DynamicKeyboardView.KeyEvent): Boolean {
        val panel = translatePanel ?: return false
        when (ev.special) {
            null -> ev.text?.let { panel.type(it) }
            SpecialKey.SPACE -> panel.type(" ")
            SpecialKey.DELETE -> panel.backspace()
            // Short text typed to translate: a sentence step of Delete takes a word there (#406, #407).
            SpecialKey.DELETE_WORD, SpecialKey.DELETE_SENTENCE -> repeat(ev.count) { panel.deleteWord() }
            SpecialKey.ENTER -> panel.doneTyping()
            // The panel's text is typed at its end: nothing to delete forward or to select.
            SpecialKey.CURSOR_LEFT, SpecialKey.CURSOR_RIGHT, SpecialKey.CURSOR_UP, SpecialKey.CURSOR_DOWN,
            SpecialKey.EMOJI, SpecialKey.DELETE_FORWARD, SpecialKey.DELETE_WORD_FORWARD,
            SpecialKey.DELETE_SENTENCE_FORWARD, SpecialKey.SELECT_WORDS, SpecialKey.SELECT_SENTENCES -> Unit
            else -> return false
        }
        updateAutoCaps()
        return true
    }

    private inner class TranslateHost : TranslatePanelController.Host {
        private val shared = StyleHost()
        override val inputConnection get() = connection // marks the tracked cursor stale (#188)
        override val selStart get() = sureSelStart
        override val selEnd get() = sureSelEnd
        override val reportedSelection get() = this@LlmKeyboardService.reportedSelection
        override fun finishWord() = shared.finishWord()
        override fun <T> limited(block: () -> T): T = shared.limited(block)
        override fun openAiSettings() = shared.openAiSettings()
        override fun feedback(v: View) = tapFeedback(v)
        override fun close() = closeTranslate()
        override fun report(result: AiResult) = reportResult(result)
        // Never in incognito, nor in a field that asks for no learning (#303).
        override val remembers get() = rememberAllowed(currentInputEditorInfo)

        override fun startTyping() {
            // The panel gives way to the keys and keeps its state; the keys type into its line.
            translateOpen = false
            translateTyping = true
            showTranslateBar(true)
            rerender()
            updateAutoCaps()
        }

        override fun stopTyping() {
            val panel = translatePanel ?: return
            translateTyping = false
            showTranslateBar(false)
            showInPlaceOfKeys(panel.view)
            translateOpen = true
            markActive()
        }
    }

    /** Back to the keys (ABC, the toolbar button, or the keyboard hiding). */
    private fun closeEmoji() {
        if (!emojiOpen) return
        rerender()
        showSuggestions(session.currentWord)
    }

    /** An emoji from the panel, or the toolbar's after a word: one key, waiting no longer than [readLimit] lets it (#782). */
    private fun commitEmoji(text: String) = readLimit.during(EMOJI_KIND) {
        val ic = connection ?: return@during
        lastSpaceAt = 0L
        // The word being typed ends here: checked first, as before Space (#940), if it is still before the cursor.
        if (session.correctionEnabled && !readLimit.plain && session.currentWord.isNotEmpty()) {
            sessionEdit(ic) { dropLostWord(ic); session.onEmoji(text) }
        } else {
            ic.finishComposingText()
            session.reset()
            ic.commitText(text, 1)
        }
        emojiInserted()
    }

    // ------------------------------------------------------------------ voice typing (#53)

    /** The phone's speech recognition, or Typegrain's own where the user chose it (#999); the tests bring their own, before the first use of [voice]. */
    internal var speechService: () -> SpeechService = {
        OwnSpeechTry.service(this, AndroidSpeechService(this), ::ownSpeechHints, ::logVoice)
    }

    /**
     * The user's own words and the dictionary of [language] for own speech recognition (#998): the words used most
     * first, and none when Personal suggestions is off. Both are read off the main thread.
     */
    private fun ownSpeechHints(language: String) = Hints(
        read = {
            val words = if (typingPrefs.personalSuggestions) correctors.learnedWordsOf(language)?.entries() else null
            words.orEmpty().sortedByDescending { it.count }.map { it.word }
        },
        casing = Casing.of(language),
        blocked = { correctors.blocked },
        isWord = { correctors.loaded(language)?.isKnown(it) ?: true },
    )

    /** Voice typing, once it was used: the field's comings and goings make none. */
    private var voiceIfUsed: VoiceTyping? = null

    /** Voice typing in this keyboard; its panel ([openVoice]) shows what it does. */
    internal val voice: VoiceTyping
        get() = voiceIfUsed ?: VoiceTyping(speechService(), MainVoiceTimer(), VoiceHost(), AndroidSpeechService::regionOf, ::logVoice)
            .also { voiceIfUsed = it }

    private val voicePrefs by lazy { VoicePrefs(this) }

    /** Voice typing is offered in the open field: in every one but a password's. */
    private val voiceOffered: Boolean get() = FieldPrivacy.of(currentInputEditorInfo).voice

    /** Shows the listening panel in place of the keys and listens at once: the tap on the microphone asked for it. */
    private fun openVoice() {
        if (inputRoot == null || !voiceOffered) return
        leavePanels()
        showInPlaceOfKeys(voicePanelView())
        voiceOpen = true
        markActive()
        showSuggestions(session.currentWord)
        // The words of the last listening are still being written: the panel shows them, and no new one begins. They
        // still go only where they were meant to.
        if (writesOn == null) voice.start()
        showVoice(voice.state)
    }

    /** The microphone above the keys (#1281), where the comma's menu has one too and the user wants it; its tap is the tile's. */
    private fun offerBarMic(bar: ToolbarView) {
        bar.onVoice = if (dyn.onVoice != null && typingPrefs.micAboveKeys) ({ useTool(Tool.VOICE) }) else null
    }

    private fun voicePanelView(): VoicePanelView = voicePanel ?: VoicePanelView(this).also { p ->
        p.onMic = { if (voice.state is VoiceTyping.State.Listening || voice.state == VoiceTyping.State.Starting) voice.stop() else voice.start() }
        p.onHelp = ::helpVoice
        p.onAbc = { closeVoice() }
        p.feedback = { v -> tapFeedback(v) }
        p.applyTheme(dyn.style.theme, dyn.style)
        voicePanel = p
    }

    /** The panel of a dictation that goes on, in an input view that was built anew and is not laid out yet. */
    private fun showVoicePanelAgain(container: LinearLayout) {
        container.measure(
            View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        showInPlaceOfKeys(voicePanelView(), keysPx = container.measuredHeight)
        voiceOpen = true
        markActive()
        showVoice(voice.state)
    }

    /** Back to the keys, as the user asked ([leaveVoicePanel]). */
    private fun closeVoice() {
        if (!voiceOpen) return
        leaveVoicePanel()
        rerender()
        showSuggestions(session.currentWord)
    }

    /**
     * The panel is what shows that the microphone is on: never one without the other. After Stop it is off,
     * and what is still being written goes into the field when it is ready (#1222). What waited for the field's text
     * ([VoiceWords]) does not wait on under the keys.
     */
    private fun leaveVoicePanel() {
        if (!voiceOpen) return
        voiceOpen = false
        voiceWords.nowOrNever()
        when {
            voice.state !is VoiceTyping.State.Finishing -> voice.cancel()
            writesOn == null -> writesOn = WritesOn(if (voicePlace.look().mayWrite) voiceSpot() else null)
        }
    }

    private val voiceGoesOn: Boolean get() = voiceIfUsed.let { it != null && it.state != VoiceTyping.State.Off }

    /** The panel was closed while words were on their way to [spot]: they go nowhere else, also when it is opened again. */
    private class WritesOn(val spot: VoiceSpot?)

    private var writesOn: WritesOn? = null

    private fun voiceSpot(isWide: Boolean = false): VoiceSpot? = connection?.let { VoiceSpot.read(it, isWide) { readLimit.refusing } }

    /** Voice typing writes, or may soon, into the field it began in; the panel closed after Stop has a look of its own ([WritesOn]). */
    private val voiceWrites: Boolean get() = writesOn == null && (voiceIsOn || !voiceWords.isEmpty)

    private val voiceIsOn: Boolean get() = voiceIfUsed?.state.let {
        it == VoiceTyping.State.Starting || it is VoiceTyping.State.Listening || it is VoiceTyping.State.Finishing
    }

    private val voicePlace = VoicePlace({ readLimit.refusing }, ::voiceSpot)

    private val voiceWords = VoiceWords(
        mainHandler, ::insertDictated,
        lost = {
            voice.cancel()
            voicePlace.ended() // also when it listened no more: the next dictation is another one
            sayWordsMissing()
        },
        done = { if (!voiceIsOn) voicePlace.ended() },
    )

    /**
     * The field restarted while voice typing goes on holds another text than before: it is another field that looks the
     * same ([FieldKey]), as in an app that draws all its fields in one view. Some apps restart their field after every text
     * put in; that one holds what was written. Known limit: two empty fields alike in [voiceOptions] too (or an editor that
     * tells no text) cannot be told apart, and the dictation goes on in the other one: apps restart a field in which nothing
     * was typed very often (Telegram many times, seconds after it opened), so ending there would cut the dictation in the same field.
     */
    private fun voiceTextChanged(): Boolean = voiceWrites && readLimit.duringTap(VOICE_KIND) { voicePlace.restarted() } == VoicePlace.Look.ANOTHER

    /**
     * The field's imeOptions: for voice typing a restart with others is another field, as the Next and the Done field of a form
     * (#53). Not in [FieldKey], by which the learner goes.
     */
    private var voiceOptions: Int? = null

    /** With the screen off nobody sees that the microphone is on, and older phones do not hide the keyboard then. Registered only while it is. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = voiceOutOfSight()
    }
    private var watchesScreen = false

    private fun watchScreen(on: Boolean) {
        if (on == watchesScreen) return
        watchesScreen = on
        if (on) ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        else unregisterReceiver(screenOff)
    }

    /**
     * The keyboard goes out of sight, the field stays: no microphone is on then, but what was said is still written. What waited for
     * the field's text goes in just then or never: after this the cursor may be anywhere.
     */
    private fun voiceOutOfSight() {
        voiceWords.nowOrNever()
        if (voiceIfUsed?.state !is VoiceTyping.State.Finishing) voiceIfUsed?.fieldGone() else closeVoice()
    }

    private fun voiceFieldGone() {
        val isWaiting = voiceWords.drop()
        maySpoilWords { it.fieldGone() }
        voicePlace.ended()
        if (isWaiting) sayWordsMissing()
    }

    private fun voicePrivacyChanged() = maySpoilWords { it.privacyChanged() }

    /** Runs [change], which may end the voice typing; when that drops words still being written, it is said (#1222). */
    private fun maySpoilWords(change: (VoiceTyping) -> Unit) {
        val voice = voiceIfUsed ?: return
        val isWriting = voice.state is VoiceTyping.State.Finishing
        change(voice)
        if (isWriting && voice.state !is VoiceTyping.State.Finishing) sayWordsMissing()
    }

    /** On the bar: what was said is not all in the text. */
    private fun sayWordsMissing() = barNotices.sayMissing(getString(R.string.voice_cut_short))

    private fun showVoice(state: VoiceTyping.State) {
        val panel = voicePanel?.takeIf { voiceOpen } ?: return
        val language = TranslateLogic.localName(currentLangCode(), resources.configuration.locales[0])
        // Nothing is offered while it listens or writes, and its words may change many times a second.
        val isBusy = state == VoiceTyping.State.Starting || state is VoiceTyping.State.Listening || state is VoiceTyping.State.Finishing
        val isStuck = voice.phoneIsStuck
        panel.show(
            state, language, voice.onlyHere, voice.online,
            if (isBusy) null else OwnVoice.offerFor(this, currentLangCode(), always = isStuck)?.let { voiceSize(it) },
            voice.recognizer, ownReady = isStuck && OwnVoice.canListenTo(this, currentLangCode()),
        )
    }

    private fun helpVoice(help: VoiceHelp) = when (help) {
        VoiceHelp.DOWNLOAD -> voice.download()
        VoiceHelp.ALLOW -> openVoicePage(SettingsPage.VOICE_CONSENT)
        VoiceHelp.SETTINGS, VoiceHelp.OWN_MODEL -> openVoicePage(SettingsPage.VOICE)
        VoiceHelp.USE_OWN -> useOwnVoice()
    }

    /** The user's tap chooses Typegrain's own recognition, as the settings page does, and it listens at once (#1222). */
    private fun useOwnVoice() {
        // Its model was removed meanwhile: the phone's recognizer must not listen under this button.
        if (!OwnVoice.canListenTo(this, currentLangCode())) return showVoice(voice.state)
        voicePrefs.ownEngine = true
        voice.start()
    }

    private fun openVoicePage(page: SettingsPage) {
        requestHideSelf(0)
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_PAGE, page.name)
                .putExtra(SettingsActivity.EXTRA_BACK_TO_APP, page == SettingsPage.VOICE_CONSENT)
                .putExtra(SettingsActivity.EXTRA_OWN_VOICE, OwnSpeechTry.listensTo(this, currentLangCode()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }

    /** Something was dictated into this field: nothing more of the field is logged ([applyLearning]). */
    private var fieldDictated = false

    /**
     * A line about listening: the engine, the recognizer's app, the language, times, error codes and whether there was sound, never a text. Written also when
     * the field's own lines are paused for its dictated text, but in no private field and never in incognito.
     */
    private fun logVoice(fields: List<Pair<String, Any?>>) {
        if (!session.learningEnabled || fieldHadIncognito) return
        val paused = DebugLog.paused
        DebugLog.paused = false
        try { DebugLog.event("voice", *fields.toTypedArray()) } finally { DebugLog.paused = paused }
    }

    private inner class VoiceHost : VoiceTyping.Host {
        override val language get() = currentLangCode()
        override val privacy get() = FieldPrivacy.of(currentInputEditorInfo)
        override val incognito get() = typingPrefs.incognito
        override val onlineConsent get() = !voicePrefs.onlyOnPhone
        override fun microphoneAllowed(language: String, listens: Recognizer?) =
            voicePrefs.agreed(own = if (listens != null) listens is Recognizer.Own else OwnSpeechTry.listensTo(this@LlmKeyboardService, language)) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        override val screenOn get() = getSystemService(PowerManager::class.java)?.isInteractive != false
        override fun insert(segment: String): Boolean {
            val isIn = voiceWords.put(segment)
            // The panel, if it is open again, does not tell it.
            if (!isIn) sayWordsMissing()
            return isIn
        }
        override fun changed(state: VoiceTyping.State) {
            if (writesOn != null && state !is VoiceTyping.State.Finishing) {
                writesOn = null
                if (state is VoiceTyping.State.Failed && !voiceOpen) sayWordsMissing()
            }
            watchScreen(state == VoiceTyping.State.Starting || state is VoiceTyping.State.Listening)
            if (state == VoiceTyping.State.Starting) voicePlace.began()
            else if (!voiceIsOn && voiceWords.isEmpty) voicePlace.ended()
            showVoice(state)
        }
    }

    /**
     * Puts one dictated [segment] in at the cursor, in place of a selection (#947): an edit of its own, so a
     * step of its own for Undo ([beforeEdit]). It is no typed word: the corrector does not see it and the
     * learner is told to leave it alone. What is around the cursor is read from the editor now, not taken
     * from its last report, which may be late. False when there is no field to write to, null when that
     * cannot be told yet: nothing is changed then.
     */
    private fun insertDictated(segment: String): Boolean? = readLimit.duringTap(VOICE_KIND) {
        val info = currentInputEditorInfo
        val ic = connection
        if (info == null || ic == null || !FieldPrivacy.of(info).voice) return@duringTap false
        // With the panel closed the user may have typed or moved on: never into the middle of that.
        if (writesOn?.let { it.spot == null || it.spot != voiceSpot() } == true) {
            return@duringTap false
        }
        // The field restarted, and whether it is another one could not be told until now, or still cannot.
        val look = if (writesOn == null) voicePlace.look() else VoicePlace.Look.SAME
        if (!look.mayWrite) return@duringTap if (look == VoicePlace.Look.NOT_READ) null else false
        // Before the text is in: what an edit of it logs reads the words around the cursor.
        fieldDictated = true
        DebugLog.paused = true
        ic.finishComposingText()
        session.reset()
        // As before a paste (#1006): dictated letters get no touches of a word typed at their place.
        session.forgetLeftWord()
        lastSpaceAt = 0L
        val before = ic.getTextBeforeCursor(CursorText.BEFORE_WINDOW, 0)?.toString()
        val after = ic.getTextAfterCursor(CursorText.AFTER_WINDOW, 0)?.toString()
        // An editor that does not answer gets the segment apart from whatever is there.
        val text = DictatedText.fit(
            segment, before ?: " ", whole = before != null && before.length < CursorText.BEFORE_WINDOW, after.orEmpty(),
            dictationField(info), DictationWords(currentCorrector()),
        ).let { if (before == null) " $it" else it }
        if (text.isEmpty()) return@duringTap true
        if (!voicePrefs.hasDictated) voicePrefs.hasDictated = true
        unseen.hold()
        noteAddressText(text)
        learner.onDictated(text)
        ic.commitText(text, 1)
        voicePlace.wrote(text)
        if (writesOn != null) writesOn = WritesOn(voicePlace.at)
        updateAutoCaps()
        showSuggestions("")
        true
    }

    /** The capitals [info]'s field asks for, as [updateAutoCaps] reads them; none with auto caps off. */
    private fun dictationField(info: EditorInfo): DictatedText.Field {
        val prose = allowsCorrection(info)
        var caps = info.inputType and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        if (caps == 0) caps = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        if (!prose || !dyn.style.autoCaps) caps = 0
        return DictatedText.Field(caps, prose, nounCapitals = currentLangCode().substringBefore('-') in NOUN_CAPITALS,
            casing = Casing.of(voiceIfUsed?.spoken ?: currentLangCode()))
    }

    /** The names and the ordinary words of [corrector]'s dictionary; none before it is loaded. */
    private class DictationWords(private val corrector: Corrector?) : DictatedText.Words {
        override fun name(word: String, previous: String?) = corrector?.nameOf(word, previous)
        override fun ordinary(word: String) = corrector?.isOrdinaryWord(word) == true
    }

    private fun openSettings() {
        requestHideSelf(0)
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The light tap vibration for toolbar and panel buttons, when the keyboard vibrates at all. */
    private fun tapFeedback(v: View) {
        if (dyn.hapticsEnabled && dyn.style.hapticPct > 0) v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** Routes the session's edits to the focused editor. */
    private inner class EditorTarget : TextTarget {
        override fun setComposing(text: CharSequence) { connection?.setComposingText(text, 1) }
        override fun commit(text: CharSequence) { connection?.commitText(text, 1) }
        override fun finishComposing() { connection?.finishComposingText() }
        override fun deleteBefore(count: Int) { connection?.deleteSurroundingText(count, 0) }
        override fun textBefore(count: Int): CharSequence? = connection?.getTextBeforeCursor(count, 0)
        override fun textAfter(count: Int): CharSequence? = connection?.getTextAfterCursor(count, 0)
        override fun hasSelection(): Boolean = connection?.let(::selectionMaybe) ?: false
        override fun selectionShown(): Boolean? = (connection as? EditTrackingConnection)?.selectionNow()

        /** The read of [selectedNow] that found no selection, for the [composeBefore] right after it. */
        private var readFirst: Int? = null
        private var readTaken = false

        override fun selectedNow(): Boolean {
            val ic = connection ?: return false
            val reported = reportedCursor(ic)
            // A selection: no word is picked up, so no composeBefore follows to take the read. Also when the read
            // was cut (#782): a selection may be there, and the word is better left closed than a letter lost (#838).
            if (reported == -1 || reported == null && readLimit.refusing) return true
            readFirst = reported
            readTaken = true
            return false
        }

        override fun cursorKept(): Int? = expected.cursor

        override fun cursorNow(): Int? {
            val ic = connection ?: return null
            if (!readTaken) {
                readFirst = reportedCursor(ic)
                readTaken = true
            }
            return readFirst?.takeIf { it >= 0 }
        }

        /**
         * Marks the word as the composing region where it is, like AOSP LatinIME, so it is not
         * deleted and typed again; deletes and composes only when the cursor position is not known
         * for sure. One batch, so the editor reports one update with the composing region in place
         * and [onUpdateSelection] keeps the session.
         */
        override fun composeBefore(count: Int, text: CharSequence) {
            val read = readTaken.also { readTaken = false }
            val ic = connection ?: return
            // Read once per pick-up: [selectedNow] may have read the field already (#838), with nothing edited since.
            val reported = if (read) readFirst else reportedCursor(ic)
            // Not read in time (#782): a report may be on its way, so the last one is not trusted; the word
            // is taken from before the cursor, where this key read it.
            val cursor = if (reported == null && readLimit.refusing) null else regionCursor(selectionFresh, selStart, selEnd, count, reported)
            // The field not known (a Delete key event took the space after the word, #858): the cursor is, from here on.
            if (reported != null) expected.cursorRead(reported)
            ic.beginBatchEdit()
            try {
                when {
                    cursor == null || !ic.setComposingRegion(cursor - count, cursor) -> ic.deleteSurroundingText(count, 0)
                    // The editor itself put the cursor at the region's end: the text this key read stays good (#345).
                    reported == cursor -> cursorText.composingBefore(count)
                }
                ic.setComposingText(text, 1)
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    /**
     * Text is selected, as the editor says right now; also when it did not answer in time (#782): an edit
     * made as if nothing were selected would replace a selection too.
     */
    private fun selectionMaybe(ic: InputConnection): Boolean {
        val selected = ic.getSelectedText(0)
        return !selected.isNullOrEmpty() || selected == null && readLimit.refusing
    }

    /**
     * The cursor as the editor reports it right now, to catch a selection update still on its way;
     * null when the editor does not say.
     */
    private fun reportedCursor(ic: InputConnection): Int? {
        val extracted = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = REPORT_CHARS }, 0) ?: return null
        if (extracted.selectionStart < 0) return null
        // A selection, not a cursor: never equal to a cursor position.
        if (extracted.selectionStart != extracted.selectionEnd) return -1
        return extracted.startOffset + extracted.selectionStart
    }

    /** The index of the page the language [id] is typed on; null when it is not on. */
    private fun pageOf(id: String, pages: List<KeyboardLanguage> = languages): Int? = pages.indexOfFirst { it.types(id) }.takeIf { it >= 0 }

    private fun wrapIndex(i: Int): Int {
        val n = languages.size; var x = i % n; if (x < 0) x += n; return x
    }

    /** Performs the editor's action (search, send, ...) when it has one; otherwise a new line. */
    /** Enter runs the field's action (search, send, go) rather than putting in a new line. */
    private fun enterRunsAction(): Boolean =
        dyn.enterAction != EditorInfo.IME_ACTION_NONE && dyn.enterAction != EditorInfo.IME_ACTION_UNSPECIFIED

    private fun sendEnter(ic: InputConnection) {
        val action = dyn.enterAction
        if (enterRunsAction()) {
            // A sent message is never brought back by Undo: the app's text after it starts afresh (#367).
            // The field is read right after the action: one that kept its text (a search) replaced
            // nothing, and its history goes on.
            history.fieldReplaced()
            ic.performEditorAction(action)
            if (historyAllowed) scheduleSnapshot()
            return
        }
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    companion object {
        private const val TAG = "LlmKeyboardService"
        /** A key handled this slowly holds up the next touch noticeably (debug mode logs it). */
        private const val SLOW_KEY_MS = 50L
        /**
         * How long a word a report let pass waits for a key before it is checked against the field
         * anyway (#763, [settleWord]): past the pause between two quick keys, short of a look elsewhere.
         */
        private const val SETTLE_MS = 400L
        /**
         * The least time between two keys with a tap on the text between them (#820): the finger makes
         * two moves, to the text and back, hardly under 400 ms. Quicker keys are typed on without a look.
         * Not lower: a calm typist's letters inside a word are often over 250 ms apart (one user's 2,497
         * gaps: median 309 ms, 63% over 250 ms, 37% over 400 ms), and the check would run on most keys.
         */
        private const val TAP_GAP_MS = 400L
        /** How long after a show the keys are checked (#286): past the entrance and the time it may take to start. */
        private const val KEYS_CHECK_MS = 2500L
        /** The open clipboard panel checks for expired cards no more often than this. */
        private const val MIN_EXPIRY_DELAY_MS = 1000L
        /** Emoji panel height if the keys have not been measured yet. */
        private const val EMOJI_PANEL_DP = 260
        /** The tools pinned to the toolbar (#24); see [Tools.parse]. */
        const val TOOL_PREFS = "toolbar"
        const val KEY_PINNED = "pinned"
        /** Which [Tools.migrate] the saved pins went through (#289): a record, kept by Restore defaults. */
        const val KEY_PINS_VERSION = "pins_version"
        /** How much of the field's text the debug log records. */
        private const val FIELD_TEXT_CHARS = 4000
        /** The field is read this long after its last change. */
        private const val SNAPSHOT_DELAY_MS = 150L
        /** The direction of an emoticon swap (#288), as the debug log names it. */
        private const val TO_EMOJI = "to_emoji"
        private const val TO_TEXT = "to_text"
        /** A key that types one of these ends a sentence: the text check runs soon after it (#126). */
        private const val SENTENCE_ENDS = ".!?…؟۔"
        /** Special keys that neither type, delete nor move the cursor: the token at the cursor stays as sure as it was (#742). */
        private val TOKEN_NEUTRAL_KEYS = setOf(
            SpecialKey.SHIFT, SpecialKey.LANG, SpecialKey.LANG_PREV, SpecialKey.LANG_NEXT,
            SpecialKey.MODE_NUM, SpecialKey.MODE_SYM, SpecialKey.MODE_ALPHA, SpecialKey.MODE_PAD, SpecialKey.EMOJI,
        )
        /** What an Undo or Redo tap says ([historyTap]) when it changed the field: a correction taken back, or a step. */
        private val HISTORY_CHANGED = setOf("history", "correction", "mismatch")
        /** What an Undo or Redo tap says when the field could not be read first (#782): nothing was done. */
        private const val UNREAD = "unread"
        /**
         * What an Undo or Redo tap says when the read that checks the text to replace was cut, or used up the
         * tap's time (#808): nothing was written, and the history is as it was.
         */
        private const val UNCHECKED = "unchecked"
        /** The special keys that change the text (besides the keys that type it). */
        private val EDIT_KEYS = setOf(
            SpecialKey.SPACE, SpecialKey.DELETE, SpecialKey.ENTER, SpecialKey.DELETE_WORD, SpecialKey.DELETE_FORWARD,
            SpecialKey.DELETE_SENTENCE, SpecialKey.DELETE_WORD_FORWARD, SpecialKey.DELETE_SENTENCE_FORWARD,
        )
        /** The `read_cut` kinds of what is not a key (#782): a selection report, a pick from the strip, the check after a pause. */
        private const val REPORT_KIND = "report"
        private const val PICK_KIND = "pick"
        private const val EMOJI_KIND = "emoji"
        /** A dictated segment put in (#947). */
        private const val VOICE_KIND = "voice"

        /** What tells that the phone's recognizer will not do for this language, however often it is tried. */
        /** The languages that write every noun with a capital. */
        private val NOUN_CAPITALS = setOf("de", "lb")
        private const val SETTLE_KIND = "settle"
        private const val SNAPSHOT_KIND = "snapshot"
        /** An Undo or Redo tap, all its reads together (#808). */
        private const val HISTORY_KIND = "history"
        /** A tap of a tool on the field's text (Fix errors, Translate & style, Translate), all its reads together (#808). */
        private const val TOOL_KIND = "tool"
        /** The special keys [typePlain] types while the editor is not read (#782). */
        private val PLAIN_KEYS = setOf(SpecialKey.SPACE, SpecialKey.DELETE, SpecialKey.ENTER)
        /** Two spaces closer than this type a period. */
        const val DOUBLE_SPACE_MS = 600L
        /** A paste this long holds the app up, so nothing is read right after it (#1130, [afterPaste]). */
        const val LONG_PASTE_CHARS = 2_000
        /** How long the reads after a long paste wait for the app's report of it. */
        const val LONG_PASTE_WAIT_MS = 1_000L
        /** How much text before the cursor is read for one word (Backspace-slide, the emoji chip). */
        const val WORD_LOOKBACK = 64
        /** How much text to ask for when only the cursor position is wanted (a hint editors may ignore). */
        const val REPORT_CHARS = 1
        /** How much text to ask for when the undo history (#367) checks the whole field: all it keeps. */
        const val WHOLE_FIELD_CHARS = 2 * EditHistory.MAX_CHARS
        /**
         * How much text before the cursor a slide from Delete reads: room for every word or sentence it can
         * reach (#406); a sentence step of a held Delete (#407) reads as much.
         */
        const val SLIDE_LOOKBACK = 4096
        /**
         * How much more than [WORD_LOOKBACK] a word step of Delete reads: room for the rest of a character
         * cut at the end of the read, so a word of [WORD_LOOKBACK] is still taken whole (#407).
         */
        const val CLUSTER_PAD = 16
        /** How much text after the cursor is read for one character (an emoji sequence can be long). */
        const val CHAR_LOOKAHEAD = 32

        /**
         * The fields of the debug log's `key` event for [ev], pressed in [mode]: the key (`k`), the mode,
         * and for a press that says where it landed, `dx`/`dy` (key widths from the key's centre; for a
         * plain tap of the space bar, letter-key widths from the bar's centre, #304) and `hold` (ms):
         * what the typing simulator (#98) is fitted to. [row]: a letter key's row (#336), or null.
         * [hidden]: the user has Never suggest words (#45, [hidesKey]): `k` is a star, and no row.
         * [large] and [stretched] mark geometry the simulator cannot fit. Standard keys stay unmarked.
         */
        fun keyLogFields(
            ev: DynamicKeyboardView.KeyEvent, mode: String, row: String?, hidden: Boolean = false,
            large: Boolean = false, stretched: Boolean = false,
        ): List<Pair<String, Any?>> {
            val touch = ev.touch
            val hold = ev.holdMs
            val landed = if (touch == null || hold == null) emptyList()
            else listOf("dx" to touch.dx.toDouble(), "dy" to touch.dy.toDouble(), "hold" to hold)
            val fields = if (hidden) listOf("k" to HIDDEN_KEY, DumpScrubber.KEY_CLASS_FIELD to hiddenKeyClass(ev), "mode" to mode) + landed
            else listOf("k" to (ev.text ?: ev.special?.name), "mode" to mode) + landed + listOfNotNull(row?.let { "row" to it })
            return when {
                large -> fields + ("large" to true)
                stretched -> fields + ("stretched" to true)
                else -> fields
            }
        }

        /**
         * The fields of the `slow_key` event of [ev], which took [ms]. The key's text is hidden like a key event's (#45), and
         * not written at all for a key typed into a panel ([intoPanel]: translate, style search), which writes no key event, so
         * no address state ever starts there to hide what follows (#662). Special keys keep their names.
         */
        internal fun slowKeyFields(
            ev: DynamicKeyboardView.KeyEvent, intoPanel: Boolean, ms: Long, waitMs: Long?, timing: KeyTiming?,
            device: SlowKeyReport.DeviceState?, hidden: BlockedWords = DebugLog.hidden,
        ): List<Pair<String, Any?>> {
            val typedText = ev.text != null
            val hide = hidesKey(ev, hidden)
            return SlowKeyReport.fields(
                k = if (intoPanel && typedText) null else if (hide) HIDDEN_KEY else ev.text ?: ev.special?.name,
                keyClass = if (hide && !(intoPanel && typedText)) hiddenKeyClass(ev) else null,
                ms = ms, waitMs = waitMs, timing = timing, device = device,
            )
        }

        /** The debug log's `k` for a letter or a digit while the user has Never suggest words (#45). */
        const val HIDDEN_KEY = "*"

        /** The kind of key [ev] is for the `read_cut` event (#782): its class (letter, space, delete, ...), never its text. */
        fun readKind(ev: DynamicKeyboardView.KeyEvent): String = DumpScrubber.keyClass(ev.special?.name ?: ev.text.orEmpty())

        /**
         * Whether the debug log writes [ev]'s key as [HIDDEN_KEY] (#45): every key that types a letter
         * or a digit, while the user has Never suggest words. Key by key, letters would spell one of them
         * whatever the word around them (after a cursor move, in a compound); the word events tell what
         * was typed, with those words as stars. Offsets and times stay; with no list, keys are logged as before.
         */
        fun hidesKey(ev: DynamicKeyboardView.KeyEvent, hidden: BlockedWords = DebugLog.hidden): Boolean =
            !hidden.isEmpty && ev.text?.codePoints()?.anyMatch { Character.isLetterOrDigit(it) } == true

        /**
         * The class of a key [hidesKey] hides, logged beside its star ([DumpScrubber.KEY_CLASS_FIELD]):
         * "letter" or "digit", so the anonymous stats still count it as what it is.
         */
        fun hiddenKeyClass(ev: DynamicKeyboardView.KeyEvent): String =
            if (ev.text?.codePoints()?.anyMatch { Character.isLetter(it) } == true) "letter" else "digit"

        /** How many characters [words] steps of [wordDeleteLength] delete from the end of [before]. */
        fun wordsDeleteLength(before: String, words: Int): Int = TextUnits.wordsBack(before, words)

        /**
         * How many characters (UTF-16 units) the first character the user sees in [after] takes: a
         * letter with its accents, an emoji with its modifiers, a surrogate pair is never split.
         */
        fun forwardDeleteLength(after: String): Int {
            if (after.isEmpty()) return 0
            val chars = BreakIterator.getCharacterInstance()
            chars.setText(after)
            val end = chars.following(0)
            return if (end == BreakIterator.DONE) after.length else end
        }

        /**
         * How many characters to delete for one word before the cursor in [before]: trailing spaces,
         * then the word; a run of punctuation counts as a word of its own ([TextUnits.wordBack]).
         */
        fun wordDeleteLength(before: String): Int = TextUnits.wordBack(before)
    }
}
