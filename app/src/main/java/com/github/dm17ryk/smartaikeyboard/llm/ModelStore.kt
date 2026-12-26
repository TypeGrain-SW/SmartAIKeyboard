package com.github.dm17ryk.smartaikeyboard.llm

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Where downloaded models live and how they get there. The system DownloadManager fetches the file into
 * the app's own storage (it resumes after a lost connection and shows a notification), then the file is
 * checked against the catalog's size and SHA-256 before the model may load. Uninstalling removes it.
 */
class ModelStore(context: Context) {
    sealed interface State {
        data object Missing : State
        data class Downloading(val done: Long, val total: Long) : State
        data object Checking : State
        data object Ready : State
        data class Failed(val problem: ModelProblem) : State
    }

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val downloads = app.getSystemService(DownloadManager::class.java)
    private val dir = ModelStore.dir(app)

    fun file(model: LlmModel) = File(dir, model.fileName)

    fun state(model: LlmModel): State {
        downloadId(model)?.let { id -> return downloadState(model, id) }
        val file = file(model)
        return when {
            prefs.getBoolean(verifiedKey(model), false) && file.length() == model.sizeBytes -> State.Ready
            file.exists() && file.length() == model.sizeBytes -> State.Checking
            else -> State.Missing
        }
    }

    /** Starts the download. Free space is checked first, so a full phone gets a clear message. */
    fun download(model: LlmModel): State {
        dir.mkdirs()
        val free = dir.usableSpace
        if (free < model.sizeBytes + SPARE_BYTES) {
            return State.Failed(ModelProblem.NoSpaceForDefault(model.sizeBytes, free))
        }
        delete(model)
        val request = DownloadManager.Request(Uri.parse(model.url))
            .setTitle("${model.title} for Typegrain")
            .setDescription("On-device language model, ${gb(model.sizeBytes)}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            // The Downloads page's mobile data setting (#327): Wi-Fi only unless the user allowed it.
            .setAllowedOverMetered(com.github.dm17ryk.smartaikeyboard.llm.download.DownloadPrefs.allowMobileData(app))
            .setDestinationUri(Uri.fromFile(file(model)))
        prefs.edit().putLong(idKey(model), downloads.enqueue(request)).apply()
        return State.Downloading(0, model.sizeBytes)
    }

    /**
     * Checks a finished download's SHA-256 (a few seconds of reading; call off the main thread).
     * True when the model may load; a mismatching file is deleted.
     */
    fun verify(model: LlmModel): Boolean {
        val file = file(model)
        val ok = file.length() == model.sizeBytes && sha256(file) == model.sha256
        if (ok) prefs.edit().putBoolean(verifiedKey(model), true).apply() else delete(model)
        return ok
    }

    fun delete(model: LlmModel) {
        downloadId(model)?.let { downloads.remove(it) }
        prefs.edit().remove(idKey(model)).remove(verifiedKey(model)).apply()
        file(model).delete()
    }

    private fun downloadState(model: LlmModel, id: Long): State {
        downloads.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (!c.moveToFirst()) {
                prefs.edit().remove(idKey(model)).apply()
                return State.Missing
            }
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    prefs.edit().remove(idKey(model)).apply()
                    State.Checking
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    delete(model)
                    State.Failed(ModelProblem.DownloadFailed(reason))
                }
                else -> State.Downloading(done, model.sizeBytes)
            }
        }
    }

    private fun downloadId(model: LlmModel) = prefs.getLong(idKey(model), -1L).takeIf { it >= 0 }
    private fun idKey(model: LlmModel) = "download_${model.id}"
    private fun verifiedKey(model: LlmModel) = "verified_${model.id}"

    companion object {
        /**
         * The models folder (external files, or internal files when there is no external storage) and
         * the prefs with download ids and checks. Both stay out of backup and device transfer: a model is
         * gigabytes, far over the backup quota, and the ids mean nothing on another phone.
         */
        const val DIR = "models"
        const val PREFS = "llm_models"

        /** The models folder; the user's own models (#327) live in its [ModelRegistry.USER_DIR]. */
        fun dir(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, DIR)

        /** Room left for the phone after the model, so a download never fills it to the last byte. */
        private const val SPARE_BYTES = ModelLimits.SPARE_BYTES

        fun gb(bytes: Long) = "%.1f GB".format(bytes / 1e9)

        /** "4.8 GB", or "386 MB" for a file under a gigabyte (a small model, #327). */
        fun size(bytes: Long) = if (bytes >= 1_000_000_000L) gb(bytes) else "%d MB".format((bytes + 500_000) / 1_000_000)

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
