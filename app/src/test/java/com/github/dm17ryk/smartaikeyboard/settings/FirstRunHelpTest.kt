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
        // The installed id (#454) and the Kotlin package of the service differ.
        val pkg = "com.typegrain.keyboard"
        assertTrue(isOurKeyboard("$pkg/.ime.LlmKeyboardService", pkg))
        assertTrue(isOurKeyboard("$pkg/com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService", pkg))
        assertFalse(isOurKeyboard("com.github.dm17ryk.smartaikeyboard/com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService", pkg))
        assertFalse(isOurKeyboard("com.google.android.inputmethod.latin/.LatinIME", pkg))
        assertFalse(isOurKeyboard("$pkg.evil/.Ime", pkg))
        assertFalse(isOurKeyboard(null, pkg))
        assertFalse(isOurKeyboard("", pkg))
    }

    @Test
    fun `a build without the crash relay shows only the feedback part`() {
        assertEquals(listOf(HelpSection.FEEDBACK), HelpSection.of(relayAvailable = false))
        assertEquals(listOf(HelpSection.CRASH_REPORTS, HelpSection.FEEDBACK), HelpSection.of(relayAvailable = true))
    }
}

/** The typing logs' first-run step (#455): right after the help step, opened only by itself, and once. */
class LogsOfferTest {
    private class MemoryStore : HelpStep.Store, LogsOffer.Store {
        override var state: HelpStep.State? = null
        override var logsOffer: LogsOffer.State? = null
    }

    private val installed = 1_700_000_000_000L
    private val store = MemoryStore()
    private val step = HelpStep(store)
    private val offer = LogsOffer(store)

    /** An app start, as FirstRunHelp.noteStart does it: the help step first, then the logs step. */
    private fun start(lastUpdateTime: Long = installed) {
        step.noteStart(firstInstallTime = installed, lastUpdateTime = lastUpdateTime)
        offer.noteStart(store.state)
    }

    private fun opens(keyboardReady: Boolean = true, logsAvailable: Boolean = true, statsOn: Boolean = false) =
        offer.shouldOpen(helpStepDone = store.state == HelpStep.State.DONE, keyboardReady, logsAvailable, statsOn)

    @Test
    fun `a fresh install opens the step after the help step, with the keyboard ready, a relay, and the stats off`() {
        start()
        assertEquals(LogsOffer.State.PENDING, store.logsOffer)
        assertFalse("before the help step", opens())
        step.markShown()
        assertTrue(opens())
        assertFalse("keyboard not turned on and chosen", opens(keyboardReady = false))
        assertFalse("no relay: nothing to offer", opens(logsAvailable = false))
        assertFalse("already on in Settings", opens(statsOn = true))
    }

    @Test
    fun `it is shown once - opening it ends it, however it is left, across later starts and updates`() {
        start()
        step.markShown()
        offer.markShown()
        assertFalse(opens())
        start()
        start(lastUpdateTime = installed + 86_400_000L)
        assertEquals(LogsOffer.State.DONE, store.logsOffer)
        assertFalse(opens())
    }

    @Test
    fun `people who already use the keyboard are not offered the step by an update`() {
        start(lastUpdateTime = installed + 60_000L)
        assertEquals(LogsOffer.State.DONE, store.logsOffer)
        assertFalse(opens())
    }

    @Test
    fun `an update of an install whose help step still waits offers the logs step after it`() {
        // Updated from a build that had the help step but not the logs step, the help step still waiting.
        store.state = HelpStep.State.PENDING
        start(lastUpdateTime = installed + 60_000L)
        assertEquals(HelpStep.State.PENDING, store.state)
        assertEquals("follows the waiting help step", LogsOffer.State.PENDING, store.logsOffer)
        step.markShown()
        assertTrue(opens())
    }

    @Test
    fun `an update of an install whose help step was already shown never offers the logs step`() {
        store.state = HelpStep.State.DONE
        start(lastUpdateTime = installed + 60_000L)
        assertEquals(LogsOffer.State.DONE, store.logsOffer)
        assertFalse(opens())
    }

    @Test
    fun `stats turned on without the step answer it for good`() {
        start()
        step.markShown()
        offer.noteStatsOn()
        assertEquals(LogsOffer.State.DONE, store.logsOffer)
        assertFalse("the stats turned off again", opens(statsOn = false))
        // Once shown, the state stays as it was.
        val shown = MemoryStore().apply { logsOffer = LogsOffer.State.DONE }
        LogsOffer(shown).noteStatsOn()
        assertEquals(LogsOffer.State.DONE, shown.logsOffer)
    }

    @Test
    fun `the help step left unanswered still leads to the logs step once`() {
        start()
        step.markShown() // opened, then left with Home: the logs step was never shown
        assertTrue(opens())
        offer.markShown()
        assertFalse(opens())
    }
}
