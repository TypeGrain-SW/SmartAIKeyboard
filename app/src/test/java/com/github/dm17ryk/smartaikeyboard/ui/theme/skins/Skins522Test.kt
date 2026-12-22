package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The steampunk typewriter skins (#522): every key is a typewriter cap, the wide keys plates, and every
 * legend stays readable on its top as the cap draws it: on the paper's darkest grain, under the dome's
 * light, on the glass's lighter top and pressed.
 */
class Skins522Test {

    @Test
    fun `every key is a typewriter cap, 123, space and Enter plates`() {
        for (skin in Skins522.ALL) {
            assertEquals(skin.id, KeyShape.TYPEWRITER, skin.shape)
            for (role in KeyRole.ALL) {
                val caps = skin.effects.caps.filterIsInstance<CapEffect.TypeCap>().filter { role in it.roles }
                assertEquals("${skin.id} $role has one cap", 1, caps.size)
                assertEquals("${skin.id} $role plate", role in Skins522.PLATES, caps.single().plate)
            }
            assertTrue("${skin.id} is in the gallery", skin in Skins.ALL)
            assertTrue("${skin.id} has a description", skin.descriptionRes != null)
        }
    }

    @Test
    fun `the round caps keep their cap on round keys`() {
        val cap = Skins522.WALNUT.effects.caps.first()
        val look = CapLook.of(KeyOutline.ROUNDED, Skins522.WALNUT.effects, KeyRole.LETTER, 0, plainCap = false, roundCap = true)!!
        assertEquals(listOf(cap), look.caps)
    }

    @Test
    fun `a corner, height or rim the user changed gives the round key that follows it`() {
        val worn = KeyboardStyle().withSkin(Skins522.WALNUT)
        assertTrue("as the skin draws them", worn.ownRoundKeys)
        assertFalse("height", worn.copy(depthPct = 50).ownRoundKeys)
        assertFalse("corner", worn.copy(cornerPct = if (worn.cornerPct == 10) 20 else 10).ownRoundKeys)
        assertFalse("rim color", worn.copy(rimColor = RimColor.SILVER).ownRoundKeys)
        assertFalse("rim finish", worn.copy(rimFinish = RimFinish.MATTE).ownRoundKeys)
        val plain = CapLook.of(KeyOutline.ROUNDED, Skins522.WALNUT.effects, KeyRole.LETTER, 0, plainCap = false, roundCap = true, typeCap = false)
        assertTrue(plain == null || plain.caps.none { it is CapEffect.TypeCap })
    }

    @Test
    fun `every legend keeps 4,5 to 1 on its top as drawn`() {
        for ((what, ink, top) in worstTops()) {
            val c = ThemeColors.contrast(ink, top)
            assertTrue("$what: %.2f < 4.5 (%08X on %08X)".format(c, ink, top), c >= ThemeColors.MIN_CONTRAST)
        }
    }

    companion object {
        /** A top [top] pressed all the way: darkened toward its palette's [side]. */
        private fun pressed(top: Int, side: Int) = ThemeColors.mix(top, side, KeyLights.PRESS_DARKEN)

        /** [light] (with its alpha) laid over [under]. */
        private fun over(under: Int, light: Int) = ThemeColors.mix(under, light or 0xFF000000.toInt(), (light ushr 24) / 255f)

        /**
         * The legend and the top it is hardest to read on, per skin and key. Dark ink on paper: the darkest
         * grain, pressed. Light ink on glass: the lightest top, at its top edge under the dome's light (the
         * plates have no dome).
         */
        fun worstTops(): List<Triple<String, Int, Int>> {
            val walnut = Skins522.WALNUT.theme
            val paperSide = walnut.letter.side
            val darkPaper = pressed(Skins522.PAPER_GRAIN, paperSide)
            val black = Skins522.BLACK_GOLD
            val blackDome = black.effects.caps.filterIsInstance<CapEffect.TypeCap>().first().dome
            val rose = Skins522.ROSE_COPPER
            val roseDome = rose.effects.caps.filterIsInstance<CapEffect.TypeCap>().first().dome
            return listOf(
                Triple("walnut letter on grain, pressed", Skins522.WALNUT_INK, darkPaper),
                Triple("walnut letter on paper", Skins522.WALNUT_INK, Skins522.PAPER),
                Triple("walnut hint on grain, pressed", walnut.hintFor(walnut.letter), darkPaper),
                Triple("black and gold letter under the dome", Skins522.WHITE_INK, over(Skins522.GLASS_TOP, blackDome)),
                Triple("black and gold plate legend", Skins522.WHITE_INK, Skins522.GLASS_TOP),
                Triple("black and gold space word", Skins522.GOLD_INK, Skins522.GLASS_TOP),
                Triple("black and gold hint under the dome", black.theme.hintFor(black.theme.letter), over(Skins522.GLASS_TOP, blackDome)),
                Triple("rose letter under the dome", Skins522.ROSE_INK, over(Skins522.ROSE_TOP, roseDome)),
                Triple("rose plate legend", Skins522.ROSE_INK, Skins522.ROSE_TOP),
                Triple("rose space word", Skins522.ROSE_SPACE_INK, Skins522.ROSE_TOP),
                Triple("rose hint under the dome", rose.theme.hintFor(rose.theme.letter), over(Skins522.ROSE_TOP, roseDome)),
            )
        }
    }
}
