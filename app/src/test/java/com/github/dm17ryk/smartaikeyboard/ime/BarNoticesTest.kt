package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Handler
import android.os.Looper
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** That words are missing is said while somebody can see it (the review of #1242). */
@RunWith(RobolectricTestRunner::class)
class BarNoticesTest {
    private var shown: String? = null
    private val notices = BarNotices(Handler(Looper.getMainLooper())) { text, _ -> shown = text }

    private fun pause(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun `said with the keyboard there it goes after four seconds`() {
        notices.sayMissing("missing")
        pause(3_900)
        assertEquals("missing", shown)
        pause(200)
        assertNull(shown)
    }

    @Test
    fun `said out of sight, or just before, it has its four seconds at the next opening`() {
        for (isBefore in listOf(true, false)) {
            if (isBefore) notices.sayMissing("missing")
            notices.hidden()
            if (!isBefore) notices.sayMissing("missing")
            pause(30_000)
            notices.shown()
            assertEquals("missing", shown)
            pause(3_900)
            notices.shown() // Android tells it again while the keyboard is there
            assertEquals("missing", shown)
            pause(200)
            assertNull(shown)
        }
    }

    @Test
    fun `after more than a minute it is not said any more`() {
        notices.hidden()
        notices.sayMissing("missing")
        pause(60_100)
        notices.shown()
        assertNull(shown)
    }

    @Test
    fun `a tool's notice goes first at the opening too`() {
        notices.hidden()
        notices.sayMissing("missing")
        notices.showTools("Undo", null)
        notices.shown()
        assertEquals("Undo", shown)
        notices.showTools(null, null)
        assertEquals("missing", shown)
    }
}
