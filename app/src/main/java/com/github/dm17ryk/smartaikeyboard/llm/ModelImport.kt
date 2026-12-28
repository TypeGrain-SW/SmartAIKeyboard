package com.github.dm17ryk.smartaikeyboard.llm

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * Adds a model from a GGUF file (#327): a file picked on the phone, or one downloaded. The header is
 * read first, so a file that is not a model, has no chat template the keyboard can write, or would not
 * fit in the phone's storage or memory is refused before anything is copied. Then the file is copied
 * into the models folder with its SHA-256 worked out on the way, and the model is listed.
 */
object ModelImport {
    sealed interface Result {
        data class Added(val entry: ModelEntry) : Result
        data class Failed(val problem: ModelProblem) : Result
        data object Cancelled : Result
    }

    /** What the phone has: free storage where the models go, and its memory. */
    data class Phone(val freeBytes: Long, val totalRamBytes: Long)

    /**
     * Checks the model in [open] (opened twice: once for the header, once to copy), named [fileName]
     * ([sizeHint] bytes, or -1 when the picker did not say), then copies it into [registry]'s folder.
     * [progress] hears the bytes copied; [cancelled] is asked between blocks. Call off the main thread.
     */
    fun fromStream(
        registry: ModelRegistry,
        fileName: String,
        sizeHint: Long,
        source: String,
        phone: Phone,
        open: () -> InputStream,
        progress: (done: Long) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): Result {
        val info = try {
            open().use { Gguf.read(it) }
        } catch (e: GgufException) {
            return Result.Failed(e.problem)
        } catch (e: IOException) {
            return Result.Failed(ModelProblem.Unreadable)
        }
        val format = ChatFormat.forTemplate(info.architecture, info.chatTemplate) ?: return Result.Failed(ModelProblem.NoTemplate)
        if (sizeHint > 0) ModelLimits.problem(sizeHint, phone.freeBytes, phone.totalRamBytes)?.let { return Result.Failed(it) }

        val dir = registry.userDir.apply { mkdirs() }
        val partial = File(dir, PARTIAL)
        val digest = MessageDigest.getInstance("SHA-256")
        // The picker's size may be missing or wrong: the reserve is kept against the bytes actually copied.
        val room = phone.freeBytes - ModelLimits.SPARE_BYTES
        val size = try {
            open().use { input -> DigestOutputStream(partial.outputStream(), digest).use { copy(input, it, room, progress, cancelled) } }
        } catch (e: IOException) {
            partial.delete()
            return Result.Failed(ModelProblem.CopyFailed)
        }
        if (size < 0) partial.delete()
        if (size == OUT_OF_ROOM) return Result.Failed(ModelProblem.NoRoom)
        if (size == CANCELLED) return Result.Cancelled
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        return register(registry, partial, fileName, size, sha, source, info, format, phone.totalRamBytes)
    }

    /**
     * Lists a model whose file is already in [registry]'s folder as [file] (a finished download): read,
     * checked and moved to its own name. The file is deleted when the model is refused.
     */
    fun fromFile(
        registry: ModelRegistry, file: File, fileName: String, source: String, totalRamBytes: Long,
        tags: List<String> = emptyList(),
    ): Result {
        val info = try {
            file.inputStream().buffered().use { Gguf.read(it) }
        } catch (e: IOException) {
            file.delete()
            return Result.Failed((e as? GgufException)?.problem ?: ModelProblem.Damaged)
        }
        val format = ChatFormat.forTemplate(info.architecture, info.chatTemplate)
        if (format == null) {
            file.delete()
            return Result.Failed(ModelProblem.NoTemplate)
        }
        val sha = try {
            ModelStore.sha256(file)
        } catch (e: IOException) {
            file.delete()
            return Result.Failed(ModelProblem.Damaged)
        }
        return register(registry, file, fileName, file.length(), sha, source, info, format, totalRamBytes, tags)
    }

    private fun register(
        registry: ModelRegistry, file: File, fileName: String, size: Long, sha: String, source: String,
        info: GgufInfo, format: ChatFormat, totalRamBytes: Long, tags: List<String> = emptyList(),
    ): Result {
        ModelLimits.memoryProblem(size, totalRamBytes)?.let {
            file.delete()
            return Result.Failed(it)
        }
        if (registry.hasFile(sha)) {
            file.delete()
            return Result.Failed(ModelProblem.Already)
        }
        val id = ModelEntry.userId(sha)
        val target = File(registry.userDir, "$id.gguf")
        if (file != target && !file.renameTo(target)) {
            file.delete()
            return Result.Failed(ModelProblem.CopyFailed)
        }
        val entry = ModelEntry(
            id = id, name = info.name ?: fileName.removeSuffix(".gguf"), fileName = target.name, sizeBytes = size,
            quantisation = Gguf.quantisation(info.fileType, fileName), contextLength = info.contextLength,
            architecture = info.architecture, source = source, sha256 = sha, format = format,
            addedAt = System.currentTimeMillis(), tags = tags,
        )
        registry.add(entry)
        return Result.Added(entry)
    }

    /**
     * Copies [input] to [output]; the bytes copied, [CANCELLED] when [cancelled], or [OUT_OF_ROOM] when
     * the file is longer than [room] bytes.
     */
    private fun copy(
        input: InputStream, output: java.io.OutputStream, room: Long, progress: (Long) -> Unit, cancelled: () -> Boolean,
    ): Long {
        val buf = ByteArray(BLOCK)
        var done = 0L
        while (true) {
            if (cancelled()) return CANCELLED
            val n = input.read(buf)
            if (n < 0) return done
            if (done + n > room) return OUT_OF_ROOM
            output.write(buf, 0, n)
            done += n
            progress(done)
        }
    }

    /** The file being copied in, renamed to the model's id once whole. */
    const val PARTIAL = "import.partial"
    private const val BLOCK = 1 shl 20
    private const val CANCELLED = -1L
    private const val OUT_OF_ROOM = -2L
}
