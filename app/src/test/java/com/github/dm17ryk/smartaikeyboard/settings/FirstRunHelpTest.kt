package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** What says that an install is a fresh one (#260), and the parts of the help page. */
class FirstRunHelpTest {
    private class MemoryStore : HelpStep.Store {
        override var state: HelpStep.State? = null
    }

    private val installed = 1_700_000_000_000L
    private val store = MemoryStore()
    private val step = HelpStep(store)

    private fun freshInstall() = step.noteStart(firstInstallTime = installed, lastUpdateTime = installed)

    @Test
    fun `once over, later starts and updates change nothing`() {
        freshInstall()
        assertEquals(HelpStep.State.PENDING, store.state)
        step.markShown()
        freshInstall()
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed + 86_400_000L)
        assertEquals(HelpStep.State.DONE, store.state)
    }

    @Test
    fun `people who update from a build without it are not interrupted`() {
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed + 60_000L)
        assertEquals(HelpStep.State.DONE, store.state)
    }

    @Test
    fun `an update before setup was finished keeps it waiting`() {
        freshInstall()
        step.noteStart(firstInstallTime = installed, lastUpdateTime = installed + 60_000L)
        assertEquals(HelpStep.State.PENDING, store.state)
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

/** When the wizard (#1180) opens by itself and where, from every state a phone can be in. */
class FirstWizardStateTest {
    private class MemoryStore : FirstWizard.Store {
        override var state: HelpStep.State? = null
        override var logsOffer: LogsOffer.State? = null
        override var tutorial: TutorialStep.State? = null
        override var wizardPage: WizardPage? = null
        override var helpAsked: FirstWizard.HelpAsked? = null
        override var languagesDue: Boolean? = null
    }

    private val installed = 1_700_000_000_000L
    private val store = MemoryStore()
    private val wizard = FirstWizard(store)

    /** An app start, as FirstRunHelp.noteStart does it. */
    private fun start(lastUpdateTime: Long = installed) {
        HelpStep(store).noteStart(installed, lastUpdateTime)
        LogsOffer(store).noteStart(store.state)
        TutorialStep(store).noteStart(store.state)
    }

    private fun opens(ready: Boolean = false, helpOpen: Boolean = true) = wizard.start(ready, helpOpen)

    @Test
    fun `a fresh install opens it on the first page, the keyboard on or not`() {
        start()
        assertEquals(WizardPage.KEYBOARD, opens(ready = false))
        assertEquals(WizardPage.KEYBOARD, opens(ready = true))
        assertEquals(WizardPage.KEYBOARD, opens(helpOpen = false))
    }

    @Test
    fun `closed in the middle it goes on from the same page, also after an update`() {
        start()
        wizard.shown(WizardPage.HELP)
        start(lastUpdateTime = installed + 60_000L)
        assertEquals(WizardPage.HELP, opens())
        wizard.shown(WizardPage.FEEL)
        assertEquals(WizardPage.FEEL, opens())
    }

    @Test
    fun `its last page or leaving it ends it for good`() {
        start()
        wizard.shown(WizardPage.READY)
        assertNull(opens(ready = true))
        start()
        assertNull(opens(ready = true))
        assertNull(store.wizardPage)

        val left = MemoryStore()
        FirstWizard(left).apply { HelpStep(left).noteStart(1L, 1L); finish() }
        assertFalse(FirstWizard(left).waits)
    }

    @Test
    fun `left with Back, only the help page is still asked, until it is answered`() {
        start()
        wizard.shown(WizardPage.LANGUAGES)
        wizard.leave()
        start()
        assertNull(opens(ready = false))
        assertEquals(WizardPage.HELP, opens(ready = true))
        wizard.shown(WizardPage.HELP)
        wizard.leave()
        assertEquals(WizardPage.HELP, opens(ready = true))
        wizard.shown(WizardPage.READY)
        wizard.leave()
        assertNull(opens(ready = true))
    }

    @Test
    fun `the help page seen and left on two visits counts as Not now, pages seen again within a visit do not`() {
        for (back in listOf(true, false)) {
            FirstWizard(store).finish()
            store.state = null
            store.logsOffer = null
            store.tutorial = null
            start()
            // Left on the pages before it, however often: it is still asked.
            repeat(3) {
                assertNotNull(opens(ready = true))
                wizard.shown(WizardPage.FEEL)
            }
            repeat(2) {
                assertNotNull("visit $it", opens(ready = true))
                repeat(3) {
                    wizard.shown(WizardPage.HELP)
                    wizard.shown(WizardPage.FEEL)
                }
                if (back) wizard.leave()
            }
            assertNull(opens(ready = true))
            assertFalse(wizard.waits)
        }
    }

    @Test
    fun `the languages stay due until page 2 has them, also with the keyboard chosen meanwhile`() {
        start()
        opens(ready = false)
        opens(ready = true) // closed on page 1 after it was chosen
        assertTrue(wizard.takeLanguagesDue())
        assertFalse("twice", wizard.takeLanguagesDue())
    }

    @Test
    fun `a keyboard in use before the wizard, or a wizard left with Back, keeps its languages`() {
        start()
        opens(ready = true)
        assertFalse(wizard.takeLanguagesDue())
        store.languagesDue = null
        opens(ready = false)
        wizard.leave()
        assertFalse(wizard.takeLanguagesDue())
    }

    @Test
    fun `people who already use the keyboard never see it, and opening it from About changes nothing`() {
        start(lastUpdateTime = installed + 60_000L)
        assertNull(opens(ready = true))
        wizard.shown(WizardPage.LANGUAGES)
        assertNull(store.wizardPage)
        assertNull(opens(ready = true))
    }

    @Test
    fun `an old install whose help step still waited is asked only that, once the keyboard is on`() {
        store.state = HelpStep.State.PENDING
        store.logsOffer = LogsOffer.State.PENDING
        store.tutorial = TutorialStep.State.DONE
        start()
        assertNull(opens(ready = false))
        assertEquals(WizardPage.HELP, opens(ready = true))
    }

    @Test
    fun `an old install, or one moved here, whose logs step still waited is asked it too`() {
        for (tutorial in TutorialStep.State.entries) {
            store.state = HelpStep.State.DONE
            store.logsOffer = LogsOffer.State.PENDING
            store.tutorial = tutorial
            assertNull(opens(ready = false))
            assertEquals(WizardPage.HELP, opens(ready = true))
        }
    }

    @Test
    fun `an old install with nothing left to ask is done without a page`() {
        store.state = HelpStep.State.DONE
        store.logsOffer = LogsOffer.State.PENDING
        store.tutorial = TutorialStep.State.DONE
        assertNull(opens(ready = true, helpOpen = false))
        assertFalse(wizard.waits)
        assertNull("turned off later, it is not brought up", opens(ready = true, helpOpen = true))
    }

    @Test
    fun `the help page is only in a build that can send`() {
        assertEquals(WizardPage.entries, WizardPage.of(relayAvailable = true))
        assertEquals(WizardPage.entries - WizardPage.HELP, WizardPage.of(relayAvailable = false))
    }

    @Test
    fun `a new phone starts with its own languages and English`() {
        val have = listOf("en", "he", "ru")
        fun of(vararg tags: String) = languagesForPhone(tags.map(Locale::forLanguageTag), have)
        assertEquals(listOf("ru", "en"), of("ru-RU"))
        assertEquals(listOf("he", "ru", "en"), of("iw-IL", "ru-IL"))
        assertEquals(listOf("en"), of("en-US"))
        assertEquals(listOf("en", "he"), of("en-US", "he-IL"))
        assertEquals(listOf("en"), of("fr-FR"))
        assertEquals(listOf("en"), of())
    }
}
