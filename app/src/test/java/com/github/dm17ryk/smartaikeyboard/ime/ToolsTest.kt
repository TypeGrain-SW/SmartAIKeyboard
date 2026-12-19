package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.llm.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {

    @Test
    fun `nothing saved gives the default bar, without the emoji button`() {
        assertEquals(Tools.DEFAULT_PINNED, Tools.parse(null))
        assertFalse(Tool.EMOJI in Tools.DEFAULT_PINNED)
        assertFalse(Tool.ONE_HANDED in Tools.DEFAULT_PINNED)
    }

    @Test
    fun `Translate is on the default bar, and only the AI tools hide in private fields`() {
        assertTrue(Tool.TRANSLATE in Tools.DEFAULT_PINNED)
        assertTrue(Tools.DEFAULT_PINNED.size <= Tools.MAX_PINNED)
        // Draw me reads the field's text and may ask the model (#217), so it is hidden in private fields too;
        // so are the one-tap fixes (#289), which send the field's text to the model.
        assertEquals(
            listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.PUNCTUATION, Tool.DRAW_ME),
            Tool.entries.filter { it.ai },
        )
    }

    @Test
    fun `the default row is Fix & style, Translate, Fix errors, Punctuation and Clipboard (#289, #463)`() {
        assertEquals(
            listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.PUNCTUATION, Tool.CLIPBOARD),
            Tools.DEFAULT_PINNED,
        )
        // Clipboard is back next to the four (#463), at the end; Next language stays in the tools panel.
        assertFalse(Tool.LANGUAGE in Tools.DEFAULT_PINNED)
        assertEquals(Tools.MAX_PINNED, Tools.DEFAULT_PINNED.size)
    }

    @Test
    fun `nothing saved gives the new default with Clipboard (#463)`() {
        assertTrue(Tool.CLIPBOARD in Tools.parse(null))
        // An install still on the old default row gets it too: the old row moves to "nothing saved".
        assertTrue(Tool.CLIPBOARD in Tools.parse(Tools.migrate(Tools.format(Tools.OLD_DEFAULT_PINNED))))
    }

    @Test
    fun `a saved row keeps its tools, without Clipboard added (#463)`() {
        // The four of #289, saved because the user changed the row: still the user's choice.
        val four = "STYLE,TRANSLATE,FIX_ERRORS,PUNCTUATION"
        assertEquals(four, Tools.migrate(four))
        assertEquals(listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.PUNCTUATION), Tools.parse(four))
        assertEquals(listOf(Tool.SETTINGS), Tools.parse("SETTINGS"))
        assertEquals(emptyList<Tool>(), Tools.parse(""))
    }

    @Test
    fun `a full row of four has room for a fifth tool (#463)`() {
        val four = listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.PUNCTUATION)
        assertEquals(four + Tool.EDIT, Tools.toggle(four, Tool.EDIT))
        assertEquals(Tools.DEFAULT_PINNED, Tools.toggle(Tools.DEFAULT_PINNED, Tool.EDIT))
    }

    @Test
    fun `the one-tap tools run the first two tasks of Fix & style, the others open something`() {
        assertEquals(Style.FIX, Tool.FIX_ERRORS.style)
        assertEquals(Style.PUNCTUATION, Tool.PUNCTUATION.style)
        assertEquals(listOf(Tool.FIX_ERRORS, Tool.PUNCTUATION), Tool.entries.filter { it.oneTap })
    }

    @Test
    fun `the old default row moves to the new defaults`() {
        val old = Tools.format(Tools.OLD_DEFAULT_PINNED)
        assertEquals("STYLE,TRANSLATE,CLIPBOARD,LANGUAGE", old)
        // Nothing saved: the new defaults load.
        assertNull(Tools.migrate(old))
        assertEquals(Tools.DEFAULT_PINNED, Tools.parse(Tools.migrate(old)))
        // Written with spaces or a stray unknown name, it is still the old default row.
        assertNull(Tools.migrate("STYLE, TRANSLATE,CLIPBOARD,GONE,LANGUAGE"))
    }

    @Test
    fun `a row the user picked is kept as it is`() {
        val custom = listOf(
            "STYLE,CLIPBOARD,LANGUAGE,TRANSLATE", // the old tools in another order
            "STYLE,TRANSLATE,CLIPBOARD", // one taken off
            "SETTINGS,EMOJI",
            "", // every tool taken off
        )
        custom.forEach { assertEquals(it, Tools.migrate(it)) }
        assertEquals(listOf(Tool.STYLE, Tool.CLIPBOARD, Tool.LANGUAGE, Tool.TRANSLATE), Tools.parse(Tools.migrate(custom[0])))
        // Nothing saved stays nothing: the new defaults.
        assertNull(Tools.migrate(null))
    }

    @Test
    fun `saved pins keep their order and drop unknown and repeated names`() {
        assertEquals(listOf(Tool.SETTINGS, Tool.STYLE), Tools.parse("SETTINGS, STYLE,GONE,SETTINGS"))
        assertEquals(emptyList<Tool>(), Tools.parse(""))
    }

    @Test
    fun `no more than the bar holds is ever loaded`() {
        val all = Tools.format(Tool.entries + Tool.entries)
        assertEquals(minOf(Tools.MAX_PINNED, Tool.entries.size), Tools.parse(all).size)
    }

    @Test
    fun `format and parse round-trip`() {
        val pins = listOf(Tool.LANGUAGE, Tool.EMOJI)
        assertEquals(pins, Tools.parse(Tools.format(pins)))
    }

    @Test
    fun `Edit text is in the tools panel but not pinned by default`() {
        assertFalse(Tool.EDIT in Tools.DEFAULT_PINNED)
        assertEquals(listOf(Tool.EDIT), Tools.parse("EDIT"))
    }

    @Test
    fun `Incognito is a tool for every field, not pinned by default`() {
        assertFalse(Tool.INCOGNITO.ai)
        assertFalse(Tool.INCOGNITO in Tools.DEFAULT_PINNED)
        assertEquals(listOf(Tool.INCOGNITO, Tool.STYLE), Tools.parse("INCOGNITO,STYLE"))
    }

    @Test
    fun `Lens is a switch for every field, not pinned by default, and pins like any tool (#401)`() {
        assertFalse(Tool.LENS.ai)
        assertFalse(Tool.LENS.oneTap)
        assertFalse(Tool.LENS in Tools.DEFAULT_PINNED)
        assertEquals(setOf(Tool.INCOGNITO, Tool.LENS), Tools.SWITCHES)
        // Pinned at the end, saved and loaded back, then taken off again.
        val pinned = Tools.toggle(Tools.parse("STYLE,TRANSLATE"), Tool.LENS)
        assertEquals(listOf(Tool.STYLE, Tool.TRANSLATE, Tool.LENS), pinned)
        assertEquals("STYLE,TRANSLATE,LENS", Tools.format(pinned))
        assertEquals(pinned, Tools.parse(Tools.format(pinned)))
        assertEquals(listOf(Tool.STYLE, Tool.TRANSLATE), Tools.toggle(pinned, Tool.LENS))
        // A full bar takes no sixth tool: Lens waits until one is taken off.
        assertEquals(Tools.DEFAULT_PINNED, Tools.toggle(Tools.DEFAULT_PINNED, Tool.LENS))
    }

    @Test
    fun `the switch tools on follow incognito and the lens key setting (#401)`() {
        assertEquals(emptySet<Tool>(), Tools.switchedOn(incognito = false, lensKey = false))
        assertEquals(setOf(Tool.LENS), Tools.switchedOn(incognito = false, lensKey = true))
        assertEquals(setOf(Tool.INCOGNITO), Tools.switchedOn(incognito = true, lensKey = false))
        assertEquals(Tools.SWITCHES, Tools.switchedOn(incognito = true, lensKey = true))
    }

    @Test
    fun `toggle pins at the end and unpins`() {
        val pins = listOf(Tool.STYLE)
        assertEquals(listOf(Tool.STYLE, Tool.EMOJI), Tools.toggle(pins, Tool.EMOJI))
        assertEquals(emptyList<Tool>(), Tools.toggle(pins, Tool.STYLE))
    }

    @Test
    fun `move takes a pinned tool one place along the bar, never past its ends`() {
        val pins = listOf(Tool.STYLE, Tool.TRANSLATE, Tool.CLIPBOARD)
        assertEquals(listOf(Tool.TRANSLATE, Tool.STYLE, Tool.CLIPBOARD), Tools.move(pins, Tool.TRANSLATE, -1))
        assertEquals(listOf(Tool.STYLE, Tool.CLIPBOARD, Tool.TRANSLATE), Tools.move(pins, Tool.TRANSLATE, 1))
        assertEquals("the first stays first", pins, Tools.move(pins, Tool.STYLE, -1))
        assertEquals("the last stays last", pins, Tools.move(pins, Tool.CLIPBOARD, 1))
        assertEquals("a tool not pinned is not added", pins, Tools.move(pins, Tool.EMOJI, -1))
        assertEquals("the list given is not changed", listOf(Tool.STYLE, Tool.TRANSLATE, Tool.CLIPBOARD), pins)
    }

    @Test
    fun `the tools not pinned are every other tool, in the panel's order`() {
        val pins = listOf(Tool.CLIPBOARD, Tool.STYLE)
        val rest = Tools.unpinned(pins)
        assertEquals(Tool.entries.filter { it != Tool.CLIPBOARD && it != Tool.STYLE }, rest)
        assertEquals("pinned and not pinned make every tool once", Tool.entries.toSet(), (pins + rest).toSet())
        assertEquals(Tool.entries.size, pins.size + rest.size)
    }
}
