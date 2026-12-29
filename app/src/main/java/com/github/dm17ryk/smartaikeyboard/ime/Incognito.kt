package com.github.dm17ryk.smartaikeyboard.ime

import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R

/**
 * Incognito (#36): what the keyboard may learn and keep while the user types. Incognito, switched on
 * from the toolbar or the settings, makes every field like one whose app asks for no learning
 * ([EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING], such as a browser's incognito tab). The on-device AI
 * tools stay available, in incognito and in such fields alike ([FieldPrivacy.NO_LEARNING], #303). Pure,
 * so it can be tested.
 */
object Incognito {

    /**
     * Learning from typing (words, phrases, typos and touches, see [FinalEditLearner]) and the debug log:
     * only in a field that allows corrections ([correctionEnabled]), with "Learn from my typing" on
     * ([learnFromTyping]), outside [incognito], and when the field's [imeOptions] do not ask for no learning.
     */
    fun learningAllowed(correctionEnabled: Boolean, learnFromTyping: Boolean, imeOptions: Int, incognito: Boolean): Boolean =
        correctionEnabled && learnFromTyping && !incognito &&
            imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0

    /**
     * What the keyboard keeps apart from learning: recent emoji, the language per app, the picture choices
     * per app, the recent Translate pairs and new copies in the clipboard history. Never for a
     * [privateField] (passwords, fields that ask for no learning), and never in [incognito].
     */
    fun rememberAllowed(privateField: Boolean, incognito: Boolean): Boolean = !privateField && !incognito

    /**
     * Whether a copy made at [copiedAt] may join the clipboard history: never while [incognito] is on,
     * and never when it was made before incognito was last switched off ([incognitoEndedAt]): the
     * keyboard may first see a copy long after it was made (it does not watch the clipboard while hidden).
     */
    fun keepCopy(copiedAt: Long, incognito: Boolean, incognitoEndedAt: Long): Boolean =
        !incognito && copiedAt > incognitoEndedAt

    /** The short line shown when incognito is switched [on] or off. */
    @StringRes
    fun note(on: Boolean): Int = if (on) R.string.incognito_on_note else R.string.incognito_off_note
}
