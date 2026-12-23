package com.github.dm17ryk.smartaikeyboard.screenshots

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dropbox.differ.Color
import com.dropbox.differ.Image
import com.dropbox.differ.ImageComparator
import com.dropbox.differ.Mask
import java.awt.image.BufferedImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The exact comparison of the screenshot tests (#681): a changed pixel or two fails the check. */
@RunWith(AndroidJUnit4::class)
class ExactCompareTest {
    private class Pic(val img: BufferedImage) : Image {
        override val width get() = img.width
        override val height get() = img.height
        override fun getPixel(x: Int, y: Int): Color {
            val p = img.getRGB(x, y)
            return Color(((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f, ((p shr 24) and 255) / 255f)
        }
    }

    /** A picture made here, of any size: stripes and a gradient, with blue at 200, never at 0 or 255. */
    private fun picture(width: Int = 120, height: Int = 200): BufferedImage {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) for (x in 0 until width) {
            val r = (x * 255 / maxOf(1, width - 1)) and 255
            val g = if ((y / 10) % 2 == 0) 40 else 90
            img.setRGB(x, y, (255 shl 24) or (r shl 16) or (g shl 8) or 200)
        }
        return img
    }

    /** [src] with the square of [box] pixels at ([x0], [y0]) set to another colour. */
    private fun changed(src: BufferedImage, box: Int, x0: Int, y0: Int): BufferedImage {
        val img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until src.height) for (x in 0 until src.width) img.setRGB(x, y, src.getRGB(x, y))
        for (y in y0 until y0 + box) for (x in x0 until x0 + box) {
            img.setRGB(x, y, 0xFF20307F.toInt()) // blue 127: the picture's blue is 200 everywhere
        }
        return img
    }

    private fun compare(a: BufferedImage, b: BufferedImage, mask: Mask? = null) = compareExactly(Pic(a), Pic(b), mask)

    /** What the check does with a result: [screenshotOptions] validates with a threshold of zero. */
    private fun passes(result: ImageComparator.ComparisonResult) =
        screenshotOptions.compareOptions.resultValidator(result)

    @Test
    fun `the same picture passes`() {
        val exact = compare(picture(), picture())
        assertEquals(0, exact.result.pixelDifferences)
        assertNull(exact.line)
        assertTrue(passes(exact.result))
    }

    @Test
    fun `one pixel that differs fails`() {
        val exact = compare(picture(), changed(picture(), 1, 50, 100))
        assertEquals(1, exact.result.pixelDifferences)
        assertFalse(passes(exact.result))
        assertTrue(exact.line!!.startsWith("1 px differ in a 1x1 box"))
    }

    @Test
    fun `a small key sized change fails and the box is named`() {
        val base = picture()
        val exact = compare(base, changed(base, 6, base.width - 20, base.height - 20))
        assertEquals(36, exact.result.pixelDifferences)
        assertFalse("a 6x6 change must fail", passes(exact.result))
        assertEquals(
            "36 px differ in a 6x6 box at the bottom right (x 100..105, y 180..185 of 120x200)",
            exact.line,
        )
    }

    @Test
    fun `a larger new picture fails and says the sizes`() {
        val exact = compare(picture(120, 220), picture(120, 200))
        assertFalse(passes(exact.result))
        assertEquals("size 120x220 vs 120x200", exact.line)
        assertEquals(120 * 220, exact.result.pixelDifferences)
    }

    @Test
    fun `a smaller new picture fails and says the sizes`() {
        val exact = compare(picture(100, 200), picture(120, 200))
        assertFalse(passes(exact.result))
        assertEquals("size 100x200 vs 120x200", exact.line)
    }

    @Test
    fun `the difference mask is filled where the pixels differ`() {
        val base = picture()
        val mask = Mask(base.width, base.height)
        compare(base, changed(base, 3, 10, 20), mask)
        assertEquals(1f, mask.getValue(10, 20), 0f)
        assertEquals(1f, mask.getValue(12, 22), 0f)
        assertEquals(0f, mask.getValue(13, 22), 0f)
        assertEquals(9, mask.count)
    }

    @Test
    fun `no difference gives no box`() {
        assertNull(findPixelBox(10, 10) { _, _ -> false })
    }

    @Test
    fun `places are named by thirds`() {
        fun place(x: Int, y: Int) = findPixelBox(90, 90) { px, py -> px == x && py == y }!!.place
        assertEquals("top left", place(5, 5))
        assertEquals("center", place(45, 45))
        assertEquals("left", place(5, 45))
        assertEquals("bottom", place(45, 85))
        assertNotNull(findPixelBox(2, 2) { _, _ -> true })
    }

    @Test
    fun `the console line of the build script starts with the comparator's mark`() {
        // A Gradle test runs in the app module's directory.
        val script = java.io.File("build.gradle.kts").readText()
        assertTrue("build.gradle.kts must filter on \"${ExactImageComparator.DIFF_MARK}\"", script.contains("\"${ExactImageComparator.DIFF_MARK}\""))
    }
}
