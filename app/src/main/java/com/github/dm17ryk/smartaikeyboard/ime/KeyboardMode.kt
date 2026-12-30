package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.layout.SplitLayout

/**
 * How the keyboard is laid out on the screen (#1123): one choice for all modes, kept separately for the
 * screen upright and sideways ([ScreenTurn]). The names are saved: do not rename them.
 *
 * @property side where one-handed mode (#30) docks the keys; OFF in every other mode.
 */
enum class KeyboardMode(val side: OneHandedMode = OneHandedMode.OFF) {
    STANDARD,
    ONE_HANDED_LEFT(OneHandedMode.LEFT),
    ONE_HANDED_RIGHT(OneHandedMode.RIGHT),
    /** Two halves at the screen's edges ([SplitLayout]), where the window is wide enough ([KeyboardModes.offered]). */
    SPLIT,
    /** A small keyboard that is dragged about (#55). Not built yet: see [KeyboardModes.BUILT]. */
    FLOATING,
}

/** The two ways a screen is held; each keeps its own [KeyboardMode]. */
enum class ScreenTurn {
    UPRIGHT,
    SIDEWAYS;

    companion object {
        /** A square screen counts as upright, as in Android's own orientation. */
        fun of(widthPx: Int, heightPx: Int): ScreenTurn = if (widthPx > heightPx) SIDEWAYS else UPRIGHT
    }
}

/** The decisions behind [KeyboardMode], free of Android types so they can be tested. */
object KeyboardModes {
    /** The modes this version can show, in the order they are offered. */
    val BUILT = listOf(KeyboardMode.STANDARD, KeyboardMode.ONE_HANDED_LEFT, KeyboardMode.ONE_HANDED_RIGHT, KeyboardMode.SPLIT)

    /** The modes of a window [widthDp] wide: [KeyboardMode.SPLIT] only where its halves have room. */
    fun offered(widthDp: Float): List<KeyboardMode> = BUILT.filter { it != KeyboardMode.SPLIT || SplitLayout.fits(widthDp) }

    /**
     * The mode saved for one turn of the screen. Nothing saved (or a name this version does not know) is
     * the one-handed setting from before the modes ([oldOneHanded]), which held for both turns.
     */
    fun parse(saved: String?, oldOneHanded: String?): KeyboardMode =
        KeyboardMode.entries.firstOrNull { it.name == saved?.trim() } ?: of(OneHanded.parse(oldOneHanded))

    fun format(mode: KeyboardMode): String = mode.name

    /** The mode that docks the keys to [side]; OFF is [KeyboardMode.STANDARD]. */
    fun of(side: OneHandedMode): KeyboardMode = when (side) {
        OneHandedMode.OFF -> KeyboardMode.STANDARD
        OneHandedMode.LEFT -> KeyboardMode.ONE_HANDED_LEFT
        OneHandedMode.RIGHT -> KeyboardMode.ONE_HANDED_RIGHT
    }

    /** The mode the keyboard takes in a window [widthDp] wide: [saved], or Standard while it cannot be shown. The saved choice is kept. */
    fun shown(saved: KeyboardMode, widthDp: Float): KeyboardMode = if (saved in offered(widthDp)) saved else KeyboardMode.STANDARD

    /** The One-handed tool's tap: from any other mode to [lastSide], and from one-handed back to Standard. */
    fun toggleOneHanded(mode: KeyboardMode, lastSide: OneHandedMode): KeyboardMode =
        of(OneHanded.toggle(mode.side, lastSide))
}
