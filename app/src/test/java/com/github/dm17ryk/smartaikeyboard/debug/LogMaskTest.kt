package com.github.dm17ryk.smartaikeyboard.debug

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Debug mode's own log keeps no e-mail address, phone number or card-like digit run (#662). Test texts are made up. */
@RunWith(RobolectricTestRunner::class)
class LogMaskTest {

    private fun stars(n: Int) = "*".repeat(n)

    @Test
    fun `an address in the middle of a sentence keeps only its length`() {
        val address = "anna.k+shop@example.co.uk"
        assertEquals("write to ${stars(address.length)}, please", LogMask.maskText("write to $address, please"))
    }

    @Test
    fun `an address being typed is masked from its first character`() {
        assertEquals(stars(5), LogMask.maskText("name@"))
        assertEquals(stars(8), LogMask.maskText("name@exa"))
        assertEquals("mail ${stars(12)}.", LogMask.maskText("mail name@example."))
    }

    @Test
    fun `an address in another script is masked too`() {
        val address = "анна@пример.рф"
        assertEquals(stars(address.length), LogMask.maskText(address))
    }

    @Test
    fun `a phone number with spaces, brackets or hyphens keeps only its length`() {
        assertEquals("call ${stars(15)} today", LogMask.maskText("call +1 415 555 0132 today"))
        assertEquals("call ${stars(14)}.", LogMask.maskText("call (415) 555-0132."))
        assertEquals(stars(11), LogMask.maskText("89005553535"))
    }

    @Test
    fun `a sixteen digit number is masked with or without groups`() {
        assertEquals(stars(16), LogMask.maskText("4111111111111111"))
        assertEquals("card ${stars(19)}", LogMask.maskText("card 4111 1111 1111 1111"))
        assertEquals(stars(19), LogMask.maskText("4111-1111-1111-1111"))
    }

    @Test
    fun `ordinary text with an at sign or numbers stays readable`() {
        listOf(
            "meet @ 5pm", "@john said hi", "tag @", "email me", "3.5 and 1,000", "2026-12-22", "at 10:30",
            "call 555-01", "version 1.2.3", "100%", "room 12, floor 3", "a @ b", "price: 4999", "x=12345",
        ).forEach { assertEquals(it, LogMask.maskText(it)) }
    }

    @Test
    fun `a line keeps its stamp, its name, numbers and every text that is not private`() {
        val line = """{"t":1766400000123,"e":"word","typed":"hello","n":4,"ok":true,"d":1.5,"list":["a","b"]}"""
        assertSame(line, LogMask().maskLine(line))
    }

    @Test
    fun `the text of a field loses its address and keeps the rest`() {
        val line = JSONObject()
            .put("t", 1766400000123L).put("e", "text").put("app", "com.shop")
            .put("text", "login anna@example.com or call +49 30 1234 5678 ok").put("n", 3).toString()
        val out = JSONObject(LogMask().maskLine(line))
        assertEquals(1766400000123L, out.getLong("t"))
        assertEquals("text", out.getString("e"))
        assertEquals("com.shop", out.getString("app"))
        assertEquals("login ${stars(16)} or call ${stars(16)} ok", out.getString("text"))
        assertEquals(3, out.getInt("n"))
    }

    @Test
    fun `word, suggest, learn_fix and clip_paste fields are masked in lists and maps too`() {
        val mask = LogMask()
        val word = JSONObject(mask.maskLine(JSONObject().put("t", 1L).put("e", "word").put("typed", "anna@example.com").toString()))
        assertEquals(stars(16), word.getString("typed"))
        val suggest = JSONObject(
            mask.maskLine("""{"t":1,"e":"suggest","candidates":[["anna@exa","X",1.5,0],["anna","Y",1.0,1]],"counts":{"bob@x.org":2}}"""),
        )
        assertEquals(stars(8), suggest.getJSONArray("candidates").getJSONArray(0).getString(0))
        assertEquals("anna", suggest.getJSONArray("candidates").getJSONArray(1).getString(0))
        assertEquals(2, suggest.getJSONObject("counts").getInt(stars(9)))
        val fix = JSONObject(mask.maskLine("""{"t":1,"e":"learn_fix","from":"4111111111111111","to":"ok"}"""))
        assertEquals(stars(16), fix.getString("from"))
        assertEquals("ok", fix.getString("to"))
        val paste = JSONObject(mask.maskLine("""{"t":1,"e":"clip_paste","text":"bob@x.org"}"""))
        assertEquals(stars(9), paste.getString("text"))
    }

