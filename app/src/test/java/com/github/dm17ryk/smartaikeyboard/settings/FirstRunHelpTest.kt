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
