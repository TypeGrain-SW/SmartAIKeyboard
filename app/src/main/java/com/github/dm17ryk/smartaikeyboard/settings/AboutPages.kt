package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.pm.PackageInfoCompat
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.ChangeLog
import com.github.dm17ryk.smartaikeyboard.about.ChangeNote
import com.github.dm17ryk.smartaikeyboard.about.GuideEntry
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.about.TestGuide
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// About's build info, What's new and the test guide (#223), built from the change notes in this build.

// The code license, and ML Kit's terms with the translation disclaimer Google requires in the app (#149),
// are the string R.string.about_licenses_text. Every data set and library, with its author and license,
// is on the Open source page (#115).

fun aboutPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    // Release builds update themselves from the published releases (#335), or say that Obtainium does
    // when it installed them (#457); development builds through Debug mode. The Play build has no
    // updater at all (#180): Distribution gives no section there.
    val updates = Distribution.updatesSection(host)
    val root = ctx.column {
        addView(ctx.section(ctx.getString(R.string.app_name)))
        addView(buildInfo(host))
        addView(ctx.note(R.string.about_tagline))
        updates?.let { addView(it.root) }
        val wizard = SettingsPage.WIZARD
        addView(ctx.navRow(wizard.glyph, ctx.getString(R.string.wizard_again), ctx.getString(wizard.descriptionRes)) {
            WizardUi.open(WizardPage.KEYBOARD)
            host.open(wizard)
        }, navRowParams(ctx))
        val tutorial = SettingsPage.TUTORIAL
        addView(ctx.navRow(tutorial.glyph, ctx.getString(R.string.tutorial_again), ctx.getString(tutorial.descriptionRes)) { host.open(tutorial) }, navRowParams(ctx))

        addView(ctx.section(R.string.about_licenses_section))
        addView(ctx.note(R.string.about_licenses_text))

        addView(legalLinks(host))
    }
    return PageContent(root, onStart = { updates?.onStart?.invoke() })
}

/**
 * The top of About: version, when and where this build was made (CI or a local PC) and from which
 * commit, when it was installed and from where, and the rows to What's new and the test guide.
 */
internal fun buildInfo(host: SettingsHost): View {
    val ctx = host.activity
    val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    val built = dateTime(BuildConfig.BUILD_TIME)
    val lines = listOf(
        ctx.getString(R.string.about_version, info.versionName, PackageInfoCompat.getLongVersionCode(info)),
        ctx.getString(if (BuildConfig.BUILD_SOURCE == "CI") R.string.about_built_ci else R.string.about_built_local, built),
        ctx.getString(
            if (BuildConfig.GIT_DIRTY) R.string.about_commit_dirty else R.string.about_commit,
            BuildConfig.GIT_SHA, BuildConfig.GIT_BRANCH,
        ),
        installedLine(ctx, info),
        ctx.getString(R.string.about_installed_from, installSource(ctx)),
    )
    val notes = ChangeLog.load(ctx)
    val guide = ChangeLog.guide(ctx, notes)
    val installed = ChangeLog.installedAt(ctx)
    val fresh = guide.count { it.firstSeen >= installed }
    val toTest = TestGuide.toTest(guide)
    return ctx.column {
        addView(TextView(ctx).apply {
            text = lines.joinToString("\n")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextIsSelectable(true)
            setPadding(0, 0, 0, ctx.dp(12))
        })
        addView(ctx.navRow("🆕", ctx.getString(SettingsPage.WHATS_NEW.titleRes), ctx.getString(R.string.about_whats_new_desc, notes.size, fresh)) {
            host.open(SettingsPage.WHATS_NEW)
        }, navRowParams(ctx))
        val guideDesc = if (toTest == 0) ctx.getString(R.string.about_test_guide_all_tried) else ctx.getString(R.string.about_test_guide_count, toTest)
        addView(ctx.navRow("🧪", ctx.getString(SettingsPage.TEST_GUIDE.titleRes), guideDesc) {
            host.open(SettingsPage.TEST_GUIDE)
        }, navRowParams(ctx))
    }
}

/** [description] with the number of changes still to test in front, when there are any (the home list's About row). */
internal fun withToTest(ctx: Context, description: String): String {
    val toTest = TestGuide.toTest(ChangeLog.guide(ctx))
    return if (toTest == 0) description else ctx.getString(R.string.about_to_test_prefix, toTest, description)
}

