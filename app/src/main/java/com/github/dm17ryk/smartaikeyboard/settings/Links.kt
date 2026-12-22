package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import com.github.dm17ryk.smartaikeyboard.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// Opening GitHub pages from Settings, and copying text, with the no-browser case handled.

// Opening a page and the no-browser dialog take an Activity: a dialog needs one, and starting a
// browser from any other context would need FLAG_ACTIVITY_NEW_TASK.

/** Opens [url] in the browser. Without one, says so and offers to copy the link. True when it opened. */
internal fun Activity.openLink(url: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
    true
} catch (e: ActivityNotFoundException) {
    noBrowser(url)
    false
}

/**
 * Opens a GitHub form [url] (an issue form or a new discussion) in a real browser (#241). A plain
 * link would go to an app that catches github.com links, and the GitHub app opens its own empty
 * screen there, without the form or the fields filled in. So the default browser is named by its
 * package ([BrowserChoice]); without one, a browser's Custom Tab; then the plain link, which says
 * when there is no browser at all. True when something opened.
 */
internal fun Activity.openForm(url: String): Boolean {
    val uri = Uri.parse(url)
    val browser = browserPackage()
    if (browser != null && startOrFalse(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(browser))) {
        return true
    }
    val tabs = customTabsPackage()
    if (tabs != null) {
        val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
        tab.intent.setPackage(tabs)
        try {
            tab.launchUrl(this, uri)
            return true
        } catch (e: ActivityNotFoundException) {
            // fall through to the plain link
        }
    }
    return openLink(url)
}

/** The browser for a form: the default one, or the first other browser ([BrowserChoice.pick]). */
private fun Context.browserPackage(): String? = try {
    val probe = Intent(Intent.ACTION_VIEW, Uri.parse(BrowserChoice.NEUTRAL_URL)).addCategory(Intent.CATEGORY_BROWSABLE)
    @Suppress("DEPRECATION") // the flag-object overloads are Android 13+ only
    val default = packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    @Suppress("DEPRECATION")
    val all = packageManager.queryIntentActivities(probe, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.distinct()
    BrowserChoice.pick(default, all)
} catch (e: RuntimeException) {
    null
}

/** A browser with Custom Tabs, never the GitHub app; null when there is none. */
private fun Context.customTabsPackage(): String? = try {
    CustomTabsClient.getPackageName(this, null)?.takeIf { it != BrowserChoice.GITHUB_APP }
} catch (e: RuntimeException) {
    null
}

/** Starts [intent]; false when no app takes it. */
private fun Context.startOrFalse(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
}

/**
 * Opens [url] in a Custom Tab, so a help page reads like part of the app (the browser's own tab
 * when it has no Custom Tabs). Without a browser, says so and offers to copy the link.
 */
internal fun Activity.openInTab(url: String): Boolean = try {
    CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, Uri.parse(url))
    true
} catch (e: ActivityNotFoundException) {
    noBrowser(url)
    false
}

/** There is no app to open [url]: say so, and offer to copy it. */
internal fun Activity.noBrowser(url: String) {
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.links_no_browser_title)
        .setMessage(R.string.links_no_browser_text)
        .setPositiveButton(R.string.links_copy_link) { _, _ -> copyText("Link", url) }
        .setNegativeButton(R.string.links_close, null)
        .show()
}

/**
 * Puts [text] on the clipboard. Android 13+ confirms on its own; older versions get a short note,
 * [note] when given (shown on every version then). Without a clipboard nothing is copied, and the
 * note says so on every version.
 */
internal fun Context.copyText(label: String, text: String, note: String? = null) {
    val clipboard = getSystemService(ClipboardManager::class.java)
    if (clipboard == null) {
        Toast.makeText(this, R.string.links_copy_failed, Toast.LENGTH_SHORT).show()
        return
    }
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    when {
        note != null -> Toast.makeText(this, note, Toast.LENGTH_LONG).show()
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> Toast.makeText(this, R.string.links_copied, Toast.LENGTH_SHORT).show()
    }
}

/**
 * [openForm] from the keyboard, which is no Activity (#676): the default browser by its package, else a
 * browser with Custom Tabs, and only then any app that opens links, so that the GitHub app does not take the
 * link and drop the form. False when nothing opens it.
 */
internal fun Context.openFormInNewTask(url: String): Boolean {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return listOfNotNull(browserPackage(), customTabsPackage()).any { startOrFalse(Intent(view).setPackage(it)) } || startOrFalse(view)
}
