package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gem skins (#611): together in the gallery before the retro skins, cut stones on notched keys. A legend reads at 4.5:1 on the stone's
 * table: its top and bottom, the gloss on its top left, and all of it darkened as when pressed. Only the table is
 * checked: a label wider than the table (about 68% of the stone's shorter side, as "123") runs onto the facets.
 * A corner hint lies on the facets, so it has a plate of its own (see [GemCut.plate]).
 */
class Skins611Test {

    @Test
    fun `the gem skins are together in the gallery, just after the atelier skins and before the retro skins`() {
        val group = Skins611.ALL + Skins610.ALL
        val at = Skins.ALL.indexOf(Skins611.ALL.first())
        assertEquals(group, Skins.ALL.subList(at, at + group.size))
        assertEquals(Skins612.ALL.last(), Skins.ALL[at - 1])
        for (skin in Skins611.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every key of a gem skin is a cut stone`() {
        for (skin in Skins611.ALL) {
            assertEquals(skin.id, KeyOutline.NOTCHED, skin.outline)
            for (role in KeyRole.entries) {
                assertTrue("${skin.id} $role", skin.effects.capsFor(role).filterIsInstance<GemCut>().size == 1)
            }
        }
    }

    @Test
    fun `every gem legend reads on the table it lies on`() {
        for (skin in Skins611.ALL) {
            val t = skin.theme
            for (role in KeyRole.entries) {
                val p = palette(t, role)
                val gem = skin.effects.capsFor(role).filterIsInstance<GemCut>().single()
                val lit = ThemeColors.mix(gem.tableTop, WHITE, gem.gloss / OPAQUE)
                for (face in pressed(listOf(p.top, gem.tableTop, gem.tableBottom, lit), p)) {
                    val c = ThemeColors.contrast(p.legend, face)
                    assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, p.legend, face), c >= ThemeColors.MIN_CONTRAST)
                }
            }
        }
    }

    /**
     * A corner hint lies in the facet rings, whose faces run from [GemCut.dark] to [GemCut.light] with every tone
     * between: no one color reads on all of them at the bar for hints. That bar is the legends' 4.5:1, as SkinsTest
     * and KeyboardThemeTest hold every hint to. So the hint lies on a plate (opaque, set in the stone): the hint
     * reads on it at rest and pressed. Every key that can carry a hint has one (Enter carries none).
     */
    @Test
    fun `every gem hint reads on its plate, as the facets under it are too light and too dark at once`() {
        for (skin in Skins611.ALL) {
            val t = skin.theme
            for (role in KeyRole.entries - KeyRole.ENTER) {
                val p = palette(t, role)
                val gem = skin.effects.capsFor(role).filterIsInstance<GemCut>().single()
                val hint = t.hintFor(p)
                // The facets' range: their dark and light faces and the middle tone between.
                val facets = listOf(gem.dark, ThemeColors.mix(gem.dark, gem.light, HALF), gem.light)
                assertFalse("${skin.id} $role: a hint on the bare facets would read", facets.all { readable(hint, it) })
                assertEquals("${skin.id} $role: the plate is opaque", OPAQUE.toInt(), gem.plate ushr 24)
                for (plate in pressed(listOf(gem.plate), p)) {
                    val c = ThemeColors.contrast(hint, plate)
                    assertTrue("${skin.id} $role hint: %.2f < 4.5 (%08X on %08X)".format(c, hint, plate), c >= ThemeColors.MIN_CONTRAST)
                }
            }
        }
    }

    /** The palette a key of [role] is drawn in, as the keyboard picks it (see SkinsTest). */
    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette = t.paletteFor(role, when (role) {
        KeyRole.ENTER -> t.accent
        KeyRole.LETTER, KeyRole.DIGIT, KeyRole.SPACE, KeyRole.PUNCT -> t.letter
        else -> t.function
    })

    /** [faces] at rest and fully pressed: the stone darkens toward black, the plain cap toward [p]'s side. */
    private fun pressed(faces: List<Int>, p: KeyPalette): List<Int> = faces + faces.flatMap {
        listOf(ThemeColors.mix(it, BLACK, KeyLights.PRESS_DARKEN), ThemeColors.mix(it, p.side, KeyLights.PRESS_DARKEN))
    }

    private fun readable(fg: Int, bg: Int) = ThemeColors.contrast(fg, bg) >= ThemeColors.MIN_CONTRAST

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val OPAQUE = 255f
        const val HALF = 0.5f
    }
}
