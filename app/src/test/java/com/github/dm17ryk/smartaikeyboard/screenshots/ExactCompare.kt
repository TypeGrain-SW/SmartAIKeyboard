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

/** The answer of [compareExactly]: Roborazzi's [result] and, when the pictures differ, a [line] that says how. */
class ExactResult(val result: ImageComparator.ComparisonResult, val line: String?)

/**
 * Exact comparison: one changed channel of one pixel is a difference, no shift, no distance (#681).
 * Pictures of two sizes differ in every pixel (Roborazzi does not call a comparator for them, but this
 * must not depend on it). The pixels that differ are marked in [diff], as the library's own comparator does.
 */
fun compareExactly(left: Image, right: Image, diff: Mask? = null): ExactResult {
    if (left.width != right.width || left.height != right.height) {
        val all = maxOf(left.width * left.height, right.width * right.height)
        return ExactResult(
            ImageComparator.ComparisonResult(all, all, maxOf(left.width, right.width), maxOf(left.height, right.height)),
            "size ${left.width}x${left.height} vs ${right.width}x${right.height}",
        )
    }
    val box = findPixelBox(left.width, left.height) { x, y ->
        val a = left.getPixel(x, y)
        val b = right.getPixel(x, y)
        val differs = a.r != b.r || a.g != b.g || a.b != b.b || a.a != b.a
        if (differs && diff != null && x < diff.width && y < diff.height) diff.setValue(x, y, 1f)
        differs
    }
    return ExactResult(
        ImageComparator.ComparisonResult(box?.count ?: 0, left.width * left.height, left.width, left.height),
        box?.describe(),
    )
}

/**
 * The comparator of [screenshotOptions]. A difference is written to the test output as one line
 * "SCREENSHOT DIFF: ..." before Roborazzi fails the check and names the picture; `app/build.gradle.kts`
 * repeats that line on the console, with the name of the test, which holds the picture's path.
 */
class ExactImageComparator : ImageComparator {
    override fun compare(left: Image, right: Image, diff: Mask?): ImageComparator.ComparisonResult {
        val exact = compareExactly(left, right, diff)
        exact.line?.let { System.err.println("$DIFF_MARK$it") }
        return exact.result
    }

    companion object {
        const val DIFF_MARK = "SCREENSHOT DIFF: "
    }
}
