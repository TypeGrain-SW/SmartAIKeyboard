package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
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

/**
 * The code license, and ML Kit's terms with the translation disclaimer Google requires in the app (#149).
 * Every data set and library, with its author and license, is on the Open source page (#115).
 */
private const val LICENSES_TEXT =
    "Typegrain's source code is public under the PolyForm Noncommercial License 1.0.0: it is free for " +
        "noncommercial use, such as personal study, research and hobby projects, or by charities, schools and " +
        "public institutions. Commercial use needs a separate license from the author. Earlier versions " +
        "published under the Apache License 2.0 stay under it. The name and logo are not covered by the " +
        "code license. The data and libraries it is built with keep their own licenses: see Open source below.\n\n" +
        "Translation and language detection: Google ML Kit, under the ML Kit Terms of Service (developers.google.com/ml-kit/terms). " +
        "THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE. GOOGLE DISCLAIMS ALL WARRANTIES RELATED TO THE TRANSLATIONS, " +
        "EXPRESS OR IMPLIED, INCLUDING ANY WARRANTIES OF ACCURACY, RELIABILITY, AND ANY IMPLIED WARRANTIES OF MERCHANTABILITY, " +
        "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.\n\n" +
        "Source code, the full notices and how to ask for a commercial license: github.com/TypeGrain-SW/SmartAIKeyboard\n\n" +
        "License text: polyformproject.org/licenses/noncommercial/1.0.0\n" +
        "Required Notice: Copyright dm17ryk (https://github.com/dm17ryk)"

fun aboutPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    // Release builds update themselves from the published releases (#335); development builds through
    // Debug mode. The Play build has no updater at all (#180): Distribution gives no section there.
    val updates = Distribution.updatesSection(host)
    val root = ctx.column {
        addView(ctx.section(ctx.getString(R.string.app_name)))
        addView(buildInfo(host))
        addView(ctx.note("A keyboard that corrects and learns on the phone. English, Russian and Hebrew come first; more languages are on the way."))
        updates?.let { addView(it.root) }

        addView(ctx.section("Licenses"))
        addView(ctx.note(LICENSES_TEXT))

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
    val lines = listOf(
        "Version ${info.versionName} (build ${PackageInfoCompat.getLongVersionCode(info)})",
        "Built ${dateTime(BuildConfig.BUILD_TIME)}, ${if (BuildConfig.BUILD_SOURCE == "CI") "on CI" else "locally on a PC"}",
        "Commit ${BuildConfig.GIT_SHA} on ${BuildConfig.GIT_BRANCH}" + if (BuildConfig.GIT_DIRTY) ", with uncommitted changes" else "",
        installedLine(info),
        "Installed from ${installSource(ctx)}",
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
        addView(ctx.navRow("🆕", "What's new", "${notes.size} changes, $fresh new with this update") {
            host.open(SettingsPage.WHATS_NEW)
        }, navRowParams(ctx))
        addView(ctx.navRow("🧪", "Test guide", if (toTest == 0) "Everything here was tried" else "$toTest to test, untried first") {
            host.open(SettingsPage.TEST_GUIDE)
        }, navRowParams(ctx))
    }
}

/** [description] with the number of changes still to test in front, when there are any (the home list's About row). */
internal fun withToTest(ctx: Context, description: String): String {
    val toTest = TestGuide.toTest(ChangeLog.guide(ctx))
    return if (toTest == 0) description else "🧪 $toTest to test · $description"
}

/** Every change note of this build by the day it was merged, newest first; those that came with this update are marked New. */
fun whatsNewPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val notes = ChangeLog.load(ctx)
    ChangeLog.register(ctx, notes)
    val installed = ChangeLog.installedAt(ctx)
    val root = ctx.column {
        addView(ctx.note("Every change in this build, newest first. New: it came with the update installed ${dateTime(installed)}."))
        if (notes.isEmpty()) addView(ctx.note("This build has no change notes."))
        notes.groupBy { day(it.mergedAt) }.forEach { (_, sameDay) ->
            addView(ctx.section(DateFormat.getDateInstance(DateFormat.FULL).format(Date(sameDay.first().mergedAt))))
            sameDay.forEach { dated ->
                val isNew = ChangeLog.state(ctx, dated.note.id, installed).firstSeen >= installed
                addView(ctx.changeRow(dated.note, isNew), navRowParams(ctx))
            }
        }
    }
    return PageContent(root)
}

/**
 * The test guide: each change with what to try and what to watch for, untried first, newest first.
 * Coming back to Settings (after trying something in another app) updates what was tried.
 */
