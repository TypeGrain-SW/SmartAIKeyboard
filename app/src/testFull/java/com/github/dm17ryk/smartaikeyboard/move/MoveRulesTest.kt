package com.github.dm17ryk.smartaikeyboard.move

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The move's decisions without Android (#456): roles, pins, the sender check, the reminder, the download check. */
class MoveRulesTest {
    private val old = "com.github.dm17ryk.smartaikeyboard"
    private val new = "com.typegrain.keyboard"
    private val ours = "a".repeat(64)
    private val theirs = "b".repeat(64)
    private val pins = setOf(ours)

    @Test
    fun `the old id builds the bridge, the new id the new app`() {
        assertEquals(MoveRole.BRIDGE, MoveRole.of(old, old))
        assertEquals(MoveRole.NEW, MoveRole.of(new, old))
    }

    @Test
    fun `pins ignore colons and case, and drop anything that is not a SHA-256`() {
        val colons = ours.chunked(2).joinToString(":").uppercase()
        assertEquals(setOf(ours, theirs), CertPins.parse(" $colons , $theirs ,not-a-pin,${"c".repeat(63)}"))
        assertEquals(emptySet<String>(), CertPins.parse(""))
    }

    @Test
    fun `every signer must be pinned, and no signer or no pin is never enough`() {
        assertTrue(CertPins.matches(setOf(ours), pins))
        assertFalse(CertPins.matches(setOf(ours, theirs), pins))
        assertFalse(CertPins.matches(setOf(theirs), pins))
        assertFalse(CertPins.matches(emptySet(), pins))
        assertFalse(CertPins.matches(setOf(ours), emptySet()))
    }

    private fun check(
        caller: String? = old,
        pins: Set<String> = this.pins,
        owner: String? = old,
        signers: Set<String>? = setOf(ours),
    ) = MoveSender.check(caller, old, pins, owner) { pkg -> if (pkg == old) signers else null }

    @Test
    fun `the old app signed with a pinned key is taken`() {
        assertEquals(SenderVerdict.OK, check())
    }

    @Test
    fun `a foreign package is refused`() {
        assertEquals(SenderVerdict.WRONG_PACKAGE, check(caller = "com.example.other"))
        // Not started for a result: Android does not say who started it.
        assertEquals(SenderVerdict.WRONG_PACKAGE, check(caller = null))
    }

    @Test
    fun `the old id signed with another key is refused`() {
        assertEquals(SenderVerdict.WRONG_CERT, check(signers = setOf(theirs)))
        assertEquals(SenderVerdict.WRONG_CERT, check(signers = setOf(ours, theirs)))
        assertEquals(SenderVerdict.WRONG_CERT, check(signers = emptySet()))
    }

    @Test
    fun `the old app not installed, a backup from another provider, or no pins are refused`() {
        assertEquals(SenderVerdict.NOT_INSTALLED, check(signers = null))
        assertEquals(SenderVerdict.WRONG_SOURCE, check(owner = "com.example.other"))
        assertEquals(SenderVerdict.WRONG_SOURCE, check(owner = null))
        assertEquals(SenderVerdict.NO_PINS, check(pins = emptySet()))
    }

    @Test
    fun `the new app asks to remove the old one once per start, after a move, while it is installed`() {
        assertTrue(MoveReminder.shouldAsk(moved = true, oldInstalled = true, askedThisStart = false))
        assertFalse(MoveReminder.shouldAsk(moved = true, oldInstalled = true, askedThisStart = true))
        assertFalse(MoveReminder.shouldAsk(moved = true, oldInstalled = false, askedThisStart = false))
        assertFalse(MoveReminder.shouldAsk(moved = false, oldInstalled = true, askedThisStart = false))
    }

    @Test
    fun `the bridge installs only the new id signed with a pinned key`() {
        assertTrue(MoveDownload.acceptable(new, setOf(ours), new, pins))
        // Before API 28 Android cannot read the file's signers: the installed app is checked then.
        assertTrue(MoveDownload.acceptable(new, null, new, pins))
        assertFalse(MoveDownload.acceptable(old, setOf(ours), new, pins))
        assertFalse(MoveDownload.acceptable(null, setOf(ours), new, pins))
        assertFalse(MoveDownload.acceptable(new, setOf(theirs), new, pins))
        assertFalse(MoveDownload.acceptable(new, setOf(ours), new, emptySet()))
    }

    @Test
    fun `the new app takes a backup only once, and never over words of its own`() {
        assertEquals(null, MoveTakeOver.refusal(alreadyMoved = false, hasOwnWords = false))
        assertEquals(TakeOverRefusal.ALREADY_MOVED, MoveTakeOver.refusal(alreadyMoved = true, hasOwnWords = false))
        assertEquals(TakeOverRefusal.ALREADY_MOVED, MoveTakeOver.refusal(alreadyMoved = true, hasOwnWords = true))
        assertEquals(TakeOverRefusal.IN_USE, MoveTakeOver.refusal(alreadyMoved = false, hasOwnWords = true))
    }

    @Test
    fun `an unanswered hand-over keeps its backup for the wait, and never for good`() {
        val start = 1_000_000L
        assertEquals(false, MoveHandOver.unanswered(start, start))
        assertEquals(false, MoveHandOver.unanswered(start, start + MoveHandOver.ANSWER_WAIT_MS - 1))
        assertEquals(true, MoveHandOver.unanswered(start, start + MoveHandOver.ANSWER_WAIT_MS))
        assertEquals("a clock set back", true, MoveHandOver.unanswered(start, start - 1))
        assertEquals("no start time", true, MoveHandOver.unanswered(0L, start))
    }
}
