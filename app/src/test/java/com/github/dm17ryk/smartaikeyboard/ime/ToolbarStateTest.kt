package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarStateTest {

    private val pins = listOf(Tool.STYLE, Tool.CLIPBOARD, Tool.LANGUAGE, Tool.SETTINGS)
    private val pinItems = pins.map { BarItem.Pin(it) }

    private fun ToolbarState.items() = items(pins, aiVisible = true)

    @Test
    fun `the collapsed bar has no tool icons, only the chips, the grid and Hide`() {
        val items = ToolbarState().items()
        assertEquals(listOf(BarItem.Clip, BarItem.Emoji, BarItem.Grid, BarItem.Hide), items)
        assertTrue(items.none { it is BarItem.Pin })
    }

    @Test
    fun `the grid shows the tool row - X, the pins in order, More, Hide`() {
        val row = ToolbarState().tapGrid()
        assertTrue(row.expanded)
        assertEquals(listOf(BarItem.Close) + pinItems + listOf(BarItem.More, BarItem.Fill, BarItem.Hide), row.items())
        assertFalse(BarItem.Grid in row.items())
    }

    @Test
    fun `closing the tool row brings the collapsed bar back`() {
        assertEquals(ToolbarState().items(), ToolbarState().tapGrid().collapse().items())
    }

    @Test
    fun `while typing the suggestions and the grid share the row`() {
        assertEquals(listOf(BarItem.Suggestions, BarItem.Grid), ToolbarState(typing = true).items())
    }

    @Test
    fun `the grid while typing shows the tool row until it is closed, then the suggestions come back`() {
        val typing = ToolbarState(typing = true)
        val row = typing.tapGrid()
        assertEquals(BarItem.Close, row.items().first())
        assertFalse(BarItem.Suggestions in row.items())
        // Letters typed while the row is open keep it open.
        assertTrue(row.withTyping(true).expanded)
        assertEquals(typing.items(), row.collapse().items())
    }

    @Test
    fun `group off shows the pinned tools all the time, as before`() {
        val off = ToolbarState(grouped = false)
        assertEquals(listOf(BarItem.Grid) + pinItems + listOf(BarItem.Clip, BarItem.Emoji, BarItem.Hide), off.items())
        assertTrue(off.gridOpensPanel)
        assertEquals(off, off.tapGrid())
    }

    @Test
    fun `group off gives the suggestions the whole row while typing`() {
        assertEquals(listOf(BarItem.Suggestions), ToolbarState(grouped = false, typing = true).items())
    }

    @Test
    fun `the grid opens the tool row, not the panel, when the tools are grouped`() {
        assertFalse(ToolbarState().gridOpensPanel)
    }

    @Test
    fun `changing the setting starts from the collapsed bar, keeping the same setting keeps the row`() {
        val row = ToolbarState().tapGrid()
        assertTrue(row.withGrouped(true).expanded)
        val off = row.withGrouped(false)
        assertFalse(off.expanded)
        assertFalse(off.withGrouped(true).expanded)
    }

    @Test
    fun `Fix and style is left out in password fields`() {
        val row = ToolbarState().tapGrid().items(pins, aiVisible = false)
        assertFalse(BarItem.Pin(Tool.STYLE) in row)
        assertEquals(pins.drop(1).map { BarItem.Pin(it) }, row.filterIsInstance<BarItem.Pin>())
        val off = ToolbarState(grouped = false).items(pins, aiVisible = false)
        assertFalse(BarItem.Pin(Tool.STYLE) in off)
    }

    @Test
    fun `Translate is left out in password fields too`() {
        val withTranslate = listOf(Tool.TRANSLATE, Tool.LANGUAGE)
        val row = ToolbarState().tapGrid().items(withTranslate, aiVisible = false)
        assertEquals(listOf(BarItem.Pin(Tool.LANGUAGE)), row.filterIsInstance<BarItem.Pin>())
        val shown = ToolbarState().tapGrid().items(withTranslate, aiVisible = true)
        assertTrue(BarItem.Pin(Tool.TRANSLATE) in shown)
    }

    @Test
    fun `the default row shows Fix & style, Translate, Fix errors, Punctuation, Clipboard and More (#289, #463)`() {
        val row = ToolbarState().tapGrid().items(Tools.DEFAULT_PINNED, aiVisible = true)
        assertEquals(
            listOf(
                BarItem.Close, BarItem.Pin(Tool.STYLE), BarItem.Pin(Tool.TRANSLATE), BarItem.Pin(Tool.FIX_ERRORS),
                BarItem.Pin(Tool.PUNCTUATION), BarItem.Pin(Tool.CLIPBOARD), BarItem.More, BarItem.Fill, BarItem.Hide,
            ),
            row,
        )
        // In a password field the AI tools all leave: X, Clipboard, More and Hide are left.
        assertEquals(
            listOf(BarItem.Close, BarItem.Pin(Tool.CLIPBOARD), BarItem.More, BarItem.Fill, BarItem.Hide),
            ToolbarState().tapGrid().items(Tools.DEFAULT_PINNED, aiVisible = false),
        )
    }

    @Test
    fun `a one-tap tool's notice takes the clipboard chip's place, or the row's free space`() {
        assertEquals(
            listOf(BarItem.Notice, BarItem.Emoji, BarItem.Grid, BarItem.Hide),
            ToolbarState(notice = true).items(),
        )
        assertEquals(
            listOf(BarItem.Close) + pinItems + listOf(BarItem.More, BarItem.Notice, BarItem.Hide),
            ToolbarState(notice = true).tapGrid().items(),
        )
        assertEquals(
            listOf(BarItem.Grid) + pinItems + listOf(BarItem.Notice, BarItem.Emoji, BarItem.Hide),
            ToolbarState(grouped = false, notice = true).items(),
        )
        // While a word is typed, the notice shares the row with the suggestions: its Undo stays.
        assertEquals(
            listOf(BarItem.Notice, BarItem.Suggestions, BarItem.Grid),
            ToolbarState(typing = true, notice = true).items(),
        )
        assertEquals(
            listOf(BarItem.Notice, BarItem.Suggestions),
            ToolbarState(grouped = false, typing = true, notice = true).items(),
        )
        assertEquals(listOf(BarItem.Suggestions, BarItem.Grid), ToolbarState(typing = true).items())
        // The notice stays when the row closes, and goes when it is taken away.
        val shown = ToolbarState().tapGrid().withNotice(true)
        assertTrue(BarItem.Notice in shown.collapse().items())
        assertEquals(ToolbarState().items(), shown.collapse().withNotice(false).items())
    }

    @Test
    fun `the text check's chip follows the clipboard chip or the notice, but not while typing or on the tool row (#126)`() {
        val check = ToolbarState(check = true)
        assertEquals(listOf(BarItem.Clip, BarItem.Check, BarItem.Emoji, BarItem.Grid, BarItem.Hide), check.items())
        assertEquals(
            listOf(BarItem.Notice, BarItem.Check, BarItem.Emoji, BarItem.Grid, BarItem.Hide),
            check.withNotice(true).items(),
        )
        assertEquals(
            listOf(BarItem.Grid) + pinItems + listOf(BarItem.Clip, BarItem.Check, BarItem.Emoji, BarItem.Hide),
            ToolbarState(grouped = false, check = true).items(),
        )
        // A word being typed has the row for its suggestions; the tool row has no room for it.
        assertFalse(BarItem.Check in check.withTyping(true).items())
        assertFalse(BarItem.Check in ToolbarState(grouped = false, typing = true, check = true).items())
        assertFalse(BarItem.Check in check.tapGrid().items())
        // It comes back when the row closes, and goes when it is taken away.
        assertTrue(BarItem.Check in check.tapGrid().collapse().items())
        assertEquals(ToolbarState().items(), check.withCheck(false).items())
    }

    @Test
    fun `an empty bar of pins still has X, More and Hide`() {
        assertEquals(
            listOf(BarItem.Close, BarItem.More, BarItem.Fill, BarItem.Hide),
            ToolbarState().tapGrid().items(emptyList(), aiVisible = true),
        )
    }
}
