package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeModes
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Skins (#494): one pick sets every part, it is stored and read back, and every legend stays readable. */
class SkinsTest {

    @Test
    fun `choosing a skin sets all its parts`() {
        val before = KeyboardStyle(case = KeyboardCase.PLATE, cornerPct = 30, uppercaseLegends = false)
        for (skin in Skins.ALL) {
            val s = before.withSkin(skin)
            assertEquals(skin.id, s.skin)
            assertSame(skin.theme, s.theme)
            assertEquals(skin.shape, s.shape)
            // The skin's own corner, or the shape's.
            val corner = skin.corner
            if (corner == null) assertEquals(KeyboardStyle.OWN, s.cornerPct) else assertEquals(corner, s.cornerRatio, 0.005f)
            assertEquals(skin.sculpt, s.sculpt)
            assertEquals(skin.outline, s.outline)
            assertEquals(skin.effects, s.effects)
            assertEquals(skin.deck, s.deck)
            assertEquals(skin.font.font, s.font)
            assertEquals(skin.font.weight, s.legendWeight)
            assertEquals(skin.font.italic, s.legendItalic)
            assertEquals(skin.font.uppercase, s.uppercaseLegends)
            assertEquals(skin.letterStyle, s.letterStyle)
            assertEquals(KeyboardCase.NONE, s.case)
            assertEquals(Backdrop.NONE, s.backdrop)
            assertTrue(s.wears(skin))
        }
    }

    @Test
    fun `a part changed after the skin stays changed`() {
        val s = KeyboardStyle().withSkin(Skins480.INDUSTRIAL).copy(font = LegendFont.SERIF, uppercaseLegends = false)
        assertEquals(LegendFont.SERIF, s.font)
        assertFalse(s.uppercaseLegends)
        assertTrue(s.wears(Skins480.INDUSTRIAL))
        // Another theme from the gallery: the skin is no longer the one worn.
        assertFalse(s.withTheme(Themes.PAPER).wears(Skins480.INDUSTRIAL))
        // A key shape of its own goes back to the shape's rounded outline.
        assertEquals(KeyOutline.ROUNDED, s.copy(outline = KeyOutline.HEX_FLAT).withShape(KeyShape.FLAT).outline)
    }

    @Test
    fun `a case or a background replaces the skin's deck`() {
        val s = KeyboardStyle().withSkin(Skins480.SPACE_MISSION)
        assertTrue(s.deck != null)
        assertNull(s.withCase(KeyboardCase.PLATE).deck)
        assertNull(s.withBackdrop(Backdrop.entries.first { it != Backdrop.NONE && it != Backdrop.PHOTO }).deck)
        // No case keeps it.
        assertEquals(s.deck, s.withCase(KeyboardCase.NONE).deck)
    }

    @Test
    fun `a skin is stored and read back whole`() {
        for (skin in Skins.ALL) {
            val s = KeyboardStyle().withSkin(skin)
            assertEquals(s, KeyboardStyle.fromMap(s.toMap()))
            // Decorations and the deck turned off stay off.
            val plain = s.copy(effects = KeyEffects.NONE, deck = null, outline = KeyOutline.HEX_POINTY)
            assertEquals(plain, KeyboardStyle.fromMap(plain.toMap()))
        }
    }

    @Test
    fun `an unknown skin reads as none and falls back safely`() {
        val m = KeyboardStyle().withSkin(Skins480.HAZARD_LAB).toMap() +
            mapOf(KeyboardStyle.SKIN to "from_the_future", KeyboardStyle.THEME to "skin_from_the_future")
        val s = KeyboardStyle.fromMap(m)
        assertEquals("", s.skin)
        assertEquals(KeyEffects.NONE, s.effects)
        assertNull(s.deck)
        assertEquals(Themes.GRAPHITE, s.theme)
    }

    @Test
    fun `a style saved before skins draws as it did`() {
        val s = KeyboardStyle.fromMap(KeyboardStyle().toMap() - setOf(KeyboardStyle.SKIN, KeyboardStyle.OUTLINE,
            KeyboardStyle.SKIN_EFFECTS, KeyboardStyle.SKIN_DECK, KeyboardStyle.ITALIC))
        assertEquals(KeyboardStyle(), s)
        // No look of its own: the keycap draws exactly as before skins.
        assertNull(CapLook.of(s.outline, s.effects, KeyRole.LETTER, 1, plainCap = true))
    }

    @Test
    fun `a skin's theme is found by its id and has no other side`() {
        for (skin in Skins.ALL) {
            assertTrue(skin.theme.id.startsWith(Skins.THEME_PREFIX))
            assertSame(skin.theme, Themes.byId(skin.theme.id))
            assertFalse("skin themes stay out of the theme gallery", skin.theme in Themes.ALL)
            for (mode in ThemeMode.entries) for (night in listOf(false, true)) {
                assertSame("${skin.id} $mode", skin.theme, ThemeModes.resolve(skin.theme, mode, night))
            }
        }
        assertEquals(Skins.ALL.size, Skins.ALL.map { it.id }.toSet().size)
    }

    @Test
    fun `every legend of every skin keeps 4,5 to 1, a letter also on a pressed key`() {
        for (skin in Skins.ALL) {
            val t = skin.theme
            // The scattered letter palettes too (#613's powder pans): every one is some letter's.
            val palettes = mapOf("letter" to t.letter, "function" to t.function, "accent" to t.accent) +
                t.roles.mapKeys { it.key.name } + t.letters.mapIndexed { i, p -> "letters[$i]" to p }
            for ((name, p) in palettes) {
                for (face in faces(p)) assertReadable("${skin.id} $name legend", p.legend, face)
                // The corner symbol, as KeyboardThemeTest checks every theme's: on the key at rest.
                assertReadable("${skin.id} $name hint", t.hintFor(p), p.top)
            }
            assertReadable("${skin.id} strip", t.stripText, t.deck)
            assertReadable("${skin.id} popup", t.popupText, t.popup)
            // The deck the strip text lies on, at its lightest.
            skin.deck?.let { assertReadable("${skin.id} strip on deck", t.stripText, lighter(it.top, it.bottom)) }
        }
    }

    @Test
    fun `a textured cap's legend reads on the texture's darkest patches too`() {
        // Carved stone's cloud ink darkens the stone under the legend (#593).
        val skin = Skins484.CARVED_STONE
        val ink = skin.effects.caps.filterIsInstance<CapEffect.Texture>().first { KeyRole.LETTER in it.roles }
        val patch = ThemeColors.mix(skin.theme.letter.top, ink.ink, ink.amount)
        assertReadable("carved_stone legend on its cloud", skin.theme.letter.legend, patch)
    }

    @Test
    fun `a legend reads on the face a dome or a glass block paints over its palette`() {
        // #613: a dome paints the face from its light middle outward, a glass block a liquid under the legend.
        for (skin in Skins.ALL) for (role in KeyRole.entries) {
            val caps = skin.effects.capsFor(role)
            val p = skin.theme.paletteFor(role, palette(skin.theme, role))
            caps.filterIsInstance<Dome>().firstOrNull()?.let { d ->
                // The legend lies in the inner half of the dome; a press darkens the dome toward the side.
                for (face in listOf(d.center, ThemeColors.mix(d.center, d.edge, DOME_LEGEND))) {
                    for (f in pressed(face, p)) assertReadable("${skin.id} $role legend on its dome", p.legend, f)
                }
            }
            caps.filterIsInstance<GlassBlock>().firstOrNull()?.let { g ->
                for (face in listOf(g.liquidTop, g.liquidBottom)) {
                    for (f in pressed(face, p)) assertReadable("${skin.id} $role legend on its liquid", p.legend, f)
                }
            }
        }
    }

    @Test
    fun `a see-through face's legend reads over the deck's darkest patch and the shadow under the key`() {
        // #613's aqua gel: the face lets the deck show through, under it the key's own soft shadow.
        for (skin in Skins613.ALL) {
            val deck = skin.deck ?: continue
            val darkest = DeckTextures.render(deck, PANEL_W, PANEL_H, DENSITY).minByOrNull { ThemeColors.luminance(it or OPAQUE) }!! or OPAQUE
            val bed = deck.bed?.light ?: 0
            val under = ThemeColors.mix(darkest, bed or OPAQUE, (bed ushr 24) / 255f)
            for (role in KeyRole.entries) {
                val clear = skin.effects.capsFor(role).filterIsInstance<CapEffect.Translucent>().firstOrNull() ?: continue
                val p = skin.theme.paletteFor(role, palette(skin.theme, role))
                // The face's own shading toward its foot darkens it a little more, at its strongest.
                val shade = skin.effects.capsFor(role).filterIsInstance<CapEffect.FaceShade>().firstOrNull()?.bottom ?: 0
                for (top in faces(p)) {
                    val face = ThemeColors.mix(ThemeColors.mix(under, top, clear.alpha), shade or OPAQUE, (shade ushr 24) / 255f)
                    assertReadable("${skin.id} $role legend through its face", p.legend, face)
                    assertReadable("${skin.id} $role hint through its face", skin.theme.hintFor(p), face)
                }
            }
        }
    }

    /** The palette a key of [role] is drawn in before its skin's own [KeyboardTheme.roles], as the keyboard picks it. */
    private fun palette(t: KeyboardTheme, role: KeyRole): KeyPalette = when (role) {
        KeyRole.ENTER -> t.accent
        // Punctuation sits in the letter rows and takes the letters' palette (DynamicKeyboardView.makeKeyCell).
        KeyRole.LETTER, KeyRole.DIGIT, KeyRole.SPACE, KeyRole.PUNCT -> t.letter
        else -> t.function
    }

    /** [face] at rest and fully pressed, a press darkening it toward [p]'s side as the cap does. */
    private fun pressed(face: Int, p: KeyPalette) = listOf(face, ThemeColors.mix(face, p.side, KeyLights.PRESS_DARKEN))

    @Test
    fun `decorations go only to the keys of their roles`() {
        val e = Skins480.SPACE_MISSION.effects
        assertTrue(e.decorFor(KeyRole.ENTER).isNotEmpty())
        assertTrue(e.decorFor(KeyRole.SHIFT).isEmpty())
        assertTrue(CapLook.of(KeyOutline.ROUNDED, e, KeyRole.SHIFT, 0, plainCap = true)!!.decor.isEmpty())
        val industrial = Skins480.INDUSTRIAL.effects
        assertEquals(R.string.skin_caption_shift, industrial.captionFor(KeyRole.SHIFT)?.text)
        assertNull(industrial.captionFor(KeyRole.LETTER))
        // A key with nothing of its own draws as before skins.
        assertNull(CapLook.of(KeyOutline.ROUNDED, KeyEffects(decor = e.decor), KeyRole.SHIFT, 0, plainCap = true))
        // Round, soft and mechanical keys keep their own outline and take no cap effects, only decorations.
        val glow = KeyEffects(caps = listOf(CapEffect.GlowOutline(0xFF00FFFF.toInt())))
        assertNull(CapLook.of(KeyOutline.HEX_FLAT, glow, KeyRole.LETTER, 0, plainCap = false))
        assertTrue(CapLook.of(KeyOutline.HEX_FLAT, glow, KeyRole.LETTER, 0, plainCap = true)!!.pathCap)
        // Round (typewriter) keys keep their own outline and take only the light under them and the glints.
        val halo = CapEffect.Halo(0xFFFFFFFF.toInt())
        val glint = CapEffect.Glint()
        val round = CapLook.of(KeyOutline.HEX_FLAT, KeyEffects(caps = listOf(halo, glint, CapEffect.Gloss())), KeyRole.LETTER, 0,
            plainCap = false, roundCap = true)!!
        assertEquals(KeyOutline.ROUNDED, round.outline)
        assertEquals(listOf(halo, glint), round.caps)
        assertNull(CapLook.of(KeyOutline.ROUNDED, KeyEffects(caps = listOf(CapEffect.Gloss())), KeyRole.LETTER, 0, plainCap = false, roundCap = true))
    }

    @Test
    fun `a sculpted skin gives each row its own cap, the home row the lowest`() {
        val rows = 5
        val sculpt = CapSculpt.ROWS
        val home = sculpt.at(2, rows)
        assertEquals(home, sculpt.at(-1, rows))
        for (r in 0 until rows) assertTrue("row $r", sculpt.at(r, rows).lip >= home.lip)
        // The bottom row always takes the last entry, whatever the page's rows.
        assertEquals(sculpt.lips.last(), sculpt.at(3, 4).lip)
        // A 3D height or another shape set by the user draws the shape's plain cap.
        val worn = KeyboardStyle().withSkin(Skins480.SPACE_MISSION)
        assertEquals(sculpt, worn.sculpt)
        assertNull(worn.copy(depthPct = 40).sculpt)
        assertNull(worn.withShape(KeyShape.FLAT).sculpt)
    }

    /** The face at rest and fully pressed (darkened toward the side). */
    private fun faces(p: KeyPalette) = listOf(p.top, ThemeColors.mix(p.top, p.side, KeyLights.PRESS_DARKEN))

    private companion object {
        /** How far out from a dome's light middle a legend reaches, as a share of its blend to the edge. */
        const val DOME_LEGEND = 0.5f
        /** A phone's keys at xxhdpi, in px, for a deck rendered whole. */
        const val PANEL_W = 1200
        const val PANEL_H = 800
        const val DENSITY = 3f
        const val OPAQUE = 0xFF000000.toInt()
    }

    private fun lighter(a: Int, b: Int) =if (ThemeColors.luminance(a) >= ThemeColors.luminance(b)) a else b

    private fun assertReadable(what: String, fg: Int, bg: Int) {
        val c = ThemeColors.contrast(fg, bg)
        assertTrue("$what: %.2f < 4.5 (%08X on %08X)".format(c, fg, bg), c >= ThemeColors.MIN_CONTRAST)
    }
}
