package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * One-handed mode (#30) in the keyboard: remembers the mode, docks the keyboard body (toolbar, keys
 * and the panels shown in their place) to one side with [OneHandedStrip] on the other, and tells
 * [keys] how narrow its rows are. Off, it keeps the body in the middle of a row wider than the keys
 * may be (#264); one-handed, the strip next to the body on a row of any width (#268). The decisions
 * themselves are in [OneHanded].
 */
class OneHandedController(private val context: Context, private val keys: DynamicKeyboardView) {

    private val prefs = TypingPrefs(context)

    var mode: OneHandedMode = prefs.oneHanded
        private set

    /** A strip button changed the mode: the keys must be rebuilt for the new width. */
    var onChanged: () -> Unit = {}

    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var strip: OneHandedStrip? = null
    private var row: LinearLayout? = null
    private var body: View? = null

    /**
     * Takes over a new input view: [row] is the horizontal root, [body] the toolbar and keys inside it.
     * Call before the keys are built, so they are built for the right width.
     */
    fun attach(row: LinearLayout, body: View, theme: KeyboardTheme) {
        this.row = row
        this.body = body
        strip = OneHandedStrip(context).also { s ->
            s.onSwap = { change(OneHanded.swap(mode)) }
            s.onFullWidth = { change(OneHandedMode.OFF) }
            s.feedback = { v -> feedback(v) }
            s.applyTheme(theme)
        }
        mode = prefs.oneHanded
        layOut()
    }

    fun applyTheme(theme: KeyboardTheme) {
        strip?.applyTheme(theme)
    }

    /** Picks up a change made in the settings. True when it changed: the caller rebuilds the keys. */
    fun reload(): Boolean {
        val saved = prefs.oneHanded
        if (saved == mode) return false
        mode = saved
        layOut()
        return true
    }

    /** The tool: on at the side used last, or back to full width. The caller rebuilds the keys. */
    fun toggle() {
        set(OneHanded.toggle(mode, prefs.oneHandedSide))
    }

    private fun change(next: OneHandedMode) {
        if (set(next)) onChanged()
    }

    private fun set(next: OneHandedMode): Boolean {
        if (next == mode) return false
        mode = next
        prefs.oneHanded = next
        layOut()
        return true
    }

    /**
     * Lays the row out for the mode: the keys' width, the strip, and on a row wider than the keys may be
     * (#264, [KeyboardSize.maxKeysWidthPx]) the keys in its middle. The widest keys follow the rows'
     * height, so call it before every build of the keys, once [keys] has its style and its rows' fit.
     */
    fun layOut() {
        val row = row ?: return
        val body = body ?: return
        val strip = strip ?: return
        // The IME window spans the display's width (also in split screen), so the row is the screen
        // less its padding. The strip shares the row by weight, so the layout follows its real width.
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels - row.paddingLeft - row.paddingRight
        val window = KeyboardWindow.area(context)
        val maxKeys = KeyboardSize.maxKeysWidthPx(keys.style, metrics.density, keys.rowFit, window)
        val split = OneHanded.split(mode, width, metrics.density, maxKeys)
        keys.keysWidthPx = split.keysWidthPx
        keys.bottomKeyScale = split.bottomKeyScale
        // A tablet's own keys (#1124), not in the narrow one-handed keyboard.
        keys.onTablet = window.tablet && mode == OneHandedMode.OFF
        keys.evenKeys = window.wideTablet && mode == OneHandedMode.OFF
        strip.place(row, body, split)
    }
}
