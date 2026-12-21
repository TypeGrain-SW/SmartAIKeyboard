package com.github.dm17ryk.smartaikeyboard.llm

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalPolicyTest {
    private val asked = 600

    @Test
    fun `the levels are the values PowerManager reports`() {
        assertEquals(PowerManager.THERMAL_STATUS_NONE, ThermalPolicy.NONE)
        assertEquals(PowerManager.THERMAL_STATUS_LIGHT, ThermalPolicy.LIGHT)
        assertEquals(PowerManager.THERMAL_STATUS_MODERATE, ThermalPolicy.MODERATE)
        assertEquals(PowerManager.THERMAL_STATUS_SEVERE, ThermalPolicy.SEVERE)
        assertEquals(PowerManager.THERMAL_STATUS_CRITICAL, ThermalPolicy.CRITICAL)
        assertEquals(PowerManager.THERMAL_STATUS_EMERGENCY, ThermalPolicy.EMERGENCY)
        assertEquals(PowerManager.THERMAL_STATUS_SHUTDOWN, ThermalPolicy.SHUTDOWN)
    }

    @Test
    fun `a cool phone runs at full speed with the answer it asked for`() {
        for (status in listOf(ThermalPolicy.NONE, ThermalPolicy.LIGHT)) {
            val limits = ThermalPolicy.limits(status, asked)
            assertEquals(ThermalPolicy.Limits(true, ThermalPolicy.FULL_THREADS, asked), limits)
            assertFalse(limits.slowed)
            assertFalse(ThermalPolicy.tooHot(status))
            assertFalse(ThermalPolicy.unloadWhenHidden(status))
        }
    }

    @Test
    fun `a warm phone runs with fewer threads and a shorter answer`() {
        val limits = ThermalPolicy.limits(ThermalPolicy.MODERATE, asked)
        assertTrue(limits.allowed)
        assertTrue(limits.slowed)
        assertTrue(limits.threads < ThermalPolicy.FULL_THREADS)
        assertEquals(ThermalPolicy.WARM_MAX_TOKENS, limits.maxTokens)
        assertTrue(limits.maxTokens < asked)
        assertFalse(ThermalPolicy.tooHot(ThermalPolicy.MODERATE))
    }

    @Test
    fun `a warm phone keeps the model when the keyboard hides and releases it after a shorter idle time`() {
        // In a chat the keyboard hides after every message; unloading then made each request load again (#645).
        assertFalse(ThermalPolicy.unloadWhenHidden(ThermalPolicy.MODERATE))
        assertEquals(ThermalPolicy.WARM_IDLE_MS, ThermalPolicy.idleMs(ThermalPolicy.MODERATE))
        assertTrue(ThermalPolicy.WARM_IDLE_MS < ThermalPolicy.IDLE_MS)
    }

    @Test
    fun `a cool phone keeps the model 15 minutes after the last request`() {
        assertEquals(15 * 60_000L, ThermalPolicy.IDLE_MS)
        for (status in listOf(ThermalPolicy.NONE, ThermalPolicy.LIGHT)) {
            assertEquals(ThermalPolicy.IDLE_MS, ThermalPolicy.idleMs(status))
        }
    }

    @Test
    fun `a warm phone keeps an answer that is already short`() {
        assertEquals(100, ThermalPolicy.limits(ThermalPolicy.MODERATE, 100).maxTokens)
    }

    @Test
    fun `a hot phone runs nothing and stops a running answer`() {
        for (status in ThermalPolicy.SEVERE..ThermalPolicy.SHUTDOWN) {
            val limits = ThermalPolicy.limits(status, asked)
            assertFalse(limits.allowed)
            assertFalse(limits.slowed)
            assertEquals(0, limits.maxTokens)
            assertTrue(ThermalPolicy.tooHot(status))
            assertTrue(ThermalPolicy.unloadWhenHidden(status))
            assertEquals(0L, ThermalPolicy.idleMs(status))
        }
    }

    @Test
    fun `heating up and cooling down goes back to full speed with no restart`() {
        val walk = listOf(
            ThermalPolicy.NONE, ThermalPolicy.LIGHT, ThermalPolicy.MODERATE, ThermalPolicy.SEVERE,
            ThermalPolicy.CRITICAL, ThermalPolicy.MODERATE, ThermalPolicy.LIGHT, ThermalPolicy.NONE,
        )
        val seen = walk.map { ThermalPolicy.limits(it, asked) }
        val full = ThermalPolicy.FULL_THREADS
        val warm = ThermalPolicy.WARM_THREADS
        val warmTokens = ThermalPolicy.WARM_MAX_TOKENS
        assertEquals(
            listOf(full, full, warm, 0, 0, warm, full, full),
            seen.map { it.threads },
        )
        assertEquals(
            listOf(asked, asked, warmTokens, 0, 0, warmTokens, asked, asked),
            seen.map { it.maxTokens },
        )
        assertEquals(ThermalPolicy.limits(ThermalPolicy.NONE, asked), seen.last())
    }

    /** Runs [ThermalPolicy.prepare] with the status reading [statuses] in turn; returns the limits and the loads. */
    private fun prepare(vararg statuses: Int, loadWorks: Boolean = true): Pair<ThermalPolicy.Limits?, List<Int>> {
        val readings = statuses.iterator()
        var last = ThermalPolicy.NONE
        val loads = mutableListOf<Int>()
        val limits = ThermalPolicy.prepare({ if (readings.hasNext()) readings.next().also { last = it } else last }, asked) {
            loads += it
            loadWorks
        }
        return limits to loads
    }

    @Test
    fun `a cool phone loads once at full speed`() {
        val (limits, loads) = prepare(ThermalPolicy.NONE, ThermalPolicy.NONE)
        assertEquals(ThermalPolicy.Limits(true, ThermalPolicy.FULL_THREADS, asked), limits)
        assertEquals(listOf(ThermalPolicy.FULL_THREADS), loads)
    }

    @Test
    fun `a phone that warms up while the model loads gets the warm limits and a warm model`() {
        val (limits, loads) = prepare(ThermalPolicy.NONE, ThermalPolicy.MODERATE, ThermalPolicy.MODERATE)
        assertEquals(ThermalPolicy.Limits(true, ThermalPolicy.WARM_THREADS, ThermalPolicy.WARM_MAX_TOKENS), limits)
        assertEquals(listOf(ThermalPolicy.FULL_THREADS, ThermalPolicy.WARM_THREADS), loads)
    }

    @Test
    fun `a phone that cools down while the model loads gets full speed`() {
        val (limits, loads) = prepare(ThermalPolicy.MODERATE, ThermalPolicy.LIGHT, ThermalPolicy.LIGHT)
        assertEquals(ThermalPolicy.Limits(true, ThermalPolicy.FULL_THREADS, asked), limits)
        assertEquals(listOf(ThermalPolicy.WARM_THREADS, ThermalPolicy.FULL_THREADS), loads)
    }

    @Test
    fun `a phone that gets hot while the model loads runs nothing`() {
        val (limits, loads) = prepare(ThermalPolicy.NONE, ThermalPolicy.SEVERE)
        assertFalse(limits!!.allowed)
        assertEquals(listOf(ThermalPolicy.FULL_THREADS), loads)
    }

    @Test
    fun `a hot phone does not load the model at all`() {
        val (limits, loads) = prepare(ThermalPolicy.CRITICAL)
        assertFalse(limits!!.allowed)
        assertEquals(emptyList<Int>(), loads)
    }

    @Test
    fun `a failed load gives no limits and no second load`() {
        val (limits, loads) = prepare(ThermalPolicy.NONE, ThermalPolicy.MODERATE, loadWorks = false)
        assertEquals(null, limits)
        assertEquals(listOf(ThermalPolicy.FULL_THREADS), loads)
    }

    @Test
    fun `a request cancelled during the first load is not loaded again when the phone warms up`() {
        // LlmService's load declines (sends the empty DONE) once the request is cancelled.
        var cancelled = false
        val loads = mutableListOf<Int>()
        val statuses = listOf(ThermalPolicy.NONE, ThermalPolicy.MODERATE, ThermalPolicy.MODERATE).iterator()
        val limits = ThermalPolicy.prepare({ statuses.next() }, asked) { threads ->
            if (cancelled) return@prepare false
            loads += threads
            cancelled = true // Stop arrives while this load runs.
            true
        }
        assertEquals(null, limits)
        assertEquals(listOf(ThermalPolicy.FULL_THREADS), loads)
    }

    @Test
    fun `a status that keeps changing stops reloading and runs on the model as loaded`() {
        val (limits, loads) = prepare(ThermalPolicy.NONE, ThermalPolicy.MODERATE, ThermalPolicy.NONE)
        assertEquals(ThermalPolicy.MAX_LOADS, loads.size)
        assertEquals(ThermalPolicy.Limits(true, ThermalPolicy.WARM_THREADS, asked), limits)
    }

    @Test
    fun `an unknown status above the scale counts as hot, below it as cool`() {
        assertFalse(ThermalPolicy.limits(7, asked).allowed)
        assertEquals(ThermalPolicy.FULL_THREADS, ThermalPolicy.limits(-1, asked).threads)
    }

    @Test
    fun `the debug log names every level`() {
        assertEquals(
            listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown"),
            (ThermalPolicy.NONE..ThermalPolicy.SHUTDOWN).map { ThermalPolicy.name(it) },
        )
        assertEquals("unknown(9)", ThermalPolicy.name(9))
    }

    @Test
    fun `the hot message tells the user to wait`() {
        assertTrue(ThermalPolicy.HOT_MESSAGE.contains("hot"))
        assertTrue(ThermalPolicy.HOT_MESSAGE.contains("minute"))
    }
}
