package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Keeps the wizard's [field] in sight above the open keyboard (#1251). On a small screen the page's title and
 * the [footer] at the bottom of the screen take all the room the keyboard leaves. So while the cursor is in the field
 * and does not fit above the footer, that goes to the end of the page, [content], where it scrolls away; it comes
 * back to the bottom of the screen with the room.
 *
 * Goes by the heights the views really have, not by the keyboard's: before Android 11 the window itself gets lower.
 */
internal class FooterAside(private val content: ViewGroup, private val footer: View, private val field: EditText) :
    View.OnAttachStateChangeListener, View.OnLayoutChangeListener {

    private var scroll: ScrollView? = null
    private val sides = footer.paddingLeft to footer.paddingRight

    /** Where the footer is when it does not step aside. */
    private var bottom: ViewGroup? = null
    /**
     * The cursor is in the field, or was until the footer left the page no height at all: Android then takes the
     * focus away by itself, and the field gets it back with its room.
     */
    private var typing = field.isFocused
    private val placing = Runnable { place() }

    init {
        content.addOnAttachStateChangeListener(this)
        field.setOnFocusChangeListener { _, has ->
            if (has || scroll?.height != 0) typing = has
            placeSoon()
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        scroll = generateSequence(content.parent) { it.parent }.filterIsInstance<ScrollView>().firstOrNull()
            ?.also { it.addOnLayoutChangeListener(this) }
    }

    override fun onViewDetachedFromWindow(v: View) {
        scroll?.removeOnLayoutChangeListener(this)
        scroll = null
        content.removeCallbacks(placing)
    }

    override fun onLayoutChange(
        v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
    ) {
        if (bottom - top != oldBottom - oldTop) placeSoon()
    }

    /** After the layout that is running: it must not change under it. */
    private fun placeSoon() {
        content.removeCallbacks(placing)
        content.post(placing)
    }

    private fun place() {
        val scroll = scroll ?: return
        val aside = footer.parent === content
        // The same sum wherever the footer is, so it does not go to and fro.
        val room = if (aside) scroll.height else scroll.height + footer.height
        val step = typing && room - footer.height < field.height
        if (step != aside) {
            if (step) {
                bottom = footer.parent as? ViewGroup ?: return
                move(content, 0, 0, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            } else {
                move(bottom ?: return, sides.first, sides.second, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }
        // Once the new heights are there.
        if (typing) content.post { showField() }
    }

    private fun move(to: ViewGroup, left: Int, right: Int, params: ViewGroup.LayoutParams) {
        (footer.parent as? ViewGroup)?.removeView(footer)
        footer.setPadding(left, footer.paddingTop, right, footer.paddingBottom)
        to.addView(footer, params)
    }

    /** The whole field; where not even that fits, the line with the cursor. */
    private fun showField() {
        val scroll = scroll?.takeIf { it.height > 0 } ?: return
        if (!field.isFocused) field.requestFocus()
        val part = Rect(0, 0, field.width, field.height)
        if (field.height > scroll.height) field.getFocusedRect(part)
        field.requestRectangleOnScreen(part, true)
    }
}
