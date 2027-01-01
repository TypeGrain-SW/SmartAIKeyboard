package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import com.github.dm17ryk.smartaikeyboard.screenshots.AppDialog
import com.github.dm17ryk.smartaikeyboard.screenshots.DialogWords
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.limit
import com.github.dm17ryk.smartaikeyboard.screenshots.onSmallPhone
import com.github.dm17ryk.smartaikeyboard.screenshots.roomFor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The dialogs with fields and several answers, as the app builds them, at a 200 % font on 360x640 and
 * 360x720 with the keyboard closed and open (#1226): the field in use shows whole, every answer can be
 * reached (with the keyboard closed, all are in view), and the title is not cut.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeFontDialogRoomTest {

    @Test
    fun `in English on 360x640`() = check("en", 640)

    @Test
    fun `in English on 360x720`() = check("en", 720)

    @Test
    fun `in Russian on 360x640`() = check("ru", 640)

    @Test
    fun `in Russian on 360x720`() = check("ru", 720)

    @Test
    fun `in Hebrew on 360x640`() = check("iw", 640)

    @Test
    fun `in Hebrew on 360x720`() = check("iw", 720)

    private fun check(language: String, screen: Int) {
        val found = mutableListOf<String>()
        for (which in AppDialog.entries) {
            for (keyboard in listOf(false, true)) {
                onSmallPhone(language, 2f, screen) { activity ->
                    val dialog = which.open(activity)
                    found += problems(dialog, screen, keyboard).map { "$which, keyboard ${if (keyboard) "open" else "closed"}: $it" }
                    dialog.dismiss()
                }
            }
        }
        assertEquals("", found.joinToString("\n"))
    }

    private fun problems(dialog: AlertDialog, screen: Int, keyboard: Boolean): List<String> {
        val found = mutableListOf<String>()
        val density = dialog.context.resources.displayMetrics.density
        val views = descendants(dialog.window!!.decorView).toList()
        val fields = views.filterIsInstance<EditText>().filter { it.isShown }
        // The user taps the first field, and the keyboard then takes its part of the screen.
        fields.firstOrNull()?.requestFocus()
        idle()
        dialog.limit(roomFor(screen, keyboard))
        if (fields.firstOrNull()?.isFocused == false) found += "the field lost the focus"
        fields.forEachIndexed { i, field ->
            if (i > 0) {
                field.requestFocus()
                idle()
            }
            if (shown(field) < field.height) found += "field $i shows ${shown(field) / density} of ${field.height / density} dp"
        }
        val buttons = DialogWords.BUTTONS.mapNotNull { dialog.getButton(it) as Button? }.filter { it.isShown }
        buttons.forEach { button ->
            if (keyboard) {
                button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height), true)
                idle()
            }
            if (shown(button) < button.height) found += "'${button.text}' shows ${shown(button) / density} of ${button.height / density} dp"
        }
        val title = dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!
        val layout = title.layout
        if ((0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 } || layout.getLineEnd(layout.lineCount - 1) < layout.text.length) {
            found += "the title is cut"
        }
        val scrolls = generateSequence(title.parent) { it.parent }.any { it is NestedScrollView || it is ScrollView }
        if (!scrolls && shown(title) < title.height) found += "the title shows ${shown(title) / density} of ${title.height / density} dp"
        return found
    }

    private fun shown(view: View): Int {
        val seen = Rect()
        return if (view.getGlobalVisibleRect(seen)) seen.height() else 0
    }
}
