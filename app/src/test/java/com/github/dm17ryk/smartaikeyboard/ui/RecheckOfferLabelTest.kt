package com.github.dm17ryk.smartaikeyboard.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RecheckOfferLabelTest {
    @Test
    fun leftToRightArrowPointsRight() {
        assertEquals("th → the", recheckOfferLabel("th", "the"))
        assertEquals("мнн → мне", recheckOfferLabel("мнн", "мне"))
    }

    @Test
    fun rightToLeftArrowPointsLeft() {
        assertEquals("הי ← היא", recheckOfferLabel("הי", "היא"))
        assertEquals("ءا ← أنا", recheckOfferLabel("ءا", "أنا"))
    }
}
