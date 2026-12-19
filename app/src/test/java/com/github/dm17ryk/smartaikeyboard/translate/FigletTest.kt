package com.github.dm17ryk.smartaikeyboard.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The shipped FIGlet fonts, read from app/src/main/assets as the keyboard reads them from its assets. */
internal object TestFigletFonts {
    /** Tests run from the app module; the path is tried from there and from the repository root. */
    private val dir: File = listOf(File("src/main/assets/figlet"), File("app/src/main/assets/figlet")).first { it.isDirectory }

    val names = listOf("standard", "small", "big", "slant", "block", "shadow")

    fun text(name: String) = File(dir, "$name.flf").readText(Charsets.ISO_8859_1)

    fun font(name: String) = FigFont.parse(text(name))

    fun install() = FigletFonts.install { path -> File(dir.parentFile, path).takeIf { it.isFile }?.readText(Charsets.ISO_8859_1) }
}

class FigletTest {
    @Before
    fun fonts() = TestFigletFonts.install()

    private val standard by lazy { TestFigletFonts.font("standard") }

    /** A code tag line: a decimal or hex code, maybe negative (Big has -0x0005), then an optional name. */
    private val TAG = Regex("""^(-?0[xX][0-9A-Fa-f]+|-?[1-9][0-9]*)(\s.*)?$""")

    private val long ="The quick brown fox jumps over the lazy dog, then naps in the sun until dinner time"

    // ------------------------------------------------------------------ the fonts

    @Test
    fun `every shipped font is an encoder and every encoder font is shipped`() {
        val fonts = Encoder.entries.mapNotNull { it.font }
        assertEquals(TestFigletFonts.names, fonts)
        for (encoder in Encoder.entries.filter { it.font != null }) {
            assertEquals("x-figlet-${encoder.font}", encoder.code)
            assertTrue(encoder.label.startsWith("ASCII art: "))
        }
    }

    @Test
    fun `the reader takes every shipped font whole`() {
        for (name in TestFigletFonts.names) {
            val text = TestFigletFonts.text(name)
            val header = text.lineSequence().first().split(' ')
            val font = FigFont.parse(text)
            assertEquals(name, header[1].toInt(), font.height)
            assertEquals(name, header[0][5], font.hardblank)
            for (code in (32..126) + FigFont.DEUTSCH) {
                val glyph = font.glyph(code)
                assertTrue("$name lacks $code", glyph != null)
                assertEquals(font.height, glyph!!.size)
                assertTrue("$name $code rows differ in width", glyph.all { it.length == glyph[0].length })
            }
            // The code-tagged characters after the required ones are read too (some repeat a required one).
            val tags = text.lines().map { it.trimEnd() }.filter { !it.endsWith('@') }.mapNotNull { TAG.find(it)?.groupValues?.get(1) }
                .map { tag ->
                    val digits = tag.removePrefix("-")
                    val code = if (digits.startsWith("0x", ignoreCase = true)) digits.substring(2).toInt(16) else digits.toInt()
                    if (tag.startsWith('-')) -code else code
                }
            // Standard has one more than its header counts (0xCA0, added in 2012).
            assertTrue(name, tags.size >= header[8].toInt())
            assertTrue(name, tags.all { font.has(it) })
            assertTrue(name, font.codePoints.size > 102)
            assertTrue("$name is pure ASCII", text.all { it.code < 128 })
        }
    }

    @Test
    fun `the shipped fonts ask for smushing or kerning as their headers say`() {
        assertEquals(FigFont.SMUSHING or 15, standard.layout and 255)
        assertEquals(FigFont.KERNING, TestFigletFonts.font("block").layout and 255)
        assertEquals(FigFont.SMUSHING, TestFigletFonts.font("shadow").layout and 255)
    }

