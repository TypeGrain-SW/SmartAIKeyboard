package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.ime.KeyTiming.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a key's time goes, step by step ([KeyTiming]), and the `slow_key` fields made of it ([SlowKeyReport], #292). */
class KeyTimingTest {

    /** A clock moved by hand, in milliseconds. */
    private class FakeClock : KeyTiming.Clock {
        var ms = 0L
        override fun nanos(): Long = ms * 1_000_000L
    }

    private val clock = FakeClock()
    private val timing = KeyTiming(clock)

    private fun ms(phase: Phase) = timing.nanos(phase) / 1_000_000L

    @Test
    fun `each moment goes to the innermost phase, and the phases add up to the whole key`() {
        timing.start()
        clock.ms += 2 // the key's own logic
        timing.measure(Phase.SUGGEST) {
            clock.ms += 5
            timing.editorCall(read = true) { clock.ms += 80 } // a read inside the suggestions
            clock.ms += 3
            timing.measure(Phase.LOG) { clock.ms += 1 }
        }
        timing.editorCall(read = false) { clock.ms += 4 }
        timing.measure(Phase.DRAW) { clock.ms += 6 }
        clock.ms += 1
        timing.stop()

        assertEquals(80L, ms(Phase.IC_READ))
        assertEquals(8L, ms(Phase.SUGGEST))
        assertEquals(1L, ms(Phase.LOG))
        assertEquals(4L, ms(Phase.COMMIT))
        assertEquals(6L, ms(Phase.DRAW))
        assertEquals(3L, ms(Phase.REST))
        assertEquals(102L, timing.total / 1_000_000L)
        assertEquals(timing.total, Phase.entries.sumOf { timing.nanos(it) })
    }

    @Test
    fun `a Delete splits the editor's calls from the session's recomposing and the suggestions it asks for`() {
        // As LlmKeyboardService runs a Delete: batch, session.onBackspace, its suggestions, then Shift.
        timing.start()
        timing.editorCall(read = false) { clock.ms += 1 } // beginBatchEdit
        timing.measure(Phase.SESSION) {
            clock.ms += 2 // the word less a letter
            timing.editorCall(read = true) { clock.ms += 60 } // the word picked up again: text before the cursor
            timing.editorCall(read = false) { clock.ms += 3 } // setComposingText
            timing.measure(Phase.SUGGEST) { // onWordChanged
                clock.ms += 4
                timing.editorCall(read = true) { clock.ms += 50 } // the words before it, for phrases
            }
        }
        timing.editorCall(read = false) { clock.ms += 1 } // endBatchEdit
        timing.measure(Phase.DRAW) { timing.editorCall(read = true) { clock.ms += 30 } } // caps mode
        timing.stop()

        assertEquals(140L, ms(Phase.IC_READ))
        assertEquals(5L, ms(Phase.COMMIT))
        assertEquals(2L, ms(Phase.SESSION))
        assertEquals(4L, ms(Phase.SUGGEST))
        assertEquals(0L, ms(Phase.DRAW))
        assertEquals(3, timing.editorReads)
        assertEquals(3, timing.editorWrites)
        assertEquals(60L, timing.slowestEditorCall / 1_000_000L)
        assertEquals(151L, timing.total / 1_000_000L)
    }

    @Test
    fun `editor calls are counted as reads and edits, with the slowest one`() {
        timing.start()
        timing.editorCall(read = true) { clock.ms += 3 }
        timing.editorCall(read = true) { clock.ms += 40 }
        timing.editorCall(read = false) { clock.ms += 1 }
        timing.measure(Phase.SUGGEST) { timing.editorCall(read = false) { clock.ms += 2 } }
        timing.stop()

        assertEquals(2, timing.editorReads)
        assertEquals(2, timing.editorWrites)
        assertEquals(40L, timing.slowestEditorCall / 1_000_000L)
    }

    @Test
    fun `a block that throws still ends its phase`() {
        timing.start()
        try {
            timing.measure(Phase.DRAW) {
                clock.ms += 5
                throw IllegalStateException("view gone")
            }
        } catch (e: IllegalStateException) {
            // expected
        }
        clock.ms += 2
        timing.stop()

        assertEquals(5L, ms(Phase.DRAW))
        assertEquals(2L, ms(Phase.REST))
    }

    @Test
    fun `nothing is timed or counted while no key is`() {
        assertFalse(timing.active)
        val value = timing.measure(Phase.SUGGEST) { clock.ms += 5; 42 }
        timing.editorCall(read = true) { clock.ms += 5 }

        assertEquals(42, value)
        Phase.entries.forEach { assertEquals(0L, timing.nanos(it)) }
        assertEquals(0, timing.editorReads)
    }

