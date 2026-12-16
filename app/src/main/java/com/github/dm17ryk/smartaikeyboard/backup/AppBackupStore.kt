package com.github.dm17ryk.smartaikeyboard.backup

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.settings.UserWords
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import java.io.File
import java.io.IOException

/**
 * The app's own settings and word files, as [BackupContents] reads and restores them (#58).
 * [writeText] writes one staging file; a test replaces it to fail halfway.
 */
class AppBackupStore(
    context: Context,
    private val writeText: (File, String) -> Unit = { file, text -> file.writeText(text, Charsets.UTF_8) },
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

    override fun wordFiles(dir: String): Map<String, String> =
        File(app.filesDir, dir).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(TXT) && BackupFile.isLanguageCode(it.name.removeSuffix(TXT)) }
            .sortedBy { it.name }
            .associate { it.name.removeSuffix(TXT) to it.readText(Charsets.UTF_8) }

    override fun replaceWordFiles(dir: String, files: Map<String, String>) {
        val folder = File(app.filesDir, dir)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot make $dir")
        // Staging files a restore stopped halfway (the app killed mid-write) left behind.
        folder.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(STAGING) }.forEach { it.delete() }
        files.forEach { (lang, text) ->
            require(BackupFile.isLanguageCode(lang)) { "language code" }
            val file = File(folder, lang + TXT)
            val tmp = File(folder, lang + STAGING)
            try {
                writeText(tmp, text)
                // A half-written file never replaces a whole one.
                if (!tmp.renameTo(file) && !(file.delete() && tmp.renameTo(file))) throw IOException("cannot write $dir/$lang")
            } finally {
                // Gone after the rename; after any failure (a full disk too) the half-written file goes
                // before the rollback, which only writes .txt files and needs the space.
                tmp.delete()
            }
        }
        folder.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(TXT) && it.name.removeSuffix(TXT) !in files }
            .forEach { if (!it.delete()) throw IOException("cannot delete $dir/${it.name}") }
    }

    override fun hasPhoto(): Boolean = BackdropPhoto.exists(app)

    companion object {
        private const val TXT = ".txt"
        private const val STAGING = ".restore.tmp"

        /**
         * The backup of this phone now, read while no keyboard write can land halfway; with [move], the
         * move's to the new application id (#456, [BackupContents.moveExtras]).
         */
        fun collect(context: Context, now: Long = System.currentTimeMillis(), move: Boolean = false): BackupData = synchronized(UserWords.LOCK) {
            BackupContents.collect(AppBackupStore(context), BuildConfig.VERSION_CODE.toLong(), BuildConfig.VERSION_NAME, now, move)
        }

        /**
         * Restores [plan], all or nothing, under the lock the keyboard's word writes take. The stamp
         * after it makes the keyboard drop what it holds and read the restored words, and drops every
         * word write it queued before, so none can bring the old words back (see UserWords.writeIfUnchanged).
         */
        fun restore(context: Context, plan: RestorePlan) = synchronized(UserWords.LOCK) {
            try {
                BackupContents.apply(AppBackupStore(context), plan)
            } finally {
                TypingPrefs(context).markDictionaryChanged()
            }
        }
    }
}