    @Test
    fun `the reader follows the spec on endmarks, code tags and the old layout`() {
        val font = FigFont.parse(tinyFont(extra = "0x41 capital A again\nX#\nX##\n0101 octal A\nO#\nO##\n-1 never used\nN#\nN##\n"))
        assertEquals('$', font.hardblank)
        assertEquals(2, font.height)
        assertEquals(FigFont.KERNING, font.layout) // old layout 0, no full layout
        assertEquals(listOf("O", "O"), font.glyph(65)) // 0x41, then octal 0101 replaces it
        assertNull(font.glyph(-1))
        assertEquals(listOf("a ", "aa"), font.glyph(97)) // endmarks gone, rows padded to one width
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a file that is not a FIGfont is refused`() {
        FigFont.parse("hello\nworld\n")
    }

    // ------------------------------------------------------------------ rendering

    @Test
    fun `Standard draws a word as FIGlet 2_2_5 does, smushed`() {
        // FIGlet 2.2.5's own reference output (tests/res002.txt) for "thickens" in Standard.
        val expected = """
             _   _     _      _
            | |_| |__ (_) ___| | _____ _ __  ___
            | __| '_ \| |/ __| |/ / _ \ '_ \/ __|
            | |_| | | | | (__|   <  __/ | | \__ \
             \__|_| |_|_|\___|_|\_\___|_| |_|___/
        """.trimIndent()
        assertEquals(expected, Figlet.banner("thickens", standard, maxWidth = 80))
    }

    @Test
    fun `hardblanks become spaces`() {
        // Standard's space is " $": the hardblank keeps the words apart and is printed as a space.
        assertTrue(standard.glyph(' '.code)!!.any { it.contains('$') })
        val banner = Figlet.banner("a b", standard, maxWidth = 80)
        assertFalse(banner.contains('$'))
        // In the tiny font "x" is "x " and the space " $": both blanks and the hardblank are spaces.
        val tiny = FigFont.parse(tinyFont())
        assertEquals("x   y\nxx  yy", Figlet.banner("x y", tiny, maxWidth = 80))
    }

    @Test
    fun `no row has trailing spaces and there are no blank rows above or below`() {
        for (name in TestFigletFonts.names) {
            val banner = Figlet.banner("Hi there", TestFigletFonts.font(name))
            val rows = banner.split('\n')
            assertTrue(name, rows.none { it.endsWith(' ') })
            assertTrue(name, rows.first().isNotBlank() && rows.last().isNotBlank())
        }
    }

    @Test
    fun `no row is wider than the limit, for long texts and long words`() {
        val words = "Supercalifragilisticexpialidocious Pneumonoultramicroscopicsilicovolcanoconiosis"
        for (name in TestFigletFonts.names) {
            val font = TestFigletFonts.font(name)
            for (text in listOf(long, words, "$long $words", "a\nb c\n\nd")) {
                for (width in listOf(Figlet.MAX_WIDTH, 20, 60)) {
                    val banner = Figlet.banner(text, font, width)
                    assertTrue("$name: empty for $text", banner.isNotEmpty())
                    for (row in banner.split('\n')) assertTrue("$name at $width: ${row.length}: $row", row.length <= width)
                }
            }
        }
    }

    @Test
    fun `a long text wraps at spaces into banners with a blank line between them`() {
        // "hi" is 9 columns and "you" 19 in Standard: together they do not fit in 20.
        val banner = Figlet.banner("hi you", standard, maxWidth = 20)
        val blocks = banner.split("\n\n")
        assertEquals(listOf(Figlet.banner("hi", standard, 20), Figlet.banner("you", standard, 20)), blocks)
        assertEquals(1, Figlet.banner("hi you", standard, 80).split("\n\n").size)
        // "thickens" is 37 columns: broken between letters into pieces that fit.
        val pieces = Figlet.banner("thickens", standard).split("\n\n")
        assertTrue(pieces.size >= 2)
        assertTrue(pieces.all { piece -> piece.lines().all { it.length <= Figlet.MAX_WIDTH } })
    }

    @Test
    fun `Cyrillic is drawn in Latin letters`() {
        assertEquals(Figlet.banner("Privet", standard), Figlet.banner("Привет", standard))
        assertEquals(Figlet.banner("SHCHI", standard), Figlet.banner("ЩИ", standard))
        assertEquals(Figlet.banner("Shchuka", standard), Figlet.banner("Щука", standard))
    }

    @Test
    fun `a word with a character that has no Latin spelling is left as it is`() {
        assertEquals("שלום", Figlet.banner("שלום", standard))
        assertEquals("שָׁלוֹם", Figlet.banner("שָׁלוֹם", standard)) // with its vowel marks
        assertEquals("😀", Figlet.banner("😀", standard))
        assertEquals("o😀k", Figlet.banner("o😀k", standard))
        // Kept words next to each other share one line, with single spaces, between the banners.
        val hello = Figlet.banner("hello", standard)
        assertEquals("$hello\n\nשלום עולם", Figlet.banner("hello  שלום עולם", standard))
        assertEquals("$hello\n\n🎉\n\n$hello", Figlet.banner("hello 🎉 hello", standard))
        assertEquals("${Figlet.banner("Privet", standard)}\n\nשלום!", Figlet.banner("Привет שלום!", standard))
        // A line break still starts a new piece.
        assertEquals("שלום\n\nעולם", Figlet.banner("שלום\nעולם", standard))
    }

    @Test
    fun `typographic characters are made plain and a letter loses only its accent`() {
        assertEquals(Figlet.banner("it's", standard), Figlet.banner("it’s", standard))
        // "e" followed by a combining acute accent: the lone mark is dropped, the word is still drawn.
        assertEquals(Figlet.banner("cafe", TestFigletFonts.font("block")), Figlet.banner("café", TestFigletFonts.font("block")))
        // "ъ" alone has an empty Latin spelling: nothing is drawn and nothing kept.
        assertEquals(Figlet.banner("ok", standard), Figlet.banner("ok ъ", standard))
        // Standard has Latin-2 letters of its own; a letter it lacks loses its accent.
        assertTrue(standard.has('ő'.code))
        assertEquals(Figlet.banner("o", TestFigletFonts.font("block")), Figlet.banner("ő", TestFigletFonts.font("block")))
    }

    @Test
    fun `empty text gives an empty banner`() {
        assertEquals("", Figlet.banner("", standard))
        assertEquals("", Figlet.banner("   \n ", standard))
    }

    // ------------------------------------------------------------------ the encoders

    @Test
    fun `the banner encoders draw the text in their font and cannot be read back`() {
        assertEquals(Figlet.banner("Hi", standard), Encoder.FIGLET_STANDARD.encode("Hi"))
        for (encoder in Encoder.entries.filter { it.font != null }) {
            val banner = encoder.encode("Hi")
            assertTrue(encoder.name, banner.lines().size >= 2)
            assertNull(encoder.decode(banner))
        }
    }

    @Test
    fun `with no fonts installed the text comes back as it is`() {
        FigletFonts.install { null }
        try {
            assertEquals("Hi", Encoder.FIGLET_BIG.encode("Hi"))
        } finally {
            TestFigletFonts.install()
        }
    }

    /**
     * A FIGfont two rows high with the old layout 0 (kerning): every required character is its own letter
     * on the first row and doubled on the second; the space is " $" over "$$". [extra] adds tagged ones.
     */
    private fun tinyFont(extra: String = ""): String {
        val out = StringBuilder("flf2a$ 2 1 4 0 1\ncomment line\n")
        for (code in (32..126) + FigFont.DEUTSCH) {
            when (code) {
                32 -> out.append(" $@\n$$@@\n")
                '@'.code -> out.append("@#\n@@##\n")
                else -> {
                    val c = code.toChar()
                    out.append("$c@\n$c$c@@\n")
                }
            }
        }
        return out.append(extra).toString()
    }
}
