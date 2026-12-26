package com.github.dm17ryk.smartaikeyboard.llm.download

import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Why a download stopped; each can be retried. The Downloads page words it (#775). */
enum class Failure {
    NO_SPACE,
    NETWORK_LOST,
    FILE_CHANGED,
    NEEDS_TOKEN,
    GONE,
    SERVER,
    DAMAGED,
    /** The file arrived whole but is not a model the keyboard can run; [DownloadItem.problem] says why. */
    REFUSED,
}

/**
 * One model file being downloaded, or downloaded (#327). [totalBytes] is -1 while not known (a link,
 * before the server answers). The part downloaded so far is a file of its own ([DownloadQueue.partFile]).
 */
data class DownloadItem(
    val id: String,
    /** The model's name for people ("Qwen2.5 1.5B Instruct"). */
    val name: String,
    /** The file's name on the server ("Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"). */
    val fileName: String,
    val url: String,
    val totalBytes: Long,
    val sha256: String? = null,
    val quant: String = "",
    val tags: List<String> = emptyList(),
    val state: State = State.QUEUED,
    val doneBytes: Long = 0,
    val bytesPerSecond: Long = 0,
    val failure: Failure? = null,
    /**
     * The model it became, when [State.DONE]. For [State.FAILED], the sentence an older build saved about
     * [failure] (#775): shown as it is only when [failure] or [problem] does not say more.
     */
    val message: String = "",
    /** Why the file was refused ([Failure.REFUSED]), worded by the Downloads page (#775). */
    val problem: ModelProblem? = null,
    /** The server's ETag or Last-Modified when the download began: a resume asks for the same file. */
    val validator: String? = null,
    val finishedAt: Long = 0,
) {
    enum class State {
        QUEUED,
        RUNNING,
        PAUSED,
        /** Connected over mobile data the user did not allow. */
        WAITING_WIFI,
        /** No connection. */
        WAITING_NETWORK,
        /** Whole: its hash and header are being checked before it is listed. */
        CHECKING,
        FAILED,
        DONE,
    }

    /** Still to finish: queued, running, waiting or being checked. */
    val active: Boolean get() = state in ACTIVE

    /** 0-100, or -1 while the size is not known. */
    val percent: Int get() = if (totalBytes > 0) (doneBytes * PERCENT / totalBytes).toInt().coerceIn(0, PERCENT) else -1

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("file", fileName).put("url", url).put("total", totalBytes)
        .put("sha256", sha256 ?: "").put("quant", quant).put("tags", JSONArray(tags)).put("state", state.name)
        .put("done", doneBytes).put("failure", failure?.name ?: "").put("message", message)
        .put("problem", problem?.toJson() ?: JSONObject.NULL)
        .put("validator", validator ?: "").put("finished", finishedAt)

    companion object {
        private const val PERCENT = 100
        private val ACTIVE = setOf(State.QUEUED, State.RUNNING, State.WAITING_WIFI, State.WAITING_NETWORK, State.CHECKING)

        fun fromJson(o: JSONObject): DownloadItem? = try {
            DownloadItem(
                id = o.getString("id"), name = o.getString("name"), fileName = o.getString("file"), url = o.getString("url"),
                totalBytes = o.optLong("total", -1), sha256 = o.optString("sha256").ifEmpty { null }, quant = o.optString("quant"),
                tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
                state = State.valueOf(o.getString("state")), doneBytes = o.optLong("done"),
                failure = o.optString("failure").ifEmpty { null }?.let { name -> Failure.entries.firstOrNull { it.name == name } },
                message = o.optString("message"), problem = ModelProblem.fromJson(o.optJSONObject("problem")), validator = o.optString("validator").ifEmpty { null },
                finishedAt = o.optLong("finished"),
            )
        } catch (e: JSONException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
