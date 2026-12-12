package com.github.dm17ryk.smartaikeyboard.feedback

import java.io.File
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every log call under one of the app's own tags ([DumpScrubber.OWN_TAGS]) has a message that
 * [DumpScrubber.TEMPLATES] keeps, or one listed in [removedOnPurpose]: a new log text never turns
 * into "[message removed]" in crash dumps without anyone noticing, and none is let through by
 * widening a template to free text.
 */
class LogTemplatesTest {
    /**
     * Messages that hold more than numbers, booleans and ids (a path, a status sentence, an object),
     * so crash dumps show them only as [DumpScrubber.REMOVED]. By file name and message, with `{}`
     * for each value put into it.
     */
    private val removedOnPurpose = setOf(
        "ChangeLog.kt" to "note {}: {}", // a note id and its parse errors
        "DebugSync.kt" to "{}", // the status sentence shown in the settings
        "RelayLogs.kt" to "{}", // the same, for the logs sent through the crash relay
        "LlmService.kt" to "Loaded {} on {} with {} threads in {} ms", // the model file's path
        "OpenSourcePage.kt" to "Cannot read {}/{}", // an asset path
        "OpenSourcePage.kt" to "Cannot parse {}/{}",
        "KeySoundPlayer.kt" to "key sounds of {} not written", // a sound profile object
    )

    private val sources: File by lazy {
        listOf("src/main/java", "app/src/main/java").map(::File).first { it.isDirectory }
    }

    @Test
    fun `every app log message is kept by a template or removed on purpose`() {
        val files = sources.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList()
        val calls = files.flatMap { LogCalls.find(it.name, it.readText()) }

        val problems = problems(calls)
        assertTrue(problems.joinToString("\n\n"), problems.isEmpty())
        assertTrue("no app log call found in $sources", calls.any { tagOf(it) in DumpScrubber.OWN_TAGS })
    }

    @Test
    fun `a removed on purpose message that is gone is reported`() {
        val calls = LogCalls.find("ClipStore.kt", "private const val TAG = \"ClipStore\"\nfun f() { Log.w(TAG, \"clipboard history not saved\") }")
        val problems = problems(calls)
        assertTrue(problems.joinToString(), problems.any { "ChangeLog.kt" in it && "no longer logged" in it })
    }

    @Test
    fun `a log call with an unknown message fails, naming its file, line and text`() {
        val source = """
            |private const val TAG = "ClipStore"
            |fun f(word: String) {
            |    // Log.w(TAG, "a comment is not a call")
            |    Log.w(TAG, "clipboard has ${'$'}word in it")
            |    Log.w(
            |        TAG,
            |        "clipboard history " +
            |            "not saved",
            |        e,
            |    )
            |    android.util.Log.i(TAG, "sent ${'$'}{list.size} crash reports")
            |    Log.i("chromium", "free text under another tag")
            |}
        """.trimMargin()
        val calls = LogCalls.find("Fake.kt", source)
        assertEquals(listOf("Fake.kt:4", "Fake.kt:5", "Fake.kt:11", "Fake.kt:12"), calls.map { it.where })

        val problems = problems(calls).filterNot { "no longer logged" in it }
        assertEquals(1, problems.size)
        assertTrue(problems[0], problems[0].startsWith("Fake.kt:4"))
        assertTrue(problems[0], problems[0].contains("\"clipboard has \$word in it\""))
        assertTrue(problems[0], problems[0].contains("Add a template to DumpScrubber.TEMPLATES"))
        assertTrue(problems[0], problems[0].contains("removed-on-purpose set"))
    }

    @Test
    fun `values in a message are tried as each kind of placeholder`() {
        assertEquals(listOf("corrector ", null, ": ", null, " words"), LogCalls.parts("\"corrector \$lang: \${n.size} words\""))
        assertTrue(kept(listOf("corrector ", null, ": ", null, " words, ", null, " learned, ", null, " removed, context ",
            null, ", in ", null, " ms")))
        assertTrue(kept(listOf("Token ", null, " failed: ", null)))
        assertFalse(kept(listOf("cannot load corrector for ", null, " now")))
    }

