package com.github.dm17ryk.smartaikeyboard.settings

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.github.dm17ryk.smartaikeyboard.screenshots.DialogWords
import com.github.dm17ryk.smartaikeyboard.screenshots.onSmallPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** No dialog of the app cuts its title or an answer, or hides an answer below the fold, on a 360x640 phone at a 200 % font (#1226). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeFontDialogTest {

    @Test
    fun `in English`() = check("en")

    @Test
    fun `in Russian`() = check("ru")

    @Test
    fun `in Hebrew`() = check("iw")

    private fun check(language: String) = onSmallPhone(language, 2f) { activity ->
        val problems = DialogWords.ALL.flatMap { words ->
            val dialog = words.show(activity)
            problems(dialog).map { "$words: $it" }.also { dialog.dismiss() }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    private fun problems(dialog: AlertDialog): List<String> {
        val found = mutableListOf<String>()
        val density = dialog.context.resources.displayMetrics.density
        // A dialog with only a text has no title to cut.
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.takeIf { it.isShown }
            ?.let { title -> whole(title)?.let { found += "title $it" } }
        val buttons = DialogWords.BUTTONS.mapNotNull { dialog.getButton(it) as Button? }.filter { it.isShown }
        buttons.forEach { button ->
            whole(button)?.let { found += "button $it" }
            if (button.height < 48 * density) found += "button '${button.text}' is ${button.height / density} dp high"
            val bar = button.parent as View
            if (button.left < 0 || button.right > bar.width) found += "button '${button.text}' is outside the dialog"
        }
        val first = buttons.firstOrNull() ?: return found
        val bar = first.parent as ViewGroup
        val panel = bar.parent as View
        if (panel.height < bar.height) found += "an answer is out of view: ${panel.height / density} of ${bar.height / density} dp"
        // The library's own 14 dp and the 8 dp of LargeFontDialog.
        if (first.top < 22 * density - 1) found += "no space above the first button: ${first.top / density} dp"
        assertTrue("the window fits the screen", dialog.window!!.decorView.height <= 640 * density)
        return found
    }

    private fun whole(view: TextView): String? {
        val layout = view.layout ?: return "is not laid out"
        val cut = (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 } ||
            layout.getLineEnd(layout.lineCount - 1) < layout.text.length
        return when {
            cut -> "is cut: '${view.text}'"
            layout.height > view.height - view.compoundPaddingTop - view.compoundPaddingBottom -> "is clipped: '${view.text}'"
            else -> null
        }
    }
}
