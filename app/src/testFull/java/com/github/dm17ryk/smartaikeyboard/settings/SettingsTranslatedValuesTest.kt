package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.about.Installers
import com.github.dm17ryk.smartaikeyboard.feedback.CrashKind
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import com.github.dm17ryk.smartaikeyboard.llm.Gguf
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.ModelImporter
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelKind
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Pick
import com.github.dm17ryk.smartaikeyboard.llm.catalog.SortBy
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Source
import com.github.dm17ryk.smartaikeyboard.llm.download.DownloadItem
import com.github.dm17ryk.smartaikeyboard.llm.download.Failure
import com.github.dm17ryk.smartaikeyboard.llm.download.LinkDownload
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.ENGINE_DETAIL
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.LANGUAGES
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.setLanguage
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.Companion.shownTexts
import com.github.dm17ryk.smartaikeyboard.settings.SettingsTranslatedTextsTest.English
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast

/**
 * The values Settings words (#775), and the check of [SettingsTranslatedTextsTest] itself: it must
 * find an English text a page or a toast shows.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsTranslatedValuesTest {

    private val app = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() {
        InstallSource.forTests = null
        app.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Each problem, failure, label and line Settings can show, in Russian and in Hebrew. */
    @Test
    fun `every worded value is in the language`() {
        val found = LANGUAGES.flatMap { language ->
            setLanguage(language)
            val known = English(language, app, extraData = listOf("Qwen", ENGINE_DETAIL, "org.telegram.messenger"))
            known.problems(wordedValues(app).map { "$language: $it" })
        }
        assertEquals("worded values with English in them (#775)", emptyList<String>(), found)
    }

    /** An English text put in a page, and one in a toast, are found; the page's own texts are not. */
    @Test
    fun `an English text in a view or a toast is found`() {
        LANGUAGES.forEach { language ->
            setLanguage(language)
            ShadowToast.reset()
            InstallSource.forTests = Installers("com.google.android.packageinstaller", null)
            val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.ABOUT.name)
            val problems = Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
                val activity = controller.setup().get()
                idle()
                val page = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first().getChildAt(0) as ViewGroup
                page.addView(TextView(activity).apply { text = "Downloaded twice" })
                Toast.makeText(activity, "Saved for later", Toast.LENGTH_SHORT).show()
                idle()
                English(language, app).problems(shownTexts(activity))
            }
            assertEquals(language, listOf("page: Downloaded twice", "toast: Saved for later"), problems.map { it.substringBefore(" [") })
        }
    }

    /**
     * Every built-in theme and collection has its name in the languages (#775), and a style saved before
     * the names were translated opens with the same theme: the id is the key, never the name.
     */
    @Test
    fun `every built-in theme is named and a saved theme opens unchanged`() {
        assertEquals(emptyList<String>(), Themes.ALL.map { it.id }.filter { it !in NAMED_THEME_IDS })
        assertEquals(emptyList<String>(), Themes.COLLECTIONS.map { it.first }.filter { it !in TITLED_COLLECTIONS })
        // As an older build saved it: the theme's id under the style's key.
        app.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE).edit().putString(KeyboardStyle.THEME, "ivory_brass").commit()
        setLanguage("ru")
        val theme = StylePrefs.load(app).theme
        assertEquals("ivory_brass", theme.id)
        assertEquals("Ivory & Brass", theme.name)
        assertEquals(app.getString(R.string.theme_ivory_brass), theme.label(app))
        assertEquals("Кость и латунь", theme.label(app))
        // A theme no build names (a user's own) keeps its text.
        assertEquals("My blue", theme.copy(id = "own_1", name = "My blue").label(app))
    }

    private fun wordedValues(c: Context): List<String> {
        val gb = 1_000_000_000L
        val problems = listOf(
            ModelProblem.NoSpace(2 * gb, gb), ModelProblem.NoSpaceForDefault(5 * gb, gb), ModelProblem.TooBig(7 * gb, 8 * gb),
            ModelProblem.NotChat, ModelProblem.NoTemplate, ModelProblem.Already, ModelProblem.CopyFailed, ModelProblem.NoRoom,
            ModelProblem.Unreadable, ModelProblem.NoAccess, ModelProblem.NotGguf, ModelProblem.Damaged, ModelProblem.OldGguf(1),
            ModelProblem.NoArchitecture, ModelProblem.DownloadFailed(1008),
        )
        val failures = LlmFailure.Kind.entries.filter { it != LlmFailure.Kind.OTHER }.flatMap { kind ->
            listOf(LlmFailure(kind, "x"), LlmFailure(kind, "x", ENGINE_DETAIL))
        }
        val item = DownloadItem("a", "A", "a.gguf", "https://example.org/a.gguf", 2 * gb, doneBytes = gb, bytesPerSecond = 8_500_000)
        return problems.map { it.text(c) } + Failure.entries.map { it.text(c) } + LinkDownload.Problem.entries.map { it.text(c) } +
            failures.map { it.text(c) } +
            listOf(
                ModelImporter.State.Ended(added = "Qwen").text(c), ModelImporter.State.Ended(problem = ModelProblem.NotGguf).text(c),
                ModelImporter.State.Ended().text(c), ModelRegistry.Notice("Qwen", LlmFailure.processStopped()).text(c),
                c.progressText(item), c.speed(300_000), c.size(386_000_000), c.gb(4_800_000_000),
                ChatFormat.CHATML_NO_THINK.label(c), quantLabel(c, Gguf.UNKNOWN_QUANT), c.getString(R.string.ai_error_hot),
            ) +
            listOf("vision", "tools", "thinking").map { tagLabel(c, it) } +
            SortBy.entries.map { it.label(c) } + FilterDimension.entries.map { it.label(c) } + ModelKind.entries.map { it.label(c) } +
            Source.entries.map { it.label(c) } + Pick.Tier.entries.map { it.label(c) } + CrashKind.entries.map { it.label(c) } +
            Style.entries.map { it.label(c) } +
            listOf(InstallSource.Origin.Updater, InstallSource.Origin.ApkFile, InstallSource.Origin.ApkFileFrom("org.telegram.messenger"))
                .map { it.label(c) } +
            GithubLinks.WIKI_PAGES.flatMap { it.texts(c).toList() } +
            Themes.ALL.map { it.label(c) } + Themes.COLLECTIONS.map { collectionLabel(c, it.first) }
    }
}
