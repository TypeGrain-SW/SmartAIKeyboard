package com.github.dm17ryk.smartaikeyboard.llm

import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogModel
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Https
import org.json.JSONObject
import java.net.URI
import java.net.URISyntaxException

/**
 * A model the keyboard can run (#327): the built-in default ([DEFAULT], Gemma 4 E4B from [LlmModel]),
 * or one the user added from a file or a link. Kept in [ModelRegistry].
 */
data class ModelEntry(
    val id: String,
    val name: String,
    /** The file's name in the models folder. */
    val fileName: String,
    val sizeBytes: Long,
    /** "Q4_0", "Q4_K_M"... ([Gguf.quantisation]). */
    val quantisation: String,
    /** The longest context the model was trained for; 0 when unknown. The keyboard uses at most [LlmService]'s 2048. */
    val contextLength: Long,
    val architecture: String,
    /** Where it came from: the picked file's name or the download link. */
    val source: String,
    /** The file's SHA-256, lowercase hex. */
    val sha256: String,
    val format: ChatFormat,
    val license: String = "",
    /** When it was added, in ms since 1970; 0 when not known (models added before the catalogue). */
    val addedAt: Long = 0,
    /** Marks from the catalogue it came from ("vision", "tools", "thinking"); empty for a picked file. */
    val tags: List<String> = emptyList(),
) {
    val builtIn: Boolean get() = id == DEFAULT.id

    /** The first characters of [sha256], enough to tell two files apart in a log. */
    val shaPrefix: String get() = sha256.take(SHA_PREFIX)

    /**
     * The repository's name ("MiniCPM5 15B A2.5B") for a model downloaded from Hugging Face, read from
     * its [source] link (#341); null for a picked file or another site.
     */
    val repoName: String? get() = hfRepo(source)?.let { CatalogModel.displayName(it.substringAfter('/')) }

    /**
     * The name the model is shown by (#341): a Hugging Face download's repository and quantisation
     * ("MiniCPM5 15B A2.5B · Q4_K_M"), else [name], the name in its file. Worked out from [source], so
     * the models listed before it came are titled the same way.
     */
    val displayName: String get() = repoName?.let { repo ->
        listOf(repo, quantisation).filter { it.isNotBlank() && it != Gguf.UNKNOWN_QUANT }.joinToString(" · ")
    } ?: name

    /** [name], the name in the file, when the model is shown by another one: kept as a detail. */
    val nameInFile: String? get() = repoName?.let { repo -> name.takeIf { it.isNotBlank() && !it.equals(repo, ignoreCase = true) } }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("file", fileName).put("size", sizeBytes)
        .put("quant", quantisation).put("ctx", contextLength).put("arch", architecture)
        .put("source", source).put("sha256", sha256).put("format", format.name)
        .put("added", addedAt).put("tags", org.json.JSONArray(tags))

    companion object {
        const val SHA_PREFIX = 12

        /** The default: the model the keyboard was tuned on (#127), downloaded by [ModelStore]. */
        val DEFAULT: ModelEntry = LlmModel.GEMMA4_E4B.let { m ->
            ModelEntry(
                id = m.id, name = m.title, fileName = m.fileName, sizeBytes = m.sizeBytes, quantisation = "Q4_0",
                contextLength = 0, architecture = "gemma4", source = "Typegrain (Hugging Face, unsloth)",
                sha256 = m.sha256, format = m.format, license = m.license,
            )
        }

        /** An entry saved by [toJson], or null when it is damaged or names a format this build lacks. */
        fun fromJson(o: JSONObject): ModelEntry? {
            val format = ChatFormat.byName(o.optString("format")) ?: return null
            return try {
                ModelEntry(
                    id = o.getString("id"), name = o.getString("name"), fileName = o.getString("file"),
                    sizeBytes = o.getLong("size"), quantisation = o.optString("quant", "unknown"),
                    contextLength = o.optLong("ctx", 0), architecture = o.optString("arch"),
                    source = o.optString("source"), sha256 = o.getString("sha256"), format = format,
                    addedAt = o.optLong("added", 0),
                    tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
                )
            } catch (e: org.json.JSONException) {
                null
            }
        }

        /** The id of a user model: from its file's hash, so the same file added twice is the same model. */
        fun userId(sha256: String) = "user-${sha256.take(SHA_PREFIX)}"

        /**
         * The repository ("openbmb/MiniCPM5-15B-A2.5B-GGUF") of a Hugging Face file download link
         * ("https://huggingface.co/<owner>/<repo>/resolve/<revision>/<file>"), or null for anything else.
         */
        fun hfRepo(source: String): String? {
            val uri = try {
                URI(source.trim())
            } catch (e: URISyntaxException) {
                return null
            }
            if (!uri.scheme.equals("https", ignoreCase = true) || !uri.host.equals(Https.HF_HOST, ignoreCase = true)) return null
            val parts = uri.path.orEmpty().split('/').drop(1)
            val (owner, repo, resolve) = parts.take(HF_FILE_AT).takeIf { it.size == HF_FILE_AT } ?: return null
            val fileGiven = parts.size > HF_FILE_AT + 1 && parts.last().isNotBlank()
            return if (resolve == "resolve" && owner.isNotBlank() && repo.isNotBlank() && fileGiven) "$owner/$repo" else null
        }

        /** In a file link's path: the owner, the repository and "resolve"; then the revision and the file. */
        private const val HF_FILE_AT = 3
    }
}

/**
 * Whether a model of a given size may be added or run on this phone (#327): room on the storage for
 * the file with some to spare, and memory for the weights. A [ModelProblem], worded by the Models page.
 */
object ModelLimits {
    /** Room left for the phone after the model, as for the default model's download ([ModelStore]). */
    const val SPARE_BYTES = 1L shl 30

    /**
     * The largest share of the phone's memory a model file may take. The weights are mapped into
     * memory whole and the keyboard, the app being typed in and Android need the rest; above this the
     * model process is killed while loading or the phone starts closing apps. The default model (4.8 GB)
     * runs on phones with 8 GB, which Android reports as about 7.5 GB: 0.75 keeps it, and stops a
     * 7 GB file there.
     */
    const val MAX_RAM_SHARE = 0.75

    /** Why a model of [sizeBytes] cannot be stored with [freeBytes] free, or null when it fits. */
    fun spaceProblem(sizeBytes: Long, freeBytes: Long): ModelProblem? =
        if (freeBytes < sizeBytes + SPARE_BYTES) ModelProblem.NoSpace(sizeBytes, freeBytes) else null

    /** Why a model of [sizeBytes] is too big for [totalRamBytes] of memory, or null when it may run. */
    fun memoryProblem(sizeBytes: Long, totalRamBytes: Long): ModelProblem? =
        if (totalRamBytes > 0 && sizeBytes > totalRamBytes * MAX_RAM_SHARE) ModelProblem.TooBig(sizeBytes, totalRamBytes) else null

    /** The first of [spaceProblem] (unless [stored] already) and [memoryProblem], or null when both are fine. */
    fun problem(sizeBytes: Long, freeBytes: Long, totalRamBytes: Long, stored: Boolean = false): ModelProblem? =
        (if (stored) null else spaceProblem(sizeBytes, freeBytes)) ?: memoryProblem(sizeBytes, totalRamBytes)
}
