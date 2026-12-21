package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.AppSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keeps English out of the Settings code (#604): a label, title, note, button or message a page shows
 * comes from a string resource (values, values-ru, values-iw), never from a string literal, or it stays
 * English on a Russian or Hebrew phone. Reads the sources of the pages (src/main, folders named
 * settings) and fails on a call of the page DSL (SettingsUi.kt) or of an Android view or dialog setter
 * whose text is a literal with a letter in it, with or without `${...}` parts.
 *
 * Debug mode's pages (src/full) are for testers and stay English on purpose; they are not read.
 */
class SettingsLiteralsTest {

    @Test
    fun `no settings page writes its text as a string literal`() {
        val found = settingsSources().flatMap { (name, source) -> literalTexts(source).map { "$name: $it" } }
        val unexpected = found.filterNot { it in ALLOWED }
        assertTrue(
            "Put these in strings.xml (values, values-ru, values-iw) and use R.string; a literal stays English on a " +
                "Russian or Hebrew phone (#604):\n" + unexpected.joinToString("\n"),
            unexpected.isEmpty(),
        )
    }

    @Test
    fun `the allow-list holds only literals that are still in the code`() {
        val found = settingsSources().flatMap { (name, source) -> literalTexts(source).map { "$name: $it" } }.toSet()
        val stale = ALLOWED.filterNot { it in found }
        assertTrue("Remove from the allow-list, the literal is gone: $stale", stale.isEmpty())
    }

    @Test
    fun `the scan finds a literal in each call that shows text`() {
        val source = """
            fun page(ctx: Context) = ctx.column {
                addView(ctx.switch("Realistic keycaps", true) {})
                addView(ctx.note(
                    "A note over two lines"
                ))
                addView(ctx.title("Title ${'$'}{ctx.name}"))
                addView(ctx.button("Copy") {})
                addView(ctx.choiceRow(listOf("One", "Two"), 0) {})
                label.text = "A label"
                view.contentDescription = "Described"
                Toast.makeText(ctx, "Sent", Toast.LENGTH_SHORT).show()
                MaterialAlertDialogBuilder(ctx).setTitle("Sure?").setMessage("Really").setPositiveButton("Yes") { _, _ -> }
            }
        """.trimIndent()
        assertEquals(
            listOf(
                "Realistic keycaps", "A note over two lines", "Title ", "Copy", "One", "Two", "A label", "Described", "Sent",
                "Sure?", "Really", "Yes",
            ),
            literalTexts(source),
        )
    }

    @Test
    fun `the scan skips resources, comments, symbols and keys`() {
        val source = """
            // ctx.switch("In a line comment", true)
            /** ctx.note("In a KDoc") */
            fun page(ctx: Context) = ctx.column {
                addView(ctx.switch(R.string.look_keycaps, true) {})
                addView(ctx.note(getString(R.string.note)))
                addView(ctx.button("›") {})
                ctx.openInTab("https://example.org/a//b")
                text = ""
                val key = "typing.autoCaps"
            }
        """.trimIndent()
        assertEquals(emptyList<String>(), literalTexts(source))
    }

    private fun settingsSources(): List<Pair<String, String>> {
        val main = AppSources.roots.first { it.path.replace('\\', '/').contains("src/main/") }
        val files = main.walkTopDown().filter { it.isFile && it.extension == "kt" && it.parentFile.name == "settings" }.toList()
        assertTrue("no settings sources found under $main", files.size > 20)
        return files.sortedBy { it.name }.map { it.name to it.readText() }
    }

    private companion object {
        /**
         * "File.kt: the literal's text": the literals allowed to stay in the code. Only names that are the
         * same in every language belong here, each with its reason.
         */
        val ALLOWED = setOf(
            // The sample key of a rim card: one capital letter, drawn the same in every language.
            "RimPickers.kt: A",
        )

        /** The page DSL (SettingsUi.kt) and the Android setters whose first argument is shown. */
        val FIRST_ARGUMENT = Regex(
            """\b(?:title|section|subheading|note|statusLine|button|switch|slider|navRow|headerAction|""" +
                """setTitle|setMessage|setText|setHint|setContentDescription|setPositiveButton|setNegativeButton|setNeutralButton)\(\s*"""
        )

        /** The text of a list of choices, a Toast and a property that a view shows. */
        val OTHER = Regex(
            """\bchoiceRow\(\s*listOf\(\s*|\bmakeText\(\s*[^,()]+,\s*|""" +
                """\b(?:text|contentDescription|hint|label)\s*=\s*"""
        )

        /**
         * The literals, with their templates cut out, that [source] gives to a call or a property that shows
         * text, in the order they are written. A literal without a letter (a glyph, a sign) is not text.
         */
        fun literalTexts(source: String): List<String> {
            val code = withoutComments(source)
            val found = mutableListOf<Pair<Int, String>>()
            for (match in (FIRST_ARGUMENT.findAll(code) + OTHER.findAll(code))) {
                var at = match.range.last + 1
                val isList = match.value.contains("listOf")
                while (code.getOrNull(at) == '"') {
                    val (text, next) = readLiteral(code, at)
                    if (text.any { it.isLetter() }) found += at to text
                    // A list of choices: its other items follow, after a comma.
                    at = next
                    while (isList && code.getOrNull(at)?.let { it == ',' || it.isWhitespace() } == true) at++
                    if (!isList) break
                }
            }
            return found.sortedBy { it.first }.map { it.second }
        }
        /** [source] with its comments blanked, keeping the strings (a `//` in a URL is no comment). */
        fun withoutComments(source: String): String {
            val out = StringBuilder(source)
            var i = 0
            while (i < source.length) {
                when {
                    source[i] == '"' -> i = readLiteral(source, i).second
                    source.startsWith("//", i) -> {
                        val end = source.indexOf('\n', i).let { if (it < 0) source.length else it }
                        for (k in i until end) out.setCharAt(k, ' ')
                        i = end
                    }
                    source.startsWith("/*", i) -> {
                        val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                        for (k in i until end) if (source[k] != '\n') out.setCharAt(k, ' ')
                        i = end
                    }
                    source[i] == '\'' -> i = skipChar(source, i)
                    else -> i++
                }
            }
            return out.toString()
        }

        private fun skipChar(s: String, at: Int): Int {
            var i = at + 1
            while (i < s.length && s[i] != '\'') i += if (s[i] == '\\') 2 else 1
            return i + 1
        }

        /**
         * Reads the string literal that starts at [at] (a quote or three): its text, `${...}` and `$name`
         * left out, and the index after its closing quote.
         */
        fun readLiteral(s: String, at: Int): Pair<String, Int> {
            val raw = s.startsWith("\"\"\"", at)
            var i = at + if (raw) 3 else 1
            val text = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                when {
                    raw && s.startsWith("\"\"\"", i) -> return text.toString() to i + 3
                    !raw && c == '"' -> return text.toString() to i + 1
                    !raw && c == '\\' -> { text.append(s.getOrElse(i + 1) { ' ' }); i += 2 }
                    c == '$' && s.getOrNull(i + 1) == '{' -> i = skipTemplate(s, i + 2)
                    c == '$' && s.getOrNull(i + 1)?.let { it.isLetter() || it == '_' } == true -> {
                        i++
                        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                    }
                    else -> { text.append(c); i++ }
                }
            }
            return text.toString() to s.length
        }

        /** The index after the `}` that closes a `${` template, whose code may hold braces and strings. */
        private fun skipTemplate(s: String, from: Int): Int {
            var depth = 1
            var i = from
            while (i < s.length && depth > 0) {
                when {
                    s[i] == '"' -> { i = readLiteral(s, i).second; continue }
                    s[i] == '{' -> depth++
                    s[i] == '}' -> depth--
                }
                i++
            }
            return i
        }
    }
}
