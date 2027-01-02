package com.github.dm17ryk.smartaikeyboard.settings

import android.animation.ValueAnimator
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.llm.LlmService
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** Turns the system's animations off (Accessibility > Remove animations) or on again. */
internal fun systemAnimations(on: Boolean) {
    ReflectionHelpers.callStaticMethod<Any?>(
        ValueAnimator::class.java, "setDurationScale", ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, if (on) 1f else 0f),
    )
}

/**
 * The settings search's index (#60) against the pages themselves: each page is opened as the user opens it, and every
 * switch, slider, choice, row and button on it must be in [SettingsIndex]; and each entry must lead to its place.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsIndexTest {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun aPhoneThatRunsTheModel() {
        NativeLlm.obstacleSource = { null }
        systemAnimations(false) // the ring stands still, and time does not run on by itself
        FirstRunHelp.step(app).markShown()
        // On-device AI asks the model process for its status: one that never answers.
        val silent = Messenger(Handler(Looper.getMainLooper()) { true })
        shadowOf(app as Application).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), silent.binder)
    }

    @After
    fun theRealPhone() {
        NativeLlm.obstacleSource = null
        systemAnimations(true)
    }

    private fun open(page: SettingsPage?, check: (SettingsActivity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page?.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { c ->
            val activity = c.setup().get()
            idle()
            check(activity)
        }
    }

    private fun scroll(activity: SettingsActivity) = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()

    @Test
    fun `every setting on every page is in the index`() {
        val missing = mutableListOf<String>()
        for (page in listOf<SettingsPage?>(null) + SettingsPage.entries.filter { it.available && it.linkable && it !in NO_SETTINGS }) open(page) { activity ->
            val known = SettingsIndex.entries(activity).filter { it.page == page }.map { it.title(activity) }.toSet()
            val elsewhere = elsewhere(activity)
            for (control in controls(scroll(activity))) {
                val name = control.name
                if (name !in known && name !in elsewhere && !isPart(page, control, activity)) missing += "${page?.name ?: "home"}: ${control.kind} \"$name\""
            }
        }
        assertTrue("Add these to SettingsIndex, or people cannot find them by searching (#60):\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun `each result opens its page at its setting`() = eachOpensItsPlace()

    @Test
    @Config(qualifiers = "ru")
    fun `each result opens its page at its setting in Russian`() = eachOpensItsPlace()

    @Test
    @Config(qualifiers = "iw")
    fun `each result opens its page at its setting in Hebrew`() = eachOpensItsPlace()

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp")
    fun `a tablet's own settings are found on a tablet`() = open(null) { activity ->
        val entry = SettingsIndex.entries(activity).single { it.label == R.string.tablet_keys_switch }
        assertPointedOut(activity, entry)
    }

    @Test
    fun `a phone does not offer a tablet's settings`() =
        assertTrue(SettingsIndex.entries(app).none { it.label == R.string.tablet_keys_switch })

    private fun eachOpensItsPlace() = open(null) { activity ->
        val wrong = SettingsIndex.entries(activity).mapNotNull { e -> runCatching { assertPointedOut(activity, e) }.exceptionOrNull()?.message }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    private fun assertPointedOut(activity: SettingsActivity, entry: SearchEntry) {
        val what = "${entry.page?.name ?: "home"}: ${entry.title(activity)}"
        activity.openFound(entry)
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SCROLLED_MS))
        val heading = activity.getString(entry.page?.titleRes ?: R.string.app_name)
        assertTrue("$what: its page is not open", descendants(activity.window.decorView).any { it is TextView && it.isShown && it.text.toString() == heading })
        if (entry.wholePage) return
        val scroll = scroll(activity)
        val marked = descendants(scroll).filter { it.getTag(R.id.spotlight) != null }.toList()
        assertEquals("$what: is not pointed out", 1, marked.size)
        assertTrue("$what: has no ring", marked.single().foreground is GradientDrawable)
        val texts = descendants(marked.single()).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        val labels = listOfNotNull(entry.title(activity), entry.within.takeIf { it != 0 }?.let(activity::getString))
        assertTrue("$what: $texts is pointed out", texts.any { t -> labels.any { t == it || t == it.uppercase() || t.startsWith("$it: ") } })
        val place = android.graphics.Rect(0, 0, marked.single().width, marked.single().height)
        scroll.offsetDescendantRectToMyCoords(marked.single(), place)
        assertTrue("$what: is not on the screen: $place, scrolled to ${scroll.scrollY} of ${scroll.height}", place.top >= scroll.scrollY && place.top < scroll.scrollY + scroll.height)
    }

    private class Control(val kind: String, val name: String, val heading: String)

    /** What the user can set or open under [root], by the name the page gives it. */
    private fun controls(root: View): List<Control> {
        val found = mutableListOf<Control>()
        var heading = ""
        fun add(kind: String, name: String) { found += Control(kind, name, heading) }
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            when {
                v is CompoundButton -> add("switch", v.text.toString())
                v is Slider -> add("slider", ((v.parent as ViewGroup).getChildAt(0) as? TextView)?.text.toString().substringBefore(": "))
                v is MaterialButtonToggleGroup -> add("choice under", heading)
                v is android.widget.Spinner -> add("list under", heading)
                v is MaterialButton -> add("button", v.text.toString())
                // A row with a title (navRow): its texts are its own.
                v is LinearLayout && v.isClickable && v.orientation == LinearLayout.HORIZONTAL ->
                    add("row", ((v.getChildAt(1) as? ViewGroup)?.getChildAt(0) as? TextView)?.text?.toString() ?: v.contentDescription.toString())
                v is ViewGroup -> for (i in 0 until v.childCount) walk(v.getChildAt(i))
                // Headings: a section in capitals, or a subheading.
                v is TextView && v !is Button && v !is EditText && isHeading(v) -> heading = headings[v.text.toString()] ?: v.text.toString()
            }
        }
        walk(root)
        return found
    }

    private fun isHeading(v: TextView) = v.letterSpacing > 0.05f || (v.alpha == 1f && v.textSize == 15f * v.resources.displayMetrics.scaledDensity)

    /** A section shows its title in capitals. */
    private val headings: Map<String, String> by lazy {
        SettingsIndex.entries(app).associate { e -> e.title(app).let { it.uppercase() to it } }
    }

    /** The titles of pages, which are results of their own, and the help pages in the browser, found by All pages. */
    private fun elsewhere(ctx: Context): Set<String> =
        (SettingsPage.entries.map { ctx.getString(it.titleRes) } + GithubLinks.WIKI_PAGES.map { it.texts(ctx).first }).toSet()

    /**
     * What needs no result of its own: a part of a setting that has one, or an item of a list whose page has one.
     * Kept short and by name, so a new control does not slip through.
     */
    private fun isPart(page: SettingsPage?, control: Control, ctx: Context): Boolean {
        fun named(vararg res: Int) = res.any { ctx.getString(it) == control.name }
        fun under(res: Int) = control.heading == ctx.getString(res)
        return when (page) {
            // The buttons of the cards that come and go, and the feedback form, a page of its own.
            null -> named(R.string.home_tip_show_me, R.string.help_feedback_section) || News.entries.any { named(it.action) }
            // Under Try it.
            SettingsPage.VIBRATION -> under(R.string.sound_try_it)
            // The buttons of the microphone's section and of the models' cards, which have results.
            SettingsPage.VOICE -> named(R.string.voice_allow, R.string.voice_microphone_stop, R.string.packs_download, R.string.language_packs_remove)
            // The languages themselves.
            SettingsPage.LANGUAGES -> control.kind == "row"
            // Try it's own buttons, and a language pack's.
            SettingsPage.AI -> named(R.string.ai_run, R.string.ai_stop) || named(R.string.packs_download, R.string.packs_delete)
            // The question about the age, asked where it matters.
            SettingsPage.HELP -> named(R.string.age_answer, R.string.age_change)
            // The samples of the vibration test, the token guide, a page of its own, and the refresh of own recognition's row.
            SettingsPage.DEBUG -> control.heading == "Vibration test" || control.name == "How to get a token" || control.name == "Look again"
            // The wizard and the tutorial are pages; the two texts are found on Help & feedback.
            SettingsPage.ABOUT -> named(R.string.tutorial_again, R.string.help_us_privacy, R.string.help_terms)
            // How its list is sorted, and which language of it is shown.
            SettingsPage.LEARNED_WORDS -> control.kind == "choice under" && control.name.isEmpty()
            // How the list is sorted; the models' own buttons; the link to Models, a page of its own, while nothing is downloading.
            SettingsPage.MODELS, SettingsPage.DOWNLOADS -> named(R.string.downloads_token_save, R.string.downloads_token_delete) ||
                (page == SettingsPage.DOWNLOADS && control.name == ctx.getString(R.string.open_page, ctx.getString(SettingsPage.MODELS.titleRes))) ||
                listOf(R.string.models_download_size, R.string.models_sort).any { control.name.startsWith(ctx.getString(it).substringBefore("%")) }
            SettingsPage.TOOLBAR_BUTTONS -> Tool.entries.any { it.title(ctx) == control.name }
            else -> false
        }
    }

    private companion object {
        const val SCROLLED_MS = 900L

        /** Pages that explain, or show one thing at hand: they have nothing to set. */
        val NO_SETTINGS = setOf(
            SettingsPage.WHATS_NEW, SettingsPage.TEST_GUIDE, SettingsPage.TUTORIAL, SettingsPage.HELP_US, SettingsPage.TOKEN_GUIDE,
            SettingsPage.FEEDBACK, SettingsPage.EMOTICONS, SettingsPage.OPEN_SOURCE, SettingsPage.MODEL, SettingsPage.VOICE_CONSENT,
        )
    }
}