    @Test
    fun `a new key starts from zero, and the last key stays readable after it stops`() {
        timing.start()
        timing.editorCall(read = true) { clock.ms += 30 }
        timing.stop()
        assertEquals(30L, ms(Phase.IC_READ))

        timing.start()
        assertTrue(timing.active)
        clock.ms += 1
        timing.stop()

        assertEquals(0L, ms(Phase.IC_READ))
        assertEquals(1L, ms(Phase.REST))
        assertEquals(0, timing.editorReads)
        assertEquals(0L, timing.slowestEditorCall)
    }

    @Test
    fun `a slow key without its steps keeps the two fields it always had`() {
        assertEquals(
            listOf("k" to "q", "ms" to 97L),
            SlowKeyReport.fields(k = "q", ms = 97L, waitMs = null, timing = null, device = null),
        )
    }

    @Test
    fun `a slow key typed into a panel is written without its text, and a special key keeps its name (#662)`() {
        val letter = com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.KeyEvent(text = "q")
        val space = com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.KeyEvent(special = com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey.SPACE)
        val hidden = com.github.dm17ryk.smartaikeyboard.engine.BlockedWords.of(listOf("qqzz"))
        for (list in listOf(com.github.dm17ryk.smartaikeyboard.engine.BlockedWords.EMPTY, hidden)) {
            val panel = LlmKeyboardService.slowKeyFields(letter, intoPanel = true, ms = 70L, waitMs = null, timing = null, device = null, hidden = list)
            assertEquals(list.toString(), listOf("ms" to 70L), panel)
            val plain = LlmKeyboardService.slowKeyFields(letter, intoPanel = false, ms = 70L, waitMs = null, timing = null, device = null, hidden = list)
            assertEquals(if (list.isEmpty) "q" else "*", plain.toMap()["k"])
        }
        val special = LlmKeyboardService.slowKeyFields(space, intoPanel = true, ms = 70L, waitMs = null, timing = null, device = null)
        assertEquals("SPACE", special.toMap()["k"])
    }

    @Test
    fun `a timed slow key carries each step in whole milliseconds`() {
        timing.start()
        timing.editorCall(read = true) { clock.ms += 81 }
        timing.measure(Phase.SUGGEST) { clock.ms += 5 }
        timing.editorCall(read = false) { clock.ms += 2 }
        timing.stop()

        val fields = SlowKeyReport.fields(k = "SPACE", ms = 88L, waitMs = 4L, timing = timing, device = null).toMap()

        assertEquals(
            listOf("k", "ms", "wait", "ic_read", "commit", "session", "suggest", "draw", "log", "rest", "ic_reads", "ic_writes", "ic_max"),
            SlowKeyReport.fields(k = "SPACE", ms = 88L, waitMs = 4L, timing = timing, device = null).map { it.first },
        )
        assertEquals(4L, fields["wait"])
        assertEquals(81L, fields["ic_read"])
        assertEquals(2L, fields["commit"])
        assertEquals(5L, fields["suggest"])
        assertEquals(0L, fields["session"])
        assertEquals(0L, fields["draw"])
        assertEquals(0L, fields["rest"])
        assertEquals(1, fields["ic_reads"])
        assertEquals(1, fields["ic_writes"])
        assertEquals(81L, fields["ic_max"])
    }

    @Test
    fun `the first slow key carries the phone's state`() {
        val throttled = SlowKeyReport.DeviceState(thermal = "severe", powerSave = true, importance = 125)
        val fields = SlowKeyReport.fields(k = "a", ms = 60L, waitMs = null, timing = null, device = throttled).toMap()
        assertEquals("severe", fields["thermal"])
        assertEquals(true, fields["powerSave"])
        assertEquals(125, fields["importance"])
        assertEquals(true, fields["foreground"])

        val background = SlowKeyReport.DeviceState(thermal = null, powerSave = null, importance = 300)
        val after = SlowKeyReport.fields(k = "a", ms = 60L, waitMs = null, timing = null, device = background).toMap()
        assertEquals(false, after["foreground"])
        assertNull(after["thermal"])

        val unknown = SlowKeyReport.DeviceState(thermal = null, powerSave = null, importance = null)
        assertNull(SlowKeyReport.fields(k = "a", ms = 60L, waitMs = null, timing = null, device = unknown).toMap()["foreground"])
    }

    @Test
    fun `a wait is never negative and milliseconds are rounded`() {
        assertEquals(0L, SlowKeyReport.fields(k = "a", ms = 60L, waitMs = -3L, timing = null, device = null).toMap()["wait"])
        assertEquals(2L, SlowKeyReport.millis(1_500_000L))
        assertEquals(1L, SlowKeyReport.millis(1_499_999L))
        assertEquals(0L, SlowKeyReport.millis(0L))
    }
}
