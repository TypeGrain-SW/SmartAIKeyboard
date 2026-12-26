package com.github.dm17ryk.smartaikeyboard.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The space and memory check before a model is added or run (#327); the problem is a value (#775). */
class ModelLimitsTest {
    private val gb = 1_000_000_000L

    @Test
    fun `a model fits when it leaves a gigabyte free`() {
        assertNull(ModelLimits.spaceProblem(2 * gb, 4 * gb))
        assertEquals(ModelProblem.NoSpace(2 * gb, 2 * gb + 100), ModelLimits.spaceProblem(2 * gb, 2 * gb + 100))
    }

    @Test
    fun `a model too big for the phone's memory is refused`() {
        // The default (4.8 GB) on an 8 GB phone, which Android reports as about 7.5 GB: allowed.
        assertNull(ModelLimits.memoryProblem(LlmModel.GEMMA4_E4B.sizeBytes, 7_500_000_000L))
        assertEquals(ModelProblem.TooBig(7 * gb, 7_500_000_000L), ModelLimits.memoryProblem(7 * gb, 7_500_000_000L))
        // Unknown memory: not refused for it.
        assertNull(ModelLimits.memoryProblem(7 * gb, 0))
    }

    @Test
    fun `a stored model is checked for memory only`() {
        assertNull(ModelLimits.problem(2 * gb, freeBytes = 0, totalRamBytes = 8 * gb, stored = true))
        assertTrue(ModelLimits.problem(2 * gb, freeBytes = 0, totalRamBytes = 8 * gb) is ModelProblem.NoSpace)
        assertTrue(ModelLimits.problem(7 * gb, freeBytes = 100 * gb, totalRamBytes = 8 * gb) is ModelProblem.TooBig)
    }
}
