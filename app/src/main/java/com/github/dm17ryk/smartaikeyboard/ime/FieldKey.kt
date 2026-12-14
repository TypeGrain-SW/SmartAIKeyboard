package com.github.dm17ryk.smartaikeyboard.ime

import android.view.inputmethod.EditorInfo

/**
 * What tells one text field from another when its input restarts (#427): the app, the view's id and
 * name, and the kind of text it takes. A restart (`restarting` = true) comes from the same view, and is
 * usually the same field: an app that empties its field after Send often restarts it. It can also be
 * another field (Compose hosts all the fields of a screen in one view): one that differs in any of
 * these is another field. Two fields alike in all of them cannot be told apart.
 */
internal data class FieldKey(
    val packageName: String?,
    val fieldId: Int,
    val fieldName: String?,
    val inputType: Int,
) {
    companion object {
        /** The key of [info]'s field; null with no field. */
        fun of(info: EditorInfo?): FieldKey? =
            info?.let { FieldKey(it.packageName, it.fieldId, it.fieldName, it.inputType) }
    }
}
