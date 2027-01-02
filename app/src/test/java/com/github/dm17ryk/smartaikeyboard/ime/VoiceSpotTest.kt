package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When voice typing takes a restarted field for another one, its text not always read (the review of #1242). */
class VoiceSpotTest {
    private var spot: VoiceSpot? = VoiceSpot("One.", "", "")
    private val place = VoicePlace { spot }.apply { began() }

    private fun restartUnread() {
        spot = null
        assertFalse(place.restarted())
        assertTrue(place.owed)
    }

    @Test
    fun `a look that was not possible is made at the next report that can be read`() {
        restartUnread()
        assertFalse("still unread", place.reported())
        place.began() // listening again does not take the other field for its own
        spot = VoiceSpot("Other", "", "")
        assertTrue(place.reported())
        assertFalse(place.owed)
    }

    @Test
    fun `nothing is written until it is known, and nothing into another field`() {
        restartUnread()
        assertFalse("still unread", place.mayWrite())
        spot = VoiceSpot("O", "", "ne.")
        assertTrue("the same text, the cursor moved", place.mayWrite())
        restartUnread()
        spot = VoiceSpot("Other", "", "")
        assertFalse(place.mayWrite())
    }

    @Test
    fun `a report that was not read does not forget the field`() {
        spot = null
        assertFalse(place.reported())
        assertTrue("no restart, nothing owed", place.mayWrite())
        spot = VoiceSpot("", "", "One.")
        assertFalse(place.restarted())
        spot = null
        assertFalse(place.reported())
        spot = VoiceSpot("Other", "", "")
        assertTrue(place.restarted())
    }

    @Test
    fun `a long text is known by the part that both looks have`() {
        val text = (1..400).joinToString(" ") { "w$it" }
        fun at(cursor: Int, of: String = text) = VoiceSpot(of.take(cursor).takeLast(CursorText.BEFORE_WINDOW), "", of.drop(cursor).take(CursorText.AFTER_WINDOW))
        assertTrue(at(900).isTextOf(at(1000)) && at(1000).isTextOf(at(900)))
        assertTrue(at(0).isTextOf(at(10)))
        assertFalse(at(900).isTextOf(at(900, text.replace('w', 'v'))))
        assertFalse("a short text that the long one has too", VoiceSpot("w1", "", "").isTextOf(at(0)))
        assertFalse(VoiceSpot("", "", "").isTextOf(at(0)))
    }
}
