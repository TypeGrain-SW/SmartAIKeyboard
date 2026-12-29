package com.github.dm17ryk.smartaikeyboard

import java.io.File

/**
 * The app's source folders, for the tests that read the sources: the shared code (src/main) and each
 * build's own (#180): src/full (Debug mode and the self-updates), src/play (the Play build's
 * stand-in), src/debug and its stand-in src/notDebug (#998). Tests run from the app module; the folders are tried from there and from the repository root.
 */
object AppSources {
    private val module: File = listOf(File("."), File("app")).firstOrNull { File(it, "src/main/java").isDirectory }
        ?: error("sources not found from ${File(".").absolutePath}")

    /** The java folder of each, those that exist. */
    val roots: List<File> = listOf("main", "full", "play", "debug", "notDebug").map { File(module, "src/$it/java") }.filter { it.isDirectory }

    /** Every Kotlin (and, with [java], Java) source file in [roots]. */
    fun files(java: Boolean = false): List<File> = roots.flatMap { root ->
        root.walkTopDown().filter { it.isFile && (it.extension == "kt" || (java && it.extension == "java")) }.toList()
    }
}
