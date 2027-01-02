package com.github.dm17ryk.smartaikeyboard.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The legend font gallery (#162): the list, the licenses, the stored choice and no missing letters. */
class LegendFontTest {

    @Test
    fun `at least fifteen fonts with unique names`() {
        assertTrue(LegendFont.entries.size >= 15)
        assertEquals(LegendFont.entries.size, LegendFont.entries.map { it.title }.toSet().size)
        assertEquals(LegendFont.entries.size, LegendFont.entries.map { it.face }.toSet().size)
    }

    @Test
    fun `every kind of font the issue asks for is there`() {
        val kinds = LegendFont.entries.map { it.category }.toSet()
        assertEquals(FontCategory.entries.toSet(), kinds)
    }

    @Test
    fun `every font is open licensed and named in the notices`() {
        val notice = LegendFont.noticeText()
        for (font in LegendFont.entries) assertTrue(font.name, font.license in setOf(FontLicense.OFL, FontLicense.APACHE_2))
        for (license in FontLicense.entries) {
            // Whole names under each license, so "Roboto" is not found inside "Roboto Slab".
            val listed = Regex(Regex.escape(license.title) + ": ([^.]*)\\.").find(notice)
                ?.groupValues?.get(1)?.split(", ")?.toSet().orEmpty()
            val faces = LegendFont.entries.filter { it.license == license }.map { it.face }.toSet()
            assertEquals(license.title, faces, listed)
        }
    }

    @Test
    fun `old saved fonts keep their names`() {
        for (name in listOf("SANS", "SERIF", "TYPEWRITER")) assertEquals(name, LegendFont.byName(name).name)
        assertEquals(LegendFont.SANS, LegendFont.byName("NO_SUCH_FONT"))
        assertTrue(LegendFont.entries.filter { !it.downloadable }.map { it.name }.containsAll(listOf("SANS", "SERIF", "TYPEWRITER")))
    }

    @Test
    fun `every font draws Latin itself and English, Russian and Hebrew at least by fallback`() {
        for (font in LegendFont.entries) {
            assertTrue(font.name, font.drawsItself(Script.LATIN))
            for (script in Script.REQUIRED) assertTrue("${font.name} leaves $script as boxes", font.covers(script))
        }
    }

    @Test
    fun `Russian and Hebrew users have fonts that draw their letters themselves`() {
        for (script in listOf(Script.CYRILLIC, Script.HEBREW)) {
            val own = LegendFont.entries.filter { it.drawsItself(script) }
            assertTrue("only ${own.size} fonts draw $script", own.size >= 5)
        }
    }

    @Test
    fun `the system fallback chains draw every required script`() {
        for (f in FallbackFamily.entries) assertTrue(f.name, f.scripts.containsAll(Script.REQUIRED))
    }

    @Test
    fun `a font covers a script through its own fallback family`() {
        for (font in LegendFont.entries) for (script in Script.entries) {
            assertEquals("${font.name} $script", script in font.scripts || font.fallback.covers(script), font.covers(script))
        }
        // The closest weight, the lighter of two equally close.
        assertEquals(LegendWeight.REGULAR, LegendFont.PT_SERIF.nearest(LegendWeight.MEDIUM))
        assertEquals(LegendWeight.BOLD, LegendFont.SERIF.nearest(LegendWeight.BOLD))
    }

    @Test
    fun `every letter of the shipped layouts is in a script every font covers`() {
        val dir = listOf("src/main/res/xml", "app/src/main/res/xml").map(::File).firstOrNull { it.isDirectory }
        assertNotNull("res/xml not found from ${File(".").absolutePath}", dir)
        // A key's label attribute: l="...".
        val label = Regex("\\bl=\"([^\"]*)\"")
        // listFiles gives null when the folder cannot be read: that counts as no layouts.
        val layouts = dir?.listFiles { f -> f.name.startsWith("layout_") }.orEmpty().toList()
        assertTrue("expected at least 3 layout_*.xml in ${dir?.absolutePath}, found ${layouts.size}", layouts.size >= 3)
        // The pages of Arabic script (#1291) come with their packs: their files are beside the tools.
        val repo = dir!!.absoluteFile.normalize().parentFile!!.parentFile!!.parentFile!!.parentFile!!.parentFile!!
        val inPacks = listOf("arabic", "persian", "urdu").map { File(repo, "tools/langpacks/layouts/$it.xml") }
        val seen = mutableSetOf<Script>()
        for (layout in layouts + inPacks) {
            for (m in label.findAll(layout.readText(Charsets.UTF_8))) {
                m.groupValues[1].codePoints().forEach { cp ->
                    if (!Character.isLetter(cp)) return@forEach
                    val script = Script.of(cp)
                    assertTrue("${layout.name}: ${String(Character.toChars(cp))} is in no known script", script != null)
                    seen += script!!
                    for (font in LegendFont.entries) assertTrue("${font.name} misses ${layout.name}", font.covers(script))
                }
            }
        }
        assertTrue(seen.containsAll(Script.REQUIRED))
    }

    @Test
    fun `every font offers its default weight and regular`() {
        for (font in LegendFont.entries) {
            assertTrue(font.name, font.defaultWeight in font.weights)
            assertTrue(font.name, LegendWeight.REGULAR in font.weights)
            assertEquals(font.weights.size, font.weights.toSet().size)
        }
    }

    @Test
    fun `a weight the font lacks draws as the nearest it has`() {
        assertEquals(LegendWeight.REGULAR, LegendFont.VARELA_ROUND.nearest(LegendWeight.BOLD))
        assertEquals(LegendWeight.REGULAR, LegendFont.SERIF.nearest(LegendWeight.MEDIUM))
        assertEquals(LegendWeight.MEDIUM, LegendFont.RUBIK.nearest(LegendWeight.MEDIUM))
        assertEquals(LegendWeight.BOLD, LegendFont.TINOS.nearest(LegendWeight.BOLD))
    }

    @Test
    fun `the chosen font and weight survive a restart`() {
        for (font in LegendFont.entries) for (weight in LegendWeight.entries) {
            val style = KeyboardStyle(font = font, legendWeight = weight)
            val back = KeyboardStyle.fromMap(style.toMap())
            assertEquals(font, back.font)
            assertEquals(weight, back.legendWeight)
            assertEquals(font.nearest(weight), back.legendWeightShown)
        }
    }

    @Test
    fun `a style saved before weights existed keeps the font's own weight`() {
        val old = mapOf(KeyboardStyle.FONT to "SERIF")
        assertEquals(LegendWeight.BOLD, KeyboardStyle.fromMap(old).legendWeight)
        assertEquals(LegendWeight.MEDIUM, KeyboardStyle.fromMap(emptyMap()).legendWeight)
        assertEquals(LegendWeight.MEDIUM, KeyboardStyle.fromMap(mapOf(KeyboardStyle.WEIGHT to "HEAVY")).legendWeight)
    }

    @Test
    fun `a theme's skin brings its font's own weight`() {
        val mine = KeyboardStyle(font = LegendFont.RUBIK, legendWeight = LegendWeight.REGULAR)
        val skinned = mine.withTheme(Themes.byId("walnut_brass"))
        assertEquals(LegendFont.TYPEWRITER, skinned.font)
        assertEquals(LegendWeight.BOLD, skinned.legendWeight)
        assertEquals(LegendWeight.REGULAR, mine.withTheme(Themes.SAGE).legendWeight)
    }

    @Test
    fun `only the script font draws its symbols in another font`() {
        // Marck Script's symbols are hairlines and its copyright and registered signs swirls (#593).
        assertEquals(LegendFont.SERIF, LegendFont.MARCK_SCRIPT.symbolFont)
        for (f in LegendFont.entries - LegendFont.MARCK_SCRIPT) assertEquals(f.name, null, f.symbolFont)
    }
}
