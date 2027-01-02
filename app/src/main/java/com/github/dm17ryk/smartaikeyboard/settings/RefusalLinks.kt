package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.github.dm17ryk.smartaikeyboard.R

// A message that refuses something, or says that something is off, leads to where it is allowed (#1304).

/** Where a message leads: [label] says it ("Open Debug"), [open] goes there. */
internal class PageLink(val label: String, val open: () -> Unit)

/** A link to [page], at its setting labelled [setting] when there is one ([SettingsHost.openAt]). */
internal fun SettingsHost.linkTo(page: SettingsPage, setting: String?) =
    PageLink(activity.getString(R.string.open_page, activity.getString(page.titleRes))) { openAt(page, setting) }

internal fun SettingsHost.linkTo(page: SettingsPage, @StringRes setting: Int = 0) =
    linkTo(page, if (setting == 0) null else activity.getString(setting))

/** The app's own page in the phone's settings, with its permissions. */
internal fun Activity.permissionsLink() = PageLink(getString(R.string.voice_consent_app_settings)) {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}

/** [link] as a button under its message: a button for TalkBack too, high enough for a finger, on as many lines as it needs. */
internal fun LinearLayout.addLink(link: PageLink) = addView(
    context.textButton(link.label, link.open).apply {
        isSingleLine = false
        maxLines = Int.MAX_VALUE
        ellipsize = null
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        insetTop = 0
        insetBottom = 0
        minHeight = context.dp(TOUCH_DP)
        minimumHeight = context.dp(TOUCH_DP)
        setPaddingRelative(0, paddingTop, context.dp(8), paddingBottom) // in line with the message above
    },
    LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.START },
)

/** A status line whose message can lead somewhere: the text, and under it a button for each link. Hidden while it is empty. */
internal class LinkLine(context: Context, text: String = "", links: List<PageLink> = emptyList()) : LinearLayout(context) {
    private val message = context.statusLine(text).apply { accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }

    init {
        orientation = VERTICAL
        addView(message, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        links.forEach(::addLink)
        isVisible = text.isNotEmpty()
    }

    fun show(text: String, links: List<PageLink> = emptyList()) {
        message.text = text
        removeViews(1, childCount - 1)
        links.forEach(::addLink)
        isVisible = true
    }
}

private const val TOUCH_DP = 48
