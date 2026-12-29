package com.github.dm17ryk.smartaikeyboard.translate

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ime.withoutAddresses
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Google ML Kit's on-device translation (#149). The text is translated on the phone; each language needs
 * a pack (about 30 MB) that ML Kit downloads from Google, and this class downloads one only when the
 * user taps Download ([download]). Never call [translate] before [missing] says nothing is missing.
 */
class MlKitTranslator(private val context: Context) : Translator {
    private val manager by lazy { RemoteModelManager.getInstance() }
    private var client: com.google.mlkit.nl.translate.Translator? = null
    private var clientPair: Pair<String, String>? = null
    /** Bumped for every run and cancel, so an older run's result is dropped. */
    private var generation = 0

    override fun translate(from: String?, to: String, text: String, listener: Translator.Listener) {
        val source = from?.let { TranslateLanguage.fromLanguageTag(it) }
        val target = TranslateLanguage.fromLanguageTag(to)
        if (source == null || target == null) {
            listener.onError(context.getString(R.string.panel_no_pack))
            return
        }
        val run = ++generation
        clientFor(source, target).translate(text)
            .addOnSuccessListener { answer -> if (run == generation) listener.onDone(answer, context.getString(R.string.panel_on_phone)) }
            .addOnFailureListener { e ->
                DebugLog.event("translate_failed", "message" to withoutAddresses(e.message.orEmpty()))
                if (run == generation) listener.onError(context.getString(R.string.panel_translate_failed))
            }
    }

    override fun cancel() {
        generation++
    }

    override fun close() {
        cancel()
        client?.close()
        client = null
        clientPair = null
    }

    /** One client per pair: a new pair closes the old one. */
    private fun clientFor(source: String, target: String): com.google.mlkit.nl.translate.Translator {
        val pair = source to target
        client?.takeIf { clientPair == pair }?.let { return it }
        client?.close()
        val options = TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
        return Translation.getClient(options).also { client = it; clientPair = pair }
    }

    /**
     * Which of [codes] have no pack on the phone yet; [done] gets them in order (empty: ready). English is
     * built in, so it is never checked or missing.
     */
    fun missing(codes: List<String>, done: (List<String>) -> Unit) {
        val wanted = TranslateLogic.remotePacks(codes)
        if (wanted.isEmpty()) return done(emptyList())
        val have = BooleanArray(wanted.size)
        var left = wanted.size
        wanted.forEachIndexed { i, code ->
            manager.isModelDownloaded(model(code))
                .addOnSuccessListener { have[i] = it }
                .addOnCompleteListener {
                    if (--left == 0) done(wanted.filterIndexed { j, _ -> !have[j] })
                }
        }
    }

    /** See [MlKitTranslator.Companion.download]. */
    fun download(codes: List<String>, wifiOnly: Boolean, done: (String?) -> Unit) = Companion.download(codes, wifiOnly, done)

    companion object {
        /**
         * The downloads running now, per pack (the panel and Settings may both ask for one). They run in
         * one process and share it.
         */
        private val downloading = HashMap<String, Int>()
        private val watchers = LinkedHashSet<() -> Unit>()

        /** The packs being downloaded now, from the panel or from Settings. */
        fun downloadingNow(): Set<String> = downloading.keys.toSet()

        /** [watcher] is called on the main thread when a pack download starts or ends. */
        fun watch(watcher: () -> Unit) {
            watchers += watcher
        }

        fun unwatch(watcher: () -> Unit) {
            watchers -= watcher
        }

        private fun changed() = watchers.toList().forEach { it() }

        /**
         * Downloads the packs for [codes] from Google: only on the user's tap, in the panel or in Settings.
         * [wifiOnly] waits for Wi-Fi. [done] gets null when all of them are on the phone, or what went
         * wrong. ML Kit reports no progress and cannot cancel a download.
         */
        fun download(codes: List<String>, wifiOnly: Boolean, done: (String?) -> Unit) {
            val packs = TranslateLogic.remotePacks(codes)
            if (packs.isEmpty()) return done(null)
            val manager = RemoteModelManager.getInstance()
            val conditions = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
            var left = packs.size
            var error: String? = null
            for (code in packs) downloading[code] = (downloading[code] ?: 0) + 1
            changed()
            for (code in packs) {
                manager.download(model(code), conditions)
                    .addOnFailureListener { e -> error = e.message ?: "the download failed" }
                    .addOnCompleteListener {
                        val runs = (downloading[code] ?: 1) - 1
                        if (runs > 0) downloading[code] = runs else downloading.remove(code)
                        if (--left == 0) done(error)
                        changed()
                    }
            }
        }

        /** What the status line says of an ML Kit answer; Google's badge stands at its end (#917). */
        const val NOTE = "On this phone"

        /** The languages ML Kit has packs for, as lower-case codes. */
        fun languages(): Set<String> = TranslateLanguage.getAllLanguages().map { it.lowercase() }.toSet()

        /**
         * The packs on the phone; [done] gets their language codes, or null when the list cannot be read.
         * ML Kit lists built-in English too; it is left out, since it cannot be deleted.
         */
        fun downloaded(done: (List<String>?) -> Unit) {
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java)
                .addOnSuccessListener { models -> done(TranslateLogic.remotePacks(models.map { it.language }).sorted()) }
                .addOnFailureListener { done(null) }
        }

        /** Deletes the pack for [code]; [done] gets null, or what went wrong. */
        fun delete(code: String, done: (String?) -> Unit) {
            RemoteModelManager.getInstance().deleteDownloadedModel(model(code))
                .addOnSuccessListener { done(null) }
                .addOnFailureListener { e -> done(e.message ?: "could not delete it") }
        }

        /** Never for English ([TranslateLogic.BUILT_IN_PACK]): ML Kit's reference says not to make one. */
        private fun model(code: String) = TranslateRemoteModel.Builder(code).build()
    }
}
