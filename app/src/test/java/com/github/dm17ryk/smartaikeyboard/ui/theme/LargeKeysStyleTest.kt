package com.github.dm17ryk.smartaikeyboard.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Large keys for low vision and the Number row in the style (#386, #387): on, off, and saved. */
class LargeKeysStyleTest {

    private val before = KeyboardStyle(heightPct = 90, responsiveKeys = false, legendPct = 100)

    @Test
    fun `on sets the preset and keeps the sizes it replaces`() {
        val on = before.withLargeKeys()
        assertTrue(on.largeKeysLayout)
        assertEquals(KeyboardStyle.LARGE_KEYS_HEIGHT_PCT, on.heightPct)
        assertTrue(on.responsiveKeys)
        assertEquals(KeyboardStyle.LARGE_KEYS_LEGEND_PCT, on.legendPct)
        assertEquals(SizeBefore(90, false, 100), on.sizeBeforeLargeKeys)
        assertSame("already on, nothing moves", on, on.withLargeKeys())
    }

    @Test
    fun `off gives the sizes back`() {
        val off = before.withLargeKeys().withoutLargeKeys()
        assertEquals(before, off)
        assertSame("already off, nothing moves", before, before.withoutLargeKeys())
    }

    @Test
    fun `off keeps every size the user changed while it was on`() {
        val changed = before.withLargeKeys().copy(heightPct = 120, legendPct = 140)
        val off = changed.withoutLargeKeys()
        assertFalse(off.largeKeysLayout)
        assertEquals(120, off.heightPct)
        assertEquals(140, off.legendPct)
        assertFalse("responsive keys go back", off.responsiveKeys)
        assertNull(off.sizeBeforeLargeKeys)

        val responsiveOff = before.copy(responsiveKeys = true).withLargeKeys().copy(responsiveKeys = false).withoutLargeKeys()
        assertFalse("turned off meanwhile, it stays off", responsiveOff.responsiveKeys)
    }

    @Test
    fun `turned on before the sizes were kept, off only changes the layout`() {
        val old = KeyboardStyle(heightPct = 130, legendPct = 115, largeKeysLayout = true)
        val off = old.withoutLargeKeys()
        assertFalse(off.largeKeysLayout)
        assertEquals(130, off.heightPct)
        assertEquals(115, off.legendPct)
    }

    @Test
    fun `each layout keeps its own number row`() {
        val style = KeyboardStyle()
        assertTrue("the usual layout shows its digit row", style.numberRowSetting)
        assertFalse("the large keys layout has none", style.withLargeKeys().numberRowSetting)

        val usualOff = style.withNumberRow(false)
        assertFalse(usualOff.numberRow)
        assertFalse(usualOff.largeNumberRow)
        val largeOn = usualOff.withLargeKeys().withNumberRow(true)
        assertTrue(largeOn.numberRowSetting)
        assertTrue(largeOn.numberRowShown(large = true))
        assertFalse(largeOn.numberRowShown(large = false))
        assertFalse("back on the usual layout, its own setting", largeOn.withoutLargeKeys().numberRowSetting)
    }

    @Test
    fun `the settings survive saving`() {
        val style = before.withNumberRow(false).withLargeKeys().withNumberRow(true)
        assertEquals(style, KeyboardStyle.fromMap(style.toMap()))
        val plain = KeyboardStyle()
        assertEquals(plain, KeyboardStyle.fromMap(plain.toMap()))
        assertNull(KeyboardStyle.fromMap(plain.toMap()).sizeBeforeLargeKeys)
    }
}
