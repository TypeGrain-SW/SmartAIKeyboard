package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.OneHandedStrip
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The keyboard's mode (#1123) on the screen: remembers the choice for each turn of the screen
 * ([KeyboardMode], [ScreenTurn]) and lays the keyboard out for it. One-handed (#30), it docks the
 * keyboard body (toolbar, keys and the panels shown in their place) to one side with [OneHandedStrip]
 * on the other, next to the body on a row of any width (#268), and tells [keys] how narrow its rows
 * are. Standard, it keeps the body in the middle of a row wider than the keys may be (#264). The
 * decisions themselves are in [KeyboardModes] and [OneHanded].
 */
class KeyboardModeController(private val context: Context, private val keys: DynamicKeyboardView) {

    private val prefs = TypingPrefs(context)

    /** How the screen is held now; the input view is built anew when it turns. */
    private val turn: ScreenTurn
        get() = context.resources.displayMetrics.let { ScreenTurn.of(it.widthPixels, it.heightPixels) }

    private val widthDp: Float
        get() = context.resources.displayMetrics.let { it.widthPixels / it.density }

    /** The modes to choose from in this window. */
    val offered: List<KeyboardMode> get() = KeyboardModes.offered(widthDp)

    /** The split keyboard's gap and middle letters as the keys were last built with. */
    private var split = prefs.split

    /** The mode the keyboard is laid out in: the one saved for this turn of the screen, where it can be shown. */
    var mode: KeyboardMode = savedMode()
        private set

    private fun savedMode(): KeyboardMode = KeyboardModes.shown(prefs.keyboardMode(turn), widthDp)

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
            s.onSwap = { change(KeyboardModes.of(OneHanded.swap(mode.side))) }
            s.onFullWidth = { change(KeyboardMode.STANDARD) }
            s.feedback = { v -> feedback(v) }
            s.applyTheme(theme)
        }
        split = prefs.split
        mode = savedMode()
        layOut()
    }

    fun applyTheme(theme: KeyboardTheme) {
        strip?.applyTheme(theme)
    }

    /** Picks up a change made in the settings, or a turn of the screen. True when it changed: the caller rebuilds the keys. */
    fun reload(): Boolean {
        val saved = savedMode()
        val savedSplit = prefs.split
        val same = saved == mode && (saved != KeyboardMode.SPLIT || savedSplit == split)
        split = savedSplit
        if (same) return false
        mode = saved
        layOut()
        return true
    }

    /** The One-handed tool: on at the side used last, or back to full width. The caller rebuilds the keys. */
    fun toggleOneHanded() {
        set(KeyboardModes.toggleOneHanded(mode, prefs.oneHandedSide))
    }

    /** A mode picked in the tools panel, kept for this turn of the screen. The caller rebuilds the keys. */
    fun choose(next: KeyboardMode) {
        set(next)
    }

    /** The screen is sideways: the choice made now is the one for sideways. */
    val sideways: Boolean get() = turn == ScreenTurn.SIDEWAYS

    private fun change(next: KeyboardMode) {
        if (set(next)) onChanged()
    }

    private fun set(next: KeyboardMode): Boolean {
        if (next == mode) return false
        mode = next
        prefs.setKeyboardMode(turn, next)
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
        // Split (#1123), the halves are at the edges of the whole row, however wide it is.
        keys.split = split.takeIf { mode == KeyboardMode.SPLIT }
        val maxKeys = if (mode == KeyboardMode.SPLIT) Int.MAX_VALUE
        else KeyboardSize.maxKeysWidthPx(keys.style, metrics.density, keys.rowFit)
        val split = OneHanded.split(mode.side, width, metrics.density, maxKeys)
        keys.keysWidthPx = split.keysWidthPx
        keys.bottomKeyScale = split.bottomKeyScale
        strip.place(row, body, split)
    }
}
