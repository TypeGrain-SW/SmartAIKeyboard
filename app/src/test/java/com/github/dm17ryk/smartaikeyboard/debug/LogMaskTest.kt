package com.github.dm17ryk.smartaikeyboard.debug

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Debug mode's own log keeps no e-mail address and no digit (#662). Test texts are made up. */
@RunWith(RobolectricTestRunner::class)
class LogMaskTest {

    private fun stars(n: Int) = "*".repeat(n)

    @Test
    fun `an address in the middle of a sentence keeps only its length`() {
        val address = "anna.k+shop@example.co.uk"
        assertEquals("the token with its comma is stars", "write to ${stars(address.length + 1)} please", LogMask.maskText("write to $address, please"))
    }

    @Test
    fun `an address being typed is masked from its first character`() {
        assertEquals(stars(5), LogMask.maskText("name@"))
        assertEquals(stars(8), LogMask.maskText("name@exa"))
        assertEquals("mail ${stars(13)}", LogMask.maskText("mail name@example."))
    }

    @Test
    fun `an address in another script is masked too`() {
        val address = "анна@пример.рф"
        assertEquals(stars(address.length), LogMask.maskText(address))
    }

    @Test
    fun `every digit becomes one star, whatever the number is`() {
        assertEquals("call +* *** *** **** today", LogMask.maskText("call +1 415 555 0132 today"))
        assertEquals("call (***) ***-****.", LogMask.maskText("call (415) 555-0132."))
        assertEquals(stars(11), LogMask.maskText("89005553535"))
        assertEquals(stars(16), LogMask.maskText("4111111111111111"))
        assertEquals("card **** **** **** ****", LogMask.maskText("card 4111 1111 1111 1111"))
        assertEquals("code **** sent", LogMask.maskText("code 4827 sent"))
        assertEquals("tel" + stars(11), LogMask.maskText("tel89005553535"))
        assertEquals("a" + stars(4) + "b", LogMask.maskText("a4827b"))
    }

    @Test
    fun `short numbers, years, dates, times, versions and amounts are stars too`() {
        assertEquals("meet @ *pm", LogMask.maskText("meet @ 5pm"))
        assertEquals("room **, floor *", LogMask.maskText("room 12, floor 3"))
        assertEquals("in **** we", LogMask.maskText("in 2026 we"))
        assertEquals("**-**-****", LogMask.maskText("22-12-2026"))
        assertEquals("at **:** on ** Dec ****", LogMask.maskText("at 10:30 on 22 Dec 2026"))
        assertEquals("*.*.*", LogMask.maskText("1.2.3"))
        assertEquals("***.***.*.*", LogMask.maskText("192.168.1.1"))
        assertEquals("*.* and *,***", LogMask.maskText("3.5 and 1,000"))
        assertEquals("*** ***", LogMask.maskText("600 123"))
        assertEquals("***.***.***", LogMask.maskText("600.123.456"))
        assertEquals("***-***", LogMask.maskText("415-555"))
    }

    @Test
    fun `text with no digit and no at sign stays as it is`() {
        listOf("meet @ five", "@john said hi", "tag @", "email me", "a @ b").forEach {
            assertEquals(it, LogMask.maskText(it))
        }
    }

    @Test
    fun `digits of every script are stars, one for each digit, also outside the BMP`() {
        assertEquals(stars(10), LogMask.maskText("\u0660\u0669\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668")) // Arabic-Indic
        assertEquals(stars(4), LogMask.maskText("\u06F0\u06F9\u06F1\u06F2")) // Persian
        assertEquals(stars(4), LogMask.maskText("\u0966\u096F\u0967\u0968")) // Devanagari
        assertEquals(stars(3), LogMask.maskText("\uFF10\uFF19\uFF11")) // fullwidth
        assertEquals("a" + stars(3) + "b", LogMask.maskText("a" + String(Character.toChars(0x1D7CE)) + String(Character.toChars(0x1D7CF)) + String(Character.toChars(0x1D7D8)) + "b")) // mathematical bold digits
        assertEquals("x" + stars(2), LogMask.maskText("x" + String(Character.toChars(0x1D7D9)) + "\u0663"))
    }

