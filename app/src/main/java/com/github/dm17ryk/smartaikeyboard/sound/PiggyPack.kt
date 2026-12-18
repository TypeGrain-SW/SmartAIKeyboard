package com.github.dm17ryk.smartaikeyboard.sound

import com.github.dm17ryk.smartaikeyboard.R

/** Owner-recorded mono Vorbis takes (#529). The resource references also keep them in shrunk builds. */
internal object PiggyPack {
    val takes = mapOf(
        KeySound.LETTER to intArrayOf(
            R.raw.piggy_letter_01, R.raw.piggy_letter_02, R.raw.piggy_letter_03,
            R.raw.piggy_letter_04, R.raw.piggy_letter_05, R.raw.piggy_letter_06,
            R.raw.piggy_letter_07, R.raw.piggy_letter_08, R.raw.piggy_letter_09,
        ),
        KeySound.SPACE to intArrayOf(R.raw.piggy_space_01, R.raw.piggy_space_02, R.raw.piggy_space_03),
        KeySound.DELETE to intArrayOf(R.raw.piggy_delete_01, R.raw.piggy_delete_02, R.raw.piggy_delete_03),
        KeySound.ENTER to intArrayOf(R.raw.piggy_enter_01),
    )

    /** Shift, mode and emoji share the letter pool. The pack has no key-up or entrance noise. */
    fun sample(kind: KeySound): KeySound? = when (kind) {
        KeySound.FUNCTION -> KeySound.LETTER
        KeySound.RELEASE, KeySound.SNAP -> null
        else -> kind
    }
}
