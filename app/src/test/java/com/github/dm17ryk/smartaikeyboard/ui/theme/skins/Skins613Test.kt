package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import org.junit.Assert.assertTrue
import org.junit.Test

/** The beauty skins' Enters (#613), tuned to their mockups: a strong, wide green light, and framed glass. */
class Skins613Test {

    @Test
    fun `every beauty Enter glows strong and wide past its rim, as the mockups`() {
        for (skin in Skins613.ALL) {
            val halo = skin.effects.capsFor(KeyRole.ENTER).filterIsInstance<CapEffect.Halo>().first { it.under }
            assertTrue(skin.id, (halo.color ushr 24) >= MIN_GLOW_ALPHA)
            assertTrue(skin.id, halo.spreadDp >= MIN_GLOW_DP)
        }
    }

    @Test
    fun `the palette and caramel Enters have a green frame line well inside their metal rims`() {
        for (skin in listOf(Skins613.EYESHADOW_PALETTE, Skins613.PEARL_CARAMEL)) {
            val enter = skin.effects.capsFor(KeyRole.ENTER)
            val rim = enter.filterIsInstance<CapEffect.Rim>().first()
            val line = enter.filterIsInstance<CapEffect.InnerLine>().first()
            assertTrue(skin.id, line.insetDp > rim.widthDp + MIN_GLASS_DP)
        }
    }

    private companion object {
        const val MIN_GLOW_ALPHA = 0xC8
        const val MIN_GLOW_DP = 6f
        /** How much glass shows between the rim and the frame line, at least. */
        const val MIN_GLASS_DP = 1f
    }
}
