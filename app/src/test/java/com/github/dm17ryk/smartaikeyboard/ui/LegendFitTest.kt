package com.github.dm17ryk.smartaikeyboard.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun `a label goes up only as far as the hint over its letters leaves room (#669)`() {
        // Letters to 95, their top at 45, the hint's foot at 40: 5 px.
        assertEquals(5f, key(right = 45f, top = -5f).liftRoom(1f), 1e-6f)
        // At half size they end at 72.5, left of the hint: nothing over them.
        assertEquals(Float.MAX_VALUE, key(right = 45f, top = -5f).liftRoom(0.5f), 0f)
        // Letters to 70: left of the hint.
        assertEquals(Float.MAX_VALUE, key(right = 20f, top = -20f).liftRoom(1f), 0f)
        // Letters already up at the hint, which shrinks to half beside them (foot at 25): none.
        assertEquals(0f, key(right = 40f, top = -40f).liftRoom(1f), 0f)
        // No hint at all.
        assertEquals(Float.MAX_VALUE, KeyFit(50f, 50f, listOf(KeyFit.Letters(45f, -5f)), anchorX = null).liftRoom(1f), 0f)
    }

    @Test
    fun `a capital beside its hint is not stopped by it, however near (#669)`() {
        // The hint's letters from 80 to 90, 10 to 40; a 3 px gap (1 dp at density 3).
        val hint = KeyFit.Ink(80f, 10f, 90f, 40f)
        // Under the hint, its top at 48: up 5 px, to 3 px under the hint's foot.
        assertEquals(5f, KeyFit.roomUnderHint(KeyFit.Ink(60f, 48f, 85f, 70f), hint, 3f)!!, 1e-6f)
        // Under it and nearer than the gap already: negative, so it does not go up.
        assertEquals(-1f, KeyFit.roomUnderHint(KeyFit.Ink(60f, 42f, 85f, 70f), hint, 3f)!!, 1e-6f)
        // Beside it, 1.5 px left of it and its top above the hint's foot (the fit and the views a pixel or so
        // apart): going up does not bring it nearer, so it does not stop the page's capitals. Counting the gap
        // across as well, as b62304b3 did, made this -21 px and every capital of the page lost its room.
        assertEquals(null, KeyFit.roomUnderHint(KeyFit.Ink(60f, 22f, 78.5f, 70f), hint, 3f))
        // Exactly at the hint's left edge: beside, too.
        assertEquals(null, KeyFit.roomUnderHint(KeyFit.Ink(60f, 22f, 80f, 70f), hint, 3f))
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
    fun `a key whose hint shrinks less leaves its label less room`() {
        // The large keys layout (#387) keeps its corner digits readable: the hint stops at 0.75 of its size.
        val tight = key(right = 60f, top = -40f, hintBottom = 36f).copy(minHintShare = 0.75f)
        // Beside the hint at 0.75 (from 82.5): 32.5 / 60; under it (down to 37): 13 / 40.
        assertEquals(32.5f / 60f, LegendFit.pageShare(listOf(tight), floor = 1f), 1e-6f)
        assertEquals(0.75f, tight.hintShare(1f), 0f)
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
    fun `a large key's label gives way to its hint's readable least size (#768)`() {
        // Letters to 90 at full size; beside the hint at h of its size the label keeps (40 - 10 h) / 40.
        val key = key(right = 40f, top = -40f)
        assertEquals(0.875f, key.labelRoom(), 1e-6f)
        // The hint kept at 0.8 at least: the label gives way to 32 / 40, and the hint keeps its 0.8 beside it.
        val floored = key.copy(hintFloor = 0.8f)
        assertEquals(0.8f, floored.labelRoom(), 1e-4f)
        assertEquals(0.8f, LegendFit.pageShare(listOf(floored), floor = 1f), 1e-4f)
        assertEquals(0.8f, floored.hintShare(0.8f), 1e-4f)
        // A least size that grows with the label (as tall as it here): (40 - 10 s) / 40 = s at 0.8.
        assertEquals(0.8f, key.copy(minHintPerLabel = 1f).labelRoom(), 1e-4f)
        // A hint with room keeps its size, and so does its label.
        val roomy = key(right = 20f, top = -20f).copy(hintFloor = 0.8f, minHintPerLabel = 1f)
        assertEquals(1f, roomy.labelRoom(), 0f)
        assertEquals(1f, roomy.hintShare(1f), 0f)
    }

    @Test
    fun `a large key's label gives way to its hint only down to its floor, then the hint gives way (#768)`() {
        // As above, but the label at no less than 0.85: there the hint has 6 of its 10 px beside the letters.
        val key = key(right = 40f, top = -40f).copy(hintFloor = 0.8f, letterFloor = 0.85f)
        assertEquals(0.85f, key.labelRoom(), 1e-6f)
        assertEquals(0.6f, key.hintShare(0.85f), 1e-4f)
        // Never under its least share all the same: the label keeps what the half-size hint leaves (0.875) at most.
        val tight = key.copy(letterFloor = 0.95f)
        assertEquals(0.875f, tight.labelRoom(), 1e-6f)
        assertEquals(LegendFit.MIN_HINT_SHARE, tight.hintShare(0.875f), 1e-4f)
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
    fun `labels never grow out of their keys, even above the floor (#386)`() {
        // A big keyboard with a large Letter size: one key's label fits only at 0.6 of its size.
        val keys = listOf(key(right = 20f, top = -20f), key(right = 20f, top = -20f).copy(boxShare = 0.6f))
        assertEquals(0.6f, LegendFit.pageShare(keys, floor = 1f), 1e-6f)
        assertEquals(0.6f, LegendFit.pageShare(keys, floor = 1f / 1.3f), 1e-6f)
        // A label with room in its key keeps the share the hints allow.
        val roomy = listOf(key(right = 40f, top = -40f).copy(boxShare = 2f))
        assertEquals(0.75f, LegendFit.pageShare(roomy, floor = 0.5f), 1e-6f)
    }

    @Test
    fun `a label's box share is what its widest and tallest form leave in the key`() {
        // A key 40 x 60 px; forms 50 px wide (30 px tall) and 30 px wide (75 px tall).
        assertEquals(0.8f, KeyFit.boxShare(40f, 60f, listOf(50f to 30f, 30f to 75f)), 1e-6f)
        assertEquals(40f / 32f, KeyFit.boxShare(40f, 60f, listOf(32f to 30f)), 1e-6f)
        // Nothing measured (no text): no limit.
        assertEquals(Float.MAX_VALUE, KeyFit.boxShare(40f, 60f, emptyList()), 0f)
        assertEquals(Float.MAX_VALUE, KeyFit.boxShare(40f, 60f, listOf(0f to 0f)), 0f)
    }

    @Test
    fun `a key without a hint keeps its label and has no hint to shrink`() {
        val plain = KeyFit(centerX = 50f, centerY = 50f, letters = listOf(KeyFit.Letters(45f, -45f)), anchorX = null)
        assertEquals(1f, plain.labelShare(), 0f)
        assertEquals(1f, plain.hintShare(1f), 0f)
    }

    // A round typewriter face (#598): a circle of radius 50 px; a pill 160 x 100 px with round ends.
    private val round = RoundFace(halfW = 50f, halfH = 50f, radius = 50f)
    private val pill = RoundFace(halfW = 80f, halfH = 50f, radius = 50f)

    @Test
    fun `a round face holds what lies inside its circle, the gap in from its edge`() {
        assertTrue(round.holds(0f, 0f, gap = 0f))
        assertTrue(round.holds(30f, 40f, gap = 0f))
        // Inside the face's box, but out in its corner, off the circle.
        assertFalse(round.holds(40f, 40f, gap = 0f))
        // On the circle, but not the gap in from it.
        assertFalse(round.holds(30f, 40f, gap = 2f))
        // A label outlined for the rim may reach past the face, onto the rim's inner edge.
        assertTrue(round.holds(31f, 40f, gap = -1f))
        assertFalse(round.holds(32f, 40f, gap = -1f))
        // A pill is straight along its middle, round at its ends.
        assertTrue(pill.holds(75f, 0f, gap = 0f))
        assertTrue(pill.holds(30f, 49f, gap = 0f))
        assertFalse(pill.holds(75f, 45f, gap = 0f))
    }

    @Test
    fun `a label on a round face keeps its letters' corners inside the circle`() {
        // Letters 30 x 40 px round the centre: their corners 25 px out, half the radius, so twice the size fits.
        val box = KeyFit.Ink(left = -15f, top = -20f, right = 15f, bottom = 20f)
        assertEquals(2f, KeyFit.faceShare(round, listOf(box), dx = 0f, dy = 0f, gap = 0f), 1e-3f)
        // 5 px clear of the edge: corners at 45 px.
        assertEquals(1.8f, KeyFit.faceShare(round, listOf(box), dx = 0f, dy = 0f, gap = 5f), 1e-3f)
        // A capital drawn lower: its bottom corners reach the edge first.
        val low = KeyFit.Ink(left = -15f, top = -10f, right = 15f, bottom = 30f)
        val share = KeyFit.faceShare(round, listOf(box, low), dx = 0f, dy = 0f, gap = 0f)
        assertEquals(50f, kotlin.math.hypot(15f * share, 30f * share), 1e-2f)
        // A label drawn below the face's centre has less room under it.
        assertTrue(KeyFit.faceShare(round, listOf(box), dx = 0f, dy = 10f, gap = 0f) < 2f)
    }

    @Test
    fun `a label off the face or with nothing to fit is not held to it`() {
        val box = KeyFit.Ink(left = -15f, top = -20f, right = 15f, bottom = 20f)
        assertEquals(Float.MAX_VALUE, KeyFit.faceShare(round, emptyList(), dx = 0f, dy = 0f, gap = 0f), 0f)
        assertEquals(Float.MAX_VALUE, KeyFit.faceShare(round, listOf(box), dx = 60f, dy = 0f, gap = 0f), 0f)
    }

    @Test
    fun `a page of round keys gets smaller labels only while Shift shows their capitals`() {
        // Small letters fit the face at full size, their capitals at 0.7 of it.
        val keys = listOf(key(right = 20f, top = -20f).copy(boxShare = 1.2f, shiftedBoxShare = 0.7f))
        assertEquals(1f, LegendFit.pageShare(keys, floor = 0.5f), 0f)
        assertEquals(0.7f, LegendFit.pageShare(keys, floor = 0.5f, shifted = true), 1e-6f)
        // A key that is not round takes the same share either way.
        assertEquals(key(right = 20f, top = -20f).boxShare, key(right = 20f, top = -20f).shiftedBoxShare, 0f)
    }
}
