package com.github.dm17ryk.smartaikeyboard.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one rule of what counts as an address for the debug log (#662). Test texts are made up. */
class AddressTokenTest {

    @Test
    fun `a token is an address when an at sign has a letter, digit, mark or star somewhere before it`() {
        listOf(
            "a@b", "anna@", "anna@example.com", "an_na@x。y", "anna＠x", "anna﹫x", "\"a b\"@x", "x@@", "(anna@x.com)", "\"anna\"@x.com",
            "5@x", "अना@x", "á@x", "***@x.com", "*a@x", "-_-a@x", "@bob@x.com", "e.g.anna@x",
        ).forEach {
            assertTrue(it, AddressToken.isAddress(it))
        }
    }

    @Test
    fun `a mention, a domain first and a lone at sign are no address`() {
        listOf("", "@", "@@", "@bob", "＠bob", "bob", "a.b.c", "5pm", "(@bob)", "\"@bob\"", "**@bob**", "*@bob*", "(@bob", "'@bob'", "[@bob]", "…@bob")
            .forEach { assertFalse(it, AddressToken.isAddress(it)) }
    }

    @Test
    fun `a local part made only of symbols is one too (#742)`() {
        listOf("_@x", "-@x", "_@site.com", "+@site.com", "__@site.com", "{}@x", "~@x", "#\$%@x", "_＠site.com", "-﹫site.com")
            .forEach { assertTrue(it, AddressToken.isAddress(it)) }
    }

    @Test
    fun `a mention wrapped for emphasis or code is no address (#742)`() {
        listOf("_@bob_", "__@bob__", "~~@bob~~", "`@bob`", "*_@bob_*", "!@bob", "?@bob", ".@bob")
            .forEach { assertFalse(it, AddressToken.isAddress(it)) }
        // Not emphasis: a dot in the name, or no closing marks.
        listOf("_@bob.com_", "_@bob").forEach { assertTrue(it, AddressToken.isAddress(it)) }
    }

    // ------------------------------------------------------------------ text without spaces (#742)

    private fun addresses(text: String): List<String> {
        val found = ArrayList<String>()
        AddressToken.forEachAddress(text) { a, b -> found += text.substring(a, b) }
        return found
    }

    @Test
    fun `in Chinese, Japanese or Thai text without spaces the text after the domain and after a break before it stay readable`() {
        assertEquals(listOf("anna@zorbex.qrnt"), addresses("我的邮箱是：anna@zorbex.qrnt请联系我"))
        assertEquals(listOf("anna@zorbex.qrnt"), addresses("メールは「anna@zorbex.qrnt」です"))
        assertEquals(listOf("anna@zorbex.qrnt"), addresses("ติดต่อ(anna@zorbex.qrnt)ครับ"))
        assertEquals("two in one run", listOf("给anna@zorbex.qrnt", "和bob@kwlmx.dypt"), addresses("给anna@zorbex.qrnt和bob@kwlmx.dypt"))
        assertEquals("text with spaces: the whole token", listOf("(anna@zorbex.qrnt),"), addresses("write (anna@zorbex.qrnt), ok"))
    }

    @Test
    fun `text glued to the local part may be part of it and is hidden with it (#742)`() {
        assertEquals(listOf("我的邮箱是anna@zorbex.qrnt"), addresses("我的邮箱是anna@zorbex.qrnt请联系我"))
        assertEquals(listOf("メールはanna@zorbex.qrnt"), addresses("メールはanna@zorbex.qrntです"))
        assertEquals(listOf("ติดต่อanna@zorbex.qrnt"), addresses("ติดต่อanna@zorbex.qrntครับ"))
        assertEquals(listOf("张三123@zorbex.qrnt"), addresses("张三123@zorbex.qrnt"))
        assertEquals(listOf("张三123@zorbex.qrnt"), addresses("给：张三123@zorbex.qrnt谢谢"))
    }

    @Test
    fun `a label of the domain in a script without spaces is hidden to the end of the run (#742)`() {
        // The local part or the domain may be all Chinese or Thai: where it ends is not known.
        assertEquals(listOf("我的张三@例子.中国"), addresses("我的张三@例子.中国"))
        assertEquals(listOf("anna@zorbex.中国"), addresses("anna@zorbex.中国"))
        assertEquals(listOf("anna@zorbex.中国请联系我"), addresses("邮箱：anna@zorbex.中国请联系我"))
        assertEquals(listOf("anna@例え.テスト"), addresses("anna@例え.テスト"))
        assertEquals(listOf("info@mail.张三.中国"), addresses("info@mail.张三.中国"))
        assertEquals(listOf("张三.li@zorbex.qrnt"), addresses("张三.li@zorbex.qrnt"))
        assertEquals("an ideographic full stop ends a sentence", listOf("anna@zorbex.qrnt。"), addresses("邮箱：anna@zorbex.qrnt。谢谢"))
        assertEquals(listOf("ติดต่อanna@ตัวอย่าง.ไทยครับ"), addresses("ติดต่อanna@ตัวอย่าง.ไทยครับ"))
        assertEquals(listOf("แอนนา@ตัวอย่าง.ไทย"), addresses("แอนนา@ตัวอย่าง.ไทย"))
        assertEquals(listOf("анна@пример.рф"), addresses("анна@пример.рф"))
    }

    @Test
    fun `tokens of many at signs are read in one sweep (#742)`() {
        val n = 50_000
        val tokens = listOf(
            "@".repeat(n), "!@".repeat(n / 2), "_@" + "@".repeat(n) + "_", "中a" + "(@".repeat(n / 2), "中" + "(_@".repeat(n / 3) + "中",
            "a".repeat(n) + "@", "@" + "a".repeat(n),
        )
        val started = System.nanoTime()
        for (token in tokens) {
            AddressToken.hasAddress(token)
            AddressToken.forEachAddress(token) { _, _ -> }
            AddressToken.isAddress(token)
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        // Read twice per character or so, this takes a few milliseconds; a read per at sign took seconds.
        assertTrue("$ms ms", ms < 2_000)
    }

    @Test
    fun `a mention after Chinese text is no address when a bracket stands before it`() {
        assertEquals(emptyList<String>(), addresses("你好(@bob)谢谢"))
        assertFalse(AddressToken.hasAddress("你好(@bob)谢谢"))
    }

    @Test
    fun `a local part in quotes or brackets after Chinese text is hidden with what is in them (#742)`() {
        // The break right before the at sign used to leave the local part empty: the whole address was readable.
        assertEquals("a quote is part of the local part it holds", listOf("\"张三\"@example.com"), addresses("联系\"张三\"@example.com"))
        assertEquals(listOf("张三」@example.com"), addresses("联系「张三」@example.com"))
        assertEquals(listOf("张三”@example.com"), addresses("联系“张三”@example.com"))
        assertEquals(listOf("张三)@example.com"), addresses("联系(张三)@example.com"))
        assertTrue(AddressToken.hasAddress("联系「张三」@example.com"))
        assertEquals("a mention in quotes or brackets stays readable", emptyList<String>(), addresses("你好\"@bob\"谢谢"))
        assertEquals(emptyList<String>(), addresses("你好「@bob」谢谢"))
    }

    @Test
    fun `punctuation in a quoted local part keeps the whole address hidden after Chinese, Cyrillic or Hebrew text (#742)`() {
        // A comma in the quotes once took the place of the opening quote: "联系"a,b"@example.com" was readable whole.
        val wrong = ArrayList<String>()
        val insides = listOf("a,b", "a;b", "a:b", "a.b", "a\\\"b", "a@b", "张,三", "a，b", "a(b)c")
        for (lead in listOf("联系", "связь", "קשר", "")) for (inside in insides) for (quotes in listOf("\"\"", "「」", "“”", "()")) {
            val text = "$lead${quotes[0]}$inside${quotes[1]}@example.com"
            val hidden = "$inside${quotes[1]}@example.com"
            val found = addresses(text)
            if (found.none { hidden in it }) wrong += "$text: $found"
            if (!AddressToken.hasAddress(text)) wrong += "$text: hasAddress false"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a quote left open, a space in the quotes and two quoted addresses in one run are hidden (#742)`() {
        assertEquals(listOf("\"a,b@example.com"), addresses("联系\"a,b@example.com"))
        assertEquals(listOf("张三@example.com"), addresses("联系「张三@example.com"))
        // The space makes two tokens: the part after it, its opening quote not in it, is hidden whole.
        assertEquals(listOf("三\"@example.com"), addresses("联系\"张 三\"@example.com"))
        assertEquals(listOf("b\"@example.com"), addresses("联系\"a b\"@example.com"))
        assertEquals(listOf("b\"@example.com"), addresses("связь\"a b\"@example.com"))
        assertTrue(AddressToken.hasAddress("联系\"张 三\"@example.com"))
        assertEquals(
            listOf("\"a,b\"@example.com", "\"c;d\"@test.org"),
            addresses("联系\"a,b\"@example.com和\"c;d\"@test.org"),
        )
        assertTrue(AddressToken.hasAddress("联系\"a,b\"@example.com和\"c;d\"@test.org"))
        // Mentions stay readable, also with punctuation around them.
        for (mention in listOf("你好\"@bob\"谢谢", "你好「@bob」谢谢", "你好(@bob)谢谢", "你好,\"@bob\"谢谢")) {
            assertEquals(mention, emptyList<String>(), addresses(mention))
            assertFalse(mention, AddressToken.hasAddress(mention))
        }
    }

    @Test
    fun `a name joined by an apostrophe or a middle dot, and a domain glued to such letters, are hidden whole (#742)`() {
        assertEquals(listOf("联系o'neil@example.com"), addresses("联系o'neil@example.com"))
        assertEquals(listOf("安娜·李@例子.中国"), addresses("安娜·李@例子.中国"))
        assertEquals(listOf("アンナ・リー@example.com"), addresses("アンナ・リー@example.com"))
        assertEquals(listOf("anna@shop商店.example.com"), addresses("anna@shop商店.example.com"))
        assertEquals(listOf("anna@example．中国"), addresses("anna@example．中国"))
        // An apostrophe is a symbol of a local part (RFC 5322): the text glued to it is hidden with the address. A typographic
        // one next to Chinese text quotes it; the text after the address stays readable.
        assertEquals(listOf("他说'anna@zorbex.qrnt'"), addresses("他说'anna@zorbex.qrnt'谢谢"))
        assertEquals(listOf("anna@zorbex.qrnt"), addresses("他说’anna@zorbex.qrnt’谢谢"))
        assertEquals(listOf("anna@zorbex.qrnt"), addresses("邮箱：anna@zorbex.qrnt请联系我"))
    }

    @Test
    fun `the cursor in Chinese text after an address is not in it`() {
        val text = "我的邮箱是：anna@zorbex.qrnt请联系我"
        val end = text.indexOf("请")
        assertTrue("right behind it", AddressToken.around(text, end, end))
        assertTrue("in its domain", AddressToken.around(text, end - 3, end - 3))
        assertFalse("one character on", AddressToken.around(text, end + 1, end + 1))
        assertFalse("in the text before the break", AddressToken.around(text, 2, 2))
        assertTrue("in the text glued to it", AddressToken.around("我的邮箱是anna@zorbex.qrnt请联系我", 2, 2))
        assertTrue(AddressToken.endsWithAddress("我的邮箱是anna@zorbex.qrnt"))
        assertFalse(AddressToken.endsWithAddress(text))
    }

    @Test
    fun `stars before the at sign are a local part that Never suggest hid, unless they wrap a mention`() {
        assertTrue(AddressToken.isAddress("***@x.com"))
        assertTrue(AddressToken.isAddress("**@bob"))
        assertFalse(AddressToken.isAddress("**@bob**"))
    }

    @Test
    fun `the token around the cursor is read from the field text`() {
        val text = "write anna@zorbex.qrnt hello"
        val at = text.indexOf('@')
        assertTrue("the cursor after the at sign", AddressToken.around(text, at + 1, at + 1))
        assertTrue("the cursor in the middle of the domain", AddressToken.around(text, at + 4, at + 4))
        assertTrue("the cursor at the end of the address", AddressToken.around(text, at + 11, at + 11))
        assertTrue("a selection in it", AddressToken.around(text, at + 2, at + 5))
        assertTrue("the cursor in the local part, before the at sign", AddressToken.around(text, 8, 8))
        assertFalse("the cursor after the space that follows it", AddressToken.around(text, text.indexOf("hello"), text.indexOf("hello")))
        assertFalse("in another word", AddressToken.around(text, 3, 3))
        assertFalse("at the start of the field", AddressToken.around(text, 0, 0))
    }

    @Test
    fun `a mention and a lone at sign are no address, also with the cursor in them`() {
        val text = "hi @bob and @ x"
        listOf(5, 7, 14).forEach { assertFalse("at $it", AddressToken.around(text, it, it)) }
    }

    @Test
    fun `an address with its right side still empty counts, with the cursor right behind the at sign`() {
        assertTrue(AddressToken.around("anna@", 5, 5))
        assertTrue(AddressToken.around("ok anna@", 8, 8))
    }

    @Test
    fun `a token of over 300 characters is no address by its length alone`() {
        val long = "字".repeat(AddressToken.MAX_SCAN * 4)
        assertFalse("Chinese text with no spaces", AddressToken.around(long, long.length / 2, long.length / 2))
        assertFalse(AddressToken.around("x".repeat(AddressToken.MAX_SCAN * 2), AddressToken.MAX_SCAN, AddressToken.MAX_SCAN))
        assertFalse(AddressToken.around("x".repeat(AddressToken.MAX_SCAN - 5), 100, 100))
        val link = "https://example.org/" + "path/".repeat(80)
        assertFalse("a long link", AddressToken.around(link, link.length / 2, link.length / 2))
    }

    @Test
    fun `in a long token the part that was read is looked at for an at sign`() {
        val head = "w".repeat(AddressToken.MAX_SCAN * 2)
        val text = head + "anna@zorbex.qrnt"
        assertTrue("the cursor behind the at sign of a long run", AddressToken.around(text, text.length, text.length))
        assertTrue(AddressToken.around(text, head.length + 3, head.length + 3))
        // The at sign is out of the part read on either side: not seen.
        assertFalse(AddressToken.around(text, 10, 10))
    }

    @Test
    fun `any token of a text can be an address`() {
        assertTrue(AddressToken.hasAddress("mail anna@zorbex.qrnt hello"))
        assertTrue(AddressToken.hasAddress("anna@"))
        assertFalse(AddressToken.hasAddress("hi @bob, (@sam) and **@kim**"))
        assertFalse(AddressToken.hasAddress(""))
    }

    @Test
    fun `the last token of a text`() {
        assertTrue(AddressToken.endsWithAddress("write anna@zorbex.qrnt"))
        assertFalse(AddressToken.endsWithAddress("anna@zorbex.qrnt "))
        assertFalse(AddressToken.endsWithAddress("write to @bob"))
        assertEquals(false, AddressToken.endsWithAddress(""))
    }

    // ------------------------------------------------------------------ the grammar of a local part (#742)

    /** Text before an address: Chinese with a colon, a comma or nothing, Japanese, Thai, Cyrillic, Hebrew, none. */
    private val leads = listOf("邮箱：", "邮箱，", "邮箱", "メールは", "メール：", "ติดต่อ", "связь", "קשר", "")

    /** Text after it. */
    private val tails = listOf("", "请联系我", "。谢谢", "，谢谢")

    /** The symbols of an unquoted local part (RFC 5322 atext) and the dot. */
    private val atext = "!#$%&'*+-/=?^_`{|}~."

    private val domains = listOf(
        "example.com", "mail-1.example.org", "123.45.example.net", "例子.中国", "mail.例子.中国", "例子.com", "[192.168.0.1]",
        "[IPv6:2001:db8::1]",
    )

    /**
     * Where [lead] + [address] + [tail] shows a character of [address]: forEachAddress must hide it whole and hasAddress find
     * it. Null when it is hidden.
     */
    private fun shown(lead: String, address: String, tail: String): String? {
        val text = lead + address + tail
        val hidden = BooleanArray(text.length)
        AddressToken.forEachAddress(text) { a, b -> for (k in a until b) hidden[k] = true }
        val open = (lead.length until lead.length + address.length).filter { !hidden[it] }
        return when {
            open.isNotEmpty() -> "$text: ${open.joinToString("") { text[it].toString() }} shown"
            !AddressToken.hasAddress(text) -> "$text: hasAddress false"
            else -> null
        }
    }

    @Test
    fun `every symbol of a local part, alone or in pairs, keeps the whole address hidden after any text (#742)`() {
        val locals = ArrayList<String>()
        for (c in atext) locals += listOf("a${c}b", "${c}ab", "ab$c", "张${c}三")
        for (c in atext) for (d in atext) locals += "a$c${d}b"
        val wrong = ArrayList<String>()
        for (lead in leads) for (tail in tails) for (local in locals) shown(lead, "$local@example.com", tail)?.let { wrong += it }
        assertEquals(emptyList<String>(), wrong.take(20))
    }

    @Test
    fun `every printable character in a quoted local part keeps the whole address hidden after any text (#742)`() {
        val wrong = ArrayList<String>()
        // A space makes two tokens: see the test of a space in the quotes.
        for (c in '!'..'~') {
            val inside = if (c == '"' || c == '\\') "\\$c" else "$c"
            for (lead in leads) for (tail in tails) shown(lead, "\"a${inside}b\"@example.com", tail)?.let { wrong += it }
        }
        assertEquals(emptyList<String>(), wrong.take(20))
    }

    @Test
    fun `a domain of letters, digits, hyphens, labels in Chinese or a literal is hidden whole after any text (#742)`() {
        val wrong = ArrayList<String>()
        for (lead in leads) for (tail in tails) for (domain in domains) for (local in listOf("anna", "张三", "a!b", "\"a,b\"")) {
            shown(lead, "$local@$domain", tail)?.let { wrong += it }
        }
        assertEquals(emptyList<String>(), wrong.take(20))
    }

    /** The rule master had: a token is hidden whole when a letter, digit, mark or star stands before an at sign in it. */
    private fun masterHid(token: String): Boolean {
        var local = false
        var letters = false
        var i = 0
        while (i < token.length) {
            val cp = Character.codePointAt(token, i)
            if (cp == '@'.code || cp == '＠'.code || cp == '﹫'.code) {
                if (letters || local && !masterEmphasis(token, i)) return true
            } else if (AddressToken.isLocalPartChar(cp)) {
                local = true
                if (cp != '*'.code) letters = true
            }
            i += Character.charCount(cp)
        }
        return false
    }

    private fun masterEmphasis(token: String, at: Int): Boolean {
        var end = token.length
        while (end > at + 1 && token[end - 1] == '*') end--
        if (end == token.length || end == at + 1) return false
        for (j in at + 1 until end) if (token[j] == '*' || token[j] == '.') return false
        return true
    }

    @Test
    fun `no character of an address master hid is shown now (#742)`() {
        val random = java.util.Random(742)
        val breaks = listOf("", "：", "，", "(", "「", "\"", ",", ":", ";", "!", "?", "'", "!!", "）")
        // A local part as the grammar has it: letters of any script, digits and the symbols of atext unquoted; in quotes any
        // printable character, a quote or backslash escaped.
        val plain = "a张1ไ!?'._-+*#=/{}~"
        val quoted = "$plain(),:;<>[]@\"\\"
        val wrong = ArrayList<String>()
        var checked = 0
        repeat(40_000) {
            val quote = random.nextInt(4) == 0
            val chars = if (quote) quoted else plain
            val body = buildString {
                repeat(1 + random.nextInt(4)) {
                    val c = chars[random.nextInt(chars.length)]
                    if (c == '"' || c == '\\') append('\\')
                    append(c)
                }
            }
            val local = if (quote) "\"$body\"" else body
            val lead = leads[random.nextInt(leads.size)] + breaks[random.nextInt(breaks.size)]
            val address = "$local@${domains[random.nextInt(domains.size)]}"
            val tail = tails[random.nextInt(tails.size)]
            if (masterHid(lead + address + tail)) {
                checked++
                shown(lead, address, tail)?.let { wrong += it }
            }
        }
        assertTrue("$checked", checked > 10_000)
        assertEquals(emptyList<String>(), wrong.take(20))
    }

    @Test
    fun `a mention after Chinese text stays readable, also after a symbol that ends a sentence (#742)`() {
        for (mention in listOf(
            "你好(@bob)谢谢", "你好\"@bob\"谢谢", "你好「@bob」谢谢", "你好,\"@bob\"谢谢", "你好!@bob", "你好?@bob谢谢", "你好'@bob'谢谢",
            "谢谢!!@bob", "你好!@bob!", "@bob你好", "**@bob**",
        )) {
            assertEquals(mention, emptyList<String>(), addresses(mention))
            assertFalse(mention, AddressToken.hasAddress(mention))
        }
        // The symbol right before the at sign is part of the local part after letters of a script with spaces, or with a domain.
        assertEquals(listOf("anna!@bob"), addresses("邮箱：anna!@bob"))
        assertEquals(listOf("你好!@example.com"), addresses("你好!@example.com"))
        assertEquals(listOf("anna!work@example.com"), addresses("邮箱：anna!work@example.com"))
        assertEquals(listOf("anna?work@example.com"), addresses("邮箱：anna?work@example.com请联系我"))
        assertEquals("in doubt, more", listOf("你好!anna@example.com"), addresses("你好!anna@example.com"))
        assertEquals(listOf(".@example.com"), addresses("邮箱：.@example.com"))
        assertEquals(listOf("\"a@b\"@example.com"), addresses("邮箱：\"a@b\"@example.com请联系我"))
    }

    @Test
    fun `symbols of a local part, quotes and literals cost no more than the length of the token (#742)`() {
        val n = 40_000
        val tokens = listOf(
            "中" + "!@".repeat(n / 2), "中a" + "'@".repeat(n / 2), "中\"a" + "@".repeat(n), "中" + "\"a@".repeat(n / 3),
            "中" + "\"a@b\"".repeat(n / 5) + "@", "中a@" + "[".repeat(n), "中" + "a@[".repeat(n / 3), "中" + ".@".repeat(n / 2),
            "中" + "a!".repeat(n / 2) + "@", "中" + "(!@".repeat(n / 3),
        )
        val started = System.nanoTime()
        for (token in tokens) {
            AddressToken.hasAddress(token)
            AddressToken.forEachAddress(token) { _, _ -> }
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("$ms ms", ms < 2_000)
    }
}
