package com.github.dm17ryk.smartaikeyboard.settings

/**
 * One credit of the Open source page (#115): a data set or a library, who made it, its license and
 * where to read more. [files] are the asset files it covers, as paths under assets ("dict/en.txt"):
 * data shipped in the app. [artifacts] are the Gradle modules of a library, as "group:name" patterns
 * where "*" matches anything ("androidx.*").
 */
data class Credit(
    val name: String,
    val by: String,
    val license: String,
    val link: String,
    val licenseLink: String = "",
    val note: String = "",
    val files: List<String> = emptyList(),
    val artifacts: List<String> = emptyList(),
) {
    /** Data shipped as asset files; any other credit is a library, also one that ships its license texts as a file (#996). */
    val isData: Boolean get() = files.isNotEmpty() && artifacts.isEmpty()

    /** Whether one of [artifacts] matches the Gradle module [module] ("group:name"). */
    fun covers(module: String): Boolean = artifacts.any { globRegex(it).matches(module) }
}

/**
 * Reads the credits out of the NOTICE files in the app's asset folders, so the Open source page is
 * built from the same files that ship next to the data and cannot drift from them. Pure logic, tested
 * without Android.
 *
 * A credit is a paragraph (lines between blank lines) whose first line starts with "Name:". Each of
 * its lines is "Key: value"; an indented line continues the value above it. Keys: Name, By, License,
 * Link, and optionally License link, Note, Files (space-separated names in the NOTICE's folder) and
 * Artifacts (space-separated Gradle module patterns; native:<folder> for a library built from native/, model:<id> for a speech model the user downloads). Every other paragraph is prose for people and
 * is skipped. An unknown key is an error, so a typo cannot silently drop a license.
 */
object OpenSourceNotices {

    /** The file names a notice may have in an asset folder. */
    val NOTICE_NAMES = listOf("NOTICE.txt", "NOTICE")

    private val KEYS = setOf("name", "by", "license", "link", "license link", "note", "files", "artifacts")

    /**
     * The credits in [text], a NOTICE file of the asset folder [folder] ("" for the assets' root):
     * its file names become paths under assets.
     */
    fun parse(text: String, folder: String = ""): List<Credit> =
        paragraphs(text).filter { it.first().startsWith("Name:") }.map { credit(it, folder) }

    /** [link] as it reads best on screen: without the scheme and the closing slash. */
    fun displayLink(link: String): String = link.substringAfter("://").trimEnd('/')

    private fun paragraphs(text: String): List<List<String>> {
        val result = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        for (line in text.lines().map { it.trimEnd() }) {
            if (line.isBlank()) {
                if (current.isNotEmpty()) result += current
                current = mutableListOf()
            } else {
                current += line
            }
        }
        if (current.isNotEmpty()) result += current
        return result
    }

    private fun credit(lines: List<String>, folder: String): Credit {
        val fields = linkedMapOf<String, String>()
        var key: String? = null
        for (line in lines) {
            val continued = key
            if (line.first().isWhitespace() && continued != null) {
                fields[continued] = fields.getValue(continued) + " " + line.trim()
                continue
            }
            val colon = line.indexOf(':')
            require(colon > 0) { "\"$line\" is not \"Key: value\" in the credit of ${lines.first()}" }
            val name = line.substring(0, colon).trim().lowercase()
            require(name in KEYS) { "Unknown key \"$name\" in the credit of ${lines.first()}" }
            fields[name] = line.substring(colon + 1).trim()
            key = name
        }
        fun words(name: String) = fields[name].orEmpty().split(' ').filter { it.isNotEmpty() }
        return Credit(
            name = fields["name"].orEmpty(),
            by = fields["by"].orEmpty(),
            license = fields["license"].orEmpty(),
            link = fields["link"].orEmpty(),
            licenseLink = fields["license link"].orEmpty(),
            note = fields["note"].orEmpty(),
            files = words("files").map { if (folder.isEmpty()) it else "$folder/$it" },
            artifacts = words("artifacts"),
        )
    }
}

/** A pattern where "*" matches any run of characters and everything else matches itself. */
private fun globRegex(pattern: String): Regex =
    Regex(pattern.split('*').joinToString(".*") { Regex.escape(it) })
