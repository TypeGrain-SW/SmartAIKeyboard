package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R

/**
 * Opens Android's list of keyboards with [start] and says over it what to tap (#1243): only the switch at the end of
 * our row turns the keyboard on, a tap on the name opens this app again. From now on the pages with a button to the
 * list say it too ([keyboardHint]), until the app sees the keyboard on ([noteKeyboardOn]). With the keyboard on
 * already there is nothing to say. Every way to the list goes through here.
 */
internal fun Context.openKeyboardList(start: (Intent) -> Unit = ::startActivity) {
    val off = !FirstRunHelp.keyboardEnabled(this)
    WizardUi.listOpened = off
    start(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).markOurRow(this))
    if (off) Toast.makeText(applicationContext, R.string.keyboard_list_switch, Toast.LENGTH_LONG).show()
}

/** The visit to the list is over once the keyboard is seen on: [SettingsActivity] looks each time it comes back. */
internal fun Context.noteKeyboardOn() {
    if (WizardUi.listOpened && FirstRunHelp.keyboardEnabled(this)) WizardUi.listOpened = false
}

/**
 * The words under a button to the list, for those who came back from it without turning the keyboard on: a tap on the
 * name there leads to this app. The second value shows or hides them; the page calls it when it comes back.
 */
internal fun Context.keyboardHint(): Pair<View, () -> Unit> {
    val hint = bodyText("${getString(R.string.keyboard_list_switch)} ${getString(R.string.wizard_keyboard_name_note)}").apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val render = {
        noteKeyboardOn()
        hint.visibility = if (WizardUi.listOpened) View.VISIBLE else View.GONE
    }
    render()
    return hint to render
}
/** Android's settings scroll to the row with this key and mark it for a moment; a keyboard's key is its id. */
private fun Intent.markOurRow(context: Context): Intent {
    val id = try {
        context.getSystemService(InputMethodManager::class.java)
            ?.inputMethodList.orEmpty().firstOrNull { it.packageName == context.packageName }?.id
    } catch (e: RuntimeException) {
        null
    } ?: return this
    return putExtra(ROW_KEY, id).putExtra(ROW_ARGS, Bundle().apply { putString(ROW_KEY, id) })
}

private const val ROW_KEY = ":settings:fragment_args_key"
private const val ROW_ARGS = ":settings:show_fragment_args"
