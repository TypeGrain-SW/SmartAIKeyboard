package com.github.dm17ryk.smartaikeyboard.ui

import android.view.View
import android.view.ViewGroup

/**
 * Where the previews of tapped keys are drawn: over everything in the keyboard's own window (#1137). A window of their
 * own, one for each letter (#894) or one for all, meant a second frame for every tick of the screen while they moved.
 *
 * They lie in the overlay of the window's root: no touch reaches them, they are not read aloud, and showing one lays
 * nothing out. The window reaches far enough over the app for those of the top row ([DynamicKeyboardView.previewReachPx]).
 */
internal class PreviewStage {
    private var host: ViewGroup? = null
    private val held = mutableSetOf<View>()

    /** Puts [bubble] into the window of [key]; it stays there, seen or not, until [clear]. */
    fun hold(bubble: View, key: View) {
        val root = key.rootView as? ViewGroup ?: return
        if (host !== root) clear()
        host = root
        if (held.add(bubble)) root.overlay.add(bubble)
    }

    /** Every bubble leaves the window. */
    fun clear() {
        held.forEach { host?.overlay?.remove(it) }
        held.clear()
        host = null
    }
}
