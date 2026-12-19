package com.github.dm17ryk.smartaikeyboard.layout

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Layout files read as a stream (#476): the app's own layouts read so give exactly what the compiled
 * resources give, and a file from outside the APK that strays from the schema is refused.
 */
@RunWith(RobolectricTestRunner::class) // android.util.Xml is Android's
class KeyboardLoaderStreamTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val xmlDir = File(TestData.moduleDir, "src/main/res/xml")

    private fun stream(text: String): KeyboardSpec = KeyboardLoader.load(text.byteInputStream())

    private fun refused(text: String) {
        try {
            stream(text)
            fail("read: $text")
        } catch (e: LayoutException) {
            // expected
        }
    }

    @Test
    fun `every layout of the app reads the same as a stream as from its compiled resource`() {
        val files = xmlDir.listFiles { f ->
            f.name.startsWith("layout_") || f.name.startsWith("pad_") || f.name.startsWith("special_") ||
                f.name == "digits.xml" || f.name == "symbols.xml"
        }.orEmpty()
        assertEquals(10, files.size)
        for (file in files) {
            val resId = R.xml::class.java.getField(file.nameWithoutExtension).getInt(null)
            val streamed = file.inputStream().use { KeyboardLoader.load(it) }
            assertEquals(file.name, KeyboardLoader.load(context, resId), streamed)
        }
    }

    @Test
    fun `the fixture pack's layout reads as German QWERTZ`() {
        val pack = PackSource.load(File(TestData.resourceDir, "langpacks/de"), "de").source!!
        val spec = pack.openLayout("qwertz")!!.use { KeyboardLoader.load(it) }
        assertEquals("de", spec.lang)
        assertEquals("De", spec.label)
        assertEquals("Deutsch", spec.name)
        assertTrue(spec.cased)
        assertEquals(listOf("q", "w", "e", "r", "t", "z", "u", "i", "o", "p", "ü"), spec.letterRows[0].keys.map { it.label })
        assertEquals("ß", spec.letterRows[1].keys[1].hintText)
    }

    private val minimal = """<keyboard lang="de"><row><key l="a"/></row></keyboard>"""

    @Test
    fun `a minimal layout reads, and the schema's values do`() {
        assertEquals(listOf(RowSpec(listOf(KeySpec("a")))), stream(minimal).rows)
        val spec = stream(
            """<?xml version="1.0" encoding="utf-8"?>
            <!-- a comment -->
            <keyboard lang="sr-Latn" label="Sr" name="Srpski" cased="false">
              <row><key l="1" lp="1 ¹" hint="false"/><key l="" special="delete"/><key l="€" currency="true"/></row>
            </keyboard>""",
        )
        assertEquals("sr-Latn", spec.lang)
        assertFalse(spec.cased)
        assertEquals(KeySpec("1", "1 ¹", hint = false), spec.rows[0].keys[0])
        assertEquals("delete", spec.rows[0].keys[1].special)
        assertTrue(spec.rows[0].keys[2].currency)
    }

    @Test
    fun `a file that strays from the schema is refused`() {
        for (text in listOf(
            "",
            "not xml",
            """<keyboard><row><key l="a"></row></keyboard>""",
            """<!DOCTYPE keyboard [<!ENTITY x "xx">]><keyboard><row><key l="&x;"/></row></keyboard>""",
            """<keyboard/>""",
            """<keyboard><row/></keyboard>""",
            """<layout><row><key l="a"/></row></layout>""",
            """<keyboard><row><key l="a"/><button l="b"/></row></keyboard>""",
            """<keyboard><key l="a"/></keyboard>""",
            """<keyboard><row><row><key l="a"/></row></row></keyboard>""",
            """<keyboard><row><key l="a"><key l="b"/></key></row></keyboard>""",
            """<keyboard><row><key l="a" colour="red"/></row></keyboard>""",
            """<keyboard size="big"><row><key l="a"/></row></keyboard>""",
            """<keyboard><row size="big"><key l="a"/></row></keyboard>""",
            """<keyboard lang="iw"><row><key l="a"/></row></keyboard>""",
            """<keyboard lang="EN"><row><key l="a"/></row></keyboard>""",
            """<keyboard cased="yes"><row><key l="a"/></row></keyboard>""",
            """<keyboard><row><key l="a" hint="no"/></row></keyboard>""",
            """<keyboard><row><key l="a" special="launch"/></row></keyboard>""",
            """<keyboard><row><key l=""/></row></keyboard>""",
            """<keyboard><row><key lp="b"/></row></keyboard>""",
            """<keyboard><row><key l="a" lp=""/></row></keyboard>""",
            """<keyboard><row><key l="${"a".repeat(17)}"/></row></keyboard>""",
            """<keyboard><row>text<key l="a"/></row></keyboard>""",
            """<keyboard><row><key l="a"/></row></keyboard><keyboard/>""",
            """<keyboard><row><key l="a" lp="@string/x"/></row></keyboard>""",
            """<keyboard><row><key l="a" lp="?attr/x"/></row></keyboard>""",
            """<keyboard><row><key l="a" lp="\u12"/></row></keyboard>""",
        )) refused(text)
    }

    @Test
    fun `a layout not in UTF-8 is refused, and UTF-8 letters beyond ASCII read as written`() {
        val text = """<keyboard lang="de"><row><key l="ü" lp="ú ù û"/><key l="ß"/></row></keyboard>"""
        try {
            KeyboardLoader.load(text.toByteArray(Charsets.ISO_8859_1).inputStream())
            fail("a Latin-1 layout was read")
        } catch (e: LayoutException) {
            assertTrue(e.message!!, e.message!!.contains("UTF-8"))
        }
        val keys = KeyboardLoader.load(text.toByteArray(Charsets.UTF_8).inputStream()).rows[0].keys
        assertEquals(listOf("ü", "ß"), keys.map { it.label })
        assertEquals("ú ù û", keys[0].longPress)
        assertFalse(keys.any { '�' in it.label })
    }

    @Test
    fun `attribute values are escaped as in the app's res xml files`() {
        assertEquals("""/ \ | ? @ " '""", KeyboardLoader.unescape("""/ \\ | \? \@ \" \'"""))
        assertEquals("é\n\t", KeyboardLoader.unescape("""é\n\t"""))
        assertEquals("plain", KeyboardLoader.unescape("plain"))
        assertEquals("""? ¿""", stream("""<keyboard><row><key l="a" lp="\? ¿"/></row></keyboard>""").rows[0].keys[0].longPress)
        // A lone @ or ?, or one before letters, is no reference.
        assertEquals("@", stream("""<keyboard><row><key l="@" lp="?"/></row></keyboard>""").rows[0].keys[0].label)
        assertEquals("@áàä", stream("""<keyboard><row><key l="a" lp="@áàä"/></row></keyboard>""").rows[0].keys[0].longPress)
    }

    @Test
    fun `a layout is bounded in size, rows and keys`() {
        val keys = { n: Int -> (1..n).joinToString("") { """<key l="a"/>""" } }
        stream("<keyboard>" + "<row>${keys(KeyboardLoader.MAX_KEYS_PER_ROW)}</row>".repeat(KeyboardLoader.MAX_ROWS) + "</keyboard>")
        refused("<keyboard><row>${keys(KeyboardLoader.MAX_KEYS_PER_ROW + 1)}</row></keyboard>")
        refused("<keyboard>" + "<row>${keys(1)}</row>".repeat(KeyboardLoader.MAX_ROWS + 1) + "</keyboard>")
        refused("<!--" + " ".repeat(KeyboardLoader.MAX_LAYOUT_BYTES) + "-->$minimal")
    }
}