    /** What is wrong with [calls]: each problem names the place and the message as written. */
    private fun problems(calls: List<LogCall>): List<String> {
        val own = calls.mapNotNull { call ->
            when (tagOf(call)) {
                null -> "${call.where}: the tag ${call.tag} is not a string constant this test can read"
                in DumpScrubber.OWN_TAGS -> check(call)
                else -> null
            }
        }
        val found = calls.map { it.file to it.shape }.toSet()
        val stale = (removedOnPurpose - found).map { (file, shape) ->
            "$file: \"$shape\" is removed on purpose but no longer logged; take it out of removedOnPurpose"
        }
        return own + stale
    }

    private fun check(call: LogCall): String? {
        if (call.file to call.shape in removedOnPurpose) return null
        if (kept(call.parts)) return null
        return "${call.where}: the log message ${call.message} is not kept in crash dumps.\n" +
            "Add a template to DumpScrubber.TEMPLATES (numbers, booleans and ids only), " +
            "or add it to the removed-on-purpose set (removedOnPurpose in LogTemplatesTest): \"${call.file}\" to \"${call.shape}\"."
    }

    /** The call's tag: a string, or a string constant of its own file. */
    private fun tagOf(call: LogCall): String? = LogCalls.literal(call.tag) ?: call.constants[call.tag.substringAfterLast('.')]

    /** True when some value of a placeholder kind in each gap (null) of [parts] makes a template match. */
    private fun kept(parts: List<String?>): Boolean =
        DumpScrubber.TEMPLATES.any { fits(parts, 0, "", it.toPattern()) }

    private fun fits(parts: List<String?>, i: Int, text: String, template: Pattern): Boolean {
        val m = template.matcher(text)
        if (i == parts.size) return m.matches()
        if (!m.matches() && !m.hitEnd()) return false // no text that starts like this can match
        val part = parts[i] ?: return DumpScrubber.Placeholder.entries.any { fits(parts, i + 1, text + it.sample, template) }
        return fits(parts, i + 1, text + part, template)
    }
}

/**
 * One `Log.v/d/i/w/e/wtf` call: where it is, its tag and message as written, and the message as
 * [parts], its fixed text with null for each value put into it.
 */
internal data class LogCall(
    val file: String,
    val line: Int,
    val tag: String,
    val message: String,
    val parts: List<String?>,
    val constants: Map<String, String>,
) {
    val where get() = "$file:$line"
    /** The message with `{}` for each value. */
    val shape get() = parts.joinToString("") { it ?: "{}" }
}

/** Finds the log calls in Kotlin or Java source, skipping comments and the text of strings. */
internal object LogCalls {
    private val CALL = Regex("Log\\.(?:v|d|i|w|e|wtf)\\(")
    private val CONSTANT = Regex("const\\s+val\\s+(\\w+)\\s*(?::\\s*String\\s*)?=\\s*\"([^\"\\\\$]*)\"")

    /** The string constants of a source [text], by name. */
    fun constants(text: String): Map<String, String> =
        CONSTANT.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

    fun find(file: String, text: String): List<LogCall> {
        val constants = constants(text)
        val out = mutableListOf<LogCall>()
        var i = 0
        while (i < text.length) {
            val skipped = skip(text, i)
            if (skipped > i) {
                i = skipped
                continue
            }
            val call = if (text.startsWith("Log.", i) && !isName(text.getOrNull(i - 1))) {
                CALL.find(text, i)?.takeIf { it.range.first == i }
            } else {
                null
            }
            if (call == null) {
                i++
                continue
            }
            val (args, end) = arguments(text, call.range.last + 1)
            val line = text.substring(0, i).count { it == '\n' } + 1
            val message = args.getOrElse(1) { "" }
            out.add(LogCall(file, line, args.getOrElse(0) { "" }, message, parts(message), constants))
            i = end
        }
        return out
    }

    /** A message expression as fixed text and gaps (null): string pieces joined with `+`, the rest a gap. */
    fun parts(expression: String): List<String?> {
        val out = mutableListOf<String?>()
        for (piece in split(expression, '+')) {
            val p = piece.trim()
            val parsed = if (p.startsWith("\"") && skip(p, 0) == p.length) stringParts(p) else listOf(null)
            parsed.forEach { part ->
                val last = out.lastOrNull()
                if (part != null && last != null) out[out.size - 1] = last + part else out.add(part)
            }
        }
        return out
    }

    /** The text of a string literal with no values in it, else null. */
    fun literal(expression: String): String? = parts(expression).singleOrNull()

