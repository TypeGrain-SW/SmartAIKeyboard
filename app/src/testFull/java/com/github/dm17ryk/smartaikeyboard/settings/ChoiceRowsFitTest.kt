package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.screenshots.CatalogScreens
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Every button of a choice can be read at the largest font (200 %) in English, Russian and Hebrew
 * (#882): none ends in an ellipsis, none loses a line and no word is broken in two. The pages and their
 * data are those of [SettingsTranslatedTextsTest].
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChoiceRowsFitTest(private val case: SettingsTranslatedTextsTest.Case) {

    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val nameExecutor = NameWork.executor

    @After
    fun tearDown() {
        CatalogScreens.clear()
        InstallSource.forTests = null
        ModelImporter.phoneForTests = null
        PersonalData.resetForTest()
        NameWork.executor = nameExecutor
    }

    @Test
    fun `every choice can be read at the largest font`() {
        if (case.language == "en") {
            RuntimeEnvironment.setQualifiers("+en-rUS")
            Locale.setDefault(Locale.US)
        } else {
            SettingsTranslatedTextsTest.setLanguage(case.language)
        }
        RuntimeEnvironment.setQualifiers("+w411dp-h891dp-420dpi")
        RuntimeEnvironment.setFontScale(2f)
        case.scene.prepare(app)
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, case.scene.page?.name)
        val problems = Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().visible().get()
            idle()
            case.scene.act(activity)
            idle()
            descendants(activity.window.decorView).filterIsInstance<MaterialButtonToggleGroup>().filter { it.isShown }
                .flatMap { group -> (0 until group.childCount).map { group.getChildAt(it) as MaterialButton } }
                .filter { it.isShown }.mapNotNull(::problem).toList()
        }
        assertEquals("${case.scene.id} in ${case.language}: buttons of a choice that cannot be read at 200 % (#882)", emptyList<String>(), problems)
    }

    private fun problem(button: MaterialButton): String? {
        val text = button.text.toString()
        val layout = button.layout ?: return "$text: not laid out"
        val lines = 0 until layout.lineCount
        val room = button.height - button.compoundPaddingTop - button.compoundPaddingBottom
        val why = when {
            lines.any { layout.getEllipsisCount(it) > 0 } -> "ellipsis"
            layout.lineCount > button.maxLines || layout.getLineEnd(layout.lineCount - 1) < text.length -> "a line is lost"
            layout.getLineBottom(layout.lineCount - 1) > room -> "taller than the button"
            lines.any { layout.getLineWidth(it) > layout.width + 0.5f } -> "wider than the button"
            lines.drop(1).any { text[layout.getLineStart(it) - 1].let { c -> !c.isWhitespace() && c != '-' } } -> "a word broken in two"
            else -> return null
        }
        val group = button.parent as LinearLayout
        return "$text: $why (${button.width} px of ${group.width}, maxLines ${button.maxLines})"
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<SettingsTranslatedTextsTest.Case> {
            val scenes = SettingsTranslatedTextsTest.cases().filter { it.language == "ru" }.map { it.scene }
            return listOf("en", "ru", "iw").flatMap { language -> scenes.map { SettingsTranslatedTextsTest.Case(language, it) } }
        }
    }
}
