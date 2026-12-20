package com.github.dm17ryk.smartaikeyboard.ui.lens

/**
 * What lens mode says aloud (#401) when "Speak the key in focus" is on, for very low vision. The keyboard
 * service speaks it ([com.github.dm17ryk.smartaikeyboard.ime.LensSpeech]), never in a password or other
 * private field. Each call replaces what is being said.
 */
interface LensVoice {
    /** The key in focus changed: its [label], or the name [nameRes] gives (Shift, Delete...) when not 0. */
    fun keyFocused(label: String, nameRes: Int)

    /** A hold opened the extra characters. */
    fun extrasOpened()

    /** The extra character [text] is in focus. */
    fun extraFocused(text: String)

    /**
     * Nothing is in focus any more (the finger left the keys, or the extra characters into the room around
     * them): what was said of the last key or character stops and is dropped, but an announcement (the
     * extra characters opened) is said to its end.
     */
    fun focusLost()

    /**
     * The touch was cancelled or the field changed: stops whatever is being said and drops what waits for
     * the engine to start.
     */
    fun stop()
}