    /** A string literal's pieces: its text, with null for each `$name` or `${...}`. */
    private fun stringParts(literal: String): List<String?> {
        val raw = literal.startsWith("\"\"\"")
        val body = if (raw) literal.substring(3, literal.length - 3) else literal.substring(1, literal.length - 1)
        val out = mutableListOf<String?>()
        val text = StringBuilder()
        fun gap() {
            if (text.isNotEmpty()) out.add(text.toString())
            text.clear()
            out.add(null)
        }
        var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                c == '\\' && !raw && i + 1 < body.length -> {
                    val (ch, len) = escape(body, i)
                    text.append(ch)
                    i += len
                }
                c == '$' && body.getOrNull(i + 1) == '{' -> {
                    gap()
                    i = blockEnd(body, i + 2)
                }
                c == '$' && body.getOrNull(i + 1)?.let { it.isLetter() || it == '_' } == true -> {
                    gap()
                    i++
                    while (i < body.length && isName(body[i])) i++
                }
                else -> {
                    text.append(c)
                    i++
                }
            }
        }
        if (text.isNotEmpty() || out.isEmpty()) out.add(text.toString())
        return out
    }

    private fun escape(s: String, i: Int): Pair<Char, Int> = when (val e = s[i + 1]) {
        'n' -> '\n' to 2
        't' -> '\t' to 2
        'r' -> '\r' to 2
        'b' -> '\b' to 2
        'u' -> s.substring(i + 2, i + 6).toInt(16).toChar() to 6
        else -> e to 2
    }

    /** The arguments of a call whose `(` ends just before [start], and the index after its `)`. */
    private fun arguments(text: String, start: Int): Pair<List<String>, Int> {
        var depth = 0
        var i = start
        while (i < text.length) {
            val skipped = skip(text, i)
            if (skipped > i) {
                i = skipped
                continue
            }
            when (text[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth == 0) {
                    return split(text.substring(start, i), ',').map { it.trim() }.filter { it.isNotEmpty() } to i + 1
                } else {
                    depth--
                }
            }
            i++
        }
        error("a call is not closed")
    }

    /** [text] split at each [separator] outside strings, comments and brackets. */
    private fun split(text: String, separator: Char): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        var from = 0
        var i = 0
        while (i < text.length) {
            val skipped = skip(text, i)
            if (skipped > i) {
                i = skipped
                continue
            }
            when (text[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                separator -> if (depth == 0) {
                    out.add(text.substring(from, i))
                    from = i + 1
                }
            }
            i++
        }
        out.add(text.substring(from))
        return out
    }

    /** Where a comment, string or char that starts at [i] ends; [i] when none starts there. */
    private fun skip(text: String, i: Int): Int = when {
        text.startsWith("//", i) -> text.indexOf('\n', i).let { if (it < 0) text.length else it }
        text.startsWith("/*", i) -> text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
        text.startsWith("\"\"\"", i) -> rawEnd(text, i + 3)
        text[i] == '"' -> stringEnd(text, i + 1)
        text[i] == '\'' -> text.indexOf('\'', if (text.getOrNull(i + 1) == '\\') i + 3 else i + 2) + 1
        else -> i
    }

    private fun rawEnd(text: String, from: Int): Int {
        var i = from
        while (i < text.length) {
            if (text.startsWith("\${", i)) {
                i = blockEnd(text, i + 2)
                continue
            }
            if (text.startsWith("\"\"\"", i)) {
                var end = i + 3
                while (text.getOrNull(end) == '"') end++ // quotes just before the end belong to the text
                return end
            }
            i++
        }
        return text.length
    }

    private fun stringEnd(text: String, from: Int): Int {
        var i = from
        while (i < text.length) {
            when {
                text[i] == '\\' -> i += 2
                text[i] == '"' -> return i + 1
                text.startsWith("\${", i) -> i = blockEnd(text, i + 2)
                else -> i++
            }
        }
        return text.length
    }

    /** The index after the `}` that closes a block whose `{` ends just before [from]. */
    private fun blockEnd(text: String, from: Int): Int {
        var depth = 1
        var i = from
        while (i < text.length) {
            val skipped = skip(text, i)
            if (skipped > i) {
                i = skipped
                continue
            }
            when (text[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return i + 1
            }
            i++
        }
        return text.length
    }

    private fun isName(c: Char?) = c != null && (c.isLetterOrDigit() || c == '_')
}
