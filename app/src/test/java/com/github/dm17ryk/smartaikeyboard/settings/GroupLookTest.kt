package com.github.dm17ryk.smartaikeyboard.settings

import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The four kinds of keys on a sound's waveform (#702): told apart by a sign as well as a color, readable by day and by night. */
@RunWith(RobolectricTestRunner::class)
class GroupLookTest {

    @Test
    fun `every group has a sign and a word of its own`() {
        assertEquals(PieceGroup.entries, GroupLook.entries.map { it.group })
        assertEquals(4, GroupLook.entries.map { it.sign }.toSet().size)
        assertEquals(4, GroupLook.entries.map { it.label }.toSet().size)
    }

    @Test
    fun `the sign and the number read on their color, and the color on the page`() {
        for ((dark, page) in listOf(false to 0xFFFEF7FF.toInt(), true to 0xFF141218.toInt())) for (look in GroupLook.entries) {
            val color = look.color(dark)
            val sign = ColorUtils.calculateContrast(GroupLook.on(dark), color)
            assertTrue("$look, dark $dark: sign $sign", sign >= 4.5)
            val wave = ColorUtils.calculateContrast(color, page)
            assertTrue("$look, dark $dark: on the page $wave", wave >= 3.0)
        }
    }
}
