package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.ime.VoicePlace.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When voice typing takes a restarted field for another one, its text not always read (the reviews of #1242). */
class VoiceSpotTest {
    private var text: String? = "One."
    private var cursor = 4
    private var isRefusing = false
    private val place = VoicePlace({ isRefusing }) { isWide ->
        text?.let { all ->
            val whole = VoiceSpot(all.take(cursor), "", all.drop(cursor))
            if (isWide) VoiceSpot(whole.before.takeLast(EditHistory.MAX_CHARS), "", whole.after.take(EditHistory.MAX_CHARS)) else whole.near()
        }
    }

    private fun holds(now: String?, at: Int = now?.length ?: 0) {
        text = now
        cursor = at
    }

    private fun restartUnread() {
        holds(null)
        assertEquals(Look.NOT_READ, place.restarted())
    }

    @Test
    fun `a look that was not possible is made at the next report that can be read`() {
        place.began()
        restartUnread()
        assertEquals("still unread", Look.NOT_READ, place.reported())
        place.began() // listening again does not take the other field for its own
        holds("Other")
        assertEquals(Look.ANOTHER, place.reported())
    }

    @Test
    fun `nothing is written until it is known, and nothing into another field`() {
        place.began()
        restartUnread()
        assertFalse("still unread", place.look().mayWrite)
        holds("One.", at = 1)
        assertEquals("the same text, the cursor moved", Look.SAME, place.look())
        restartUnread()
        holds("Other")
        assertFalse(place.look().mayWrite)
    }

    @Test
    fun `a report that was not read does not forget the field`() {
        place.began()
        holds(null)
        place.reported()
        assertTrue("no restart, nothing owed", place.look().mayWrite)
        holds("One.", at = 0)
        assertEquals(Look.SAME, place.restarted())
        holds(null)
        place.reported()
        holds("Other")
        assertEquals(Look.ANOTHER, place.restarted())
    }

    @Test
    fun `what was written is known though it could not be read back`() {
        for ((now, look) in listOf("One. Two." to Look.SAME, "Other" to Look.ANOTHER, "One." to Look.ANOTHER)) {
            place.ended()
            holds("One.")
            place.began()
            holds(null)
            place.wrote(" Two.")
            place.reported()
            assertEquals(Look.NOT_READ, place.restarted())
            holds(now)
            assertEquals(now, look, place.look())
        }
    }

    @Test
    fun `a place never read is known by what was written there`() {
        for ((now, look) in listOf("Well. One." to Look.SAME, "Other" to Look.ANOTHER)) {
            place.ended()
            holds(null)
            isRefusing = true
            place.began()
            place.wrote(" One.")
            assertEquals(Look.NOT_READ, place.restarted())
            isRefusing = false
            holds(now)
            assertEquals(now, look, place.look())
        }
    }

    @Test
    fun `an editor that never tells its text cannot be told apart, and gets its words`() {
        holds(null)
        place.began()
        assertEquals(Look.CANNOT_TELL, place.restarted())
        place.wrote("One.")
        assertEquals(Look.CANNOT_TELL, place.restarted())
        isRefusing = true
        assertEquals("not asked in a pause", Look.NOT_READ, place.look())
    }

    @Test
    fun `a far move in a long text is the same field, another long text is not`() {
        fun prose(word: String, count: Int) = (1..count).joinToString(" ") { "$word$it" }
        for ((now, look) in listOf(prose("w", 400) to Look.SAME, prose("v", 400) to Look.ANOTHER, "w1 w2" to Look.ANOTHER, "" to Look.ANOTHER)) {
            place.ended()
            holds(prose("w", 400))
            place.began()
            restartUnread()
            holds(now, at = 0)
            assertEquals(now.take(5), look, place.reported())
        }
        place.ended()
        holds(prose("w", 9000))
        place.began()
        restartUnread()
        holds(prose("w", 9000), at = 0)
        assertEquals("too long to read", Look.CANNOT_TELL, place.reported())
    }
}
