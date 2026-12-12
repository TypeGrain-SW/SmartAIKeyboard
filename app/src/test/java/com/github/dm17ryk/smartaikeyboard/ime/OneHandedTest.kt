package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneHandedTest {

    @Test
    fun `nothing or something unknown saved is off`() {
        assertEquals(OneHandedMode.OFF, OneHanded.parse(null))
        assertEquals(OneHandedMode.OFF, OneHanded.parse(""))
        assertEquals(OneHandedMode.OFF, OneHanded.parse("MIDDLE"))
    }

    @Test
    fun `format and parse round-trip`() {
        for (mode in OneHandedMode.entries) assertEquals(mode, OneHanded.parse(OneHanded.format(mode)))
    }

    @Test
    fun `the saved side is left or right, never off`() {
        assertEquals(OneHandedMode.LEFT, OneHanded.parseSide("LEFT"))
        assertEquals(OneHanded.DEFAULT_SIDE, OneHanded.parseSide("OFF"))
        assertEquals(OneHanded.DEFAULT_SIDE, OneHanded.parseSide(null))
    }

    @Test
    fun `the tool turns on to the last side and turns off`() {
        assertEquals(OneHandedMode.LEFT, OneHanded.toggle(OneHandedMode.OFF, OneHandedMode.LEFT))
        assertEquals(OneHandedMode.RIGHT, OneHanded.toggle(OneHandedMode.OFF, OneHandedMode.RIGHT))
        assertEquals(OneHanded.DEFAULT_SIDE, OneHanded.toggle(OneHandedMode.OFF, OneHandedMode.OFF))
        assertEquals(OneHandedMode.OFF, OneHanded.toggle(OneHandedMode.LEFT, OneHandedMode.LEFT))
        assertEquals(OneHandedMode.OFF, OneHanded.toggle(OneHandedMode.RIGHT, OneHandedMode.LEFT))
    }

    @Test
    fun `swap moves to the other side and leaves off alone`() {
        assertEquals(OneHandedMode.RIGHT, OneHanded.swap(OneHandedMode.LEFT))
        assertEquals(OneHandedMode.LEFT, OneHanded.swap(OneHandedMode.RIGHT))
        assertEquals(OneHandedMode.OFF, OneHanded.swap(OneHandedMode.OFF))
    }

    @Test
    fun `off keeps the full width and no strip`() {
        val split = OneHanded.split(OneHandedMode.OFF, 1080, 3f)
        assertEquals(1080, split.keysPx)
        assertEquals(0, split.stripPx)
        assertEquals("off rates letters against the whole screen, as before", 0, split.keysWidthPx)
        assertEquals(1f, split.bottomKeyScale, 0f)
    }

    @Test
    fun `off, a row wider than the keys may be puts them in the middle (#264)`() {
        // A turned tablet: a 2536 px row, keys at most 1620 px wide.
        val split = OneHanded.split(OneHandedMode.OFF, 2536, 2f, maxKeysPx = 1620)
        assertEquals(1620, split.keysPx)
        assertEquals(0, split.stripPx)
        assertEquals("the room beside the keys, half on each side", 2536 - 1620, split.sparePx)
        assertEquals("letters are rated against the narrower keys", 1620, split.keysWidthPx)
        assertEquals("810 dp: wider than a phone, the bottom keys keep their size", 1f, split.bottomKeyScale, 0f)
        // A row the keys fit in is laid out as before.
        val upright = OneHanded.split(OneHandedMode.OFF, 1080, 3f, maxKeysPx = 2430)
        assertEquals(OneHanded.split(OneHandedMode.OFF, 1080, 3f), upright)
        assertEquals(0, upright.sparePx)
    }

    @Test
    fun `one-handed keys stay within the cap too, docked to their side (#264)`() {
        // The cap is wider than one-handed keys on every screen at the default look: nothing changes.
        assertEquals(OneHanded.split(OneHandedMode.RIGHT, 2536, 2f), OneHanded.split(OneHandedMode.RIGHT, 2536, 2f, maxKeysPx = 1620))
        // A cap narrower than one thumb's reach narrows the keys; the strip stays next to them at its
        // widest (#268), and the rest is spare room past it.
        val split = OneHanded.split(OneHandedMode.LEFT, 2536, 2f, maxKeysPx = 600)
        assertEquals(600, split.keysPx)
        assertEquals(OneHanded.MAX_STRIP_DP * 2, split.stripPx)
        assertEquals(2536 - 600 - OneHanded.MAX_STRIP_DP * 2, split.sparePx)
    }

    @Test
    fun `the strip is never wider than its widest, so its buttons stay next to the keys (#268)`() {
        // A large tablet turned sideways (1268 dp row at 2 px per dp), a small one (948 dp) and a large
        // phone (879 dp at 3): the strip used to take all the keys left, up to 848 dp, its buttons in its
        // middle far from the keys.
        for ((width, density) in listOf(2536 to 2f, 1896 to 2f, 2637 to 3f)) {
            for (side in listOf(OneHandedMode.LEFT, OneHandedMode.RIGHT)) {
                val split = OneHanded.split(side, width, density)
                val case = "$side, $width px at $density"
                assertEquals(case, (OneHanded.MAX_KEYS_DP * density).toInt(), split.keysPx)
                assertEquals(case, (OneHanded.MAX_STRIP_DP * density).toInt(), split.stripPx)
                assertEquals(case, width - split.keysPx - split.stripPx, split.sparePx)
                assertEquals("$case: letters are rated against the keys", split.keysPx, split.keysWidthPx)
            }
        }
        // Wide enough for both buttons with room round them, a strip a thumb can still cross.
        assertTrue(OneHanded.MAX_STRIP_DP >= 2 * OneHanded.MIN_STRIP_DP - 1)
        assertTrue(OneHanded.MAX_STRIP_DP < OneHanded.MAX_KEYS_DP / 4)
    }

    @Test
    fun `a phone held upright keeps its strip as it was, nothing spare (#268)`() {
        // 411 dp less the 12 dp padding, at 3 px per dp: 20% is 80 dp, under the strip's widest.
        val split = OneHanded.split(OneHandedMode.RIGHT, 399 * 3, 3f)
        // 1197 px: the keys keep 958 (80%), the strip 239.
        assertEquals(958, split.keysPx)
        assertEquals(239, split.stripPx)
        assertTrue(split.stripPx < OneHanded.MAX_STRIP_DP * 3)
        assertEquals(0, split.sparePx)
        // A small tablet held upright (588 dp row): the keys keep their cap, the strip its widest.
        val tablet = OneHanded.split(OneHandedMode.LEFT, 588 * 2, 2f)
        assertEquals(OneHanded.MAX_KEYS_DP * 2, tablet.keysPx)
        assertEquals(OneHanded.MAX_STRIP_DP * 2, tablet.stripPx)
        assertEquals((588 - OneHanded.MAX_KEYS_DP - OneHanded.MAX_STRIP_DP) * 2, tablet.sparePx)
    }

    @Test
    fun `an upright phone keeps 80 percent for the keys`() {
        // 360 dp at 3 px per dp.
        val right = OneHanded.split(OneHandedMode.RIGHT, 1080, 3f)
        assertEquals(864, right.keysPx)
        assertEquals(216, right.stripPx)
        assertEquals("letters are rated against the keys' own share", right.keysPx, right.keysWidthPx)
        assertEquals(0.8f, right.bottomKeyScale, 0.001f)
        assertTrue("keys on the right put the strip first", right.stripFirst)

        val left = OneHanded.split(OneHandedMode.LEFT, 1080, 3f)
        assertEquals(right.keysPx, left.keysPx)
        assertFalse(left.stripFirst)
    }

    @Test
    fun `keys, strip and the spare room past it always fill the width exactly`() {
        for (width in listOf(721, 1080, 1439, 2400, 3520)) {
            for (side in listOf(OneHandedMode.LEFT, OneHandedMode.RIGHT)) {
                val split = OneHanded.split(side, width, 2.75f)
                assertEquals(width, split.keysPx + split.stripPx + split.sparePx)
                assertTrue("$width: never a negative share", split.keysPx > 0 && split.stripPx > 0 && split.sparePx >= 0)
            }
        }
    }

    @Test
    fun `a narrow screen keeps a strip wide enough to hit`() {
        // 200 dp: 20% would be 40 dp.
        val split = OneHanded.split(OneHandedMode.LEFT, 200, 1f)
        assertEquals(OneHanded.MIN_STRIP_DP, split.stripPx)
        assertEquals(152, split.keysPx)
    }

    @Test
    fun `a wide screen caps the keys so one thumb still reaches across`() {
        // Landscape, 800 dp at 3 px per dp.
        val split = OneHanded.split(OneHandedMode.RIGHT, 2400, 3f)
        assertEquals(OneHanded.MAX_KEYS_DP * 3, split.keysPx)
        assertEquals(1f, split.bottomKeyScale, 0f)
    }

    @Test
    fun `a tablet in landscape keeps the key cap, the strip next to the keys, the rest spare`() {
        // 1280 dp at 2 px per dp: the keys keep the cap, the strip its widest (#268), the rest is spare.
        val split = OneHanded.split(OneHandedMode.RIGHT, 2560, 2f)
        assertEquals(OneHanded.MAX_KEYS_DP * 2, split.keysPx)
        assertEquals(OneHanded.MAX_STRIP_DP * 2, split.stripPx)
        assertEquals(2560 - (OneHanded.MAX_KEYS_DP + OneHanded.MAX_STRIP_DP) * 2, split.sparePx)
        assertEquals(1f, split.bottomKeyScale, 0f)

        // The same tablet less some row padding (2536 px): still capped.
        val padded = OneHanded.split(OneHandedMode.LEFT, 2536, 2f)
        assertEquals(OneHanded.MAX_KEYS_DP * 2, padded.keysPx)
        assertEquals(2536, padded.keysPx + padded.stripPx + padded.sparePx)
    }

    @Test
    fun `a row just wider than twice the cap keeps the key cap`() {
        // 841 dp at 1 px per dp: half would leave 421 dp of keys.
        val split = OneHanded.split(OneHandedMode.LEFT, 841, 1f)
        assertEquals(OneHanded.MAX_KEYS_DP, split.keysPx)
        assertEquals(OneHanded.MAX_STRIP_DP, split.stripPx)
        assertEquals(841 - OneHanded.MAX_KEYS_DP - OneHanded.MAX_STRIP_DP, split.sparePx)

        // A large phone in landscape, 915 dp at 3 px per dp.
        val phone = OneHanded.split(OneHandedMode.RIGHT, 2745, 3f)
        assertTrue(phone.keysPx <= OneHanded.MAX_KEYS_DP * 3)
        assertEquals(OneHanded.MAX_KEYS_DP * 3, phone.keysPx)
    }

    @Test
    fun `on a row narrower than twice the minimum strip, the strip takes half`() {
        // 60 dp: the 48 dp minimum would leave 12 dp of keys.
        val split = OneHanded.split(OneHandedMode.RIGHT, 60, 1f)
        assertEquals(30, split.stripPx)
        assertEquals(30, split.keysPx)
    }

    @Test
    fun `a row too narrow to split is laid out as off, consistently`() {
        val split = OneHanded.split(OneHandedMode.LEFT, 1, 1f)
        assertEquals(1, split.keysPx)
        assertEquals(0, split.stripPx)
        assertEquals(0, split.keysWidthPx)
        assertEquals(1f, split.bottomKeyScale, 0f)
        assertEquals(OneHanded.split(OneHandedMode.OFF, 1, 1f), split)
    }

    @Test
    fun `the narrowest row that splits keeps a strip`() {
        val split = OneHanded.split(OneHandedMode.RIGHT, OneHanded.MIN_SPLIT_PX, 1f)
        assertEquals(1, split.stripPx)
        assertEquals(1, split.keysPx)
        assertEquals(split.keysPx, split.keysWidthPx)
    }

    @Test
    fun `no width gives no strip`() {
        val split = OneHanded.split(OneHandedMode.LEFT, 0, 3f)
        assertEquals(0, split.keysPx)
        assertEquals(0, split.stripPx)
    }
}
