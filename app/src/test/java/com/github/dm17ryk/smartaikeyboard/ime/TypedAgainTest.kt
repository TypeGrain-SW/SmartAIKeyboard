package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is known of a word typed again in place of its correction (#918, #1230). The name is made up. */
class TypedAgainTest {
    private var time = 0L
    private val again = TypedAgain { time }.also { it.fieldOf("chat") }

    /** "Davidk" became "David", and the user deleted it all; [before]: text stood before it. */
    private fun deleted(before: Boolean = false) {
        again.corrected("Davidk", "David")
        again.begins("David")
        again.erasedAll { before }
    }

    private fun stays(): Boolean = again.keeps("Davidk", "David")

    @Test
    fun `only the word made over its correction stays, until it is confirmed`() {
        again.corrected("Davidk", "David")
        again.begins(null)
        assertFalse("the same slip again", stays())
        again.begins("David")
        assertTrue(stays())
        again.confirmed("Davidk")
        again.wordEnded()
        assertTrue(stays())
        assertFalse("a capital may still go in", again.keeps("davidk", "Davidk"))
    }

    @Test
    fun `in its own field it holds for good, carried over for some minutes`() {
        deleted()
        time += 10 * TypedAgain.TYPED_AGAIN_MS
        again.begins(null)
        assertTrue(stays())
        again.restarted("", "", "")
        time += 10 * TypedAgain.TYPED_AGAIN_MS
        again.begins("David")
        assertTrue("the same field restarted", stays())
        again.fieldStarted()
        again.begins("David")
        time += TypedAgain.TYPED_AGAIN_MS - 1
        assertTrue(stays())
        time += 1
        assertFalse(stays())
    }

    @Test
    fun `a restart keeps it while the word in progress may be the retyping`() {
        for (typed in listOf("", "D", "davi", "Davidk", "Davi")) {
            deleted()
            if (typed.isNotEmpty()) again.begins(null)
            again.restarted(typed, typed, "")
            again.wordEnded()
            again.restarted("", typed, "")
            again.begins(typed.ifEmpty { null })
            assertTrue(typed, stays())
        }
    }

    @Test
    fun `a restart forgets it when the field was emptied or the word is another one`() {
        fun carried(typed: String, before: String, textBefore: Boolean = false): Boolean {
            again.forget()
            deleted(textBefore)
            if (typed.isNotEmpty()) again.begins(null)
            again.restarted(typed, before, "")
            again.wordEnded()
            again.corrected("Davidk", "David")
            again.begins(typed.ifEmpty { null })
            return stays() && again.run { begins(null); !stays() }
        }
        assertTrue(carried("", "", textBefore = false))
        assertFalse("another word", carried("Hi", "Hi"))
        assertFalse("sent with its letters", carried("Da", ""))
        assertFalse("sent with the text before it", carried("", "", textBefore = true))
    }

    @Test
    fun `an emptied field, another app and a field that learns nothing forget it`() {
        deleted()
        again.fieldEmptied()
        again.begins(null)
        assertFalse(stays())
        deleted()
        again.fieldOf("notes")
        again.begins("David")
        assertFalse(stays())
        again.forget()
        again.isPrivate = true
        deleted()
        again.fieldStarted()
        again.begins("David")
        assertFalse(stays())
    }

    @Test
    fun `what was typed openly stays through a private field`() {
        deleted()
        again.fieldStarted()
        again.isPrivate = true
        again.corrected("Davidk", "David")
        again.fieldStarted()
        again.isPrivate = false
        again.begins("David")
        assertTrue(stays())
    }
}