package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The atelier skins (#612): last in the gallery, and every legend reads at 4.5:1 on what its face really shows,
 * at rest and pressed: the palette, a dome painted over it (its light middle and half way out, where a legend
 * reaches), a dial's sunburst at its lightest and darkest.
 */
class Skins612Test {

    @Test
    fun `the atelier skins are together in the gallery, just before the gems`() {
        assertEquals(Skins612.ALL + Skins611.ALL, Skins.ALL.takeLast(Skins612.ALL.size + Skins611.ALL.size))
        for (skin in Skins612.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every atelier legend reads on every face it lies on`() {
        for (skin in Skins612.ALL) {
            val t = skin.theme
            for (role in KeyRole.entries) {
                val p = palette(t, role)
                val caps = skin.effects.capsFor(role)
                val faces = mutableListOf(p.top, ThemeColors.mix(p.top, p.side, KeyLights.PRESS_DARKEN))
                caps.filterIsInstance<Dome>().firstOrNull()?.let { d ->
                    faces += d.center
                    faces += ThemeColors.mix(d.center, d.edge, DOME_LEGEND)
                }
                caps.filterIsInstance<Sunburst>().firstOrNull()?.let { s -> faces += listOf(s.light, s.mid, s.dark) }
                for (face in faces) {
                    val c = ThemeColors.contrast(p.legend, face)
                    assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, p.legend, face), c >= ThemeColors.MIN_CONTRAST)
                }
            }
        }
    }

    @Test
    fun `the marks of the atelier skins stay on the space bar`() {
        for (skin in listOf(Skins612.NAVY_BAROQUE, Skins612.IVORY_EMERALD)) {
            assertTrue(skin.id, skin.effects.decor.all { it.roles == setOf(KeyRole.SPACE) })
        }
    }

    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette =
        t.roles[role] ?: when (role) {
            KeyRole.ENTER -> t.accent
            KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI -> t.function
            else -> t.letter
        }

    private companion object {
        /** How far out from a dome's light middle a legend reaches, as a share of its blend to the edge. */
        const val DOME_LEGEND = 0.5f
    }
}
