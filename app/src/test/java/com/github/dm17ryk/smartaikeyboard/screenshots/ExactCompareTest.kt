package com.github.dm17ryk.smartaikeyboard.screenshots

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dropbox.differ.Color
import com.dropbox.differ.Image
import com.dropbox.differ.ImageComparator
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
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

    private fun golden(): BufferedImage {
        val file = File("src/test/screenshots/keyboard/letters_en/phone_light.png")
        assertTrue("golden missing: ${file.absolutePath}", file.exists())
        return ImageIO.read(file)
    }

    private fun copy(src: BufferedImage) = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB).also {
        it.graphics.drawImage(src, 0, 0, null)
    }

    private fun changed(box: Int, x0: Int, y0: Int, delta: Int): BufferedImage {
        val img = copy(golden())
        for (y in y0 until y0 + box) for (x in x0 until x0 + box) {
            val p = img.getRGB(x, y)
            img.setRGB(x, y, (p and 0xFF000000.toInt()) or (((p and 0xFF) + delta).coerceIn(0, 255)) or (p and 0xFFFF00))
        }
        return img
    }

    /** What the check does with a result: [screenshotOptions] validates with a threshold of zero. */
    private fun passes(result: ImageComparator.ComparisonResult) =
        screenshotOptions.compareOptions.resultValidator(result)

    @Test
    fun `the same picture passes`() {
        val g = golden()
        val result = ExactImageComparator().compare(Pic(g), Pic(copy(g)))
        assertEquals(0, result.pixelDifferences)
        assertTrue(passes(result))
    }

    @Test
    fun `one pixel off by one level fails`() {
        val result = ExactImageComparator().compare(Pic(copy(golden())), Pic(changed(1, 100, 200, 1)))
        assertEquals(1, result.pixelDifferences)
        assertFalse(passes(result))
    }

    @Test
    fun `a small key sized change fails and the box is named`() {
        val g = golden()
        val result = ExactImageComparator().compare(Pic(g), Pic(changed(6, g.width - 40, g.height - 30, 40)))
        assertTrue(result.pixelDifferences in 1..36)
        assertFalse("a 6x6 change must fail", passes(result))
        val box = findPixelBox(g.width, g.height) { x, y -> x >= g.width - 40 && x < g.width - 34 && y >= g.height - 30 && y < g.height - 24 }
        assertNotNull(box)
        assertEquals("bottom right", box!!.place)
        assertTrue(box.describe().contains("6x6 box at the bottom right"))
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
    }
}
