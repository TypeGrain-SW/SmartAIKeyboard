package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Debug mode's own log leaves out of an event before it is written (#662): e-mail addresses
 * and every digit. An address becomes stars, one per character; a digit (of any script) or another
 * number sign (circled, superscript, a fraction, a Roman numeral) becomes one star; CJK numerals are
 * letters and stay. There are no exceptions for years, dates, times, versions or amounts: a number is whatever
 * the user typed, and nothing about typing mistakes needs its digits. Some apps use an ordinary text
 * field for an address or a PIN, so the field's privacy does not catch it.
 *
 * What counts as an address is one rule, whatever the characters ([AddressToken.isAddress]): a token, the text between
 * two white spaces, that holds an `@` (also `＠` and `﹫`) with a letter, a digit, a combining mark, a star or a symbol of a
 * local part (`_@site.com`) somewhere before it. The whole token becomes stars, the dots (`.` `。` `．` `｡`), `_`, quotes,
 * combining marks and a zero-width non-joiner in it included, and so does a token whose right side is still empty (the domain
 * is being typed); in Chinese, Japanese or Thai text without spaces, the address and the text glued to it that may be part of it,
 * not the text after a break before it or after its domain ([AddressToken.forEachAddress]). A token
 * with none of those before its `@` (a mention like `@name`, `(@name)`, `"@name"`, `**@name**`, `_@name_`, also a domain typed
 * before its local part) and a lone `@` are not addresses: a word that begins with an `@` stays readable, and so does all text
 * outside the token. The same rule is used for texts, for words and for the key state.
 *
 * Keys are logged one at a time, before the text they type exists, so they are hidden from two sources. The first is
 * the field: the keyboard marks every event of typed text (`ad`, see [AD_FIELD]) made while the token around the
 * cursor, as the keyboard's own copy of the field has it, is an address; each such event is masked from its own flag, so
 * a list that begins in the middle of an address (the events kept for a crash report, a new file) is masked too. The
 * second is the key stream: an `@` key starts an address, and every key that types something is hidden until white
 * space or Enter, a picked suggestion or a paste, or leaving the field ends it; a Delete right after the white space
 * that ended an address goes back into it. The second is the defence for what the first cannot tell (the field's text
 * is not known after some edits); in doubt a key is hidden, and the letters after a stale state are stars until the next
 * white space. What stays readable is the part of the address typed before its `@`, in the single key events, because
 * nothing says there yet that an address is coming; and a mention's letters.
 *
 * Numbers in the JSON (times, counts, offsets), the event's name and the fields the app itself fills
 * with its own names ([APP_FIELDS]: the app's package, a language code, a model) are not user
 * text and stay whole, and so does the `log_start` event, which ties a log to a build and a phone.
 *
 * [maskText] is pure. [maskLine] works on a whole JSON line of [DebugLog] and keeps state about the key
 * events (see there), so one instance belongs to one thread: the log's writer, or whoever reads the kept events.
 */
class LogMask {
    /** True from an `@` key until the white space, Enter, pick or paste that ends the address: every key that types is hidden. */
    private var inAddress = false

    /** An address was just ended by white space: a Delete goes back into it, and the first word after it has no readable context. */
    private var afterAddress = false

    /** The first word event after an address: its `context` and `next` are the address's last part. */
    private var contextDue = false

    /**
     * A key of the token being typed was a letter, a digit or a mark: an `@` now has a local part before it, and starts an address.
     * Without one (the last key was white space, the field was just started, or only `(` or a quote came before) the `@` is a mention
     * (`@name`, `(@name)`), which stays readable. True for a log that is read from the middle, where nothing is known of what came before.
     */
    private var tokenHasLocal = true

    /** The last key was white space: a Delete right after it goes back into the token that white space ended, and [spacedLocal] says whether it had a local part. */
    private var afterSpace = false
    private var spacedLocal = false

    /** A new field starts, or the log was paused or resumed: no address goes on from the last one. */
    fun reset() {
        inAddress = false
        afterAddress = false
        contextDue = false
        tokenHasLocal = false
        afterSpace = false
        spacedLocal = false
    }

    /**
     * [line] with every text in it masked by [maskText], keys of maps included; numbers, flags, the event
     * name `e` and the [APP_FIELDS] stay. Returns [line] itself when nothing needed masking, which is checked
     * without parsing it in the usual case.
     */
    fun maskLine(line: String): String {
        if (line.contains(START_EVENT)) return line
        // A field left for good (its input finished, or its text sent): no address goes on in the next one. The
        // snapshot of a keyboard that is only hidden (why "hidden") is no end: the user comes back to the same field.
        val fieldLeft = line.contains(TEXT_EVENT) && FIELD_LEFT.any { line.contains(it) }
        val isKey = line.contains(KEY_EVENT)
        val masked = if (isKey || line.contains(SLOW_KEY_EVENT)) maskKey(line, tracksState = isKey) else maskEvent(line)
        // Events that put a word into the text with no Space key after it (a picked suggestion, a phrase, a paste) end
        // an address that was going on, once their own line is masked.
        if (fieldLeft) {
            reset()
        } else if (!isKey && ENDERS.any { line.contains(it) }) {
            inAddress = false
            afterAddress = false
            contextDue = false
        }
        return masked
    }

    /** A key event ([tracksState]) or a slow_key report of one key: the key is hidden by the field's flag or the key state. */
    private fun maskKey(line: String, tracksState: Boolean): String {
        val k = keyOf(line)?.takeIf { it.isNotEmpty() } ?: return line
        if (k in AT_SIGNS) {
            if (tracksState) {
                if (tokenHasLocal) inAddress = true // an @ with no local part before it is a mention, not an address
                afterAddress = false
                afterSpace = false
            }
            return line
        }
        // White space typed as a text (a hardware or pasted key) ends an address as the Space key does.
        if (isSpecialName(k) || k.all(AddressToken::isSpace)) {
            if (tracksState) noteSpecial(if (k.all(AddressToken::isSpace)) "SPACE" else k)
            return line
        }
        val flagged = line.contains(AD_FLAG)
        val inToken = inAddress || flagged
        if (tracksState) {
            // A key of a token that is no address begins a new one; one of an address goes on with it.
            afterAddress = false
            afterSpace = false
            if (isLocalKey(k, line)) tokenHasLocal = true
            if (inToken) inAddress = true
        }
        if (!inToken && !hasNumeral(k)) return line // an ordinary letter or mark outside an address stays
        if (k == HIDDEN_KEY) return line // Never suggest hid it already, with its class
        val json = try {
            JSONObject(line)
        } catch (e: org.json.JSONException) {
            return line
        }
        val key = json.optString(KEY, "")
        json.put(KEY, HIDDEN_KEY)
        json.put(DumpScrubber.KEY_CLASS_FIELD, keyClass(key))
        return json.toString()
    }

    /**
     * A key that can be a part of a local part: a letter, digit or mark, also one that Never suggest hid (its class says so), or a
     * symbol a local part may be made of alone (`_`, `-`, `+`, ..., [AddressToken.isLocalSymbol], #742).
     */
    private fun isLocalKey(k: String, line: String): Boolean {
        if (k == HIDDEN_KEY) return line.contains("\"kc\":\"letter\"") || line.contains("\"kc\":\"digit\"")
        var i = 0
        while (i < k.length) {
            val cp = k.codePointAt(i)
            if (AddressToken.isLocalPartChar(cp) && cp != MASK.code || AddressToken.isLocalSymbol(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun hasNumeral(k: String): Boolean {
        var i = 0
        while (i < k.length) {
            val cp = k.codePointAt(i)
            if (isNumeral(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /** What a key that is no text does to the key state: white space ends an address, a Delete may go back into it, the rest changes nothing. */
    private fun noteSpecial(k: String) {
        when {
            k == "SPACE" || k == "ENTER" -> {
                spacedLocal = tokenHasLocal
                afterSpace = true
                tokenHasLocal = false
                if (inAddress) {
                    afterAddress = true
                    contextDue = true
                }
                inAddress = false
            }
            k.startsWith("DELETE") -> {
                if (afterSpace) tokenHasLocal = spacedLocal
                afterSpace = false
                if (afterAddress) {
                    inAddress = true
                    afterAddress = false
                    contextDue = false
                }
            }
        }
    }

    private fun maskEvent(line: String): String {
        val flagged = line.contains(AD_FLAG)
        // A word of an address is an event of its own for each part of it ("anna", "site", "com"), none of it
        // checked; and while the domain after an `@` key is typed, the strip's suggest events show it too.
        val addressWord = inAddress || flagged || line.contains(ADDRESS_WORD)
        val wordEvent = line.contains(WORD_EVENT) && !line.contains(ADDRESS_WORD)
        val starContext = contextDue && DebugLog.CONTEXT_FIELDS.any { line.contains("\"$it\":") }
        try {
            if (!addressWord && !starContext && !mayHold(line)) return line
            val json = try {
                JSONObject(line)
            } catch (e: org.json.JSONException) {
                return line
            }
            var changed = false
            val out = JSONObject()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = json.get(k)
                if (k in APP_FIELDS) {
                    out.put(k, v)
                    continue
                }
                val masked = when {
                    addressWord && k in DebugLog.WORD_FIELDS -> starAll(v)
                    starContext && k in DebugLog.CONTEXT_FIELDS -> starAll(v)
                    else -> maskValue(v)
                }
                if (masked !== v) changed = true
                out.put(k, masked)
            }
            return if (changed) out.toString() else line
        } finally {
            // The first word the user finished after an address has had its context starred.
            if (wordEvent && contextDue) contextDue = false
        }
    }

    /** Every text in [v] as stars of its length, in lists too: a part of an address, which is never a word of the dictionary. */
    private fun starAll(v: Any): Any = when (v) {
        is String -> stars(v)
        is JSONArray -> JSONArray().also { out -> for (i in 0 until v.length()) out.put(starAll(v.get(i))) }
        else -> v
    }

    private fun maskValue(v: Any): Any = when (v) {
        is String -> maskText(v)
        is JSONObject -> {
            val out = JSONObject()
            var changed = false
            v.keys().forEach { k ->
                val value = v.get(k)
                val masked = maskValue(value)
                var key = maskText(k)
                // Two keys that mask to the same stars must not overwrite each other.
                if (out.has(key)) {
                    var n = 2
                    while (out.has("$key#$n")) n++
                    key = "$key#$n"
                }
                if (masked !== value || key != k) changed = true
                out.put(key, masked)
            }
            if (changed) out else v
        }
        is JSONArray -> {
            val out = JSONArray()
            var changed = false
            for (i in 0 until v.length()) {
                val item = v.get(i)
                val masked = maskValue(item)
                if (masked !== item) changed = true
                out.put(masked)
            }
            if (changed) out else v
        }
        else -> v
    }

    companion object {
        private const val EVENT = "e"
        private const val TIME = "t"
        private const val START_EVENT = "\"e\":\"log_start\""
        private const val TEXT_EVENT = "\"e\":\"text\""
        private const val KEY_EVENT = "\"e\":\"key\""
        private const val SLOW_KEY_EVENT = "\"e\":\"slow_key\""

        /** The `why` of a text event that closes a field; "hidden" is a snapshot while the field stays open. */
        private val FIELD_LEFT = listOf("finish", "sent").map { "\"why\":\"$it\"" }
        private const val ADDRESS_WORD = "\"why\":\"address\""
        private const val WORD_EVENT = "\"e\":\"word\""

        private val ENDERS = listOf("pick", "cursor_pick", "phrase", "emoji", "merge", "clip_paste", "clip_history_paste").map { "\"e\":\"$it\"" }
        private const val KEY_FIELD = "\"k\":\""

        /** The field on an event of typed text made while the token around the cursor is an address ([AddressToken.around]). */
        const val AD_FIELD = "ad"
        private const val AD_FLAG = "\"ad\":true"

        /** [fields] with the address flag when [address]: for an event made from a word that was a part of an address, whatever the field is at then. */
        fun flagged(fields: List<Pair<String, Any?>>, address: Boolean): List<Pair<String, Any?>> =
            if (address) fields + (AD_FIELD to true) else fields
        private const val KEY = "k"
        private const val HIDDEN_KEY = "*"
        private const val MASK = '*'
        private const val MAX_KEY_NAME = 24

        /**
         * Fields of an event that the app fills with its own names, never with what the user typed: the
         * event's name and time, the app's package, a language code, a model, a font, a rule, an
         * outcome. A digit in them (`com.app2`, `gemma-3`) is part of the name and stays. A field that can
         * hold typed text or a name from the user (a word, the suggestion strip, a pasted link's file) never
         * belongs here; LogMaskFieldsTest keeps it so and lists where each name is used.
         */
        internal val APP_FIELDS = setOf(
            EVENT, TIME, "app", "lang", "mode", "model", "sha", "quant", "font", "packs", "engine", "recognizer",
            "rule", "rules", "tool", "error", "why", "what", "action", "outcome", "finish", "thermal", "stop",
            "problem", "item", "direction",
        )

        /** The at sign, its fullwidth form and its small form: all start the domain of an address. */
        private val AT_SIGNS = setOf("@", "＠", "﹫")

        /** The key in a key event [line], read without parsing it; null when there is none. */
        private fun keyOf(line: String): String? {
            val at = line.indexOf(KEY_FIELD)
            if (at < 0) return null
            val from = at + KEY_FIELD.length
            val end = line.indexOf('"', from)
            return if (end in from..from + MAX_KEY_NAME) line.substring(from, end) else null
        }

        /** A decimal digit (Nd) of any script, or another number sign: circled, superscript, a fraction, a Roman numeral (No, Nl). CJK numerals are letters and stay. */
        private fun isNumeral(cp: Int): Boolean = Character.getType(cp).let {
            it == Character.DECIMAL_DIGIT_NUMBER.toInt() || it == Character.LETTER_NUMBER.toInt() || it == Character.OTHER_NUMBER.toInt()
        }

        /** [text] with every address token ([AddressToken.isAddress]) as stars of its length and every digit and number sign ([isNumeral]) as one star. */
        fun maskText(text: String): String {
            if (!mayHold(text)) return text
            val noAddress = if (hasAt(text)) addressesToStars(text) else text
            return digitsToStars(noAddress)
        }

        /** The kind of a key text: "digit", "letter" or "symbol", by its code points. */
        private fun keyClass(k: String): String {
            var letter = false
            var digit = false
            var i = 0
            while (i < k.length) {
                val cp = k.codePointAt(i)
                if (isNumeral(cp)) digit = true else if (Character.isLetter(cp)) letter = true
                i += Character.charCount(cp)
            }
            return if (letter) "letter" else if (digit) "digit" else "symbol"
        }

        /** The name of a special key ([DynamicKeyboardView.SpecialKey] as the log writes it), never a typed text. */
        private fun isSpecialName(k: String): Boolean = k.length >= 3 && k.all { it in 'A'..'Z' || it == '_' }

        /** [text] with each address in it as stars ([AddressToken.forEachAddress]): a whole token, or in Chinese or Thai text the part of it that may be the address. */
        private fun addressesToStars(text: String): String {
            var out: StringBuilder? = null
            AddressToken.forEachAddress(text) { a, b ->
                val sb = out ?: StringBuilder(text).also { out = it }
                for (i in a until b) sb.setCharAt(i, MASK)
            }
            return out?.toString() ?: text
        }

        private fun hasAt(text: String): Boolean = text.any(AddressToken::isAt)

        /** One star for each code point that is a decimal digit (Unicode Nd, also outside the BMP). */
        private fun digitsToStars(text: String): String {
            if (text.none { it.isHighSurrogate() || isNumeral(it.code) }) return text
            val out = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                out.append(if (isNumeral(cp)) MASK else String(Character.toChars(cp)))
                i += Character.charCount(cp)
            }
            return out.toString()
        }

        private fun stars(s: String): String = String(CharArray(s.length) { MASK })

        /**
         * A cheap look before any parsing: an `@`, a digit, or a surrogate (a digit may be outside the
         * BMP). The leading `"t":` stamp of a line is a number too, so only what follows it is looked at.
         */
        internal fun mayHold(text: String): Boolean {
            var from = 0
            if (text.startsWith("{\"t\":")) from = text.indexOf(',').let { if (it < 0) text.length else it + 1 }
            for (i in from until text.length) {
                val c = text[i]
                if (c == '@' || c == '＠' || c == '﹫' || isNumeral(c.code) || c.isHighSurrogate()) return true
            }
            return false
        }
    }
}