/** Every change note of this build by the day it was merged, newest first; those that came with this update are marked New. */
fun whatsNewPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val notes = ChangeLog.load(ctx)
    ChangeLog.register(ctx, notes)
    val installed = ChangeLog.installedAt(ctx)
    val root = ctx.column {
        addView(ctx.note(ctx.getString(R.string.about_whats_new_intro, dateTime(installed))))
        if (notes.isEmpty()) addView(ctx.note(R.string.about_whats_new_empty))
        addView(ctx.changeList(notes.size, ChangesShown()) { i ->
            val dated = notes[i]
            if (i == 0 || day(dated.mergedAt) != day(notes[i - 1].mergedAt)) {
                addView(ctx.section(DateFormat.getDateInstance(DateFormat.FULL).format(Date(dated.mergedAt))))
            }
            val isNew = ChangeLog.state(ctx, dated.note.id, installed).firstSeen >= installed
            addView(ctx.changeRow(dated.note, isNew), navRowParams(ctx))
        })
    }
    return PageContent(root)
}

/**
 * What's new and the test guide put up this many changes of a list at first, and as many more with each
 * tap on "Show more": all of them at once, hundreds by now, froze a slow phone (#1270).
 */
internal const val CHANGES_AT_ONCE = 25

/** How many changes of a list are up; a page that builds its list anew keeps it, so what was shown stays. */
internal class ChangesShown(var count: Int = CHANGES_AT_ONCE)

