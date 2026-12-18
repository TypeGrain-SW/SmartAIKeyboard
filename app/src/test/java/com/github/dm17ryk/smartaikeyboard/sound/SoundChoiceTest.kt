package com.github.dm17ryk.smartaikeyboard.sound

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Follow the skin (#529): each skin brings a pack, or the user picks one for every skin. */
class SoundChoiceTest {

    @Test
    fun `every skin brings a built-in pack that makes sounds`() {
        for (skin in Skins.ALL) {
            val p = SoundChoice.SKIN_PACKS[skin.id]
            assertTrue("${skin.id} has no pack", p != null)
            assertTrue("${skin.id} brings $p", p!!.synthesized)
            assertEquals(skin.id, p, SoundChoice.forSkin(skin.id))
        }
        // No pack for a skin that does not exist.
        assertEquals(Skins.ALL.map { it.id }.toSet(), SoundChoice.SKIN_PACKS.keys)
    }

    @Test
    fun `the skins sound like what they show`() {
        assertEquals(SoundProfile.TYPEWRITER, SoundChoice.forSkin("tw_vintage"))
        assertEquals(SoundProfile.CLICKY, SoundChoice.forSkin("hazard_lab"))
        assertEquals(SoundProfile.THOCK, SoundChoice.forSkin("industrial"))
        assertEquals(SoundProfile.BUBBLE, SoundChoice.forSkin("bubble_soap"))
        assertEquals(SoundProfile.BUBBLE, SoundChoice.forSkin("sweet_candy"))
        assertEquals(SoundProfile.WOOD, SoundChoice.forSkin("carved_stone"))
    }

    @Test
    fun `with no skin, Follow the skin is quiet as the keyboard was by default`() {
        assertEquals(SoundProfile.NONE, SoundChoice.forSkin(null))
        assertEquals(SoundProfile.NONE, SoundChoice.forSkin("a_skin_of_a_newer_version"))
        assertEquals(SoundProfile.NONE, SoundChoice.resolve(SoundChoice.FOLLOW_SKIN, null))
    }

    @Test
    fun `a chosen pack plays with every skin, Follow the skin plays the skin's`() {
        assertEquals(SoundProfile.TYPEWRITER, SoundChoice.resolve(SoundChoice.FOLLOW_SKIN, "tw_mint_chrome"))
        assertEquals(SoundProfile.WOOD, SoundChoice.resolve("wood", "tw_mint_chrome"))
        assertEquals(SoundProfile.WOOD, SoundChoice.resolve("wood", null))
        assertEquals(SoundProfile.NONE, SoundChoice.resolve("none", "tw_mint_chrome"))
        assertEquals(SoundProfile.SYSTEM, SoundChoice.resolve("system", "hazard_lab"))
    }

    @Test
    fun `Follow the skin is the default and an unknown pack follows the skin`() {
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundChoice.DEFAULT)
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundChoice.parse(null))
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundChoice.parse("my_sounds_from_a_newer_version"))
        assertEquals("thock", SoundChoice.parse("thock"))
        assertEquals(SoundChoice.FOLLOW_SKIN, SoundChoice.parse(SoundChoice.FOLLOW_SKIN))
    }

    @Test
    fun `a skin is worn only while its theme is on`() {
        val skin = Skins.byId("hazard_lab")!!
        assertEquals("hazard_lab", SoundChoice.wornSkin(skin.id, skin.theme.id))
        assertNull("another theme picked after it", SoundChoice.wornSkin(skin.id, "default"))
        assertNull(SoundChoice.wornSkin(null, skin.theme.id))
        assertNull(SoundChoice.wornSkin("", null))
        assertNull(SoundChoice.wornSkin("unknown", skin.theme.id))
    }
}
