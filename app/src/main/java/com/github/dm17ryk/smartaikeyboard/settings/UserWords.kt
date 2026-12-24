package com.github.dm17ryk.smartaikeyboard.settings

/**
 * Where builds before the personal store (#736) kept what the keyboard learned, under the app's files
 * dir: the learned words in userdict/<lang>.txt and the personal model in personal/<lang>.txt. The
 * personal data ([com.github.dm17ryk.smartaikeyboard.store.PersonalData]) takes such files in once and
 * deletes them; nothing writes them any more. The folders stay named for the backup rules.
 */
object UserWords {
    const val DICT_DIR = "userdict"
    const val PERSONAL_DIR = "personal"
}
