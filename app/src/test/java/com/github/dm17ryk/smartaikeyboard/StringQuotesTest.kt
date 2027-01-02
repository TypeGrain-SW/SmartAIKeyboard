package com.github.dm17ryk.smartaikeyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * A bare " in a text resource is not shown: Android reads it as "keep the spaces in here" and takes it away (#1222). It
 * has to be written as \". Only a text in such marks as a whole, with a space just inside them, has them on purpose.
 */
class StringQuotesTest {
    @Test
    fun `no text has a quotation mark that Android would take away`() {
        val files = AppSources.roots.map { File(it.parentFile, "res") }.filter { it.isDirectory }
            .flatMap { res -> res.walkTopDown().filter { it.extension == "xml" && it.parentFile.name.startsWith("values") }.toList() }
        var texts = 0
        val wrong = files.flatMap { file ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            listOf("string", "item").flatMap { tag ->
                val nodes = root.getElementsByTagName(tag)
                (0 until nodes.length).map { nodes.item(it) }.filter { texts++; losesMarks(it.textContent) }.map { node ->
                    val named = generateSequence(node) { it.parentNode }.firstNotNullOfOrNull { it.attributes?.getNamedItem("name") }
                    "${file.parentFile.name}/${file.name}: ${named?.nodeValue}"
                }
            }
        }
        assertTrue("found only $texts texts: the scan is broken", texts > 1000)
        assertEquals("write \\\" in these", emptyList<String>(), wrong)
    }

    @Test
    fun `what is found and what is not`() {
        for (text in listOf("\"a\" b", "a \"b\" c", "a\"b", "\"a\" and \"b\"", "\"Typegrain\"", "\"a b\"", "\"", "\\\\\"a")) assertTrue(text, losesMarks(text))
        for (text in listOf("a", "\\\"a\\\" b", "\" or \"", "\"a \"", "\" a\"", "a\\nb")) assertTrue(text, !losesMarks(text))
    }

    private fun losesMarks(text: String): Boolean {
        val plain = text.trim().replace(Regex("""\\.""", RegexOption.DOT_MATCHES_ALL), "")
        val inside = if (plain.length > 1 && plain.startsWith('"') && plain.endsWith('"')) plain.substring(1, plain.length - 1) else plain
        val keepsSpace = inside.length < plain.length && (inside.startsWith(' ') || inside.endsWith(' '))
        return '"' in (if (keepsSpace) inside else plain)
    }
}
