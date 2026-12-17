package com.github.dm17ryk.smartaikeyboard.ui.theme

import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R

/**
 * How the letters on the keys are drawn (#487). [NORMAL] is the legend font. The others redraw each
 * letter from its centre line (see [com.github.dm17ryk.smartaikeyboard.ui.letters.GlyphSkeletons]),
 * so they work the same for Latin, Cyrillic and Hebrew; a letter without a centre line keeps the font.
 */
enum class LetterStyle(@StringRes val label: Int) {
    NORMAL(R.string.letters_normal),
    /** Short straight ticks around the letter, like the marks on a dial. */
    DIAL(R.string.letters_dial),
    /** Each stroke a curved blade, thick at its root and sharp at its tip. */
    BLADE(R.string.letters_blade),
    /** Heavy straight bars at 45-degree steps with cut ends. */
    BLOCK(R.string.letters_block),
    /** Thin traces with round pads at the ends, like a circuit board. */
    CIRCUIT(R.string.letters_circuit),
    /** Soft wavy strokes of varying width. */
    ORGANIC(R.string.letters_organic),
    /**
     * Our own made-up glyphs (#483): each letter a ring of marks of its own, the real letter small in the
     * key's corner (see [com.github.dm17ryk.smartaikeyboard.ui.letters.RingGlyphs]). Needs no centre line.
     */
    RINGS(R.string.letters_rings);

    companion object {
        /** Unknown or missing (saved before #487, or by a newer version): the normal letters. */
        fun byName(name: String?): LetterStyle = entries.firstOrNull { it.name == name } ?: NORMAL
    }
}
