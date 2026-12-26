package com.github.dm17ryk.smartaikeyboard.llm

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * The models the keyboard can run (#327): the built-in default first, then the ones the user added,
 * and which of them the Fix & style panel and the one-tap tools use. Kept in [ModelStore.PREFS] (out of
 * backup, kept by Restore defaults), the user's files in [USER_DIR] of the models folder.
 *
 * The chosen model falls back to the default when its file is gone, and when it failed to load or took
 * the model process down ([fallBack]); [notice] then says why, once.
 */
class ModelRegistry(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(ModelStore.PREFS, Context.MODE_PRIVATE)
    private val store by lazy { ModelStore(app) }

    /** Where the user's models are stored. */
    val userDir: File get() = File(ModelStore.dir(app), USER_DIR)

    /** The user's models, oldest first. */
    fun users(): List<ModelEntry> {
        val saved = prefs.getString(KEY_USERS, null) ?: return emptyList()
        return try {
            val array = JSONArray(saved)
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(ModelEntry::fromJson) }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    /** The default, then the user's models. */
    fun all(): List<ModelEntry> = listOf(ModelEntry.DEFAULT) + users()

    fun byId(id: String?): ModelEntry? = all().firstOrNull { it.id == id }

    fun file(entry: ModelEntry): File =
        if (entry.builtIn) store.file(LlmModel.GEMMA4_E4B) else File(userDir, entry.fileName)

    /** Whether [entry]'s file is on the phone, whole (the default's also checked: [ModelStore.State.Ready]). */
    fun ready(entry: ModelEntry): Boolean =
        if (entry.builtIn) store.state(LlmModel.GEMMA4_E4B) == ModelStore.State.Ready else file(entry).length() == entry.sizeBytes

    /** The model the panel runs: the chosen one while its file is there, else the default. */
    fun active(): ModelEntry {
        val chosen = byId(prefs.getString(KEY_ACTIVE, null)) ?: return ModelEntry.DEFAULT
        return if (chosen.builtIn || ready(chosen)) chosen else ModelEntry.DEFAULT
    }

    /**
     * What a run of [entry] needs: its file, its chat format and its context (#341). The one place the
     * Fix & style panel, AI translation and the On-device AI page's Try it get them from.
     */
    fun runOf(entry: ModelEntry): ModelRun = ModelRun(
        entry = entry,
        path = file(entry).path,
        format = entry.format,
        contextTokens = entry.contextLength.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
    )

    /** [runOf] the model the panel runs ([active]). */
    fun activeRun(): ModelRun = runOf(active())

    /** Makes [id] the model the panel runs; false when there is no such model. */
    fun choose(id: String): Boolean = synchronized(LOCK) {
        if (byId(id) == null) return false
        prefs.edit().putString(KEY_ACTIVE, id).remove(KEY_NOTICE).apply()
        return true
    }

    fun resetToDefault() = choose(ModelEntry.DEFAULT.id)

    /** Adds [entry] (its file already in [userDir]), or replaces the one with its id. */
    fun add(entry: ModelEntry) {
        require(!entry.builtIn) { "the default model is not added" }
        synchronized(LOCK) {
            val kept = users().filter { it.id != entry.id } + entry
            prefs.edit().putString(KEY_USERS, JSONArray(kept.map { it.toJson() }).toString()).apply()
        }
    }

    /** Deletes a user's model and its file; the default comes back if it was the chosen one. */
    fun delete(id: String) {
        val entry = synchronized(LOCK) {
            val all = users()
            val entry = all.firstOrNull { it.id == id } ?: return
            val edit = prefs.edit().putString(KEY_USERS, JSONArray(all.filter { it.id != id }.map { it.toJson() }).toString())
            if (prefs.getString(KEY_ACTIVE, null) == id) edit.remove(KEY_ACTIVE)
            edit.apply()
            entry
        }
        file(entry).delete()
    }

    /**
     * [failed] could not run ([why]: it did not load, or the model process stopped with it): the default
     * is chosen again and [notice] says so. The default's own failures change nothing. Returns the
     * notice in English for the keyboard, or null when nothing changed. It is saved as a value (#775), so
     * the Models page words it in the language of the day it is shown.
     */
    fun fallBack(failed: ModelEntry, why: LlmFailure): String? = synchronized(LOCK) {
        if (failed.builtIn || prefs.getString(KEY_ACTIVE, null) != failed.id) return null
        val saved = JSONObject().put(NOTICE_NAME, failed.displayName).put(NOTICE_WHY, why.toJson())
        prefs.edit().remove(KEY_ACTIVE).putString(KEY_NOTICE, saved.toString()).apply()
        return fallbackNotice(failed.displayName, why.english)
    }

    /**
     * Why the chosen model went back to the default ([name] and [why]), until the user chooses again or
     * [clearNotice]. [legacy] is the English sentence an older build saved (#775): shown as it is.
     */
    data class Notice(val name: String = "", val why: LlmFailure? = null, val legacy: String? = null)

    /** The notice saved by [fallBack], or null. */
    val notice: Notice? get() {
        val saved = prefs.getString(KEY_NOTICE, null)?.takeIf { it.isNotBlank() } ?: return null
        val o = try {
            JSONObject(saved)
        } catch (e: JSONException) {
            return Notice(legacy = saved)
        }
        val name = o.optString(NOTICE_NAME)
        return if (name.isEmpty()) Notice(legacy = saved) else Notice(name, LlmFailure.fromJson(o.optJSONObject(NOTICE_WHY)))
    }

    fun clearNotice() = prefs.edit().remove(KEY_NOTICE).apply()

    /** Whether a file with [sha256] was added already. */
    fun hasFile(sha256: String) = users().any { it.sha256 == sha256 }

    companion object {
        /** The folder for the user's models, inside the models folder. */
        const val USER_DIR = "user"

        /**
         * Every change to the list or the chosen model reads and rewrites whole values; one lock for all
         * registries (the Models page, an import's worker, the keyboard) keeps two changes from losing one.
         */
        private val LOCK = Any()
        private const val KEY_USERS = "user_models"
        private const val KEY_ACTIVE = "active_model"
        private const val KEY_NOTICE = "fallback_notice"
        private const val NOTICE_NAME = "name"
        private const val NOTICE_WHY = "why"

        /** "Qwen could not run, so the keyboard is back on Gemma 4 E4B. The model did not load. …" */
        fun fallbackNotice(name: String, why: String) =
            "$name could not run, so the keyboard is back on ${ModelEntry.DEFAULT.name}. ${why.trim()}".trim()
    }
}
