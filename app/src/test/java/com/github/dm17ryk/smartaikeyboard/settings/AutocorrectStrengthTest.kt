package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The autocorrect strength read from the settings. (Its test lived in UserWordsTest, whose word files
 * the personal store replaced, #736: reading them is PersonalDataTest's now.)
 */
class AutocorrectStrengthTest {
    @Test
    fun `unknown autocorrect strength falls back to normal`() {
        assertEquals(AutocorrectStrength.NORMAL, AutocorrectStrength.byName(null))
        assertEquals(AutocorrectStrength.NORMAL, AutocorrectStrength.byName("WILD"))
        assertEquals(AutocorrectStrength.GENTLE, AutocorrectStrength.byName("GENTLE"))
    }
}