fun testGuidePage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val intro = ctx.note(
        "A change counts as tried when the keyboard sees its feature used after the build with it came to this phone. " +
            "It counts feature names only, never what you type, and nothing in password or private fields. " +
            "Changes with nothing to count: switch on Done once you have tested them."
    )
    val root = ctx.column {}
    // Rebuilt whenever what was tried may have changed (back from another app, Done switched), so each
    // change moves to its group and the counts stay right.
    fun fill() {
        val (untried, tried) = ChangeLog.guide(ctx).partition { !it.tried }
        fun addCards(list: List<GuideEntry>) = list.forEach { entry ->
            root.addView(ctx.guideCard(entry) { root.post { fill() } }, navRowParams(ctx))
        }
        root.removeAllViews()
        root.addView(intro)
        root.addView(ctx.section("To test (${untried.size})"))
        if (untried.isEmpty()) root.addView(ctx.note("Everything in this build was tried."))
        addCards(untried)
        if (tried.isNotEmpty()) {
            root.addView(ctx.section("Tried (${tried.size})"))
            addCards(tried)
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
    addView(small(listOfNotNull(if (isNew) "🆕 New with this update" else null, refs(note)).joinToString(" · ")))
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
        status.text = statusText(e, System.currentTimeMillis())
        status.setTypeface(null, if (TestGuide.overdue(e, System.currentTimeMillis())) Typeface.BOLD else Typeface.NORMAL)
    }
    val card = column {
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = outline()
        addView(TextView(context).apply {
            text = note.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        addView(small(listOf(refs(note), "merged ${dateTime(first.dated.mergedAt)}").joinToString(" · ")))
        addView(status)
        addView(TextView(context).apply {
            text = note.summary
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(6))
        })
        addView(bullets("Test", note.steps))
        if (note.watchFor.isNotEmpty()) addView(bullets("Watch for", note.watchFor))
        addView(small(
            if (note.events.isEmpty()) "Nothing to count: switch on Done once tested."
            else "Counts as tried on: ${note.events.joinToString(", ")}"
        ))
        addView(switch("Done", first.done) { done ->
            ChangeLog.setDone(context, note.id, done)
            changed()
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    show(first)
    return card
}

/** "Tried 3× · last …", "Marked done", "Tested on … (before this guide)" or "Not tried yet", with a reminder when overdue. */
private fun statusText(e: GuideEntry, now: Long): String {
    val parts = mutableListOf<String>()
    if (e.tries > 0) parts += "✅ Tried ${e.tries}×" + (e.lastTried?.let { " · last ${dateTime(it)}" } ?: "")
    if (e.done) parts += if (e.tries > 0) "marked done" else "✅ Marked done"
    if (parts.isEmpty() && e.note.testedOn != null) parts += "✅ Tested on ${e.note.testedOn}, before this guide"
    if (parts.isEmpty()) parts += if (TestGuide.overdue(e, now)) "⏰ Not tried yet: it came ${ago(now, e.firstSeen)}" else "Not tried yet"
    return parts.joinToString(" · ")
}

private fun Context.bullets(heading: String, items: List<String>) = TextView(this).apply {
    text = "$heading:\n" + items.joinToString("\n") { "• $it" }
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

private fun installedLine(info: PackageInfo): String =
    if (info.lastUpdateTime <= info.firstInstallTime) "Installed ${dateTime(info.firstInstallTime)}"
    else "Installed ${dateTime(info.firstInstallTime)}, updated ${dateTime(info.lastUpdateTime)}"

/** adb, the Play Store, an APK file, Typegrain's own updater, ... (see [InstallSource.label]). */
private fun installSource(ctx: Context): String = try {
    val (installing, initiating) = installerPackages(ctx.packageManager, ctx.packageName)
    InstallSource.label(installing, initiating, ctx.packageName)
} catch (e: PackageManager.NameNotFoundException) {
    "unknown"
} catch (e: SecurityException) {
    "unknown"
}

/** The package that installed this app and, on Android 11+, the one that started the install. */
@Suppress("DEPRECATION")
private fun installerPackages(pm: PackageManager, pkg: String): Pair<String?, String?> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        pm.getInstallSourceInfo(pkg).let { it.installingPackageName to it.initiatingPackageName }
    } else {
        pm.getInstallerPackageName(pkg) to null
    }

private fun dateTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

private fun day(millis: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

private const val DAY_MS = 24L * 60 * 60 * 1000

private fun ago(now: Long, then: Long): String = when (val days = ((now - then) / DAY_MS).toInt()) {
    0 -> "today"
    1 -> "yesterday"
    else -> "$days days ago"
}
