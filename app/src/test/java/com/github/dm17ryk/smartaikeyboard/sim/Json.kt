package com.github.dm17ryk.smartaikeyboard.sim

import java.util.Locale

/**
 * The little JSON the simulator needs: reading Debug-mode log lines and the fitted typist, and
 * writing the fit and the reports. JVM unit tests have no org.json (android.jar only stubs it).
 *
 * Objects read as [LinkedHashMap] (order kept), arrays as [List], numbers as [Double].
 */
internal object Json {

    fun parse(text: String): Any? = Parser(text).run {
        val value = value()
        skipSpace()
        if (pos != text.length) fail("trailing text")
        value
    }

    /** [value] as indented JSON; maps keep their order, doubles get at most [DECIMALS] decimals. */
    fun write(value: Any?): String = StringBuilder().also { write(it, value, 0) }.append('\n').toString()

    private const val DECIMALS = 4

    /** A chance as written: a small one keeps four digits, not four decimals, so it does not come out as none (#1193). */
    fun chance(p: Double): Any = if (p > 0 && p < 0.01) java.math.BigDecimal(p).round(java.math.MathContext(DECIMALS)).stripTrailingZeros() else p

    private fun write(out: StringBuilder, value: Any?, depth: Int) {
        when (value) {
            null -> out.append("null")
            is String -> quote(out, value)
            is Boolean, is Int, is Long -> out.append(value)
            is java.math.BigDecimal -> out.append(value.toPlainString())
            is Number -> out.append(number(value.toDouble()))
            is Map<*, *> -> block(out, '{', '}', value.entries.toList(), depth) { e ->
                quote(out, e.key.toString()); out.append(": "); write(out, e.value, depth + 1)
            }
            is Iterable<*> -> {
                val items = value.toList()
                // Numbers stay on one line ([0.1, 0.2]).
                if (items.all { it is Number }) {
                    items.joinTo(out, ", ", "[", "]") { number((it as Number).toDouble()) }
                } else {
                    block(out, '[', ']', items, depth) { write(out, it, depth + 1) }
                }
            }
            is DoubleArray -> write(out, value.toList(), depth)
            else -> quote(out, value.toString())
        }
    }

    private fun <T> block(out: StringBuilder, open: Char, close: Char, items: List<T>, depth: Int, item: (T) -> Unit) {
        if (items.isEmpty()) { out.append(open).append(close); return }
        out.append(open).append('\n')
        items.forEachIndexed { i, it ->
            out.append("  ".repeat(depth + 1))
            item(it)
            if (i < items.lastIndex) out.append(',')
            out.append('\n')
        }
        out.append("  ".repeat(depth)).append(close)
    }

    private fun number(d: Double): String = when {
        d.isNaN() || d.isInfinite() -> "null"
        d == Math.rint(d) && kotlin.math.abs(d) < 1e15 -> d.toLong().toString()
        else -> String.format(Locale.ROOT, "%.${DECIMALS}f", d).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
    }

    private fun quote(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) when (c) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            else -> if (c < ' ') out.append(String.format(Locale.ROOT, "\\u%04x", c.code)) else out.append(c)
        }
        out.append('"')
    }

    private class Parser(val text: String) {
        var pos = 0

        fun fail(why: String): Nothing = throw IllegalArgumentException("JSON: $why at $pos")

        fun skipSpace() { while (pos < text.length && text[pos].isWhitespace()) pos++ }

        fun value(): Any? {
            skipSpace()
            if (pos >= text.length) fail("unexpected end")
            return when (val c = text[pos]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else fail("unexpected '$c'")
            }
        }

        private fun obj(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++
            skipSpace()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipSpace()
                val key = string()
                skipSpace()
                expect(':')
                map[key] = value()
                skipSpace()
                if (peek() == ',') { pos++; continue }
                expect('}')
                return map
            }
        }

        private fun array(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++
            skipSpace()
            if (peek() == ']') { pos++; return list }
            while (true) {
                list += value()
                skipSpace()
                if (peek() == ',') { pos++; continue }
                expect(']')
                return list
            }
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (pos >= text.length) fail("unterminated string")
                val c = text[pos++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        val e = text.getOrNull(pos++) ?: fail("bad escape")
                        when (e) {
                            'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r')
                            'b' -> out.append('\b'); 'f' -> out.append('\u000C')
                            'u' -> {
                                if (pos + 4 > text.length) fail("bad \\u escape")
                                out.append(text.substring(pos, pos + 4).toInt(16).toChar()); pos += 4
                            }
                            else -> out.append(e)
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Double {
            val start = pos
            while (pos < text.length && (text[pos].isDigit() || text[pos] in "+-.eE")) pos++
            return text.substring(start, pos).toDoubleOrNull() ?: fail("bad number")
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) fail("expected $word")
            pos += word.length
            return value
        }

        private fun peek(): Char? = text.getOrNull(pos)

        private fun expect(c: Char) {
            if (peek() != c) fail("expected '$c'")
            pos++
        }
    }
}

/** Reading helpers for parsed [Json] maps. */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.obj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>
internal fun Map<String, Any?>.num(key: String): Double? = (this[key] as? Number)?.toDouble()
internal fun Map<String, Any?>.str(key: String): String? = this[key] as? String

/** Whether every one of [keys] is a string here (not missing, and not a number standing for a word). */
internal fun Map<String, Any?>.allText(vararg keys: String): Boolean = keys.all { this[it] is String }
internal fun Map<String, Any?>.list(key: String): List<Any?>? = this[key] as? List<Any?>