    @Test
    fun `keys typed after an at sign are hidden until the address ends`() {
        val mask = LogMask()
        fun key(k: String) = JSONObject(mask.maskLine("""{"t":1766400000123,"e":"key","k":"$k","mode":"ALPHA","dx":0.5,"dy":-1.25,"hold":80,"row":"top"}"""))
        assertEquals("a", key("a").getString("k"))
        assertEquals("@", key("@").getString("k"))
        val e = key("e")
        assertEquals("*", e.getString("k"))
        assertEquals("letter", e.getString("kc"))
        assertEquals("the offsets stay", 0.5, e.getDouble("dx"), 0.0)
        assertEquals("top", e.getString("row"))
        assertEquals("*", key("x").getString("k"))
        assertEquals(".", key(".").getString("k"))
        val digit = key("9")
        assertEquals("*", digit.getString("k"))
        assertEquals("digit", digit.getString("kc"))
        assertEquals("a space ends the address", " ", key(" ").getString("k"))
        assertEquals("the next word is typed as before", "h", key("h").getString("k"))
    }

    private fun keyLine(k: String, t: Long = 1766400000123L) =
        """{"t":$t,"e":"key","k":"$k","mode":"ALPHA","dx":0.5,"dy":-1.25,"hold":80,"row":"top"}"""

    @Test
    fun `a sixteen digit number typed key by key is not in the keys`() {
        val mask = LogMask()
        val typed = "4111111111111111"
        val written = typed.map { JSONObject(mask.maskLine(keyLine(it.toString()))) }
        assertEquals(List(16) { "*" }, written.map { it.getString("k") })
        assertEquals(List(16) { "digit" }, written.map { it.getString("kc") })
        assertEquals("what the analysis needs stays", 0.5, written[7].getDouble("dx"), 0.0)
        assertEquals(80, written[7].getInt("hold"))
        assertEquals("top", written[7].getString("row"))
        assertEquals(1766400000123L, written[7].getLong("t"))
        assertEquals("a letter before or after is as it was", "a", JSONObject(mask.maskLine(keyLine("a"))).getString("k"))
    }

    @Test
    fun `name@site typed key by key keeps the part before the at sign and hides the rest`() {
        val mask = LogMask()
        val written = "name@site".map { JSONObject(mask.maskLine(keyLine(it.toString()))).getString("k") }
        // The part before the @ is already written when the @ comes: the limit that the policy states.
        assertEquals(listOf("n", "a", "m", "e", "@", "*", "*", "*", "*"), written)
    }

    @Test
    fun `a digit key is hidden outside an address and does not end or start one`() {
        val mask = LogMask()
        assertEquals("*", JSONObject(mask.maskLine(keyLine("7"))).getString("k"))
        assertEquals("a letter after a digit is not in an address", "x", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
    }

    @Test
    fun `a text event ends an address, so the next field starts clean`() {
        val mask = LogMask()
        mask.maskLine("""{"t":1,"e":"key","k":"@","mode":"ALPHA"}""")
        mask.maskLine("""{"t":2,"e":"text","text":"ok"}""")
        assertEquals("h", JSONObject(mask.maskLine("""{"t":3,"e":"key","k":"h","mode":"ALPHA"}""")).getString("k"))
    }

    @Test
    fun `a key outside an address is not parsed at all`() {
        val line = """{"t":1766400000123,"e":"key","k":"a","mode":"ALPHA","dx":0.5,"dy":-1.25,"hold":80}"""
        assertSame(line, LogMask().maskLine(line))
    }

    @Test
    fun `a line that is not JSON is passed on as it is`() {
        assertEquals("{broken @", LogMask().maskLine("{broken @"))
    }
}
