package com.github.dm17ryk.smartaikeyboard.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who records and who sends debug logs, at which level (#336): Debug mode its full log; without it,
 * "Anonymous typing stats" (no words) and, on top, "Also send corrected words", in a build with the
 * crash relay. The relay is the only way logs leave by themselves; turning a switch off deletes what
 * is waiting.
 */
class LogChoiceTest {

    @Test
    fun `nothing is recorded or sent while all are off`() {
        assertNull(LogChoice.level(debugMode = false, stats = false, words = false, relay = true))
        assertFalse(LogChoice.uploads(debugMode = false, stats = false, words = false, relay = true))
        // The words switch alone does nothing: it only adds to the stats.
        assertNull(LogChoice.level(debugMode = false, stats = false, words = true, relay = true))
    }

    @Test
    fun `Debug mode records its full log, and sends it through the relay when the build has one`() {
        assertEquals(LogLevel.FULL, LogChoice.level(debugMode = true, stats = false, words = false, relay = true))
        assertEquals(LogLevel.FULL, LogChoice.level(debugMode = true, stats = true, words = true, relay = true))
        assertTrue(LogChoice.uploads(debugMode = true, stats = false, words = false, relay = true))
        // Without a relay, Debug mode still records for Share logs, but nothing leaves by itself.
        assertEquals(LogLevel.FULL, LogChoice.level(debugMode = true, stats = false, words = false, relay = false))
        assertFalse(LogChoice.uploads(debugMode = true, stats = false, words = false, relay = false))
    }

    @Test
    fun `the stats switch records without words, and with the words switch the corrected words too, only with a relay`() {
        assertEquals(LogLevel.ANON, LogChoice.level(debugMode = false, stats = true, words = false, relay = true))
        assertEquals(LogLevel.WORDS, LogChoice.level(debugMode = false, stats = true, words = true, relay = true))
        assertTrue(LogChoice.uploads(debugMode = false, stats = true, words = false, relay = true))
        assertNull(LogChoice.level(debugMode = false, stats = true, words = true, relay = false))
        assertFalse(LogChoice.uploads(debugMode = false, stats = true, words = true, relay = false))
    }

    @Test
    fun `each switch keeps only its own level's waiting logs`() {
        val all = setOf(LogLevel.FULL, LogLevel.ANON, LogLevel.WORDS)
        assertEquals(all, LogChoice.kept(debugMode = true, stats = true, words = true, relay = true))
        // The stats turned off (and the words with them) while Debug mode is on: its full log stays.
        assertEquals(setOf(LogLevel.FULL), LogChoice.kept(debugMode = true, stats = false, words = false, relay = true))
        // Debug mode turned off: its full log goes, the stats' logs stay.
        assertEquals(setOf(LogLevel.ANON, LogLevel.WORDS), LogChoice.kept(debugMode = false, stats = true, words = true, relay = true))
        // The corrected words turned off: only their logs go.
        assertEquals(setOf(LogLevel.ANON), LogChoice.kept(debugMode = false, stats = true, words = false, relay = true))
        assertEquals(emptySet<LogLevel>(), LogChoice.kept(debugMode = false, stats = false, words = false, relay = true))
        // Without a relay the stats record nothing; Debug mode's log stays for Share logs.
        assertEquals(setOf(LogLevel.FULL), LogChoice.kept(debugMode = true, stats = true, words = true, relay = false))
        // What is recorded is always among what is kept.
        for (d in listOf(true, false)) for (s in listOf(true, false)) for (w in listOf(true, false)) for (r in listOf(true, false)) {
            val level = LogChoice.level(d, s, w, r) ?: continue
            assertTrue("$d $s $w $r", level in LogChoice.kept(d, s, w, r))
        }
    }

    @Test
    fun `Debug mode's full log is sent only once its relay consent of this version was accepted`() {
        // An install upgraded from before #336 with Debug mode on accepted no relay consent (0): its full
        // log is kept on the phone, not sent. The stats' logs, which had their own dialog, still go.
        val words = LogChoice.WORDS_CONSENT_VERSION
        val stats = LogChoice.STATS_CONSENT_VERSION
        assertEquals(emptySet<LogLevel>(), LogChoice.sent(debugMode = true, stats = false, words = false, relay = true, fullConsent = 0, wordsConsent = words, statsConsent = stats))
        assertEquals(setOf(LogLevel.FULL), LogChoice.kept(debugMode = true, stats = false, words = false, relay = true))
        assertEquals(
            setOf(LogLevel.ANON, LogLevel.WORDS),
            LogChoice.sent(debugMode = true, stats = true, words = true, relay = true, fullConsent = 0, wordsConsent = words, statsConsent = stats),
        )
        assertEquals(
            setOf(LogLevel.FULL),
            LogChoice.sent(debugMode = true, stats = false, words = false, relay = true, fullConsent = LogChoice.FULL_CONSENT_VERSION, wordsConsent = words, statsConsent = stats),
        )
        // A newer consent text asks again: an older acceptance does not cover it.
        assertFalse(LogChoice.fullConsented(LogChoice.FULL_CONSENT_VERSION - 1))
        assertTrue(LogChoice.fullConsented(LogChoice.FULL_CONSENT_VERSION))
        // Never more than is kept.
        for (d in listOf(true, false)) for (s in listOf(true, false)) for (w in listOf(true, false)) for (r in listOf(true, false)) {
            for (c in listOf(0, LogChoice.FULL_CONSENT_VERSION)) for (wc in listOf(0, words)) {
                assertTrue(LogChoice.kept(d, s, w, r).containsAll(LogChoice.sent(d, s, w, r, c, wc, stats)))
            }
        }
    }

    @Test
    fun `an upgrade with the words on and no consent version sends no words, and the consent is pending`() {
        // Turned on before #437: the switch is on, no version stored (0).
        val consent = 0
        assertTrue(LogChoice.wordsConsentPending(stats = true, words = true, relay = true, wordsConsent = consent))
        // Recorded as if the switch were off: lengths only.
        assertFalse(LogChoice.wordsRecorded(words = true, wordsConsent = consent))
        val recorded = LogChoice.level(debugMode = false, stats = true, words = LogChoice.wordsRecorded(true, consent), relay = true)
        assertEquals(LogLevel.ANON, recorded)
        // Its words logs from before wait on the phone (kept), and are not sent (held) until it agrees.
        assertTrue(LogLevel.WORDS in LogChoice.kept(debugMode = false, stats = true, words = true, relay = true))
        assertEquals(setOf(LogLevel.ANON), LogChoice.sent(debugMode = false, stats = true, words = true, relay = true, fullConsent = 0, wordsConsent = consent, statsConsent = LogChoice.STATS_CONSENT_VERSION))
        // An older version than this one asks again too.
        assertFalse(LogChoice.wordsConsented(LogChoice.WORDS_CONSENT_VERSION - 1))
        assertTrue(LogChoice.wordsConsented(LogChoice.WORDS_CONSENT_VERSION))
        // Nothing to ask without the words, without the stats or without a relay, nor once agreed.
        assertFalse(LogChoice.wordsConsentPending(stats = true, words = false, relay = true, wordsConsent = 0))
        assertFalse(LogChoice.wordsConsentPending(stats = false, words = true, relay = true, wordsConsent = 0))
        assertFalse(LogChoice.wordsConsentPending(stats = true, words = true, relay = false, wordsConsent = 0))
        assertFalse(LogChoice.wordsConsentPending(stats = true, words = true, relay = true, wordsConsent = LogChoice.WORDS_CONSENT_VERSION))
    }

    @Test
    fun `agreeing again stores the version, and the words are recorded and sent again`() {
        val store = Memory(autoSend = true, words = true, wordsConsent = 0)
        var refreshed = 0
        RelayLogSwitch(store, InstallId(Slot())) { refreshed++ }.turnWordsOn()
        assertTrue(store.words)
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, store.wordsConsent)
        assertEquals(1, refreshed)
        assertFalse(LogChoice.wordsConsentPending(store.autoSend, store.words, relay = true, wordsConsent = store.wordsConsent))
        assertEquals(LogLevel.WORDS, LogChoice.level(false, store.autoSend, LogChoice.wordsRecorded(store.words, store.wordsConsent), relay = true))
        // The words logs waiting since go too.
        assertEquals(
            setOf(LogLevel.ANON, LogLevel.WORDS),
            LogChoice.sent(false, store.autoSend, store.words, relay = true, fullConsent = 0, wordsConsent = store.wordsConsent, statsConsent = LogChoice.STATS_CONSENT_VERSION),
        )
    }

    @Test
    fun `declining turns the switch off, and its waiting logs are no longer kept`() {
        val store = Memory(autoSend = true, words = true, wordsConsent = 0)
        var refreshed = 0
        RelayLogSwitch(store, InstallId(Slot())) { refreshed++ }.turnWordsOff()
        assertFalse(store.words)
        assertEquals(0, store.wordsConsent)
        // The refresh deletes the levels no longer kept: the words', not the stats'.
        assertEquals(1, refreshed)
        assertTrue(store.autoSend)
        assertEquals(setOf(LogLevel.ANON), LogChoice.kept(false, store.autoSend, store.words, relay = true))
        assertFalse(LogChoice.wordsConsentPending(store.autoSend, store.words, relay = true, wordsConsent = store.wordsConsent))
    }

    @Test
    fun `a fresh opt-in stores the current consent version`() {
        val store = Memory()
        val switch = RelayLogSwitch(store, InstallId(Slot()) { "11111111-2222-3333-4444-555555555555" }) {}
        switch.turnOn(now = 0L)
        assertEquals(0, store.wordsConsent)
        switch.turnWordsOn()
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, store.wordsConsent)
        // Turned off with the stats, the version goes too: turned on again later, the words ask again.
        switch.turnOff()
        assertFalse(store.words)
        assertEquals(0, store.wordsConsent)
    }

    @Test
    fun `stats turned on before the consent that names everything are not sent until it is agreed`() {
        // #890: the switch is on, no version stored (0).
        assertTrue(LogChoice.statsConsentPending(stats = true, relay = true, statsConsent = 0))
        assertFalse(LogChoice.statsConsentPending(stats = false, relay = true, statsConsent = 0))
        assertFalse(LogChoice.statsConsentPending(stats = true, relay = false, statsConsent = 0))
        // Neither the stats nor the words on top of them leave; both stay on the phone.
        val words = LogChoice.WORDS_CONSENT_VERSION
        assertEquals(emptySet<LogLevel>(), LogChoice.sent(false, true, true, relay = true, fullConsent = 0, wordsConsent = words, statsConsent = 0))
        assertEquals(setOf(LogLevel.ANON, LogLevel.WORDS), LogChoice.kept(false, true, true, relay = true))

        val store = Memory(autoSend = true, words = true, wordsConsent = words)
        val switch = RelayLogSwitch(store, InstallId(Slot()) { "11111111-2222-3333-4444-555555555555" }) {}
        switch.turnOn(now = 0L)
        assertEquals(LogChoice.STATS_CONSENT_VERSION, store.statsConsent)
        assertTrue("agreeing to the stats leaves the words as they were", store.words)
        assertFalse(LogChoice.statsConsentPending(store.autoSend, relay = true, statsConsent = store.statsConsent))
        switch.turnOff()
        assertEquals(0, store.statsConsent)
    }

    /** The switch's choices, in memory. */
    private class Memory(
        override var autoSend: Boolean = false,
        override var words: Boolean = false,
        override var wordsConsent: Int = 0,
        override var statsConsent: Int = 0,
        override var nextUploadAt: Long = 0L,
    ) : LogUploadStore

    private class Slot(var value: String? = null) : IdSlot {
        override fun get() = value
        override fun set(value: String) { this.value = value }
    }

    @Test
    fun `turning the switch on makes the install id and waits a day before the first upload`() {
        val store = Memory()
        val slot = Slot()
        var deleted = 0
        val switch = RelayLogSwitch(store, InstallId(slot) { "11111111-2222-3333-4444-555555555555" }) { deleted++ }
        val id = switch.turnOn(now = 1000L)
        assertEquals("11111111-2222-3333-4444-555555555555", id)
        assertEquals(id, slot.value)
        assertTrue(store.autoSend)
        assertEquals(1000L + LogSchedule.DAY_MS, store.nextUploadAt)
        assertEquals(0, deleted)
    }

    @Test
    fun `turning it on again keeps the install id it has`() {
        val slot = Slot("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee")
        val switch = RelayLogSwitch(Memory(), InstallId(slot) { "11111111-2222-3333-4444-555555555555" }) {}
        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", switch.turnOn(now = 0L))
    }

    @Test
    fun `turning it off deletes the logs not sent yet, and turns the words off with it`() {
        val store = Memory(autoSend = true, words = true, nextUploadAt = 5L)
        var deleted = 0
        val switch = RelayLogSwitch(store, InstallId(Slot())) { deleted++ }
        switch.turnOff()
        assertFalse(store.autoSend)
        // Turned on again later, the stats start without words: the words are asked for again.
        assertFalse(store.words)
        assertEquals(1, deleted)
    }

    @Test
    fun `turning it on never turns the words on`() {
        val store = Memory()
        RelayLogSwitch(store, InstallId(Slot()) { "11111111-2222-3333-4444-555555555555" }) {}.turnOn(now = 0L)
        assertFalse(store.words)
    }

    @Test
    fun `an install id is made only when the switch is turned on`() {
        val slot = Slot()
        RelayLogSwitch(Memory(), InstallId(slot)) {}.turnOff()
        assertNull(slot.value)
    }

    @Test
    fun `what was agreed to before the model of typing was named sends nothing until asked again`() {
        // Version 1 of each consent: the texts before #1179 named no model.
        assertTrue(LogChoice.STATS_CONSENT_VERSION > 1 && LogChoice.WORDS_CONSENT_VERSION > 1 && LogChoice.FULL_CONSENT_VERSION > 1)
        assertTrue(LogChoice.statsConsentPending(stats = true, relay = true, statsConsent = 1))
        assertTrue(LogChoice.wordsConsentPending(stats = true, words = true, relay = true, wordsConsent = 1))
        assertFalse(LogChoice.fullConsented(1))
        assertEquals(emptySet<LogLevel>(), LogChoice.sent(debugMode = true, stats = true, words = true, relay = true, fullConsent = 1, wordsConsent = 1, statsConsent = 1))
    }
}
