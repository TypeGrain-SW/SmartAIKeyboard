package com.github.dm17ryk.smartaikeyboard.llm

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Copies one picked model file at a time into the app (#327), off the main thread, and keeps how it
 * goes for the Models page to show: the page may be rebuilt (a rotation) while a file of gigabytes is
 * copied. See [ModelImport] for the checks.
 */
object ModelImporter {
    sealed interface State {
        data object Idle : State
        data class Copying(val name: String, val done: Long, val total: Long) : State
        /**
         * Ended: [added] names the model now on the list, [problem] says why none was added; neither when the
         * copy was cancelled. Worded where it is shown (#775).
         */
        data class Ended(val added: String? = null, val problem: ModelProblem? = null) : State
    }

    @Volatile var state: State = State.Idle
        private set

    @Volatile private var cancelled = false
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "model-import").apply { isDaemon = true } }

    /** Starts copying [uri] unless a copy runs; false when one does. */
    fun start(context: Context, uri: Uri): Boolean {
        if (state is State.Copying) return false
        val app = context.applicationContext
        val (name, size) = describe(app, uri)
        cancelled = false
        state = State.Copying(name, 0, size)
        worker.execute {
            val registry = ModelRegistry(app)
            val result = try {
                ModelImport.fromStream(
                    registry, name, size, name, phone(app),
                    open = { app.contentResolver.openInputStream(uri)?.buffered(1 shl 20) ?: throw IOException("no stream") },
                    progress = { done -> state = State.Copying(name, done, size) },
                    cancelled = { cancelled },
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "No access to the picked file", e)
                ModelImport.Result.Failed(ModelProblem.NoAccess)
            }
            state = when (result) {
                is ModelImport.Result.Added -> State.Ended(added = result.entry.displayName)
                is ModelImport.Result.Failed -> State.Ended(problem = result.problem)
                ModelImport.Result.Cancelled -> State.Ended()
            }
        }
        return true
    }

    fun cancel() {
        cancelled = true
    }

    /** The message was shown: back to idle. */
    fun dismiss() {
        if (state is State.Ended) state = State.Idle
    }

    /** Set by tests: a phone with known memory and free room, so what fits does not depend on the computer. */
    @androidx.annotation.VisibleForTesting
    @Volatile var phoneForTests: ModelImport.Phone? = null

    /** Free room where the models go, and the phone's memory. */
    fun phone(context: Context): ModelImport.Phone {
        phoneForTests?.let { return it }
        val dir = ModelStore.dir(context).apply { mkdirs() }
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
        return ModelImport.Phone(dir.usableSpace, memory.totalMem)
    }

    /** The picked file's name and size (-1 when the provider does not say). */
    private fun describe(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "model.gguf"
        var size = -1L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not read the picked file's name and size", e)
        }
        return name to size
    }

    private const val TAG = "ModelImporter"
}
