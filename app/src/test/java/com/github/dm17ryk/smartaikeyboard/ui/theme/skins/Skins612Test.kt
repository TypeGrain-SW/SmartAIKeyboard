package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The atelier skins (#612): together in the gallery before the gems, and every legend reads at 4.5:1 on what its face really shows,
 * at rest and pressed: the palette, a dome painted over it (its light middle and half way out, where a legend
 * reaches), a dial's sunburst at its lightest and darkest.
 */
class Skins612Test {

    @Test
    fun `the atelier skins are together in the gallery, just before the gems`() {
        val group = Skins612.ALL + Skins611.ALL
        val at = Skins.ALL.indexOf(Skins612.ALL.first())
        assertEquals(group, Skins.ALL.subList(at, at + group.size))
        for (skin in Skins612.ALL) assertTrue(skin.id, skin.theme.id.startsWith(Skins.THEME_PREFIX))
    }

    @Test
    fun `every atelier legend reads on every face it lies on`() {
        for (skin in Skins612.ALL) {
            val t = skin.theme
            for (role in KeyRole.entries) {
                val p = palette(t, role)
                val caps = skin.effects.capsFor(role)
                // Each face at rest and pressed, as it is drawn: the keycap and a dome darken toward the side
                // (BeautyCaps), a dial toward its own dark (AtelierCaps).
                val faces = pressed(p.top, p.side).toMutableList()
                caps.filterIsInstance<Dome>().firstOrNull()?.let { d ->
                    faces += pressed(d.center, p.side)
                    faces += pressed(ThemeColors.mix(d.center, d.edge, DOME_LEGEND), p.side)
                }
                caps.filterIsInstance<Sunburst>().firstOrNull()?.let { s -> for (c in listOf(s.light, s.mid, s.dark)) faces += pressed(c, s.dark) }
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

    @Test
    fun `the framed Enters show their metal frame with the green line well inside it, as the mockups`() {
        for (skin in listOf(Skins612.QUILTED_RED, Skins612.NAVY_BAROQUE, Skins612.IVORY_EMERALD)) {
            val enter = skin.effects.capsFor(KeyRole.ENTER)
            val frame = enter.filterIsInstance<CapEffect.Rim>().first()
            val line = enter.filterIsInstance<CapEffect.InnerLine>().first()
            assertTrue(skin.id, frame.widthDp >= MIN_FRAME_DP)
            assertTrue(skin.id, line.insetDp > frame.widthDp + MIN_FRAME_DP)
        }
    }

    @Test
    fun `the pearl and watch Enters glow strong and wide past their bezels, as the mockups`() {
        val plain = Skins612.QUILTED_RED.effects.capsFor(KeyRole.ENTER).filterIsInstance<CapEffect.Halo>().first { it.under }
        for (skin in listOf(Skins612.PEARL_ROSE, Skins612.WATCH_DIAL)) {
            val halo = skin.effects.capsFor(KeyRole.ENTER).filterIsInstance<CapEffect.Halo>().first { it.under }
            assertTrue(skin.id, (halo.color ushr 24) > (plain.color ushr 24))
            assertTrue(skin.id, halo.spreadDp >= 2 * plain.spreadDp)
        }
    }

    @Test
    fun `a skin's own outline for a kind of key goes to that key only`() {
        val pill = mapOf(KeyRole.ENTER to KeyOutline.PILL)
        val effects = Skins612.WATCH_DIAL.effects
        assertEquals(KeyOutline.PILL, CapLook.of(KeyOutline.CIRCLE, effects, KeyRole.ENTER, 0, plainCap = true, outlines = pill)!!.outline)
        for (role in KeyRole.entries - KeyRole.ENTER) {
            assertEquals(role.name, KeyOutline.CIRCLE, CapLook.of(KeyOutline.CIRCLE, effects, role, 0, plainCap = true, outlines = pill)!!.outline)
        }
        // A round, soft or mechanical key keeps its own cap.
        assertNull(CapLook.of(KeyOutline.CIRCLE, KeyEffects.NONE, KeyRole.ENTER, 0, plainCap = false, outlines = pill))
        // No outlines of its own: the skin's outline for every key, and nothing for a plain key.
        assertEquals(KeyOutline.CIRCLE, CapLook.of(KeyOutline.CIRCLE, KeyEffects.NONE, KeyRole.ENTER, 0, plainCap = true, outlines = emptyMap())!!.outline)
        assertNull(CapLook.of(KeyOutline.ROUNDED, KeyEffects.NONE, KeyRole.ENTER, 0, plainCap = true, outlines = emptyMap()))
    }

    @Test
    fun `the pill Enter stays with the round outline, not with the decorations`() {
        for (skin in listOf(Skins612.PEARL_ROSE, Skins612.WATCH_DIAL)) {
            val worn = KeyboardStyle().withSkin(skin)
            assertEquals(skin.id, mapOf(KeyRole.ENTER to KeyOutline.PILL), worn.roleOutlines)
            // Decorations off: still a pill among round keys.
            val plain = worn.copy(effects = KeyEffects.NONE)
            assertEquals(skin.id, mapOf(KeyRole.ENTER to KeyOutline.PILL), plain.roleOutlines)
            val enter = CapLook.of(plain.outline, plain.effects, KeyRole.ENTER, 0, plainCap = true, outlines = plain.roleOutlines)
            assertEquals(skin.id, KeyOutline.PILL, enter?.outline)
            // A new shape, or a theme bringing its own, makes the keys rounded rectangles: the Enter too.
            assertEquals(skin.id, emptyMap<KeyRole, KeyOutline>(), worn.withShape(KeyShape.FLAT).roleOutlines)
            val themed = Themes.ALL.first { it.skin != null }
            assertEquals(skin.id, emptyMap<KeyRole, KeyOutline>(), worn.withTheme(themed).roleOutlines)
        }
    }

    /** [face] at rest and fully pressed, darkened toward [toward] as the keycap darkens it. */
    private fun pressed(face: Int, toward: Int) = listOf(face, ThemeColors.mix(face, toward, KeyLights.PRESS_DARKEN))

    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette =
        t.roles[role] ?: when (role) {
            KeyRole.ENTER -> t.accent
            KeyRole.SHIFT, KeyRole.DELETE, KeyRole.MODE, KeyRole.EMOJI -> t.function
            else -> t.letter
        }

    private companion object {
        /** How far out from a dome's light middle a legend reaches, as a share of its blend to the edge. */
        const val DOME_LEGEND = 0.5f
        /** A frame wide enough to read as one, and as much glass at least between it and the green line. */
        const val MIN_FRAME_DP = 1.5f
    }
}
