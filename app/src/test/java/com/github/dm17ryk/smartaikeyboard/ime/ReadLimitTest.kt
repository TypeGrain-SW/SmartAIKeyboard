package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The limit on waiting for the editor (#782), on a clock the test moves. */
class ReadLimitTest {
    private var now = 1_000_000L
    private val cuts = ArrayList<ReadLimit.Cut>()
    private val limit = ReadLimit(clock = { now }).also { it.onCut = { c -> cuts += c } }

    /** A read the editor answers after [ms]; "x", or null when refused. */
    private fun read(ms: Long): String? = limit.read(null) { now += ms; "x" }

    @Test
    fun `reads under the limit all reach the editor`() {
        limit.during("letter") {
            repeat(10) { assertEquals("x", read(39)) }
            assertFalse(limit.refusing)
        }
        assertTrue(cuts.isEmpty())
        assertEquals(0, limit.cuts)
    }

    @Test
    fun `once a key's reads took the limit, its later reads give null without asking`() {
        var asked = 0
        limit.during("letter") {
            assertEquals("x", read(300))
            assertEquals("x", read(150)) // 450 ms in all: the limit is reached by this one
            assertTrue(limit.refusing)
            assertNull(limit.read(null) { asked++; "x" })
            assertEquals(0, limit.read(0) { asked++; 1 })
        }
        assertEquals(0, asked)
        assertEquals(listOf(ReadLimit.Cut("letter", 450, 2, 2, ReadLimit.FIRST_PAUSE_MS)), cuts)
    }

    @Test
    fun `after a cut the next keys type plain for a second, or until a report`() {
        limit.during("letter") { read(2000) }
        now += 10
        limit.during("letter") {
            assertTrue(limit.plain)
            assertNull(read(1))
        }
        now += ReadLimit.FIRST_PAUSE_MS
        limit.during("letter") { assertFalse(limit.plain); assertEquals("x", read(1)) }
        // Cut again, then a report: the pause of a first cut ends with it.
        limit.during("letter") { read(2000) }
        limit.reportArrived()
        limit.during("space") { assertFalse(limit.plain) }
    }

    @Test
    fun `a cut again doubles the pause up to four seconds, which a report does not end`() {
        val pauses = ArrayList<Long>()
        repeat(4) {
            limit.during("letter") { read(500) }
            pauses += cuts.last().pauseMs
            limit.reportArrived()
            limit.during("letter") { assertEquals("pause ${cuts.last().pauseMs}", cuts.last().pauseMs > ReadLimit.FIRST_PAUSE_MS, limit.plain) }
            now += cuts.last().pauseMs
        }
        assertEquals(listOf(1000L, 2000L, 4000L, 4000L), pauses)
        // A read in time sets it back.
        limit.during("letter") { read(10) }
        limit.during("letter") { read(500) }
        assertEquals(ReadLimit.FIRST_PAUSE_MS, cuts.last().pauseMs)
    }

    @Test
    fun `a scope inside another is part of it`() {
        limit.during("pick") {
            read(300)
            limit.during("letter") { read(200) }
            assertTrue(limit.refusing)
        }
        assertEquals(listOf("pick"), cuts.map { it.kind })
        assertEquals(2, cuts.single().reads)
    }

    @Test
    fun `a slow read outside any scope is cut and logged on its own`() {
        assertEquals("x", read(100))
        assertTrue(cuts.isEmpty())
        assertEquals("x", read(2000))
        assertEquals(listOf(ReadLimit.Cut(ReadLimit.OUTSIDE, 2000, 1, 0, ReadLimit.FIRST_PAUSE_MS)), cuts)
        assertNull("refused while the pause lasts", read(1))
    }

    @Test
    fun `a new field starts with no pause`() {
        limit.during("letter") { read(500) }
        now += ReadLimit.FIRST_PAUSE_MS
        limit.during("letter") { read(500) }
        assertEquals(2000L, cuts.last().pauseMs)
        limit.fieldStarted()
        limit.during("letter") { assertFalse(limit.plain); read(500) }
        assertEquals(ReadLimit.FIRST_PAUSE_MS, cuts.last().pauseMs)
    }

    @Test
    fun `an editor that answers null at once is never cut`() {
        limit.during("letter") { repeat(20) { assertNull(limit.read(null) { now += 1; null }) } }
        assertEquals(0, limit.cuts)
    }
}
