package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.res.AssetManager
import android.graphics.Paint
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import java.io.IOException

/**
 * Open source (#115): every data set and library in the app, with its author, license and link,
 * read from the NOTICE files in the app's assets (see [OpenSourceNotices]). Tapping a credit opens
 * its page in the browser. The key fonts come from [LegendFont], which holds their licenses.
 */
fun openSourcePage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val credits = loadCredits(ctx.assets)
    val root = ctx.column {
        addView(ctx.note(R.string.oss_intro))
        if (credits.isEmpty()) addView(ctx.note(R.string.oss_unreadable))
        listOf(
            R.string.oss_data_section to credits.filter { it.isData },
            R.string.oss_libraries_section to credits.filterNot { it.isData },
        ).forEach { (title, list) ->
            if (list.isEmpty()) return@forEach
            addView(ctx.section(title))
            list.forEach { addView(ctx.creditCard(it), navRowParams(ctx)) }
        }
        addView(ctx.section(R.string.oss_fonts_section))
        addView(ctx.note(ctx.getString(R.string.oss_fonts_notice, isolated(LegendFont.noticeText()))))
        addView(ctx.section(R.string.oss_notices_section))
        addView(ctx.navRow("📄", "NOTICE", ctx.getString(R.string.oss_notices_desc)) {
            ctx.openInTab(GithubLinks.NOTICE)
        }, navRowParams(ctx))
    }
    return PageContent(root)
}

/**
 * The credits of every NOTICE file in a top-level asset folder, folder by folder. A notice that
 * cannot be read or parsed is left out (and logged) rather than closing Settings; the unit tests
 * parse every shipped notice.
 */
internal fun loadCredits(assets: AssetManager): List<Credit> =
    (runCatching { assets.list("") }.getOrNull() ?: emptyArray()).sorted().flatMap { folder ->
        val names = runCatching { assets.list(folder) }.getOrNull()?.toSet() ?: emptySet()
        OpenSourceNotices.NOTICE_NAMES.filter { it in names }.flatMap { name ->
            try {
                assets.open("$folder/$name").bufferedReader(Charsets.UTF_8).use { OpenSourceNotices.parse(it.readText(), folder) }
            } catch (e: IOException) {
                Log.w(TAG, "Cannot read $folder/$name", e)
                emptyList()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Cannot parse $folder/$name", e)
                emptyList()
            }
        }
    }

private const val TAG = "OpenSource"

/** A credit: its name, author, license, note and files, the link it opens, and its license text link. */
private fun Activity.creditCard(credit: Credit): View = column {
    setPadding(dp(12), dp(12), dp(12), dp(12))
    background = outline()
    foreground = TypedValue().let {
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        context.getDrawable(it.resourceId)
    }
    addView(TextView(context).apply {
        text = credit.name
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    })
    addView(detail(getString(R.string.oss_by, credit.by)))
    addView(detail(getString(R.string.oss_license, credit.license)))
    if (credit.note.isNotEmpty()) addView(detail(credit.note))
    if (credit.files.isNotEmpty()) addView(detail(getString(R.string.oss_in_app, credit.files.joinToString(", "))))
    addView(detail(OpenSourceNotices.displayLink(credit.link) + " ›"))
    if (credit.licenseLink.isNotEmpty()) {
        addView(detail(getString(R.string.oss_license_text)).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
            setPadding(0, dp(8), 0, dp(4))
            contentDescription = getString(R.string.oss_license_text_desc, credit.name)
            setOnClickListener { openLink(credit.licenseLink) }
        })
    }
    contentDescription = getString(R.string.oss_card_desc, credit.name, credit.by, credit.license)
    setOnClickListener { openLink(credit.link) }
}

/** A line of a credit card, smaller than its name. */
private fun Activity.detail(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    alpha = 0.75f
    setPadding(0, dp(2), 0, 0)
}
