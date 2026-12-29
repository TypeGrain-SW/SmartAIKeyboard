package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.AppSources
import com.github.dm17ryk.smartaikeyboard.settings.SettingsLiteralsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keeps English out of the keyboard's code (#185), as SettingsLiteralsTest does for Settings: a button, menu,
 * title, note, description or notification comes from a string resource, never from a literal. Reads the
 * keyboard, its panels and the model downloads; the skins (ui/theme) draw no words of the interface.
 */
class KeyboardLiteralsTest {

    @Test
    fun `the keyboard and its panels write no text as a string literal`() {
        val found = sources().flatMap { (name, source) -> texts(source).map { "$name: $it" } }
        assertEquals(
            "Put these in strings_keyboard.xml (values, values-ru, values-iw) and use R.string (#185)",
            emptyList<String>(), found.filterNot { it in ALLOWED },
        )
        assertEquals("Remove from the allow-list, the literal is gone", emptyList<String>(), ALLOWED.filterNot { it in found })
    }

    @Test
    fun `the scan finds a literal in a button, a note, a notification and a property`() {
        val source = """
            private val copy = barButton("Copy", "Copy the art") { onCopy() }
            private val hide = button(R.drawable.ic_tb_hide, "Hide keyboard") { onHide() }
            panel.showNote("Cleared")
            builder.setContentTitle("Downloads")
            key.contentDescription = "Space"
            slot.contentDescription = emoji?.let { "Emoji ${'$'}it" }
            private val add = barButton(context.getString(R.string.style_add), context.getString(R.string.style_add_desc)) { onAdd() }
        """.trimIndent()
        assertEquals(listOf("Copy", "Copy the art", "Hide keyboard", "Cleared", "Downloads", "Space", "Emoji "), texts(source))
    }

    /** The texts with words in them; an escape such as \u00AB is a sign, not a word. */
    private fun texts(source: String): List<String> {
        val code = source.replace(ESCAPE, "")
        // The scan skips lambdas; a text made in one on the same line, as in ?.let { "..." }, is shown too.
        val inLambdas = IN_LAMBDA.findAll(code).joinToString("\n") { "text = ${it.groupValues[1]}" }
        return (SettingsLiteralsTest.literalTexts(code, CALLS) + SettingsLiteralsTest.literalTexts(inLambdas, CALLS)).filter { WORD.containsMatchIn(it) }
    }

    private fun sources(): List<Pair<String, String>> {
        val main = AppSources.roots.first { it.path.replace('\\', '/').contains("src/main/") }
        val files = main.walkTopDown().filter { f ->
            f.isFile && f.extension == "kt" && (f.parentFile.name in setOf("ui", "ime", "lens", "download") || f.name == "ModelStore.kt")
        }.toList()
        assertTrue("found too few keyboard sources under $main", files.size > 60)
        return files.sortedBy { it.name }.map { it.name to it.readText() }
    }

    private companion object {
        /** Two letters in a row; "dp" and the like never reach these calls. */
        val WORD = Regex("""\p{L}{2,}""")
        val ESCAPE = Regex("""\\u[0-9A-Fa-f]{4}""")

        val IN_LAMBDA = Regex("""\b(?:text|contentDescription|hint|label)\s*=(?!=)[^\n]*?\{\s*("[^\n]*)""")

        /** The calls whose text arguments a person reads or a screen reader says. */
        val CALLS = Regex(
            """\b(?:barButton|button|icon|iconButton|switch|picker|PanelSwitch|PanelSlider|DropDown|DropDownButton|setDone|""" +
                """showNote|showStatus|showSource|showAnswer|showArt|showMenu|showDownload|setEngine|setChoice|setChoices|setPair|""" +
                """setItems|setContentTitle|setContentText|setTitle|setDescription|NotificationChannel|DownloadNotice|makeText|""" +
                """setText|setHint|setContentDescription|setStateDescription|announceForAccessibility)\("""
        )

        /** "File.kt: the literal": allowed to stay, each with its reason. */
        val ALLOWED = setOf(
            "DynamicKeyboardView.kt: ABC", // the legend of the key back to the letters: the same in every language
        )
    }
}
