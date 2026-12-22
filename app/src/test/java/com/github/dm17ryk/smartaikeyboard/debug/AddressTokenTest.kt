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
        listOf("", "@", "@@", "@bob", "＠bob", "bob", "a.b.c", "5pm", "(@bob)", "\"@bob\"", "**@bob**", "*@bob*", "_@x", "-@x", "(@bob", "'@bob'", "[@bob]", "…@bob")
            .forEach { assertFalse(it, AddressToken.isAddress(it)) }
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
}