/** A list of [size] changes: the first [shown] of them, each put up by [add], and "Show more" under them while some are left. */
internal fun Context.changeList(size: Int, shown: ChangesShown, add: LinearLayout.(Int) -> Unit): LinearLayout = column {
    val list = this
    fun putUp(from: Int) {
        val end = minOf(shown.count, size)
        for (i in from until end) list.add(i)
        if (end == size) return
        lateinit var more: View
        more = button(getString(R.string.catalog_show_more, size - end)) {
            val next = list.childCount
            shown.count = end + CHANGES_AT_ONCE
            putUp(end)
            // With a keyboard or a D-pad the focus goes on to the first new change: not past it to the next button, and not to the top of the page.
            if (more.isFocused) list.getChildAt(next)?.takeFocus()
            list.removeView(more)
        }
        list.addView(more, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    putUp(0)
}

/** The focus on this view or on a button in it; one that only shows text takes none by itself. */
private fun View.takeFocus() {
    if (requestFocus()) return
    isFocusable = true
    requestFocus()
}

/**
 * The test guide: each change with what to try and what to watch for, untried first, newest first.
 * Coming back to Settings (after trying something in another app) updates what was tried.
 */
fun testGuidePage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val intro = ctx.note(R.string.about_guide_intro)
    val root = ctx.column {}
    val untriedShown = ChangesShown()
    val triedShown = ChangesShown()
    // Rebuilt whenever what was tried may have changed (back from another app, Done switched), so each
    // change moves to its group and the counts stay right.
    fun fill() {
        val (untried, tried) = ChangeLog.guide(ctx).partition { !it.tried }
        fun cards(list: List<GuideEntry>, shown: ChangesShown) = ctx.changeList(list.size, shown) { i ->
            addView(ctx.guideCard(list[i]) { root.post { fill() } }, navRowParams(ctx))
        }
        root.removeAllViews()
        root.addView(intro)
        root.addView(ctx.section(ctx.getString(R.string.about_guide_to_test, untried.size)))
        if (untried.isEmpty()) root.addView(ctx.note(R.string.about_guide_all_tried))
        root.addView(cards(untried, untriedShown))
        if (tried.isNotEmpty()) {
            root.addView(ctx.section(ctx.getString(R.string.about_guide_tried_section, tried.size)))
            root.addView(cards(tried, triedShown))
        }
    }
    fill()
    return PageContent(root, onStart = { fill() })
}

/** A What's new row: title, New mark, issue and PR, and what changed. */
private fun Context.changeRow(note: ChangeNote, isNew: Boolean): View = column {
    setPadding(dp(12), dp(10), dp(12), dp(10))
    background = outline()
    addView(TextView(context).apply {
        text = note.title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    })
    addView(small(listOfNotNull(if (isNew) getString(R.string.about_new_mark) else null, refs(note)).joinToString(" · ")))
    addView(small(note.summary).apply { alpha = 0.85f })
}

/** A test guide card; [changed] runs after Done is switched, so the page can regroup. */
private fun Context.guideCard(first: GuideEntry, changed: () -> Unit): View {
    val note = first.note
    val status = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(0, dp(4), 0, dp(4))
    }
    fun show(e: GuideEntry) {
        status.text = statusText(this, e, System.currentTimeMillis())
        status.setTypeface(null, if (TestGuide.overdue(e, System.currentTimeMillis())) Typeface.BOLD else Typeface.NORMAL)
    }
    val card = column {
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = outline()
        addView(TextView(context).apply {
            text = note.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        addView(small(listOf(refs(note), getString(R.string.about_guide_merged, dateTime(first.dated.mergedAt))).joinToString(" · ")))
        addView(status)
        addView(TextView(context).apply {
            text = note.summary
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(6))
        })
        addView(bullets(getString(R.string.about_guide_test), note.steps))
        if (note.watchFor.isNotEmpty()) addView(bullets(getString(R.string.about_guide_watch), note.watchFor))
        addView(small(
            if (note.events.isEmpty()) getString(R.string.about_guide_nothing_to_count)
            else getString(R.string.about_guide_counts_on, note.events.joinToString(", "))
        ))
        addView(switch(R.string.common_done, first.done) { done ->
            ChangeLog.setDone(context, note.id, done)
            changed()
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    show(first)
    return card
}

/** "Tried 3× · last …", "Marked done", "Tested on … (before this guide)" or "Not tried yet", with a reminder when overdue. */
private fun statusText(ctx: Context, e: GuideEntry, now: Long): String {
    val parts = mutableListOf<String>()
    if (e.tries > 0) {
        parts += e.lastTried?.let { ctx.getString(R.string.about_status_tried_last, e.tries, dateTime(it)) }
            ?: ctx.getString(R.string.about_status_tried, e.tries)
    }
    if (e.done) parts += ctx.getString(if (e.tries > 0) R.string.about_status_done_after_tries else R.string.about_status_done)
    if (parts.isEmpty() && e.note.testedOn != null) parts += ctx.getString(R.string.about_status_tested_on, e.note.testedOn)
    if (parts.isEmpty()) {
        parts += if (TestGuide.overdue(e, now)) {
            ctx.getString(R.string.about_status_overdue, ago(ctx, now, e.firstSeen))
        } else {
            ctx.getString(R.string.about_status_untried)
        }
    }
    return parts.joinToString(" · ")
}

private fun Context.bullets(heading: String, items: List<String>) = TextView(this).apply {
    text = heading + ":\n" + items.joinToString("\n") { "• $it" }
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    setPadding(0, 0, 0, dp(6))
}

private fun Context.small(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    alpha = 0.7f
}

private fun refs(note: ChangeNote): String =
    (note.issues.map { "#$it" } + listOfNotNull(note.pr?.let { "PR #$it" })).joinToString(", ")

private fun installedLine(ctx: Context, info: PackageInfo): String =
    if (info.lastUpdateTime <= info.firstInstallTime) ctx.getString(R.string.about_installed, dateTime(info.firstInstallTime))
    else ctx.getString(R.string.about_installed_updated, dateTime(info.firstInstallTime), dateTime(info.lastUpdateTime))

/** adb, the Play Store, Obtainium, an APK file, Typegrain's own updater, ... (see [InstallSource.origin]). */
private fun installSource(ctx: Context): String =
    InstallSource.read(ctx)?.let { InstallSource.origin(it.installing, it.initiating, ctx.packageName).label(ctx) }
        ?: ctx.getString(R.string.about_install_unknown)

private fun dateTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

private fun day(millis: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

private const val DAY_MS = 24L * 60 * 60 * 1000

private fun ago(ctx: Context, now: Long, then: Long): String = when (val days = ((now - then) / DAY_MS).toInt()) {
    0 -> ctx.getString(R.string.about_ago_today)
    1 -> ctx.getString(R.string.about_ago_yesterday)
    else -> ctx.resources.getQuantityString(R.plurals.about_ago_days, days, days)
}
