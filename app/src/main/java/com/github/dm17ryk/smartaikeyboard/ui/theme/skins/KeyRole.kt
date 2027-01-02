package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

/**
 * What a key is for, as a skin sees it (#494): a skin may give each role its own colors (see
 * [com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme.roles]) and its own decorations (see
 * [KeyDecor.roles]). A theme without role colors draws every role as before: letters, digits, the
 * punctuation keys and the space bar in the letter colors, Shift, Delete, the mode switch and the emoji
 * key in the function colors, Enter in the accent.
 */
enum class KeyRole {
    LETTER,
    /** The digit row above the letters, and the digits of a digit pad. */
    DIGIT,
    /** The comma and period keys beside the space bar. */
    PUNCT,
    SPACE,
    SHIFT,
    DELETE,
    /** The page switches: 123, ABC, the symbols page. */
    MODE,
    EMOJI,
    ENTER;

    companion object {
        /** The role of a key that types [label]: a digit, the comma or period, or a letter (any other symbol too). */
        fun ofLabel(label: String): KeyRole = when {
            label.length == 1 && (label[0] in '0'..'9' || label[0] in '٠'..'٩' || label[0] in '۰'..'۹') -> DIGIT
            label == "," || label == "." || label == "،" || label == "۔" -> PUNCT
            else -> LETTER
        }

        /** Every role a letter-colored key has. */
        val LETTERS: Set<KeyRole> = setOf(LETTER, DIGIT, PUNCT, SPACE)

        /** Every role. */
        val ALL: Set<KeyRole> = entries.toSet()
    }
}
