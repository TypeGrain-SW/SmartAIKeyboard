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
    fun `no settings page shows the English title or description of an enum`() {
        val main = AppSources.roots.first { it.path.replace('\\', '/').contains("src/main/") }
        val all = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        // Enums outside settings/ with an English `val title: String` or `val description: String`.
        val header = Regex("""enum class (\w+)\(([^{]*)\{""")
        val enums = all.filter { it.parentFile.name != "settings" }.flatMap { f ->
            header.findAll(f.readText()).filter { "val title: String" in it.groupValues[2] || "val description: String" in it.groupValues[2] }
                .map { it.groupValues[1] }.toList()
        }.toSet()
        assertTrue("found no enums with an English title: scan is broken", enums.size >= 8)
        val read = Regex("""\.(?:title|description)\b(?!\s*[(=])""")
        val offending = settingsSources().filter { (name, source) ->
            val code = withoutComments(source)
            name !in ENUM_NAMES_ALLOWED && enums.any { Regex("""\b$it\b""").containsMatchIn(code) } && read.containsMatchIn(code)
        }.map { it.first }
        assertTrue(
            "These settings files name a theme/ime enum and read .title or .description; show its label(ctx) from " +
                "EnumLabels.kt instead, or the Russian and Hebrew pages show English (#604): $offending",
            offending.isEmpty(),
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
                addView(ctx.navRow("📖", "Wiki", "Read it") {})
                addView(ctx.headerAction("⟳", "Refresh") {})
                addView(ctx.note(if (on) "On now" else "Off now"))
                addView(ctx.outlinedButton("Outlined") {})
                addView(cardTitle("Card"))
                addView(ctx.filterChip("Chip", true) {})
                label.text = if (on) "Shown" else "Hidden"
                builder.setItems(arrayOf("First", "Second")) { _, _ -> }
                ViewCompat.addAccessibilityAction(view, "Do it") { _, _ -> true }
                ViewCompat.setStateDescription(view, "Selected")
            }
        """.trimIndent()
        assertEquals(
            listOf(
                "Realistic keycaps", "A note over two lines", "Title ", "Copy", "One", "Two", "A label", "Described", "Sent",
                "Sure?", "Really", "Yes", "Wiki", "Read it", "Refresh", "On now", "Off now", "Outlined", "Card", "Chip",
                "Shown", "Hidden", "First", "Second", "Do it", "Selected",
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

    internal companion object {
        /**
         * "File.kt: the literal's text": the literals allowed to stay in the code. Only names that are the
         * same in every language belong here, each with its reason.
         */
        val ALLOWED = setOf(
            // The sample key of a rim card: one capital letter, drawn the same in every language.
            "RimPickers.kt: A",
            // The unit of a size slider: "dp" is written the same in Russian and Hebrew.
            "LookPages.kt:  dp",
            // The name of a file in the open-source licences (NOTICE), not a word of the interface.
            "OpenSourcePage.kt: NOTICE",
        )

        /** Files that read an enum's `.title` on purpose. */
        val ENUM_NAMES_ALLOWED = setOf(
            // LegendFont.title is the font's own name (Rubik, Heebo ...), the same in every language.
            "FontGallery.kt",
        )

        /**
         * The page DSL (SettingsUi.kt and its helpers) and the Android calls whose arguments a person reads:
         * any string literal among their arguments is shown text.
         */
        val SHOWN_BY_CALL = Regex(
            """\b(?:title|section|subheading|note|statusLine|button|outlinedButton|switch|slider|choiceRow|navRow|""" +
                """headerAction|cardTitle|cardMarks|dataLine|small|detail|twoLineRow|filterChip|""" +
                """setTitle|setMessage|setText|setHint|setContentDescription|setPositiveButton|setNegativeButton|""" +
                """setNeutralButton|setItems|setStateDescription|addAccessibilityAction|makeText)\("""
        )

        /** A property a view shows: its whole value, to the end of the line (an if/else has two literals). */
        val SHOWN_BY_PROPERTY = Regex("""\b(?:text|contentDescription|hint|label)\s*=(?!=)""")

        /**
         * The literals, with their templates cut out, that [source] gives to a call or a property that shows
         * text ([calls] names the calls), in the order they are written. A literal without a letter (a glyph, a sign) is not text.
         */
        fun literalTexts(source: String, calls: Regex = SHOWN_BY_CALL): List<String> {
            val code = withoutComments(source)
            val found = sortedMapOf<Int, String>()
            fun collect(from: Int, to: Int) {
                var i = from
                var depth = 0
                while (i < to) {
                    when (code[i]) {
                        '"' -> {
                            val (text, next) = readLiteral(code, i)
                            if (text.any { it.isLetter() }) found[i] = text
                            i = next
                            continue
                        }
                        '\'' -> { i = skipChar(code, i); continue }
                        // A lambda among the arguments is code, not text.
                        '{' -> { depth++; i++; while (i < to && depth > 0) { if (code[i] == '{') depth++ else if (code[i] == '}') depth--; i++ }; continue }
                    }
                    i++
                }
            }
            for (match in calls.findAll(code)) {
                val open = match.range.last + 1
                collect(open, endOfArguments(code, open))
            }
            for (match in SHOWN_BY_PROPERTY.findAll(code)) {
                val start = match.range.last + 1
                collect(start, code.indexOf('\n', start).let { if (it < 0) code.length else it })
            }
            return found.values.toList()
        }

        /** The index of the `)` that closes the call whose arguments start at [from], strings skipped. */
        private fun endOfArguments(code: String, from: Int): Int {
            var depth = 1
            var i = from
            while (i < code.length && depth > 0) {
                when (code[i]) {
                    '"' -> { i = readLiteral(code, i).second; continue }
                    '\'' -> { i = skipChar(code, i); continue }
                    '(' -> depth++
                    ')' -> depth--
                }
                i++
            }
            return i - 1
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
                    !raw && c == '\\' -> {
                        // \n, \t and the like are no letters; \" \\ \$ stand for themselves.
                        val e = s.getOrElse(i + 1) { ' ' }
                        text.append(if (e in "ntrbu") ' ' else e)
                        i += 2
                    }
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
