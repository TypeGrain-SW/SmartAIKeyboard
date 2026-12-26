package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A real user's look in the tests (#825) is the keyboard that user has: the normal settings turned large through
 * [KeyboardStyle.withLargeKeys] are the very style the app writes once Large keys are turned on.
 */
@RunWith(RobolectricTestRunner::class)
class RoundMechanicalLookTest {

    @Test
    fun `the normal settings made large are the settings the app keeps`() {
        val kept = RoundMechanicalLook.still(KeyboardStyle.fromMap(RoundMechanicalLook.settings(large = true)))
        assertEquals(kept, RoundMechanicalLook.style(large = true))
    }

    @Test
    fun `the normal look is round keys without Large keys`() {
        val normal = RoundMechanicalLook.style(large = false)
        assertFalse(normal.largeKeysLayout)
        assertEquals(KeyShape.ROUND, normal.shape)
        assertTrue(normal.numberRow)
        assertTrue(RoundMechanicalLook.style(large = true).largeKeysLayout)
    }
}
