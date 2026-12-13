package com.github.dm17ryk.smartaikeyboard.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** A settings page's side padding (#270): the phone's on a phone, a centred, capped column on a tablet. */
class PageSidePaddingTest {

    @Test
    fun `without a limit the page keeps the phone's sides`() {
        assertEquals(16, pageSidePadding(width = 411, maxContent = 0, minSide = 16))
        assertEquals(16, pageSidePadding(width = 1280, maxContent = 0, minSide = 16))
    }

    @Test
    fun `a page narrower than the limit keeps the phone's sides`() {
        assertEquals(16, pageSidePadding(width = 600, maxContent = 680, minSide = 16))
        // Exactly the limit and its sides: nothing to add.
        assertEquals(16, pageSidePadding(width = 712, maxContent = 680, minSide = 16))
    }

    @Test
    fun `a wider page centres its content at the limit`() {
        assertEquals(60, pageSidePadding(width = 800, maxContent = 680, minSide = 16))
        assertEquals(300, pageSidePadding(width = 1280, maxContent = 680, minSide = 16))
        // The content is the limit wide, give or take the odd pixel of an odd width.
        val side = pageSidePadding(width = 1281, maxContent = 680, minSide = 16)
        assertEquals(680, 1281 - 2 * side - 1)
    }
}
