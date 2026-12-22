package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Debug mode's own log leaves out of an event before it is written (#662): e-mail addresses,
 * phone numbers and every run of four or more digits that is not a year or a part of a date or a
 * time (PINs, codes, card numbers). Each becomes stars, one per character, so only its length is
 * kept. Some apps use an ordinary text field for an address, so the field's privacy does not catch
 * it, and neither an address nor a number tells anything about typing mistakes.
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
     * [line] with every text in it masked by [maskText], keys of maps included; numbers, flags and the
     * event name `e` stay. Returns [line] itself when nothing needed masking, which is checked without
     * parsing it in the usual case.
     */
    fun maskLine(line: String): String {
        if (line.contains(TEXT_EVENT)) inAddress = false // a field closed: no address goes on in the next one
        // A key is looked at only while an address is going on, when it is the `@` or a digit: most key presses cost a scan.
        val typesKey = line.contains(KEY_EVENT) && keyOf(line).let { k -> inAddress || (k != null && (k in AT_SIGNS || isOneDigit(k))) }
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
        private const val TIME = "t"
        private const val EVENT = "e"
        private const val TEXT_EVENT = "\"e\":\"text\""
        private const val KEY_EVENT = "\"e\":\"key\""
        private const val KEY_FIELD = "\"k\":\""
        private const val KEY = "k"
        private const val HIDDEN_KEY = "*"
        private const val MASK = '*'

        /** The at sign, its fullwidth form and its small form: all start the domain of an address. */
        private val AT_SIGNS = setOf("@", "＠", "﹫")

        /** A run of digits this long is masked unless it is a year or a part of a date or time. */
        private const val MIN_RUN = 4

        /** Digits in all that make a phone number or a card number even when spaces and dashes cut them in groups. */
        private const val MIN_GROUPED = 7

        /** What may stand between the groups of one number: a space, a no-break or thin space, a dot, a hyphen, a slash. */
        private const val GAP = " \\u00A0\\u202F\\u2009.\\-/"

        /**
         * An address, also while it is being typed: a part right before the `@` and, after it, what an
         * address has so far (nothing yet, `exa`, `example.co`). A lone `@` or one after a space is not.
         */
        private val ADDRESS = Regex("[\\p{L}\\p{N}._%+'’-]+[@＠﹫][\\p{L}\\p{N}-]*(?:\\.[\\p{L}\\p{N}-]+)*")

        /**
         * One number: digits (of any script) in groups with one gap between two groups, a bracket round
         * a group, or a leading plus. It may touch letters (`tel89005553535`).
         */
        private val NUMBER = Regex("(?<!\\p{Nd})[+(]?\\p{Nd}+(?:(?:\\)[$GAP]?|[$GAP]\\(?|\\()\\p{Nd}+)*")

        private val GROUP = Regex("\\p{Nd}+")

        /** The key in a key event [line], read without parsing it; null when there is none. */
        private fun keyOf(line: String): String? {
            val at = line.indexOf(KEY_FIELD)
            if (at < 0) return null
            val from = at + KEY_FIELD.length
            val end = line.indexOf('"', from)
            return if (end in from..from + 8) line.substring(from, end) else null
        }

        private fun isOneDigit(k: String): Boolean = k.isNotEmpty() && k.codePointCount(0, k.length) == 1 && Character.isDigit(k.codePointAt(0))

        /** [text] with every address, phone number and long digit run as stars of the same length. */
        fun maskText(text: String): String {
            if (!mayHold(text)) return text
            val noAddress = ADDRESS.replace(text) { stars(it.value) }
            val out = StringBuilder(noAddress.length)
            var last = 0
            for (m in NUMBER.findAll(noAddress)) {
                val next = noAddress.getOrNull(m.range.last + 1)
                val colon = next == ':' && noAddress.getOrNull(m.range.last + 2)?.let { Character.isDigit(it) } == true
                val end = maskedLength(m.value, colon)
                if (end == 0) continue
                out.append(noAddress, last, m.range.first).append(stars(m.value.substring(0, end)))
                last = m.range.first + end
            }
            return if (last == 0) noAddress else out.append(noAddress, last, noAddress.length).toString()
        }

        /**
         * How much of [run] (a [NUMBER]) is to be stars, from its start: all, some, or 0. A year, a date, a
         * time, a version, an IP address, a decimal, a number in thousands (`1 500 000`) and a count of
         * single digits stay; so does anything shorter than [MIN_RUN] digits. [beforeTime]: the run is
         * followed by `:` and a digit, so its last group is the hours of a time, not a part of it.
         */
        private fun maskedLength(run: String, beforeTime: Boolean): Int {
            var groups = GROUP.findAll(run).toList()
            if (beforeTime && groups.size > 1 && gap(run, groups[groups.size - 2], groups.last()).all { it == ' ' }) groups = groups.dropLast(1)
            val digits = groups.map { it.value }
            val end = groups.last().range.last + 1
            val lead = run.substring(0, groups.first().range.first)
            val gaps = groups.zipWithNext { a, b -> gap(run, a, b) }
            val total = digits.sumOf { it.length }
            val keep = when {
                total < MIN_RUN -> true
                digits.size == 1 -> isYear(digits[0])
                isDate(digits, gaps) -> true
                digits.all { it.length == 1 } -> true
                lead.isEmpty() && digits.size == 2 && gaps[0] == "." -> true // a decimal
                lead.isEmpty() && digits.size >= 3 && gaps.all { it == "." } && digits.all { it.length <= 3 } -> true // a version, an IP address
                lead.isEmpty() && inThousands(digits, gaps) -> true
                else -> total < MIN_GROUPED && digits.none { it.length >= MIN_RUN && !isYear(it) }
            }
            return if (keep) 0 else end
        }

        private fun gap(run: String, a: MatchResult, b: MatchResult): String = run.substring(a.range.last + 1, b.range.first)

        /** A plain year, 1900 to 2099. */
        private fun isYear(group: String): Boolean = group.length == 4 && group.toIntOrNull()?.let { it in 1900..2099 } == true

        /** Three groups round the same `.`, `-` or `/`: year-month-day, day-month-year or month-day-year. */
        private fun isDate(g: List<String>, gaps: List<String>): Boolean {
            if (g.size != 3 || gaps[0] != gaps[1] || gaps[0] !in listOf(".", "-", "/")) return false
            val (a, b, c) = g.map { it.toIntOrNull() ?: return false }
            val first = g[0].length
            return when {
                first == 4 -> g[1].length <= 2 && g[2].length <= 2 && b in 1..12 && c in 1..31
                first <= 2 && g[1].length <= 2 && g[2].length in listOf(2, 4) -> a in 1..31 && b in 1..31 && (a <= 12 || b <= 12)
                else -> false
            }
        }

        /** `1 500 000`: one to three digits, then groups of three, round the same space or dot. */
        private fun inThousands(g: List<String>, gaps: List<String>): Boolean =
            g.size >= 2 && g[0].length in 1..3 && g.drop(1).all { it.length == 3 } &&
                gaps.distinct().size == 1 && gaps[0].length == 1 && gaps[0][0] in "    "

        private fun stars(s: String): String = String(CharArray(s.length) { MASK })

        /**
         * A cheap look before any regex: an `@`, or enough digits in a row (gaps between them allowed). The
         * leading `"t":` stamp of a line is a long number too, so [maskLine] checks only what follows it.
         */
        internal fun mayHold(text: String): Boolean {
            var from = 0
            if (text.startsWith("{\"t\":")) from = text.indexOf(',').let { if (it < 0) text.length else it + 1 }
            var digits = 0
            for (i in from until text.length) {
                val c = text[i]
                if (c == '@' || c == '＠' || c == '﹫') return true
                if (Character.isDigit(c)) {
                    if (++digits >= MIN_RUN) return true
                } else if (c != ' ' && c != ' ' && c != ' ' && c != ' ' && c != '.' && c != '-' && c != '/' && c != '(' && c != ')' && c != '+') {
                    digits = 0
                }
            }
            return false
        }
    }
}
