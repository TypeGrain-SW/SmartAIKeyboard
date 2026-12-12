package com.github.dm17ryk.smartaikeyboard.debug

import java.io.File

/**
 * The debug log files waiting on the phone, in [dir] (files/debug/pending): `<stamp>_<level>.jsonl.part`
 * while one is written, `<stamp>_<level>.jsonl` once it is finished. The stamp starts with the date and
 * time, so the names sort oldest first; the level ([LogLevel.wire], #336) is what the file was written
 * at, so each file is sent at its own level and a switch turned off deletes only its own files. A file
 * from before levels has none and counts as Debug mode's ([LogLevel.FULL]). Together they stay under
 * [MAX_BYTES] (#231), oldest dropped first, whatever their level.
 *
 * Uses only java.io, so it is tested on the JVM. Not thread-safe: [DebugLog] calls it on its
 * writer thread only.
 */
class PendingLogs(val dir: File) {

    /**
     * The file a new log at [level] starts in, named after [stamp]. The oldest files are deleted first,
     * so the ones left and the new one (up to [fileBytes]) fit in [MAX_BYTES]. The file is not created here.
     */
    fun startFile(stamp: String, level: LogLevel, fileBytes: Long): File {
        dir.mkdirs()
        val listed = logFiles()
        val drop = toDrop(listed.map { it.name to it.length() }, MAX_BYTES - fileBytes).toSet()
        listed.filter { it.name in drop }.forEach { it.delete() }
        return File(dir, "$stamp$SEP${level.wire}$LOG$PART")
    }

    /** Deletes the log files of the levels [drop], finished or not; returns how many went. */
    fun deleteLevels(drop: Set<LogLevel>): Int =
        if (drop.isEmpty()) 0 else logFiles().filter { levelOf(it) in drop }.count { it.delete() }

    /**
     * Holds back Debug mode's files waiting here, finished or not (#336): each is renamed
     * `<name>_held`, so it stays Debug mode's ([levelOf]: Share logs zips it, turning Debug mode off
     * deletes it, the cap may drop it) but is never sent ([isHeld], [RelayLogQueue]). Done when the
     * relay consent is accepted: what was recorded before it never leaves by itself. Returns whether
     * every such file is held back now: false when the folder could not be read or a file not renamed,
     * and then the consent must not be saved (fail closed).
     */
    fun holdBack(): Boolean {
        val listed = dir.listFiles() ?: return !dir.exists()
        return listed.filter { it.isFile && isLog(it) && levelOf(it) == LogLevel.FULL && !isHeld(it) }.map { file ->
            val part = file.name.endsWith(PART)
            val base = file.name.removeSuffix(PART).removeSuffix(LOG)
            val held = File(dir, base + SEP + HELD + LOG + if (part) PART else "")
            !held.exists() && runCatching { file.renameTo(held) }.getOrDefault(false)
        }.all { it }
    }

    /** Marks every file being written as finished, and returns all the finished ones, oldest first. */
    fun finishAll(): List<File> {
        dir.listFiles().orEmpty().filter { it.name.endsWith(PART) }.forEach { part ->
            part.renameTo(File(dir, part.name.removeSuffix(PART)))
        }
        return dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(LOG) }.sortedBy { it.name }
    }

    /** Deletes every log file waiting here, finished or not; returns how many went. */
    fun deleteAll(): Int = dir.listFiles().orEmpty().filter { it.isFile }.count { it.delete() }

    /** The log files here, finished or being written, oldest first. */
    fun logFiles(): List<File> = dir.listFiles().orEmpty().filter { it.isFile && isLog(it) }.sortedBy { it.name }

    private fun isLog(file: File) = file.name.endsWith(LOG) || file.name.endsWith(LOG + PART)

    companion object {
        /** The most the waiting logs may take on the phone together. */
        const val MAX_BYTES = 10L * 1024 * 1024
        private const val LOG = ".jsonl"
        private const val PART = ".part"
        private const val SEP = "_"
        private const val HELD = "held"

        /**
         * The level [file] was written at, from its name; a file from before levels is Debug mode's,
         * and so is one held back ([holdBack]: only Debug mode's are).
         */
        fun levelOf(file: File): LogLevel {
            val base = file.name.removeSuffix(PART).removeSuffix(LOG)
            val wire = base.substringAfterLast(SEP, "")
            return LogLevel.entries.firstOrNull { it.wire == wire } ?: LogLevel.FULL
        }

        /** Whether [file] was held back ([holdBack]): recorded before the relay consent, never sent. */
        fun isHeld(file: File): Boolean = file.name.removeSuffix(PART).removeSuffix(LOG).endsWith(SEP + HELD)

        /**
         * Which of [files] (name to size in bytes) to delete so the rest take at most [budget]
         * bytes: the oldest first, by name. Nothing when they already fit.
         */
        fun toDrop(files: List<Pair<String, Long>>, budget: Long): List<String> {
            var total = files.sumOf { it.second }
            val drop = mutableListOf<String>()
            for ((name, bytes) in files.sortedBy { it.first }) {
                if (total <= budget) break
                drop += name
                total -= bytes
            }
            return drop
        }
    }
}
