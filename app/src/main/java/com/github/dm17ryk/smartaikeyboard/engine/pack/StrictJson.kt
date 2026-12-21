package com.github.dm17ryk.smartaikeyboard.engine.pack

/** Text that is not JSON as [StrictJson] reads it; [offset] is where in the text it went wrong. */
class JsonException(message: String, val offset: Int) : Exception("$message at offset $offset")

/**
 * A strict JSON reader (RFC 8259) for language-pack manifests (#476). The engine and its JVM tests
 * read the bundled manifests alike, and JVM unit tests have no org.json (android.jar only stubs it),
 * so the app's own small reader serves both.
 *
 * Strict: no comments, trailing commas, single quotes or text after the value; a key twice in one
 * object, a control character in a string and nesting deeper than [MAX_DEPTH] are errors too, so a
 * broken pack is refused rather than read some way.
 *
 * Objects read as [LinkedHashMap] (their order kept), arrays as [List], whole numbers as [Long],
 * other numbers as [Double]; JSON null is Kotlin null, so a key set to null and a missing key differ
 * ([Map.containsKey]).
 */
object StrictJson {
    /** Deeper than any manifest needs; it also bounds the recursion. */
    const val MAX_DEPTH = 16

    fun parse(text: String): Any? {
        val reader = Reader(text)
        reader.skipSpace()
        val value = reader.value(0)
        reader.skipSpace()
        if (reader.pos != text.length) reader.fail("text after the value")
        return value
    }

    private class Reader(private val text: String) {
        var pos = 0

        fun fail(message: String): Nothing = throw JsonException(message, pos)

        fun skipSpace() {
            while (pos < text.length && text[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
        }

        fun value(depth: Int): Any? {
            if (pos >= text.length) fail("unexpected end")
            return when (val c = text[pos]) {
                '{' -> obj(depth + 1)
                '[' -> array(depth + 1)
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) fail("unexpected text")
            pos += word.length
            return value
        }

        private fun expect(c: Char) {
            if (pos >= text.length || text[pos] != c) fail("expected '$c'")
            pos++
        }

        private fun obj(depth: Int): Map<String, Any?> {
            if (depth > MAX_DEPTH) fail("nested too deep")
            expect('{')
            val out = LinkedHashMap<String, Any?>()
            skipSpace()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return out
            }
            while (true) {
                skipSpace()
                val keyAt = pos
                if (pos >= text.length || text[pos] != '"') fail("expected a key")
                val key = string()
                if (key in out) throw JsonException("the key \"$key\" twice", keyAt)
                skipSpace()
                expect(':')
                skipSpace()
                out[key] = value(depth)
                skipSpace()
                if (pos < text.length && text[pos] == ',') {
                    pos++
                    continue
                }
                expect('}')
                return out
            }
        }

        private fun array(depth: Int): List<Any?> {
            if (depth > MAX_DEPTH) fail("nested too deep")
            expect('[')
            val out = ArrayList<Any?>()
            skipSpace()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                skipSpace()
                out += value(depth)
                skipSpace()
                if (pos < text.length && text[pos] == ',') {
                    pos++
                    continue
                }
                expect(']')
                return out
            }
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (pos >= text.length) fail("unterminated string")
                val c = text[pos++]
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> out.append(escape())
                    c < ' ' -> {
                        pos--
                        fail("a control character in a string")
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun escape(): Char {
            if (pos >= text.length) fail("unterminated string")
            return when (val c = text[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    if (pos + 4 > text.length) fail("a short \\u escape")
                    val hex = text.substring(pos, pos + 4)
                    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail("a bad \\u escape")
                    pos += 4
                    hex.toInt(16).toChar()
                }
                else -> {
                    pos--
                    fail("a bad escape '\\$c'")
                }
            }
        }

        /** `-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?`: a [Long] without fraction or exponent. */
        private fun number(): Any {
            val start = pos
            if (text[pos] == '-') pos++
            when {
                pos < text.length && text[pos] == '0' -> pos++
                pos < text.length && text[pos] in '1'..'9' -> skipDigits()
                else -> fail("a bad number")
            }
            var whole = true
            if (pos < text.length && text[pos] == '.') {
                pos++
                whole = false
                if (!skipDigits()) fail("a bad number")
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                whole = false
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                if (!skipDigits()) fail("a bad number")
            }
            val literal = text.substring(start, pos)
            if (!whole) return literal.toDouble()
            return literal.toLongOrNull() ?: throw JsonException("a number too large", start)
        }

        /** Skips digits; whether there was one. */
        private fun skipDigits(): Boolean {
            val start = pos
            while (pos < text.length && text[pos] in '0'..'9') pos++
            return pos > start
        }
    }
}
