package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.widget.ButtonBarLayout
import kotlin.math.roundToInt

/**
 * What a dialog needs when the system font is larger than normal (#1226). The library holds a title to two
 * lines and a button to one, and cuts the rest with "…". Here the title takes all the lines it needs and
 * scrolls with the text, a button's label wraps, the answers stay in view, and stacked buttons stand clear
 * of the line above them.
 *
 * It is a view with nothing to show, placed in layout/dialog_typegrain, so every dialog of the app gets it
 * from the theme. At the normal font size it does nothing at all.
 */
class LargeFontDialog(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private val large = resources.configuration.fontScale > 1f

    private val afterLayout = ViewTreeObserver.OnGlobalLayoutListener { fitButtons() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!large) return
        val dialog = parent as ViewGroup
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.let { wrap(it) }
        scrollTitleWithText(dialog)
        buttonBar(dialog)?.let {
            val space = (SPACE_DP * resources.displayMetrics.density).roundToInt()
            it.setPadding(it.paddingLeft, it.paddingTop + space, it.paddingRight, it.paddingBottom)
        }
        viewTreeObserver.addOnGlobalLayoutListener(afterLayout)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(afterLayout)
        super.onDetachedFromWindow()
    }

    private fun wrap(text: TextView) {
        text.isSingleLine = false
        text.maxLines = Int.MAX_VALUE
        text.ellipsize = null
    }

    /** A title of several lines must not push the text off a small screen: it moves into the text's scroll. */
    private fun scrollTitleWithText(dialog: ViewGroup) {
        val title = dialog.findViewById<View>(androidx.appcompat.R.id.topPanel) ?: return
        val message = dialog.findViewById<TextView>(android.R.id.message) ?: return
        val text = message.parent as? ViewGroup ?: return
        val content = dialog.findViewById<View>(androidx.appcompat.R.id.contentPanel) ?: return
        if (title.visibility != VISIBLE || content.visibility != VISIBLE) return
        (title.parent as ViewGroup).removeView(title)
        text.addView(title, 0)
    }

    private fun buttonBar(dialog: View): ViewGroup? =
        dialog.findViewById<Button>(android.R.id.button1)?.parent as? ViewGroup

    /**
     * Runs after each layout. Buttons side by side that would have to be cut are stacked, and stacked
     * buttons may wrap. Either change asks for one more layout; after it there is nothing left to do.
     */
    // The library has no public way to keep its buttons stacked.
    @SuppressLint("RestrictedApi")
    private fun fitButtons() {
        val bar = buttonBar(parent as View) as? ButtonBarLayout ?: return
        val buttons = (0 until bar.childCount).map { bar.getChildAt(it) }
            .filterIsInstance<Button>().filter { it.visibility == VISIBLE }
        if (bar.orientation != ButtonBarLayout.VERTICAL) {
            if (buttons.none { cut(it) }) return
            bar.setAllowStacking(false)
            bar.orientation = ButtonBarLayout.VERTICAL
            bar.gravity = Gravity.END
            bar.findViewById<View>(androidx.appcompat.R.id.spacer)?.visibility = GONE
        }
        buttons.filter { it.ellipsize != null }.forEach { wrap(it) }
        keepInView(bar)
    }

    /**
     * With a long text the library leaves the buttons room for the first answer and a peek of the next. They
     * get their whole height here, at most half of the screen, and the title and text scroll in the rest.
     * A dialog with a view of its own, such as a field to type in, keeps the library's sharing: with the
     * keyboard open the field must not be squeezed out.
     */
    private fun keepInView(bar: ViewGroup) {
        val panel = bar.parent as View
        val custom = (parent as View).findViewById<View>(androidx.appcompat.R.id.customPanel)
        if (custom?.visibility == VISIBLE) return
        val height = minOf(bar.height, resources.displayMetrics.heightPixels / 2)
        if (panel.minimumHeight != height) panel.minimumHeight = height
    }

    private fun cut(button: Button): Boolean {
        val layout = button.layout ?: return false
        return (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }
    }

    private companion object {
        const val SPACE_DP = 8
    }
}
