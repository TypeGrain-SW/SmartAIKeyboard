package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.dropbox.differ.SimpleImageComparator
import com.github.dm17ryk.smartaikeyboard.R
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.robolectric.Shadows.shadowOf

/**
 * How the images are kept and compared (#261). Half size: the images stay small in the repository
 * and easy to review, and text is still readable. A small tolerance covers anti-aliasing that differs
 * between machines (images recorded on Windows or macOS, compared on CI's Linux); a moved or resized
 * view changes far more pixels than that.
 */
val screenshotOptions = RoborazziOptions(
    recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5),
    compareOptions = RoborazziOptions.CompareOptions(
        changeThreshold = 0.002F,
        imageComparator = SimpleImageComparator(maxDistance = 0.007F, hShift = 1, vShift = 1),
    ),
)

/** Runs what is due on the main thread: posted layout work, page builds, results of background loads. */
fun idle() = shadowOf(Looper.getMainLooper()).idle()

/** Runs the main thread until [done], for work that ends on a background thread; fails after [timeoutMs]. */
fun idleUntil(what: String, timeoutMs: Long = 20_000, done: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    while (true) {
        idle()
        if (done()) return
        check(System.currentTimeMillis() < end) { "timed out waiting for $what" }
        Thread.sleep(10)
    }
}

/** Draws the whole window of [activity] into the image [name] (a path under app/src/test/screenshots). */
fun capture(activity: Activity, name: String) {
    val decor = activity.window.decorView
    stabilizeTexts(decor)
    idle()
    decor.captureRoboImage("$name.png", screenshotOptions)
}

/**
 * Text that changes with every build, not with the layout: the build time and commit on About, and
 * the number of change notes (every PR adds one). Each is replaced by a fixed placeholder of the same
 * kind, so the images change only when the screens do.
 */
private class Volatile(
    val resId: Int,
    val argPatterns: List<String>,
    val placeholders: List<Any>,
    val headOnly: Boolean = false,
    /** The string the placeholder is made from: every variant (CI or local, clean or dirty) shows the same text. */
    val shownAs: Int = resId,
)

private val volatileTexts = listOf(
    Volatile(R.string.about_built_ci, listOf(".*?"), listOf("2026-01-01 12:00")),
    Volatile(R.string.about_built_local, listOf(".*?"), listOf("2026-01-01 12:00"), shownAs = R.string.about_built_ci),
    // The dirty variant first, so its tail is not left behind by the plain one.
    Volatile(R.string.about_commit_dirty, listOf("\\S+", "[^\\s,]+"), listOf("0000000", "master"), shownAs = R.string.about_commit),
    Volatile(R.string.about_commit, listOf("\\S+", "[^\\s,]+"), listOf("0000000", "master")),
    Volatile(R.string.about_whats_new_desc, listOf("\\d+", "\\d+"), listOf(99, 9)),
    Volatile(R.string.about_test_guide_count, listOf("\\d+"), listOf(9)),
    // "N to test · <description>": only the head is volatile, the description stays.
    Volatile(R.string.about_to_test_prefix, listOf("\\d+"), listOf(9, ""), headOnly = true),
)

/** [template] with each %n$s / %n$d turned into the regex for that argument, the rest quoted. */
private fun templateRegex(template: String, argPatterns: List<String>): Regex {
    val arg = Regex("""%(\d)\$[sd]""")
    val out = StringBuilder()
    var last = 0
    for (m in arg.findAll(template)) {
        out.append(Regex.escape(template.substring(last, m.range.first)))
        out.append(argPatterns[m.groupValues[1].toInt() - 1])
        last = m.range.last + 1
    }
    out.append(Regex.escape(template.substring(last)))
    return Regex(out.toString())
}

private fun stabilizeTexts(view: View) {
    if (view is TextView && view !is android.widget.EditText) {
        val ctx = view.context
        val text = view.text?.toString().orEmpty()
        val fixed = volatileTexts.fold(text) { t, v ->
            val template = ctx.getString(v.resId).let { if (v.headOnly) it.substringBefore("%2\$s") else it }
            val placeholder = ctx.getString(v.shownAs, *v.placeholders.toTypedArray())
            templateRegex(template, v.argPatterns).replace(t, placeholder)
        }
        if (fixed != text) view.text = fixed
    }
    if (view is ViewGroup) for (i in 0 until view.childCount) stabilizeTexts(view.getChildAt(i))
}

/** Every view under [root], depth first. */
fun descendants(root: View): Sequence<View> = sequence {
    yield(root)
    if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(descendants(root.getChildAt(i)))
}
