package com.github.dm17ryk.smartaikeyboard.screenshots

import com.dropbox.differ.Image
import com.dropbox.differ.ImageComparator
import com.dropbox.differ.Mask
import com.github.takahirom.roborazzi.RoborazziOptions

/**
 * How the images are kept and compared (#261, #681). Half size: the images stay small in the repository
 * and easy to review, and text is still readable. The comparison is exact, with no tolerance: it was
 * measured that Windows and CI's Linux draw every picture pixel for pixel alike, and a tolerance of
 * 0.2% let a changed key through. A difference fails the check and its box is written to the test output.
 * Kept in this file, away from Capture.kt, so that a plain JUnit test can read it.
 */
val screenshotOptions = RoborazziOptions(
    recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5),
    compareOptions = RoborazziOptions.CompareOptions(
        changeThreshold = 0F,
        imageComparator = ExactImageComparator(),
    ),
)

/**
 * The box around the pixels that differ between two pictures of one size, with the count of those
 * pixels (#681). [describe] says it in words, so that a failing check reads like "12 px differ in a
 * 9x8 box at the bottom right (x 540..548, y 1230..1237 of 616x1336)" and not as a bare percentage.
 */
data class PixelBox(
    val count: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val width: Int,
    val height: Int,
) {
    /** Where the box sits: thirds of the picture, "center" when it is the middle third both ways. */
    val place: String
        get() {
            val cx = (left + right) / 2.0 / width
            val cy = (top + bottom) / 2.0 / height
            val v = when { cy < 1.0 / 3 -> "top"; cy > 2.0 / 3 -> "bottom"; else -> "middle" }
            val h = when { cx < 1.0 / 3 -> "left"; cx > 2.0 / 3 -> "right"; else -> "middle" }
            return if (v == "middle" && h == "middle") "center" else listOf(v, h).filter { it != "middle" }.joinToString(" ")
        }

    fun describe(): String =
        "$count px differ in a ${right - left + 1}x${bottom - top + 1} box at the $place " +
            "(x $left..$right, y $top..$bottom of ${width}x$height)"
}

/** Walks two pictures of one size; null when no pixel differs. [differs] says whether (x, y) does. */
fun findPixelBox(width: Int, height: Int, differs: (x: Int, y: Int) -> Boolean): PixelBox? {
    var count = 0
    var left = Int.MAX_VALUE
    var top = Int.MAX_VALUE
    var right = -1
    var bottom = -1
    for (y in 0 until height) {
        for (x in 0 until width) {
            if (!differs(x, y)) continue
            count++
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
    }
    return if (count == 0) null else PixelBox(count, left, top, right, bottom, width, height)
}

/**
 * Exact comparison: one changed channel of one pixel is a difference, no shift, no distance (#681).
 * CI's Linux and Windows draw the same pictures pixel for pixel, so no tolerance is needed. A
 * difference is written to the test output with its box before Roborazzi fails the check and names the
 * picture, which the failure text of the check then carries.
 */
class ExactImageComparator : ImageComparator {
    override fun compare(left: Image, right: Image, diff: Mask?): ImageComparator.ComparisonResult {
        val box = findPixelBox(left.width, left.height) { x, y ->
            val a = left.getPixel(x, y)
            val b = right.getPixel(x, y)
            a.r != b.r || a.g != b.g || a.b != b.b || a.a != b.a
        }
        if (box != null) System.err.println("SCREENSHOT DIFF: ${box.describe()}")
        return ImageComparator.ComparisonResult(
            pixelDifferences = box?.count ?: 0,
            pixelCount = left.width * left.height,
            width = left.width,
            height = left.height,
        )
    }
}
