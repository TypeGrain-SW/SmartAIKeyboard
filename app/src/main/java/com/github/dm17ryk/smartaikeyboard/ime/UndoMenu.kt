package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.layout.LetterCase

/** Only the enum name goes to the debug log. The correction label belongs to the open popup alone. */
internal enum class UndoItem(val label: Int, val icon: Int) {
    REDO(R.string.toolbar_redo_desc, R.drawable.ic_tb_redo),
    UNDO_FIX(R.string.undo_menu_undo_fix, R.drawable.ic_tb_undo),
    SELECT_WORD(R.string.undo_menu_select_word, R.drawable.ic_select_word),
    SELECT_ALL(R.string.undo_menu_select_all, R.drawable.ic_select_all),
    COPY(R.string.undo_menu_copy, R.drawable.ic_copy),
    CUT(R.string.undo_menu_cut, R.drawable.ic_cut),
    PASTE(R.string.undo_menu_paste, R.drawable.ic_tb_clipboard),
    CASE(R.string.undo_menu_case, R.drawable.ic_case),
    TRANSLATE(R.string.undo_menu_translate, R.drawable.ic_tb_translate),
    REWRITE(R.string.undo_menu_rewrite, R.drawable.ic_tb_ai),
    /** The last one-tap fix (#676). */
    REPORT(R.string.ai_report_action, R.drawable.ic_flag),
}

/** One live read at open. Recheck it before applying a choice, since the editor can change under a popup. */
internal class UndoMenu(val field: FieldState?, redo: Boolean, paste: Boolean, fix: Boolean, report: Boolean = false, private val casing: Casing = Casing.PLAIN) {
    val selected = field != null && field.selStart != field.selEnd
    val target = field?.let {
        if (selected) it.selStart until it.selEnd
        else CursorWord.rangeAt(it.text, it.selStart)?.takeIf { range ->
            it.text.substring(range).codePoints().anyMatch(Character::isLetter)
        }
    }
    private val text = if (field != null && target != null) field.text.substring(target) else ""

    val items = buildList {
        // Undoing the first edit leaves an empty field. Its Redo must remain reachable.
        if (redo) add(UndoItem.REDO)
        if (fix) add(UndoItem.UNDO_FIX)
        if (selected) {
            add(UndoItem.COPY)
            add(UndoItem.CUT)
            if (paste) add(UndoItem.PASTE)
        } else if (target != null) {
            add(UndoItem.SELECT_WORD)
        }
        // Only when Case changes something: a lone letter with no capital (ĸ) has nothing to cycle.
        if (LetterCase.hasCase(text) && nextCase() != text) add(UndoItem.CASE)
        if (selected) {
            add(UndoItem.TRANSLATE)
            add(UndoItem.REWRITE)
        } else if (paste) {
            add(UndoItem.PASTE)
        }
        if (!field?.text.isNullOrEmpty()) add(UndoItem.SELECT_ALL)
        if (report) add(UndoItem.REPORT)
    }

    /** Change only cased letters. Leading quotes, uncased scripts and combining marks stay in place. */
    fun nextCase(): String {
        val lower = casing.lower(text)
        val upper = casing.upper(text)
        if (text == upper) return lower
        // Step by code point: letters such as Deseret or Adlam are two chars each. A lower-case letter
        // with no capital (ª, º) is passed over, or Case would change nothing and stick there.
        var first = 0
        var title = ""
        while (first < lower.length) {
            val cp = lower.codePointAt(first)
            if (Character.isLowerCase(cp)) {
                title = titleOf(lower, first, cp)
                if (title != String(Character.toChars(cp))) break
            }
            first += Character.charCount(cp)
        }
        if (first >= lower.length) return if (text == lower) upper else lower
        val size = Character.charCount(lower.codePointAt(first))
        val capitalized = lower.replaceRange(first, first + size, title)
        return when (text) {
            lower -> capitalized
            capitalized -> upper
            else -> lower
        }
    }

    /** The title-case form of the letter [cp] at [at] of [s]: "Ss" for ß, "ǅ" for ǆ. */
    private fun titleOf(s: String, at: Int, cp: Int): String =
        if (Character.charCount(cp) == 1) casing.title(s[at]) else String(Character.toChars(Character.toTitleCase(cp)))
}