    @Test
    fun `the suggestion strip of a suggest and a cursor_word event is masked`() {
        val suggest = JSONObject(LogMask().maskLine("""{"t":1,"e":"suggest","word":"4827","shown":["4827","anna@site.com"],"lang":"en"}"""))
        assertEquals(stars(4), suggest.getString("word"))
        assertEquals(stars(4), suggest.getJSONArray("shown").getString(0))
        assertEquals(stars(13), suggest.getJSONArray("shown").getString(1))
        val cursor = JSONObject(LogMask().maskLine("""{"t":1,"e":"cursor_word","word":"a1","shown":["a1b"],"at":3}"""))
        assertEquals(stars(1).let { "a$it" }, cursor.getString("word"))
        assertEquals("a*b", cursor.getJSONArray("shown").getString(0))
    }

    @Test
    fun `each part of an address is a word event of its own and is stars`() {
        val line = """{"t":1,"e":"word","typed":"site","n":3,"len":4,"committed":"site","candidates":null,"why":"address","lang":"en"}"""
        val out = JSONObject(LogMask().maskLine(line))
        assertEquals(stars(4), out.getString("typed"))
        assertEquals(stars(4), out.getString("committed"))
        assertEquals("address", out.getString("why"))
        assertEquals(4, out.getInt("len"))
        val plain = """{"t":1,"e":"word","typed":"site","n":3,"len":4,"why":null,"lang":"en"}"""
        assertEquals("site", JSONObject(LogMask().maskLine(plain)).getString("typed"))
    }

    @Test
    fun `the strip's words are stars while the domain after an at sign is typed`() {
        val mask = LogMask()
        val suggest = """{"t":1,"e":"suggest","word":"site","shown":["sure","site"],"auto":null,"lang":"en"}"""
        assertEquals("a word before any at sign is as it was", "site", JSONObject(mask.maskLine(suggest)).getString("word"))
        mask.maskLine(keyLine("@"))
        val inside = JSONObject(mask.maskLine(suggest))
        assertEquals(stars(4), inside.getString("word"))
        assertEquals(stars(4), inside.getJSONArray("shown").getString(0))
        assertEquals("en", inside.getString("lang"))
        mask.maskLine(keyLine(" "))
        assertEquals("the next word is as it was", "site", JSONObject(mask.maskLine(suggest)).getString("word"))
    }

