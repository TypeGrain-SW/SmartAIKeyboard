package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Intent
import android.provider.Settings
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The home page: a kept crash to report, turn the keyboard on, try it (in Debug mode with Done and
 * Send logs under the field, #85), an announcement and a tip (#181), the list of settings categories,
 * and Restore defaults (#61) at the bottom.
 */
fun homePage(host: SettingsHost, open: (SettingsPage) -> Unit): PageContent {
    val ctx = host.activity
    val card = crashCard(host)
    // The bridge's "Move now" (#456), first: the old application id's last version has nothing more to offer.
    val move = Distribution.moveCard(host)
    // An announcement and a "Did you know?" tip (#181), above the settings list.
    val cards = homeCards(host)
    val root = ctx.column {
        move?.let { addView(it.root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.row(
            ctx.button("Enable keyboard") { ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            ctx.button("Switch keyboard") { ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
        ))
        val tryField = EditText(ctx).typedText().apply { hint = "Try typing here" }
        addView(tryField, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (DebugPrefs(ctx).enabled) addView(tryButtons(ctx, tryField), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(cards.root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.section("Settings"))
        SettingsPage.home.forEach { page ->
            // About carries the test guide's reminder: how many changes are still to test (#223).
            val described = if (page.descriptionRes != 0) ctx.getString(page.descriptionRes) else page.description
            val description = if (page == SettingsPage.ABOUT) withToTest(ctx, described) else described
            val title = if (page.titleRes != 0) ctx.getString(page.titleRes) else page.title
            addView(ctx.navRow(page.glyph, title, description) { open(page) }, navRowParams(ctx))
        }
        addView(ctx.section("Start over"))
        addView(ctx.button("Restore default settings") { confirmRestore(host) })
        addView(ctx.note("Every setting goes back to how it came. Your languages and your words stay."))
    }
    return PageContent(root, onStart = {
        card.refreshCrashCard()
        move?.onStart?.invoke()
        cards.onStart()
    })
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
        .setTitle("Restore default settings?")
        .setMessage(RESTORE_MESSAGE)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Restore") { _, _ ->
            SettingsReset.restore(ctx)
            host.reload()
            Toast.makeText(ctx, "Default settings restored.", Toast.LENGTH_SHORT).show()
        }
        .show()
}

private const val RESTORE_MESSAGE =
    "Goes back to its default: the theme, background, keys, lights, sound and vibration, typing and " +
        "autocorrect settings, one-handed mode, the toolbar's tools, the AI style, the picture art look, " +
        "and the translate engine and Wi-Fi setting.\n\n" +
        "Stays as it is: your languages (the language the keyboard opens in, in each app and in Translate), " +
        "your saved and learned words, the clipboard history, recent emoji, your background photo, " +
        "downloaded models and language packs, and your privacy choices (learning from your typing, incognito, the " +
        "clipboard history switch and keep time, crash reports, debug mode)."
