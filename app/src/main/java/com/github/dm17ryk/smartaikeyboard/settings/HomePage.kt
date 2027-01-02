package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.isVisible
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The home page, with the settings search at its top (#60): a kept crash to report, turn the keyboard on, try it (in Debug mode with Done and
 * Send logs under the field, #85), an announcement and a tip (#181), the list of settings categories,
 * and Restore defaults (#61) at the bottom.
 */
internal fun homePage(host: SettingsHost, search: SettingsSearch, open: (SettingsPage) -> Unit): PageContent {
    val ctx = host.activity
    val card = crashCard(host)
    // The bridge's "Move now" (#456), first: the old application id's last version has nothing more to offer.
    val move = Distribution.moveCard(host)
    // An announcement and a "Did you know?" tip (#181), above the settings list.
    val cards = homeCards(host)
    val (listHint, renderHint) = ctx.keyboardHint()
    val root = ctx.column {
        move?.let { addView(it.root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.row(
            ctx.button(R.string.home_enable_keyboard) { ctx.openKeyboardList() },
            ctx.button(R.string.home_switch_keyboard) { ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
        ))
        addView(listHint)
        val tryField = EditText(ctx).typedText().apply { hint = ctx.getString(R.string.home_try_hint) }
        addView(tryField, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (DebugPrefs(ctx).enabled) addView(tryButtons(ctx, tryField), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(cards.root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section(R.string.home_settings_section))
        SettingsPage.home.forEach { page ->
            // About carries the test guide's reminder: how many changes are still to test (#223).
            val described = ctx.getString(page.descriptionRes)
            val description = if (page == SettingsPage.ABOUT) withToTest(ctx, described) else described
            addView(ctx.navRow(page.glyph, ctx.getString(page.titleRes), description) { open(page) }, navRowParams(ctx))
            if (page == SettingsPage.HELP) helpRows(host).forEach { addView(it, navRowParams(ctx)) }
        }
        addView(ctx.section(R.string.home_start_over_section))
        addView(ctx.button(R.string.home_restore_button) { confirmRestore(host) })
        addView(ctx.note(R.string.home_restore_note))
    }
    return PageContent(searchable(host, search, root), onStart = {
        card.refreshCrashCard()
        move?.onStart?.invoke()
        cards.onStart()
        renderHint()
    }, onFocus = renderHint)
}

/**
 * Under Help & feedback (#116), one tap from the home list: the feature guides (the public wiki, one page
 * for each feature) and the feedback form. A build without the crash relay has no form: its Feedback row
 * opens Help & feedback, which says that its rows go to GitHub and need an account there.
 */
private fun helpRows(host: SettingsHost): List<View> {
    val ctx = host.activity
    val form = FeedbackRelay.available
    return listOf(
        ctx.navRow("📚", ctx.getString(R.string.home_guides), ctx.getString(R.string.home_guides_desc)) {
            ctx.openInTab(GithubLinks.wikiHome(ctx.resources.configuration.locales[0].language))
        },
        ctx.navRow("✉️", ctx.getString(R.string.help_feedback_section), ctx.getString(if (form) R.string.page_feedback_desc else R.string.home_feedback_github_desc)) {
            // The form keeps the kind chosen last; it can be changed there.
            if (form) host.openFeedback(FeedbackDraft.kind) else host.open(SettingsPage.HELP)
        },
    )
}

/**
 * Under the try field, in Debug mode only (#85): testing the keyboard without writing to anyone.
 *
 * Done ends the text as an app's Send button does: it empties the field in place. The keyboard then
 * reads an empty field that held its words, and takes the text it read last as sent, as in any app
 * (LlmKeyboardService.takeFieldSnapshot): the final `text` event (Debug mode) and the learner's run
 * on it (FinalEditLearner.finish). So the keyboard's own rules decide, as for any sent message: no
 * event and no learning in incognito, in a field that asks not to be learned from, or while learning
 * from typing is off. Emptied with clear(), not setText(""): setText restarts the field's input, and
 * the keyboard then starts the field afresh, without the text it read.
 *
 * Send logs sends the logs at once, as Send logs now on the Debug page does, its result under the buttons.
 */
private fun tryButtons(ctx: Activity, field: EditText): View {
    val status = ctx.statusLine("").apply { isVisible = false }
    fun show(message: String) {
        status.text = message
        status.isVisible = true
    }
    return ctx.column {
        addView(ctx.row(
            ctx.button(ctx.getString(R.string.try_done)) { field.text.clear() },
            ctx.button(ctx.getString(R.string.try_send_logs)) { ctx.sendLogsNow(::show) },
        ))
        addView(status)
        addView(ctx.note(ctx.getString(R.string.try_buttons_note)))
    }
}

/** Asks first, saying plainly what goes back to its default and what stays (see [SettingsReset]). */
private fun confirmRestore(host: SettingsHost) {
    val ctx = host.activity
    MaterialAlertDialogBuilder(ctx)
        .setTitle(R.string.home_restore_title)
        .setMessage(R.string.home_restore_message)
        .setNegativeButton(R.string.common_cancel, null)
        .setPositiveButton(R.string.backup_confirm_yes) { _, _ ->
            SettingsReset.restore(ctx)
            host.reload()
            Toast.makeText(ctx, R.string.home_restored, Toast.LENGTH_SHORT).show()
        }
        .show()
}
