package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gem skins (#611): together in the gallery before the retro skins, cut stones on notched keys, and every legend reads at 4.5:1 on the
 * stone's table it lies on: its top and bottom, the gloss on its top left, and all of it darkened as when pressed.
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
                val faces = listOf(p.top, gem.tableTop, gem.tableBottom, lit)
                for (face in faces + faces.map { ThemeColors.mix(it, BLACK, KeyLights.PRESS_DARKEN) }) {
                    val c = ThemeColors.contrast(p.legend, face)
                    assertTrue("${skin.id} $role: %.2f < 4.5 (%08X on %08X)".format(c, p.legend, face), c >= ThemeColors.MIN_CONTRAST)
                }
            }
        }
    }

    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette =
        t.roles[role] ?: when (role) {
            KeyRole.ENTER -> t.accent
            KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI -> t.function
            else -> t.letter
        }

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val OPAQUE = 255f
    }
}
