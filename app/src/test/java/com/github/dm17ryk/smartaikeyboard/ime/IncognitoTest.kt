package com.github.dm17ryk.smartaikeyboard.ime

import android.view.inputmethod.EditorInfo
import com.github.dm17ryk.smartaikeyboard.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncognitoTest {

    private val noLearning = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

    @Test
    fun `a plain field learns when learning is on and incognito is off`() {
        assertTrue(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = 0, incognito = false))
    }

    @Test
    fun `incognito stops learning in every field`() {
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = 0, incognito = true))
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = noLearning, incognito = true))
    }

    @Test
    fun `a field that asks for no learning is not learned from`() {
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = noLearning, incognito = false))
        // Other flags and the Enter action do not matter.
        val other = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        assertTrue(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = other, incognito = false))
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = true, imeOptions = other or noLearning, incognito = false))
    }

    @Test
    fun `no learning without corrections or with the learning setting off`() {
        assertFalse(Incognito.learningAllowed(correctionEnabled = false, learnFromTyping = true, imeOptions = 0, incognito = false))
        assertFalse(Incognito.learningAllowed(correctionEnabled = true, learnFromTyping = false, imeOptions = 0, incognito = false))
    }

    @Test
    fun `nothing is remembered in private fields or in incognito`() {
        assertTrue(Incognito.rememberAllowed(privateField = false, incognito = false))
        assertFalse(Incognito.rememberAllowed(privateField = true, incognito = false))
        assertFalse(Incognito.rememberAllowed(privateField = false, incognito = true))
        assertFalse(Incognito.rememberAllowed(privateField = true, incognito = true))
    }

    @Test
    fun `a copy made in incognito is never kept, even when first seen after it is off`() {
        assertFalse(Incognito.keepCopy(copiedAt = 5_000, incognito = true, incognitoEndedAt = 0))
        // Made while on (or before), seen only after it was switched off at 6 000.
        assertFalse(Incognito.keepCopy(copiedAt = 5_000, incognito = false, incognitoEndedAt = 6_000))
        assertTrue(Incognito.keepCopy(copiedAt = 7_000, incognito = false, incognitoEndedAt = 6_000))
        assertTrue(Incognito.keepCopy(copiedAt = 7_000, incognito = false, incognitoEndedAt = 0))
    }

    @Test
    fun `the note says whether incognito is on or off`() {
        assertEquals(R.string.incognito_on_note, Incognito.note(true))
        assertEquals(R.string.incognito_off_note, Incognito.note(false))
    }
}
