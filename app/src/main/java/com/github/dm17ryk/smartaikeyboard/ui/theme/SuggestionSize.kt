package com.github.dm17ryk.smartaikeyboard.ui.theme

/**
 * How large the words in the suggestion bar are (#27): [textSp] at the system's font size, in a row [rowDp] high above
 * the keys. A word too long for its place is drawn smaller, never cut.
 */
enum class SuggestionSize(val textSp: Float, val rowDp: Int) {
    DEFAULT(16f, 40),
    LARGE(19f, 44),
    LARGER(22f, 48),
    LARGEST(26f, 56);

    companion object {
        fun byName(name: String?): SuggestionSize = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
