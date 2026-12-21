package com.github.dm17ryk.smartaikeyboard.engine.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The strict JSON reader of pack manifests (#476): JSON as RFC 8259 has it, nothing more. */
class StrictJsonTest {

    private fun refused(text: String) {
        try {
            StrictJson.parse(text)
            fail("read: $text")
        } catch (e: JsonException) {
            // expected
        }
    }

    @Test
    fun `reads every kind of value`() {
        val value = StrictJson.parse(
            """ { "s": "a\"b\\c\/\n\u00e9ё", "n": -12, "z": 0, "d": 1.5e2, "t": true, "f": false, "x": null,
                  "l": [1, [], {}], "o": {"k": "v"} } """,
        ) as Map<*, *>
        assertEquals("a\"b\\c/\néё", value["s"])
        assertEquals(-12L, value["n"])
        assertEquals(0L, value["z"])
        assertEquals(150.0, value["d"])
        assertEquals(true, value["t"])
        assertEquals(false, value["f"])
        assertTrue(value.containsKey("x"))
        assertNull(value["x"])
        assertFalse(value.containsKey("missing"))
        assertEquals(listOf(1L, emptyList<Any>(), emptyMap<String, Any>()), value["l"])
        assertEquals(mapOf("k" to "v"), value["o"])
    }

    @Test
    fun `objects keep their order`() {
        val keys = (StrictJson.parse("""{"ך":"כ","ם":"מ","ן":"נ","ף":"פ","ץ":"צ"}""") as Map<*, *>).keys.toList()
        assertEquals(listOf("ך", "ם", "ן", "ף", "ץ"), keys)
    }

    @Test
    fun `refuses what JSON does not allow`() {
        for (text in listOf(
            "", " ", "{", "}", "[1,]", "{\"a\":1,}", "{'a':1}", "{a:1}", "// c\n{}", "{} {}", "{}x",
            "01", "1.", ".5", "-", "+1", "1e", "0x10", "NaN", "tru", "nul",
            "\"a", "\"\\x\"", "\"\\u12\"", "\"\\u12G4\"", "\"a\tb\"", "\"a\nb\"",
            "[1 2]", "{\"a\" 1}", "{\"a\":}",
            "99999999999999999999",
        )) refused(text)
    }

    @Test
    fun `a key twice is an error, not the last one wins`() {
        refused("""{"a": 1, "a": 2}""")
        refused("""{"o": {"k": 1, "k": 1}}""")
    }

    @Test
    fun `nesting is bounded`() {
        val deep = "[".repeat(StrictJson.MAX_DEPTH) + "]".repeat(StrictJson.MAX_DEPTH)
        StrictJson.parse(deep)
        refused("[$deep]")
        refused("[".repeat(100_000))
    }

    @Test
    fun `an error says where`() {
        try {
            StrictJson.parse("""{"a": tru}""")
            fail()
        } catch (e: JsonException) {
            assertEquals(6, e.offset)
        }
    }
}
