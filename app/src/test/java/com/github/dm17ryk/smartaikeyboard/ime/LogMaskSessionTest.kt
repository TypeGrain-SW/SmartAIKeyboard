package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.settings.AutocorrectStrength
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * End to end (#662): an address and a number typed on the real keyboard are in none of the lines that
 * Debug mode's log writes, from the key, word, suggest, cursor_word and text events alike. The lines are
 * the ones the log keeps ([DebugLog.recentEvents], before the writer's mask) put through [LogMask] in
 * order, as the writer thread does. Test texts are made up.
 *
 * Runs in the debug unit tests; the Play build has no debug log.
 */
@RunWith(RobolectricTestRunner::class)
class LogMaskSessionTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var info: EditorInfo
    private var reportedStart = 0
    private var reportedEnd = 0

    @After
    fun tearDown() {
        DebugLog.hidden = BlockedWords.EMPTY
        if (::keyboard.isInitialized) {
            DebugLog.setEnabled(service, false)
            keyboard.close()
        }
    }

    @Test
    fun `an address and a number typed in a real session are in no written line`() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start()
        val before = DebugLog.recentEvents().toSet()
        type("mail anna@site.com ok 4827 fin")
        // A "suggest" event is written only for an answer that comes before the next key: one is waited for (#1216).
        idleUntil("the suggestions for the typed word") { serviceOwn("suggestionsWord") == "fin" }
        type("e ")
        moveCursor(2) // into "mail": the cursor_word event
        idleUntil("the cursor word") { DebugLog.recentEvents().any { it !in before && "\"e\":\"cursor_word\"" in it } }
        service.onFinishInputView(true) // the text event
        pause()
        val mask = LogMask()
        val written = DebugLog.recentEvents().filter { it !in before }.map { mask.maskLine(it) }
        val names = written.map { JSONObject(it).getString("e") }.toSet()
        assertTrue("the events of a session were logged: $names", names.containsAll(listOf("key", "word", "suggest", "cursor_word", "text")))
        for (line in written) {
            val json = JSONObject(line)
            val texts = json.keys().asSequence().filter { it != "app" }.flatMap { strings(json.get(it)) + it }.toList()
            texts.forEach { text ->
                assertFalse("a digit is left in $text of $line", DIGIT.containsMatchIn(text))
                assertFalse("the domain is left in $text of $line", "site" in text)
            }
            assertFalse("the address is left in $line", "anna@" in line || "@site" in line || "site.com" in line)
            assertFalse("the number is left in $line", "4827" in line.replace(Regex("\"t\":\\d+"), "")) // the stamp is a number of its own, and may hold these digits
        }
        assertEquals("the app's own name stays whole", "org.example.chat", JSONObject(written.first { "\"e\":\"text\"" in it }).getString("app"))
    }

    // ------------------------------------------------------------------ other ways to end up in an address (round 4)

    @Test
    fun `an at sign typed on the number page, then back to the letters, still hides the domain`() {
        val lines = session {
            type("mail anna")
            press(SpecialKey.MODE_NUM)
            type("@")
            press(SpecialKey.MODE_ALPHA)
            type("site.com ok hello ")
        }
        assertNoneOf(lines, "site")
        assertReadable(lines, "hello")
    }

    @Test
    fun `a wrong letter in the domain, deleted and retyped, stays hidden`() {
        val lines = session {
            type("anna@sitf")
            press(SpecialKey.DELETE)
            type("e.com ok hello ")
        }
        assertNoneOf(lines, "site", "sitf")
        assertReadable(lines, "hello")
    }

    @Test
    fun `Shift in the domain does not end it`() {
        val lines = session {
            type("anna@")
            press(SpecialKey.SHIFT)
            type("S")
            type("ite.com ok hello ")
        }
        assertNoneOf(lines, "site")
        assertReadable(lines, "hello")
    }

    @Test
    fun `a name picked from the strip after an at sign does not hide the sentence that follows`() {
        val lines = session {
            type("@joh")
            idleUntil("the suggestions for the typed word") { serviceOwn("suggestionsWord") == "joh" }
            call("onSuggestionPicked", SuggestionStripView.Item("john"))
            pause()
            type("hello there my friend ")
        }
        // The name is then an ordinary word of the text, also as the context of the words after it; what must not
        // be in the log is the name as it is typed and picked from the strip.
        assertNoneOf(lines.filter { Regex("\"e\":\"(key|suggest|pick|slow_key)\"").containsMatchIn(it) && "hello" !in it }, "john", "\"joh\"")
        assertReadable(lines, "hello", "friend")
    }

    @Test
    fun `an at sign between spaces ends at the next space, so the words after it stay readable`() {
        val lines = session { type("5 @ 3 apples and pears ") }
        assertReadable(lines, "apples", "pears")
        assertNoneOf(lines, "\"k\":\"5\"", "\"k\":\"3\"")
    }

    // ------------------------------------------------------------------ whole addresses, every way of typing one (rounds 6 and 7)

    /** How one run types an address; each combination is a test of its own below. */
    private class Way(
        val blocked: String? = null,       // a word on the Never suggest list
        val hideKeyboard: Boolean = false, // the keyboard is hidden and shown again in the middle of the address
        val symbolPage: Boolean = false,   // the @ comes from the symbol page
        val slowKeys: Boolean = false,     // every key also reports itself as a slow key
        val correctionOff: Boolean = false,
        val local: String = "anna",        // what is typed before the @ (it stays readable in the key events: the policy's limit)
        val domain: String = "zorbex.qrnt", // what is typed after it: found in no line
        val secrets: List<String> = listOf("zorbex", "qrnt"), // the parts of the domain to look for, in any line
        val after: String = "hello ",       // the readable words after the address, one of them a plain letter word
    )

    /**
     * Types "mail anna@zorbex.qrnt 4827 ok hello " the way [way] says, and then looks in EVERY line that was
     * written (the files the writer thread made, and the events kept for a crash report) for any part of the
     * domain and any digit, in every text and every key of every event: no list of fields. What the local
     * part is, the log does keep (the limit the policy states), so it is not looked for.
     */
    private fun typeAddress(way: Way) = checkTyped(way) {
        typeKeys("mail ${way.local}", way)
        if (way.symbolPage) {
            press(SpecialKey.MODE_NUM)
            typeKeys("@", way)
            press(SpecialKey.MODE_ALPHA)
        } else {
            typeKeys("@", way)
        }
        val half = way.domain.length / 2
        typeKeys(way.domain.substring(0, half), way)
        if (way.hideKeyboard) {
            service.onWindowHidden()
            pause()
            service.onWindowShown()
            pause()
        }
        typeKeys(way.domain.substring(half) + " ", way)
        typeKeys("4827", way)
        typeKeys("𝟘 ok ${way.after}", way) // a digit outside the BMP, then ordinary words
    }

    /**
     * Runs [typing] on a fresh field and then looks in every line, those written and those kept for a crash report, for a
     * digit and for any part of the domain of [way] ([Way.secrets]): in every text and every key of every event.
     * The words after the address stay readable; the keys of the domain are in the log as stars, so the log really holds them.
     */
    private fun checkTyped(
        way: Way, expect: List<String> = emptyList(), letters: String = "", withheld: Boolean = false, initial: String = "",
        blind: Boolean = false, untold: Boolean = false, typing: () -> Unit,
    ) {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start(withheld = withheld, initial = initial, blind = blind, untold = untold) { prefs ->
            if (way.correctionOff) prefs.autocorrect = AutocorrectStrength.OFF
        }
        if (way.blocked != null) DebugLog.hidden = BlockedWords.of(listOf(way.blocked))
        typing()
        service.onFinishInputView(true)
        pause()
        val files = DebugLog.closeAndList()
        val written = files.flatMap { it.readLines() }.filter { "\"e\":\"log_start\"" !in it }
        val kept = DebugLog.recentEvents()
        assertTrue("events were written", written.isNotEmpty())
        assertTrue("events were kept for a crash report", kept.isNotEmpty())
        for ((where, lines) in listOf("written" to written, "kept for a crash report" to kept)) {
            for (line in lines) {
                val json = JSONObject(line)
                val texts = json.keys().asSequence().filter { it != "app" }.flatMap { strings(json.get(it)) + it }.toList()
                texts.forEach { text ->
                    assertFalse("a digit is left in $text of the $where line $line", DIGIT.containsMatchIn(text))
                    assertFalse("the domain is left in $text of the $where line $line", way.secrets.any { it in text.lowercase() })
                }
                assertFalse("a part of the domain is left in the $where line $line", way.secrets.any { it in line.lowercase() })
                // The letters typed into the token: no key of them is readable, one by one.
                if (json.optString("e") == "key" || json.optString("e") == "slow_key") {
                    assertFalse("a key typed into the token is readable in the $where line $line", json.optString("k").let { it.length == 1 && it in letters })
                }
            }
            for (event in expect) assertTrue("no $event event in the $where lines: ${lines.map { JSONObject(it).optString("e") }.distinct()}", lines.any { "\"e\":\"$event\"" in it })
            val hiddenKeys = lines.count { "\"e\":\"key\"" in it && "\"k\":\"*\"" in it }
            val wanted = if (letters.isEmpty()) way.secrets.sumOf { it.length } / 2 else letters.length
            assertTrue("the $where lines hold the starred keys of the domain: $hiddenKeys", hiddenKeys >= wanted)
        }
        // In an editor that gives no text the words may not be logged whole: the keys of the ordinary words are readable.
        if (blind) assertTrue("the ordinary keys stay readable: ${keysOf(written)}", keysOf(written).containsAll(listOf("h", "e", "l", "o")))
        else assertTrue("the ordinary words stay readable", written.any { "hello" in it })
    }

    private fun typeKeys(text: String, way: Way) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val key = String(Character.toChars(cp))
            val event = when (key) {
                " " -> DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
                else -> DynamicKeyboardView.KeyEvent(text = key)
            }
            call("timedKey", event)
            if (way.slowKeys) slowKey(event)
            report()
            pause()
            i += Character.charCount(cp)
        }
    }

    /** What [LlmKeyboardService.timedKey] logs for a key that took 60 ms. */
    private fun slowKey(ev: DynamicKeyboardView.KeyEvent) {
        val fields = LlmKeyboardService.slowKeyFields(ev, intoPanel = false, ms = 60L, waitMs = null, timing = null, device = null)
        DebugLog.event("slow_key", *fields.toTypedArray())
    }

    @Test fun `a whole address, plain`() = typeAddress(Way())
    @Test fun `a whole address, one word on Never suggest`() = typeAddress(Way(blocked = "qqzz"))
    @Test fun `a whole address, its local part on Never suggest`() = typeAddress(Way(blocked = "anna"))
    @Test fun `a whole address, a part of its domain on Never suggest`() = typeAddress(Way(blocked = "zorbex"))
    @Test fun `a whole address, the keyboard hidden and shown in the middle`() = typeAddress(Way(hideKeyboard = true))
    @Test fun `a whole address, the keyboard hidden in the middle and Never suggest`() = typeAddress(Way(hideKeyboard = true, blocked = "qqzz"))
    @Test fun `a whole address, the at sign from the symbol page, slow keys`() = typeAddress(Way(symbolPage = true, slowKeys = true))
    @Test fun `a whole address, the symbol page, Never suggest and slow keys`() = typeAddress(Way(symbolPage = true, slowKeys = true, blocked = "qqzz"))
    @Test fun `a whole address, correction off and slow keys`() = typeAddress(Way(correctionOff = true, slowKeys = true))
    @Test fun `a whole address, every way at once`() =
        typeAddress(Way(blocked = "anna", hideKeyboard = true, symbolPage = true, slowKeys = true, correctionOff = true))

    @Test fun `a whole address, a plain letter word right after it`() = typeAddress(Way(after = "hello world "))
    @Test fun `a whole address with a Devanagari domain`() = typeAddress(Way(domain = "उदाहरण.भारत", secrets = listOf("उदाहरण", "भारत")))
    @Test fun `a whole address with a Thai domain`() = typeAddress(Way(domain = "ตัวอย่าง.ไทย", secrets = listOf("ตัวอย่าง", "ไทย")))
    @Test fun `a whole address with a zero-width non-joiner in it`() =
        typeAddress(Way(domain = "zor\u200Cbex.qrnt", secrets = listOf("zor\u200Cbex", "zorbex", "qrnt")))
    @Test fun `a whole address with an ideographic full stop`() = typeAddress(Way(domain = "zorbex。qrnt"))
    @Test fun `a whole address with underscores`() = typeAddress(Way(local = "an_na", domain = "zor_bex.qrnt", secrets = listOf("zor_bex", "qrnt")))

    @Test
    fun `a whole address with a quoted local part`() = checkTyped(Way()) {
        val way = Way()
        typeKeys("mail \"anna\"@zorbex.qrnt hello ", way)
    }

    @Test
    fun `a Space and a Backspace after an address, then more letters, are still hidden`() = checkTyped(Way()) {
        val way = Way()
        typeKeys("mail anna@zorbex.qr", way)
        typeKeys(" ", way)
        press(SpecialKey.DELETE)
        typeKeys("nt hello ", way)
    }

    @Test
    fun `two addresses in a row and the words between them`() = checkTyped(Way(secrets = listOf("zorbex", "qrnt", "kwlmx", "dypt"))) {
        typeKeys("mail anna@zorbex.qrnt bob@kwlmx.dypt hello ", Way())
    }

    @Test
    fun `the cursor put into an address by touch, behind its at sign, then typing`() = checkTyped(Way(secrets = listOf("zorbex", "qrnt", "xzvk"))) {
        typeKeys("mail anna@zorbex.qrnt hello ", Way())
        moveCursor(field.text.indexOf('@') + 1) // behind the @, as a tap does
        typeKeys("xzvk", Way())
    }

    // ------------------------------------------------------------------ round 8: the learner's events, a field copy that is not known

    private val token = Way(secrets = listOf("zorbex", "qrnt", "jwkv"))

    /** The message is sent: the field ends, and the next one starts empty. */
    private fun nextMessage() {
        service.onFinishInputView(true)
        pause()
        field.setText("")
        field.setSelection(0)
        reportedStart = 0
        reportedEnd = 0
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        pause()
    }

    /**
     * What the editor does for a Delete or a cursor key, which the test's field does not do for a key event: the field is changed
     * as the user would see it, and the keyboard's copy of it is lost, as it is after such a key in a real editor ([ExpectedField.unknown]).
     */
    private fun fieldChangedByKeys(text: String, cursor: Int) {
        field.setText(text)
        field.setSelection(cursor)
        (serviceOwn("expected") as ExpectedField).unknown()
        reportedStart = cursor
        reportedEnd = cursor
        pause()
    }

    @Test
    fun `the same address in three messages leaves no part of it in the learner's events`() =
        checkTyped(token) {
            repeat(2) {
                typeKeys("mail anna@zorbex.qrnt hello ", token)
                nextMessage()
            }
            typeKeys("mail anna@zorbex.qrnt hello ", token)
        }

    @Test
    fun `an address corrected after it was typed leaves no part of it in the learner's events`() =
        checkTyped(token) {
            typeKeys("mail anna@zorbex.qrnt hello ", token)
            moveCursor(field.text.indexOf("qrnt") + 4)
            press(SpecialKey.DELETE)
            typeKeys("x", token)
        }

    @Test
    fun `several Backspaces back into an address, then typing into it, are hidden`() = checkTyped(token, letters = "jwkv") {
        typeKeys("mail anna@zorbex.qrnt hello ", token)
        repeat(8) { press(SpecialKey.DELETE) } // " hello " and the last letter
        val kept = field.text.toString().dropLast(8)
        fieldChangedByKeys(kept, kept.length)
        typeKeys("jwkv so ", token)
    }

    @Test
    fun `cursor keys back into an address, then typing into it, are hidden`() = checkTyped(token, letters = "jwkv") {
        typeKeys("mail anna@zorbex.qrnt hello ", token)
        repeat(7) { press(SpecialKey.CURSOR_LEFT) } // right behind "qrnt"
        fieldChangedByKeys(field.text.toString(), field.text.indexOf("qrnt") + 4)
        typeKeys("jwkv so ", token)
    }

    @Test
    fun `a pasted address, then typing into it, is hidden`() = checkTyped(token, letters = "jwkv") {
        typeKeys("mail ", token)
        call("pasteToolbarText", "anna@zorbex.qrnt", false)
        report()
        pause()
        typeKeys("jwkv hello ", token)
    }

    @Test
    fun `a field that never held an address loses nothing to Backspaces, cursor keys or a paste`() {
        val lines = session {
            typeKeys("hello world", token)
            repeat(3) { press(SpecialKey.DELETE) }
            repeat(2) { press(SpecialKey.CURSOR_LEFT) }
            call("pasteToolbarText", "plain text", false)
            report()
            pause()
            typeKeys("jwkv ", token)
        }
        val keys = lines.map { JSONObject(it) }.filter { it.getString("e") == "key" }.mapNotNull { it.optString("k") }
        assertTrue("the keys stay readable: $keys", keys.containsAll(listOf("j", "w", "k", "v")))
    }

    @Test
    fun `a mention in brackets, quotes or stars stays readable in its keys`() {
        val lines = session { typeKeys("hi (@bobby) \"@carol\" ok ", token) }
        val keys = lines.map { JSONObject(it) }.filter { it.getString("e") == "key" }.mapNotNull { it.optString("k") }
        // (Stars before the at sign are taken for a hidden local part while it is typed: `**@dave` is hidden until the closing stars.)
        assertTrue("the keys of the mentions: $keys", keys.containsAll(listOf("b", "y", "c", "r")))
    }

    @Test
    fun `a mention and a chat stay readable outside the token`() {
        val way = Way()
        val lines = session {
            typeKeys("hi @bobby how are you ", way)
            typeKeys("mail anna@zorbex.qrnt hello ", way)
        }
        assertReadable(lines, "bobby", "how", "hello")
        assertNoneOf(lines, "zorbex", "qrnt")
        // Its keys are readable, one by one.
        val keys = lines.map { JSONObject(it) }.filter { it.getString("e") == "key" }.mapNotNull { it.optString("k") }
        assertTrue("the mention's letters are readable keys: $keys", keys.containsAll(listOf("b", "o", "y")))
    }

    // ------------------------------------------------------------------ #742: text the keyboard did not type, an editor that keeps its text

    /** Text put into the field by the app or the system (a paste through its menu, autofill, a drop) at [at], the cursor after it. */
    private fun outsideInsert(text: String, at: Int = Selection.getSelectionEnd(field.text)) {
        field.text.insert(at, text)
        field.setSelection(at + text.length)
        report()
        pause()
    }

    private fun keysOf(lines: List<String>): List<String> =
        lines.map { JSONObject(it) }.filter { it.getString("e") == "key" }.map { it.optString("k") }

    @Test
    fun `an address pasted through the system menu, then typed into, is hidden in an editor that keeps its text`() =
        checkTyped(token, letters = "jwkv", withheld = true) {
            typeKeys("mail ", token)
            outsideInsert("anna@zorbex.qrnt")
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `an address put in by autofill, then typed into, is hidden in an editor that keeps its text`() =
        checkTyped(token, letters = "jwkv", withheld = true) {
            field.setText("anna@zorbex.qrnt")
            field.setSelection(field.text.length)
            report()
            pause()
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `an address dropped into the text, then typed into, is hidden in an editor that keeps its text`() =
        checkTyped(token, letters = "jwkv", withheld = true) {
            typeKeys("mail hello ", token)
            outsideInsert("anna@zorbex.qrnt ", at = 5)
            moveCursor(field.text.indexOf("qrnt") + 4)
            typeKeys("jwkv so ", token)
        }

    @Test
    fun `the app's draft with an address, then typing after it, is hidden in an editor that keeps its text`() =
        checkTyped(token, letters = "jwkv", withheld = true, initial = "mail anna@zorbex.qrnt") {
            pause() // the field is read once it has started, before the user types
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `in an editor that keeps its text a mention, a link or e g hide nothing after them`() {
        val lines = session(withheld = true) {
            typeKeys("hi @bobby see www.zorbex.org e.g. ok ", token)
            typeKeys("jwkv ", token)
        }
        assertTrue("the keys after them stay readable: ${keysOf(lines)}", keysOf(lines).containsAll(listOf("j", "w", "k", "v")))
    }

    @Test
    fun `in an editor that keeps its text the words after an address and a white space stay readable, the address does not`() {
        val lines = session(withheld = true) {
            typeKeys("mail anna@zorbex.qrnt hello ", token)
            typeKeys("jwkv ", token)
        }
        assertTrue("the keys after it: ${keysOf(lines)}", keysOf(lines).containsAll(listOf("j", "w", "k", "v")))
        assertNoneOf(lines, "zorbex", "qrnt")
    }

    @Test
    fun `in an editor that keeps its text Backspace back into an address, then typing, is hidden`() =
        checkTyped(token, letters = "jwkv", withheld = true) {
            typeKeys("mail anna@zorbex.qrnt hello ", token)
            repeat(7) { press(SpecialKey.DELETE) } // " hello "
            val kept = field.text.toString().dropLast(7)
            fieldChangedByKeys(kept, kept.length)
            typeKeys("jwkv so ", token)
        }

    @Test
    fun `once the field is read without an address, its copy lost again hides nothing`() {
        session {
            typeKeys("mail anna@zorbex.qrnt ", token)
            (serviceOwn("expected") as ExpectedField).unknown()
            assertTrue("the field held an address: what is typed where its copy is lost is hidden", call("addressNow") as Boolean)
            // The app sent the message (its own Send button): the field is empty, and read so.
            field.setText("")
            field.setSelection(0)
            report()
            pause()
            typeKeys("hey ", token)
            assertFalse(call("addressNow") as Boolean)
            (serviceOwn("expected") as ExpectedField).unknown() // a key the editor made: the keyboard's copy is lost
            assertFalse("the field read last held no address", call("addressNow") as Boolean)
        }
    }

    /** The text the `text` events of [action] show, after [LogMask], on a field started as [start] does with [withheld] and [initial]. */
    private fun loggedTexts(withheld: Boolean, initial: String = "", untold: Boolean = false, action: () -> Unit): List<String> {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start(withheld = withheld, initial = initial, untold = untold)
        val before = DebugLog.recentEvents().toSet()
        action()
        service.onFinishInputView(true)
        pause()
        val mask = LogMask()
        return DebugLog.recentEvents().filter { it !in before }.map { JSONObject(mask.maskLine(it)) }
            .filter { it.getString("e") == "text" }.map { it.optString("text") }
    }

    @Test
    fun `ordinary chat after the app's draft in an editor that keeps its text is logged readable`() {
        // The draft makes the field one that may hold an address; its text of several words is shown, as no address is in it.
        val texts = loggedTexts(withheld = true, initial = "hey") {
            pause()
            typeKeys(" how are you so ", Way())
        }
        assertTrue("the field's text was logged: $texts", texts.any { "how are you" in it })
    }

    @Test
    fun `ordinary chat where the editor did not tell the cursor is logged readable`() {
        val texts = loggedTexts(withheld = true, untold = true) { typeKeys("how are you so ", Way()) }
        assertTrue("the field's text was logged: $texts", texts.any { "how are you" in it })
    }

    @Test
    fun `the message after one with an address is logged readable in an editor that keeps its text`() {
        val texts = loggedTexts(withheld = true) {
            typeKeys("mail anna@zorbex.qrnt ", token)
            // The app sent the message (its own Send button): the field is empty.
            field.setText("")
            field.setSelection(0)
            report()
            pause()
            typeKeys("see you soon ", Way())
        }
        assertTrue("the next message was logged: $texts", texts.any { "see you soon" in it })
        assertTrue("no part of the address: $texts", texts.none { "zorbex" in it || "qrnt" in it })
    }

    // ------------------------------------------------------------------ #742: an editor that gives no text, the edit panel, a cursor not told

    @Test
    fun `an address typed in an editor that gives no text is hidden to its last word`() =
        checkTyped(Way(), blind = true) { typeKeys("mail anna@zorbex.qrnt hello ", Way()) }

    @Test
    fun `an address pasted in an editor that gives no text, then typed into, is hidden`() =
        checkTyped(token, letters = "jwkv", blind = true) {
            typeKeys("mail ", token)
            call("pasteToolbarText", "anna@zorbex.qrnt", false)
            report()
            pause()
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `an address already in an editor that gives no text, then typed into, is hidden`() =
        checkTyped(token, letters = "jwkv", blind = true, initial = "mail anna@zorbex.qrnt") {
            pause()
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `the edit panel's arrows back into an address typed, then typing, are hidden`() =
        checkTyped(token, letters = "jwkv", withheld = true) {
            typeKeys("mail anna@zorbex.qrnt hello ", token)
            repeat(7) { call("editAction", EditAction.LEFT) } // right behind "qrnt"; the test's field does not move for key events
            fieldChangedByKeys(field.text.toString(), field.text.indexOf("qrnt") + 4)
            typeKeys("jwkv so ", token)
        }

    @Test
    fun `an address pasted with the edit panel, then typed into, is hidden`() =
        checkTyped(token, letters = "jwkv", withheld = true) {
            typeKeys("mail ", token)
            service.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("", "anna@zorbex.qrnt"))
            call("editAction", EditAction.PASTE)
            assertTrue("pasted: ${field.text}", field.text.endsWith("anna@zorbex.qrnt"))
            report()
            pause()
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `the edit panel's Backspace back into an address already there, then typing, is hidden`() =
        checkTyped(token, letters = "jwkv", withheld = true, initial = "mail anna@zorbex.qrnt hello") {
            pause()
            typeKeys(" so ", token) // a white space typed: what follows is a token of its own
            repeat(10) { call("editAction", EditAction.BACKSPACE) } // " hello so "
            val kept = "mail anna@zorbex.qrnt"
            fieldChangedByKeys(kept, kept.length)
            typeKeys("jwkv so ", token)
        }

    @Test
    fun `an address typed where the editor did not tell the cursor is hidden`() =
        checkTyped(Way(), withheld = true, untold = true) { typeKeys("mail anna@zorbex.qrnt hello ", Way()) }

    @Test
    fun `an address pasted where the editor did not tell the cursor, then typed into, is hidden`() =
        checkTyped(token, letters = "jwkv", withheld = true, untold = true) {
            typeKeys("mail ", token)
            call("pasteToolbarText", "anna@zorbex.qrnt", false)
            report()
            pause()
            typeKeys("jwkv hello ", token)
        }

    @Test
    fun `a domain typed after a local part already there, the cursor not told, is hidden`() =
        checkTyped(token, letters = "jwkv", withheld = true, untold = true, initial = "mail anna") {
            pause()
            typeKeys("@jwkv.qrnt hello ", token)
        }

    @Test
    fun `the editor is read as often with Debug mode on as with the log off`() {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        val way = Way()
        fun readsPerKey(debug: Boolean): List<Int> {
            val counts = mutableListOf<Int>()
            start(debug = debug) { }
            val counter = reads
            "mail anna@zorbex.qrnt hello ".forEach { c ->
                val before = counter.get()
                typeKeys(c.toString(), way)
                counts.add(counter.get() - before)
            }
            keyboard.close()
            return counts
        }
        val off = readsPerKey(debug = false)
        val on = readsPerKey(debug = true)
        assertEquals("reads of the editor per key, log off and on", off, on)
        assertTrue("some reads happened", off.sum() > 0)
    }

    /** The lines Debug mode would write for [action] on a fresh field: the log's kept events, put through [LogMask] in order. */
    private fun session(withheld: Boolean = false, action: () -> Unit): List<String> {
        assumeTrue("the debug log exists in debug builds only", Distribution.DEBUG_MODE)
        start(withheld = withheld)
        val before = DebugLog.recentEvents().toSet()
        action()
        val mask = LogMask()
        return DebugLog.recentEvents().filter { it !in before }.map { mask.maskLine(it) }
    }

    private fun assertNoneOf(lines: List<String>, vararg parts: String) {
        assertTrue("events were logged", lines.isNotEmpty())
        for (line in lines) for (part in parts) {
            assertFalse("$part is left in $line", part in line.lowercase())
        }
    }

    private fun assertReadable(lines: List<String>, vararg words: String) {
        for (word in words) assertTrue("$word is not readable in any line", lines.any { word in it })
    }

    private fun press(key: SpecialKey) {
        call("timedKey", DynamicKeyboardView.KeyEvent(special = key))
        report()
        pause()
    }

    // ------------------------------------------------------------------ the keyboard and the field

    /** How many times the editor was asked for text, caps mode or the selection since [start]. */
    private val reads = java.util.concurrent.atomic.AtomicInteger()

    /**
     * A fresh keyboard and field. [withheld]: an editor that never gives its whole text (getExtractedText answers nothing), the
     * text around the cursor still (#742). [initial]: the text the field starts with, the cursor after it (the app's draft).
     * [blind]: an editor that gives no text but the word being composed, as a view on a plain BaseInputConnection that drops its text
     * at each commit.
     * [untold]: the editor does not tell where the cursor is as the field starts (initialSelStart and initialSelEnd are -1).
     */
    private fun start(
        debug: Boolean = true, withheld: Boolean = false, initial: String = "", blind: Boolean = false, untold: Boolean = false,
        prefs: (TypingPrefs) -> Unit = {},
    ) {
        reads.set(0)
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        prefs(TypingPrefs(service))
        field = EditText(keyboard.window).also {
            keyboard.window.addContentView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            it.setText(initial)
            it.setSelection(initial.length)
        }
        reportedStart = initial.length
        reportedEnd = initial.length
        info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            packageName = "org.example.chat"
            fieldId = 0x7f0a0042
            initialSelStart = if (untold) -1 else initial.length
            initialSelEnd = if (untold) -1 else initial.length
        }
        val base = field.onCreateInputConnection(EditorInfo())
        serviceField("mStartedInputConnection", object : android.view.inputmethod.InputConnectionWrapper(base, true) {
            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
                (if (blind) composingBefore() else super.getTextBeforeCursor(n, flags)).also { reads.incrementAndGet() }
            override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? =
                (if (blind) "" else super.getTextAfterCursor(n, flags)).also { reads.incrementAndGet() }
            override fun getSelectedText(flags: Int): CharSequence? = (if (blind) null else super.getSelectedText(flags)).also { reads.incrementAndGet() }
            override fun getCursorCapsMode(reqModes: Int): Int = super.getCursorCapsMode(reqModes).also { reads.incrementAndGet() }
            override fun getSurroundingText(before: Int, after: Int, flags: Int): android.view.inputmethod.SurroundingText? =
                (if (blind) null else super.getSurroundingText(before, after, flags)).also { reads.incrementAndGet() }
            override fun getExtractedText(request: android.view.inputmethod.ExtractedTextRequest?, flags: Int): android.view.inputmethod.ExtractedText? =
                (if (withheld || blind) null else super.getExtractedText(request, flags)).also { reads.incrementAndGet() }
        })
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (serviceOwn("correctors") as CorrectorRepository).get("en") != null }
        idle()
        if (debug) DebugLog.setEnabled(service, true)
    }

    /** What a plain BaseInputConnection holds before the cursor: the word still being composed, its text dropped at each commit. */
    private fun composingBefore(): CharSequence {
        val text = field.text
        val start = BaseInputConnection.getComposingSpanStart(text)
        val end = Selection.getSelectionEnd(text)
        return if (start in 0..end) text.subSequence(start, end) else ""
    }

    private fun type(text: String) = text.forEach { c ->
        call("timedKey", if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
        report()
        pause()
    }

    private fun moveCursor(at: Int) {
        field.setSelection(at)
        report()
        pause()
    }

    private fun report() {
        val text = field.text
        val start = Selection.getSelectionStart(text)
        val end = Selection.getSelectionEnd(text)
        if (start == reportedStart && end == reportedEnd) return
        service.onUpdateSelection(
            reportedStart, reportedEnd, start, end,
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        reportedStart = start
        reportedEnd = end
    }

    private fun pause() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    /** Every text in [v]: the values, the keys of maps, the items of lists. */
    private fun strings(v: Any?): List<String> = when (v) {
        is JSONObject -> v.keys().asSequence().toList().flatMap { listOf(it) + strings(v.get(it)) }
        is JSONArray -> (0 until v.length()).flatMap { strings(v.get(it)) }
        is String -> listOf(v)
        else -> emptyList()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun serviceOwn(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    private companion object {
        const val PAUSE_MS = 400L
        val DIGIT = Regex("""[\p{N}]""")
    }
}
