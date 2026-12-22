package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Debug mode's own log leaves out of an event before it is written (#662): e-mail addresses,
 * phone numbers and long digit runs such as card numbers. Each becomes stars, one per character, so
 * only its length is kept. Some apps use an ordinary text field for an address, so the field's
 * privacy does not catch it, and an address tells nothing about typing mistakes.
 *
 * [maskText] is pure. [maskLine] works on a whole JSON line of [DebugLog] and keeps state about the key
 * events (see there), so one instance belongs to one thread: the log's writer.
 */
class LogMask {
    /** True from an `@` key to the end of the address typed after it ([event]). */
    private var inAddress = false

    /**
     * [line] with every text in it masked by [maskText], keys of maps included; numbers, flags and the
     * event name `e` stay. Returns [line] itself when nothing needed masking, which is checked without
     * parsing it in the usual case.
     */
    fun maskLine(line: String): String {
        if (line.contains(TEXT_EVENT)) inAddress = false // a field closed: no address goes on in the next one
        // A key is looked at only while an address is going on or when it is the `@`: most key presses cost a scan.
        val typesKey = line.contains(KEY_EVENT) && (inAddress || line.contains(AT_KEY) || isDigitKey(line))
        if (!typesKey && !mayHold(line)) return line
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
            if (k == EVENT || k == TIME) {
                out.put(k, v)
                continue
            }
            val masked = maskValue(v)
            if (masked !== v) changed = true
            out.put(k, masked)
        }
        if (typesKey) changed = keyAfterAt(out) || changed
        return if (changed) out.toString() else line
    }

    /**
     * What the `key` events would spell one key at a time, which the text events no longer hold. Every
     * digit key becomes [HIDDEN_KEY] with its class beside it, as for the Never suggest words (#45), so a
     * phone or card number typed by hand is not in the log; the typing analysis only needs a digit's
     * class (a digit ends a word), not which digit it was. The letters typed after an `@` key are the
     * address's domain and become the same, until a key that cannot be in an address. The part before the
     * `@` was already logged when the `@` came, so it stays, and so do the `@`, the dots, the offsets
     * and the times.
     */
    private fun keyAfterAt(event: JSONObject): Boolean {
        val k = event.optString(KEY, "")
        if (k == "@") {
            inAddress = true
            return false
        }
        val single = k.length == 1 || (k.length == 2 && k[0].isHighSurrogate())
        val letter = single && k.any(Char::isLetter)
        val digit = single && k.any(Char::isDigit)
        if (digit || (inAddress && letter)) {
            event.put(KEY, HIDDEN_KEY)
            event.put(DumpScrubber.KEY_CLASS_FIELD, if (letter) "letter" else "digit")
            return true
        }
        if (inAddress && k != "." && k != "-" && k != "_") inAddress = false
        return false
    }

    private fun maskValue(v: Any): Any = when (v) {
        is String -> maskText(v)
        is JSONObject -> {
            val out = JSONObject()
            var changed = false
            v.keys().forEach { k ->
                val value = v.get(k)
                val masked = maskValue(value)
                val key = maskText(k)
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
        private const val TIME = "t"
        private const val EVENT = "e"
        private const val TEXT_EVENT = "\"e\":\"text\""
        private const val KEY_EVENT = "\"e\":\"key\""
        private const val AT_KEY = "\"k\":\"@\""
        private const val KEY_FIELD = "\"k\":\""
        private const val KEY = "k"
        private const val HIDDEN_KEY = "*"
        private const val MASK = '*'

        /** Digits that make a run a phone number or a card number rather than a count or a price. */
        private const val MIN_DIGITS = 7

        /**
         * An address, also while it is being typed: a part right before the `@` and, after it, what an
         * address has so far (nothing yet, `exa`, `example.co`). A lone `@` or one after a space is not.
         */
        private val ADDRESS = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]*(?:\\.[\\p{L}\\p{N}-]+)*")

        /** A run of digits that may have spaces, hyphens, brackets or a leading plus inside, to be counted. */
        private val NUMBER = Regex("(?<![\\p{L}\\p{N}])\\+?[\\d(][\\d ()\\-]*\\d")

        private val ISO_DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

        /** Whether the key event [line] is a press of one digit key: `"k":"5"`, checked without parsing the line. */
        private fun isDigitKey(line: String): Boolean {
            val at = line.indexOf(KEY_FIELD)
            if (at < 0) return false
            val from = at + KEY_FIELD.length
            val end = line.indexOf('"', from)
            return end > from && end - from <= 2 && line.substring(from, end).let { it.codePointCount(0, it.length) == 1 && Character.isDigit(it.codePointAt(0)) }
        }

        /** [text] with every address, phone number and long digit run as stars of the same length. */
        fun maskText(text: String): String {
            if (!mayHold(text)) return text
            val noAddress = ADDRESS.replace(text) { stars(it.value) }
            return NUMBER.replace(noAddress) { m ->
                if (m.value.count(Char::isDigit) < MIN_DIGITS || ISO_DATE.matches(m.value)) m.value else stars(m.value)
            }
        }

        private fun stars(s: String): String = String(CharArray(s.length) { MASK })

        /**
         * A cheap look before any regex: an `@`, or enough digits and separators in a row. The leading
         * `"t":` stamp of a line is a long number too, so [maskLine] checks only what follows it.
         */
        internal fun mayHold(text: String): Boolean {
            var from = 0
            if (text.startsWith("{\"t\":")) from = text.indexOf(',').let { if (it < 0) text.length else it + 1 }
            var digits = 0
            for (i in from until text.length) {
                val c = text[i]
                if (c == '@') return true
                if (c in '0'..'9') {
                    if (++digits >= MIN_DIGITS) return true
                } else if (c != ' ' && c != '-' && c != '(' && c != ')' && c != '+') {
                    digits = 0
                }
            }
            return false
        }
    }
}