    @Test
    fun `keys that only change the page, shift or the cursor leave the address going`() {
        val mask = LogMask()
        mask.maskLine(keyLine("@"))
        listOf("MODE_NUM", "MODE_ALPHA", "SHIFT", "DELETE", "DELETE_WORD", "CURSOR_LEFT", "LANG").forEach {
            mask.maskLine(keyLine(it))
            assertEquals("after $it", "*", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
        }
        mask.maskLine(keyLine("SPACE"))
        assertEquals("a Space ends it", "x", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
    }

    @Test
    fun `a pick, a phrase or a paste ends the address, a finished word does not`() {
        val suggest = """{"t":1,"e":"suggest","word":"hello","shown":["hello"],"lang":"en"}"""
        listOf(
            """{"t":1,"e":"pick","typed":"joh","picked":"john","len":3}""",
            """{"t":1,"e":"cursor_pick","typed":"joh","picked":"john"}""",
            """{"t":1,"e":"phrase","typed":"joh","phrase":"john"}""",
            """{"t":1,"e":"clip_paste","chars":4}""",
        ).forEach { ender ->
            val mask = LogMask()
            mask.maskLine(keyLine("@"))
            val out = mask.maskLine(ender)
            assertFalse("the ender's own line is masked: $out", "john" in out || "\"joh\"" in out)
            assertEquals("after $ender", "hello", JSONObject(mask.maskLine(suggest)).getString("word"))
        }
        val mask = LogMask()
        mask.maskLine(keyLine("@"))
        mask.maskLine("""{"t":1,"e":"word","typed":"site","why":"address","n":1}""")
        assertEquals("a part of an address does not end it", stars(5), JSONObject(mask.maskLine(suggest)).getString("word"))
    }

    @Test
    fun `a word event that was not checked, a fragment or a word with marks does not end the address`() {
        val suggest = """{"t":1,"e":"suggest","word":"site","shown":["site"],"lang":"en"}"""
        listOf("off", "fragment", "marks").forEach { why ->
            val mask = LogMask()
            mask.maskLine(keyLine("@"))
            val word = JSONObject(mask.maskLine("""{"t":1,"e":"word","typed":"site","why":"$why","n":1}"""))
            assertEquals("the word itself is stars for $why", stars(4), word.getString("typed"))
            assertEquals("still in the address after $why", stars(4), JSONObject(mask.maskLine(suggest)).getString("word"))
        }
    }

    @Test
    fun `circled, superscript, fraction and Roman number signs are stars, CJK numerals stay`() {
        assertEquals(stars(3), LogMask.maskText("①²½")) // circled one, superscript two, one half
        assertEquals("room " + stars(2), LogMask.maskText("room ⅧⅠ")) // Roman numerals
        assertEquals("一二三", LogMask.maskText("一二三")) // CJK numerals are letters
        val key = JSONObject(LogMask().maskLine("""{"t":1766400000123,"e":"key","k":"²","mode":"NUM","row":"top"}"""))
        assertEquals("*", key.getString("k"))
        assertEquals("digit", key.getString("kc"))
    }

    @Test
    fun `no digit of any script is left in the texts of an event, nested or not`() {
        val digits = "7\u0663\u06F4\u0967\uFF15" + String(Character.toChars(0x1D7D9))
        val digitRegex = Regex("\\p{Nd}")
        val events = listOf("text", "word", "suggest", "pick", "learn_fix", "clip_paste", "emoji", "phrase")
        for (event in events) {
            val line = JSONObject().put("t", 1766400000123L).put("e", event)
                .put("typed", "a${digits}b").put("text", "x${digits}y")
                .put("candidates", org.json.JSONArray().put(org.json.JSONArray().put("c${digits}").put("D").put(1.5).put(0)))
                .put("counts", JSONObject().put("k${digits}", 2))
                .put("nested", JSONObject().put("deep", org.json.JSONArray().put("z${digits}"))).put("n", 7).toString()
            val out = LogMask().maskLine(line)
            val strings = JSONObject(out).let { o ->
                listOf(o.getString("typed"), o.getString("text"), o.getJSONArray("candidates").getJSONArray(0).getString(0)) +
                    o.getJSONObject("counts").keys().asSequence().toList() +
                    o.getJSONObject("nested").getJSONArray("deep").getString(0)
            }
            strings.forEach { assertEquals("$event: $it", false, digitRegex.containsMatchIn(it)) }
            assertEquals("numbers stay", 7, JSONObject(out).getInt("n"))
        }
    }

    @Test
    fun `the package name, the language and the log start event keep their digits`() {
        val text = JSONObject(
            LogMask().maskLine("""{"t":1766400000123,"e":"text","why":"close2","app":"com.app2.v3","lang":"en","text":"pin 4827"}"""),
        )
        assertEquals("com.app2.v3", text.getString("app"))
        assertEquals("close2", text.getString("why"))
        assertEquals("pin ****", text.getString("text"))
        val start = """{"t":1766400000123,"e":"log_start","maker":"Acme","model":"X9 Pro 5G","android":"15","app":"1.2.3 (456)"}"""
        assertSame(start, LogMask().maskLine(start))
    }

    @Test
    fun `an apostrophe in an address and a fullwidth at sign are part of it`() {
        assertEquals(stars(13), LogMask.maskText("o'brien@x.com"))
        assertEquals(stars(13), LogMask.maskText("o’brien@x.com"))
        assertEquals(stars(10), LogMask.maskText("anna＠x.com"))
        assertEquals(stars(10), LogMask.maskText("anna﹫x.com"))
    }

    @Test
    fun `two map keys that mask to the same stars both stay`() {
        val out = JSONObject(LogMask().maskLine("""{"t":1,"e":"suggest","counts":{"bob@x.org":2,"eve@y.org":3}}"""))
        val counts = out.getJSONObject("counts")
        assertEquals(2, counts.length())
        assertEquals(5, counts.getInt(stars(9)) + counts.getInt(stars(9) + "#2"))
    }

    @Test
    fun `a fullwidth at sign key starts an address too`() {
        val mask = LogMask()
        assertEquals("＠", JSONObject(mask.maskLine(keyLine("＠"))).getString("k"))
        assertEquals("*", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
    }

    @Test
    fun `an address going on does not go on in the next field after a reset`() {
        val mask = LogMask()
        mask.maskLine(keyLine("@"))
        mask.reset()
        assertEquals("h", JSONObject(mask.maskLine(keyLine("h"))).getString("k"))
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
        assertEquals("login ${stars(16)} or call +** ** **** **** ok", out.getString("text"))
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
        val dot = key(".")
        assertEquals("a mark of the domain is hidden too", "*", dot.getString("k"))
        assertEquals("symbol", dot.getString("kc"))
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
    fun `a text event of a field that is left ends an address, so the next field starts clean`() {
        for (why in listOf("finish", "sent")) {
            val mask = LogMask()
            mask.maskLine("""{"t":1,"e":"key","k":"@","mode":"ALPHA"}""")
            mask.maskLine("""{"t":2,"e":"text","why":"$why","text":"ok"}""")
            assertEquals(why, "h", JSONObject(mask.maskLine("""{"t":3,"e":"key","k":"h","mode":"ALPHA"}""")).getString("k"))
        }
    }

    @Test
    fun `a keyboard that is only hidden and shown again does not end the address`() {
        val mask = LogMask()
        "anna@".forEach { mask.maskLine(keyLine(it.toString())) }
        // onWindowHidden logs the field's text while the field stays open.
        mask.maskLine("""{"t":2,"e":"text","why":"hidden","app":"org.example.chat","text":"anna@"}""")
        val written = "example.com".map { JSONObject(mask.maskLine(keyLine(it.toString()))).getString("k") }
        assertEquals(List(11) { "*" }, written)
        val suggest = JSONObject(mask.maskLine("""{"t":3,"e":"suggest","word":"example","shown":["example"],"lang":"en"}"""))
        assertEquals(stars(7), suggest.getString("word"))
    }

    @Test
    fun `keys already hidden by Never suggest words, with their class, keep the address going`() {
        val mask = LogMask()
        fun hidden(kc: String) = """{"t":1,"e":"key","k":"*","kc":"$kc","mode":"ALPHA","dx":0.5}"""
        mask.maskLine(keyLine("@"))
        mask.maskLine(hidden("letter"))
        mask.maskLine(hidden("digit"))
        val suggest = JSONObject(mask.maskLine("""{"t":3,"e":"suggest","word":"site","shown":["site","sites"],"lang":"en"}"""))
        assertEquals(stars(4), suggest.getString("word"))
        assertEquals(stars(4), suggest.getJSONArray("shown").getString(0))
        // A space still ends it.
        mask.maskLine(keyLine(" "))
        assertEquals("site", JSONObject(mask.maskLine("""{"t":4,"e":"suggest","word":"site","lang":"en"}""")).getString("word"))
    }

    @Test
    fun `an address that Never suggest words already made partly stars is still masked whole`() {
        for (text in listOf("****@example.com", "anna@****.com", "anna@site.****", "**@**.**", "anna@example.****")) {
            assertEquals("all of $text is stars", stars(text.length), LogMask.maskText(text))
        }
        assertEquals("write me at ${stars(16)} today", LogMask.maskText("write me at ****@example.com today"))
        assertEquals("a lone star between words stays", "a * b", LogMask.maskText("a * b"))
    }

    @Test
    fun `the key of a slow_key report is hidden like a key event and changes no state`() {
        val mask = LogMask()
        fun slow(k: String, kc: String? = null) =
            """{"t":1,"e":"slow_key","k":"$k",${if (kc != null) "\"kc\":\"$kc\"," else ""}"ms":80,"wait":3}"""
        // A digit anywhere.
        assertEquals("*", JSONObject(mask.maskLine(slow("7"))).getString("k"))
        assertEquals("digit", JSONObject(mask.maskLine(slow("7"))).getString("kc"))
        // A letter outside an address stays; the @ of a slow report starts nothing.
        assertEquals("a", JSONObject(mask.maskLine(slow("a"))).getString("k"))
        mask.maskLine(slow("@"))
        assertEquals("the @ of a slow report starts no address", "a", JSONObject(mask.maskLine(slow("a"))).getString("k"))
        // Inside an address (from the key event) a letter is hidden, and the report does not end the address.
        mask.maskLine(keyLine("@"))
        assertEquals("*", JSONObject(mask.maskLine(slow("s"))).getString("k"))
        assertEquals("a slow space does not end it", " ", JSONObject(mask.maskLine(slow(" "))).getString("k"))
        assertEquals("*", JSONObject(mask.maskLine(keyLine("i"))).getString("k"))
        // The numbers of the report stay.
        assertEquals(80, JSONObject(mask.maskLine(slow("9"))).getInt("ms"))
    }

    @Test
    fun `a letter or a digit outside the BMP is a key like any other`() {
        val mask = LogMask()
        val digit = "𝟎" // MATHEMATICAL DOUBLE-STRUCK DIGIT ZERO
        val letter = "𝔸" // MATHEMATICAL DOUBLE-STRUCK CAPITAL A
        val d = JSONObject(mask.maskLine(keyLine(digit)))
        assertEquals("*", d.getString("k"))
        assertEquals("digit", d.getString("kc"))
        assertEquals("a letter outside an address is typed as before", letter, JSONObject(mask.maskLine(keyLine(letter))).getString("k"))
        mask.maskLine(keyLine("@"))
        val l = JSONObject(mask.maskLine(keyLine(letter)))
        assertEquals("*", l.getString("k"))
        assertEquals("letter", l.getString("kc"))
        assertEquals("and the address goes on", "*", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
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

    // ------------------------------------------------------------------ the token rule and the field's flag (round 7)

    @Test
    fun `a token with an at sign is an address whatever its characters are`() {
        val tokens = listOf(
            "an_na@ex_ample.com", "anna@example。com", "anna@example．com", "anna@example｡com", // underscores and the ideographic dots
            "anna@exa\u0301mple.com", "anna\u0301@example.com", "an\u200Cna@example.com", // combining marks, a zero-width non-joiner
            "\"anna k\"@example.com".replace(" ", "\u2060"), "'anna'@example.com", // quotes
            "अन्ना@उदाहरण.भारत", "แอนนา@ตัวอย่าง.ไทย", // Devanagari, Thai
            "anna@", "a@b", "anna＠example.com", "anna﹫example.com", "(anna@example.com),",
        )
        for (token in tokens) {
            assertEquals("all of $token is stars", stars(token.length), LogMask.maskText(token))
            assertEquals("also between words: $token", "see ${stars(token.length)} ok", LogMask.maskText("see $token ok"))
        }
    }

    @Test
    fun `a mention, a lone at sign and the text around an address stay readable`() {
        assertEquals("hi @bob and @alice, see you", LogMask.maskText("hi @bob and @alice, see you"))
        assertEquals("meet @ the cafe", LogMask.maskText("meet @ the cafe"))
        assertEquals("a domain typed first stays: @example.com", LogMask.maskText("a domain typed first stays: @example.com"))
        assertEquals("write to ${stars(16)} soon, @bob", LogMask.maskText("write to anna@example.com soon, @bob"))
        assertEquals("two in a row: ${stars(10)} ${stars(10)}", LogMask.maskText("two in a row: a@site.org b@site.net"))
    }

    @Test
    fun `in Chinese or Thai text without spaces the text after the address stays readable (#742)`() {
        assertEquals("我的邮箱是：${stars(16)}请联系我", LogMask.maskText("我的邮箱是：anna@zorbex.qrnt请联系我"))
        // Text glued to the local part may be part of it: stars too.
        assertEquals("${stars(21)}请联系我", LogMask.maskText("我的邮箱是anna@zorbex.qrnt请联系我"))
        assertEquals("${stars(22)}ครับ", LogMask.maskText("ติดต่อanna@zorbex.qrntครับ"))
        // A label of the domain in such letters: to the end of the run.
        assertEquals("邮箱：${stars(14)}", LogMask.maskText("邮箱：anna@zorbex.中国"))
        assertEquals("你好(@bob)谢谢", LogMask.maskText("你好(@bob)谢谢"))
    }

    @Test
    fun `a local part of symbols alone is an address, a mention in emphasis marks is not (#742)`() {
        assertEquals("see ${stars(10)} ok", LogMask.maskText("see _@site.com ok"))
        assertEquals("hi _@bob_ and `@sam`", LogMask.maskText("hi _@bob_ and `@sam`"))
    }

    @Test
    fun `an at sign typed after a symbol alone starts an address in the keys (#742)`() {
        fun keys(typed: String): List<String> {
            val mask = LogMask()
            mask.maskLine(keyLine("SPACE")) // a token starts
            return typed.map { JSONObject(mask.maskLine(keyLine(it.toString()))).getString("k") }
        }
        assertEquals(listOf("_", "@", "*", "*", "*", "*"), keys("_@site"))
        assertEquals("a bracket before it: a mention", listOf("(", "@", "b", "o", "b"), keys("(@bob"))
    }

    @Test
    fun `an event that carries the field's flag is masked from itself, with no state`() {
        val mask = LogMask() // a list that begins in the middle of an address: no @ key was seen
        val key = JSONObject(mask.maskLine("""{"t":1,"e":"key","k":"q","mode":"ALPHA","dx":0.5,"ad":true}"""))
        assertEquals("*", key.getString("k"))
        assertEquals("letter", key.getString("kc"))
        assertEquals(0.5, key.getDouble("dx"), 0.0)
        val dot = JSONObject(mask.maskLine("""{"t":1,"e":"key","k":".","mode":"ALPHA","ad":true}"""))
        assertEquals("*", dot.getString("k"))
        assertEquals("symbol", dot.getString("kc"))
        val slow = JSONObject(mask.maskLine("""{"t":1,"e":"slow_key","k":"r","ms":80,"ad":true}"""))
        assertEquals("*", slow.getString("k"))
        val word = JSONObject(mask.maskLine("""{"t":1,"e":"word","typed":"qrnt","committed":"qrnt","why":null,"context":"zorbex","ad":true}"""))
        assertEquals(stars(4), word.getString("typed"))
        assertEquals(stars(4), word.getString("committed"))
        val suggest = JSONObject(mask.maskLine("""{"t":1,"e":"suggest","word":"qr","shown":["qrs","qrt"],"ad":true}"""))
        assertEquals(stars(2), suggest.getString("word"))
        assertEquals(stars(3), suggest.getJSONArray("shown").getString(0))
        val cursor = JSONObject(mask.maskLine("""{"t":1,"e":"cursor_word","word":"zorbex","shown":["zorbex"],"ad":true}"""))
        assertEquals(stars(6), cursor.getString("word"))
        val noFlag = JSONObject(LogMask().maskLine("""{"t":1,"e":"key","k":"q","mode":"ALPHA"}"""))
        assertEquals("the same key without the flag", "q", noFlag.getString("k"))
    }

    @Test
    fun `a Delete right after the space that ended an address goes back into it`() {
        val mask = LogMask()
        "anna@zorbex.qr".forEach { mask.maskLine(keyLine(it.toString())) }
        mask.maskLine(keyLine("SPACE"))
        assertEquals("outside the address now", "h", JSONObject(mask.maskLine(keyLine("h"))).getString("k"))
        // A new token begins: a Space and a Delete there go back to that one, not into the address.
        mask.maskLine(keyLine("SPACE"))
        mask.maskLine(keyLine("DELETE"))
        assertEquals("h", JSONObject(mask.maskLine(keyLine("h"))).getString("k"))
        val again = LogMask()
        "anna@zorbex.qr".forEach { again.maskLine(keyLine(it.toString())) }
        again.maskLine(keyLine("SPACE"))
        again.maskLine(keyLine("DELETE"))
        assertEquals("n", "*", JSONObject(again.maskLine(keyLine("n"))).getString("k"))
        assertEquals("t", "*", JSONObject(again.maskLine(keyLine("t"))).getString("k"))
        again.maskLine(keyLine("SPACE"))
        assertEquals("the space ends it again", "h", JSONObject(again.maskLine(keyLine("h"))).getString("k"))
    }

    @Test
    fun `only white space, Enter, a pick or a paste and leaving the field end an address, a mark does not`() {
        for (end in listOf("SPACE", "ENTER")) {
            val mask = LogMask()
            mask.maskLine(keyLine("@"))
            listOf(")", ",", "!", "?", ";").forEach { mark ->
                assertEquals("$mark stays in the address", "*", JSONObject(mask.maskLine(keyLine(mark))).getString("k"))
            }
            assertEquals("a letter after the marks is still hidden", "*", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
            mask.maskLine(keyLine(end))
            assertEquals("after $end", "x", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
        }
    }

    @Test
    fun `the first word after an address has no readable context or next`() {
        val mask = LogMask()
        "anna@zorbex.qrnt".forEach { mask.maskLine(keyLine(it.toString())) }
        mask.maskLine(keyLine("SPACE"))
        mask.maskLine("""{"t":1,"e":"word","typed":"qrnt","why":"address","context":"zorbex"}""")
        "hello".forEach { mask.maskLine(keyLine(it.toString())) }
        mask.maskLine(keyLine("SPACE"))
        val hello = JSONObject(mask.maskLine("""{"t":2,"e":"word","typed":"hello","committed":"hello","why":null,"context":"qrnt","next":"qrnt"}"""))
        assertEquals("hello", hello.getString("typed"))
        assertEquals(stars(4), hello.getString("context"))
        assertEquals(stars(4), hello.getString("next"))
        mask.maskLine(keyLine("SPACE"))
        val world = JSONObject(mask.maskLine("""{"t":3,"e":"word","typed":"world","why":null,"context":"hello"}"""))
        assertEquals("the word after that is as it was", "hello", world.getString("context"))
    }

    @Test
    fun `a chat with mentions stays readable outside the token`() {
        val mask = LogMask()
        val lines = "hi @bob how".map { c -> mask.maskLine(keyLine(if (c == ' ') "SPACE" else c.toString())) }
        assertEquals(listOf("h", "i", "SPACE", "@", "b", "o", "b", "SPACE", "h", "o", "w"), lines.map { JSONObject(it).getString("k") })
        val text = JSONObject(mask.maskLine("""{"t":1,"e":"text","why":"hidden","app":"org.example.chat","text":"hi @bob how are you"}"""))
        assertEquals("hi @bob how are you", text.getString("text"))
    }

    @Test
    fun `a field left ends an address and what follows it, so the next field starts clean`() {
        val mask = LogMask()
        "anna@x".forEach { mask.maskLine(keyLine(it.toString())) }
        mask.maskLine(keyLine("SPACE"))
        mask.maskLine("""{"t":2,"e":"text","why":"finish","text":"ok"}""")
        val word = JSONObject(mask.maskLine("""{"t":3,"e":"word","typed":"hi","why":null,"context":"x"}"""))
        assertEquals("x", word.getString("context"))
    }
    @Test
    fun `an address with combining marks is stars, and so is a key that is a letter with a mark`() {
        assertEquals(stars("jose\u0301@example.com".length), LogMask.maskText("jose\u0301@example.com"))
        assertEquals("write ${stars(18)} ok", LogMask.maskText("write jose\u0301@exa\u0301mple.com ok"))
        val mask = LogMask()
        mask.maskLine(keyLine("@"))
        // A long-press alternative of one letter and its mark, two code points in one key.
        val key = JSONObject(mask.maskLine("""{"t":1,"e":"key","k":"\u0430\u0301","mode":"ALPHA","dx":0.5}"""))
        assertEquals("*", key.getString("k"))
        assertEquals("letter", key.getString("kc"))
        assertEquals("the address goes on", "*", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
    }

    // ------------------------------------------------------------------ round 8: mentions with marks around, learner events

    @Test
    fun `a mention with a bracket, a quote or stars around it stays readable, as text and as keys`() {
        assertEquals("see \"@bob\" ok", LogMask.maskText("see \"@bob\" ok"))
        listOf("(@bob)", "**@bob**", "'@bob'", "[@bob]").forEach {
            assertEquals("see $it ok", LogMask.maskText("see $it ok"))
            val mask = LogMask().also { m -> m.reset() } // a field that was just started
            val keys = it.map { c -> JSONObject(mask.maskLine(keyLine(c.toString()))).getString("k") }
            assertEquals("the keys of $it", it.map { c -> c.toString() }, keys)
        }
        assertEquals("see ${stars(8)} ok", LogMask.maskText("see ***@x.co ok"))
    }

    @Test
    fun `a letter, a digit or a hidden letter key before the at sign starts an address, a Space and a Delete go back to it`() {
        listOf("a", "5", "а").forEach { local ->
            val mask = LogMask()
            mask.maskLine(keyLine("("))
            mask.maskLine(keyLine(local))
            mask.maskLine(keyLine("@"))
            assertEquals("after $local@", "*", JSONObject(mask.maskLine(keyLine("x"))).getString("k"))
        }
        val hiddenLetter = LogMask()
        hiddenLetter.maskLine("""{"t":1,"e":"key","k":"*","kc":"letter","mode":"ALPHA"}""")
        hiddenLetter.maskLine(keyLine("@"))
        assertEquals("*", JSONObject(hiddenLetter.maskLine(keyLine("x"))).getString("k"))
        // "bob", Space, Delete, "@": the Delete went back into the token, so its local part is there again.
        val back = LogMask()
        "bob".forEach { back.maskLine(keyLine(it.toString())) }
        back.maskLine(keyLine("SPACE"))
        back.maskLine(keyLine("DELETE"))
        back.maskLine(keyLine("@"))
        assertEquals("*", JSONObject(back.maskLine(keyLine("x"))).getString("k"))
        // "bob", Space, "@": a new token, a mention.
        val mention = LogMask()
        "bob".forEach { mention.maskLine(keyLine(it.toString())) }
        mention.maskLine(keyLine("SPACE"))
        mention.maskLine(keyLine("@"))
        assertEquals("x", JSONObject(mention.maskLine(keyLine("x"))).getString("k"))
    }

    @Test
    fun `learner events about a word of an address carry the flag, and their words are stars`() {
        val mask = LogMask()
        val word = JSONObject(mask.maskLine("""{"t":1,"e":"learn_word","ad":true,"word":"zorbex","count":3.0}"""))
        assertEquals(stars(6), word.getString("word"))
        val fix = JSONObject(mask.maskLine("""{"t":1,"e":"learn_fix","ad":true,"typed":"qrnt","committed":"qrnt","final":"qrnx","corrected":false}"""))
        assertEquals(stars(4), fix.getString("typed"))
        assertEquals(stars(4), fix.getString("final"))
        val revert = JSONObject(mask.maskLine("""{"t":1,"e":"learn_revert","ad":true,"typed":"qrnt","corrected":"qrn","added":false}"""))
        assertEquals(stars(4), revert.getString("typed"))
        val undo = JSONObject(mask.maskLine("""{"t":1,"e":"learn_undo","ad":true,"restored":"qrnt","learned":"qrnt","kept":1}"""))
        assertEquals(stars(4), undo.getString("restored"))
        val plain = JSONObject(mask.maskLine("""{"t":1,"e":"learn_word","word":"zorbex","count":3.0}"""))
        assertEquals("the same event with no flag stays", "zorbex", plain.getString("word"))
    }
}
