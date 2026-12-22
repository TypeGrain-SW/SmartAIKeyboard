package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which "Did you know?" tip and which announcement the settings home offers (#181): a feature not used
 * yet first, a closed card never again, and the same choice every time for the same phone.
 */
class HomeTipsTest {

    @Test
    fun `with nothing used yet, the first tip is offered`() {
        assertEquals(Tip.ONE_HANDED, Tip.choose(Usage(), closed = emptySet()))
    }

    @Test
    fun `a tip whose feature was used is skipped for the next one not used`() {
        val usage = Usage(events = setOf("tool_one_handed"))
        assertEquals(Tip.CLIPBOARD, Tip.choose(usage, closed = emptySet()))
        // Used and set: one-handed from Settings, the clipboard history pasted from, translate tried.
        val more = Usage(
            events = setOf("clip_history_paste", "translate"),
            typingKeys = setOf(TypingPrefs.KEY_ONE_HANDED_SIDE),
        )
        assertEquals(Tip.LETTER_SIZE, Tip.choose(more, closed = emptySet()))
    }

    @Test
    fun `an unused tip later in the list comes before a used one earlier`() {
        val usage = Usage(events = setOf("tool_one_handed", "tool_clipboard", "tool_translate"), lettersResized = true, skinPicked = true)
        assertEquals(Tip.INCOGNITO, Tip.choose(usage, closed = emptySet()))
    }

    @Test
    fun `a closed tip never comes back, even while its feature is still unused`() {
        val closed = setOf(Tip.ONE_HANDED.id)
        repeat(3) { assertEquals(Tip.CLIPBOARD, Tip.choose(Usage(), closed)) }
        assertFalse(Tip.entries.filter { it.id in closed }.any { it == Tip.choose(Usage(), closed) })
    }

    @Test
    fun `the choice is stable, the same phone gets the same tip every time`() {
        val usage = Usage(events = setOf("tool_one_handed", "settings_themes", "key"))
        val first = Tip.choose(usage, closed = setOf("backup"))
        repeat(10) { assertEquals(first, Tip.choose(usage.copy(events = usage.events.reversed().toSet()), closed = setOf("backup"))) }
        assertEquals(Tip.CLIPBOARD, first)
    }

    @Test
    fun `with every tip closed or its feature used, there is no tip`() {
        assertNull(Tip.choose(Usage(), closed = Tip.entries.map { it.id }.toSet()))
        val everything = Usage(
            events = setOf("tool_one_handed", "tool_clipboard", "tool_translate", "tool_incognito", "backup_saved"),
            lettersResized = true,
            skinPicked = true,
        )
        assertNull(Tip.choose(everything, closed = emptySet()))
    }

    @Test
    fun `each tip knows from the settings or the feature names whether it was tried`() {
        val tried = mapOf(
            Tip.ONE_HANDED to listOf(Usage(events = setOf("tool_one_handed")), Usage(typingKeys = setOf(TypingPrefs.KEY_ONE_HANDED_SIDE))),
            Tip.CLIPBOARD to listOf(
                Usage(events = setOf("tool_clipboard")), Usage(events = setOf("clip_history_paste")),
                Usage(typingKeys = setOf(TypingPrefs.KEY_CLIPBOARD)), Usage(typingKeys = setOf(TypingPrefs.KEY_CLIPBOARD_KEEP)),
            ),
            Tip.TRANSLATE to listOf(Usage(events = setOf("tool_translate")), Usage(events = setOf("translate")), Usage(events = setOf("translate_download"))),
            Tip.LETTER_SIZE to listOf(Usage(lettersResized = true)),
            Tip.SKINS to listOf(Usage(skinPicked = true)),
            Tip.INCOGNITO to listOf(Usage(events = setOf("tool_incognito")), Usage(typingKeys = setOf(TypingPrefs.KEY_INCOGNITO))),
            Tip.BACKUP to listOf(Usage(events = setOf("backup_saved")), Usage(events = setOf("backup_restored"))),
        )
        assertEquals(Tip.entries.toSet(), tried.keys)
        tried.forEach { (tip, usages) ->
            assertFalse("$tip tried with nothing used", tip.tried(Usage()))
            usages.forEach { assertTrue("$tip not tried with $it", tip.tried(it)) }
            // Another feature's use says nothing about this one.
            tried.filterKeys { it != tip }.values.flatten().forEach { other -> assertFalse("$tip tried with $other", tip.tried(other)) }
        }
    }

    @Test
    fun `tips and announcements keep their ids, a closed one is remembered by it`() {
        assertEquals(
            listOf("one_handed", "clipboard", "translate", "letter_size", "skins", "incognito", "backup"),
            Tip.entries.map { it.id },
        )
        assertEquals(listOf("sound_packs_529"), News.entries.map { it.id })
    }

    @Test
    fun `the newest announcement not closed is offered, a closed one never again`() {
        assertEquals(News.SOUND_PACKS, News.choose(closed = emptySet()))
        assertNull(News.choose(closed = setOf(News.SOUND_PACKS.id)))
        assertEquals(News.SOUND_PACKS, News.choose(closed = setOf("some_older_news")))
    }
}
