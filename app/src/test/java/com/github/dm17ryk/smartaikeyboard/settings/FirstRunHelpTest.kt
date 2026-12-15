package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "Help make Typegrain better" step (#260): shown once, on a fresh install, after setup. */
class FirstRunHelpTest {
    private class MemoryStore : HelpStep.Store {
        override var state: HelpStep.State? = null
    }

    private val installed = 1_700_000_000_000L
    private val store = MemoryStore()
    private val step = HelpStep(store)

    private fun freshInstall() = step.noteStart(firstInstallTime = installed, lastUpdateTime = installed)

    @Test
    fun `a fresh install shows the step once the keyboard is turned on and chosen, not before`() {
        freshInstall()
        assertFalse(step.shouldOpen(keyboardEnabled = false, keyboardChosen = false))
        assertFalse(step.shouldOpen(keyboardEnabled = true, keyboardChosen = false))
        assertFalse(step.shouldOpen(keyboardEnabled = false, keyboardChosen = true))
        assertTrue(step.shouldOpen(keyboardEnabled = true, keyboardChosen = true))
    }

    @Test
    fun `once shown, skipped or dismissed, it never opens by itself again`() {
        freshInstall()
        step.markShown()
        assertFalse(step.shouldOpen(keyboardEnabled = true, keyboardChosen = true))
        // Later starts change nothing.
        freshInstall()
        assertFalse(step.shouldOpen(keyboardEnabled = true, keyboardChosen = true))
    }

    @Test
    fun `an update does not show it again`() {
        freshInstall()
        step.markShown()
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed + 86_400_000L)
        assertEquals(HelpStep.State.DONE, store.state)
        assertFalse(step.shouldOpen(keyboardEnabled = true, keyboardChosen = true))
    }

    @Test
    fun `people who update from a build without the step are not interrupted`() {
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed + 60_000L)
        assertEquals(HelpStep.State.DONE, store.state)
        assertFalse(step.shouldOpen(keyboardEnabled = true, keyboardChosen = true))
    }

    @Test
    fun `an update before setup was finished keeps the step waiting`() {
        freshInstall()
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed + 60_000L)
        assertEquals(HelpStep.State.PENDING, store.state)
        assertTrue(step.shouldOpen(keyboardEnabled = true, keyboardChosen = true))
    }

    @Test
    fun `the chosen keyboard is ours only by its package`() {
        val pkg = "com.github.dm17ryk.smartaikeyboard"
        assertTrue(isOurKeyboard("$pkg/.ime.LlmKeyboardService", pkg))
        assertTrue(isOurKeyboard("$pkg/$pkg.ime.LlmKeyboardService", pkg))
        assertFalse(isOurKeyboard("com.google.android.inputmethod.latin/.LatinIME", pkg))
        assertFalse(isOurKeyboard("$pkg.evil/.Ime", pkg))
        assertFalse(isOurKeyboard(null, pkg))
        assertFalse(isOurKeyboard("", pkg))
    }

    @Test
    fun `a build without the crash relay shows only the feedback part`() {
        assertEquals(listOf(HelpSection.FEEDBACK), HelpSection.of(relayAvailable = false))
        assertEquals(listOf(HelpSection.CRASH_REPORTS, HelpSection.FEEDBACK), HelpSection.of(relayAvailable = true))
        // Without a relay the logs cannot be sent: no card, even when offered.
        assertEquals(listOf(HelpSection.FEEDBACK), HelpSection.of(relayAvailable = false, logsOffered = true))
    }

    @Test
    fun `the typing logs' card comes last, at the end of the first-run setup`() {
        assertEquals(
            listOf(HelpSection.CRASH_REPORTS, HelpSection.FEEDBACK, HelpSection.TYPING_LOGS),
            HelpSection.of(relayAvailable = true, logsOffered = true),
        )
    }
}

/** The typing logs' card at the end of the first-run step (#455): offered once, never again after an answer. */
class LogsOfferTest {
    private class MemoryStore : HelpStep.Store, LogsOffer.Store {
        override var state: HelpStep.State? = null
        override var logsOffer: LogsOffer.State? = null
    }

    private val installed = 1_700_000_000_000L
    private val store = MemoryStore()
    private val step = HelpStep(store)
    private val offer = LogsOffer(store)

    /** An app start, as FirstRunHelp.noteStart does it: the step first, then its card. */
    private fun start(lastUpdateTime: Long = installed) {
        step.noteStart(firstInstallTime = installed, lastUpdateTime = lastUpdateTime)
        offer.noteStart(store.state)
    }

    @Test
    fun `a fresh install offers the card, in a build that can send logs, while the stats are off`() {
        start()
        assertEquals(LogsOffer.State.PENDING, store.logsOffer)
        assertTrue(offer.shouldShow(logsAvailable = true, statsOn = false))
        assertFalse("no relay: nothing to offer", offer.shouldShow(logsAvailable = false, statsOn = false))
        assertFalse("already on in Settings", offer.shouldShow(logsAvailable = true, statsOn = true))
    }

    @Test
    fun `it is shown once - an answer or leaving the step ends it, also across later starts and updates`() {
        start()
        offer.markDone()
        assertFalse(offer.shouldShow(logsAvailable = true, statsOn = false))
        start()
        start(lastUpdateTime = installed + 86_400_000L)
        assertEquals(LogsOffer.State.DONE, store.logsOffer)
        assertFalse(offer.shouldShow(logsAvailable = true, statsOn = false))
    }

    @Test
    fun `Not now never asks again, with the stats still off`() {
        start()
        offer.markDone() // Not now
        assertFalse(offer.shouldShow(logsAvailable = true, statsOn = false))
        start()
        assertFalse(offer.shouldShow(logsAvailable = true, statsOn = false))
    }

    @Test
    fun `people who already use the keyboard are not offered the card by an update`() {
        start(lastUpdateTime = installed + 60_000L)
        assertEquals(LogsOffer.State.DONE, store.logsOffer)
        assertFalse(offer.shouldShow(logsAvailable = true, statsOn = false))
    }

    @Test
    fun `an update of an install whose step still waits offers the card with the step`() {
        // The step's state from a build without the card; the card's first look follows it.
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed)
        offer.noteStart(store.state)
        assertEquals(LogsOffer.State.PENDING, store.logsOffer)
        // An install whose step was already shown starts with the card done.
        val shown = MemoryStore().apply { state = HelpStep.State.DONE }
        LogsOffer(shown).noteStart(shown.state)
        assertEquals(LogsOffer.State.DONE, shown.logsOffer)
    }

    @Test
    fun `opening the step does not answer the card`() {
        start()
        step.markShown()
        assertTrue(offer.shouldShow(logsAvailable = true, statsOn = false))
    }
}
