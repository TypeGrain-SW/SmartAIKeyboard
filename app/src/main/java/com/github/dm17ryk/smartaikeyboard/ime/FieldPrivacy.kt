package com.github.dm17ryk.smartaikeyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * How private a field is (#303), from its input type and IME options. Pure, so it can be tested.
 *
 * - [PASSWORD]: a real password (text, web or number password). No tool that reads the field's text,
 *   nothing learned or kept.
 * - [NO_LEARNING]: a field that asks for no learning and no suggestions: a visible password variation
 *   (editors use it to turn suggestions off, such as Telegram's code block) or
 *   [EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING] (a browser's incognito tab, a secret chat). Nothing is
 *   learned or kept, as in [Incognito], but every tool stays: all of them run on the phone, and their
 *   text never leaves it (Dmitry's decision on #303).
 * - [NORMAL]: any other field.
 */
enum class FieldPrivacy {
    NORMAL,
    NO_LEARNING,
    PASSWORD;

    /** The tools that read the field's text ([Tool.ai]: Fix & style, Translate, the one-tap fixes, Draw me) may run. */
    val aiTools: Boolean get() = this != PASSWORD

    /**
     * The keyboard may remember things about this field apart from learning (see [Incognito.rememberAllowed]),
     * and a copy seen in it may be shown and kept as usual. False in both private kinds.
     */
    val remembers: Boolean get() = this == NORMAL

    /** Voice typing (#53) is offered: in every field but a password's. */
    val voice: Boolean get() = this != PASSWORD

    /** [tool] is offered in this field: on the bar and in the tools panel. */
    fun offers(tool: Tool): Boolean = !tool.notForPasswords || this != PASSWORD

    companion object {
        /** The privacy of a field with [inputType] and [imeOptions]; a password variation wins over the flag. */
        fun of(inputType: Int, imeOptions: Int): FieldPrivacy {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val password = when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
            val visiblePassword = inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            return when {
                password -> PASSWORD
                visiblePassword || imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 -> NO_LEARNING
                else -> NORMAL
            }
        }

        fun of(info: EditorInfo?): FieldPrivacy = if (info == null) NORMAL else of(info.inputType, info.imeOptions)

        /**
         * Whether words typed in a field of [inputType] may be corrected: password, e-mail, URL, number
         * and "no suggestions" fields are typed exactly as pressed. Addresses typed in an ordinary text
         * field (a web page's search box) are told by their shape instead ([AutocorrectSession], #411).
         */
        fun allowsCorrection(inputType: Int): Boolean {
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            if (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
            return when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI -> false
                else -> true
            }
        }
    }
}
