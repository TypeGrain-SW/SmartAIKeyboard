package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Debug mode's own log leaves out of an event before it is written (#662): e-mail addresses
 * and every digit. An address becomes stars, one per character; a digit (of any script) becomes one
 * star. There are no exceptions for years, dates, times, versions or amounts: a number is whatever
 * the user typed, and nothing about typing mistakes needs its digits. Some apps use an ordinary text
 * field for an address or a PIN, so the field's privacy does not catch it.
 *
 * Numbers in the JSON (times, counts, offsets), the event's name and the fields the app itself fills
 * with its own names ([APP_FIELDS]: the app's package, a language code, a model, a file) are not user
 * text and stay whole, and so does the `log_start` event, which ties a log to a build and a phone.
 *
 * [maskText] is pure. [maskLine] works on a whole JSON line of [DebugLog] and keeps state about the key
 * events (see there), so one instance belongs to one thread: the log's writer.
 */
class LogMask {
    /** True from an `@` key to the end of the address typed after it ([keyAfterAt]). */
    private var inAddress = false

    /** A new field starts, or the log was paused or resumed: no address goes on from the last one. Writer thread. */
    fun reset() {
        inAddress = false
    }

    /**
     * [line] with every text in it masked by [maskText], keys of maps included; numbers, flags, the event
     * name `e` and the [APP_FIELDS] stay. Returns [line] itself when nothing needed masking, which is checked
     * without parsing it in the usual case.
     */
    fun maskLine(line: String): String {
        if (line.contains(START_EVENT)) return line
        if (line.contains(TEXT_EVENT)) inAddress = false // a field closed: no address goes on in the next one
        val isKey = line.contains(KEY_EVENT)
        // A key is looked at only while an address is going on, when it is the `@` or a digit: most key presses cost a scan.
        val typesKey = isKey && keyOf(line).let { k -> inAddress || (k != null && (k in AT_SIGNS || isOneDigit(k))) }
        if (isKey && !typesKey) return line // the other fields of a key event are numbers and names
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
            if (k in APP_FIELDS || (isKey && k == KEY)) { // a key is hidden by keyAfterAt, whole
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
        if (k in AT_SIGNS) {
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
        private const val KEY_FIELD = "\"k\":\""
        private const val KEY = "k"
        private const val HIDDEN_KEY = "*"
        private const val MASK = '*'

        /**
         * Fields of an event that the app fills with its own names, never with what the user typed: the
         * event's name and time, the app's package, a language code, a model, a file, a font, a rule, an
         * outcome. A digit in them (`com.app2`, `gemma-3`) is part of the name and stays.
         */
        private val APP_FIELDS = setOf(
            EVENT, TIME, "app", "lang", "mode", "file", "model", "sha", "font", "packs", "engine",
            "rule", "rules", "tool", "error", "why", "what", "action", "outcome", "finish", "thermal", "stop",
            "problem", "item", "direction", "shown",
        )

        /** The at sign, its fullwidth form and its small form: all start the domain of an address. */
        private val AT_SIGNS = setOf("@", "＠", "﹫")

        /**
         * An address, also while it is being typed: a part right before the `@` and, after it, what an
         * address has so far (nothing yet, `exa`, `example.co`). A lone `@` or one after a space is not.
         */
        private val ADDRESS = Regex("[\\p{L}\\p{N}._%+'’-]+[@＠﹫][\\p{L}\\p{N}-]*(?:\\.[\\p{L}\\p{N}-]+)*")

        /** The key in a key event [line], read without parsing it; null when there is none. */
        private fun keyOf(line: String): String? {
            val at = line.indexOf(KEY_FIELD)
            if (at < 0) return null
            val from = at + KEY_FIELD.length
            val end = line.indexOf('"', from)
            return if (end in from..from + 8) line.substring(from, end) else null
        }

        private fun isOneDigit(k: String): Boolean = k.isNotEmpty() && k.codePointCount(0, k.length) == 1 && Character.isDigit(k.codePointAt(0))

        /** [text] with every address as stars of its length and every digit of any script as one star. */
        fun maskText(text: String): String {
            if (!mayHold(text)) return text
            val noAddress = if (hasAt(text)) ADDRESS.replace(text) { stars(it.value) } else text
            return digitsToStars(noAddress)
        }

        private fun hasAt(text: String): Boolean = text.any { it == '@' || it == '＠' || it == '﹫' }

        /** One star for each code point that is a decimal digit (Unicode Nd, also outside the BMP). */
        private fun digitsToStars(text: String): String {
            if (text.none { it.isHighSurrogate() || Character.isDigit(it) }) return text
            val out = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                out.append(if (Character.isDigit(cp)) MASK else String(Character.toChars(cp)))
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
                if (c == '@' || c == '＠' || c == '﹫' || Character.isDigit(c) || c.isHighSurrogate()) return true
            }
            return false
        }
    }
}
