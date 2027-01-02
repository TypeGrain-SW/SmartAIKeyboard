package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.text.method.ScrollingMovementMethod
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.AlertDialogLayout
import androidx.appcompat.widget.ButtonBarLayout
import androidx.core.widget.NestedScrollView
import kotlin.math.roundToInt

/**
 * The layout of every dialog of the app (layout/dialog_typegrain, set by the theme): the library's own, with
 * what a dialog needs when the system font is larger than normal (#1226) or when it has a field, and the open
 * keyboard leaves it little room (#1239). Any other dialog stays as the library lays it out.
 *
 * The library holds a title to two lines and a button to one, and cuts the rest with "…". Here a button's
 * label wraps, and everything above the buttons (title, text, and a field or other view of the dialog's own)
 * is one scrolling area, so that the buttons keep their own place below it, with the keyboard open too. A
 * dialog with a list is the exception: a list scrolls by itself and stays as the library lays it out, and
 * its title scrolls on its own when it is too long.
 */
// AlertDialogLayout is the library's own; only its public view methods are overridden.
@SuppressLint("RestrictedApi")
class LargeFontDialog(context: Context, attrs: AttributeSet?) : AlertDialogLayout(context, attrs) {

    private val large = resources.configuration.fontScale > 1f

    /** Everything above the buttons scrolls: at a large font, and in a dialog with a field at any size. */
    private var scrolls = large

    private val afterLayout = ViewTreeObserver.OnGlobalLayoutListener {
        if (large) fitButtons()
        showFieldAfterResize()
    }

    /** The scrolling area's height at the last layout: it changes when the keyboard comes or goes. */
    private var scrollHeight = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scrolls = large || field() != null
        if (!scrolls) return
        if (large) findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.let { wrap(it) }
        scrollAllButTheButtons()
        // Made smaller, this view glides to the field in use on its own; with showFieldAfterResize the two add up,
        // and the field goes out at the top (#1239). Without the glide it is there at once.
        scroll()?.isSmoothScrollingEnabled = false
        if (large) buttonBar()?.let { it.setPadding(it.paddingLeft, it.paddingTop + dp(SPACE_DP), it.paddingRight, it.paddingBottom) }
        viewTreeObserver.addOnGlobalLayoutListener(afterLayout)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitWhenKeyboardSettles()
    }

    /**
     * The system makes the window smaller when the keyboard opens, but now and then (seen on Android 17) the
     * dialog is not told and keeps its old size, its answers under the keys. So when the keyboard has come or
     * gone, the window is laid out once more: that asks the system for the size it has now.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun fitWhenKeyboardSettles() {
        setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(insets: WindowInsets, running: MutableList<WindowInsetsAnimation>) = insets

            override fun onEnd(animation: WindowInsetsAnimation) {
                if (animation.typeMask and WindowInsets.Type.ime() == 0 || !isAttachedToWindow) return
                val window = rootView
                context.getSystemService(WindowManager::class.java).updateViewLayout(window, window.layoutParams)
                requestLayout()
            }
        })
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(afterLayout)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (scrolls) {
            keepButtonsInView(widthMeasureSpec, heightMeasureSpec)
            leaveListRoom(heightMeasureSpec)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * A list's dialog keeps its title above the list, where the library gives it all it asks for: a long
     * one (a learned word is a title) takes at most two fifths of the height, and scrolls in that.
     */
    private fun leaveListRoom(heightMeasureSpec: Int) {
        if (scroll() != null || MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val title = findViewById<TextView>(androidx.appcompat.R.id.alertTitle) ?: return
        val most = MeasureSpec.getSize(heightMeasureSpec) * 2 / 5
        if (title.maxHeight == most) return
        title.maxHeight = most
        title.movementMethod = ScrollingMovementMethod.getInstance()
    }

    private fun wrap(text: TextView) {
        text.isSingleLine = false
        text.maxLines = Int.MAX_VALUE
        text.ellipsize = null
    }

    /** Moves the title and the dialog's own view into the text's scroll, above and below the text. */
    private fun scrollAllButTheButtons() {
        // A list takes this scroll's place: such a dialog has none.
        val column = scroll()?.getChildAt(0) as? ViewGroup ?: return
        val content = findViewById<View>(androidx.appcompat.R.id.contentPanel) ?: return
        fun move(id: Int, to: Int) {
            val panel = findViewById<View>(id)?.takeIf { it.visibility == VISIBLE } ?: return
            (panel.parent as ViewGroup).removeView(panel)
            column.addView(panel, to)
            content.visibility = VISIBLE // hidden by the library in a dialog without a text
        }
        move(androidx.appcompat.R.id.topPanel, 0)
        move(androidx.appcompat.R.id.customPanel, -1)
    }

    private fun scroll(): NestedScrollView? = findViewById(androidx.appcompat.R.id.scrollView)

    private fun buttonBar(): ViewGroup? = findViewById<Button>(android.R.id.button1)?.parent as? ViewGroup

    private fun buttons(bar: ViewGroup): List<Button> =
        (0 until bar.childCount).map { bar.getChildAt(it) }.filterIsInstance<Button>().filter { it.visibility == VISIBLE }

    /**
     * On a short screen the library leaves the buttons room for the first answer and a peek of the next. They
     * get their whole height here, as long as the area above keeps room for a line or for its field; on a
     * screen too short for both, the buttons scroll and keep one answer in view. It is settled before the
     * panels are measured: settled a layout later, the area above is left with nothing for a moment when the
     * keyboard opens, and the field loses the focus.
     */
    private fun keepButtonsInView(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val bar = buttonBar() ?: return
        val panel = bar.parent as View
        if (panel.visibility == GONE) return
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        bar.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val first = buttons(bar).firstOrNull() ?: return
        val room = maxOf(field()?.measuredHeight ?: 0, dp(ROOM_ABOVE_DP))
        val left = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom - room
        val height = minOf(bar.measuredHeight, maxOf(left, bar.paddingTop + first.measuredHeight))
        if (panel.minimumHeight != height) panel.minimumHeight = height
    }

    /**
     * Runs after each layout. Buttons side by side that would have to be cut are stacked, and stacked
     * buttons may wrap. Either change asks for one more layout; after it there is nothing left to do.
     */
    private fun fitButtons() {
        val bar = buttonBar() as? ButtonBarLayout ?: return
        val buttons = buttons(bar)
        if (bar.orientation != ButtonBarLayout.VERTICAL) {
            if (buttons.none { cut(it) }) return
            // The library has no public way to keep its buttons stacked.
            bar.setAllowStacking(false)
            bar.orientation = ButtonBarLayout.VERTICAL
            bar.gravity = Gravity.END
            bar.findViewById<View>(androidx.appcompat.R.id.spacer)?.visibility = GONE
        }
        buttons.filter { it.ellipsize != null }.forEach { wrap(it) }
    }

    private fun cut(button: Button): Boolean {
        val layout = button.layout ?: return false
        return (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }
    }

    /** The dialog's own first field, if it has one. */
    private fun field(): EditText? = findViewById<View>(androidx.appcompat.R.id.custom)?.let { firstField(it) }

    private fun firstField(view: View): EditText? = view as? EditText
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { firstField(group.getChildAt(it)) } }

    /** When the keyboard opens and the area above the buttons shrinks, the field in use is scrolled into it. */
    private fun showFieldAfterResize() {
        val height = scroll()?.height ?: return
        if (height == scrollHeight) return
        scrollHeight = height
        val field = findFocus() as? EditText ?: return
        field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), true)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val SPACE_DP = 8
        const val ROOM_ABOVE_DP = 72
    }
}
