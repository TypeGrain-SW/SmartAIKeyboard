package com.github.dm17ryk.smartaikeyboard.backup

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import java.io.BufferedReader
import java.io.IOException
import java.io.StringReader

/**
 * The app's own settings and personal data, as [BackupContents] reads and restores them (#58). The
 * words and models come from their one owner ([PersonalData], #736), on its thread: the calls block the
 * caller, which is never the main thread (BackupFlow's and the move's workers). [importAll] is the
 * owner's import; a test replaces it to fail.
 */
class AppBackupStore(
    context: Context,
    private val importAll: (Map<String, LearnedWords>, Map<String, PersonalModel>, Map<String, LearnedCapitals>) -> Boolean =
        { words, models, capitals -> PersonalData.of(context).importAll(words, models, capitals) },
) : BackupStore {
    private val app = context.applicationContext

    override fun prefs(file: String): Map<String, Any?> = app.getSharedPreferences(file, Context.MODE_PRIVATE).all

    override fun editPrefs(file: String, remove: Set<String>, put: Map<String, Any>) {
        val editor = app.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
        // Key by key, not clear(): the keyboard's listeners hear each setting that changed.
        remove.forEach { editor.remove(it) }
        put.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> throw IOException("$file/$key: not a setting value")
            }
        }
        if (!editor.commit()) throw IOException("cannot write $file")
    }

    /**
     * What was learned is saved first, then read in the text formats, by language (only codes a backup
     * takes). Words that cannot be read are [BackupProblem.WORDS_UNREADABLE] (#751).
     */
    override fun wordTexts(): WordTexts = texts(keepLeft = false)

    override fun rollbackTexts(): WordTexts = texts(keepLeft = true)

    private fun texts(keepLeft: Boolean): WordTexts {
        val (words, models) = try {
            PersonalData.of(app).exportTexts(keepLeft)
        } catch (e: IOException) {
            throw BackupException(BackupProblem.WORDS_UNREADABLE, "learned words not read", e)
        }
        return WordTexts(words.filterKeys(BackupFile::isLanguageCode), models.filterKeys(BackupFile::isLanguageCode))
    }

    /**
     * Read with the keyboard's own readers, then put in the personal store in one transaction. A text
     * file left stays ([restored] deletes it once the whole restore is written).
     */
    override fun replaceWordTexts(texts: WordTexts) {
        val langs = texts.words.keys + texts.learned.keys
        langs.forEach { require(BackupFile.isLanguageCode(it)) { "language code" } }
        val models = texts.learned.mapValues { (lang, text) -> PersonalModel.load(lang, BufferedReader(StringReader(text))) }
        val words = texts.words.mapValues { (_, text) -> LearnedWords.parse(text) }
        // The capitals ride in the model's text, as `k` lines (#679): the model's reader skips them.
        val capitals = texts.learned.mapValues { (_, text) -> LearnedCapitals().load(LearnedCapitals.parse(text)) }
        if (!importAll(words, models, capitals)) throw IOException("the personal store did not take the words")
    }

    /**
     * The restore is written whole: a text file of an older version still there goes, never to be taken
     * in over it, with any temporary file beside it.
     */
    override fun restored() = PersonalData.of(app).deleteTextsLeft()

    override fun hasPhoto(): Boolean = BackdropPhoto.exists(app)

    /** On the personal data's thread ([PersonalData.exclusive]): a restore reads, writes and rolls back in one step. */
    override fun <T> exclusive(work: () -> T): T = PersonalData.of(app).exclusive(work)

    companion object {
        /**
         * The backup of this phone now; with [move], the move's to the new application id (#456,
         * [BackupContents.moveExtras]). Never on the main thread: it waits for the personal data's owner.
         */
        fun collect(context: Context, now: Long = System.currentTimeMillis(), move: Boolean = false): BackupData =
            BackupContents.collect(AppBackupStore(context), BuildConfig.VERSION_CODE.toLong(), BuildConfig.VERSION_NAME, now, move)

        /**
         * Restores [plan], all or nothing. The words go in on the personal data's thread, so no save of
         * the keyboard lands halfway; the owner lets go of what it held, and the stamp after it makes the
         * keyboard read the restored words. Never on the main thread.
         */
        fun restore(context: Context, plan: RestorePlan) {
            try {
                BackupContents.apply(AppBackupStore(context), plan)
            } finally {
                TypingPrefs(context).markDictionaryChanged()
            }
        }
    }
}
