package com.github.dm17ryk.smartaikeyboard.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Key labels and the system font size (#266): how far they follow it, and how they and the corner hints keep apart. */
class LegendFitTest {

    @Test
    fun `labels follow the font size up to the largest common one`() {
        assertEquals(0.85f, LegendFit.fontScale(0.85f), 0f)
        assertEquals(1f, LegendFit.fontScale(1f), 0f)
        assertEquals(1.3f, LegendFit.fontScale(1.3f), 0f)
        assertEquals(LegendFit.MAX_FONT_SCALE, LegendFit.fontScale(2f), 0f)
    }

    @Test
    fun `hints shrink with a small font but never grow`() {
        assertEquals(0.85f, LegendFit.hintScale(0.85f), 0f)
        assertEquals(1f, LegendFit.hintScale(1.3f), 0f)
        assertEquals(1f, LegendFit.hintScale(2f), 0f)
    }

    @Test
    fun `labels never get smaller than with the normal font size`() {
        assertEquals(1f, LegendFit.labelFloor(0.85f), 0f)
        assertEquals(1f, LegendFit.labelFloor(1f), 0f)
        assertEquals(1f / 1.3f, LegendFit.labelFloor(1.3f), 1e-6f)
        assertEquals(1f / LegendFit.MAX_FONT_SCALE, LegendFit.labelFloor(2f), 1e-6f)
    }

    // A key 100 px wide and 100 px tall, the label centred on (50, 50); the hint anchored top right at
    // (90, 10), its letters 10 px wide and 30 px down from there at full size: from 80 to 90, 10 to 40.

    private fun key(right: Float, top: Float, hintLeft: Float = 10f, hintBottom: Float = 30f) = KeyFit(
        centerX = 50f, centerY = 50f, letters = listOf(KeyFit.Letters(right, top)),
        anchorX = 90f, hintLeft = hintLeft, anchorY = 10f, hintBottom = hintBottom,
    )

    @Test
    fun `a label clear of the hint keeps its size and so does the hint`() {
        // Letters to 70: left of the hint.
        assertEquals(1f, key(right = 20f, top = -20f).labelShare(), 0f)
        assertEquals(1f, key(right = 20f, top = -20f).hintShare(1f), 0f)
        // Letters as wide as the key, but their top (at 45) under the hint's bottom (40).
        assertEquals(1f, key(right = 45f, top = -5f).labelShare(), 0f)
    }

    @Test
    fun `a label reaching the hint keeps the share beside it or under it, whichever is more`() {
        // Letters to 90 and up to 10: beside the hint at 30 / 40, under it at 10 / 40.
        assertEquals(0.75f, key(right = 40f, top = -40f).labelShare(), 1e-6f)
        // A deeper hint, down to 46, and a narrower label: beside at 30 / 60, under at 4 / 40.
        assertEquals(0.5f, key(right = 60f, top = -40f, hintBottom = 36f).labelShare(), 1e-6f)
    }

    @Test
    fun `the page takes the smallest share of its keys but not below the floor`() {
        val keys = listOf(key(right = 20f, top = -20f), key(right = 40f, top = -40f))
        // The second key allows 0.75 beside its full hint; with its hint at half size, 35 / 40.
        assertEquals(0.75f, LegendFit.pageShare(keys, floor = 0.5f), 1e-6f)
        assertEquals(1f / 1.3f, LegendFit.pageShare(keys, floor = 1f / 1.3f), 1e-6f)
        assertEquals(1f, LegendFit.pageShare(emptyList(), floor = 0.5f), 0f)
    }

    @Test
    fun `the labels go below the floor only when even a half-size hint leaves too little room`() {
        // Beside its half-size hint (from 85) this key's label keeps 35 / 60; under it (down to 28), 22 / 40.
        val tight = key(right = 60f, top = -40f, hintBottom = 36f)
        assertEquals(35f / 60f, tight.labelShare(LegendFit.MIN_HINT_SHARE), 1e-6f)
        assertEquals(35f / 60f, LegendFit.pageShare(listOf(key(right = 20f, top = -20f), tight), floor = 1f / 1.3f), 1e-6f)
        // Below the floor anyway, the page keeps the share the full-size hints allow.
        assertEquals(0.5f, LegendFit.pageShare(listOf(tight), floor = 0.4f), 1e-6f)
    }

    @Test
    fun `a hint the label still reaches shrinks into its corner`() {
        // The label at full size reaches 85: the hint keeps 5 of its 10 px beside it; over it, its
        // bottom must stay above the letters' top (at 20): 10 of its 30 px. Beside keeps more.
        assertEquals(0.5f, key(right = 35f, top = -30f).hintShare(1f), 1e-6f)
        // The label at 0.8 of its size reaches 86 and up to 26: beside at 4 / 10, over at 16 / 30.
        assertEquals(16f / 30f, key(right = 45f, top = -30f).hintShare(0.8f), 1e-6f)
    }

    @Test
    fun `a hint never shrinks below the smallest share`() {
        assertEquals(LegendFit.MIN_HINT_SHARE, key(right = 45f, top = -45f).hintShare(1f), 0f)
    }

    @Test
    fun `the gap is kept between label and hint`() {
        // Letters to 79, the hint from 80: clear, but not by the 2 px gap.
        val tight = key(right = 29f, top = -40f).copy(gap = 2f)
        assertEquals(1f, key(right = 29f, top = -40f).labelShare(), 0f)
        assertEquals(28f / 29f, tight.labelShare(), 1e-6f)
    }

    @Test
    fun `a key without a hint keeps its label and has no hint to shrink`() {
        val plain = KeyFit(centerX = 50f, centerY = 50f, letters = listOf(KeyFit.Letters(45f, -45f)), anchorX = null)
        assertEquals(1f, plain.labelShare(), 0f)
        assertEquals(1f, plain.hintShare(1f), 0f)
    }
}
