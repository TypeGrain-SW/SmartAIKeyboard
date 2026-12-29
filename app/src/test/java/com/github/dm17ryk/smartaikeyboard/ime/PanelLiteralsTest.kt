package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The messages of the keyboard's AI and picture panels come from the string resources (#883): none is
 * written in the code, and none is one of the English sentences the model's classes carry for the log.
 */
class PanelLiteralsTest {

    @Test
    fun `no panel writes a message of its own`() {
        val module = listOf(File("."), File("app")).first { File(it, "src/main/java").isDirectory }
        val root = File(module, "src/main/java/com/github/dm17ryk/smartaikeyboard")
        val found = FILES.flatMap { name ->
            val text = File(root, name).readText()
            PATTERNS.flatMap { pattern -> pattern.findAll(text).map { "$name: ${it.value.trim()}" } }
        }
        assertEquals(emptyList<String>(), found)
    }

    private companion object {
        val FILES = listOf(
            "ime/StylePanelController.kt", "ime/QuickFixController.kt", "ime/StyleRunner.kt",
            "ime/TranslatePanelController.kt", "ime/PictureArtPanelController.kt", "ime/DrawMeModel.kt",
            "ime/ArtStatus.kt", "ime/PanelTexts.kt", "translate/LlmTranslator.kt", "translate/MlKitTranslator.kt",
        )
        val PATTERNS = listOf(
            // A message call with words between quotes on its line, or on the next.
            Regex("""(showStatus|showNote|showSource|showArt|showAnswer|onStatus|onError|stop|Line)\(\s*"[^"\n]*\p{L}{2,}[^"\n]*""""),
            // A button's label that is neither from the resources nor hidden (null): words here, or made elsewhere.
            Regex("""showDownload\((?!\s*(null|context\.getString\(|packsLabel\())[^\n]*"""),
            Regex("""ThermalPolicy\.HOT_MESSAGE|failure\.english|REPLACED_NOTHING = """"),
        )
    }
}
